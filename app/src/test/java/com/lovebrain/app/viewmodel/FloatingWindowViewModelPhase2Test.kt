package com.lovebrain.app.viewmodel

import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingWindowSettings
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.ReplyGenerationProgress
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.feature.floating.StreamingCandidate
import com.lovebrain.app.feature.floating.roundAdvisorNote
import com.lovebrain.app.feature.floating.roundMessages
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingWindowViewModelPhase2Test {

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

    private fun buildReplyJson(prefix: String = "v1"): String = """
        {
          "recommended": "$prefix-终于解放了 先吃口热乎的",
          "tones": {
            "bad_boy": "$prefix-这么拼",
            "playful": "$prefix-渡劫成功",
            "warm": "$prefix-肯定饿坏了",
            "calm": "$prefix-辛苦了"
          },
          "social_moves": {
            "courtesy": "$prefix-赶紧回家歇着",
            "share_self": "$prefix-我前两天也加到这个点"
          },
          "escalation": {
            "flirt": "$prefix-周末让我请你",
            "invite": "$prefix-周末吃寿喜烧？",
            "boundary": "$prefix-饭得按时吃",
            "pull_back": "$prefix-先洗个澡晚点聊"
          },
          "directions": {
            "follow": "$prefix-点外卖还是自己做",
            "expand": "$prefix-是那个上线项目吗",
            "express": "$prefix-真佩服你能扛到现在",
            "pivot": "$prefix-对了那部悬疑剧更新了"
          }
        }
    """.trimIndent()

    private class FakeSettingsStore : SettingsStorePort {
        override val isEncryptedStorageReady: Boolean = true
        override var themeId: ThemeId = ThemeId.DEFAULT
        override var selectedPersonId: String? = null
        override var activeTicketId: String? = null
        override var panelWidth: Int = 0
        override var panelHeight: Int = 0
        override var panelBackdropOpacityPercent: Int = 100
        override var autoCollapseOutside: Boolean = false
        override var replyCardLayout: ReplyCardLayout = ReplyCardLayout.DEFAULT
        override var bubbleSizeDp: Int = BubbleSizeTier.DEFAULT_DP
        var failOnPersistentIntentionWrite: Boolean = false
        private var _persistentIntention: PersistentIntention = PersistentIntention()
        override var persistentIntention: PersistentIntention
            get() = _persistentIntention
            set(value) {
                if (failOnPersistentIntentionWrite) throw IllegalStateException("prefs write failed")
                _persistentIntention = value
            }
        override var captureEnabled: Boolean = false
        override var accessibilityDisclosureVersion: Int = 0
        override var captureAllowedPackages: Set<String> = emptySet()
        override var inspirationCurrentId: String? = null
        override var inspirationSavedIds: Set<String> = emptySet()
        override var v15MigrationCompleted: Boolean = false
        override var v15MigrationV2Completed: Boolean = false
        override fun saveApiStats(json: String) = Unit
        override fun loadApiStats(): String? = null
        override fun getWorkerTickets() = emptyList<com.lovebrain.app.model.ProviderTicket>()
        override fun setWorkerTickets(tickets: List<com.lovebrain.app.model.ProviderTicket>) = Unit
        override fun getWorkerApiKey(ticketId: String): String? = null
        override fun saveWorkerApiKey(ticketId: String, apiKey: String) = Unit
        override fun deleteWorkerApiKey(ticketId: String) = Unit
        override fun onAnyPreferenceChanged(listener: () -> Unit): () -> Unit = {}
    }

    private class Harness(
        val vm: FloatingWindowViewModel,
        val settingsStore: FakeSettingsStore,
        val assistantService: AssistantServicePort,
        val knowledge: KnowledgeRepository,
        val backgroundCoordinator: BackgroundKnowledgeCoordinator,
        val profileFlow: MutableStateFlow<UserProfile>,
        val selectedPersonFlow: MutableStateFlow<PersonId?>,
        val effects: CopyOnWriteArrayList<FloatingEffect>,
        val streamCallCount: () -> Int,
        private val effectJob: kotlinx.coroutines.Job,
        /** 逐条用量账本：推进它就是往「顶部花费统计行」喂真实数据 */
        val usageEntries: MutableStateFlow<List<UsageEntry>> = MutableStateFlow(emptyList()),
        val shareRequests: List<Pair<String, com.lovebrain.app.model.ShareGenerationRequest>> = emptyList()
    ) {
        fun close() {
            effectJob.cancel()
            vm.dispose()
        }
    }

    private fun createHarness(
        initialProfile: UserProfile = UserProfile(avatarIndex = 1),
        initialIntention: PersistentIntention = PersistentIntention(),
        streamProvider: (callIndex: Int) -> Flow<StreamEvent> = {
            flow { emit(StreamEvent.Complete(buildReplyJson())) }
        },
        commitAnswer: suspend (com.lovebrain.app.model.RoundContext, List<CapturedMessage>, List<com.lovebrain.app.model.CandidateId>) -> CommitResult = { _, _, _ ->
            CommitResult.Success
        },
        shareOutcomeProvider: (suspend (callIndex: Int) -> com.lovebrain.app.model.ShareGenerationOutcome)? = null
    ): Harness {
        val selectedPersonFlow = MutableStateFlow<PersonId?>(personA)
        val profileFlow = MutableStateFlow(initialProfile)
        val settingsStore = FakeSettingsStore().apply {
            persistentIntention = initialIntention
        }
        val assistantService = mockk<AssistantServicePort>(relaxed = true)
        var calls = 0
        val gateway = mockk<AiGateway>()
        every { gateway.configForTicket(providerId.value) } returns ProviderRequestConfig(
            ticketId = providerId.value,
            apiKey = "sk-test",
            baseUrl = "https://api.deepseek.com/v1/chat/completions",
            model = "deepseek-v4-flash"
        )
        every { gateway.generateStream(any(), any(), any(), any()) } answers {
            calls++
            streamProvider(calls)
        }

        val promptComposer = PromptComposer(PromptSourcePort { "static" })
        val clock = object : Clock {
            override fun wallClock() = "12:00"
            override fun today() = "2026-12-11"
            override fun epochMs() = 1000L
        }
        val people = listOf(
            PersonSummary(personA, "安安", ""),
            PersonSummary(personB, "小鹿", "")
        )
        val knowledge = mockk<KnowledgeRepository>(relaxed = true)
        every { knowledge.observeSnapshot() } returns flowOf(KnowledgeSnapshot(people, personA))
        every { knowledge.observeDetail(any()) } returns flowOf(null)
        coEvery { knowledge.getDetail(any()) } returns null
        coEvery { knowledge.getRecentHistoryLines(any(), any()) } returns emptyList()
        coEvery { knowledge.commitRoundAndArchive(any(), any(), any()) } coAnswers {
            commitAnswer(firstArg(), secondArg(), thirdArg())
        }

        val providers = mockk<ProviderRepository>()
        every { providers.configurations } returns flowOf(
            ProviderSnapshot(
                providers = listOf(
                    ProviderConfig(
                        id = providerId,
                        name = "DeepSeek",
                        endpoint = "https://api.deepseek.com/v1/chat/completions",
                        credentialRef = CredentialRef("secure:prov_1"),
                        models = listOf(ModelConfig(ModelId("deepseek-v4-flash"), "deepseek-v4-flash")),
                        activeModelId = ModelId("deepseek-v4-flash")
                    )
                ),
                activeId = providerId
            )
        )

        val profileRepo = mockk<ProfileRepository>()
        every { profileRepo.observeProfile() } returns profileFlow
        coEvery { profileRepo.getProfile() } answers { profileFlow.value }

        val personContext = mockk<PersonContextRepository>(relaxed = true)
        every { personContext.selectedPerson } returns selectedPersonFlow
        coEvery { personContext.remember(any()) } coAnswers {
            selectedPersonFlow.value = firstArg()
            CommitResult.Success
        }

        val themeRepo = mockk<ThemeRepository> {
            every { selectedTheme } returns MutableStateFlow(ThemeId.GREEN)
        }
        val guideRepo = mockk<GuideCacheRepository> {
            every { observeForPerson(any()) } returns flowOf(null)
        }
        val candidateRepo = mockk<ReplyCandidateRepository>(relaxed = true) {
            every { observeForPerson(any()) } returns flowOf(emptyList())
        }
        val usageRepo = mockk<UsageRepository> {
            every { usage } returns flowOf(UsageSummary())
        }
        // 顶部花费统计行订阅逐条账本（`entries`）：VM 的 init 一构造就收集，没桩会直接抛 MockKException。
        // 桩挂在一颗可推进的流上，聚合用例靠它喂真实账本
        val usageEntries = MutableStateFlow<List<UsageEntry>>(emptyList())
        every { usageRepo.entries(any()) } returns usageEntries
        val commits = mockk<GenerationCommitRepository> {
            coEvery { completeReply(any(), any()) } returns CommitResult.Success
        }
        val backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true)
        val coordinator = ForegroundOperationCoordinator(CoroutineScope(SupervisorJob() + Dispatchers.Default))
        val shareRequests = mutableListOf<Pair<String, com.lovebrain.app.model.ShareGenerationRequest>>()
        val generateShare = mockk<GenerateShareUseCase>()
        var shareCalls = 0
        coEvery { generateShare.invoke(any()) } coAnswers {
            val req = firstArg<com.lovebrain.app.model.ShareGenerationRequest>()
            val callIdx = synchronized(shareRequests) {
                shareRequests += (req.id.value to req)
                ++shareCalls
            }
            shareOutcomeProvider?.invoke(callIdx)
                ?: com.lovebrain.app.model.ShareGenerationOutcome.Completed(
                    com.lovebrain.app.model.ShareGenerationResult(
                        generationId = req.id,
                        results = listOf(com.lovebrain.app.model.ShareResult("试试聊最近的小事", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
        }

        val vm = FloatingWindowViewModel(
            themeRepository = themeRepo,
            knowledge = knowledge,
            personContext = personContext,
            profileRepository = profileRepo,
            providerRepository = providers,
            guideCacheRepository = guideRepo,
            candidateRepository = candidateRepo,
            usageRepository = usageRepo,
            settingsStore = settingsStore,
            captureRepository = mockk<CaptureRepository> { every { settings } returns flowOf(CaptureSettings()) },
            captureRuntime = mockk(relaxed = true),
            assistantService = assistantService,
            promptComposer = promptComposer,
            generateReply = GenerateReplyUseCase(gateway, promptComposer, commits, clock, usageRepo),
            generateShare = generateShare,
            backgroundCoordinator = backgroundCoordinator,
            coordinator = coordinator
        )

        val effects = CopyOnWriteArrayList<FloatingEffect>()
        val effectJob = CoroutineScope(SupervisorJob() + testDispatcher).launch {
            vm.effects.collect { effects += it }
        }
        return Harness(
            vm = vm,
            settingsStore = settingsStore,
            assistantService = assistantService,
            knowledge = knowledge,
            backgroundCoordinator = backgroundCoordinator,
            profileFlow = profileFlow,
            selectedPersonFlow = selectedPersonFlow,
            effects = effects,
            streamCallCount = { calls },
            effectJob = effectJob,
            usageEntries = usageEntries,
            shareRequests = shareRequests
        )
    }

    private suspend fun awaitTrue(timeoutMs: Long = 2_000, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) delay(10)
        }
    }

    // ═══════════ 9A: 设置与保存回执 ═══════════

    @Test
    fun `9A persistent intention draft does not write until save and emits receipt only on success`() {
        val h = createHarness(initialIntention = PersistentIntention(text = "旧意图", enabled = true))

        h.vm.dispatch(FloatingIntent.UpdatePersistentIntentionDraft("周末约她看展"))
        assertEquals("周末约她看展", h.vm.uiState.value.intentionDraft)
        assertEquals("旧意图", h.settingsStore.persistentIntention.text)
        assertEquals(0, h.vm.uiState.value.intentionSaveReceipt)

        // 写盘失败时不得更新回执或已保存配置，草稿必须保留
        h.settingsStore.failOnPersistentIntentionWrite = true
        h.vm.dispatch(FloatingIntent.SavePersistentIntention)
        assertEquals(0, h.vm.uiState.value.intentionSaveReceipt)
        assertEquals("旧意图", h.vm.uiState.value.settings.persistentIntention.text)
        assertEquals("周末约她看展", h.vm.uiState.value.intentionDraft)
        assertTrue(h.effects.last() == FloatingEffect.ShowMessage(FloatingWindowSettings.SAVE_FAILED_NOTICE))

        // 写盘成功才递增保存回执并发「已保存」
        h.settingsStore.failOnPersistentIntentionWrite = false
        h.vm.dispatch(FloatingIntent.SavePersistentIntention)
        assertEquals(1, h.vm.uiState.value.intentionSaveReceipt)
        assertEquals("周末约她看展", h.settingsStore.persistentIntention.text)
        assertEquals("周末约她看展", h.vm.uiState.value.settings.persistentIntention.text)
        assertEquals(FloatingEffect.ShowMessage(FloatingWindowSettings.INTENTION_SAVED_NOTICE), h.effects.last())

        // 拨开关发出开启/关闭回执并保留草稿正文
        h.vm.dispatch(FloatingIntent.TogglePersistentIntention(false))
        assertFalse(h.vm.uiState.value.settings.persistentIntention.enabled)
        assertEquals("周末约她看展", h.vm.uiState.value.settings.persistentIntention.text)
        assertEquals(FloatingEffect.ShowMessage(FloatingWindowSettings.INTENTION_DISABLED_NOTICE), h.effects.last())

        h.vm.dispatch(FloatingIntent.TogglePersistentIntention(true))
        assertTrue(h.vm.uiState.value.settings.persistentIntention.enabled)
        assertEquals(FloatingEffect.ShowMessage(FloatingWindowSettings.INTENTION_ENABLED_NOTICE), h.effects.last())

        // 清空意图递增回执
        h.vm.dispatch(FloatingIntent.ClearPersistentIntention)
        assertEquals("", h.vm.uiState.value.intentionDraft)
        assertEquals("", h.settingsStore.persistentIntention.text)
        assertEquals(2, h.vm.uiState.value.intentionSaveReceipt)

        h.close()
    }

    @Test
    fun `9A display and interaction settings persist and refresh overlay`() {
        val h = createHarness()

        h.vm.dispatch(FloatingIntent.UpdateBackdropOpacity(63))
        assertEquals(65, h.settingsStore.panelBackdropOpacityPercent)
        assertEquals(65, h.vm.uiState.value.settings.backdropOpacityPercent)

        h.vm.dispatch(FloatingIntent.UpdateBubbleSize(BubbleSizeTier.LARGE_DP))
        assertEquals(BubbleSizeTier.LARGE_DP, h.settingsStore.bubbleSizeDp)
        assertEquals(BubbleSizeTier.LARGE_DP, h.vm.uiState.value.settings.bubbleSizeDp)

        h.vm.dispatch(FloatingIntent.UpdateAutoCollapseOutside(true))
        assertTrue(h.settingsStore.autoCollapseOutside)
        assertTrue(h.vm.uiState.value.settings.autoCollapseOutside)

        h.vm.dispatch(FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL))
        assertEquals(ReplyCardLayout.HORIZONTAL, h.settingsStore.replyCardLayout)
        assertEquals(ReplyCardLayout.HORIZONTAL, h.vm.uiState.value.settings.replyCardLayout)

        verify(exactly = 2) { h.assistantService.refreshOverlayDisplaySettings() }
        h.close()
    }

    // ═══════════ 10A: 真实我头像 / 消息重排 / advisorNoteDraft 防泄漏 ═══════════

    @Test
    fun `10A observes real selfProfile updates for my avatar`() {
        val h = createHarness(initialProfile = UserProfile(avatarIndex = 2, photoPath = "self_1.jpg"))
        val first = requireNotNull(h.vm.uiState.value.selfProfile)
        assertEquals(2, first.avatarIndex)
        assertEquals("self_1.jpg", first.photoPath)

        h.profileFlow.value = UserProfile(avatarIndex = 4, photoPath = "self_2.jpg")
        val updated = requireNotNull(h.vm.uiState.value.selfProfile)
        assertEquals(4, updated.avatarIndex)
        assertEquals("self_2.jpg", updated.photoPath)

        h.close()
    }

    @Test
    fun `10A MoveMessage moves a stable message id without losing role`() {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第二句", MessageRole.SELF))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第三句", MessageRole.OTHER))

        val before = (h.vm.uiState.value.round as RoundState.Editing).messages
        h.vm.dispatch(FloatingIntent.MoveMessage(before[0].id, toIndex = 2))
        val after = (h.vm.uiState.value.round as RoundState.Editing).messages

        assertEquals(listOf("第二句", "第三句", "第一句"), after.map { it.text })
        assertEquals(listOf(before[1].id, before[2].id, before[0].id), after.map { it.id })
        assertEquals(listOf(MessageRole.SELF, MessageRole.OTHER, MessageRole.OTHER), after.map { it.role })

        // 越界下标不得改动列表
        h.vm.dispatch(FloatingIntent.MoveMessage("unknown", toIndex = 1))
        assertEquals(after, (h.vm.uiState.value.round as RoundState.Editing).messages)

        h.close()
    }

    // ═══════════ 横滑删除的撤销：删掉的消息在窗口期内原位放回 ═══════════

    @Test
    fun `removing a message can be undone back into its original slot`() {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第二句", MessageRole.SELF))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第三句", MessageRole.OTHER))
        val before = (h.vm.uiState.value.round as RoundState.Editing).messages
        val round = h.vm.uiState.value.round

        h.vm.dispatch(FloatingIntent.RemoveMessage(before[1].id))
        assertEquals(listOf("第一句", "第三句"), (h.vm.uiState.value.round as RoundState.Editing).messages.map { it.text })
        val pending = h.vm.uiState.value.pendingMessageRemoval
        assertEquals(before[1], pending?.message)
        assertEquals(1, pending?.originalIndex)

        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        assertEquals(before, (h.vm.uiState.value.round as RoundState.Editing).messages)
        assertEquals("撤销放回的是同一轮次，不是另起一轮", round, h.vm.uiState.value.round)
        assertNull(h.vm.uiState.value.pendingMessageRemoval)

        // 没有待撤销记录时撤销是空操作
        val settled = h.vm.uiState.value
        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        assertEquals(settled, h.vm.uiState.value)

        h.close()
    }

    @Test
    fun `undoing the removal of the last message brings the round back on the messages screen`() {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("唯一一句", MessageRole.OTHER))
        val only = (h.vm.uiState.value.round as RoundState.Editing).messages.single()

        h.vm.dispatch(FloatingIntent.RemoveMessage(only.id))
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)
        assertEquals(only, h.vm.uiState.value.pendingMessageRemoval?.message)

        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        val restored = h.vm.uiState.value.round as RoundState.Editing
        assertEquals(listOf(only), restored.messages)
        assertEquals(personA, restored.context.personId)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        assertNull(h.vm.uiState.value.pendingMessageRemoval)

        h.close()
    }

    @Test
    fun `only the latest removal stays undoable and generating a reply closes the undo window`() {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第二句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第三句", MessageRole.OTHER))
        val before = (h.vm.uiState.value.round as RoundState.Editing).messages

        // 连删两条：只有后一条可撤销。删掉后列表只剩 [第二句]，
        // 第三句原索引 2 超出现在长度 ⇒ 夹到末尾放回
        h.vm.dispatch(FloatingIntent.RemoveMessage(before[0].id))
        h.vm.dispatch(FloatingIntent.RemoveMessage(before[2].id))
        assertEquals(before[2], h.vm.uiState.value.pendingMessageRemoval?.message)
        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        assertEquals(
            listOf(before[1].id, before[2].id),
            (h.vm.uiState.value.round as RoundState.Editing).messages.map { it.id }
        )

        // 进入生成后旧索引不再对应可编辑列表：撤销条必须已作废
        val remaining = (h.vm.uiState.value.round as RoundState.Editing).messages
        h.vm.dispatch(FloatingIntent.RemoveMessage(remaining[0].id))
        assertNotNull(h.vm.uiState.value.pendingMessageRemoval)
        h.vm.dispatch(FloatingIntent.GenerateReply)
        runBlocking { awaitTrue { !h.vm.uiState.value.generating } }
        assertNull(h.vm.uiState.value.pendingMessageRemoval)

        h.close()
    }

    @Test
    fun `the undo window expires on its own`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第二句", MessageRole.OTHER))
        val before = (h.vm.uiState.value.round as RoundState.Editing).messages

        h.vm.dispatch(FloatingIntent.RemoveMessage(before[0].id))
        assertNotNull(h.vm.uiState.value.pendingMessageRemoval)
        // VM 的 scope 跑在测试调度器上：4 秒过期计时靠推进虚拟时间走完
        testDispatcher.scheduler.advanceTimeBy(FloatingWindowViewModel.REMOVAL_UNDO_WINDOW_MS + 1)
        testDispatcher.scheduler.runCurrent()
        assertNull("窗口期到了撤销条必须自己消失", h.vm.uiState.value.pendingMessageRemoval)
        // 过期后撤销是空操作，删掉的那条不会凭空回来
        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        assertEquals(listOf(before[1].id), (h.vm.uiState.value.round as RoundState.Editing).messages.map { it.id })

        h.close()
    }

    @Test
    fun `switching person or discarding the round drops the pending removal`() {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第二句", MessageRole.OTHER))
        val before = (h.vm.uiState.value.round as RoundState.Editing).messages

        h.vm.dispatch(FloatingIntent.RemoveMessage(before[0].id))
        assertNotNull(h.vm.uiState.value.pendingMessageRemoval)
        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertNull("放弃本轮后旧轮次里删掉的那条不许再被撤销回来", h.vm.uiState.value.pendingMessageRemoval)

        h.vm.dispatch(FloatingIntent.CaptureMessage("新人物前的最后一句", MessageRole.OTHER))
        val last = (h.vm.uiState.value.round as RoundState.Editing).messages.single()
        h.vm.dispatch(FloatingIntent.RemoveMessage(last.id))
        assertNotNull(h.vm.uiState.value.pendingMessageRemoval)
        h.selectedPersonFlow.value = personB
        assertNull("换人物：旧人物身上删掉的那条不许再被撤销回来", h.vm.uiState.value.pendingMessageRemoval)

        h.close()
    }

    @Test
    fun `10A advisorNoteDraft never leaks across person switch empty removal or cancel`() {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("刚加完班"))
        h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("仅针对安安的草稿"))
        h.vm.dispatch(FloatingIntent.UpdateShareMaterial("只属于安安的分享草稿"))
        h.vm.dispatch(FloatingIntent.ToggleShareType("生活趣事"))
        h.vm.dispatch(FloatingIntent.ToggleShareStyle("轻松开场"))
        h.vm.dispatch(FloatingIntent.ToggleShareGoal("自然接话"))

        // 切换人物：必须彻底清空 advisorNoteDraft 与编辑态
        h.selectedPersonFlow.value = personB
        assertEquals("", h.vm.uiState.value.advisorNoteDraft)
        assertFalse(h.vm.uiState.value.editingAdvisorNote)
        assertEquals("", h.vm.uiState.value.shareMaterial)
        assertTrue(h.vm.uiState.value.selectedShareTypes.isEmpty())
        assertTrue(h.vm.uiState.value.selectedShareStyles.isEmpty())
        assertTrue(h.vm.uiState.value.selectedShareGoals.isEmpty())

        // 新人物新捕获消息不得继承旧草稿
        h.vm.dispatch(FloatingIntent.CaptureMessage("小鹿发来消息"))
        val roundB = h.vm.uiState.value.round as RoundState.Editing
        assertEquals("", roundB.advisorNote)

        // 删除最后一条消息回到 Empty 时清空草稿
        h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("未提交草稿"))
        h.vm.dispatch(FloatingIntent.RemoveMessage(roundB.messages.single().id))
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals("", h.vm.uiState.value.advisorNoteDraft)
        assertFalse(h.vm.uiState.value.editingAdvisorNote)

        // 取消编辑清空未确认草稿，重新打开编辑回填已确认备注
        h.vm.dispatch(FloatingIntent.CaptureMessage("再聊一句"))
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("已确认备注"))
        h.vm.dispatch(FloatingIntent.ConfirmAdvisorNote)
        assertEquals("", h.vm.uiState.value.advisorNoteDraft)
        h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
        assertEquals("已确认备注", h.vm.uiState.value.advisorNoteDraft)
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("改一半放弃"))
        h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(false))
        assertEquals("", h.vm.uiState.value.advisorNoteDraft)
        assertEquals("已确认备注", (h.vm.uiState.value.round as RoundState.Editing).advisorNote)

        h.close()
    }

    // ═══════════ 11A/12A: 真流式 15 卡进度 / 停止 / 换一批重调 / 单选复制 / 下一轮 / 恢复 / 静默捕获 ═══════════

    @Test
    fun `11A streaming updates 15-card progress incrementally and StopGeneration rolls back`() = runBlocking {
        val gate1 = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            if (call == 1) {
                flow {
                    emit(StreamEvent.Chunk("{\"recommended\":\"第一条\",\"tones\":{\"bad_boy\":\"第二条\""))
                    entered.complete(Unit)
                    gate1.await()
                }
            } else {
                flow { emit(StreamEvent.Complete(buildReplyJson("v2"))) }
            }
        })

        h.vm.dispatch(FloatingIntent.CaptureMessage("今天好累"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        entered.await()

        val streamingResults = h.vm.uiState.value.round as RoundState.Results
        assertEquals(2, streamingResults.candidates.size)
        assertEquals(ReplyGenerationProgress(receivedCount = 2, totalCount = 15), h.vm.uiState.value.replyProgress)
        assertTrue(h.vm.uiState.value.generating)

        h.vm.dispatch(FloatingIntent.StopGeneration)
        gate1.complete(Unit)
        awaitTrue { !h.vm.uiState.value.generating }

        assertNull(h.vm.uiState.value.replyProgress)
        assertTrue(h.vm.uiState.value.round is RoundState.Editing)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)

        // 再次生成产出完整 15 卡并清除进度
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.round is RoundState.Results }
        val completed = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, completed.candidates.size)
        assertNull(h.vm.uiState.value.replyProgress)

        h.close()
    }

    @Test
    fun `11A RegenerateReply invokes model and failure or stop preserves previous results`() = runBlocking {
        val enteredRegen = CompletableDeferred<Unit>()
        val regenGate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            when (call) {
                1 -> flow { emit(StreamEvent.Complete(buildReplyJson("old"))) }
                2 -> flow {
                    emit(StreamEvent.Chunk("{\"recommended\":\"半截新卡\""))
                    enteredRegen.complete(Unit)
                    regenGate.await()
                }
                3 -> flow {
                    emit(StreamEvent.Chunk("{\"recommended\":\"失败前新卡\""))
                    emit(StreamEvent.Error(ProviderFailure(ReplyFailureKind.Network), ""))
                }
                else -> flow { emit(StreamEvent.Complete(buildReplyJson("fresh"))) }
            }
        })

        h.vm.dispatch(FloatingIntent.CaptureMessage("刚下班"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val oldResults = h.vm.uiState.value.round as RoundState.Results
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(oldResults.candidates[0].id))
        val oldSelected = (h.vm.uiState.value.round as RoundState.Results).selectedId
        assertNotNull(oldSelected)

        // 换一批进行中停止：必须保留旧 15 卡和旧选中
        h.vm.dispatch(FloatingIntent.RegenerateReply)
        enteredRegen.await()
        assertEquals("半截新卡", (h.vm.uiState.value.round as RoundState.Results).candidates.single().text)
        assertTrue(h.vm.onCapturedMessage("生成期间收到的新消息"))
        h.vm.dispatch(FloatingIntent.StopGeneration)
        regenGate.complete(Unit)
        awaitTrue { !h.vm.uiState.value.generating }

        val afterStop = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, afterStop.candidates.size)
        assertTrue(afterStop.candidates.first().text.startsWith("old-"))
        assertEquals(oldSelected, afterStop.selectedId)
        assertEquals(listOf("刚下班", "生成期间收到的新消息"), afterStop.capturedMessages.map { it.text })
        assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)

        // 换一批失败：也必须保留旧结果并给出错误提示
        h.vm.dispatch(FloatingIntent.RegenerateReply)
        awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.lastError != null }
        val afterFail = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, afterFail.candidates.size)
        assertTrue(afterFail.candidates.first().text.startsWith("old-"))
        assertEquals(oldSelected, afterFail.selectedId)

        // 第四次换一批成功：更新为 fresh 15 卡
        h.vm.dispatch(FloatingIntent.RegenerateReply)
        awaitTrue {
            !h.vm.uiState.value.generating &&
                (h.vm.uiState.value.round as? RoundState.Results)?.candidates?.firstOrNull()?.text?.startsWith("fresh-") == true
        }
        assertEquals(4, h.streamCallCount())

        h.close()
    }

    @Test
    fun `11A single-select toggles on click while CopyCandidate auto-selects without toggling off`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("晚上吃什么"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

        val candidates = (h.vm.uiState.value.round as RoundState.Results).candidates
        val c0 = candidates[0]
        val c1 = candidates[1]

        // 普通点击可选中，再点同一条可取消
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(c0.id))
        assertEquals(c0.id, (h.vm.uiState.value.round as RoundState.Results).selectedId)
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(c0.id))
        assertNull((h.vm.uiState.value.round as RoundState.Results).selectedId)

        // 复制自动单选，再复制同一条保持选中并发 CopyText
        h.vm.dispatch(FloatingIntent.CopyCandidate(c1.id))
        assertEquals(c1.id, (h.vm.uiState.value.round as RoundState.Results).selectedId)
        assertEquals(FloatingEffect.CopyText(c1.text), h.effects.last())

        h.vm.dispatch(FloatingIntent.CopyCandidate(c1.id))
        assertEquals(c1.id, (h.vm.uiState.value.round as RoundState.Results).selectedId)

        // 普通点击已选中的仍可取消
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(c1.id))
        assertNull((h.vm.uiState.value.round as RoundState.Results).selectedId)

        h.close()
    }

    @Test
    fun `11A NextRound is exclusive and blocks re-entrant calls while persisting`() = runBlocking {
        val commitEntered = CompletableDeferred<Unit>()
        val commitGate = CompletableDeferred<Unit>()
        val h = createHarness(commitAnswer = { _, _, _ ->
            commitEntered.complete(Unit)
            commitGate.await()
            CommitResult.Success
        })

        h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val c0 = (h.vm.uiState.value.round as RoundState.Results).candidates[0]
        h.vm.dispatch(FloatingIntent.CopyCandidate(c0.id))

        h.vm.dispatch(FloatingIntent.NextRound)
        commitEntered.await()
        assertTrue(h.vm.uiState.value.committingRound)

        // 持久化期间重复点击 NextRound / DiscardRound / ToggleSelectCandidate 均被防重入阻塞
        h.vm.dispatch(FloatingIntent.NextRound)
        h.vm.dispatch(FloatingIntent.DiscardRound)
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(c0.id))
        assertEquals(c0.id, (h.vm.uiState.value.round as RoundState.Results).selectedId)

        commitGate.complete(Unit)
        awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)
        coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), any(), listOf(c0.id)) }
        coVerify(exactly = 1) { h.backgroundCoordinator.onRoundArchivedOrSupplementAdded(personA, false) }

        h.close()
    }

    @Test
    fun `12A BackToMessages keeps results with captured messages and DiscardRound clears`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("消息一"))
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("温柔点"))
        h.vm.dispatch(FloatingIntent.ConfirmAdvisorNote)
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val results = h.vm.uiState.value.round as RoundState.Results

        // RESULTS 下捕获新消息：静默追加并给轻提示，保留 RESULTS 与结果
        assertTrue(h.vm.onCapturedMessage("消息二"))
        assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)
        val resultsAfterCapture = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, resultsAfterCapture.candidates.size)
        assertTrue(resultsAfterCapture.isStale)
        assertEquals(listOf("消息一", "消息二"), resultsAfterCapture.capturedMessages.map { it.text })
        assertEquals(
            FloatingEffect.ShowMessage(FloatingWindowViewModel.CAPTURE_APPENDED_NOTICE),
            h.effects.last()
        )

        // 恢复返回消息：只切屏不降级——候选、选中、备注与消息全部原样留在 Results 里
        h.vm.dispatch(FloatingIntent.BackToMessages)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        val kept = h.vm.uiState.value.round as RoundState.Results
        assertEquals(resultsAfterCapture.candidates, kept.candidates)
        assertEquals("温柔点", kept.advisorNote)
        assertEquals(listOf("消息一", "消息二"), kept.capturedMessages.map { it.text })

        // 结果候选是花钱生成的：回到消息屏后放弃仍要走一次确认
        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertTrue(h.vm.uiState.value.confirmDiscardRound)
        h.vm.dispatch(FloatingIntent.ConfirmDiscardRound)
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)

        h.close()
    }

    @Test
    fun `discarding paid-for results from the results screen needs a second tap`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertTrue(h.vm.uiState.value.confirmDiscardRound)
        assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)
        assertEquals(15, (h.vm.uiState.value.round as RoundState.Results).candidates.size)
        h.vm.dispatch(FloatingIntent.ConfirmDiscardRound)
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)
        assertFalse(h.vm.uiState.value.confirmDiscardRound)

        h.close()
    }

    // ═══════════ 放弃本轮的确认态 ═══════════

    @Test
    fun `keeping the round closes the confirm row without touching the results`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val selected = (h.vm.uiState.value.round as RoundState.Results).candidates[0].id
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(selected))
        val results = h.vm.uiState.value.round

        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertTrue(h.vm.uiState.value.confirmDiscardRound)
        h.vm.dispatch(FloatingIntent.CancelDiscardRound)
        assertFalse(h.vm.uiState.value.confirmDiscardRound)
        assertEquals("继续挑选：候选、选中、所在屏都原样保留", results, h.vm.uiState.value.round)
        assertEquals(selected, (h.vm.uiState.value.round as RoundState.Results).selectedId)
        assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)

        // 确认态下没有点确认就再点一次「放弃本轮」：仍停在确认态，不会当成确认执行
        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertTrue(h.vm.uiState.value.confirmDiscardRound)
        assertTrue(h.vm.uiState.value.round is RoundState.Results)

        h.close()
    }

    @Test
    fun `discard needs no confirmation when there is nothing paid for`() = runBlocking {
        val h = createHarness()
        // 消息屏上放弃：没有候选，直接清空
        h.vm.dispatch(FloatingIntent.CaptureMessage("只是聊两句"))
        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertFalse(h.vm.uiState.value.confirmDiscardRound)

        // 「确认放弃」在没有确认态时是空操作，不许凭空清掉当前轮次
        h.vm.dispatch(FloatingIntent.CaptureMessage("再聊一句"))
        assertTrue(h.vm.uiState.value.round is RoundState.Editing)
        h.vm.dispatch(FloatingIntent.ConfirmDiscardRound)
        assertTrue(h.vm.uiState.value.round is RoundState.Editing)

        h.close()
    }

    @Test
    fun `going back to messages retires the discard confirmation`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertTrue(h.vm.uiState.value.confirmDiscardRound)
        h.vm.dispatch(FloatingIntent.BackToMessages)
        assertFalse("回了消息屏：确认条必须随之失效", h.vm.uiState.value.confirmDiscardRound)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        // 切屏不降级：候选留在 Results 里，确认态作废即可
        assertTrue(h.vm.uiState.value.round is RoundState.Results)
        // 此刻「确认放弃」不得再当成有效确认去清空消息
        h.vm.dispatch(FloatingIntent.ConfirmDiscardRound)
        assertTrue(h.vm.uiState.value.round is RoundState.Results)

        h.close()
    }

    @Test
    fun `12A silent capture marks results stale and blocks next round until regenerated`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("消息一"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val first = h.vm.uiState.value.round as RoundState.Results
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(first.candidates[0].id))

        assertTrue(h.vm.onCapturedMessage("消息二"))
        val stale = h.vm.uiState.value.round as RoundState.Results
        assertTrue(stale.isStale)
        assertEquals(first.candidates[0].id, stale.selectedId)

        h.vm.dispatch(FloatingIntent.NextRound)
        coVerify(exactly = 0) { h.knowledge.commitRoundAndArchive(any(), any(), any()) }

        h.vm.dispatch(FloatingIntent.RegenerateReply)
        awaitTrue { h.vm.uiState.value.generating.not() && (h.vm.uiState.value.round as? RoundState.Results)?.isStale == false }
        val fresh = h.vm.uiState.value.round as RoundState.Results
        assertEquals(listOf("消息一", "消息二"), fresh.capturedMessages.map { it.text })
        assertEquals(2, h.streamCallCount())

        h.close()
    }

    @Test
    fun `12A capture while on SETTINGS silently appends with notice and preserves settings screen and results`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("先发一句"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

        h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
        assertEquals(PanelScreen.SETTINGS, h.vm.uiState.value.screen)

        assertTrue(h.vm.onCapturedMessage("设置页时对方又发了一句"))
        assertEquals(PanelScreen.SETTINGS, h.vm.uiState.value.screen)
        val roundInSettings = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, roundInSettings.candidates.size)
        assertTrue(roundInSettings.isStale)
        assertEquals(listOf("先发一句", "设置页时对方又发了一句"), roundInSettings.capturedMessages.map { it.text })
        assertEquals(
            FloatingEffect.ShowMessage(FloatingWindowViewModel.CAPTURE_APPENDED_NOTICE),
            h.effects.last()
        )

        // 关闭设置回到原来的 RESULTS
        h.vm.dispatch(FloatingIntent.CloseSettings)
        assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)

        h.close()
    }

    // ═══════════════════ Wave 2 · 真流式逐字直出 ═══════════════════

    @Test
    fun `W2 generation jumps to the results screen at once and shows nothing streaming before the first token`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = {
            flow {
                // 「思考中」：进了流、一个 content chunk 都还没到
                entered.complete(Unit)
                gate.await()
            }
        })
        try {
            h.vm.dispatch(FloatingIntent.CaptureMessage("今天好累"))
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)

            h.vm.dispatch(FloatingIntent.GenerateReply)
            entered.await()

            // 用户不该死停在消息页干等：生成就绪的那一刻屏就切过去了
            assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)
            assertTrue(h.vm.uiState.value.generating)
            assertEquals(ReplyGenerationProgress(0, 15), h.vm.uiState.value.replyProgress)
            assertNull("首字未到：此刻没有任何在吐字的候选", h.vm.uiState.value.streamingCandidate)
            assertTrue("思考中不提前造结果空壳，round 仍是 Editing", h.vm.uiState.value.round is RoundState.Editing)
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `W2 the streaming candidate tracks each partial chunk and yields to the closed candidate with the mapped tone`() = runBlocking {
        val firstChunk = CompletableDeferred<Unit>()
        val closedChunk = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = {
            flow {
                emit(StreamEvent.Chunk("{\"tones\":{\"warm\":\"周末"))
                firstChunk.complete(Unit)
                closedChunk.await()
                // 最后一个字解码出来的同一拍字符串闭合：这一条随即成为候选
                emit(StreamEvent.Chunk("吃寿喜烧？\""))
                // 完整输出里 warm 的值必须与流式吐出的逐字相同：use case 会硬校验两者一致。
                // 其余分支只在完整输出里出现，流式阶段不碰
                emit(StreamEvent.Complete(buildReplyJson("v1").replaceFirst("v1-肯定饿坏了", "周末吃寿喜烧？")))
            }
        })
        try {
            h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
            h.vm.dispatch(FloatingIntent.GenerateReply)

            // 第一块只解码出两个字符：屏上就该是这两个字
            firstChunk.await()
            awaitTrue { h.vm.uiState.value.streamingCandidate != null }
            assertEquals(StreamingCandidate("tones.warm", "走心", "周末"), h.vm.uiState.value.streamingCandidate)
            assertEquals(ReplyGenerationProgress(0, 15), h.vm.uiState.value.replyProgress)
            // 还在吐字、没有任何候选闭合：轮次仍是原来的 Editing（流式字不进候选列表，
            // 结果轮次等第一条候选闭合才立），但屏已经在结果页上了
            assertTrue("吐字期间不提前造结果空壳", h.vm.uiState.value.round is RoundState.Editing)
            assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)

            // 放行到字符串闭合：这一条带着词表映射出的语气标签进候选，同 key 的流式字让位
            closedChunk.complete(Unit)
            awaitTrue { !h.vm.uiState.value.generating }
            val after = h.vm.uiState.value
            assertTrue(
                "这一轮必须以完成收口而不是失败，实际 lastError=${after.lastError} round=${after.round}",
                after.lastError == null && after.round is RoundState.Results
            )
            val results = after.round as RoundState.Results
            val warm = results.candidates.first { it.key == "tones.warm" }
            assertEquals("周末吃寿喜烧？", warm.text)
            assertEquals("走心", warm.tone)
            // 完整 JSON 的 15 张卡一张不少，流式先到的那张排在最前（沿用流式已显示的顺序）
            assertEquals(15, results.candidates.size)
            assertEquals("tones.warm", results.candidates.first().key)
            assertNull("闭合后不留流式尾巴", h.vm.uiState.value.streamingCandidate)
            assertNull(h.vm.uiState.value.replyProgress)
        } finally {
            closedChunk.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `W2 stopping mid-stream returns to the messages screen the generation was launched from`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = {
            flow {
                emit(StreamEvent.Chunk("{\"tones\":{\"warm\":\"周末"))
                entered.complete(Unit)
                gate.await()
            }
        })
        try {
            h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            entered.await()
            awaitTrue { h.vm.uiState.value.streamingCandidate != null }
            assertEquals("吐字期间在结果页", PanelScreen.RESULTS, h.vm.uiState.value.screen)

            // 停止：屏回到发起生成时所在的消息页，而不是被留在结果页干看一张空屏
            h.vm.dispatch(FloatingIntent.StopGeneration)
            awaitTrue { !h.vm.uiState.value.generating }
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            assertTrue(h.vm.uiState.value.round is RoundState.Editing)
            assertNull(h.vm.uiState.value.streamingCandidate)
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `W2 a completed generation leaves no streaming candidate behind`() = runBlocking {
        val h = createHarness()
        try {
            h.vm.dispatch(FloatingIntent.CaptureMessage("晚上吃什么"))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.round is RoundState.Results }
            assertEquals(15, (h.vm.uiState.value.round as RoundState.Results).candidates.size)
            assertNull(h.vm.uiState.value.streamingCandidate)
            assertNull(h.vm.uiState.value.replyProgress)
            assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)
        } finally {
            h.close()
        }
    }

    @Test
    fun `W2 stop and failure both clear the streaming candidate`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            when (call) {
                // 第 1 次：卡在半截流式字上等停止
                1 -> flow {
                    emit(StreamEvent.Chunk("{\"tones\":{\"warm\":\"周末"))
                    entered.complete(Unit)
                    gate.await()
                }
                // 第 2 次：半截字之后断流，本轮以失败收口
                2 -> flow {
                    emit(StreamEvent.Chunk("{\"tones\":{\"warm\":\"周末"))
                    emit(StreamEvent.Error(ProviderFailure(ReplyFailureKind.Network), ""))
                }
                else -> flow { emit(StreamEvent.Complete(buildReplyJson("ok"))) }
            }
        })
        try {
            h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))

            h.vm.dispatch(FloatingIntent.GenerateReply)
            entered.await()
            awaitTrue { h.vm.uiState.value.streamingCandidate != null }
            assertNotNull(h.vm.uiState.value.streamingCandidate)

            h.vm.dispatch(FloatingIntent.StopGeneration)
            awaitTrue { !h.vm.uiState.value.generating }
            assertNull("停止后流式字必须清空", h.vm.uiState.value.streamingCandidate)
            assertTrue("停止回滚预览轮次", h.vm.uiState.value.round is RoundState.Editing)

            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.lastError != null }
            assertNull("失败同样不留半截流式字", h.vm.uiState.value.streamingCandidate)
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `W2 generating from the settings screen leaves it open and remembers results as the way back`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = {
            flow {
                emit(StreamEvent.Chunk("{\"recommended\":\"半截"))
                entered.complete(Unit)
                gate.await()
            }
        })
        try {
            h.vm.dispatch(FloatingIntent.CaptureMessage("先发一句"))
            // 进设置页是从 MESSAGES 进去的：关设置本该回消息页
            h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
            assertEquals(PanelScreen.SETTINGS, h.vm.uiState.value.screen)

            // 设置页上没有「生成」按钮；这里直接派发，钉的是「若从设置页发起生成」的屏归属
            h.vm.dispatch(FloatingIntent.GenerateReply)
            entered.await()
            assertEquals("设置页不被生成打断", PanelScreen.SETTINGS, h.vm.uiState.value.screen)

            h.vm.dispatch(FloatingIntent.CloseSettings)
            assertEquals("关设置回到结果屏：流式字正在那儿", PanelScreen.RESULTS, h.vm.uiState.value.screen)
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    // ═══════════════════ 13 · 顶部花费统计行（142 UsageStatBar）的聚合 ═══════════════════

    private fun usageEntry(
        at: Long,
        micros: Long?,
        kind: UsageKind = UsageKind.REPLY,
        firstTokenMillis: Long? = null
    ) = UsageEntry(
        id = "e_${at}_${kind.name}_$micros",
        personId = null,
        providerId = null,
        modelName = "deepseek-chat",
        kind = kind,
        source = UsageSource.MODEL_RESPONSE,
        epochMillis = at,
        amountMicros = micros,
        currency = "CNY",
        firstTokenMillis = firstTokenMillis
    )

    /** 本地日历日的零点：与聚合器用的同一把尺（`ZoneId.systemDefault()`） */
    private fun startOfToday(): Long =
        java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(java.time.ZoneId.systemDefault())
            .toLocalDate().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `13A usageStat is null until the ledger emits and then reads unknown rather than zero yuan`() {
        // 聚合器是纯函数，账本为空时每一格都念「—」：未知 ≠ 免费
        val s = UsageStatAggregator.aggregate(emptyList(), System.currentTimeMillis(), java.time.ZoneId.systemDefault())
        assertEquals("—", s.todayCost)
        assertEquals("—", s.lastCost)
        assertEquals("—", s.totalCost)
        assertNull(s.firstTokenSeconds)
        assertEquals(0, s.generateCount)
        assertEquals(UsageStatAggregator.COST_UNKNOWN, s.todayCost)
    }

    @Test
    fun `13B today only sums billable entries inside the local calendar day`() {
        val dayStart = startOfToday()
        val now = System.currentTimeMillis()
        val yesterdayLate = dayStart - 1
        val zone = java.time.ZoneId.systemDefault()
        val s = UsageStatAggregator.aggregate(
            listOf(
                usageEntry(at = yesterdayLate, micros = 9_000_000),   // 昨天 23:59:59.999 — 不算今日
                usageEntry(at = dayStart, micros = 1_000_000),        // 今天 00:00:00.000 — 算
                usageEntry(at = now, micros = 234_000),
                usageEntry(at = now, micros = null)                   // 未计费 — 不计入金额
            ),
            now, zone
        )
        assertEquals("¥1.234", s.todayCost)
        assertEquals("¥10.234", s.totalCost)
    }

    @Test
    fun `13C last cost is the newest foreground generation and background memory jobs do not count`() {
        val now = System.currentTimeMillis()
        val s = UsageStatAggregator.aggregate(
            listOf(
                usageEntry(at = now - 5_000, micros = 111_000, kind = UsageKind.REPLY),
                // 更晚的后台记忆抽取：不计入「本次」，也不计入「累计」次数
                usageEntry(at = now - 1_000, micros = 999_000, kind = UsageKind.MEMORY)
            ),
            now, java.time.ZoneId.systemDefault()
        )
        assertEquals("¥0.111", s.lastCost)
        assertEquals(1, s.generateCount)
        assertEquals("¥1.110", s.totalCost)
    }

    @Test
    fun `13D an unbilled latest generation reads unknown for last cost and share counts as foreground`() {
        val now = System.currentTimeMillis()
        val zone = java.time.ZoneId.systemDefault()
        val unbilled = UsageStatAggregator.aggregate(listOf(usageEntry(at = now, micros = null)), now, zone)
        assertEquals("—", unbilled.lastCost)
        assertEquals(1, unbilled.generateCount)

        val shared = UsageStatAggregator.aggregate(
            listOf(
                usageEntry(at = now - 2_000, micros = 50_000, kind = UsageKind.SHARE),
                usageEntry(at = now - 1_000, micros = 70_000, kind = UsageKind.REPLY)
            ),
            now, zone
        )
        assertEquals(2, shared.generateCount)
        assertEquals("¥0.070", shared.lastCost)
    }

    @Test
    fun `13E first token seconds come from the newest entry with a positive reading and are omitted otherwise`() {
        val now = System.currentTimeMillis()
        val zone = java.time.ZoneId.systemDefault()
        val timed = UsageStatAggregator.aggregate(
            listOf(
                usageEntry(at = now - 2_000, micros = 1_000, firstTokenMillis = 900),
                usageEntry(at = now - 1_000, micros = 1_000, firstTokenMillis = null),
                usageEntry(at = now, micros = 1_000, firstTokenMillis = 1_234)
            ),
            now, zone
        )
        assertEquals("1.2s", timed.firstTokenSeconds)
        val none = UsageStatAggregator.aggregate(
            listOf(usageEntry(at = now, micros = 1_000, firstTokenMillis = 0)),
            now, zone
        )
        assertNull(none.firstTokenSeconds)
    }

    @Test
    fun `13F a billable sum below one cent is spelled out and exactly one cent is a three-decimal amount`() {
        val now = System.currentTimeMillis()
        val zone = java.time.ZoneId.systemDefault()
        val tiny = UsageStatAggregator.aggregate(listOf(usageEntry(at = now, micros = 4_200)), now, zone)
        assertEquals("不足 ¥0.01", tiny.todayCost)
        assertEquals("不足 ¥0.01", tiny.totalCost)
        // 「本次」是单笔原值，不走「不足一分」那句
        assertEquals("¥0.004", tiny.lastCost)

        val cent = UsageStatAggregator.aggregate(listOf(usageEntry(at = now, micros = 10_000)), now, zone)
        assertEquals("¥0.010", cent.todayCost)
        assertEquals("¥0.010", cent.lastCost)
        assertEquals("¥0.010", cent.totalCost)
    }

    @Test
    fun `13G the day boundary follows the supplied zone`() {
        // 一笔落在 2026-12-14 00:30 +08:00（= 2026-12-13 16:30Z）的账；「现在」取 2026-12-14 08:00 +08:00（= 00:00Z）。
        // 上海的「今天」从 12-13 16:00Z 起 ⇒ 算今天；UTC 的「今天」从 12-14 00:00Z 起 ⇒ 还是昨天
        val shanghai = java.time.ZoneId.of("Asia/Shanghai")
        val at = java.time.ZonedDateTime.of(2026, 12, 14, 0, 30, 0, 0, shanghai).toInstant().toEpochMilli()
        val now = java.time.ZonedDateTime.of(2026, 12, 14, 8, 0, 0, 0, shanghai).toInstant().toEpochMilli()
        val entries = listOf(usageEntry(at = at, micros = 1_000_000))

        assertEquals("¥1.000", UsageStatAggregator.aggregate(entries, now, shanghai).todayCost)
        val utc = UsageStatAggregator.aggregate(entries, now, java.time.ZoneId.of("UTC"))
        assertEquals("—", utc.todayCost)
        // 钱没丢，只是不落在 UTC 的「今天」：已统计与本次照常
        assertEquals("¥1.000", utc.totalCost)
        assertEquals("¥1.000", utc.lastCost)
    }

    @Test
    fun `13H the view model aggregates the real ledger stream into usageStat and follows updates`() = runBlocking {
        val h = createHarness()
        try {
            // 账本流一发（空账本）就有读数：五格全是「—」而不是 ¥0.000
            val initial = h.vm.uiState.value.usageStat
            assertNotNull("账本已发就必须有统计读数", initial)
            assertEquals("—", initial?.todayCost)
            assertEquals("—", initial?.lastCost)
            assertEquals("—", initial?.totalCost)
            assertNull(initial?.firstTokenSeconds)
            assertEquals(0, initial?.generateCount)

            // 推进账本：一条今天的前台回复 + 一条后台记忆 ⇒ 读数按聚合口径跟着变
            val now = System.currentTimeMillis()
            h.usageEntries.value = listOf(
                usageEntry(at = now - 60_000, micros = 123_000, kind = UsageKind.REPLY, firstTokenMillis = 812),
                usageEntry(at = now - 30_000, micros = 2_500_000, kind = UsageKind.MEMORY)
            )
            val updated = h.vm.uiState.value.usageStat
            assertNotNull(updated)
            assertEquals("¥2.623", updated?.todayCost)
            assertEquals("¥0.123", updated?.lastCost)
            assertEquals("0.8s", updated?.firstTokenSeconds)
            assertEquals(1, updated?.generateCount)
            assertEquals("¥2.623", updated?.totalCost)
        } finally {
            h.close()
        }
    }

    // ═══════════════════ 切回消息页保留候选缓存（本轮回复不清空） ═══════════════════

    @Test
    fun `switching to messages keeps results candidates and selected id untouched`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("消息一"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val before = h.vm.uiState.value.round as RoundState.Results
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(before.candidates[2].id))
        val selected = (h.vm.uiState.value.round as RoundState.Results).selectedId

        // SwitchScreen(MESSAGES) 与 BackToMessages 都只切屏：候选、选中、备注原样保留
        h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.MESSAGES))
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        var kept = h.vm.uiState.value.round as RoundState.Results
        assertEquals(before.candidates, kept.candidates)
        assertEquals(selected, kept.selectedId)
        assertFalse("只浏览不修改：不得标记过期", kept.isStale)

        h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.RESULTS))
        h.vm.dispatch(FloatingIntent.BackToMessages)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        kept = h.vm.uiState.value.round as RoundState.Results
        assertEquals(before.candidates, kept.candidates)
        assertEquals(selected, kept.selectedId)

        // 切回结果屏取消选中后，未显式选中时下一轮默认记入第 1 条
        h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.RESULTS))
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(selected!!))
        assertNull((h.vm.uiState.value.round as RoundState.Results).selectedId)
        h.vm.dispatch(FloatingIntent.NextRound)
        awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }
        coVerify(exactly = 1) {
            h.knowledge.commitRoundAndArchive(any(), any(), listOf(before.candidates[0].id))
        }

        h.close()
    }

    @Test
    fun `browsing results without edits keeps isStale false and round messages adapters read both states`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("消息一"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val results = h.vm.uiState.value.round as RoundState.Results

        // 生成刚完成：指纹与输入一致 ⇒ 未过期
        assertFalse(results.isStale)
        assertEquals(listOf("消息一"), results.roundMessages.map { it.text })
        assertEquals("", results.roundAdvisorNote)
        assertEquals(results.candidates.first().id, results.effectiveSelectedId)

        h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.MESSAGES))
        h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.RESULTS))
        assertFalse("来回切屏不改变指纹", (h.vm.uiState.value.round as RoundState.Results).isStale)

        h.close()
    }

    // ═══════════════════ Results 状态下就地编辑（保留候选） ═══════════════════

    @Test
    fun `editing messages in results keeps candidates and marks stale`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句", MessageRole.OTHER))
        h.vm.dispatch(FloatingIntent.CaptureMessage("第二句", MessageRole.SELF))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val before = h.vm.uiState.value.round as RoundState.Results
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(before.candidates[1].id))

        // 换归属：候选与选中保留，指纹失配 ⇒ 过期
        h.vm.dispatch(FloatingIntent.ToggleMessageRole(before.capturedMessages[0].id, MessageRole.SELF))
        var after = h.vm.uiState.value.round as RoundState.Results
        assertTrue(after.isStale)
        assertEquals(before.candidates, after.candidates)
        assertEquals(before.candidates[1].id, after.selectedId)
        assertEquals(MessageRole.SELF, after.capturedMessages[0].role)

        // 重排：同上
        h.vm.dispatch(FloatingIntent.MoveMessage(before.capturedMessages[0].id, toIndex = 1))
        after = h.vm.uiState.value.round as RoundState.Results
        assertTrue(after.isStale)
        assertEquals(before.candidates, after.candidates)
        assertEquals(listOf("第二句", "第一句"), after.capturedMessages.map { it.text })
        val moved = after

        // 删除重排后位于下标 1 的原第一句：候选保留
        h.vm.dispatch(FloatingIntent.RemoveMessage(before.capturedMessages[0].id))
        after = h.vm.uiState.value.round as RoundState.Results
        assertEquals(1, after.capturedMessages.size)
        assertEquals("第二句", after.capturedMessages.single().text)
        assertEquals(before.candidates, after.candidates)

        // 撤销删除：放回原位，候选仍保留
        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        after = h.vm.uiState.value.round as RoundState.Results
        assertEquals(moved.capturedMessages, after.capturedMessages)
        assertTrue(after.isStale)
        assertEquals(before.candidates, after.candidates)
        assertEquals(before.candidates[1].id, after.selectedId)

        h.close()
    }

    @Test
    fun `advisor note edits in results keep candidates and flip staleness`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("第一句"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

        // 确认补充：候选保留、备注更新、指纹失配 ⇒ 过期
        h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("温柔一点"))
        h.vm.dispatch(FloatingIntent.ConfirmAdvisorNote)
        var results = h.vm.uiState.value.round as RoundState.Results
        assertEquals("温柔一点", results.advisorNote)
        assertEquals("温柔一点", results.roundAdvisorNote)
        assertTrue(results.isStale)
        assertEquals(15, results.candidates.size)

        // 清空补充：候选保留、备注归空
        h.vm.dispatch(FloatingIntent.ClearAdvisorNote)
        results = h.vm.uiState.value.round as RoundState.Results
        assertEquals("", results.advisorNote)
        assertEquals("", results.roundAdvisorNote)
        assertFalse("清空后回到生成时的输入指纹，候选恢复未过期", results.isStale)
        assertEquals(15, results.candidates.size)

        h.close()
    }

    @Test
    fun `removing the last message in results falls back to empty round`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("唯一一句"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val only = (h.vm.uiState.value.round as RoundState.Results).capturedMessages.single()

        // 消息删光：候选一并失去意义，轮次归 Empty
        h.vm.dispatch(FloatingIntent.RemoveMessage(only.id))
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(only, h.vm.uiState.value.pendingMessageRemoval?.message)

        // 撤销：以这一条重新立轮次
        h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
        val restored = h.vm.uiState.value.round as RoundState.Editing
        assertEquals(listOf(only), restored.messages)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)

        h.close()
    }

    // ═══════════════════ TapCandidate 单击语义 ═══════════════════

    @Test
    fun `tap candidate selects and copies on first tap and only deselects on second tap`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("晚上吃什么"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val c0 = (h.vm.uiState.value.round as RoundState.Results).candidates[0]
        val c1 = (h.vm.uiState.value.round as RoundState.Results).candidates[1]

        // 第一击：选中并复制
        h.vm.dispatch(FloatingIntent.TapCandidate(c0.id))
        assertEquals(c0.id, (h.vm.uiState.value.round as RoundState.Results).selectedId)
        assertEquals(FloatingEffect.CopyText(c0.text), h.effects.last())

        // 第二击同一条：仅取消选中，绝不重复复制
        h.vm.dispatch(FloatingIntent.TapCandidate(c0.id))
        assertNull((h.vm.uiState.value.round as RoundState.Results).selectedId)
        assertEquals(FloatingEffect.CopyText(c0.text), h.effects.last())

        // 点另一条：选中它并复制它
        h.vm.dispatch(FloatingIntent.TapCandidate(c1.id))
        assertEquals(c1.id, (h.vm.uiState.value.round as RoundState.Results).selectedId)
        assertEquals(FloatingEffect.CopyText(c1.text), h.effects.last())

        h.close()
    }

    // ═══════════════════ 下一轮默认记入第 1 条 ═══════════════════

    @Test
    fun `next round commits the first candidate when nothing was selected`() = runBlocking {
        val h = createHarness()
        h.vm.dispatch(FloatingIntent.CaptureMessage("周末有空吗"))
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val first = (h.vm.uiState.value.round as RoundState.Results).candidates[0]
        assertNull("生成完不该有默认选中", (h.vm.uiState.value.round as RoundState.Results).selectedId)

        h.vm.dispatch(FloatingIntent.NextRound)
        awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }
        coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), any(), listOf(first.id)) }

        h.close()
    }

    // ═══════════════════ 有事分享：立即进结果面板 / 中途返回标签页 ═══════════════════

    @Test
    fun `generate share switches to the results phase immediately and back to tags keeps material`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val shareDeferred = CompletableDeferred<com.lovebrain.app.model.ShareGenerationOutcome>()
        val h = createHarness(shareOutcomeProvider = {
            entered.complete(Unit)
            gate.await()
            shareDeferred.await()
        })

        h.vm.dispatch(FloatingIntent.OpenShareTags)
        assertEquals(SharePhase.TAGS, h.vm.uiState.value.sharePhase)
        h.vm.dispatch(FloatingIntent.UpdateShareMaterial("今天发现了一家有趣的店"))
        h.vm.dispatch(FloatingIntent.ToggleShareType("生活趣事"))
        h.vm.dispatch(FloatingIntent.ToggleShareStyle("轻松开场"))
        h.vm.dispatch(FloatingIntent.ToggleShareGoal("自然接话"))

        // 生成一开始就切独立结果面板：不等回包
        h.vm.dispatch(FloatingIntent.GenerateShare)
        entered.await()
        val firstShareRequestId = h.shareRequests.single().first
        assertEquals(SharePhase.RESULTS, h.vm.uiState.value.sharePhase)
        assertTrue(h.vm.uiState.value.generating)

        // 中途返回标签页：在途生成中断、素材与已选标签全保留
        h.vm.dispatch(FloatingIntent.BackToShareTags)
        awaitTrue { !h.vm.uiState.value.generating }
        assertEquals(SharePhase.TAGS, h.vm.uiState.value.sharePhase)
        assertEquals("今天发现了一家有趣的店", h.vm.uiState.value.shareMaterial)
        assertEquals(setOf("生活趣事"), h.vm.uiState.value.selectedShareTypes)
        assertEquals(setOf("轻松开场"), h.vm.uiState.value.selectedShareStyles)
        assertEquals(setOf("自然接话"), h.vm.uiState.value.selectedShareGoals)

        // 被取消的回包不得把界面切回结果页
        gate.complete(Unit)
        shareDeferred.complete(
            com.lovebrain.app.model.ShareGenerationOutcome.Completed(
                com.lovebrain.app.model.ShareGenerationResult(
                    generationId = GenerationId(firstShareRequestId),
                    results = listOf(com.lovebrain.app.model.ShareResult("试试聊那家店", emptyList())),
                    usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                )
            )
        )
        awaitTrue { !h.vm.uiState.value.generating }
        assertEquals("取消后的回包不得重新进入结果页", SharePhase.TAGS, h.vm.uiState.value.sharePhase)

        h.close()
    }

    @Test
    fun `share failure on the results phase returns to tags with the error`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val h = createHarness(shareOutcomeProvider = {
            entered.complete(Unit)
            gate.await()
            com.lovebrain.app.model.ShareGenerationOutcome.Failure("网络超时，请稍后重试")
        })
        h.vm.dispatch(FloatingIntent.OpenShareTags)
        h.vm.dispatch(FloatingIntent.UpdateShareMaterial("素材"))
        h.vm.dispatch(FloatingIntent.GenerateShare)
        entered.await()

        // 生成在途先进入 RESULTS；失败后送回标签页并给出错误、保留素材
        assertEquals(SharePhase.RESULTS, h.vm.uiState.value.sharePhase)
        assertTrue(h.vm.uiState.value.generating)
        gate.complete(Unit)
        awaitTrue { !h.vm.uiState.value.generating }

        assertEquals(SharePhase.TAGS, h.vm.uiState.value.sharePhase)
        assertEquals("网络超时，请稍后重试", h.vm.uiState.value.lastError)
        assertEquals("素材", h.vm.uiState.value.shareMaterial)

        h.close()
    }

    // ═══════════════════ 持续意图静默落盘 ═══════════════════

    @Test
    fun `auto save persists the draft silently and clear silent empties without notice`() {
        val h = createHarness(initialIntention = PersistentIntention(text = "旧意图", enabled = true))

        // 草稿没改过：AutoSave 是空操作，不发提示也不写盘
        h.vm.dispatch(FloatingIntent.AutoSavePersistentIntention)
        assertEquals("旧意图", h.settingsStore.persistentIntention.text)
        assertTrue(h.effects.isEmpty())

        // 草稿改过：静默落盘，不发「已保存」，回执不动
        h.vm.dispatch(FloatingIntent.UpdatePersistentIntentionDraft("新的意图"))
        h.vm.dispatch(FloatingIntent.AutoSavePersistentIntention)
        assertEquals("新的意图", h.settingsStore.persistentIntention.text)
        assertEquals("新的意图", h.vm.uiState.value.settings.persistentIntention.text)
        assertEquals(0, h.vm.uiState.value.intentionSaveReceipt)
        assertTrue(h.effects.isEmpty())

        // 草稿与落盘一致后再次 AutoSave：不重复写
        h.vm.dispatch(FloatingIntent.AutoSavePersistentIntention)
        assertEquals("新的意图", h.settingsStore.persistentIntention.text)
        assertTrue(h.effects.isEmpty())

        // 静默清空：草稿与落盘清空，无任何提示
        h.vm.dispatch(FloatingIntent.ClearPersistentIntentionSilent)
        assertEquals("", h.vm.uiState.value.intentionDraft)
        assertEquals("", h.settingsStore.persistentIntention.text)
        assertEquals("", h.vm.uiState.value.settings.persistentIntention.text)
        assertTrue(h.effects.isEmpty())

        // 开关关闭保留草稿文本：只落 enabled = false
        h.vm.dispatch(FloatingIntent.UpdatePersistentIntentionDraft("想约她看展"))
        h.vm.dispatch(FloatingIntent.SavePersistentIntention)
        h.vm.dispatch(FloatingIntent.TogglePersistentIntention(false))
        assertFalse(h.vm.uiState.value.settings.persistentIntention.enabled)
        assertEquals("想约她看展", h.vm.uiState.value.settings.persistentIntention.text)
        assertEquals("想约她看展", h.vm.uiState.value.intentionDraft)

        h.close()
    }
}
