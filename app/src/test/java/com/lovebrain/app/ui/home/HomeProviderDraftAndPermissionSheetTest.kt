package com.lovebrain.app.ui.home

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.ChatStyleRepository
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.SelectChatStyleUseCase
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.home.CaptureConfirmSheetMode
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeSheetMode
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.WeeklySummary
import com.lovebrain.app.viewmodel.HomeViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 供应商表单测连与悬浮窗权限引导抽屉经真实 `HomeViewModel` 验证（纯 JVM）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeProviderDraftAndPermissionSheetTest {

    private lateinit var mainDispatcher: TestDispatcher

    private val providers: ProviderRepository = mockk()
    /** 供应商快照的可变真源：VM 在 init 里就订阅了 configurations，用例改这个流的值，走真实的「快照变更 → 状态更新」路径。 */
    private val providerSnapshots: MutableStateFlow<ProviderSnapshot> = MutableStateFlow(ProviderSnapshot())
    private val captureSettings: MutableStateFlow<CaptureSettings> = MutableStateFlow(CaptureSettings())
    private val permissions: MutableStateFlow<PermissionSnapshot> = MutableStateFlow(PermissionSnapshot())
    private val windowState: MutableStateFlow<AssistantWindowState> = MutableStateFlow(AssistantWindowState.STOPPED)
    private var starts = 0
    private var disableCaptureCalls = 0
    private var supportsScreenshotCapture = true
    private var captureDiagnostics = CaptureRuntimeDiagnostics()
    private val captureRepo: CaptureRepository = mockk()
    private val assistantService: AssistantServicePort = mockk()
    private lateinit var viewModel: HomeViewModel

    /**
     * 接住击穿 viewModelScope 的异常：项目锁定的 kotlinx-coroutines-test 1.8.1 里 `TestScheduler` 没有公开
     * `uncaughtExceptions`（1.9.0 才公开），而 `Dispatchers.setMain` 的测试 Main 只是原样转发、不收集异常，
     * 未捕获异常最终落到当前线程的 [Thread.UncaughtExceptionHandler]（线程专属的优先于 androidx.test 装的默认处理器）。
     * 装在测试线程上，任何用例漏出的异常都进这个列表，由 [tearDown] 统一判红。
     */
    private val uncaught = mutableListOf<Throwable>()
    private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null
    private val uncaughtCatcher = Thread.UncaughtExceptionHandler { _, t -> uncaught += t }

    private val providerId = ProviderId("prov_1")
    private val modelId = ModelId("model_internal_uuid")

    @Before
    fun setUp() {
        previousUncaughtHandler = Thread.currentThread().uncaughtExceptionHandler
        Thread.currentThread().uncaughtExceptionHandler = uncaughtCatcher
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        every { providers.configurations } returns providerSnapshots
        every { captureRepo.settings } returns captureSettings
        coEvery { captureRepo.save(any()) } answers {
            val next = firstArg<CaptureSettings>()
            captureSettings.value = next
            CommitResult.Success
        }
        every { assistantService.permissions } returns permissions
        every { assistantService.windowState } returns windowState
        // 权限由用例直接写 permissions 流模拟「去系统设置授权后返回」；refreshPermissions 本身是同步非挂起调用
        every { assistantService.refreshPermissions() } returns Unit
        every { assistantService.start() } answers { starts++; true }
        every { assistantService.stop() } returns Unit
        every { assistantService.disableCaptureServiceIfRunning() } answers { disableCaptureCalls++; true }
        viewModel = HomeViewModel(
            knowledge = mockk<KnowledgeRepository> { every { observeSnapshot() } returns flowOf(KnowledgeSnapshot()) },
            personContext = mockk<PersonContextRepository> { every { selectedPerson } returns MutableStateFlow(null) },
            providers = providers,
            capture = captureRepo,
            inspiration = mockk<InspirationRepository> { every { state } returns flowOf(InspirationState()) },
            usage = mockk<UsageRepository> {
                every { usage } returns flowOf(UsageSummary())
                every { weeklySummary() } returns flowOf(WeeklySummary())
                every { entries(any()) } returns flowOf(emptyList())
            },
            themeRepository = mockk<ThemeRepository> { every { selectedTheme } returns MutableStateFlow(ThemeId.ROSE) },
            chatStyleRepository = mockk<ChatStyleRepository> { every { chatStyle } returns MutableStateFlow(ChatStyle.DEFAULT) },
            selectTheme = mockk<SelectThemeUseCase>(),
            selectChatStyle = mockk<SelectChatStyleUseCase>(),
            assistantService = assistantService,
            captureRuntime = mockk<CaptureRuntimePort> {
                every { diagnostics() } answers { captureDiagnostics }
                every { supportsScreenshotCapture() } answers { supportsScreenshotCapture }
            }
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        Thread.currentThread().uncaughtExceptionHandler = previousUncaughtHandler
        assertTrue("有用例让异常击穿了协程作用域：${uncaught.map { it.toString() }}", uncaught.isEmpty())
    }
    /** 击穿 viewModelScope 的异常必须为 0：探测 / 保存的故障要翻成 UI 错误态，而不是杀掉进程。 */
    private fun assertNoUncaughtCoroutineException() {
        assertTrue("未捕获异常会直接杀掉进程：${uncaught.map { it.toString() }}", uncaught.isEmpty())
    }

    private fun drain() {
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    private fun editing(): ProviderEditorState.Editing =
        viewModel.uiState.value.providerEditor as ProviderEditorState.Editing

    /** 让快照里出现一家已保存的供应商，再经真实的 EditProvider 打开它的表单。 */
    private fun openEditorWithDraft(draft: ProviderConfig) {
        providerSnapshots.value = ProviderSnapshot(listOf(draft), providerId)
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(providerId))
    }

    // ═══════════ 表单草稿测连 ═══════════

    @Test
    fun `a new provider starts with a complete chat completions endpoint as the default`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        // 过去默认值是 https://api.deepseek.com/v1：直接保存后生成 POST 过去必 404
        assertEquals("https://api.deepseek.com/v1/chat/completions", editing().draft.endpoint)
    }

    @Test
    fun `testing a never-saved draft verifies the draft itself instead of reading storage`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        viewModel.dispatch(HomeIntent.UpdateProviderDraft(editing().draft.copy(name = "我的中转")))
        coEvery { providers.verify(any(), any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.openai.com/v1/chat/completions")

        viewModel.dispatch(HomeIntent.VerifyDraftModel(editing().draft.activeModelId))
        drain()

        // 仓库收到的是草稿上的地址、Key、真实模型名与这家供应商的 id——不是去库里查
        coVerify {
            providers.verify(
                endpoint = "https://api.deepseek.com/v1/chat/completions",
                apiKey = "",
                modelName = "deepseek-chat",
                providerId = editing().draft.id
            )
        }
    }

    @Test
    fun `the model sent for verification is the real model name not the internal model id`() {
        drain()
        // 模型 id 是仓库内部身份（改名也不换 id），发给服务端的必须是 name
        val draft = ProviderConfig(
            id = providerId, name = "我的中转", endpoint = "https://api.openai.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "moonshot-v1-8k")),
            activeModelId = modelId
        )
        openEditorWithDraft(draft)
        coEvery { providers.verify(any(), any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.openai.com/v1/chat/completions")

        viewModel.dispatch(HomeIntent.VerifyDraftModel(modelId))
        drain()

        coVerify { providers.verify(any(), any(), modelName = "moonshot-v1-8k", providerId = providerId) }
    }

    @Test
    fun `a successful verification writes the resolved endpoint back into the draft`() {
        drain()
        val draft = ProviderConfig(
            id = providerId, name = "我的中转", endpoint = "https://api.openai.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        openEditorWithDraft(draft)
        coEvery { providers.verify(any(), any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.openai.com/v1/chat/completions")

        viewModel.dispatch(HomeIntent.VerifyDraftModel(modelId))
        drain()

        // 用户看得见地址被补全成了什么，随后保存落盘的也就是它
        assertEquals("https://api.openai.com/v1/chat/completions", editing().draft.endpoint)
        assertTrue("测通的模型应标记为已验证", editing().draft.models.single().verified)
    }

    @Test
    fun `a failed verification leaves the draft untouched and reports the failure`() {
        drain()
        val draft = ProviderConfig(
            id = providerId, name = "我的中转", endpoint = "https://api.openai.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        openEditorWithDraft(draft)
        coEvery { providers.verify(any(), any(), any(), any()) } returns
            ConnectionTestResult(success = false, message = "API Key 无效，请检查密钥")

        viewModel.dispatch(HomeIntent.VerifyDraftModel(modelId))
        drain()

        assertEquals("https://api.openai.com/v1", editing().draft.endpoint)
        assertFalse(editing().draft.models.single().verified)
        assertTrue("验证进行中不得残留", viewModel.uiState.value.verifyingModelIds.isEmpty())
    }

    @Test
    fun `closing the editor makes a late verification result a no-op`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val target = editing().draft.activeModelId
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            gate.await()
            ConnectionTestResult(success = true, resolvedUrl = "https://api.deepseek.com/v1/chat/completions")
        }

        viewModel.dispatch(HomeIntent.VerifyDraftModel(target))
        drain()
        // 探测期间用户关掉表单
        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        drain()
        gate.complete(Unit)
        drain()

        // 表单已关，回写不得把一张已关闭的表单重新撑开
        assertEquals(ProviderEditorState.Closed, viewModel.uiState.value.providerEditor)
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
    }

    @Test
    fun `switching to another provider while a verification is in flight never writes the old endpoint into the new draft`() {
        drain()
        val first = ProviderConfig(
            id = providerId, name = "第一家", endpoint = "https://first.example.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        val second = ProviderConfig(
            id = ProviderId("prov_2"), name = "第二家", endpoint = "https://second.example.com/v1",
            credentialRef = CredentialRef("secure:prov_2"),
            models = listOf(ModelConfig(id = ModelId("model_2"), name = "moonshot-v1-8k")),
            activeModelId = ModelId("model_2")
        )
        providerSnapshots.value = ProviderSnapshot(listOf(first, second), providerId)
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(providerId))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            gate.await()
            ConnectionTestResult(success = true, resolvedUrl = "https://first.example.com/v1/chat/completions")
        }

        // 第一家的探测还在途，用户关掉表单、打开了第二家
        viewModel.dispatch(HomeIntent.VerifyDraftModel(modelId))
        drain()
        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        viewModel.dispatch(HomeIntent.EditProvider(ProviderId("prov_2")))
        gate.complete(Unit)
        drain()

        // 旧探测带回的是第一家的地址：不得写进第二家的表单，也不得把第二家的模型标成已验证
        val open = editing()
        assertEquals(ProviderId("prov_2"), open.draft.id)
        assertEquals("https://second.example.com/v1", open.draft.endpoint)
        assertFalse("别家测通的结果不得标到这家头上", open.draft.models.single().verified)
    }

    // ═══════════ 探测抛异常：不得击穿进程，也不得把「检测中」永久卡住 ═══════════

    /**
     * How it breaks red：把 `runVerification` 的 `catch (e: Exception)` 删掉（回到只有 CancellationException 的旧实现）
     * ⇒ probe 抛出的异常击穿 viewModelScope，落到测试线程的未捕获异常处理器，`uncaught` 非空、第一句断言直接红。
     */
    @Test
    fun `a probe that throws is reported as a visible failure instead of crashing the process`() {
        drain()
        val (effects, stopCollecting) = collectEffects()
        try {
            viewModel.dispatch(HomeIntent.EditProvider(null))
            val draft = editing().draft
            coEvery { providers.verify(any(), any(), any(), any()) } throws
                IllegalStateException("本机安全存储不可用")

            viewModel.dispatch(HomeIntent.VerifyDraftModel(draft.activeModelId))
            drain()

            assertNoUncaughtCoroutineException()
            assertTrue("探测异常后不得残留「检测中」", viewModel.uiState.value.verifyingModelIds.isEmpty())
            // 草稿原样保留：失败的是探测，不是表单内容
            assertEquals(draft, editing().draft)
            assertEquals(1, effects.count { it is HomeEffect.ShowMessage && it.message.contains("连接验证失败") })
        } finally {
            stopCollecting()
        }
    }

    // ═══════════ 问题：并发测连互相覆盖（单值 verifyingModelId） ═══════════

    /** 一张带两个模型的表单：两个模型的探测各自挂在自己的闸门上。 */
    private fun openEditorWithTwoModels(): Pair<ModelId, ModelId> {
        val first = ModelId("model_a")
        val second = ModelId("model_b")
        providerSnapshots.value = ProviderSnapshot(
            listOf(
                ProviderConfig(
                    id = providerId, name = "我的中转", endpoint = "https://api.example.com/v1",
                    credentialRef = CredentialRef("secure:prov_1"),
                    models = listOf(
                        ModelConfig(id = first, name = "gpt-4o-mini"),
                        ModelConfig(id = second, name = "moonshot-v1-8k")
                    ),
                    activeModelId = first
                )
            ),
            providerId
        )
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(providerId))
        return first to second
    }

    /**
     * How it breaks red：把 [HomeViewModel] 的按模型在途集合换回单值 `verifyingModelId`
     * ⇒ 点第二个模型的测连后第一个模型立刻掉出「检测中」，第一发探测的 gate 放行后 verified 仍为 false。
     */
    @Test
    fun `two models can be verified concurrently and both results land`() {
        val (first, second) = openEditorWithTwoModels()
        val firstGate = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), eq("gpt-4o-mini"), any()) } coAnswers {
            firstGate.await()
            ConnectionTestResult(success = true, resolvedUrl = "https://api.example.com/v1/chat/completions")
        }
        coEvery { providers.verify(any(), any(), eq("moonshot-v1-8k"), any()) } coAnswers {
            secondGate.await()
            ConnectionTestResult(success = false, message = "API Key 无效，请检查密钥")
        }

        viewModel.dispatch(HomeIntent.VerifyDraftModel(first))
        drain()
        viewModel.dispatch(HomeIntent.VerifyDraftModel(second))
        drain()

        // 两颗按钮同时在检测中：后点的没有把先点的顶掉
        assertEquals(setOf(first, second), viewModel.uiState.value.verifyingModelIds)

        // 先放的先落位，只动自己那一格
        firstGate.complete(Unit)
        drain()
        assertEquals("只剩第二个还在检测中", setOf(second), viewModel.uiState.value.verifyingModelIds)
        val models = editing().draft.models
        assertTrue("第一个测通应标为已验证", models.first { it.id == first }.verified)
        assertFalse("第二个还没回来，不得被别人的结果带上", models.first { it.id == second }.verified)

        secondGate.complete(Unit)
        drain()
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
        assertFalse("第二个测连失败，不标已验证", editing().draft.models.first { it.id == second }.verified)
        assertTrue("第一个的结果不被第二个覆盖", editing().draft.models.first { it.id == first }.verified)
    }

    /** 同一模型连点两次：第一发作废并被取消，只有最新一发的结果算数。 */
    @Test
    fun `re-tapping the same model cancels the earlier probe and only the latest result counts`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val target = editing().draft.activeModelId
        val staleGate = CompletableDeferred<Unit>()
        var calls = 0
        var staleProbeWasCancelled = false
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            if (++calls == 1) {
                try {
                    staleGate.await() // 第一发：挂在闸门上，等被取消
                } catch (e: CancellationException) {
                    staleProbeWasCancelled = true
                    throw e
                }
                ConnectionTestResult(success = true, resolvedUrl = "https://stale.example.com/v1/chat/completions")
            } else {
                ConnectionTestResult(success = false, message = "API Key 无效，请检查密钥")
            }
        }

        viewModel.dispatch(HomeIntent.VerifyDraftModel(target))
        drain()
        viewModel.dispatch(HomeIntent.VerifyDraftModel(target))
        // 第二发的 mock 不挂起：drain 里当场跑完，走之前在途集合不会保留任何一格
        drain()
        assertTrue("最新一发跑完后不得残留检测中", viewModel.uiState.value.verifyingModelIds.isEmpty())
        // 连点真正掐断了上一发探测的 HTTP，而不是只作废它的回写资格
        assertTrue("同一模型连点后旧探测协程应被取消", staleProbeWasCancelled)
        // 第一发被取消：即便它的闸门事后放行，也没有任何东西可回写
        staleGate.complete(Unit)
        drain()
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
        // 最新一发失败 ⇒ 不得标已验证：按模型粒度的 verified 是 UI 唯一消费的验证结果
        assertFalse("最新一发失败 ⇒ 不得标已验证", editing().draft.models.single().verified)
        assertEquals("被取消那发带回的地址不得写进草稿", "https://api.deepseek.com/v1/chat/completions", editing().draft.endpoint)
    }

    /** 关表单真正取消在途探测，而不是只作废回写资格后让 HTTP 白跑。 */
    @Test
    fun `closing the editor cancels the in-flight probe`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val never = CompletableDeferred<Unit>()
        var probeWasCancelled = false
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            try {
                never.await()
            } catch (e: CancellationException) {
                probeWasCancelled = true
                throw e
            }
            ConnectionTestResult(success = true)
        }

        viewModel.dispatch(HomeIntent.VerifyDraftModel(editing().draft.activeModelId))
        drain()
        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        drain()

        assertTrue("关表单后探测协程应被取消", probeWasCancelled)
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
    }

    // ═══════════ 问题：Provider 保存无防重入 ═══════════

    /**
     * How it breaks red：去掉 `saveProviderDraft` 的 `if (editing.saving) return` 门闩
     * ⇒ 两发「保存」各起一个协程，`providers.save` 被调 2 次。
     */
    @Test
    fun `tapping save twice while the first save is in flight writes only once`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        viewModel.dispatch(HomeIntent.UpdateProviderDraft(editing().draft.copy(name = "我的中转")))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.save(any(), any()) } coAnswers {
            gate.await()
            CommitResult.Success
        }

        // 保存还没落盘（gate 未放行），用户又点了一次保存
        viewModel.dispatch(HomeIntent.SaveProvider)
        drain()
        assertTrue("保存进行中应可见为 saving", editing().saving)
        viewModel.dispatch(HomeIntent.SaveProvider)
        drain()
        coVerify(exactly = 1) { providers.save(any(), any()) }

        gate.complete(Unit)
        drain()
        assertEquals(ProviderEditorState.Closed, viewModel.uiState.value.providerEditor)
    }

    /** 保存期间表单只读：此时打的字不得进入草稿，否则「保存完成后刚改的字被吞」或反过来被旧草稿覆盖。 */
    @Test
    fun `draft edits while saving are rejected rather than silently swallowed after the save`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val atSaveTime = editing().draft.copy(name = "点保存时的名字")
        viewModel.dispatch(HomeIntent.UpdateProviderDraft(atSaveTime))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.save(any(), any()) } coAnswers { gate.await(); CommitResult.Failure("写入失败") }

        viewModel.dispatch(HomeIntent.SaveProvider)
        drain()
        viewModel.dispatch(HomeIntent.UpdateProviderDraft(atSaveTime.copy(name = "保存中偷偷改的名字")))
        drain()

        assertEquals("保存中不得改草稿", atSaveTime, editing().draft)
        gate.complete(Unit)
        drain()

        val after = editing()
        assertEquals("失败后草稿必须是落盘的那一份", atSaveTime, after.draft)
        assertFalse("失败后必须解除保存中标记，否则再也保存不了", after.saving)
        assertEquals("写入失败", after.error)
    }

    /** 保存期间用户已关掉表单：迟到的失败结果不得把表单重新撑开。 */
    @Test
    fun `a late save failure after the form was closed does not reopen it`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.save(any(), any()) } coAnswers { gate.await(); CommitResult.Failure("写入失败") }
        viewModel.dispatch(HomeIntent.SaveProvider)
        drain()

        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        drain()
        gate.complete(Unit)
        drain()

        assertEquals(ProviderEditorState.Closed, viewModel.uiState.value.providerEditor)
    }

    /**
     * How it breaks red：把成功分支改回无条件的 `closeProviderEditor()`
     * ⇒ 保存期间换开的那张新表单被迟到的成功结果误关。
     */
    @Test
    fun `a late save success after switching to another provider keeps the newly opened form`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val savedId = editing().draft.id
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.save(any(), any()) } coAnswers { gate.await(); CommitResult.Success }
        viewModel.dispatch(HomeIntent.SaveProvider)
        drain()

        // 第一张表单还在落盘，用户已经关掉它、打开了「新建」——拿到的是另一张表
        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val newForm = editing()
        assertFalse("新表单不是保存中的那一张", newForm.saving)
        assertTrue(newForm.draft.id != savedId)
        gate.complete(Unit)
        drain()

        val open = editing()
        assertEquals("迟到的成功不得关掉用户刚打开的表单", newForm, open)
        coVerify(exactly = 1) { providers.save(any(), any()) }
    }

    /** 保存期间关掉表单：迟到的成功结果是空操作，不得把表单重新撑开。 */
    @Test
    fun `a late save success after the form was closed does not reopen it`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.save(any(), any()) } coAnswers { gate.await(); CommitResult.Success }
        viewModel.dispatch(HomeIntent.SaveProvider)
        drain()

        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        drain()
        gate.complete(Unit)
        drain()

        assertEquals(ProviderEditorState.Closed, viewModel.uiState.value.providerEditor)
    }

    // ═══════════ 删除供应商 ═══════════

    /** 删的正是手上这张表单：删完必须关掉它，否则留一张幽灵表单，再点保存会把已删供应商原样建回来。 */
    @Test
    fun `deleting the provider being edited closes its form`() {
        val draft = ProviderConfig(
            id = providerId, name = "我的中转", endpoint = "https://api.example.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        openEditorWithDraft(draft)
        coEvery { providers.remove(providerId) } returns CommitResult.Success

        viewModel.dispatch(HomeIntent.DeleteProvider(providerId))
        drain()

        assertEquals(ProviderEditorState.Closed, viewModel.uiState.value.providerEditor)
    }

    /** 删除失败：表单留在原地并给出原因，用户没有丢掉任何东西。 */
    @Test
    fun `a failed delete keeps the form open and reports the failure`() {
        val draft = ProviderConfig(
            id = providerId, name = "我的中转", endpoint = "https://api.example.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        openEditorWithDraft(draft)
        val (effects, stopCollecting) = collectEffects()
        try {
            coEvery { providers.remove(providerId) } returns CommitResult.Failure("删除失败")

            viewModel.dispatch(HomeIntent.DeleteProvider(providerId))
            drain()

            assertEquals("删除失败不得关表单", providerId, editing().draft.id)
            assertEquals(1, effects.count { it is HomeEffect.ShowMessage && it.message == "删除失败" })
        } finally {
            stopCollecting()
        }
    }

    // ═══════════ 列表卡「测试连接」在途态 ═══════════

    /**
     * How it breaks red：把 [HomeViewModel.verifyProviderModel] 的在途登记去掉
     * ⇒ 列表入口测连期间 `verifyingModelIds` 恒为空，按钮永不禁用。
     */
    @Test
    fun `testing from the provider card marks the active model as verifying until the probe settles`() {
        val draft = ProviderConfig(
            id = providerId, name = "我的中转", endpoint = "https://api.example.com/v1",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        openEditorWithDraft(draft)
        // 列表态才有卡片按钮：先关表单回到列表，再按列表入口派发
        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            gate.await()
            ConnectionTestResult(success = true, resolvedUrl = "https://api.example.com/v1/chat/completions")
        }
        viewModel.dispatch(HomeIntent.VerifyProviderModel(providerId, modelId))
        drain()
        // 探测挂在闸门上：在途期间按钮必须处于禁用态所依据的集合里
        assertEquals(setOf(modelId), viewModel.uiState.value.verifyingModelIds)

        gate.complete(Unit)
        drain()
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
        // 列表入口测的是已落盘的那份，不经过草稿，也不回写任何东西
        coVerify(exactly = 1) { providers.verify(any(), apiKey = "", modelName = "gpt-4o-mini", providerId = providerId) }
    }

    // ═══════════ 权限引导抽屉自消 ═══════════

    private fun blockOnOverlayPermission() {
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        val state = viewModel.uiState.value
        assertEquals(AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION), state.assistant)
        assertEquals(HomeSheetMode.OverlayPermission, state.activeSheet)
    }

    @Test
    fun `granting the overlay permission dismisses the guide sheet and resets the blocked state`() {
        blockOnOverlayPermission()
        assertTrue("弹层打开时首页处于模态锁", viewModel.uiState.value.hasOpenModal)

        // 用户去系统设置授权后返回本页：onResume → RefreshPermissions → 权限流变 true
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()

        val state = viewModel.uiState.value
        assertEquals("授权后引导抽屉必须自己收起", HomeSheetMode.None, state.activeSheet)
        assertFalse(state.hasOpenModal)
        assertEquals("等待授权的临时态复位", AssistantState.Idle, state.assistant)
    }

    private fun collectEffects(): Pair<MutableList<HomeEffect>, () -> Unit> {
        val effects = mutableListOf<HomeEffect>()
        val job = CoroutineScope(mainDispatcher + SupervisorJob()).launch {
            viewModel.effects.collect { effects += it }
        }
        drain()
        return effects to { job.cancel() }
    }

    @Test
    fun `cancelling checking stops the service and ignores the in-flight window state`() {
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        assertEquals(AssistantState.Checking, viewModel.uiState.value.assistant)
        assertEquals(1, starts)

        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        assertEquals(AssistantState.Idle, viewModel.uiState.value.assistant)
        assertEquals(1, starts)
        coVerify(exactly = 1) { assistantService.stop() }

        windowState.value = AssistantWindowState.VISIBLE_BUBBLE
        drain()
        assertEquals(AssistantState.Idle, viewModel.uiState.value.assistant)
        assertEquals(1, starts)
        coVerify(exactly = 2) { assistantService.stop() }
    }

    /**
     * How it breaks red：把收集器 revoked 分支里的「STOPPED 即解除」去掉（回到只在 start() 路径复位）
     * ⇒ 取消落幕后再起来的窗口仍被 stop() 掐掉，状态卡在 Idle。
     */
    @Test
    fun `cancelling checking only revokes that start and a window that comes up later is left alone`() {
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        coVerify(exactly = 1) { assistantService.stop() }

        // 被取消的那次启动在途冒出的窗口：照旧掐掉
        windowState.value = AssistantWindowState.VISIBLE_BUBBLE
        drain()
        coVerify(exactly = 2) { assistantService.stop() }
        assertEquals(AssistantState.Idle, viewModel.uiState.value.assistant)

        // 服务回到 STOPPED：这轮取消落幕，拦截解除
        windowState.value = AssistantWindowState.STOPPED
        drain()

        // 之后服务重新起来（悬浮球 / 通知等不经首页开关的入口）：不得再被上一次的取消掐掉
        windowState.value = AssistantWindowState.VISIBLE_BUBBLE
        drain()
        coVerify(exactly = 2) { assistantService.stop() }
        assertEquals(AssistantState.Running, viewModel.uiState.value.assistant)
    }

    /** 取消时窗口从未起来（无 STOPPED 转换可观测）：再次从首页开关启动不得被旧的一次取消拦住。 */
    @Test
    fun `starting again from home after a cancelled start is not blocked by the earlier revoke`() {
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        coVerify(exactly = 1) { assistantService.stop() }

        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        assertEquals(AssistantState.Checking, viewModel.uiState.value.assistant)
        assertEquals(2, starts)

        windowState.value = AssistantWindowState.VISIBLE_BUBBLE
        drain()
        assertEquals(AssistantState.Running, viewModel.uiState.value.assistant)
        coVerify(exactly = 1) { assistantService.stop() }
    }

    @Test
    fun `consecutive confirms in one authorization round emit the settings effect only once`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission()
            assertTrue(effects.none { it is HomeEffect.RequestOverlayPermission })

            repeat(5) { viewModel.dispatch(HomeIntent.OpenOverlaySettings) }
            drain()

            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }

    // ═══════════ 悬浮窗与无障碍彻底解耦 + 首页截屏采集原地确认与双条件真状态 ═══════════

    @Test
    fun `starting assistant only checks overlay permission and never blocks on accessibility or capture`() {
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false)
        captureSettings.value = CaptureSettings(consentVersion = null, requestedEnabled = false)
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            viewModel.dispatch(HomeIntent.ToggleAssistant)
            drain()

            assertEquals(AssistantState.Checking, viewModel.uiState.value.assistant)
            assertEquals(HomeSheetMode.None, viewModel.uiState.value.activeSheet)
            assertEquals(1, starts)
            assertTrue("启动悬浮窗不得请求无障碍权限", effects.none { it is HomeEffect.RequestAccessibilityPermission })
            assertFalse("启动悬浮窗不得隐式开启截屏采集", viewModel.uiState.value.capture.effectiveEnabled)
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `effectiveEnabled requires all four conditions and drives utility card green vs gray state`() {
        val consent = AppConfig.CAPTURE_DISCLOSURE_VERSION
        val granted = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        val noA11y = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false)

        assertTrue(
            CaptureUiState(
                settings = CaptureSettings(consentVersion = consent, requestedEnabled = true),
                permissions = granted,
                supportsScreenshotCapture = true
            ).effectiveEnabled
        )
        val missingConsent = CaptureUiState(
            settings = CaptureSettings(consentVersion = 1, requestedEnabled = true),
            permissions = granted,
            supportsScreenshotCapture = true
        )
        val missingA11y = CaptureUiState(
            settings = CaptureSettings(consentVersion = consent, requestedEnabled = true),
            permissions = noA11y,
            supportsScreenshotCapture = true
        )
        val unsupportedOs = CaptureUiState(
            settings = CaptureSettings(consentVersion = consent, requestedEnabled = true),
            permissions = granted,
            supportsScreenshotCapture = false
        )
        val notRequested = CaptureUiState(
            settings = CaptureSettings(consentVersion = consent, requestedEnabled = false),
            permissions = granted,
            supportsScreenshotCapture = true
        )

        listOf(missingConsent, missingA11y, unsupportedOs, notRequested).forEach { state ->
            assertFalse("任一条件不满足时 effectiveEnabled 必须为 false: $state", state.effectiveEnabled)
        }

        val enabledFace = captureUtilityFace(captureEnabled = true)
        assertEquals("截屏采集", enabledFace.title)
        assertEquals("已开启", enabledFace.status)
        assertEquals(HomeLampTone.GREEN, enabledFace.lamp)

        val disabledFace = captureUtilityFace(captureEnabled = false)
        assertEquals("截屏采集", disabledFace.title)
        assertEquals("未开启", disabledFace.status)
        assertEquals(HomeLampTone.GRAY, disabledFace.lamp)
    }

    @Test
    fun `opening capture confirm stays on overview without navigating to secondary page`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()

            assertEquals(HomePage.OVERVIEW, viewModel.uiState.value.page)
            assertEquals(HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.ENABLE), viewModel.uiState.value.activeSheet)
            assertTrue(viewModel.uiState.value.hasOpenModal)
            assertTrue("点开确认弹层前不得提前写盘或跳系统设置", effects.isEmpty())
            assertNull(captureSettings.value.consentVersion)
            assertFalse(captureSettings.value.requestedEnabled)
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `confirming enable persists v2 consent and requestedEnabled then opens accessibility settings`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()
            // 模拟连点确认：只应落盘一次、只发射一次跳无障碍设置
            viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
            viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
            drain()

            coVerify(exactly = 1) {
                captureRepo.save(
                    CaptureSettings(
                        consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
                        requestedEnabled = true
                    )
                )
            }
            assertEquals(HomeSheetMode.None, viewModel.uiState.value.activeSheet)
            assertEquals(1, effects.count { it is HomeEffect.RequestAccessibilityPermission })
            assertFalse("系统尚未授权无障碍前 effectiveEnabled 必须保持 false", viewModel.uiState.value.capture.effectiveEnabled)

            // 用户从系统设置授权后返回 onResume（RefreshPermissions）
            permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
            viewModel.dispatch(HomeIntent.RefreshPermissions)
            drain()

            assertTrue("授权返回后自动刷新为已开启", viewModel.uiState.value.capture.effectiveEnabled)
            assertEquals(HomePage.OVERVIEW, viewModel.uiState.value.page)
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `returning from accessibility settings without granting never shows fake enabled and cleans pending request`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()
            viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
            drain()

            assertTrue(captureSettings.value.requestedEnabled)
            assertEquals(AppConfig.CAPTURE_DISCLOSURE_VERSION, captureSettings.value.consentVersion)
            assertFalse(viewModel.uiState.value.capture.effectiveEnabled)

            // 用户在系统设置未开启无障碍直接返回：onResume 触发 RefreshPermissions
            viewModel.dispatch(HomeIntent.RefreshPermissions)
            drain()

            assertFalse("未授权返回绝不假开启", viewModel.uiState.value.capture.effectiveEnabled)
            assertFalse("未完成的 requestedEnabled 应被安全清理", captureSettings.value.requestedEnabled)
            assertFalse(viewModel.uiState.value.capture.settings.requestedEnabled)
            assertEquals("已同意的披露版本保留，避免重复要求同意", AppConfig.CAPTURE_DISCLOSURE_VERSION, captureSettings.value.consentVersion)

            // 再次点击卡片并确认：直接重新跳系统设置
            val effectsBeforeRetry = effects.size
            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()
            assertEquals(HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.ENABLE), viewModel.uiState.value.activeSheet)
            viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
            drain()
            assertEquals(2, effects.count { it is HomeEffect.RequestAccessibilityPermission })
            assertEquals(effectsBeforeRetry + 1, effects.size)
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `confirming enable when accessibility already granted enables immediately without opening settings`() {
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()
            viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
            drain()

            assertEquals(AppConfig.CAPTURE_DISCLOSURE_VERSION, captureSettings.value.consentVersion)
            assertTrue(captureSettings.value.requestedEnabled)
            assertTrue(viewModel.uiState.value.capture.effectiveEnabled)
            assertEquals(HomeSheetMode.None, viewModel.uiState.value.activeSheet)
            assertTrue("已有无障碍权限时不再重复跳转系统设置", effects.none { it is HomeEffect.RequestAccessibilityPermission })
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `disabling capture persists requestedEnabled false and calls disableCaptureServiceIfRunning`() {
        captureSettings.value = CaptureSettings(
            consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
            requestedEnabled = true
        )
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        captureDiagnostics = CaptureRuntimeDiagnostics(isServiceRunning = true)
        drain()
        assertTrue(viewModel.uiState.value.capture.effectiveEnabled)

        viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
        drain()
        assertEquals(HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.DISABLE), viewModel.uiState.value.activeSheet)
        assertEquals(HomePage.OVERVIEW, viewModel.uiState.value.page)

        viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
        drain()

        assertFalse("关闭后必须落盘 requestedEnabled = false", captureSettings.value.requestedEnabled)
        assertEquals("保留已同意的披露版本", AppConfig.CAPTURE_DISCLOSURE_VERSION, captureSettings.value.consentVersion)
        assertFalse(viewModel.uiState.value.capture.effectiveEnabled)
        assertEquals(HomeSheetMode.None, viewModel.uiState.value.activeSheet)
        assertEquals("关闭确认必须调用 disableCaptureServiceIfRunning()", 1, disableCaptureCalls)
    }

    @Test
    fun `disabling capture when service is not running still switches cleanly to off state`() {
        captureSettings.value = CaptureSettings(
            consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
            requestedEnabled = true
        )
        permissions.value = PermissionSnapshot(overlayGranted = false, accessibilityGranted = false)
        captureDiagnostics = CaptureRuntimeDiagnostics(isServiceRunning = false)
        disableCaptureCalls = 0
        every { assistantService.disableCaptureServiceIfRunning() } answers { disableCaptureCalls++; false }
        drain()

        viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
        drain()
        assertEquals(HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.ENABLE), viewModel.uiState.value.activeSheet)
        viewModel.dispatch(HomeIntent.DismissSheet)
        drain()

        // 模拟开启态下服务已死场景直接关闭
        captureSettings.value = CaptureSettings(
            consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
            requestedEnabled = true
        )
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        drain()
        assertTrue(viewModel.uiState.value.capture.effectiveEnabled)

        viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
        drain()
        assertEquals(HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.DISABLE), viewModel.uiState.value.activeSheet)
        viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
        drain()

        assertFalse(captureSettings.value.requestedEnabled)
        assertFalse(viewModel.uiState.value.capture.effectiveEnabled)
        assertEquals(HomeSheetMode.None, viewModel.uiState.value.activeSheet)
        assertEquals(1, disableCaptureCalls)
    }

    @Test
    fun `revoking accessibility externally cleans requestedEnabled and stops running capture service on refresh`() {
        captureSettings.value = CaptureSettings(
            consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
            requestedEnabled = true
        )
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        captureDiagnostics = CaptureRuntimeDiagnostics(isServiceRunning = true)
        drain()
        assertTrue(viewModel.uiState.value.capture.effectiveEnabled)

        // 用户在系统设置里手动关闭无障碍后回到 App
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false)
        viewModel.dispatch(HomeIntent.RefreshPermissions)
        drain()

        assertFalse(viewModel.uiState.value.capture.effectiveEnabled)
        assertFalse("系统撤销授权后清理 requestedEnabled", captureSettings.value.requestedEnabled)
        assertEquals("服务若仍存活则调用 disableSelf()", 1, disableCaptureCalls)
    }

    @Test
    fun `opening capture confirm below Android 11 surfaces explicit error message without opening sheet or saving`() {
        supportsScreenshotCapture = false
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            assertFalse(viewModel.uiState.value.capture.supportsScreenshotCapture)

            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()

            assertEquals(HomeSheetMode.None, viewModel.uiState.value.activeSheet)
            assertFalse(captureSettings.value.requestedEnabled)
            assertFalse(viewModel.uiState.value.capture.effectiveEnabled)
            coVerify(exactly = 0) { captureRepo.save(any()) }
            assertEquals(
                1,
                effects.count { it is HomeEffect.ShowMessage && it.message.contains("Android 11") }
            )
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `HomeCapturePage is removed and home UI has no HomePage_CAPTURE references`() {
        val root = File("src/main/java/com/lovebrain/app")
            .takeIf { it.isDirectory }
            ?: File("app/src/main/java/com/lovebrain/app")
        assertTrue("找不到主源码目录：$root", root.isDirectory)
        assertFalse("HomeCapturePage.kt 必须已被删除", File(root, "ui/home/HomeCapturePage.kt").exists())
        listOf("ui/home/HomeRoute.kt", "ui/home/HomeOverviewControls.kt").forEach { rel ->
            val text = File(root, rel).readText(Charsets.UTF_8)
            assertFalse("$rel 不应再引用 HomePage.CAPTURE", "HomePage.CAPTURE" in text)
            assertFalse("$rel 不应再引用 HomeCapturePage", "HomeCapturePage" in text)
        }
    }

    @Test
    fun `openCaptureConfirm reads live permissions synchronously without waiting for async combine`() {
        captureSettings.value = CaptureSettings(
            consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
            requestedEnabled = true
        )
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false)
        drain()
        assertFalse(viewModel.uiState.value.capture.effectiveEnabled)

        every { assistantService.refreshPermissions() } answers {
            permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        }

        // 不调用 drain()：验证 openCaptureConfirm 直接读 assistantService.permissions.value 并同步刷新 uiState
        viewModel.dispatch(HomeIntent.OpenCaptureConfirm)

        assertTrue(viewModel.uiState.value.capture.permissions.accessibilityGranted)
        assertTrue(viewModel.uiState.value.capture.effectiveEnabled)
        assertEquals(
            HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.DISABLE),
            viewModel.uiState.value.activeSheet
        )
    }

    @Test
    fun `openCaptureConfirm observes revoked accessibility synchronously before combine emits`() {
        captureSettings.value = CaptureSettings(
            consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
            requestedEnabled = true
        )
        permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
        drain()
        assertTrue(viewModel.uiState.value.capture.effectiveEnabled)

        every { assistantService.refreshPermissions() } answers {
            permissions.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false)
        }

        viewModel.dispatch(HomeIntent.OpenCaptureConfirm)

        assertFalse(viewModel.uiState.value.capture.permissions.accessibilityGranted)
        assertFalse(viewModel.uiState.value.capture.effectiveEnabled)
        assertEquals(
            HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.ENABLE),
            viewModel.uiState.value.activeSheet
        )
    }

    @Test
    fun `stale onResume refresh before confirm coroutine runs does not wipe newly confirmed capture request`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            drain()
            viewModel.dispatch(HomeIntent.OpenCaptureConfirm)
            drain()

            // 确认开启后不等协程落盘，紧接着触发一次权限仍旧未授权的 onResume 刷新
            viewModel.dispatch(HomeIntent.ConfirmCaptureAction)
            viewModel.dispatch(HomeIntent.RefreshPermissions)
            drain()

            assertEquals(AppConfig.CAPTURE_DISCLOSURE_VERSION, captureSettings.value.consentVersion)
            assertTrue("已确认的开启请求不得被旧快照覆盖回 false", captureSettings.value.requestedEnabled)
            assertEquals(1, effects.count { it is HomeEffect.RequestAccessibilityPermission })
        } finally {
            stopCollecting()
        }
    }
}
