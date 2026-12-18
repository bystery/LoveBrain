package com.lovebrain.app.service

import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.Choreographer
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.ScreenshotCapturePort
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.ParseVisionUseCase
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingServiceChainUsabilityTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `cancelling in-flight reply leaves chain usable and paginates 15 candidates in batches of 3`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val aiGateway = mockk<AiGateway>()
        val personId = PersonId("p_1")
        val providerId = ProviderId("prov_1")
        val reqConfig = ProviderRequestConfig(
            ticketId = providerId.value,
            apiKey = "sk-test",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-v4-flash"
        )
        every { aiGateway.configForTicket(providerId.value) } returns reqConfig

        val sampleJson = """
            {
              "recommended": "终于解放了 先吃口热乎的",
              "ideas": [
                {"text": "这么拼", "tag": "轻吐槽"},
                {"text": "渡劫成功", "tag": "逗趣"},
                {"text": "肯定饿坏了", "tag": "关心"},
                {"text": "辛苦了", "tag": "短反应"},
                {"text": "赶紧回家歇着", "tag": "实在"},
                {"text": "我前两天也加到这个点", "tag": "聊自己"},
                {"text": "周末让我请你", "tag": "推进"},
                {"text": "周末吃寿喜烧？", "tag": "邀约"},
                {"text": "饭得按时吃", "tag": "提醒"},
                {"text": "先洗个澡晚点聊", "tag": "收尾"},
                {"text": "点外卖还是自己做", "tag": "顺接"},
                {"text": "是那个上线项目吗", "tag": "追问"},
                {"text": "真佩服你能扛到现在", "tag": "捧场"},
                {"text": "对了那部悬疑剧更新了", "tag": "转场"}
              ]
            }
        """.trimIndent()

        var calls = 0
        every { aiGateway.generateStream(any(), any(), any(), any(), any(), any()) } answers {
            calls++
            if (calls == 1) {
                flow {
                    emit(StreamEvent.Chunk("{\"recommended\":\"先展示这条\""))
                    entered.complete(Unit)
                    gate.await()
                }
            } else {
                flow { emit(StreamEvent.Complete(sampleJson)) }
            }
        }

        val promptComposer = PromptComposer(PromptSourcePort { "static" })
        val commits = mockk<GenerationCommitRepository>()
        coEvery { commits.completeReply(any(), any()) } returns CommitResult.Success

        val clock = object : Clock {
            override fun wallClock() = "12:00"
            override fun today() = "2026-12-06"
            override fun epochMs() = 1000L
        }

        val knowledge = mockk<KnowledgeRepository>(relaxed = true)
        every { knowledge.observeSnapshot() } returns flowOf(
            KnowledgeSnapshot(listOf(PersonSummary(id = personId, name = "林小鹿", bio = "")), personId)
        )
        coEvery { knowledge.getDetail(personId) } returns null
        coEvery { knowledge.getRecentHistoryLines(personId, any(), any()) } returns emptyList()

        val providers = mockk<ProviderRepository>()
        every { providers.configurations } returns flowOf(
            ProviderSnapshot(
                providers = listOf(
                    ProviderConfig(
                        id = providerId,
                        name = "DeepSeek",
                        endpoint = "https://api.deepseek.com/v1",
                        credentialRef = CredentialRef("secure:prov_1"),
                        models = listOf(ModelConfig(ModelId("deepseek-v4-flash"), "deepseek-v4-flash")),
                        activeModelId = ModelId("deepseek-v4-flash")
                    )
                ),
                activeId = providerId
            )
        )

        val profileRepo = mockk<ProfileRepository>()
        every { profileRepo.observeProfile() } returns flowOf(UserProfile())
        coEvery { profileRepo.getProfile() } returns UserProfile()

        val themeRepo = mockk<ThemeRepository>()
        every { themeRepo.selectedTheme } returns MutableStateFlow(ThemeId.GREEN)

        val personContext = mockk<PersonContextRepository>()
        every { personContext.selectedPerson } returns MutableStateFlow(personId)

        val guideRepo = mockk<GuideCacheRepository>()
        every { guideRepo.observeForPerson(any()) } returns flowOf(null)

        val candRepo = mockk<ReplyCandidateRepository>(relaxed = true)
        every { candRepo.observeForPerson(any()) } returns flowOf(emptyList())

        val settingsStore = mockk<SettingsStorePort>(relaxed = true)
        val usageRepo = mockk<UsageRepository> {
            every { usage } returns flowOf(UsageSummary())
            every { entries(any()) } returns flowOf(emptyList())
        }
        val coordinator = ForegroundOperationCoordinator(CoroutineScope(SupervisorJob() + Dispatchers.Default))

        val vm = FloatingWindowViewModel(
            themeRepository = themeRepo,
            knowledge = knowledge,
            personContext = personContext,
            profileRepository = profileRepo,
            providerRepository = providers,
            guideCacheRepository = guideRepo,
            candidateRepository = candRepo,
            usageRepository = usageRepo,
            settingsStore = settingsStore,
            captureRepository = mockk<CaptureRepository> { every { settings } returns flowOf(com.lovebrain.app.model.CaptureSettings()) },
            captureRuntime = mockk(relaxed = true),
            assistantService = mockk<AssistantServicePort>(relaxed = true),
            promptComposer = promptComposer,
            generateReply = GenerateReplyUseCase(aiGateway, promptComposer, commits, clock, usageRepo),
            generateShare = mockk<GenerateShareUseCase>(relaxed = true),
            parseVision = mockk<ParseVisionUseCase>(relaxed = true),
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            coordinator = coordinator,
            media = mockk<PrivateMediaStorePort>(relaxed = true)
        )

        vm.dispatch(FloatingIntent.UpdateInputDraft("刚加完班好累"))
        vm.dispatch(FloatingIntent.AddManualMessage())
        vm.dispatch(FloatingIntent.GenerateReply)
        entered.await()
        assertTrue(vm.uiState.value.generating)
        val preview = vm.uiState.value.round as RoundState.Results
        assertEquals("先展示这条", preview.candidates.single().text)
        assertEquals(1, vm.uiState.value.replyProgress?.receivedCount)

        // 停止第一次请求并释放旧 gate
        vm.dispatch(FloatingIntent.StopGeneration)
        gate.complete(Unit)
        delay(100)
        assertFalse(vm.uiState.value.generating)
        assertTrue(vm.uiState.value.round is RoundState.Editing)

        // 再次发起生成后，结果一次展示完整的 15 条。
        vm.dispatch(FloatingIntent.GenerateReply)
        delay(200)
        val results = vm.uiState.value.round as RoundState.Results
        assertEquals(15, results.candidates.size)
        assertEquals("推荐", results.candidates.first().tone)
        val firstChoice = results.candidates[0].id
        val secondChoice = results.candidates[1].id
        vm.dispatch(FloatingIntent.ToggleSelectCandidate(firstChoice))
        vm.dispatch(FloatingIntent.ToggleSelectCandidate(secondChoice))
        assertEquals(secondChoice, (vm.uiState.value.round as RoundState.Results).selectedId)

        assertEquals(2, calls)
        vm.dispatch(FloatingIntent.RegenerateReply)
        delay(200)
        val replacement = vm.uiState.value.round as RoundState.Results
        assertEquals(3, calls)
        assertEquals(15, replacement.candidates.size)
        assertTrue(replacement.candidates.first().generationId != results.candidates.first().generationId)

        vm.dispose()
    }

    @Test
    fun `image picker cancellation, visibility gate, launch timeout, tempHide preHiddenState, and fadeOut unlock`() = runTest {
        mockkStatic(Log::class)
        mockkStatic(Settings::class)
        mockkStatic(Choreographer::class)
        mockkConstructor(OverlayWindowHost::class)
        mockkConstructor(OverlayBubbleWindow::class)
        mockkConstructor(OverlayPanelWindow::class)
        try {
            every { Log.w(any(), any<String>()) } returns 0
            every { Log.e(any(), any<String>()) } returns 0
            every { Settings.canDrawOverlays(any()) } returns true

            val choreographer = mockk<Choreographer>()
            var frameCallbackCount = 0
            every { Choreographer.getInstance() } returns choreographer
            val pendingFrameCallbacks = mutableListOf<Choreographer.FrameCallback>()
            every { choreographer.postFrameCallback(any()) } answers {
                frameCallbackCount++
                pendingFrameCallbacks.add(firstArg())
            }
            every { choreographer.removeFrameCallback(any()) } answers {
                pendingFrameCallbacks.remove(firstArg<Choreographer.FrameCallback>())
            }

            val host = mockk<OverlayWindowHost>(relaxed = true)
            every { anyConstructed<OverlayWindowHost>().dp(any()) } answers { firstArg<Int>() * 3 }
            every { anyConstructed<OverlayWindowHost>().screenWidth() } returns 1080
            every { anyConstructed<OverlayWindowHost>().screenHeight() } returns 2400
            every { anyConstructed<OverlayWindowHost>().animatorDisabled() } returns true
            every { anyConstructed<OverlayWindowHost>().attach(any(), any(), any()) } returns OverlayAttach.ATTACHED
            every { anyConstructed<OverlayWindowHost>().updateLayout(any(), any(), any()) } returns true

            var bubbleVisible = false
            every { anyConstructed<OverlayBubbleWindow>().attach() } answers {
                bubbleVisible = true
                OverlayAttach.ATTACHED
            }
            every { anyConstructed<OverlayBubbleWindow>().isPresent } returns true
            every { anyConstructed<OverlayBubbleWindow>().isVisible } answers { bubbleVisible }
            every { anyConstructed<OverlayBubbleWindow>().isHiddenForScreenshotState } returns false
            every { anyConstructed<OverlayBubbleWindow>().hideForPanel() } answers { bubbleVisible = false }
            every { anyConstructed<OverlayBubbleWindow>().makeVisible() } answers { bubbleVisible = true }
            every { anyConstructed<OverlayBubbleWindow>().hideForScreenshot() } answers { bubbleVisible = false }
            every { anyConstructed<OverlayBubbleWindow>().restoreAfterScreenshot(any()) } answers {
                if (firstArg<Boolean>()) bubbleVisible = true
            }
            every { anyConstructed<OverlayBubbleWindow>().restoreAfterTempHidden() } answers {
                bubbleVisible = true
            }
            every { anyConstructed<OverlayBubbleWindow>().hideForTempHidden() } answers {
                bubbleVisible = false
            }

            var panelShowing = false
            var panelHiding = false
            var panelHiddenForScreenshot = false
            var presentSucceeds = true
            var deferFadeOut = false
            var deferredFadeOutReveal: (() -> Unit)? = null
            every { anyConstructed<OverlayPanelWindow>().ensureCreated() } returns OverlayAttach.ALREADY_ATTACHED
            every { anyConstructed<OverlayPanelWindow>().isShowing } answers { panelShowing }
            every { anyConstructed<OverlayPanelWindow>().isHiding } answers { panelHiding }
            every { anyConstructed<OverlayPanelWindow>().isHiddenForScreenshotState } answers { panelHiddenForScreenshot }
            every { anyConstructed<OverlayPanelWindow>().isOnScreen } answers {
                panelShowing || panelHiding || panelHiddenForScreenshot
            }
            every { anyConstructed<OverlayPanelWindow>().present(any()) } answers {
                if (presentSucceeds) {
                    panelShowing = true
                    panelHiding = false
                    panelHiddenForScreenshot = false
                    true
                } else {
                    panelShowing = false
                    false
                }
            }
            every { anyConstructed<OverlayPanelWindow>().hideForScreenshot() } answers {
                if (panelShowing) {
                    panelShowing = false
                    panelHiddenForScreenshot = true
                }
            }
            every { anyConstructed<OverlayPanelWindow>().restoreFromScreenshot(any()) } answers {
                val restoreShowing = firstArg<Boolean>()
                val wasHidden = panelHiddenForScreenshot
                panelHiddenForScreenshot = false
                if (restoreShowing && wasHidden) {
                    panelShowing = true
                    true
                } else {
                    panelShowing = false
                    false
                }
            }
            every { anyConstructed<OverlayPanelWindow>().hideInstantly() } answers {
                panelShowing = false
                panelHiding = false
                panelHiddenForScreenshot = false
            }
            every { anyConstructed<OverlayPanelWindow>().fadeOut(any()) } answers {
                panelShowing = false
                panelHiding = false
                panelHiddenForScreenshot = false
                val reveal = firstArg<() -> Unit>()
                if (deferFadeOut) {
                    deferredFadeOutReveal = reveal
                } else {
                    reveal()
                }
                true
            }

            FloatingService.resetStopActionCount()
            FloatingService.setWindowState(FloatingService.WindowState.STOPPED)
            FloatingImagePickerActivity.callbackRegistry.clearForTest()

            val pickerEvents = mutableListOf<Boolean>()
            val screenshotEvents = mutableListOf<Boolean>()
            val pickerFailureMessages = mutableListOf<String>()

            val renderer = mockk<OverlayContentRenderer>(relaxed = true) {
                every { onImagePickerStateChanged(any()) } answers {
                    pickerEvents.add(firstArg())
                }
                every { onScreenshotCaptureStateChanged(any()) } answers {
                    screenshotEvents.add(firstArg())
                }
                every { onImagePickerFailed(any()) } answers {
                    pickerFailureMessages.add(firstArg())
                }
            }

            val settingsPort = mockk<SettingsStorePort>(relaxed = true) {
                every { panelWidth } returns 0
                every { panelHeight } returns 0
                every { bubbleSizeDp } returns 56
                every { panelBackdropOpacityPercent } returns 90
                every { autoCollapseOutside } returns false
            }
            val screenshotPort = mockk<ScreenshotCapturePort>(relaxed = true)
            val mediaStore = mockk<PrivateMediaStorePort>(relaxed = true)

            // 2. 面板正在淡出隐藏（isHiding = true）时入口门禁必须拒绝
            panelShowing = true
            panelHiding = true
            invokePrivate("pickImageFromGallery")
            invokePrivate("captureScreenshot")
            assertTrue("面板淡出中选图不得上锁", pickerEvents.isEmpty())
            assertTrue("面板淡出中截屏不得上锁", screenshotEvents.isEmpty())
            panelHiding = false
            panelShowing = false

            val serviceDispatcher = UnconfinedTestDispatcher(testScheduler)
            val service = mockk<FloatingService>(relaxed = true)
            every { service.applicationContext } returns service
            every { service.cacheDir } returns File(System.getProperty("java.io.tmpdir"), "lb_test_cache")
            every { service.startActivity(any()) } answers {
                val intent = firstArg<Intent>()
                val token = intent.getStringExtra(FloatingImagePickerActivity.EXTRA_REQUEST_TOKEN)
                FloatingImagePickerActivity.callbackRegistry.deliver(token, ImagePickerResult.Cancelled)
            }

            fun injectField(name: String, value: Any) {
                FloatingService::class.java.getDeclaredField(name).apply {
                    isAccessible = true
                    set(service, value)
                }
            }
            injectField("settings", settingsPort)
            injectField("screenshotCapture", screenshotPort)
            injectField("privateMediaStore", mediaStore)
            injectField("renderer", renderer)
            injectField("scope", CoroutineScope(SupervisorJob() + serviceDispatcher))
            injectField("host", host)
            injectField("bubble", OverlayBubbleWindow(host, {}, { false }, {}))
            injectField("panel", OverlayPanelWindow(host, { null }, 900, 0, { _, _ -> }, {}))

            fun invokePrivate(name: String) {
                FloatingService::class.java.getDeclaredMethod(name).apply {
                    isAccessible = true
                    invoke(service)
                }
            }

            fun drainChoreographerFrames() {
                while (pendingFrameCallbacks.isNotEmpty()) {
                    val cb = pendingFrameCallbacks.removeAt(0)
                    cb.doFrame(0L)
                }
            }

            // 1. 面板未打开（VISIBLE_BUBBLE）时入口门禁必须拒绝截屏与相册选图，不进入半残瞬隐态
            invokePrivate("showBubble")
            invokePrivate("captureScreenshot")
            invokePrivate("pickImageFromGallery")
            assertTrue("面板未展示时截屏不得上锁", screenshotEvents.isEmpty())
            assertTrue("面板未展示时选图不得上锁", pickerEvents.isEmpty())
            assertFalse("门禁拒绝后不得瞬隐面板", panelHiddenForScreenshot)

            // 2b. 状态为 VISIBLE_PANEL 但面板正在淡出隐藏时，入口门禁必须拒绝
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_PANEL)
            panelHiding = true
            invokePrivate("pickImageFromGallery")
            invokePrivate("captureScreenshot")
            assertTrue("VISIBLE_PANEL 淡出期间选图不得上锁", pickerEvents.isEmpty())
            assertTrue("VISIBLE_PANEL 淡出期间截屏不得上锁", screenshotEvents.isEmpty())
            panelHiding = false
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_BUBBLE)

            // 3. 打开面板后发起相册选图并取消（ImagePickerResult.Cancelled）：
            //    必须等待 2 帧渲染提交、恢复面板并必然回调 onImagePickerStateChanged(false)
            invokePrivate("tempHide")
            invokePrivate("restoreFromTempHidden")
            assertEquals(FloatingService.WindowState.VISIBLE_PANEL, FloatingService.windowState)
            drainChoreographerFrames()
            val framesBeforePicker = frameCallbackCount
            invokePrivate("pickImageFromGallery")
            assertEquals(1, pendingFrameCallbacks.size)
            drainChoreographerFrames()
            assertEquals("选图隐藏面板后必须等待 2 帧再拉起跳板", framesBeforePicker + 2, frameCallbackCount)
            assertEquals(listOf(true, false), pickerEvents)
            assertTrue("取消选图后必须恢复面板展示", panelShowing)
            assertFalse(panelHiddenForScreenshot)

            // 4. ROM 静默丢弃 startActivity（未抛异常且无回调）：拉起守护超时后必须恢复面板并解除 pickingImage 锁
            every { service.startActivity(any()) } returns Unit
            drainChoreographerFrames()
            invokePrivate("pickImageFromGallery")
            drainChoreographerFrames()
            assertEquals(listOf(true, false, true), pickerEvents)
            advanceTimeBy(10_500L)
            assertEquals(listOf(true, false, true, false), pickerEvents)
            assertEquals(listOf("无法打开系统相册，请重试。"), pickerFailureMessages)
            assertTrue("拉起超时后必须恢复面板展示", panelShowing)
            assertFalse(panelHiddenForScreenshot)

            // 5. 截屏瞬隐期间用户收起成球：restoreAfterScreenshot 走 panel.fadeOut 时必须在淡出完成回调后再解锁并亮回球
            val captureGate = CompletableDeferred<ScreenshotCaptureResult>()
            coEvery { screenshotPort.captureScreen() } coAnswers { captureGate.await() }
            drainChoreographerFrames()
            invokePrivate("captureScreenshot")
            drainChoreographerFrames()
            advanceTimeBy(200L)
            assertEquals(listOf(true), screenshotEvents)
            panelShowing = false
            panelHiddenForScreenshot = true
            bubbleVisible = false
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_BUBBLE)
            deferFadeOut = true
            deferredFadeOutReveal = null
            captureGate.complete(ScreenshotCaptureResult.Failure("cancelled", "已取消"))
            assertEquals("fadeOut 进行期间不得提前解除截屏锁", listOf(true), screenshotEvents)
            assertFalse("fadeOut 进行期间球尚未亮回", bubbleVisible)
            deferredFadeOutReveal!!.invoke()
            assertTrue("fadeOut 完成后必须亮回悬浮球", bubbleVisible)
            assertEquals("fadeOut 完成回调后必须解除截屏锁", listOf(true, false), screenshotEvents)
            deferFadeOut = false

            // 6. 面板 present() 失败时 showPanel() 必须回落悬浮球
            panelShowing = false
            panelHiddenForScreenshot = false
            presentSucceeds = false
            FloatingService::class.java.getDeclaredMethod(
                "showPanel",
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ).apply {
                isAccessible = true
                invoke(service, false, true)
            }
            assertFalse(panelShowing)
            assertTrue("present 失败后 showPanel 必须明确回落悬浮球", bubbleVisible)
            assertEquals(FloatingService.WindowState.VISIBLE_BUBBLE, FloatingService.windowState)

            // 7. 截屏瞬隐期间触发 tempHide()：preHiddenState 必须保留 VISIBLE_PANEL 而非误降级成球
            presentSucceeds = true
            panelShowing = false
            panelHiddenForScreenshot = true
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_PANEL)
            invokePrivate("tempHide")
            assertEquals(FloatingService.WindowState.TEMP_HIDDEN, FloatingService.windowState)
            assertEquals(FloatingService.WindowState.VISIBLE_PANEL, FloatingService.preHiddenState)

            // 8. setWindowState 仅在状态真正变化时记录脱敏转移日志
            val stateLogs = mutableListOf<String>()
            every { Log.w(any(), any<String>()) } answers {
                stateLogs.add(secondArg())
                0
            }
            FloatingService.setWindowState(FloatingService.WindowState.TEMP_HIDDEN)
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_BUBBLE)
            assertTrue(
                "重复设置同一 windowState 不得写日志",
                stateLogs.none { it.contains("windowState:") }
            )
            assertTrue(
                "windowState 变化必须写脱敏状态转移日志",
                stateLogs.contains("windowState: TEMP_HIDDEN -> VISIBLE_BUBBLE")
            )
        } finally {
            FloatingImagePickerActivity.callbackRegistry.clearForTest()
            FloatingService.setWindowState(FloatingService.WindowState.STOPPED)
            unmockkConstructor(OverlayPanelWindow::class)
            unmockkConstructor(OverlayBubbleWindow::class)
            unmockkConstructor(OverlayWindowHost::class)
            unmockkStatic(Choreographer::class)
            unmockkStatic(Settings::class)
            unmockkStatic(Log::class)
        }
    }
}
