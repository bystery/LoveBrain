package com.lovebrain.app.service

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
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.ParseVisionUseCase
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 悬浮窗在途任务的生命周期契约（审计问题 3）与顶栏用量真源（审计问题 5）。
 *
 * 经真实 `FloatingWindowViewModel` + 真实 `GenerateReplyUseCase` + 真实 `ForegroundOperationCoordinator`，
 * 只有 AI 网关与各仓库是桩——要验的正是「换人 / 放弃 / 退出」之后在途回包还能不能落到界面上。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FloatingInFlightLeaseTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val personA = PersonId("p_a")
    private val personB = PersonId("p_b")
    private val providerId = ProviderId("prov_1")

    private class Harness(
        val vm: FloatingWindowViewModel,
        val selectedPerson: MutableStateFlow<PersonId?>,
        val usage: MutableStateFlow<UsageSummary>,
        val enteredReply: CompletableDeferred<Unit>,
        val replyGate: CompletableDeferred<Unit>,
        val enteredShare: CompletableDeferred<Unit>,
        val shareGate: CompletableDeferred<Unit>
    )

    private val replyJson = """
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

    private fun harness(
        initialPerson: PersonId? = personA,
        people: List<PersonSummary> = listOf(PersonSummary(personA, "安安", ""), PersonSummary(personB, "小鹿", "")),
        instantReplyPrompts: MutableList<String>? = null
    ): Harness {
        val selectedPerson = MutableStateFlow(initialPerson)
        val usage = MutableStateFlow(UsageSummary())
        val enteredReply = CompletableDeferred<Unit>()
        val replyGate = CompletableDeferred<Unit>()
        val enteredShare = CompletableDeferred<Unit>()
        val shareGate = CompletableDeferred<Unit>()

        val gateway = mockk<AiGateway>()
        every { gateway.configForTicket(providerId.value) } returns ProviderRequestConfig(
            ticketId = providerId.value, apiKey = "sk", baseUrl = "https://api.deepseek.com/v1/chat/completions",
            model = "deepseek-v4-flash"
        )
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } answers {
            if (instantReplyPrompts != null) {
                instantReplyPrompts += secondArg<String>()
                flow { emit(StreamEvent.Complete(replyJson)) }
            } else {
                flow {
                    enteredReply.complete(Unit)
                    replyGate.await()
                    emit(StreamEvent.Complete(replyJson))
                }
            }
        }

        val promptComposer = PromptComposer(PromptSourcePort { "static" })
        val clock = object : Clock {
            override fun wallClock() = "12:00"
            override fun today() = "2026-12-07"
            override fun epochMs() = 1000L
        }
        val knowledge = mockk<KnowledgeRepository>(relaxed = true)
        every { knowledge.observeSnapshot() } returns flowOf(
            KnowledgeSnapshot(people, initialPerson)
        )
        coEvery { knowledge.getDetail(any()) } returns null
        coEvery { knowledge.getRecentHistoryLines(any(), any(), any()) } returns emptyList()

        val providers = mockk<ProviderRepository>()
        every { providers.configurations } returns flowOf(
            ProviderSnapshot(
                providers = listOf(
                    ProviderConfig(
                        id = providerId, name = "DeepSeek",
                        endpoint = "https://api.deepseek.com/v1/chat/completions",
                        credentialRef = CredentialRef("secure:prov_1"),
                        models = listOf(ModelConfig(ModelId("deepseek-v4-flash"), "deepseek-v4-flash")),
                        activeModelId = ModelId("deepseek-v4-flash")
                    )
                ),
                activeId = providerId
            )
        )
        val profile = mockk<ProfileRepository>()
        every { profile.observeProfile() } returns flowOf(UserProfile())
        coEvery { profile.getProfile() } returns UserProfile()
        val theme = mockk<ThemeRepository> { every { selectedTheme } returns MutableStateFlow(ThemeId.GREEN) }
        val guide = mockk<GuideCacheRepository> { every { observeForPerson(any()) } returns flowOf(null) }
        val candidates = mockk<ReplyCandidateRepository>(relaxed = true) {
            every { observeForPerson(any()) } returns flowOf(emptyList())
        }
        // 局部变量与端口成员同名（selectedPerson / usage）：内联块里写 `every { selectedPerson }` 会解析到
        // 外层变量而不是 mock 的属性，必须显式经 mock 引用打桩
        val personContext = mockk<PersonContextRepository>()
        every { personContext.selectedPerson } returns selectedPerson
        val usageRepo = mockk<UsageRepository>()
        every { usageRepo.usage } returns usage
        every { usageRepo.entries(any()) } returns flowOf(emptyList())
        val commits = mockk<GenerationCommitRepository> {
            coEvery { completeReply(any(), any()) } returns CommitResult.Success
        }
        // 分享用例桩挂起在闸门上，被取消时抛 CancellationException，与真实链路一致
        val share = mockk<GenerateShareUseCase>()
        coEvery { share.invoke(any()) } coAnswers {
            enteredShare.complete(Unit)
            shareGate.await()
            error("分享用例在闸门放开后不应走到这里：此前必须已被取消")
        }

        val vm = FloatingWindowViewModel(
            themeRepository = theme,
            knowledge = knowledge,
            personContext = personContext,
            profileRepository = profile,
            providerRepository = providers,
            guideCacheRepository = guide,
            candidateRepository = candidates,
            usageRepository = usageRepo,
            settingsStore = mockk<SettingsStorePort>(relaxed = true),
            captureRepository = mockk<CaptureRepository> { every { settings } returns flowOf(com.lovebrain.app.model.CaptureSettings()) },
            captureRuntime = mockk(relaxed = true),
            assistantService = mockk<AssistantServicePort>(relaxed = true),
            promptComposer = promptComposer,
            generateReply = GenerateReplyUseCase(gateway, promptComposer, commits, clock, usageRepo),
            generateShare = share,
            parseVision = mockk<ParseVisionUseCase>(relaxed = true),
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            coordinator = ForegroundOperationCoordinator(CoroutineScope(SupervisorJob() + Dispatchers.Default)),
            media = mockk<PrivateMediaStorePort>(relaxed = true)
        )
        return Harness(vm, selectedPerson, usage, enteredReply, replyGate, enteredShare, shareGate)
    }

    private suspend fun awaitTrue(timeoutMs: Long = 2_000, predicate: () -> Boolean) {
        withTimeout(timeoutMs) { while (!predicate()) delay(10) }
    }

    // ═══════════ 问题 3：切换人物取消在途租约 ═══════════

    @Test
    fun `switching person while a reply is in flight cancels it and the late packet never lands`() = runBlocking {
        val h = harness()
        h.vm.dispatch(FloatingIntent.UpdateInputDraft("刚加完班好累"))
        h.vm.dispatch(FloatingIntent.AddManualMessage())
        h.vm.dispatch(FloatingIntent.GenerateReply)
        h.enteredReply.await()
        assertTrue(h.vm.uiState.value.generating)

        h.selectedPerson.value = personB
        awaitTrue { h.vm.activePersonIs(personB) }
        awaitTrue { !h.vm.uiState.value.generating }

        // 旧请求此刻才回包：必须是石沉大海，不得把安安的回复盖到小鹿身上
        h.replyGate.complete(Unit)
        delay(200)
        assertEquals(personB, h.vm.uiState.value.activePerson?.id)
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)
        h.vm.dispose()
    }

    @Test
    fun `discarding the round cancels the in-flight reply`() = runBlocking {
        val h = harness()
        h.vm.dispatch(FloatingIntent.UpdateInputDraft("刚加完班好累"))
        h.vm.dispatch(FloatingIntent.AddManualMessage())
        h.vm.dispatch(FloatingIntent.GenerateReply)
        h.enteredReply.await()
        assertTrue(h.vm.uiState.value.generating)

        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertFalse(h.vm.uiState.value.generating)
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)

        h.replyGate.complete(Unit)
        delay(200)
        assertEquals("已放弃的轮次不得被回包重新立起来", RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)
        h.vm.dispose()
    }

    @Test
    fun `exiting share cancels the in-flight share generation and the late packet never lands`() = runBlocking {
        val h = harness()
        h.vm.dispatch(FloatingIntent.OpenShareTags)
        h.vm.dispatch(FloatingIntent.UpdateShareMaterial("今天发现了一家有趣的店"))
        h.vm.dispatch(FloatingIntent.ToggleShareType("生活趣事"))
        h.vm.dispatch(FloatingIntent.GenerateShare)
        h.enteredShare.await()
        assertTrue(h.vm.uiState.value.generating)

        h.vm.dispatch(FloatingIntent.ExitShare)
        assertFalse("退出分享必须取消在途的分享生成", h.vm.uiState.value.generating)
        assertEquals(SharePhase.IDLE, h.vm.uiState.value.sharePhase)
        assertTrue(h.vm.uiState.value.shareResults.isEmpty())

        // 放开闸门：被取消的用例不得再往下走，界面也不得被切回分享结果页
        h.shareGate.complete(Unit)
        delay(200)
        assertEquals(SharePhase.IDLE, h.vm.uiState.value.sharePhase)
        assertTrue(h.vm.uiState.value.shareResults.isEmpty())
        h.vm.dispose()
    }

    @Test
    fun `switching person cancels an in-flight share generation too`() = runBlocking {
        val h = harness()
        h.vm.dispatch(FloatingIntent.OpenShareTags)
        h.vm.dispatch(FloatingIntent.UpdateShareMaterial("今天发现了一家有趣的店"))
        h.vm.dispatch(FloatingIntent.ToggleShareType("生活趣事"))
        h.vm.dispatch(FloatingIntent.GenerateShare)
        h.enteredShare.await()
        assertTrue(h.vm.uiState.value.generating)

        h.selectedPerson.value = personB
        awaitTrue { h.vm.activePersonIs(personB) }
        awaitTrue { !h.vm.uiState.value.generating }
        assertEquals(SharePhase.IDLE, h.vm.uiState.value.sharePhase)

        h.shareGate.complete(Unit)
        delay(200)
        assertEquals(SharePhase.IDLE, h.vm.uiState.value.sharePhase)
        assertNull(h.vm.uiState.value.lastError)
        h.vm.dispose()
    }

    // ═══════════ 问题 5：顶栏用量来自同进程真源 ═══════════

    @Test
    fun `the usage shown in the panel comes from the usage repository and follows it live`() = runBlocking {
        val h = harness()
        // 首个发射是空账本：已加载但未计费——amount 为 null，绝不能是 0.0
        assertEquals(UsageSummary(), h.vm.uiState.value.usage)
        assertNull(h.vm.uiState.value.usage?.measuredAmountYuan)

        h.usage.value = UsageSummary(replyCount = 7, memoryCount = 3, measuredAmountMicros = 1_234_567L)
        awaitTrue { h.vm.uiState.value.usage?.replyCount == 7 }
        assertEquals(3, h.vm.uiState.value.usage?.memoryCount)
        assertEquals(1.234567, h.vm.uiState.value.usage!!.measuredAmountYuan!!, 1e-9)
        h.vm.dispose()
    }

    @Test
    fun `usage is global and survives switching person`() = runBlocking {
        val h = harness()
        h.usage.value = UsageSummary(replyCount = 5, measuredAmountMicros = 500_000L)
        awaitTrue { h.vm.uiState.value.usage?.replyCount == 5 }

        h.selectedPerson.value = personB
        awaitTrue { h.vm.activePersonIs(personB) }
        // 账本是整个应用的，不是人物的：换人不该把花费清成「—」
        assertEquals(5, h.vm.uiState.value.usage?.replyCount)
        assertEquals(0.5, h.vm.uiState.value.usage!!.measuredAmountYuan!!, 1e-9)
        h.vm.dispose()
    }

    @Test
    fun `advisorNote is preserved across Editing to Results and RegenerateReply`() = runBlocking {
        val prompts = CopyOnWriteArrayList<String>()
        val h = harness(instantReplyPrompts = prompts)
        h.vm.dispatch(FloatingIntent.UpdateInputDraft("刚加完班好累"))
        h.vm.dispatch(FloatingIntent.AddManualMessage())
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("语气轻柔别说教"))
        h.vm.dispatch(FloatingIntent.ConfirmAdvisorNote)
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

        // 修改未确认草稿不得覆盖当前轮次已确认的 advisorNote
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("未确认草稿"))
        h.vm.dispatch(FloatingIntent.RegenerateReply)
        awaitTrue { prompts.size == 2 && !h.vm.uiState.value.generating }

        assertTrue("首轮请求应携带军师补充", prompts[0].contains("REMARK: 语气轻柔别说教"))
        assertTrue("重生成请求必须保留已确认的 advisorNote", prompts[1].contains("REMARK: 语气轻柔别说教"))
        assertFalse("未确认草稿不得污染重生成", prompts[1].contains("未确认草稿"))
        h.vm.dispose()
    }

    @Test
    fun `onCapturedScreenshot returns false when activePerson is null and true when active`() = runBlocking {
        val noPersonHarness = harness(initialPerson = null, people = emptyList())
        assertFalse(noPersonHarness.vm.onCapturedScreenshot("lb_chat_test1.jpg"))
        assertEquals(RoundState.Empty, noPersonHarness.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, noPersonHarness.vm.uiState.value.screen)
        noPersonHarness.vm.dispose()

        val activeHarness = harness()
        assertTrue(activeHarness.vm.onCapturedScreenshot("lb_chat_test2.jpg"))
        assertTrue(activeHarness.vm.uiState.value.round is RoundState.Editing)
        assertEquals(PanelScreen.MESSAGES, activeHarness.vm.uiState.value.screen)
        activeHarness.vm.dispose()
    }

    private fun FloatingWindowViewModel.activePersonIs(id: PersonId) = uiState.value.activePerson?.id == id
}
