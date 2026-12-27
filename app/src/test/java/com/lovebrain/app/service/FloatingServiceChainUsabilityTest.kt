package com.lovebrain.app.service

import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.view.Choreographer
import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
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
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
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
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkObject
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
import org.junit.Assert.assertNull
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
        mockkObject(FloatingImagePickerActivity.Companion)
        try {
            every { FloatingImagePickerActivity.buildLaunchIntent(any(), any()) } answers {
                val tok = secondArg<String>()
                mockk<Intent>(relaxed = true) {
                    every { getStringExtra(FloatingImagePickerActivity.EXTRA_REQUEST_TOKEN) } returns tok
                }
            }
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
            every { host.dp(any()) } answers { firstArg<Int>() * 3 }
            every { host.screenWidth() } returns 1080
            every { host.screenHeight() } returns 2400
            every { host.animatorDisabled() } returns true
            every { host.attach(any(), any(), any()) } returns OverlayAttach.ATTACHED
            every { host.updateLayout(any(), any(), any()) } returns true

            var bubbleVisible = false
            val bubble = mockk<OverlayBubbleWindow>(relaxed = true)
            every { bubble.attach() } answers {
                bubbleVisible = true
                OverlayAttach.ATTACHED
            }
            every { bubble.isPresent } returns true
            every { bubble.isVisible } answers { bubbleVisible }
            every { bubble.isHiddenForScreenshotState } returns false
            every { bubble.hideForPanel() } answers { bubbleVisible = false }
            every { bubble.makeVisible() } answers { bubbleVisible = true }
            every { bubble.hideForScreenshot() } answers { bubbleVisible = false }
            every { bubble.restoreAfterScreenshot(any()) } answers {
                if (firstArg<Boolean>()) bubbleVisible = true
            }
            every { bubble.restoreAfterTempHidden() } answers {
                bubbleVisible = true
            }
            every { bubble.hideForTempHidden() } answers {
                bubbleVisible = false
            }

            var panelShowing = false
            var panelHiding = false
            var panelHiddenForScreenshot = false
            var presentSucceeds = true
            var deferFadeOut = false
            var deferredFadeOutReveal: (() -> Unit)?
            val panel = mockk<OverlayPanelWindow>(relaxed = true)
            every { panel.ensureCreated() } returns OverlayAttach.ALREADY_ATTACHED
            every { panel.isShowing } answers { panelShowing }
            every { panel.isHiding } answers { panelHiding }
            every { panel.isHiddenForScreenshotState } answers { panelHiddenForScreenshot }
            every { panel.isOnScreen } answers {
                panelShowing || panelHiding || panelHiddenForScreenshot
            }
            every { panel.present(any()) } answers {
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
            every { panel.hideForScreenshot() } answers {
                if (panelShowing) {
                    panelShowing = false
                    panelHiddenForScreenshot = true
                }
            }
            every { panel.restoreFromScreenshot(any()) } answers {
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
            every { panel.hideInstantly() } answers {
                panelShowing = false
                panelHiding = false
                panelHiddenForScreenshot = false
            }
            every { panel.fadeOut(any()) } answers {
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
                every { captureEnabled } returns true
                every { accessibilityDisclosureVersion } returns AppConfig.CAPTURE_DISCLOSURE_VERSION
            }
            val captureRuntimePort = mockk<CaptureRuntimePort>(relaxed = true) {
                every { supportsScreenshotCapture() } returns true
                every { diagnostics() } returns CaptureRuntimeDiagnostics(
                    isServiceRunning = true,
                    lastRejectReason = null,
                    lastRejectUptimeMs = 0L
                )
            }
            val screenshotPort = mockk<ScreenshotCapturePort>(relaxed = true)
            val mediaStore = mockk<PrivateMediaStorePort>(relaxed = true)

            val serviceDispatcher = UnconfinedTestDispatcher(testScheduler)
            val service = spyk(FloatingService())
            every { service.applicationContext } returns service
            every { service.packageName } returns "com.lovebrain.app"
            every { service.stopSelf() } returns Unit
            every { service.cacheDir } returns File(System.getProperty("java.io.tmpdir"), "lb_test_cache")
            var panelVisibleDuringStartActivity = false
            var panelHiddenAfterMarkLaunched = false
            every { service.startActivity(any()) } answers {
                panelVisibleDuringStartActivity = panelShowing && !panelHiddenForScreenshot
                val intent = firstArg<Intent>()
                val token = intent.getStringExtra(FloatingImagePickerActivity.EXTRA_REQUEST_TOKEN)
                FloatingImagePickerActivity.callbackRegistry.markLaunched(token)
                panelHiddenAfterMarkLaunched = panelHiddenForScreenshot && !panelShowing
                FloatingImagePickerActivity.callbackRegistry.deliver(token, ImagePickerResult.Cancelled)
            }

            fun injectField(name: String, value: Any) {
                FloatingService::class.java.getDeclaredField(name).apply {
                    isAccessible = true
                    set(service, value)
                }
            }
            injectField("settings\$delegate", lazyOf(settingsPort))
            injectField("captureRuntime\$delegate", lazyOf(captureRuntimePort))
            injectField("screenshotCapture\$delegate", lazyOf(screenshotPort))
            injectField("privateMediaStore\$delegate", lazyOf(mediaStore))
            injectField("renderer\$delegate", lazyOf(renderer))
            injectField("scope", CoroutineScope(SupervisorJob() + serviceDispatcher))
            injectField("host", host)
            injectField("bubble", bubble)
            injectField("panel", panel)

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
            //    startActivity 瞬间必须保持面板可见（满足 Android 14/15 可见悬浮窗 BAL 豁免），
            //    跳板进入 onCreate（markLaunched）后再瞬隐，取消后恢复面板并必然回调 onImagePickerStateChanged(false)
            FloatingService::class.java.getDeclaredMethod(
                "showPanel",
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ).apply {
                isAccessible = true
                invoke(service, false, true)
            }
            assertEquals(FloatingService.WindowState.VISIBLE_PANEL, FloatingService.windowState)
            drainChoreographerFrames()
            val framesBeforePicker = frameCallbackCount
            invokePrivate("pickImageFromGallery")
            assertEquals("相册选图不得在 startActivity 前等待截屏隐藏帧", framesBeforePicker, frameCallbackCount)
            assertTrue("startActivity 触发瞬间面板必须仍可见以保留可见悬浮窗豁免", panelVisibleDuringStartActivity)
            assertTrue("跳板 onCreate 回调 markLaunched 后应立即瞬隐面板", panelHiddenAfterMarkLaunched)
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
            assertTrue(
                "重复设置同一 windowState 不得写日志",
                stateLogs.none { it.contains("windowState:") }
            )
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_BUBBLE)
            assertTrue(
                "windowState 变化必须写脱敏状态转移日志",
                stateLogs.contains("windowState: TEMP_HIDDEN -> VISIBLE_BUBBLE")
            )
        } finally {
            FloatingImagePickerActivity.callbackRegistry.clearForTest()
            FloatingService.setWindowState(FloatingService.WindowState.STOPPED)
            unmockkObject(FloatingImagePickerActivity.Companion)
            unmockkStatic(Choreographer::class)
            unmockkStatic(Settings::class)
            unmockkStatic(Log::class)
        }
    }

    @Test
    fun `media projection path handles consent cancel, trampoline launch timeout, and revoke after grant without deadlocking`() = runTest {
        mockkStatic(Log::class)
        mockkStatic(Settings::class)
        mockkStatic(Choreographer::class)
        mockkObject(ScreenCaptureConsentActivity.Companion)
        try {
            every { Log.w(any(), any<String>()) } returns 0
            every { Log.e(any(), any<String>()) } returns 0
            every { Settings.canDrawOverlays(any()) } returns true
            // JVM 单测无真实 Context：getString 映射为稳定占位，仅用于断言「提示了一次」而不锁定文案
            every { ScreenCaptureConsentActivity.buildLaunchIntent(any(), any()) } answers {
                val tok = secondArg<String>()
                mockk<Intent>(relaxed = true) {
                    every { getStringExtra(ScreenCaptureConsentActivity.EXTRA_REQUEST_TOKEN) } returns tok
                }
            }

            val choreographer = mockk<Choreographer>()
            val pendingFrameCallbacks = mutableListOf<Choreographer.FrameCallback>()
            every { Choreographer.getInstance() } returns choreographer
            every { choreographer.postFrameCallback(any()) } answers { pendingFrameCallbacks.add(firstArg()) }
            every { choreographer.removeFrameCallback(any()) } answers {
                pendingFrameCallbacks.remove(firstArg<Choreographer.FrameCallback>())
            }

            val host = mockk<OverlayWindowHost>(relaxed = true)
            every { host.dp(any()) } answers { firstArg<Int>() * 3 }
            every { host.screenWidth() } returns 1080
            every { host.screenHeight() } returns 2400
            every { host.animatorDisabled() } returns true
            every { host.attach(any(), any(), any()) } returns OverlayAttach.ATTACHED
            every { host.updateLayout(any(), any(), any()) } returns true

            var bubbleVisible = false
            val bubble = mockk<OverlayBubbleWindow>(relaxed = true)
            every { bubble.attach() } answers {
                bubbleVisible = true
                OverlayAttach.ATTACHED
            }
            every { bubble.isPresent } returns true
            every { bubble.isVisible } answers { bubbleVisible }
            every { bubble.isHiddenForScreenshotState } returns false
            every { bubble.hideForPanel() } answers { bubbleVisible = false }
            every { bubble.makeVisible() } answers { bubbleVisible = true }
            every { bubble.hideForScreenshot() } answers { bubbleVisible = false }
            every { bubble.restoreAfterScreenshot(any()) } answers {
                if (firstArg<Boolean>()) bubbleVisible = true
            }
            every { bubble.restoreAfterTempHidden() } answers { bubbleVisible = true }
            every { bubble.hideForTempHidden() } answers { bubbleVisible = false }

            var panelShowing = false
            var panelHiding = false
            var panelHiddenForScreenshot = false
            val panel = mockk<OverlayPanelWindow>(relaxed = true)
            every { panel.ensureCreated() } returns OverlayAttach.ALREADY_ATTACHED
            every { panel.isShowing } answers { panelShowing }
            every { panel.isHiding } answers { panelHiding }
            every { panel.isHiddenForScreenshotState } answers { panelHiddenForScreenshot }
            every { panel.isOnScreen } answers { panelShowing || panelHiddenForScreenshot }
            every { panel.present(any()) } answers {
                panelShowing = true
                panelHiddenForScreenshot = false
                true
            }
            every { panel.hideForScreenshot() } answers {
                if (panelShowing) {
                    panelShowing = false
                    panelHiddenForScreenshot = true
                }
            }
            every { panel.restoreFromScreenshot(any()) } answers {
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
            every { panel.hideInstantly() } answers {
                panelShowing = false
                panelHiding = false
                panelHiddenForScreenshot = false
            }
            every { panel.fadeOut(any()) } answers {
                panelShowing = false
                panelHiding = false
                panelHiddenForScreenshot = false
                firstArg<() -> Unit>().invoke()
                true
            }

            FloatingService.resetStopActionCount()
            FloatingService.setWindowState(FloatingService.WindowState.STOPPED)

            val screenshotEvents = mutableListOf<Boolean>()
            val screenshotFailureMessages = mutableListOf<String>()
            val renderer = mockk<OverlayContentRenderer>(relaxed = true) {
                every { onScreenshotCaptureStateChanged(any()) } answers {
                    screenshotEvents.add(firstArg())
                }
                every { onScreenshotCaptureFailed(any()) } answers {
                    screenshotFailureMessages.add(firstArg())
                }
            }

            // captureEnabled=false：shouldUseAccessibilityFastScreenshot 恒为 false，强制走 MediaProjection 分流路径
            val settingsPort = mockk<SettingsStorePort>(relaxed = true) {
                every { panelWidth } returns 0
                every { panelHeight } returns 0
                every { bubbleSizeDp } returns 56
                every { panelBackdropOpacityPercent } returns 90
                every { autoCollapseOutside } returns false
                every { captureEnabled } returns false
                every { accessibilityDisclosureVersion } returns AppConfig.CAPTURE_DISCLOSURE_VERSION
            }
            val captureRuntimePort = mockk<CaptureRuntimePort>(relaxed = true)

            val serviceDispatcher = UnconfinedTestDispatcher(testScheduler)
            val service = spyk(FloatingService())
            every { service.applicationContext } returns service
            every { service.packageName } returns "com.lovebrain.app"
            every { service.stopSelf() } returns Unit
            every { service.getString(any()) } returns "str"

            fun injectField(name: String, value: Any) {
                FloatingService::class.java.getDeclaredField(name).apply {
                    isAccessible = true
                    set(service, value)
                }
            }
            injectField("settings\$delegate", lazyOf(settingsPort))
            injectField("captureRuntime\$delegate", lazyOf(captureRuntimePort))
            injectField("screenshotCapture\$delegate", lazyOf(mockk<ScreenshotCapturePort>(relaxed = true)))
            injectField("privateMediaStore\$delegate", lazyOf(mockk<PrivateMediaStorePort>(relaxed = true)))
            injectField("renderer\$delegate", lazyOf(renderer))
            injectField("scope", CoroutineScope(SupervisorJob() + serviceDispatcher))
            injectField("host", host)
            injectField("bubble", bubble)
            injectField("panel", panel)

            fun invokePrivate(name: String) {
                FloatingService::class.java.getDeclaredMethod(name).apply {
                    isAccessible = true
                    invoke(service)
                }
            }

            fun readField(name: String): Any? =
                FloatingService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

            fun drainChoreographerFrames() {
                while (pendingFrameCallbacks.isNotEmpty()) {
                    pendingFrameCallbacks.removeAt(0).doFrame(0L)
                }
            }

            fun showPanel() {
                FloatingService::class.java.getDeclaredMethod(
                    "showPanel",
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType
                ).apply {
                    isAccessible = true
                    invoke(service, false, true)
                }
            }

            // 打开面板（未瞬隐）作为三条用例的共同起点
            invokePrivate("showBubble")
            showPanel()
            drainChoreographerFrames()
            assertEquals(FloatingService.WindowState.VISIBLE_PANEL, FloatingService.windowState)

            // ── 用例 A：用户取消授权（返回键 / 拒绝）→ 不报失败、不瞬隐、解锁、面板原样 ──
            every { service.startActivity(any()) } answers {
                val token = firstArg<Intent>().getStringExtra(ScreenCaptureConsentActivity.EXTRA_REQUEST_TOKEN)
                ScreenCaptureConsentActivity.consentRegistry.markLaunched(token)
                ScreenCaptureConsentActivity.consentRegistry.deliver(token, ScreenCaptureConsentResult.Cancelled)
            }
            invokePrivate("captureScreenshot")
            assertEquals("取消授权必须成对上锁/解锁", listOf(true, false), screenshotEvents)
            assertTrue("取消授权不得提示失败", screenshotFailureMessages.isEmpty())
            assertTrue("取消授权后面板必须原样可见", panelShowing)
            assertFalse("取消授权不得瞬隐面板", panelHiddenForScreenshot)
            assertNull("取消授权后 screenshotJob 必须清空", readField("screenshotJob"))
            assertEquals(0, ScreenCaptureConsentActivity.consentRegistry.pendingCount())
            assertEquals(0, MediaProjectionCaptureService.resultRegistry.pendingCount())

            // ── 用例 B：跳板拉起超时（ROM 静默丢弃 startActivity）→ 解锁、仅提示一次、面板仍可见 ──
            every { service.startActivity(any()) } returns Unit
            invokePrivate("captureScreenshot")
            advanceTimeBy(10_500L)
            assertEquals(listOf(true, false, true, false), screenshotEvents)
            assertEquals("拉起超时必须恰好提示一次", listOf("str"), screenshotFailureMessages)
            assertTrue("拉起超时后必须恢复面板展示", panelShowing)
            assertFalse(panelHiddenForScreenshot)
            assertNull(readField("screenshotJob"))
            assertEquals(0, ScreenCaptureConsentActivity.consentRegistry.pendingCount())

            // ── 用例 C1：Granted 后等待隐藏帧期间 tempHide() → 撤销 capture 槽位、保持 TEMP_HIDDEN、不永锁 ──
            var grantedCaptureToken: String? = null
            every { service.startActivity(any()) } answers {
                val token = firstArg<Intent>().getStringExtra(ScreenCaptureConsentActivity.EXTRA_REQUEST_TOKEN)
                val cap = "cap-temp-hide"
                grantedCaptureToken = cap
                MediaProjectionCaptureService.resultRegistry.prepareSlot(cap)
                ScreenCaptureConsentActivity.consentRegistry.markLaunched(token)
                ScreenCaptureConsentActivity.consentRegistry.deliver(
                    token,
                    ScreenCaptureConsentResult.Granted(cap)
                )
            }
            invokePrivate("captureScreenshot")
            assertEquals("瞬隐期间必须保持上锁", listOf(true, false, true, false, true), screenshotEvents)
            assertTrue("授权通过后必须先瞬隐面板", panelHiddenForScreenshot)
            assertTrue(MediaProjectionCaptureService.resultRegistry.isActive(grantedCaptureToken!!))

            invokePrivate("tempHide")
            assertEquals(FloatingService.WindowState.TEMP_HIDDEN, FloatingService.windowState)
            assertEquals(FloatingService.WindowState.VISIBLE_PANEL, FloatingService.preHiddenState)
            drainChoreographerFrames()
            advanceTimeBy(400L)
            assertEquals(listOf(true, false, true, false, true, false), screenshotEvents)
            assertFalse("tempHide 必须撤销 capture 槽位", MediaProjectionCaptureService.resultRegistry.isActive(grantedCaptureToken!!))
            assertEquals("撤销后不得残留 pending 槽位", 0, MediaProjectionCaptureService.resultRegistry.pendingCount())
            assertEquals("tempHide 后状态必须保持 TEMP_HIDDEN，不得被恢复逻辑顶回", FloatingService.WindowState.TEMP_HIDDEN, FloatingService.windowState)
            assertFalse("TEMP_HIDDEN 下不得把面板亮回来", panelShowing)
            assertFalse(panelHiddenForScreenshot)
            assertNull("撤销后 screenshotJob 必须清空，不得永锁", readField("screenshotJob"))

            // ── 用例 C2：Granted 后等待隐藏帧期间 hidePanel() → cancelCapture、状态保持 VISIBLE_BUBBLE、不永锁 ──
            FloatingService.setWindowState(FloatingService.WindowState.VISIBLE_BUBBLE)
            showPanel()
            drainChoreographerFrames()
            every { service.startActivity(any()) } answers {
                val token = firstArg<Intent>().getStringExtra(ScreenCaptureConsentActivity.EXTRA_REQUEST_TOKEN)
                val cap = "cap-hide-panel"
                grantedCaptureToken = cap
                MediaProjectionCaptureService.resultRegistry.prepareSlot(cap)
                ScreenCaptureConsentActivity.consentRegistry.markLaunched(token)
                ScreenCaptureConsentActivity.consentRegistry.deliver(
                    token,
                    ScreenCaptureConsentResult.Granted(cap)
                )
            }
            val eventsBeforeHidePanel = screenshotEvents.size
            invokePrivate("captureScreenshot")
            assertTrue(panelHiddenForScreenshot)
            assertTrue(MediaProjectionCaptureService.resultRegistry.isActive(grantedCaptureToken!!))

            invokePrivate("hidePanel")
            drainChoreographerFrames()
            advanceTimeBy(400L)
            assertEquals("hidePanel 后必须成对解锁", eventsBeforeHidePanel + 2, screenshotEvents.size)
            assertEquals(false, screenshotEvents.last())
            assertFalse("hidePanel 必须撤销 capture 槽位", MediaProjectionCaptureService.resultRegistry.isActive(grantedCaptureToken!!))
            assertEquals(FloatingService.WindowState.VISIBLE_BUBBLE, FloatingService.windowState)
            assertTrue("hidePanel 后悬浮球应亮回", bubbleVisible)
            assertNull(readField("screenshotJob"))
            assertEquals(0, MediaProjectionCaptureService.resultRegistry.pendingCount())
            assertEquals(0, ScreenCaptureConsentActivity.consentRegistry.pendingCount())
        } finally {
            FloatingService.setWindowState(FloatingService.WindowState.STOPPED)
            unmockkObject(ScreenCaptureConsentActivity.Companion)
            unmockkStatic(Choreographer::class)
            unmockkStatic(Settings::class)
            unmockkStatic(Log::class)
        }
    }
}
