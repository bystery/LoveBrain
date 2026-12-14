package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.ConnectionVerification
import com.lovebrain.app.model.CredentialRef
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 供应商表单测连（审计问题 1）与悬浮窗权限引导抽屉（审计问题 4）经真实 `HomeViewModel` 验证。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeProviderDraftAndPermissionSheetTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private lateinit var mainDispatcher: TestDispatcher
    private var hasComposeContent = false

    private val providers: ProviderRepository = mockk()
    /** 供应商快照的可变真源：VM 在 init 里就订阅了 configurations，用例改这个流的值，走真实的「快照变更 → 状态更新」路径。 */
    private val providerSnapshots: MutableStateFlow<ProviderSnapshot> = MutableStateFlow(ProviderSnapshot())
    private val permissions: MutableStateFlow<PermissionSnapshot> = MutableStateFlow(PermissionSnapshot())
    private val windowState: MutableStateFlow<AssistantWindowState> = MutableStateFlow(AssistantWindowState.STOPPED)
    private var starts = 0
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
        every { assistantService.permissions } returns permissions
        every { assistantService.windowState } returns windowState
        // 权限由用例直接写 permissions 流模拟「去系统设置授权后返回」；refreshPermissions 本身是同步非挂起调用
        every { assistantService.refreshPermissions() } returns Unit
        every { assistantService.start() } answers { starts++; true }
        every { assistantService.stop() } returns Unit
        viewModel = HomeViewModel(
            knowledge = mockk<KnowledgeRepository> { every { observeSnapshot() } returns flowOf(KnowledgeSnapshot()) },
            personContext = mockk<PersonContextRepository> { every { selectedPerson } returns MutableStateFlow(null) },
            providers = providers,
            capture = mockk<CaptureRepository> { every { settings } returns flowOf(CaptureSettings()) },
            inspiration = mockk<InspirationRepository> { every { state } returns flowOf(InspirationState()) },
            usage = mockk<UsageRepository> {
                every { usage } returns flowOf(UsageSummary())
                every { weeklySummary() } returns flowOf(WeeklySummary())
                every { entries(any()) } returns flowOf(emptyList())
            },
            themeRepository = mockk<ThemeRepository> { every { selectedTheme } returns MutableStateFlow(ThemeId.ROSE) },
            selectTheme = mockk<SelectThemeUseCase>(),
            assistantService = assistantService,
            captureRuntime = mockk<CaptureRuntimePort> { every { diagnostics() } returns CaptureRuntimeDiagnostics() }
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
        // 纯 ViewModel 用例没有 Compose 根，waitForIdle 会永久等根注册；只有真实 UI 用例才需要。
        if (hasComposeContent) rule.waitForIdle()
    }

    private fun editing(): ProviderEditorState.Editing =
        viewModel.uiState.value.providerEditor as ProviderEditorState.Editing

    /** 让快照里出现一家已保存的供应商，再经真实的 EditProvider 打开它的表单。 */
    private fun openEditorWithDraft(draft: ProviderConfig) {
        providerSnapshots.value = ProviderSnapshot(listOf(draft), providerId)
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(providerId))
    }

    // ═══════════ 问题 1：表单草稿测连 ═══════════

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
    fun `the verification badge tracks the model being checked and clears afterwards`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            gate.await()
            ConnectionTestResult(success = true, resolvedUrl = "https://api.deepseek.com/v1/chat/completions")
        }

        viewModel.dispatch(HomeIntent.VerifyDraftModel(editing().draft.activeModelId))
        drain()
        assertEquals(setOf(modelIdOfNewProvider()), viewModel.uiState.value.verifyingModelIds)

        gate.complete(Unit)
        drain()
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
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

    @Test
    fun `a late verification result after the editor was switched leaves no stale checking badge behind`() {
        drain()
        val second = ProviderConfig(
            id = ProviderId("prov_2"), name = "第二家", endpoint = "https://second.example.com/v1",
            credentialRef = CredentialRef("secure:prov_2"),
            models = listOf(ModelConfig(id = ModelId("model_2"), name = "moonshot-v1-8k")),
            activeModelId = ModelId("model_2")
        )
        providerSnapshots.value = ProviderSnapshot(listOf(second), ProviderId("prov_2"))
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers {
            gate.await()
            ConnectionTestResult(success = false, message = "API Key 无效，请检查密钥")
        }
        viewModel.dispatch(HomeIntent.VerifyDraftModel(editing().draft.activeModelId))
        drain()
        assertEquals(ConnectionVerification.CHECKING, viewModel.uiState.value.verificationStatus)

        // 换表单：旧探测的失败提示不得落到新表单上
        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        viewModel.dispatch(HomeIntent.EditProvider(ProviderId("prov_2")))
        drain()
        assertEquals("换表单后验证态必须复位", ConnectionVerification.UNTESTED, viewModel.uiState.value.verificationStatus)
        gate.complete(Unit)
        drain()

        assertEquals("旧探测回来后不得改写新表单的验证态",
            ConnectionVerification.UNTESTED, viewModel.uiState.value.verificationStatus)
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
    }

    @Test
    fun `testing from the provider list verifies the stored provider and never touches a draft`() {
        val stored = ProviderConfig(
            id = providerId, name = "已保存", endpoint = "https://api.openai.com/v1/chat/completions",
            credentialRef = CredentialRef("secure:prov_1"),
            models = listOf(ModelConfig(id = modelId, name = "gpt-4o-mini")),
            activeModelId = modelId
        )
        providerSnapshots.value = ProviderSnapshot(listOf(stored), providerId)
        drain()
        coEvery { providers.verify(any(), any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.openai.com/v1/chat/completions")

        viewModel.dispatch(HomeIntent.VerifyProviderModel(providerId, modelId))
        drain()

        coVerify { providers.verify("https://api.openai.com/v1/chat/completions", "", "gpt-4o-mini", providerId) }
        assertEquals("列表测连不得凭空打开表单", ProviderEditorState.Closed, viewModel.uiState.value.providerEditor)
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
            assertEquals(ConnectionVerification.FAILED, viewModel.uiState.value.verificationStatus)
            assertTrue("探测异常后不得残留「检测中」", viewModel.uiState.value.verifyingModelIds.isEmpty())
            // 草稿原样保留：失败的是探测，不是表单内容
            assertEquals(draft, editing().draft)
            assertEquals(1, effects.count { it is HomeEffect.ShowMessage && it.message.contains("连接验证失败") })
        } finally {
            stopCollecting()
        }
    }

    /** 异常复位后按钮必须能再点：第二次探测正常返回时结果要落得下去，不被上一次的失败态挡住。 */
    @Test
    fun `verification can be retried after a probe exception`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val draft = editing().draft
        coEvery { providers.verify(any(), any(), any(), any()) } throws IllegalStateException("boom")
        viewModel.dispatch(HomeIntent.VerifyDraftModel(draft.activeModelId))
        drain()
        assertEquals(ConnectionVerification.FAILED, viewModel.uiState.value.verificationStatus)

        coEvery { providers.verify(any(), any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.deepseek.com/v1/chat/completions")
        viewModel.dispatch(HomeIntent.VerifyDraftModel(draft.activeModelId))
        drain()

        assertEquals(ConnectionVerification.VERIFIED, viewModel.uiState.value.verificationStatus)
        assertTrue(editing().draft.models.single().verified)
        assertNoUncaughtCoroutineException()
    }

    /** 探测在途时用户已换到另一家：异常同样不得回写新表单的验证态。 */
    @Test
    fun `a late probe exception after switching forms leaves the new form untouched`() {
        drain()
        viewModel.dispatch(HomeIntent.EditProvider(null))
        val gate = CompletableDeferred<Unit>()
        coEvery { providers.verify(any(), any(), any(), any()) } coAnswers { gate.await(); throw IllegalStateException("late") }
        viewModel.dispatch(HomeIntent.VerifyDraftModel(editing().draft.activeModelId))
        drain()

        viewModel.dispatch(HomeIntent.CancelProviderEdit)
        viewModel.dispatch(HomeIntent.EditProvider(null))
        drain()
        gate.complete(Unit)
        drain()

        assertEquals("换表单后的验证态不得被旧探测的异常改写",
            ConnectionVerification.UNTESTED, viewModel.uiState.value.verificationStatus)
        assertTrue(viewModel.uiState.value.verifyingModelIds.isEmpty())
        assertNoUncaughtCoroutineException()
    }

    private fun modelIdOfNewProvider(): ModelId = editing().draft.activeModelId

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
        assertEquals(ConnectionVerification.FAILED, viewModel.uiState.value.verificationStatus)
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
        assertEquals("最新一发失败 ⇒ 不得标已验证", ConnectionVerification.FAILED, viewModel.uiState.value.verificationStatus)
        assertFalse(editing().draft.models.single().verified)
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

    // ═══════════ 问题 4：权限引导抽屉自消 ═══════════

    private fun blockOnOverlayPermission() {
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        val state = viewModel.uiState.value
        assertEquals(AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION), state.assistant)
        assertTrue(state.showOverlayPermissionSheet)
    }

    @Test
    fun `granting the overlay permission dismisses the guide sheet and resets the blocked state`() {
        blockOnOverlayPermission()
        assertTrue("弹层打开时首页处于模态锁", viewModel.uiState.value.hasOpenModal)

        // 用户去系统设置授权后返回本页：onResume → RefreshPermissions → 权限流变 true
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()

        val state = viewModel.uiState.value
        assertFalse("授权后引导抽屉必须自己收起", state.showOverlayPermissionSheet)
        assertFalse(state.hasOpenModal)
        assertEquals("等待授权的临时态复位", AssistantState.Idle, state.assistant)
    }

    @Test
    fun `revoking the permission later does not resurrect the sheet`() {
        blockOnOverlayPermission()
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)

        // 权限被再次收回：引导抽屉只在用户点「启动」时才弹，不因权限流自发弹回
        permissions.value = PermissionSnapshot(overlayGranted = false)
        drain()
        assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)
    }

    @Test
    fun `starting the assistant from the sheet closes it`() {
        blockOnOverlayPermission()
        // 用户没去系统设置、权限仍缺，但直接又点弹层里的「去系统设置开启」：
        // 此时权限已给的话走启动分支，弹层不得继续盖在运行中的首页上
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)

        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        assertEquals(1, starts)
        assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)
        assertFalse(viewModel.uiState.value.hasOpenModal)
    }

    @Test
    fun `dismissing the sheet by hand clears the modal flag`() {
        blockOnOverlayPermission()
        viewModel.dispatch(HomeIntent.DismissPermissionSheet)
        drain()
        assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)
        assertFalse(viewModel.uiState.value.hasOpenModal)
    }

    @Test
    fun `the permission sheet is gone from the overview once the permission is granted`() {
        hasComposeContent = true
        rule.setContent {
            val state by viewModel.uiState.collectAsState()
            LoveBrainTheme { HomeOverviewScreen(state, viewModel::dispatch) }
        }
        blockOnOverlayPermission()
        rule.onNodeWithTag(HomeTags.PERMISSION_SHEET).assertIsDisplayed()

        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        rule.onNodeWithTag(HomeTags.PERMISSION_SHEET).assertDoesNotExist()
    }

    // ═══════════ N17：两步授权 / Checking 取消 ═══════════

    /** 先挂一个 effect 收集器，否则 SharedFlow 的缓冲不会被后来的订阅者看到。 */
    private fun collectEffects(): Pair<MutableList<HomeEffect>, () -> Unit> {
        val effects = mutableListOf<HomeEffect>()
        val job = CoroutineScope(mainDispatcher + SupervisorJob()).launch {
            viewModel.effects.collect { effects += it }
        }
        drain()
        return effects to { job.cancel() }
    }

    @Test
    fun `first start only opens a cancellable sheet and never jumps to system settings`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            viewModel.dispatch(HomeIntent.ToggleAssistant)
            drain()

            val state = viewModel.uiState.value
            assertEquals(AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION), state.assistant)
            assertTrue(state.showOverlayPermissionSheet)
            assertTrue("缺权限时不得真正启动", starts == 0)
            assertTrue(
                "第一次点只弹可返回的 Sheet，不得发跳系统设置的 effect",
                effects.none { it is HomeEffect.RequestOverlayPermission }
            )
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `confirming on the sheet actually emits the overlay permission effect`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission() // 第一次：只弹 Sheet
            assertTrue(effects.none { it is HomeEffect.RequestOverlayPermission })

            viewModel.dispatch(HomeIntent.ToggleAssistant)
            drain()
            assertTrue(effects.none { it is HomeEffect.RequestOverlayPermission })
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `cancelling checking stops the service and ignores the in-flight window state`() {
        permissions.value = PermissionSnapshot(overlayGranted = true)
        drain()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        assertEquals(AssistantState.Checking, viewModel.uiState.value.assistant)
        assertEquals(1, starts)

        // 用户在 Checking 态再点一次 = 取消；不得再次 start()
        viewModel.dispatch(HomeIntent.ToggleAssistant)
        drain()
        assertEquals(AssistantState.Idle, viewModel.uiState.value.assistant)
        assertEquals(1, starts)
        coVerify(exactly = 1) { assistantService.stop() }

        // 在途 start() 带回的 Running 不得把旧流程复活成 Running
        windowState.value = AssistantWindowState.VISIBLE_BUBBLE
        drain()
        assertEquals(AssistantState.Idle, viewModel.uiState.value.assistant)
        assertEquals(1, starts)
        coVerify(exactly = 2) { assistantService.stop() }
    }

    // ═══════════ 阻塞5：权限设置确认防重（同一回合同步门闩 / lease） ═══════════

    @Test
    fun `consecutive confirms in one authorization round emit the settings effect only once`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission()
            assertTrue(effects.none { it is HomeEffect.RequestOverlayPermission })

            // 连点 5 次「去系统设置开启」，中间不 drain：门闩必须在 dispatch 里同步挡住后 4 发，
            // 放到协程里判闩会让这些点击在调度前一起穿过检查。
            repeat(5) { viewModel.dispatch(HomeIntent.OpenOverlaySettings) }
            drain()

            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `a permission stream emission alone does not release the latch`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission()
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })

            // 权限流自发发射但仍未授予：不是明确的回合终态，不得当成异步任意解除把门闩放掉
            permissions.value = PermissionSnapshot(overlayGranted = false, accessibilityGranted = true)
            drain()
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `dismissing and reopening the sheet allows another settings effect`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission()
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })

            // 关闭 Sheet = 一轮结束，门闩复位
            viewModel.dispatch(HomeIntent.DismissPermissionSheet)
            drain()
            assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)

            // 重新启动、权限仍缺 → 重新弹出 Sheet = 新一轮，门闩再次复位
            viewModel.dispatch(HomeIntent.ToggleAssistant)
            drain()
            assertTrue(viewModel.uiState.value.showOverlayPermissionSheet)

            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(2, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `returning from settings without granting allows a fresh confirm effect`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission()
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })

            // 从系统设置返回但用户没同意：onResume → RefreshPermissions，权限仍为 false
            permissions.value = PermissionSnapshot(overlayGranted = false, accessibilityGranted = true)
            viewModel.dispatch(HomeIntent.RefreshPermissions)
            drain()
            assertTrue("未同意时 Sheet 保持打开", viewModel.uiState.value.showOverlayPermissionSheet)

            // 合法重试必须放行
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(2, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }

    @Test
    fun `granting the permission resets the latch and a later retry still emits`() {
        val (effects, stopCollecting) = collectEffects()
        try {
            blockOnOverlayPermission()
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(1, effects.count { it is HomeEffect.RequestOverlayPermission })

            // 同意授权：Sheet 自消、阻塞态复位、门闩也复位
            permissions.value = PermissionSnapshot(overlayGranted = true)
            drain()
            assertFalse(viewModel.uiState.value.showOverlayPermissionSheet)
            assertEquals(AssistantState.Idle, viewModel.uiState.value.assistant)

            // 权限随后又被收回，用户重新走一遍「启动 → 确认」，仍能发 effect
            permissions.value = PermissionSnapshot(overlayGranted = false)
            drain()
            viewModel.dispatch(HomeIntent.ToggleAssistant)
            drain()
            assertTrue(viewModel.uiState.value.showOverlayPermissionSheet)
            viewModel.dispatch(HomeIntent.OpenOverlaySettings)
            drain()
            assertEquals(2, effects.count { it is HomeEffect.RequestOverlayPermission })
        } finally {
            stopCollecting()
        }
    }
}
