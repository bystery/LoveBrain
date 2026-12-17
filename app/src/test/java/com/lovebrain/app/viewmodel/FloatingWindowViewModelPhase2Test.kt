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
import com.lovebrain.app.domain.port.PrivateMediaStorePort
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
import com.lovebrain.app.feature.floating.roundFingerprint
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
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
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
        val shareRequests: List<Pair<String, com.lovebrain.app.model.ShareGenerationRequest>> = emptyList(),
        /** 媒体库桩：记录每次「孤儿回收」交出的 key 与协程活跃态，供截图回收用例断言 */
        val media: PrivateMediaStorePort,
        /** 知识库快照：清空它的人物列表才能造出「没有任何人物」 */
        val knowledgeSnapshot: MutableStateFlow<KnowledgeSnapshot>,
        /** 可选应用级协程作用域：用于测试 dispose() 异步 NonCancellable 清理 */
        val appScope: CoroutineScope? = null
    ) {
        fun close() {
            effectJob.cancel()
            vm.dispose()
        }
    }

    /** 往轮次里加一条手打消息：走 UI 实际使用的那条 Intent 路径 */
    private fun say(h: Harness, text: String, role: MessageRole = MessageRole.OTHER) {
        h.vm.dispatch(FloatingIntent.UpdateInputDraft(text))
        h.vm.dispatch(FloatingIntent.AddManualMessage(role))
    }

    /** 模拟一次成功截屏的回传：图已落盘，mediaKey 交到 ViewModel 手上 */
    private fun screenshot(h: Harness, mediaKey: String): Boolean {
        (h.media as? RecordingMediaStore)?.seedChatMedia(mediaKey)
        return h.vm.onCapturedScreenshot(mediaKey)
    }

    /** 交给孤儿回收的 key 都记在这里（按调用顺序）；带图测试使用的聊天图同时提供真实可读字节 */
    private open class RecordingMediaStore : PrivateMediaStorePort {
        val discarded = mutableListOf<Collection<String>>()
        val discardContextWasActive = mutableListOf<Boolean>()
        private val chatBytes = ConcurrentHashMap<String, ByteArray>()

        fun seedChatMedia(key: String) {
            chatBytes[key] = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        }

        override suspend fun saveAvatar(sourceUri: String): String = error("not used")
        override fun openAvatar(key: String): InputStream? = null
        override suspend fun saveChatImageBytes(jpegOrPngBytes: ByteArray): String = error("not used")
        override fun openChatMedia(key: String): InputStream? =
            chatBytes[key]?.let { ByteArrayInputStream(it) }
        override suspend fun readChatMediaBytes(key: String): ByteArray? = chatBytes[key]
        override open suspend fun discardUnreferenced(keys: Collection<String>) {
            discardContextWasActive += currentCoroutineContext().isActive
            discarded += keys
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
        shareOutcomeProvider: (suspend (callIndex: Int) -> com.lovebrain.app.model.ShareGenerationOutcome)? = null,
        appScope: CoroutineScope? = null,
        media: RecordingMediaStore = RecordingMediaStore()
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
        every { gateway.generateStream(any(), any(), any(), any(), any()) } answers {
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
        // 知识库快照挂在一颗可推进的流上：要造「没有任何人物」得连 people 一起清空——
        // ResolveContext.person 有 recent → pinned → 第一个人物 的三级回落，只清选择是空不掉的
        val knowledgeSnapshot = MutableStateFlow(KnowledgeSnapshot(people, personA))
        val knowledge = mockk<KnowledgeRepository>(relaxed = true)
        every { knowledge.observeSnapshot() } returns knowledgeSnapshot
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
            generateReply = GenerateReplyUseCase(gateway, promptComposer, commits, clock, usageRepo, media),
            generateShare = generateShare,
            backgroundCoordinator = backgroundCoordinator,
            coordinator = coordinator,
            media = media,
            appScope = appScope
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
            shareRequests = shareRequests,
            media = media,
            knowledgeSnapshot = knowledgeSnapshot,
            appScope = appScope
        )
    }

    private suspend fun awaitTrue(timeoutMs: Long = 2_000, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) delay(10)
        }
    }

    // ═══════════ 10A: 消息编辑、撤销与草稿防泄漏 ═══════════

    @Test
    fun `removing a message can be undone back into its original slot`() {
        val h = createHarness()
        say(h, "第一句", MessageRole.OTHER)
        say(h, "第二句", MessageRole.SELF)
        say(h, "第三句", MessageRole.OTHER)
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
    fun `10A advisorNoteDraft never leaks across person switch empty removal or cancel`() {
        val h = createHarness()
        say(h, "刚加完班")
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
        say(h, "小鹿发来消息")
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
        say(h, "再聊一句")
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

        say(h, "今天好累")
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

        say(h, "刚下班")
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
        h.vm.dispatch(FloatingIntent.StopGeneration)
        regenGate.complete(Unit)
        awaitTrue { !h.vm.uiState.value.generating }

        val afterStop = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, afterStop.candidates.size)
        assertTrue(afterStop.candidates.first().text.startsWith("old-"))
        assertEquals(oldSelected, afterStop.selectedId)
        // 停止后回到消息屏再追加一条：轮次里的消息随之增长，旧 15 卡与旧选中原样保留（指纹失配 ⇒ 过期）
        say(h, "停止后补充的消息")
        val afterAppend = h.vm.uiState.value.round as RoundState.Results
        assertEquals(listOf("刚下班", "停止后补充的消息"), afterAppend.capturedMessages.map { it.text })
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        assertTrue(afterAppend.isStale)
        assertEquals(oldSelected, afterAppend.selectedId)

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
        say(h, "晚上吃什么")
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

        say(h, "周末有空吗")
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
        say(h, "消息一")
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("温柔点"))
        h.vm.dispatch(FloatingIntent.ConfirmAdvisorNote)
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val results = h.vm.uiState.value.round as RoundState.Results

        // RESULTS 下截屏回传：带图消息追加进轮次（输入变了 ⇒ 过期），候选与选中原样保留
        assertTrue(screenshot(h, "lb_chat_first.jpg"))
        val resultsAfterCapture = h.vm.uiState.value.round as RoundState.Results
        assertEquals(15, resultsAfterCapture.candidates.size)
        assertTrue(resultsAfterCapture.isStale)
        assertEquals(listOf("消息一", ""), resultsAfterCapture.capturedMessages.map { it.text })
        assertEquals("lb_chat_first.jpg", resultsAfterCapture.capturedMessages[1].mediaKey)
        assertTrue(resultsAfterCapture.capturedMessages[1].hasMedia)
        assertFalse(resultsAfterCapture.capturedMessages[0].hasMedia)

        // 返回消息：候选、选中、备注与消息全部原样留在 Results 里
        h.vm.dispatch(FloatingIntent.BackToMessages)
        assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
        val kept = h.vm.uiState.value.round as RoundState.Results
        assertEquals(resultsAfterCapture.candidates, kept.candidates)
        assertEquals("温柔点", kept.advisorNote)
        assertEquals(listOf("消息一", ""), kept.capturedMessages.map { it.text })

        // 结果候选是花钱生成的：回到消息屏后放弃仍要走一次确认
        h.vm.dispatch(FloatingIntent.DiscardRound)
        assertTrue(h.vm.uiState.value.confirmDiscardRound)
        h.vm.dispatch(FloatingIntent.ConfirmDiscardRound)
        assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        assertEquals(PanelScreen.INITIAL, h.vm.uiState.value.screen)

        h.close()
    }

    @Test
    fun `12A a new screenshot marks results stale and blocks next round until regenerated`() = runBlocking {
        val h = createHarness()
        say(h, "消息一")
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val first = h.vm.uiState.value.round as RoundState.Results
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(first.candidates[0].id))

        assertTrue(screenshot(h, "lb_chat_second.jpg"))
        val stale = h.vm.uiState.value.round as RoundState.Results
        assertTrue(stale.isStale)
        assertEquals(first.candidates[0].id, stale.selectedId)

        h.vm.dispatch(FloatingIntent.NextRound)
        coVerify(exactly = 0) { h.knowledge.commitRoundAndArchive(any(), any(), any()) }

        h.vm.dispatch(FloatingIntent.RegenerateReply)
        awaitTrue { h.vm.uiState.value.generating.not() && (h.vm.uiState.value.round as? RoundState.Results)?.isStale == false }
        val fresh = h.vm.uiState.value.round as RoundState.Results
        assertEquals(listOf("消息一", ""), fresh.capturedMessages.map { it.text })
        assertEquals(2, h.streamCallCount())

        h.close()
    }

    // ═══════════════════ Wave 2 · 真流式逐字直出 ═══════════════════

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
            say(h, "周末有空吗")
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

    // ═══════════════════ 13 · 花费统计聚合 ═══════════════════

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

    // ═══════════════════ Results 状态下就地编辑（保留候选） ═══════════════════

    @Test
    fun `editing messages in results keeps candidates and marks stale`() = runBlocking {
        val h = createHarness()
        say(h, "第一句", MessageRole.OTHER)
        say(h, "第二句", MessageRole.SELF)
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

    // ═══════════════════ TapCandidate 单击语义 ═══════════════════

    @Test
    fun `tap candidate selects and copies on first tap and only deselects on second tap`() = runBlocking {
        val h = createHarness()
        say(h, "晚上吃什么")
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
        say(h, "周末有空吗")
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val first = (h.vm.uiState.value.round as RoundState.Results).candidates[0]
        assertNull("生成完不该有默认选中", (h.vm.uiState.value.round as RoundState.Results).selectedId)

        h.vm.dispatch(FloatingIntent.NextRound)
        awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }
        coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), any(), listOf(first.id)) }

        h.close()
    }

    // ═══════════════════ 一键截屏：带图消息增删撤销 / 孤儿回收 / 摘要回填 ═══════════════════

    @Test
    fun `screenshot appends an image message and toggles capturingScreenshot while in flight`() {
        val h = createHarness()
        try {
            assertFalse("空闲时不在截屏中", h.vm.uiState.value.capturingScreenshot)

            h.vm.onScreenshotCaptureStateChanged(true)
            assertTrue(h.vm.uiState.value.capturingScreenshot)

            assertTrue(screenshot(h, "lb_chat_a.jpg"))
            val round = h.vm.uiState.value.round as RoundState.Editing
            assertEquals("", round.messages.single().text)
            assertEquals("lb_chat_a.jpg", round.messages.single().mediaKey)
            assertNull("摘要要等模型生成后才有", round.messages.single().mediaSummary)
            assertEquals(MessageRole.OTHER, round.messages.single().role)
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            assertFalse("截屏落盘后应同步解除 capturingScreenshot", h.vm.uiState.value.capturingScreenshot)

            h.vm.onScreenshotCaptureStateChanged(false)
            assertFalse(h.vm.uiState.value.capturingScreenshot)
        } finally {
            h.close()
        }
    }

    @Test
    fun `screenshot failure clears capturing state and surfaces the message`() {
        val h = createHarness()
        try {
            h.vm.onScreenshotCaptureStateChanged(true)
            h.vm.onScreenshotCaptureFailed("截屏采集需要 Android 11 及以上系统")
            assertFalse(h.vm.uiState.value.capturingScreenshot)
            assertEquals("截屏采集需要 Android 11 及以上系统", h.vm.uiState.value.lastError)
            assertEquals("失败的截屏不往轮次里塞消息", RoundState.Empty, h.vm.uiState.value.round)
        } finally {
            h.close()
        }
    }

    @Test
    fun `screenshot without an active person is rejected and the image is recycled immediately`() = runBlocking {
        val h = createHarness()
        try {
            // 知识库里一个人都不剩：选择再怎么回落也解析不出人物
            h.selectedPersonFlow.value = null
            h.knowledgeSnapshot.value = KnowledgeSnapshot(emptyList(), null)
            awaitTrue { h.vm.uiState.value.activePerson == null }
            h.vm.onScreenshotCaptureStateChanged(true)
            assertFalse(screenshot(h, "lb_chat_orphan.jpg"))
            assertEquals(FloatingWindowViewModel.NO_ACTIVE_PERSON_NOTICE, h.vm.uiState.value.pendingCaptureNotice)
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            // 图在取屏时已落盘：没人认领就必须立刻回收，不等周期清理的 5 分钟宽限
            awaitTrue { (h.media as RecordingMediaStore).discarded.isNotEmpty() }
            assertEquals(listOf(listOf("lb_chat_orphan.jpg")), (h.media as RecordingMediaStore).discarded)
        } finally {
            h.close()
        }
    }

    @Test
    fun `round fingerprint changes when a message gains loses or swaps its media`() {
        val base = CapturedMessage(id = "m1", role = MessageRole.OTHER, text = "[图片]")
        val withoutImage = roundFingerprint(listOf(base), "")
        assertEquals(withoutImage, roundFingerprint(listOf(base.copy(mediaKey = null)), ""))
        val withImage = roundFingerprint(listOf(base.copy(mediaKey = "lb_chat_1.jpg")), "")
        assertNotEquals("带图与否必须改变指纹", withoutImage, withImage)
        assertNotEquals("换一张图必须改变指纹", withImage, roundFingerprint(listOf(base.copy(mediaKey = "lb_chat_2.jpg")), ""))
        // mediaSummary 不参与指纹：摘要回填发生在归档那一刻，不该把刚生成的候选判成过期
        assertEquals(withImage, roundFingerprint(listOf(base.copy(mediaKey = "lb_chat_1.jpg", mediaSummary = "摘要")), ""))
    }

    @Test
    fun `removing an image message keeps the file until the undo window expires then recycles it`() = runBlocking {
        val h = createHarness()
        try {
            assertTrue(screenshot(h, "lb_chat_undo.jpg"))
            val image = (h.vm.uiState.value.round as RoundState.Editing).messages.single()

            h.vm.dispatch(FloatingIntent.RemoveMessage(image.id))
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            assertEquals("撤销窗口内不回收", 0, (h.media as RecordingMediaStore).discarded.size)

            // 撤销：消息原样回到轮次，图始终没被回收
            h.vm.dispatch(FloatingIntent.UndoRemoveMessage)
            assertEquals(listOf(image), (h.vm.uiState.value.round as RoundState.Editing).messages)
            assertNull(h.vm.uiState.value.pendingMessageRemoval)

            // 再删一次并推进虚拟时钟越过撤销窗口：这张图再无人引用，交给媒体库回收
            h.vm.dispatch(FloatingIntent.RemoveMessage(image.id))
            assertNotNull(h.vm.uiState.value.pendingMessageRemoval)
            testDispatcher.scheduler.advanceTimeBy(FloatingWindowViewModel.REMOVAL_UNDO_WINDOW_MS)
            testDispatcher.scheduler.runCurrent()
            assertEquals(listOf(listOf("lb_chat_undo.jpg")), (h.media as RecordingMediaStore).discarded)
            assertNull(h.vm.uiState.value.pendingMessageRemoval)
        } finally {
            h.close()
        }
    }

    @Test
    fun `discarding a round recycles every image it still holds`() = runBlocking {
        val h = createHarness()
        try {
            assertTrue(screenshot(h, "lb_chat_d1.jpg"))
            assertTrue(screenshot(h, "lb_chat_d2.jpg"))
            assertEquals(2, (h.vm.uiState.value.round as RoundState.Editing).messages.size)

            h.vm.dispatch(FloatingIntent.DiscardRound)
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            awaitTrue { (h.media as RecordingMediaStore).discarded.isNotEmpty() }
            assertEquals(
                listOf(listOf("lb_chat_d1.jpg", "lb_chat_d2.jpg")),
                (h.media as RecordingMediaStore).discarded
            )
        } finally {
            h.close()
        }
    }

    @Test
    fun `deleting one image does not recycle an image still used by a sibling message`() = runBlocking {
        val h = createHarness()
        try {
            // 两条消息共用同一张图（删了又撤销再截同一 key 的极端情形）：删掉其一不应回收
            assertTrue(screenshot(h, "lb_chat_shared.jpg"))
            assertTrue(screenshot(h, "lb_chat_shared.jpg"))
            val messages = (h.vm.uiState.value.round as RoundState.Editing).messages

            h.vm.dispatch(FloatingIntent.RemoveMessage(messages[0].id))
            testDispatcher.scheduler.advanceTimeBy(FloatingWindowViewModel.REMOVAL_UNDO_WINDOW_MS)
            testDispatcher.scheduler.runCurrent()
            assertNull(h.vm.uiState.value.pendingMessageRemoval)
            // 共用图仍在轮次里，不应有任何回收
            assertTrue("仍有消息引用这张图，不许回收", (h.media as RecordingMediaStore).discarded.isEmpty())
            assertEquals(listOf(messages[1]), (h.vm.uiState.value.round as RoundState.Editing).messages)
        } finally {
            h.close()
        }
    }

    @Test
    fun `switching person recycles the images of the round that no longer belongs to anyone`() = runBlocking {
        val h = createHarness()
        try {
            assertTrue(screenshot(h, "lb_chat_p1.jpg"))
            assertTrue(screenshot(h, "lb_chat_p2.jpg"))
            assertEquals(2, (h.vm.uiState.value.round as RoundState.Editing).messages.size)

            h.selectedPersonFlow.value = personB
            awaitTrue { h.vm.uiState.value.activePerson?.id == personB }
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            awaitTrue { (h.media as RecordingMediaStore).discarded.isNotEmpty() }
            assertEquals(listOf(listOf("lb_chat_p1.jpg", "lb_chat_p2.jpg")), (h.media as RecordingMediaStore).discarded)
        } finally {
            h.close()
        }
    }

    @Test
    fun `next round backfills multiline image summaries onto results and archive without marking stale`() = runBlocking {
        val summary1 = "对方：今晚加班到九点\n我：辛苦了记得先吃点热乎的\n对方：[表情：委屈撇嘴]"
        val summary2 = "对方：刚到家啦\n我：[图片：热腾腾的拉面]\n对方：好香！"
        val replyWithSummaries = buildReplyJson("sum").trim().trimEnd('}') +
            ",\"image_summaries\":[\"${summary1.replace("\n", "\\n")}\",\"${summary2.replace("\n", "\\n")}\"]}"
        val h = createHarness(streamProvider = { flow { emit(StreamEvent.Complete(replyWithSummaries)) } })
        try {
            say(h, "先聊一句")
            assertTrue(screenshot(h, "lb_chat_s1.jpg"))
            assertTrue(screenshot(h, "lb_chat_s2.jpg"))
            val texts = (h.vm.uiState.value.round as RoundState.Editing).messages.map { it.text }
            assertEquals(listOf("先聊一句", "", ""), texts)

            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            val results = h.vm.uiState.value.round as RoundState.Results
            assertNull("本轮必须以完成收口，lastError=${h.vm.uiState.value.lastError}", h.vm.uiState.value.lastError)
            assertFalse("多行描述回填到 Results.capturedMessages 不得触发 isStale", results.isStale)
            assertEquals(listOf(summary1, summary2), results.imageSummaries)
            assertNull("非图片消息不挂摘要", results.capturedMessages[0].mediaSummary)
            assertEquals("生成完成后立即回填第一张多行描述", summary1, results.capturedMessages[1].mediaSummary)
            assertEquals("生成完成后立即回填第二张多行描述", summary2, results.capturedMessages[2].mediaSummary)

            // 返回消息屏查看再切回结果屏，描述与结果态完整保留且仍不触发 stale
            h.vm.dispatch(FloatingIntent.BackToMessages)
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            val viewedInMessages = h.vm.uiState.value.round as RoundState.Results
            assertEquals(summary1, viewedInMessages.capturedMessages[1].mediaSummary)
            assertFalse(viewedInMessages.isStale)

            h.vm.dispatch(FloatingIntent.SwitchScreen(PanelScreen.RESULTS))
            h.vm.dispatch(FloatingIntent.NextRound)
            awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }

            val archived = slot<List<CapturedMessage>>()
            coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), capture(archived), any()) }
            assertEquals(null, archived.captured[0].mediaSummary)
            assertEquals(summary1, archived.captured[1].mediaSummary)
            assertEquals(summary2, archived.captured[2].mediaSummary)
            assertEquals("lb_chat_s1.jpg", archived.captured[1].mediaKey)
            assertEquals("lb_chat_s2.jpg", archived.captured[2].mediaKey)
        } finally {
            h.close()
        }
    }

    @Test
    fun `multiline image summary normalization preserves newlines up to 2000 chars and never marks results stale`() = runBlocking {
        val longDialogue = "对方：" + "聊".repeat(2_200)
        val replyWithLongSummary = buildReplyJson("long").trim().trimEnd('}') +
            ",\"image_summaries\":[\"${longDialogue}\"]}"
        val h = createHarness(streamProvider = { flow { emit(StreamEvent.Complete(replyWithLongSummary)) } })
        try {
            assertTrue(screenshot(h, "lb_chat_long.jpg"))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }

            val results = h.vm.uiState.value.round as RoundState.Results
            assertFalse("超长多行摘要截断回填不得触发 isStale", results.isStale)
            assertEquals(FloatingWindowViewModel.IMAGE_SUMMARY_MAX_LENGTH, results.capturedMessages.single().mediaSummary?.length)
            assertTrue(results.capturedMessages.single().mediaSummary!!.startsWith("对方："))

            h.vm.dispatch(FloatingIntent.NextRound)
            awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }

            val archived = slot<List<CapturedMessage>>()
            coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), capture(archived), any()) }
            assertEquals(FloatingWindowViewModel.IMAGE_SUMMARY_MAX_LENGTH, archived.captured.single().mediaSummary?.length)
        } finally {
            h.close()
        }
    }

    @Test
    fun `dispose cleans up unarchived round and pending removal images via NonCancellable without touching committed or committing rounds`() = runBlocking {
        // 1) 未归档轮次 + 待撤销删除中的截图：dispose 必须经 NonCancellable 一次性回收全部孤儿
        val unarchived = createHarness()
        assertTrue(screenshot(unarchived, "lb_chat_disp_1.jpg"))
        assertTrue(screenshot(unarchived, "lb_chat_disp_2.jpg"))
        assertTrue(screenshot(unarchived, "lb_chat_disp_pending.jpg"))
        val msgs = (unarchived.vm.uiState.value.round as RoundState.Editing).messages
        unarchived.vm.dispatch(FloatingIntent.RemoveMessage(msgs[0].id))
        assertNotNull(unarchived.vm.uiState.value.pendingMessageRemoval)

        unarchived.effectJob.cancel()
        unarchived.vm.disposeAndAwait()
        assertEquals(
            listOf(listOf("lb_chat_disp_2.jpg", "lb_chat_disp_pending.jpg", "lb_chat_disp_1.jpg")),
            (unarchived.media as RecordingMediaStore).discarded
        )
        assertTrue(
            "NonCancellable 清理协程必须处于活跃态完成",
            (unarchived.media as RecordingMediaStore).discardContextWasActive.all { it }
        )

        // 2) 已归档轮次：dispose 绝不误回收已入库图片
        val archived = createHarness()
        assertTrue(screenshot(archived, "lb_chat_archived.jpg"))
        archived.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { archived.vm.uiState.value.round is RoundState.Results && !archived.vm.uiState.value.generating }
        archived.vm.dispatch(FloatingIntent.NextRound)
        awaitTrue { !archived.vm.uiState.value.committingRound && archived.vm.uiState.value.round == RoundState.Empty }

        archived.effectJob.cancel()
        archived.vm.disposeAndAwait()
        assertTrue(
            "已归档轮次在 dispose 时不得回收图片",
            (archived.media as RecordingMediaStore).discarded.isEmpty()
        )

        // 3) 正在归档提交中（committingRound = true）：dispose 绝不与 Room 事务竞争删除
        val commitEntered = CompletableDeferred<Unit>()
        val commitGate = CompletableDeferred<Unit>()
        val committing = createHarness(commitAnswer = { _, _, _ ->
            commitEntered.complete(Unit)
            commitGate.await()
            CommitResult.Success
        })
        try {
            assertTrue(screenshot(committing, "lb_chat_committing.jpg"))
            committing.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { committing.vm.uiState.value.round is RoundState.Results && !committing.vm.uiState.value.generating }
            committing.vm.dispatch(FloatingIntent.NextRound)
            commitEntered.await()
            assertTrue(committing.vm.uiState.value.committingRound)

            committing.effectJob.cancel()
            committing.vm.disposeAndAwait()
            assertTrue(
                "归档提交进行中 dispose 不得抢先删除图片",
                (committing.media as RecordingMediaStore).discarded.isEmpty()
            )
        } finally {
            commitGate.complete(Unit)
        }

        // 4) 生产 dispose() 携带应用级 backgroundScope 时：非阻塞切到 backgroundScope + NonCancellable 完成回收
        val appScope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val withAppScope = createHarness(appScope = appScope)
            assertTrue(screenshot(withAppScope, "lb_chat_bg_clean.jpg"))
            withAppScope.close()
            awaitTrue { (withAppScope.media as RecordingMediaStore).discarded.isNotEmpty() }
            assertEquals(
                listOf(listOf("lb_chat_bg_clean.jpg")),
                (withAppScope.media as RecordingMediaStore).discarded
            )
        } finally {
            appScope.cancel()
        }
    }

    @Test
    fun `capturingScreenshot blocks concurrent generate and manual add while allowing stop`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            if (call == 1) {
                flow {
                    emit(StreamEvent.Chunk("{\"recommended\":\"正在吐字\""))
                    entered.complete(Unit)
                    gate.await()
                }
            } else {
                flow { emit(StreamEvent.Complete(buildReplyJson())) }
            }
        })
        try {
            say(h, "第一句")
            h.vm.onScreenshotCaptureStateChanged(true)
            h.vm.dispatch(FloatingIntent.UpdateInputDraft("截屏中手打"))
            h.vm.dispatch(FloatingIntent.AddManualMessage(MessageRole.SELF))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            assertEquals("截屏进行中不得追加手打消息", 1, h.vm.uiState.value.round.roundMessages.size)
            assertEquals("截屏进行中不得发起生成", 0, h.streamCallCount())

            h.vm.onScreenshotCaptureStateChanged(false)
            h.vm.dispatch(FloatingIntent.GenerateReply)
            entered.await()

            // 生成中触发截屏：允许停止当前生成
            h.vm.onScreenshotCaptureStateChanged(true)
            h.vm.dispatch(FloatingIntent.StopGeneration)
            gate.complete(Unit)
            awaitTrue { !h.vm.uiState.value.generating }
            assertEquals(1, h.streamCallCount())
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `screenshot only round with zero typed text generates 15 replies and archives image summary`() = runBlocking {
        val replyWithSummary = buildReplyJson("shot").trim().trimEnd('}') +
            ",\"image_summaries\":[\"对方在微信问今晚几点下班\"]}"
        val h = createHarness(streamProvider = { flow { emit(StreamEvent.Complete(replyWithSummary)) } })
        try {
            assertTrue("仅点一次截屏即应进入可生成态", screenshot(h, "lb_chat_only.jpg"))
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            assertEquals(1, h.vm.uiState.value.round.roundMessages.size)

            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            val results = h.vm.uiState.value.round as RoundState.Results
            assertNull("纯截屏无手打文字必须顺利生成，lastError=${h.vm.uiState.value.lastError}", h.vm.uiState.value.lastError)
            assertEquals(15, results.candidates.size)
            assertEquals(listOf("对方在微信问今晚几点下班"), results.imageSummaries)

            h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(results.candidates.first().id))
            h.vm.dispatch(FloatingIntent.NextRound)
            awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }

            val archived = slot<List<CapturedMessage>>()
            coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), capture(archived), any()) }
            assertEquals("lb_chat_only.jpg", archived.captured.first().mediaKey)
            assertEquals("对方在微信问今晚几点下班", archived.captured.first().mediaSummary)
        } finally {
            h.close()
        }
    }

    @Test
    fun `fewer summaries than images leaves the extra images without a summary`() = runBlocking {
        val replyWithOneSummary = buildReplyJson("one").trim().trimEnd('}') + ",\"image_summaries\":[\"只有第一张\"]}"
        val h = createHarness(streamProvider = { flow { emit(StreamEvent.Complete(replyWithOneSummary)) } })
        try {
            assertTrue(screenshot(h, "lb_chat_x1.jpg"))
            assertTrue(screenshot(h, "lb_chat_x2.jpg"))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            h.vm.dispatch(FloatingIntent.NextRound)
            awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }

            val archived = slot<List<CapturedMessage>>()
            coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), capture(archived), any()) }
            assertEquals("只有第一张", archived.captured[0].mediaSummary)
            assertNull("没有第二条摘要可挂", archived.captured[1].mediaSummary)
        } finally {
            h.close()
        }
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

    // ═══════════════════ Round 2 · 竞态根治、摘要防串位与背景回收 ═══════════════════

    @Test
    fun `screenshot rejected and recycled immediately when person switches deletes or commits mid-capture`() = runBlocking {
        val h = createHarness()
        try {
            val media = h.media as RecordingMediaStore

            // 1) 截屏中途从 personA 切到 personB：拒收并立刻经 backgroundScope 回收，严禁跨人污染
            h.vm.onScreenshotCaptureStateChanged(true)
            h.selectedPersonFlow.value = personB
            awaitTrue { h.vm.uiState.value.activePerson?.id == personB }
            assertFalse(screenshot(h, "lb_chat_person_a.jpg"))
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            assertFalse(h.vm.uiState.value.capturingScreenshot)
            awaitTrue { media.discarded.isNotEmpty() }
            assertEquals(listOf(listOf("lb_chat_person_a.jpg")), media.discarded)

            // 2) 截屏中途删掉发起人物 personB（回落到 personA）：同样拒收并立刻回收
            h.vm.onScreenshotCaptureStateChanged(true)
            h.knowledgeSnapshot.value = KnowledgeSnapshot(listOf(PersonSummary(personA, "安安", "")), null)
            h.selectedPersonFlow.value = null
            awaitTrue { h.vm.uiState.value.activePerson?.id == personA }
            assertFalse(screenshot(h, "lb_chat_deleted_b.jpg"))
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            assertFalse(h.vm.uiState.value.capturingScreenshot)
            awaitTrue { media.discarded.size == 2 }
            assertEquals(listOf("lb_chat_deleted_b.jpg"), media.discarded[1])

            // 3) 正在 committingRound 时截屏回传：拒收并立刻回收
            val commitEntered = CompletableDeferred<Unit>()
            val commitGate = CompletableDeferred<Unit>()
            val committingHarness = createHarness(commitAnswer = { _, _, _ ->
                commitEntered.complete(Unit)
                commitGate.await()
                CommitResult.Success
            })
            try {
                say(committingHarness, "准备归档的消息")
                committingHarness.vm.dispatch(FloatingIntent.GenerateReply)
                awaitTrue {
                    committingHarness.vm.uiState.value.round is RoundState.Results &&
                        !committingHarness.vm.uiState.value.generating
                }
                committingHarness.vm.dispatch(FloatingIntent.NextRound)
                commitEntered.await()
                assertTrue(committingHarness.vm.uiState.value.committingRound)

                committingHarness.vm.onScreenshotCaptureStateChanged(true)
                assertFalse(screenshot(committingHarness, "lb_chat_during_commit.jpg"))
                assertFalse(committingHarness.vm.uiState.value.capturingScreenshot)
                val commitMedia = committingHarness.media as RecordingMediaStore
                awaitTrue { commitMedia.discarded.isNotEmpty() }
                assertEquals(listOf(listOf("lb_chat_during_commit.jpg")), commitMedia.discarded)
            } finally {
                commitGate.complete(Unit)
                committingHarness.close()
            }
        } finally {
            h.close()
        }
    }

    @Test
    fun `editing messages in results clears stale imageSummaries and mediaSummary`() = runBlocking {
        val regenChunkClosed = CompletableDeferred<Unit>()
        val regenGate = CompletableDeferred<Unit>()
        val summaryA = "对方：第一张摘要\n我：收到"
        val summaryB = "对方：第二张摘要\n我：好的"
        val freshSummary1 = "重排后第一张新摘要"
        val freshSummary2 = "重排后第二张新摘要"
        val replyWithSummaries = buildReplyJson("edit").trim().trimEnd('}') +
            ",\"image_summaries\":[\"${summaryA.replace("\n", "\\n")}\",\"${summaryB.replace("\n", "\\n")}\"]}"
        val regenReplyWithSummaries = buildReplyJson("regen")
            .replaceFirst("regen-肯定饿坏了", "重排后首条闭合")
            .trim().trimEnd('}') +
            ",\"image_summaries\":[\"$freshSummary1\",\"$freshSummary2\"]}"

        val h = createHarness(streamProvider = { call ->
            if (call == 1) {
                flow { emit(StreamEvent.Complete(replyWithSummaries)) }
            } else if (call == 2) {
                flow {
                    emit(StreamEvent.Chunk("{\"tones\":{\"warm\":\"重排后首条闭合\""))
                    regenChunkClosed.complete(Unit)
                    regenGate.await()
                    emit(StreamEvent.Complete(regenReplyWithSummaries))
                }
            } else {
                flow { emit(StreamEvent.Complete(replyWithSummaries)) }
            }
        })
        try {
            assertTrue(screenshot(h, "lb_chat_e1.jpg"))
            assertTrue(screenshot(h, "lb_chat_e2.jpg"))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            val initial = h.vm.uiState.value.round as RoundState.Results
            assertEquals(listOf(summaryA, summaryB), initial.imageSummaries)
            assertEquals(summaryA, initial.capturedMessages[0].mediaSummary)
            assertEquals(summaryB, initial.capturedMessages[1].mediaSummary)

            // 1) 调整消息顺序（MoveMessage）：立刻清空旧 imageSummaries 与消息上旧 mediaSummary
            h.vm.dispatch(FloatingIntent.MoveMessage(initial.capturedMessages[0].id, toIndex = 1))
            val afterMove = h.vm.uiState.value.round as RoundState.Results
            assertTrue("重排后旧 imageSummaries 必须清空", afterMove.imageSummaries.isEmpty())
            assertTrue("重排后消息上的旧 mediaSummary 必须清空", afterMove.capturedMessages.all { it.mediaSummary == null })
            assertTrue(afterMove.isStale)

            // 2) 重生成流式已闭合一卡但尚未 Completed 时再次调序：不得在 Completed 时复活旧摘要
            h.vm.dispatch(FloatingIntent.RegenerateReply)
            regenChunkClosed.await()
            awaitTrue {
                (h.vm.uiState.value.round as? RoundState.Results)
                    ?.candidates?.firstOrNull()?.generationId != initial.candidates.first().generationId
            }
            val streamingRound = h.vm.uiState.value.round as RoundState.Results
            h.vm.dispatch(FloatingIntent.MoveMessage(streamingRound.capturedMessages[0].id, toIndex = 1))
            assertTrue((h.vm.uiState.value.round as RoundState.Results).imageSummaries.isEmpty())

            regenGate.complete(Unit)
            awaitTrue {
                !h.vm.uiState.value.generating &&
                    (h.vm.uiState.value.round as? RoundState.Results)?.isStale == false
            }
            val afterRegen = h.vm.uiState.value.round as RoundState.Results
            assertEquals(listOf(freshSummary1, freshSummary2), afterRegen.imageSummaries)
            assertEquals(freshSummary1, afterRegen.capturedMessages[0].mediaSummary)
            assertEquals(freshSummary2, afterRegen.capturedMessages[1].mediaSummary)

            // 3) 删除消息（RemoveMessage）：清空 imageSummaries 与 mediaSummary
            h.vm.dispatch(FloatingIntent.RemoveMessage(afterRegen.capturedMessages[0].id))
            val afterRemove = h.vm.uiState.value.round as RoundState.Results
            assertTrue("删除消息后旧 imageSummaries 必须清空", afterRemove.imageSummaries.isEmpty())
            assertNull(afterRemove.capturedMessages.single().mediaSummary)

            // 4) 切换归属（ToggleMessageRole）：同样清空
            h.vm.dispatch(FloatingIntent.ToggleMessageRole(afterRemove.capturedMessages.single().id, MessageRole.SELF))
            val afterToggle = h.vm.uiState.value.round as RoundState.Results
            assertTrue(afterToggle.imageSummaries.isEmpty())
            assertNull(afterToggle.capturedMessages.single().mediaSummary)

            // 5) 再次生成拿到新摘要后，追加手打消息（appendMessage）：同样清空旧 imageSummaries 与 mediaSummary
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue {
                !h.vm.uiState.value.generating &&
                    (h.vm.uiState.value.round as? RoundState.Results)?.imageSummaries?.isNotEmpty() == true
            }
            say(h, "补充一句")
            val afterAppend = h.vm.uiState.value.round as RoundState.Results
            assertTrue("追加消息后旧 imageSummaries 必须清空", afterAppend.imageSummaries.isEmpty())
            assertTrue("追加消息后旧 mediaSummary 必须清空", afterAppend.capturedMessages.all { it.mediaSummary == null })
        } finally {
            regenGate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `dispose always recycles orphan images via backgroundScope NonCancellable even without appScope`() = runBlocking {
        // 1) 未传外部 appScope（backgroundScope === scope）：dispose 取消 scope 后仍必须触发 NonCancellable 背景回收
        val noAppScope = createHarness()
        assertTrue(screenshot(noAppScope, "lb_chat_ns_1.jpg"))
        assertTrue(screenshot(noAppScope, "lb_chat_ns_2.jpg"))
        val msgs = (noAppScope.vm.uiState.value.round as RoundState.Editing).messages
        noAppScope.vm.dispatch(FloatingIntent.RemoveMessage(msgs[0].id))

        noAppScope.close()
        val noAppMedia = noAppScope.media as RecordingMediaStore
        awaitTrue { noAppMedia.discarded.isNotEmpty() }
        assertEquals(listOf(listOf("lb_chat_ns_2.jpg", "lb_chat_ns_1.jpg")), noAppMedia.discarded)
        assertTrue(
            "dispose 在 backgroundScope + NonCancellable 中执行时协程上下文必须保持活跃",
            noAppMedia.discardContextWasActive.all { it }
        )

        // 2) 传入外部 appScope 且其随后被取消：已进入 NonCancellable 的回收仍完整完成
        val discardEntered = CompletableDeferred<Unit>()
        val discardGate = CompletableDeferred<Unit>()
        val suspendingMedia = object : RecordingMediaStore() {
            override suspend fun discardUnreferenced(keys: Collection<String>) {
                discardEntered.complete(Unit)
                discardGate.await()
                super.discardUnreferenced(keys)
            }
        }
        val appScope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            val withAppScope = createHarness(appScope = appScope, media = suspendingMedia)
            assertTrue(screenshot(withAppScope, "lb_chat_nc_appscope.jpg"))
            withAppScope.close()
            discardEntered.await()
            // 即使外部 appScope 在回收执行中途被取消，NonCancellable 仍保证 discardUnreferenced 完成
            appScope.cancel()
            discardGate.complete(Unit)
            awaitTrue { suspendingMedia.discarded.isNotEmpty() }
            assertEquals(listOf(listOf("lb_chat_nc_appscope.jpg")), suspendingMedia.discarded)
            assertTrue(suspendingMedia.discardContextWasActive.all { it })
        } finally {
            discardGate.complete(Unit)
            appScope.cancel()
        }

        // 3) 截屏进行中触发 dispose：必须复位 capturingScreenshot，避免重建后永久锁死
        val inFlightCapture = createHarness()
        inFlightCapture.vm.onScreenshotCaptureStateChanged(true)
        assertTrue(inFlightCapture.vm.uiState.value.capturingScreenshot)
        inFlightCapture.close()
        assertFalse("dispose 后不得残留 capturingScreenshot = true", inFlightCapture.vm.uiState.value.capturingScreenshot)
    }

    @Test
    fun `appending manual message or screenshot cancels in-flight share and resets sharePhase to IDLE`() = runBlocking {
        val enteredShare = CompletableDeferred<Unit>()
        val shareGate = CompletableDeferred<Unit>()
        val shareDeferred = CompletableDeferred<com.lovebrain.app.model.ShareGenerationOutcome>()
        var shareCall = 0
        val h = createHarness(shareOutcomeProvider = { callIdx ->
            shareCall = callIdx
            if (callIdx == 1 || callIdx == 3) {
                enteredShare.complete(Unit)
                shareGate.await()
                shareDeferred.await()
            } else {
                com.lovebrain.app.model.ShareGenerationOutcome.Completed(
                    com.lovebrain.app.model.ShareGenerationResult(
                        generationId = GenerationId("share_done_$callIdx"),
                        results = listOf(com.lovebrain.app.model.ShareResult("分享结果", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
            }
        })
        try {
            // 1) SHARE 生成中收到新截屏：取消在途 SHARE 并复位 sharePhase = IDLE
            h.vm.dispatch(FloatingIntent.OpenShareTags)
            h.vm.dispatch(FloatingIntent.UpdateShareMaterial("准备分享的话题"))
            h.vm.dispatch(FloatingIntent.ToggleShareType("生活趣事"))
            h.vm.dispatch(FloatingIntent.GenerateShare)
            enteredShare.await()
            assertEquals(SharePhase.RESULTS, h.vm.uiState.value.sharePhase)
            assertTrue(h.vm.uiState.value.generating)

            assertTrue(screenshot(h, "lb_chat_cancel_share_1.jpg"))
            assertFalse("新截屏到达必须取消在途 SHARE", h.vm.uiState.value.generating)
            assertEquals(SharePhase.IDLE, h.vm.uiState.value.sharePhase)
            assertTrue(h.vm.uiState.value.shareResults.isEmpty())
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)

            // 2) SHARE 结果态收到新截屏：复位 sharePhase = IDLE 并清空 shareResults
            h.vm.dispatch(FloatingIntent.OpenShareTags)
            h.vm.dispatch(FloatingIntent.UpdateShareMaterial("第二次分享"))
            h.vm.dispatch(FloatingIntent.GenerateShare)
            awaitTrue { h.vm.uiState.value.sharePhase == SharePhase.RESULTS && !h.vm.uiState.value.generating }
            assertEquals(1, h.vm.uiState.value.shareResults.size)

            assertTrue(screenshot(h, "lb_chat_cancel_share_2.jpg"))
            assertEquals(SharePhase.IDLE, h.vm.uiState.value.sharePhase)
            assertTrue(h.vm.uiState.value.shareResults.isEmpty())

            // 3) SHARE 生成中追加手打消息：同样取消在途 SHARE、复位 sharePhase = IDLE，迟到回包不得落回
            val enteredShare3 = CompletableDeferred<Unit>()
            val shareGate3 = CompletableDeferred<Unit>()
            val hManual = createHarness(shareOutcomeProvider = {
                enteredShare3.complete(Unit)
                shareGate3.await()
                com.lovebrain.app.model.ShareGenerationOutcome.Completed(
                    com.lovebrain.app.model.ShareGenerationResult(
                        generationId = GenerationId("share_late_manual"),
                        results = listOf(com.lovebrain.app.model.ShareResult("迟到分享结果", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
            })
            try {
                hManual.vm.dispatch(FloatingIntent.OpenShareTags)
                hManual.vm.dispatch(FloatingIntent.UpdateShareMaterial("手打消息打断分享"))
                hManual.vm.dispatch(FloatingIntent.GenerateShare)
                enteredShare3.await()
                assertEquals(SharePhase.RESULTS, hManual.vm.uiState.value.sharePhase)
                assertTrue(hManual.vm.uiState.value.generating)

                say(hManual, "新到的手打消息")
                assertFalse("新手打消息必须取消在途 SHARE", hManual.vm.uiState.value.generating)
                assertEquals(SharePhase.IDLE, hManual.vm.uiState.value.sharePhase)
                assertTrue(hManual.vm.uiState.value.shareResults.isEmpty())
                assertEquals(PanelScreen.MESSAGES, hManual.vm.uiState.value.screen)

                shareGate3.complete(Unit)
                delay(100)
                assertEquals(SharePhase.IDLE, hManual.vm.uiState.value.sharePhase)
                assertTrue(hManual.vm.uiState.value.shareResults.isEmpty())
            } finally {
                shareGate3.complete(Unit)
                hManual.close()
            }
        } finally {
            shareGate.complete(Unit)
            shareDeferred.complete(
                com.lovebrain.app.model.ShareGenerationOutcome.Completed(
                    com.lovebrain.app.model.ShareGenerationResult(
                        generationId = GenerationId("share_late_1"),
                        results = listOf(com.lovebrain.app.model.ShareResult("迟到结果", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
            )
            h.close()
        }
    }
}
