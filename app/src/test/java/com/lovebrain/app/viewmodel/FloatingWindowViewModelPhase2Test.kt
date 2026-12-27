package com.lovebrain.app.viewmodel

import com.lovebrain.app.AppConfig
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
import com.lovebrain.app.domain.usecase.ParseVisionUseCase
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.ReplyGenerationProgress
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.feature.floating.StreamingCandidate
import com.lovebrain.app.feature.floating.roundFingerprint
import com.lovebrain.app.feature.floating.roundMessages
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.MediaParseStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.ShareGenerationOutcome
import com.lovebrain.app.model.ShareGenerationResult
import com.lovebrain.app.model.ShareResult
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.model.VisionParseOutcome
import com.lovebrain.app.model.VisionParseRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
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
import java.util.concurrent.atomic.AtomicInteger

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

    private fun buildReplyJson(prefix: String = "v1", count: Int = 15): String {
        val ideas = (1 until count).joinToString(",") { i ->
            """{"text":"$prefix-候选$i","tag":"标签$i"}"""
        }
        return """
            {
              "recommended": "$prefix-终于解放了 先吃口热乎的",
              "ideas": [$ideas]
            }
        """.trimIndent()
    }

    private fun buildCustomReplyJson(
        recommended: String = "终于解放了 先吃口热乎的",
        ideas: List<Pair<String, String>> = emptyList()
    ): String {
        val ideaJson = ideas.joinToString(",") { (text, tag) ->
            """{"text":"$text","tag":"$tag"}"""
        }
        return """{"recommended":"$recommended","ideas":[$ideaJson]}"""
    }

    private class FakeSettingsStore : SettingsStorePort {
        override val isEncryptedStorageReady: Boolean = true
        override var themeId: ThemeId = ThemeId.DEFAULT
        override var selectedPersonId: String? = null
        override var activeTicketId: String? = null
        override var chatStyle: ChatStyle = ChatStyle.DEFAULT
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
        val effectJob: kotlinx.coroutines.Job,
        /** 逐条用量账本：推进它就是往「顶部花费统计行」喂真实数据 */
        val usageEntries: MutableStateFlow<List<UsageEntry>> = MutableStateFlow(emptyList()),
        val shareRequests: List<Pair<String, com.lovebrain.app.model.ShareGenerationRequest>> = emptyList(),
        /** 媒体库桩：记录每次「孤儿回收」交出的 key 与协程活跃态，供截图回收用例断言 */
        val media: PrivateMediaStorePort,
        /** 知识库快照：清空它的人物列表才能造出「没有任何人物」 */
        val knowledgeSnapshot: MutableStateFlow<KnowledgeSnapshot>,
        /** 可选应用级协程作用域：用于测试 dispose() 异步 NonCancellable 清理 */
        val appScope: CoroutineScope? = null,
        val captureSettingsFlow: MutableStateFlow<CaptureSettings> = MutableStateFlow(CaptureSettings()),
        val permissionsFlow: MutableStateFlow<PermissionSnapshot> = MutableStateFlow(PermissionSnapshot()),
        val visionRequests: CopyOnWriteArrayList<VisionParseRequest> = CopyOnWriteArrayList(),
        val capturedReplyUserPrompts: CopyOnWriteArrayList<String> = CopyOnWriteArrayList(),
        val coordinator: ForegroundOperationCoordinator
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

    /** 模拟一次相册上传图片回传：图已落盘，mediaKey 交到 ViewModel 手上 */
    private fun uploadImage(h: Harness, mediaKey: String): Boolean {
        (h.media as? RecordingMediaStore)?.seedChatMedia(mediaKey)
        return h.vm.onUploadedImage(mediaKey)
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
        streamRequestProvider: ((callIndex: Int, systemPrompt: String, userPrompt: String) -> Flow<StreamEvent>)? = null,
        commitAnswer: suspend (com.lovebrain.app.model.RoundContext, List<CapturedMessage>, List<CandidateId>) -> CommitResult = { _, _, _ ->
            CommitResult.Success
        },
        shareOutcomeProvider: (suspend (callIndex: Int) -> com.lovebrain.app.model.ShareGenerationOutcome)? = null,
        visionOutcomeProvider: suspend (VisionParseRequest) -> VisionParseOutcome = { req ->
            VisionParseOutcome.Completed(
                text = "对方：默认解析文本",
                usage = usageEntry(at = System.currentTimeMillis(), micros = 500)
            )
        },
        appScope: CoroutineScope? = null,
        media: RecordingMediaStore = RecordingMediaStore(),
        initialCaptureSettings: CaptureSettings = CaptureSettings(),
        initialPermissions: PermissionSnapshot = PermissionSnapshot(),
        supportsScreenshotCapture: Boolean = true,
        providersFlow: Flow<ProviderSnapshot>? = null
    ): Harness {
        val selectedPersonFlow = MutableStateFlow<PersonId?>(personA)
        val profileFlow = MutableStateFlow(initialProfile)
        val captureSettingsFlow = MutableStateFlow(initialCaptureSettings)
        val permissionsFlow = MutableStateFlow(initialPermissions)
        val visionRequests = CopyOnWriteArrayList<VisionParseRequest>()
        val capturedReplyUserPrompts = CopyOnWriteArrayList<String>()
        val settingsStore = FakeSettingsStore().apply {
            persistentIntention = initialIntention
        }
        val assistantService = mockk<AssistantServicePort>(relaxed = true) {
            every { permissions } returns permissionsFlow
        }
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
            capturedReplyUserPrompts += secondArg<String>()
            streamRequestProvider?.invoke(calls, firstArg(), secondArg()) ?: streamProvider(calls)
        }
        every { gateway.generateStream(any(), any(), any(), any(), any()) } answers {
            calls++
            capturedReplyUserPrompts += secondArg<String>()
            streamRequestProvider?.invoke(calls, firstArg(), secondArg()) ?: streamProvider(calls)
        }
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } answers {
            calls++
            capturedReplyUserPrompts += secondArg<String>()
            streamRequestProvider?.invoke(calls, firstArg(), secondArg()) ?: streamProvider(calls)
        }
        coEvery { gateway.generateRawWithMetadata(any(), any(), any(), any(), any()) } coAnswers {
            RawGenerationResult(
                content = """{"text":"对方：默认解析文本"}""",
                usage = StreamUsage(costYuan = 0.001),
                finishReason = "stop"
            )
        }
        coEvery { gateway.generateRawWithMetadata(any(), any(), any(), any(), any(), any()) } coAnswers {
            RawGenerationResult(
                content = """{"text":"对方：默认解析文本"}""",
                usage = StreamUsage(costYuan = 0.001),
                finishReason = "stop"
            )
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

        val defaultProvidersFlow = flowOf(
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
        val providers = mockk<ProviderRepository>()
        every { providers.configurations } returns (providersFlow ?: defaultProvidersFlow)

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
            coEvery { record(any()) } returns CommitResult.Success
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
        coEvery { generateShare.invoke(any()) } coAnswers {
            val req = firstArg<com.lovebrain.app.model.ShareGenerationRequest>()
            val callIdx = synchronized(shareRequests) {
                shareRequests += (req.id.value to req)
                shareRequests.size
            }
            shareOutcomeProvider?.invoke(callIdx)
                ?: ShareGenerationOutcome.Completed(
                    ShareGenerationResult(
                        generationId = req.id,
                        results = listOf(ShareResult("试试聊最近的小事", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
        }
        val parseVision = mockk<ParseVisionUseCase>()
        coEvery { parseVision.invoke(any()) } coAnswers {
            val req = firstArg<VisionParseRequest>()
            visionRequests += req
            visionOutcomeProvider(req)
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
            captureRepository = mockk<CaptureRepository> { every { settings } returns captureSettingsFlow },
            captureRuntime = mockk(relaxed = true) {
                every { supportsScreenshotCapture() } returns supportsScreenshotCapture
            },
            assistantService = assistantService,
            promptComposer = promptComposer,
            generateReply = GenerateReplyUseCase(gateway, promptComposer, commits, clock, usageRepo),
            generateShare = generateShare,
            parseVision = parseVision,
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
            appScope = appScope,
            captureSettingsFlow = captureSettingsFlow,
            permissionsFlow = permissionsFlow,
            visionRequests = visionRequests,
            capturedReplyUserPrompts = capturedReplyUserPrompts,
            coordinator = coordinator
        )
    }

    private suspend fun awaitTrue(timeoutMs: Long = 2_000, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) delay(10)
        }
    }

    // ═══════════ 消息编辑、撤销与草稿防泄漏 ═══════════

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
    fun `advisorNoteDraft never leaks across person switch empty removal or cancel`() {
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

    @Test
    fun `uploading or capturing an image into the same round keeps the unconfirmed advisor note draft and editing state`() {
        val h = createHarness()
        try {
            say(h, "刚加完班")
            val round = h.vm.uiState.value.round
            h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
            h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("只针对这一句补充"))
            h.vm.dispatch(FloatingIntent.UpdateInputDraft("还没发送的半句话"))

            // 相册上传：图进同一轮（RoundContext 不变、消息追加），草稿与编辑态必须原样保留，编辑态下不可见的半句话也保留
            assertTrue(uploadImage(h, "lb_chat_upload.jpg"))
            assertEquals(
                "带图消息必须落进原轮次",
                (round as RoundState.Editing).context,
                (h.vm.uiState.value.round as RoundState.Editing).context
            )
            assertEquals(2, h.vm.uiState.value.round.roundMessages.size)
            assertEquals("上传图片不得清空未确认的补充草稿", "只针对这一句补充", h.vm.uiState.value.advisorNoteDraft)
            assertTrue("上传图片不得退出补充编辑态", h.vm.uiState.value.editingAdvisorNote)
            assertEquals("补充编辑态下带图入列不得丢弃切换前打的半句话", "还没发送的半句话", h.vm.uiState.value.inputDraft)

            // 截屏：同轮再进一张图，草稿依旧保留
            assertTrue(screenshot(h, "lb_chat_shot.jpg"))
            assertEquals("只针对这一句补充", h.vm.uiState.value.advisorNoteDraft)
            assertTrue(h.vm.uiState.value.editingAdvisorNote)
            assertEquals(3, h.vm.uiState.value.round.roundMessages.size)
            assertEquals("还没发送的半句话", h.vm.uiState.value.inputDraft)

            // 对照：不在补充编辑态时带图入列，inputDraft 照旧清空
            h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(false))
            assertTrue(uploadImage(h, "lb_chat_upload2.jpg"))
            assertFalse(h.vm.uiState.value.editingAdvisorNote)
            assertEquals("非编辑态带图入列仍清空输入框", "", h.vm.uiState.value.inputDraft)

            // 对照：纯手打文字仍照旧清空草稿并退出编辑
            h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
            h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("再补充一句"))
            h.vm.dispatch(FloatingIntent.UpdateInputDraft("再聊一句"))
            h.vm.dispatch(FloatingIntent.AddManualMessage(MessageRole.OTHER))
            assertEquals("手打文字必须照旧清空草稿", "", h.vm.uiState.value.advisorNoteDraft)
            assertFalse(h.vm.uiState.value.editingAdvisorNote)
            assertEquals("手打消息追加后输入框照旧清空", "", h.vm.uiState.value.inputDraft)
        } finally {
            h.close()
        }
    }

    @Test
    fun `an image that opens a new round clears the unconfirmed advisor note draft instead of carrying it over`() {
        val h = createHarness()
        try {
            say(h, "安安的消息")
            h.vm.dispatch(FloatingIntent.SetEditingAdvisorNote(true))
            h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("属于安安的草稿"))

            // 切人物后带图消息另立新轮：草稿跟人走，不得带到别人的轮次上
            h.selectedPersonFlow.value = personB
            assertTrue(screenshot(h, "lb_chat_other.jpg"))
            val roundB = h.vm.uiState.value.round as RoundState.Editing
            assertEquals(personB, roundB.context.personId)
            assertEquals("另立新轮必须清空草稿", "", h.vm.uiState.value.advisorNoteDraft)
            assertFalse("另立新轮必须退出编辑态", h.vm.uiState.value.editingAdvisorNote)
        } finally {
            h.close()
        }
    }

    // ═══════════ 真流式 15 卡进度 / 停止 / 换一批重调 / 单选复制 / 下一轮 / 恢复 / 静默捕获 ═══════════

    @Test
    fun `streaming updates 15-card progress incrementally and StopGeneration rolls back`() = runBlocking {
        val gate1 = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            if (call == 1) {
                flow {
                    emit(
                        StreamEvent.Chunk(
                            """{"recommended":"第一条","ideas":[{"text":"第二条","tag":"幽默"},{"text":"第三条","tag":"暖心"}"""
                        )
                    )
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
        assertEquals(3, streamingResults.candidates.size)
        assertEquals(ReplyGenerationProgress(receivedCount = 3, totalCount = 15), h.vm.uiState.value.replyProgress)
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
    fun `RegenerateReply invokes model and failure or stop preserves previous results`() = runBlocking {
        val enteredRegen = CompletableDeferred<Unit>()
        val regenGate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            when (call) {
                1 -> flow { emit(StreamEvent.Complete(buildReplyJson("old"))) }
                2 -> flow {
                    emit(StreamEvent.Chunk("""{"recommended":"半截新卡","ideas":[{"text":"新点子一","tag":"轻松"}"""))
                    enteredRegen.complete(Unit)
                    regenGate.await()
                }
                3 -> flow {
                    emit(StreamEvent.Chunk("""{"recommended":"失败前新卡","ideas":[{"text":"新点子二","tag":"走心"}"""))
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
        assertEquals(listOf("半截新卡", "新点子一"), (h.vm.uiState.value.round as RoundState.Results).candidates.map { it.text })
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
    fun `single-select toggles on click while CopyCandidate auto-selects without toggling off`() = runBlocking {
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
    fun `NextRound is exclusive and blocks re-entrant calls while persisting`() = runBlocking {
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
    fun `BackToMessages keeps results with captured messages and DiscardRound clears`() = runBlocking {
        val h = createHarness()
        say(h, "消息一")
        h.vm.dispatch(FloatingIntent.UpdateAdvisorNoteDraft("温柔点"))
        h.vm.dispatch(FloatingIntent.ConfirmAdvisorNote)
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val results = h.vm.uiState.value.round as RoundState.Results

        // RESULTS 下截屏回传：带图消息追加进轮次（输入变了 ⇒ 过期），候选与选中原样保留
        assertTrue(screenshot(h, "lb_chat_first.jpg"))
        awaitTrue { h.vm.uiState.value.round.roundMessages.lastOrNull()?.mediaParseStatus == MediaParseStatus.READY }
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
    fun `a new screenshot marks results stale and blocks next round until regenerated`() = runBlocking {
        val h = createHarness()
        say(h, "消息一")
        h.vm.dispatch(FloatingIntent.GenerateReply)
        awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
        val first = h.vm.uiState.value.round as RoundState.Results
        h.vm.dispatch(FloatingIntent.ToggleSelectCandidate(first.candidates[0].id))

        assertTrue(screenshot(h, "lb_chat_second.jpg"))
        awaitTrue { h.vm.uiState.value.round.roundMessages.lastOrNull()?.mediaParseStatus == MediaParseStatus.READY }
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

    // ═══════════════════ 真流式数组级逐字直出 ═══════════════════

    @Test
    fun `the streaming candidate tracks array partial chunks and yields to the closed candidate`() = runBlocking {
        val firstChunk = CompletableDeferred<Unit>()
        val closedChunk = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = {
            flow {
                emit(StreamEvent.Chunk("""{"recommended":"周末"""))
                firstChunk.complete(Unit)
                closedChunk.await()
                // 最后一个字解码出来的同一拍字符串闭合：这一条随即成为候选
                emit(StreamEvent.Chunk("""吃寿喜烧？","ideas":[{"text":"顺便散步","tag":"轻松"}]}"""))
                emit(StreamEvent.Complete(buildCustomReplyJson("周末吃寿喜烧？", listOf("顺便散步" to "轻松"))))
            }
        })
        try {
            say(h, "周末有空吗")
            h.vm.dispatch(FloatingIntent.GenerateReply)

            // 第一块只解码出两个字符：屏上就该是这两个字
            firstChunk.await()
            awaitTrue { h.vm.uiState.value.streamingCandidate != null }
            assertEquals(StreamingCandidate(0, "recommended", "推荐", "周末"), h.vm.uiState.value.streamingCandidate)
            assertEquals(ReplyGenerationProgress(0, 15), h.vm.uiState.value.replyProgress)
            // 还在吐字、没有任何候选闭合：轮次仍是原来的 Editing（流式字不进候选列表，
            // 结果轮次等第一条候选闭合才立），但屏已经在结果页上了
            assertTrue("吐字期间不提前造结果空壳", h.vm.uiState.value.round is RoundState.Editing)
            assertEquals(PanelScreen.RESULTS, h.vm.uiState.value.screen)

            // 放行到字符串闭合：这一条带着标签进候选，同 key 的流式字让位
            closedChunk.complete(Unit)
            awaitTrue { !h.vm.uiState.value.generating }
            val after = h.vm.uiState.value
            assertTrue(
                "这一轮必须以完成收口而不是失败，实际 lastError=${after.lastError} round=${after.round}",
                after.lastError == null && after.round is RoundState.Results
            )
            val results = after.round as RoundState.Results
            assertEquals(2, results.candidates.size)
            val rec = results.candidates[0]
            assertEquals("recommended", rec.key)
            assertEquals("周末吃寿喜烧？", rec.text)
            assertEquals("推荐", rec.tone)
            val idea1 = results.candidates[1]
            assertEquals("idea_1", idea1.key)
            assertEquals("顺便散步", idea1.text)
            assertEquals("轻松", idea1.tone)
            assertNull("闭合后不留流式尾巴", h.vm.uiState.value.streamingCandidate)
            assertNull(h.vm.uiState.value.replyProgress)
        } finally {
            closedChunk.complete(Unit)
            h.close()
        }
    }

    // ═══════════════════ 花费统计聚合 ═══════════════════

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
    fun `the view model aggregates the real ledger stream into usageStat and follows updates`() = runBlocking {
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
        val parseGate = CompletableDeferred<Unit>()
        val h = createHarness(visionOutcomeProvider = {
            parseGate.await()
            VisionParseOutcome.Completed("对方：解析结果", usageEntry(at = 1L, micros = 100))
        })
        try {
            assertFalse("空闲时不在截屏中", h.vm.uiState.value.capturingScreenshot)

            h.vm.onScreenshotCaptureStateChanged(true)
            assertTrue(h.vm.uiState.value.capturingScreenshot)

            assertTrue(screenshot(h, "lb_chat_a.jpg"))
            val round = h.vm.uiState.value.round as RoundState.Editing
            assertEquals("", round.messages.single().text)
            assertEquals("lb_chat_a.jpg", round.messages.single().mediaKey)
            assertNull("看图解析完成前摘要为空", round.messages.single().mediaSummary)
            assertEquals(MediaParseStatus.PARSING, round.messages.single().mediaParseStatus)
            assertEquals(MessageRole.OTHER, round.messages.single().role)
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            assertFalse("截屏落盘后应同步解除 capturingScreenshot", h.vm.uiState.value.capturingScreenshot)

            h.vm.onScreenshotCaptureStateChanged(false)
            assertFalse(h.vm.uiState.value.capturingScreenshot)
        } finally {
            parseGate.complete(Unit)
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
    fun `round fingerprint changes when a message gains loses swaps media or edits mediaSummary`() {
        val base = CapturedMessage(id = "m1", role = MessageRole.OTHER, text = "[图片]")
        val withoutImage = roundFingerprint(listOf(base), "")
        assertEquals(withoutImage, roundFingerprint(listOf(base.copy(mediaKey = null)), ""))
        val withImage = roundFingerprint(listOf(base.copy(mediaKey = "lb_chat_1.jpg")), "")
        assertNotEquals("带图与否必须改变指纹", withoutImage, withImage)
        assertNotEquals("换一张图必须改变指纹", withImage, roundFingerprint(listOf(base.copy(mediaKey = "lb_chat_2.jpg")), ""))
        val withSummary = roundFingerprint(listOf(base.copy(mediaKey = "lb_chat_1.jpg", mediaSummary = "摘要")), "")
        assertNotEquals("看图解析文案变化或用户编辑后必须改变指纹以标 stale", withImage, withSummary)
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
    fun `switching person immediately recycles the pending removal image without waiting for the undo window`() = runBlocking {
        val h = createHarness()
        try {
            assertTrue(screenshot(h, "lb_chat_pending_a.jpg"))
            assertTrue(screenshot(h, "lb_chat_keep_b.jpg"))
            val messages = (h.vm.uiState.value.round as RoundState.Editing).messages
            h.vm.dispatch(FloatingIntent.RemoveMessage(messages[0].id))
            assertNotNull(h.vm.uiState.value.pendingMessageRemoval)
            assertTrue("撤销窗口内不得提前回收", (h.media as RecordingMediaStore).discarded.isEmpty())

            // 换人：待撤销条与未归档轮次随旧人物作废，两张图均应一次性立即回收，不留到下次启动 sweep
            h.selectedPersonFlow.value = personB
            awaitTrue { h.vm.uiState.value.activePerson?.id == personB }
            assertNull(h.vm.uiState.value.pendingMessageRemoval)
            awaitTrue { (h.media as RecordingMediaStore).discarded.size == 1 }
            assertEquals(
                setOf("lb_chat_pending_a.jpg", "lb_chat_keep_b.jpg"),
                (h.media as RecordingMediaStore).discarded.single().toSet()
            )

            // 推进虚拟时钟越过撤销窗口：已回收的图不得被再回收一次
            testDispatcher.scheduler.advanceTimeBy(FloatingWindowViewModel.REMOVAL_UNDO_WINDOW_MS)
            testDispatcher.scheduler.runCurrent()
            assertEquals("过期定时器醒来后不得重复回收", 1, (h.media as RecordingMediaStore).discarded.size)
        } finally {
            h.close()
        }
    }

    @Test
    fun `double-tap GenerateReply during an in-flight generation is rejected without voiding the active request`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val h = createHarness(streamProvider = { call ->
            if (call == 1) {
                flow {
                    emit(StreamEvent.Chunk("""{"recommended":"第一拍","ideas":[{"text":"流式点子","tag":"自然"}"""))
                    entered.complete(Unit)
                    gate.await()
                    emit(StreamEvent.Complete(buildReplyJson("v1")))
                }
            } else {
                flow { emit(StreamEvent.Complete(buildReplyJson("second"))) }
            }
        })
        try {
            say(h, "别重复点")
            h.vm.dispatch(FloatingIntent.GenerateReply)
            entered.await()
            assertEquals(ReplyGenerationProgress(2, PromptComposer.REPLY_CANDIDATE_COUNT), h.vm.uiState.value.replyProgress)
            assertEquals("在途生成只发起一次请求", 1, h.streamCallCount())

            // 双击生成：重入被拒，在途请求的 activeReplyRequestId 不得被覆盖或清空，
            // 流式字继续落在同一代候选上，进度条不得卡死或被作废
            h.vm.dispatch(FloatingIntent.GenerateReply)
            h.vm.dispatch(FloatingIntent.RegenerateReply)
            assertEquals("重入不得另起新请求", 1, h.streamCallCount())
            assertEquals(ReplyGenerationProgress(2, PromptComposer.REPLY_CANDIDATE_COUNT), h.vm.uiState.value.replyProgress)
            assertTrue(h.vm.uiState.value.generating)

            gate.complete(Unit)
            awaitTrue { !h.vm.uiState.value.generating }
            val finished = h.vm.uiState.value.round as RoundState.Results
            assertEquals("在途回包正常收口为 15 卡，不被静默作废", 15, finished.candidates.size)
            assertTrue(finished.candidates.first().text.startsWith("v1-"))
            assertNull(h.vm.uiState.value.replyProgress)
            assertNull(h.vm.uiState.value.lastError)
        } finally {
            gate.complete(Unit)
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
                    emit(StreamEvent.Chunk("""{"recommended":"正在吐字","ideas":[{"text":"第一句","tag":"自然"}"""))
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
    fun `screenshot only round with zero typed text auto-parses vision generates replies and archives summary`() = runBlocking {
        val h = createHarness(visionOutcomeProvider = {
            VisionParseOutcome.Completed(
                text = "对方在微信问今晚几点下班",
                usage = usageEntry(at = System.currentTimeMillis(), micros = 400)
            )
        })
        try {
            assertTrue("仅点一次截屏即应进入可生成态", screenshot(h, "lb_chat_only.jpg"))
            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            awaitTrue {
                h.vm.uiState.value.round.roundMessages.singleOrNull()?.mediaParseStatus == MediaParseStatus.READY
            }
            assertFalse(h.vm.uiState.value.hasParsingMedia)
            assertEquals("对方在微信问今晚几点下班", h.vm.uiState.value.round.roundMessages.single().mediaSummary)

            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            val results = h.vm.uiState.value.round as RoundState.Results
            assertNull("纯截屏无手打文字必须顺利生成，lastError=${h.vm.uiState.value.lastError}", h.vm.uiState.value.lastError)
            assertEquals(15, results.candidates.size)
            assertEquals("对方在微信问今晚几点下班", results.capturedMessages.single().mediaSummary)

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

    // ═══════════════════ 06_vision_parse 自动看图 / 并发保序 / 边界态 / 双条件 / 10 轮历史 ═══════════════════

    @Test
    fun `concurrent screenshot and uploaded image vision parse preserves user insertion order on out-of-order completion`() = runBlocking {
        val gate1 = CompletableDeferred<Unit>()
        val gate2 = CompletableDeferred<Unit>()
        val h = createHarness(visionOutcomeProvider = { req ->
            when (req.mediaKey) {
                "lb_chat_first.jpg" -> {
                    gate1.await()
                    VisionParseOutcome.Completed("第一张先发后到的截图内容", usageEntry(at = 1L, micros = 100))
                }
                else -> {
                    gate2.await()
                    VisionParseOutcome.Completed("第二张后发先到的相册内容", usageEntry(at = 2L, micros = 100))
                }
            }
        })
        try {
            assertTrue(screenshot(h, "lb_chat_first.jpg"))
            assertTrue(h.vm.uiState.value.hasParsingMedia)

            h.vm.onImagePickerStateChanged(true)
            assertTrue(h.vm.uiState.value.pickingImage)
            assertTrue(uploadImage(h, "lb_chat_second.jpg"))
            assertFalse("上传回传后 pickingImage 必须复位", h.vm.uiState.value.pickingImage)

            val whileParsing = h.vm.uiState.value.round.roundMessages
            assertEquals(listOf("lb_chat_first.jpg", "lb_chat_second.jpg"), whileParsing.map { it.mediaKey })
            assertTrue(whileParsing.all { it.mediaParseStatus == MediaParseStatus.PARSING && it.mediaSummary == null })
            assertTrue(h.vm.uiState.value.hasParsingMedia)

            // 第二张先返回，第一张后返回
            gate2.complete(Unit)
            awaitTrue {
                h.vm.uiState.value.round.roundMessages[1].mediaParseStatus == MediaParseStatus.READY
            }
            assertTrue("第一张仍在解析，hasParsingMedia 必须为真", h.vm.uiState.value.hasParsingMedia)

            gate1.complete(Unit)
            awaitTrue {
                h.vm.uiState.value.round.roundMessages.all { it.mediaParseStatus == MediaParseStatus.READY }
            }
            assertFalse(h.vm.uiState.value.hasParsingMedia)

            val settled = h.vm.uiState.value.round.roundMessages
            assertEquals(listOf("lb_chat_first.jpg", "lb_chat_second.jpg"), settled.map { it.mediaKey })
            assertEquals(
                listOf("第一张先发后到的截图内容", "第二张后发先到的相册内容"),
                settled.map { it.mediaSummary }
            )
            assertTrue(settled.all { it.mediaParseError == null })
        } finally {
            gate1.complete(Unit)
            gate2.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `blocks GenerateReply and RegenerateReply while any image is PARSING`() = runBlocking {
        val parseGate = CompletableDeferred<Unit>()
        val h = createHarness(visionOutcomeProvider = {
            parseGate.await()
            VisionParseOutcome.Completed("对方：刚下班", usageEntry(at = 1L, micros = 100))
        })
        try {
            assertTrue(screenshot(h, "lb_chat_parsing.jpg"))
            assertTrue(h.vm.uiState.value.hasParsingMedia)

            h.vm.dispatch(FloatingIntent.GenerateReply)
            assertEquals(0, h.streamCallCount())
            assertEquals(
                FloatingWindowViewModel.MEDIA_PARSING_BLOCK_REPLY_NOTICE,
                h.effects.filterIsInstance<FloatingEffect.ShowMessage>().lastOrNull()?.message
            )

            parseGate.complete(Unit)
            awaitTrue { !h.vm.uiState.value.hasParsingMedia }

            // 解析完成后允许生成；生成完再发一张解析中的图，RegenerateReply 同样被拦截
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            assertEquals(1, h.streamCallCount())

            val gate2 = CompletableDeferred<Unit>()
            var callCount = 0
            val h2 = createHarness(visionOutcomeProvider = {
                callCount++
                if (callCount == 1) {
                    VisionParseOutcome.Completed("第一张完成", usageEntry(at = 1L, micros = 100))
                } else {
                    gate2.await()
                    VisionParseOutcome.Completed("第二张完成", usageEntry(at = 2L, micros = 100))
                }
            })
            try {
                assertTrue(screenshot(h2, "lb_chat_ok.jpg"))
                awaitTrue { !h2.vm.uiState.value.hasParsingMedia }
                h2.vm.dispatch(FloatingIntent.GenerateReply)
                awaitTrue { h2.vm.uiState.value.round is RoundState.Results && !h2.vm.uiState.value.generating }
                assertEquals(1, h2.streamCallCount())

                assertTrue(screenshot(h2, "lb_chat_busy.jpg"))
                assertTrue(h2.vm.uiState.value.hasParsingMedia)
                h2.vm.dispatch(FloatingIntent.RegenerateReply)
                assertEquals("存在解析中图片时禁止换一批重调", 1, h2.streamCallCount())
                assertEquals(
                    FloatingWindowViewModel.MEDIA_PARSING_BLOCK_REPLY_NOTICE,
                    h2.effects.filterIsInstance<FloatingEffect.ShowMessage>().lastOrNull()?.message
                )
            } finally {
                gate2.complete(Unit)
                h2.close()
            }
        } finally {
            parseGate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `vision parse failure surfaces error blocks empty reply and supports retry manual summary or delete`() = runBlocking {
        var attempt = 0
        val h = createHarness(visionOutcomeProvider = {
            attempt++
            if (attempt == 1) {
                VisionParseOutcome.Failure(
                    message = ReplyFailureKind.VisionUnsupported.userMessage,
                    kind = ReplyFailureKind.VisionUnsupported
                )
            } else {
                VisionParseOutcome.Completed("重试识别出的聊天内容", usageEntry(at = 2L, micros = 200))
            }
        })
        try {
            assertTrue(screenshot(h, "lb_chat_fail.jpg"))
            awaitTrue {
                h.vm.uiState.value.round.roundMessages.singleOrNull()?.mediaParseStatus == MediaParseStatus.FAILED
            }
            val failed = h.vm.uiState.value.round.roundMessages.single()
            assertEquals(ReplyFailureKind.VisionUnsupported.userMessage, failed.mediaParseError)
            assertNull(failed.mediaSummary)
            assertTrue(
                h.effects.filterIsInstance<FloatingEffect.ShowMessage>()
                    .any { it.message.contains(ReplyFailureKind.VisionUnsupported.userMessage) }
            )

            // 失败且 mediaSummary 与 text 皆空：拦截生成并提示
            h.vm.dispatch(FloatingIntent.GenerateReply)
            assertEquals(0, h.streamCallCount())
            assertEquals(
                FloatingWindowViewModel.MEDIA_FAILED_EMPTY_BLOCK_REPLY_NOTICE,
                h.effects.filterIsInstance<FloatingEffect.ShowMessage>().lastOrNull()?.message
            )

            // 1) 重试解析成功 -> READY 并清 error -> 可生成
            h.vm.dispatch(FloatingIntent.RetryVisionParse(failed.id))
            awaitTrue {
                h.vm.uiState.value.round.roundMessages.single().mediaParseStatus == MediaParseStatus.READY
            }
            val retried = h.vm.uiState.value.round.roundMessages.single()
            assertEquals("重试识别出的聊天内容", retried.mediaSummary)
            assertNull(retried.mediaParseError)
            assertEquals(2, attempt)

            // 2) 手动补字（mediaSummary 非空）应解除空失败图拦截，允许生成
            val hManual = createHarness(visionOutcomeProvider = {
                VisionParseOutcome.Failure("模型不支持视觉", ReplyFailureKind.VisionUnsupported)
            })
            try {
                assertTrue(screenshot(hManual, "lb_chat_manual_fix.jpg"))
                awaitTrue {
                    hManual.vm.uiState.value.round.roundMessages.singleOrNull()?.mediaParseStatus == MediaParseStatus.FAILED
                }
                val manualMsgId = hManual.vm.uiState.value.round.roundMessages.single().id
                hManual.vm.dispatch(FloatingIntent.UpdateMessageMediaSummary(manualMsgId, "对方：我手动补写的内容"))
                val fixed = hManual.vm.uiState.value.round.roundMessages.single()
                assertEquals(MediaParseStatus.READY, fixed.mediaParseStatus)
                assertEquals("对方：我手动补写的内容", fixed.mediaSummary)
                assertNull(fixed.mediaParseError)
                hManual.vm.dispatch(FloatingIntent.GenerateReply)
                awaitTrue { hManual.vm.uiState.value.round is RoundState.Results && !hManual.vm.uiState.value.generating }
                assertEquals(1, hManual.streamCallCount())
                assertTrue(
                    "手动补字后的内容必须透传进 01_reply userPrompt",
                    hManual.capturedReplyUserPrompts.single().contains("对方：我手动补写的内容")
                )
            } finally {
                hManual.close()
            }

            // 3) 清空手动补字（summary = ""）-> status 回 NONE、mediaSummary 置 null
            h.vm.dispatch(FloatingIntent.UpdateMessageMediaSummary(failed.id, "临时补字"))
            assertEquals(MediaParseStatus.READY, h.vm.uiState.value.round.roundMessages.single().mediaParseStatus)
            h.vm.dispatch(FloatingIntent.UpdateMessageMediaSummary(failed.id, "   "))
            val cleared = h.vm.uiState.value.round.roundMessages.single()
            assertNull(cleared.mediaSummary)
            assertEquals(MediaParseStatus.NONE, cleared.mediaParseStatus)

            // 4) 删除该失败图后即可正常生成
            h.vm.dispatch(FloatingIntent.RemoveMessage(failed.id))
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            say(h, "改为纯文本发送")
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            assertEquals(1, h.streamCallCount())
        } finally {
            h.close()
        }
    }

    @Test
    fun `editing mediaSummary in Results marks round stale and NextRound archives edited summary`() = runBlocking {
        val h = createHarness(visionOutcomeProvider = {
            VisionParseOutcome.Completed("初始识别摘要", usageEntry(at = 1L, micros = 100))
        })
        try {
            assertTrue(uploadImage(h, "lb_chat_edit.jpg"))
            awaitTrue { !h.vm.uiState.value.hasParsingMedia }
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            val results = h.vm.uiState.value.round as RoundState.Results
            assertFalse(results.isStale)

            // 用户在 Results 态下修改看图摘要：必须自动标 stale
            h.vm.dispatch(FloatingIntent.UpdateMessageMediaSummary(results.capturedMessages.single().id, "用户微调后的摘要"))
            val afterEdit = h.vm.uiState.value.round as RoundState.Results
            assertTrue("修改 mediaSummary 后必须标记 isStale", afterEdit.isStale)
            assertEquals("用户微调后的摘要", afterEdit.capturedMessages.single().mediaSummary)

            h.vm.dispatch(FloatingIntent.NextRound)
            coVerify(exactly = 0) { h.knowledge.commitRoundAndArchive(any(), any(), any()) }

            // 重新生成后保持用户编辑后的 mediaSummary，归档落库即使用编辑后的真实文本
            h.vm.dispatch(FloatingIntent.RegenerateReply)
            awaitTrue { !h.vm.uiState.value.generating && (h.vm.uiState.value.round as RoundState.Results).let { !it.isStale } }
            val fresh = h.vm.uiState.value.round as RoundState.Results
            assertEquals("用户微调后的摘要", fresh.capturedMessages.single().mediaSummary)

            h.vm.dispatch(FloatingIntent.NextRound)
            awaitTrue { !h.vm.uiState.value.committingRound && h.vm.uiState.value.round == RoundState.Empty }
            val archived = slot<List<CapturedMessage>>()
            coVerify(exactly = 1) { h.knowledge.commitRoundAndArchive(any(), capture(archived), any()) }
            assertEquals("用户微调后的摘要", archived.captured.single().mediaSummary)
        } finally {
            h.close()
        }
    }

    @Test
    fun `removing an image mid-parse cancels its vision job and ignores late outcome`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var cancelled = false
        val h = createHarness(visionOutcomeProvider = {
            try {
                gate.await()
                VisionParseOutcome.Completed("迟到的解析结果", usageEntry(at = 1L, micros = 100))
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled = true
                throw e
            }
        })
        try {
            assertTrue(screenshot(h, "lb_chat_cancel.jpg"))
            val msgId = h.vm.uiState.value.round.roundMessages.single().id
            assertTrue(h.vm.uiState.value.hasParsingMedia)

            h.vm.dispatch(FloatingIntent.RemoveMessage(msgId))
            assertTrue("删除图片必须取消在途解析任务", cancelled)
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)

            gate.complete(Unit)
            delay(50)
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `screenshotCaptureEnabled requires all four conditions and stays false when accessibility is missing`() = runBlocking {
        val h = createHarness(
            initialCaptureSettings = CaptureSettings(consentVersion = null, requestedEnabled = false),
            initialPermissions = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false),
            supportsScreenshotCapture = true
        )
        try {
            assertFalse(h.vm.uiState.value.screenshotCaptureEnabled)

            // 仅开开关、未同意披露、未授无障碍 -> false
            h.captureSettingsFlow.value = CaptureSettings(consentVersion = null, requestedEnabled = true)
            assertFalse(h.vm.uiState.value.screenshotCaptureEnabled)

            // 开开关 + 同意最新披露，但无障碍未授 -> 恒为 false
            h.captureSettingsFlow.value = CaptureSettings(
                consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
                requestedEnabled = true
            )
            assertFalse("无障碍未授权时 screenshotCaptureEnabled 必须恒为 false", h.vm.uiState.value.screenshotCaptureEnabled)

            // 授予无障碍 -> 四条件齐备，置为 true
            h.permissionsFlow.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
            assertTrue(h.vm.uiState.value.screenshotCaptureEnabled)

            // 撤回无障碍权限 -> 立刻回 false
            h.permissionsFlow.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = false)
            assertFalse(h.vm.uiState.value.screenshotCaptureEnabled)

            // 再次授回无障碍但关闭开关 -> false
            h.permissionsFlow.value = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true)
            assertTrue(h.vm.uiState.value.screenshotCaptureEnabled)
            h.captureSettingsFlow.value = CaptureSettings(
                consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
                requestedEnabled = false
            )
            assertFalse(h.vm.uiState.value.screenshotCaptureEnabled)
        } finally {
            h.close()
        }

        // 系统不支持截屏采集（< Android 11） -> 即使其他三条件全满足也恒为 false
        val unsupported = createHarness(
            initialCaptureSettings = CaptureSettings(
                consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
                requestedEnabled = true
            ),
            initialPermissions = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true),
            supportsScreenshotCapture = false
        )
        try {
            assertFalse(unsupported.vm.uiState.value.screenshotCaptureEnabled)
        } finally {
            unsupported.close()
        }
    }

    @Test
    fun `onCandidate updates existing candidate in place when tag arrives after text and forwards partial index`() = runBlocking {
        val textClosed = CompletableDeferred<Unit>()
        val tagStreamed = CompletableDeferred<Unit>()
        val completeGate = CompletableDeferred<Unit>()
        val h = createHarness(streamRequestProvider = { _, _, _ ->
            flow {
                // 1) recommended 闭合，随后 idea_1 的 text 先闭合、tag 尚未到达
                emit(StreamEvent.Chunk("""{"recommended":"先到文本","ideas":[{"text":"补齐标签""""))
                textClosed.complete(Unit)
                tagStreamed.await()
                // 2) idea_1 的 tag 逐字到达并闭合，紧接着 idea_2 吐出半截字
                emit(StreamEvent.Chunk(""","tag":"走"""))
                emit(StreamEvent.Chunk("""心"},{"text":"第二条半截"""))
                completeGate.await()
                emit(StreamEvent.Complete(buildCustomReplyJson("先到文本", listOf("补齐标签" to "走心"))))
            }
        })
        try {
            say(h, "在吗")
            h.vm.dispatch(FloatingIntent.GenerateReply)
            textClosed.await()
            awaitTrue { h.vm.uiState.value.streamingCandidate?.key == "idea_1" }
            assertEquals(
                StreamingCandidate(index = 1, key = "idea_1", tone = "", text = "补齐标签"),
                h.vm.uiState.value.streamingCandidate
            )

            // 放行 tag 前缀：text 已先于 tag 到达，streamingCandidate 保留 index/key/text 并平滑补上 tag
            tagStreamed.complete(Unit)
            completeGate.complete(Unit)
            awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.round is RoundState.Results }

            val results = h.vm.uiState.value.round as RoundState.Results
            assertEquals(2, results.candidates.size)
            assertEquals("recommended", results.candidates[0].key)
            assertEquals("推荐", results.candidates[0].tone)
            assertEquals("先到文本", results.candidates[0].text)
            // 无论解析器在 text 闭合还是 tag 闭合发射，按稳定 id 去重/原地补全后不得出现重复卡，且最终带完整 tag
            assertEquals(1, results.candidates.count { it.key == "idea_1" })
            assertEquals("走心", results.candidates[1].tone)
            assertEquals("补齐标签", results.candidates[1].text)
            assertEquals(2, results.candidates.map { it.id }.distinct().size)
            assertNull(h.vm.uiState.value.streamingCandidate)
        } finally {
            tagStreamed.complete(Unit)
            completeGate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `reply and share request history with AppConfig HISTORY_MAX_ROUNDS`() = runBlocking {
        val h = createHarness()
        try {
            assertEquals(10, AppConfig.HISTORY_MAX_ROUNDS)
            say(h, "晚上一起吃饭吗")
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            coVerify(exactly = 1) { h.knowledge.getRecentHistoryLines(personA, maxRounds = 10) }

            h.vm.dispatch(FloatingIntent.OpenShareTags)
            h.vm.dispatch(FloatingIntent.UpdateShareMaterial("周末去看了展"))
            h.vm.dispatch(FloatingIntent.GenerateShare)
            awaitTrue { h.vm.uiState.value.sharePhase == SharePhase.RESULTS && !h.vm.uiState.value.generating }
            coVerify(exactly = 2) { h.knowledge.getRecentHistoryLines(personA, maxRounds = 10) }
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

    // ═══════════════════ 竞态根治、摘要防串位与背景回收 ═══════════════════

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
            if (callIdx == 1 || callIdx == 3) {
                shareCall = callIdx
                enteredShare.complete(Unit)
                shareGate.await()
                shareDeferred.await()
            } else {
                ShareGenerationOutcome.Completed(
                    ShareGenerationResult(
                        generationId = GenerationId("share_done_$callIdx"),
                        results = listOf(ShareResult("分享结果", emptyList())),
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
            assertEquals(1, shareCall)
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
                ShareGenerationOutcome.Completed(
                    ShareGenerationResult(
                        generationId = GenerationId("share_late_manual"),
                        results = listOf(ShareResult("迟到分享结果", emptyList())),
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
                ShareGenerationOutcome.Completed(
                    ShareGenerationResult(
                        generationId = GenerationId("share_late_1"),
                        results = listOf(ShareResult("迟到结果", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
            )
            h.close()
        }
    }

    // ═══════════════════ 前台协调竞态 / 统一媒体归属 / 撤销重启解析 / 取消与限流 / 强类型错误 ═══════════════════

    @Test
    fun `triggering share while reply is in flight preempts reply and runs share without sticking on blank results`() = runBlocking {
        val replyEntered = CompletableDeferred<Unit>()
        val replyGate = CompletableDeferred<Unit>()
        val shareEntered = CompletableDeferred<Unit>()
        val shareGate = CompletableDeferred<Unit>()
        val h = createHarness(
            streamProvider = {
                flow {
                    emit(StreamEvent.Chunk("""{"recommended":"半截回复","ideas":[{"text":"半截点子","tag":"自然"}"""))
                    replyEntered.complete(Unit)
                    replyGate.await()
                }
            },
            shareOutcomeProvider = {
                shareEntered.complete(Unit)
                shareGate.await()
                ShareGenerationOutcome.Completed(
                    ShareGenerationResult(
                        generationId = GenerationId("share_after_reply"),
                        results = listOf(ShareResult("聊聊刚看到的展", emptyList())),
                        usage = usageEntry(at = System.currentTimeMillis(), micros = 1_000)
                    )
                )
            }
        )
        try {
            say(h, "刚下班")
            h.vm.dispatch(FloatingIntent.GenerateReply)
            replyEntered.await()
            assertTrue(h.vm.uiState.value.generating)
            assertTrue(h.coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY))

            h.vm.dispatch(FloatingIntent.OpenShareTags)
            h.vm.dispatch(FloatingIntent.UpdateShareMaterial("刚逛完美术馆"))
            h.vm.dispatch(FloatingIntent.GenerateShare)
            shareEntered.await()

            assertTrue("REPLY 槽位必须被抢占释放", !h.coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY))
            assertTrue("SHARE 必须成功拿到前台租约", h.coordinator.isBusy(ForegroundOperationCoordinator.OperationType.SHARE))
            assertEquals(SharePhase.RESULTS, h.vm.uiState.value.sharePhase)

            shareGate.complete(Unit)
            awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.shareResults.isNotEmpty() }
            assertEquals(SharePhase.RESULTS, h.vm.uiState.value.sharePhase)
            assertEquals(listOf("聊聊刚看到的展"), h.vm.uiState.value.shareResults.map { it.text })
        } finally {
            replyGate.complete(Unit)
            shareGate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `share stays out of RESULTS when coordinator rejects SHARE lease`() = runBlocking {
        val h = createHarness()
        try {
            h.vm.dispatch(FloatingIntent.OpenShareTags)
            h.vm.dispatch(FloatingIntent.UpdateShareMaterial("测试空租约防线"))
            val externalBlocker = h.coordinator.start(ForegroundOperationCoordinator.OperationType.REPLY, "ext") {
                CompletableDeferred<Unit>().await()
            }
            assertNotNull(externalBlocker)

            h.vm.dispatch(FloatingIntent.GenerateShare)
            assertEquals("拿不到 SHARE 租约绝不能切到空白 RESULTS", SharePhase.TAGS, h.vm.uiState.value.sharePhase)
            assertEquals(FloatingWindowViewModel.SHARE_BUSY_NOTICE, h.vm.uiState.value.lastError)
            assertTrue(h.shareRequests.isEmpty())
        } finally {
            h.close()
        }
    }

    @Test
    fun `UndoRemoveMessage restarts vision parse when restoring a PARSING image message`() = runBlocking {
        val parseGate1 = CompletableDeferred<Unit>()
        val parseGate2 = CompletableDeferred<Unit>()
        val attempts = AtomicInteger(0)
        val h = createHarness(visionOutcomeProvider = {
            val attempt = attempts.incrementAndGet()
            if (attempt == 1) {
                parseGate1.await()
            } else {
                parseGate2.await()
            }
            VisionParseOutcome.Completed(
                text = "第${attempt}次识别出的聊天内容",
                usage = usageEntry(at = attempt.toLong(), micros = 100)
            )
        })
        try {
            assertTrue(screenshot(h, "lb_chat_undo_parsing.jpg"))
            val msgId = h.vm.uiState.value.round.roundMessages.single().id
            assertEquals(1, attempts.get())
            assertEquals(MediaParseStatus.PARSING, h.vm.uiState.value.round.roundMessages.single().mediaParseStatus)

            // 解析中途删图再立刻撤销：必须保持 PARSING 并重启解析，而非退化成 NONE 哑图
            h.vm.dispatch(FloatingIntent.RemoveMessage(msgId))
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            h.vm.dispatch(FloatingIntent.UndoRemoveMessage)

            assertEquals(PanelScreen.MESSAGES, h.vm.uiState.value.screen)
            assertEquals(MediaParseStatus.PARSING, h.vm.uiState.value.round.roundMessages.single().mediaParseStatus)
            assertTrue(h.vm.uiState.value.hasParsingMedia)
            parseGate2.complete(Unit)
            awaitTrue { !h.vm.uiState.value.hasParsingMedia && attempts.get() == 2 }
            val restored = h.vm.uiState.value.round.roundMessages.single()
            assertEquals(MediaParseStatus.READY, restored.mediaParseStatus)
            assertEquals("第2次识别出的聊天内容", restored.mediaSummary)
        } finally {
            parseGate1.complete(Unit)
            parseGate2.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `CancelVisionParse cancels job marks image FAILED and unlocks reply generation`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var cancelled = false
        val h = createHarness(visionOutcomeProvider = {
            try {
                gate.await()
                VisionParseOutcome.Completed("迟到的结果", usageEntry(at = 1L, micros = 100))
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled = true
                throw e
            }
        })
        try {
            say(h, "在干嘛")
            assertTrue(screenshot(h, "lb_chat_cancel_btn.jpg"))
            val imageMsg = h.vm.uiState.value.round.roundMessages.last()
            assertTrue(h.vm.uiState.value.hasParsingMedia)

            h.vm.dispatch(FloatingIntent.CancelVisionParse(imageMsg.id))
            assertTrue("CancelVisionParse 必须立刻取消在途解析协程", cancelled)
            assertFalse("取消后 hasParsingMedia 必须复位", h.vm.uiState.value.hasParsingMedia)
            val afterCancel = h.vm.uiState.value.round.roundMessages.last()
            assertEquals(MediaParseStatus.FAILED, afterCancel.mediaParseStatus)
            assertEquals(FloatingWindowViewModel.VISION_PARSE_CANCELLED_ERROR, afterCancel.mediaParseError)

            // 未补字的空失败图仍受保护，补字或删除后立刻解锁「生成回复」
            h.vm.dispatch(FloatingIntent.UpdateMessageMediaSummary(imageMsg.id, "对方问晚上吃什么"))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { h.vm.uiState.value.round is RoundState.Results && !h.vm.uiState.value.generating }
            assertEquals(1, h.streamCallCount())
        } finally {
            gate.complete(Unit)
            h.close()
        }
    }

    @Test
    fun `06_vision_parse limits concurrent requests to 2 while preserving message order`() = runBlocking {
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val gates = List(5) { CompletableDeferred<Unit>() }
        val h = createHarness(visionOutcomeProvider = { req ->
            val idx = req.mediaKey.removePrefix("lb_chat_burst_").removeSuffix(".jpg").toInt()
            val active = inFlight.incrementAndGet()
            maxInFlight.accumulateAndGet(active, ::maxOf)
            try {
                gates[idx].await()
                VisionParseOutcome.Completed("解析$idx", usageEntry(at = idx.toLong(), micros = 100))
            } finally {
                inFlight.decrementAndGet()
            }
        })
        try {
            repeat(5) { idx ->
                assertTrue(screenshot(h, "lb_chat_burst_$idx.jpg"))
            }
            awaitTrue { inFlight.get() == 2 }
            assertEquals("同时在途的看图请求不得超过 2", 2, maxInFlight.get())
            assertEquals(5, h.vm.uiState.value.round.roundMessages.size)

            // 先放行后两张，再放行前面的，顺序仍保持原插入顺序
            gates[3].complete(Unit)
            gates[4].complete(Unit)
            gates[0].complete(Unit)
            gates[1].complete(Unit)
            gates[2].complete(Unit)

            awaitTrue { h.vm.uiState.value.round.roundMessages.all { it.mediaParseStatus == MediaParseStatus.READY } }
            assertEquals(2, maxInFlight.get())
            assertEquals(
                listOf("解析0", "解析1", "解析2", "解析3", "解析4"),
                h.vm.uiState.value.round.roundMessages.map { it.mediaSummary }
            )
        } finally {
            gates.forEach { it.complete(Unit) }
            h.close()
        }
    }

    @Test
    fun `onUploadedImage enforces in-flight person ownership keeps picker flag on switch and unifies failure notice`() = runBlocking {
        val h = createHarness()
        try {
            val media = h.media as RecordingMediaStore

            // 1) 选图进行中切换人物：不得单边清 pickingImage，保持与 Service 一致；旧人回传拒收并回收
            h.vm.onImagePickerStateChanged(true)
            assertTrue(h.vm.uiState.value.pickingImage)
            h.selectedPersonFlow.value = personB
            awaitTrue { h.vm.uiState.value.activePerson?.id == personB }
            assertTrue("切人不得单边清空进行中的 pickingImage 标志", h.vm.uiState.value.pickingImage)

            assertFalse(uploadImage(h, "lb_chat_upload_cross_person.jpg"))
            assertEquals(RoundState.Empty, h.vm.uiState.value.round)
            assertFalse(h.vm.uiState.value.pickingImage)
            assertEquals("换人提示归 pendingCaptureNotice 气泡单通道", FloatingWindowViewModel.UPLOAD_PERSON_CHANGED_NOTICE, h.vm.uiState.value.pendingCaptureNotice)
            assertNull(h.vm.uiState.value.lastError)
            awaitTrue { media.discarded.isNotEmpty() }
            assertEquals(listOf(listOf("lb_chat_upload_cross_person.jpg")), media.discarded)

            // 2) pickingImage 期间拦截 AddManualMessage 与 GenerateReply
            say(h, "已有消息")
            h.vm.onImagePickerStateChanged(true)
            h.vm.dispatch(FloatingIntent.UpdateInputDraft("选图中手打"))
            h.vm.dispatch(FloatingIntent.AddManualMessage(MessageRole.SELF))
            h.vm.dispatch(FloatingIntent.GenerateReply)
            assertEquals(1, h.vm.uiState.value.round.roundMessages.size)
            assertEquals(0, h.streamCallCount())
            h.vm.onImagePickerStateChanged(false)

            // 3) 同人正常回传成功导入
            assertTrue(uploadImage(h, "lb_chat_upload_same_person.jpg"))
            awaitTrue { !h.vm.uiState.value.hasParsingMedia }
            assertEquals(2, h.vm.uiState.value.round.roundMessages.size)

            // 4) 相册失败与截屏失败保持一致口径：lastError 常驻单通道，不再 ShowMessage 双发同文案
            h.vm.onImagePickerStateChanged(true)
            h.vm.onImagePickerFailed("图片导入失败，请重试")
            assertFalse(h.vm.uiState.value.pickingImage)
            assertEquals("图片导入失败，请重试", h.vm.uiState.value.lastError)
            assertTrue(
                "失败提示不得再经 ShowMessage 双发",
                h.effects.filterIsInstance<FloatingEffect.ShowMessage>()
                    .none { it.message == "图片导入失败，请重试" }
            )
        } finally {
            h.close()
        }
    }

    @Test
    fun `lastErrorKind propagates typed failure kinds and clears alongside lastError`() = runBlocking {
        val emptyProviderHarness = createHarness(providersFlow = flowOf(ProviderSnapshot()))
        try {
            say(emptyProviderHarness, "你好")
            emptyProviderHarness.vm.dispatch(FloatingIntent.GenerateReply)
            assertEquals(ReplyFailureKind.ProviderMissing, emptyProviderHarness.vm.uiState.value.lastErrorKind)
            assertNotNull(emptyProviderHarness.vm.uiState.value.lastError)
            emptyProviderHarness.vm.dispatch(FloatingIntent.DismissError)
            assertNull(emptyProviderHarness.vm.uiState.value.lastError)
            assertNull(emptyProviderHarness.vm.uiState.value.lastErrorKind)
        } finally {
            emptyProviderHarness.close()
        }

        val h = createHarness(
            streamProvider = {
                flow {
                    emit(StreamEvent.Error(ProviderFailure(ReplyFailureKind.RateLimited), ""))
                }
            },
            shareOutcomeProvider = {
                ShareGenerationOutcome.Failure(
                    message = ReplyFailureKind.ServerBusy.userMessage,
                    kind = ReplyFailureKind.ServerBusy
                )
            }
        )
        try {
            say(h, "晚上好")
            h.vm.dispatch(FloatingIntent.GenerateReply)
            awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.lastError != null }
            assertEquals(ReplyFailureKind.RateLimited, h.vm.uiState.value.lastErrorKind)

            // 切屏清除 lastError 时同步清零 lastErrorKind
            h.vm.dispatch(FloatingIntent.OpenShareTags)
            assertNull(h.vm.uiState.value.lastError)
            assertNull(h.vm.uiState.value.lastErrorKind)

            h.vm.dispatch(FloatingIntent.UpdateShareMaterial("分享一件小事"))
            h.vm.dispatch(FloatingIntent.GenerateShare)
            awaitTrue { !h.vm.uiState.value.generating && h.vm.uiState.value.lastError != null }
            assertEquals(ReplyFailureKind.ServerBusy, h.vm.uiState.value.lastErrorKind)
        } finally {
            h.close()
        }
    }
}
