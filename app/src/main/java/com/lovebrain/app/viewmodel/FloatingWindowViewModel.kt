package com.lovebrain.app.viewmodel

import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.ShareGenerationOutcome
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.UsageKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 悬浮窗专属 ViewModel：
 * - 4 屏（INITIAL / MESSAGES / RESULTS / SETTINGS）+ SharePhase（IDLE / TAGS / RESULTS）；
 * - 01_reply 15 条本地每批 3 条零费用翻页，耗尽后调用 Regenerate 才重调模型；
 * - NextRound 双轨落库（选中候选归档 + 与本轮捕获消息一并写入真实对话流水并触发 10/20 轮后台）；
 * - SETTINGS 屏包含独立「持续意图」输入，持久化并透传至 01_reply INTENTION。
 */
class FloatingWindowViewModel(
    private val themeRepository: ThemeRepository,
    private val knowledge: KnowledgeRepository,
    private val personContext: PersonContextRepository,
    private val profileRepository: ProfileRepository,
    private val providerRepository: ProviderRepository,
    private val guideCacheRepository: GuideCacheRepository,
    private val candidateRepository: ReplyCandidateRepository,
    private val usageRepository: UsageRepository,
    private val settingsStore: SettingsStorePort,
    private val assistantService: AssistantServicePort,
    private val promptComposer: PromptComposer,
    private val generateReply: GenerateReplyUseCase,
    private val generateShare: GenerateShareUseCase,
    private val backgroundCoordinator: BackgroundKnowledgeCoordinator,
    private val coordinator: ForegroundOperationCoordinator,
    appScope: CoroutineScope? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val backgroundScope: CoroutineScope = appScope ?: scope

    private val _uiState = MutableStateFlow(
        FloatingUiState(
            theme = themeRepository.selectedTheme.value,
            settings = readFloatingSettings()
        )
    )
    val uiState: StateFlow<FloatingUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<FloatingEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<FloatingEffect> = _effects.asSharedFlow()

    private var latestProviderSnapshot: ProviderSnapshot = ProviderSnapshot()
    private var personScopedJob: Job? = null
    private var screenBeforeSettings = PanelScreen.INITIAL
    private var replyPreview: ReplyPreview? = null

    private data class ReplyPreview(val id: GenerationId, val originalRound: RoundState, val originalScreen: PanelScreen)

    init {
        scope.launch {
            themeRepository.selectedTheme.collect { theme ->
                _uiState.update { it.copy(theme = theme) }
            }
        }
        scope.launch {
            providerRepository.configurations.collect { snap ->
                latestProviderSnapshot = snap
                _uiState.update { it.copy(providerReady = ResolveContext.model(snap) != null) }
            }
        }
        scope.launch {
            combine(knowledge.observeSnapshot(), personContext.selectedPerson) { snap, recent ->
                ResolveContext.person(snap, recent)
            }.collect { resolved ->
                val prevId = _uiState.value.activePerson?.id
                _uiState.update { state ->
                    // 换人物后若原轮次不属于当前人物则自动清空，防跨人污染
                    val roundValid = when (val r = state.round) {
                        RoundState.Empty -> true
                        is RoundState.Editing -> ResolveContext.roundCanAccept(r.context, resolved?.id)
                        is RoundState.Results -> ResolveContext.roundCanAccept(r.context, resolved?.id)
                    }
                    state.copy(
                        activePerson = resolved,
                        round = if (roundValid) state.round else RoundState.Empty,
                        screen = if (roundValid) state.screen else PanelScreen.INITIAL
                    )
                }
                if (resolved?.id != prevId) {
                    // 换人 = 旧人物身上的一切在途生成都作废：不取消的话回包仍是「当前租约」，
                    // 会把旧人物的候选/分享建议盖到新人物脸上
                    stopForegroundOperations()
                    observePersonArtifacts(resolved?.id)
                }
            }
        }
        scope.launch {
            coordinator.activeOperations.collect {
                _uiState.update { it.copy(generating = coordinator.isForegroundBusy) }
            }
        }
        // 用量账本是全局的，不随人物切换重置：与首页同一真源
        scope.launch {
            usageRepository.usage.collect { summary ->
                _uiState.update { it.copy(usage = summary) }
            }
        }
    }

    /** 取消在途的 REPLY / SHARE 并清掉分享态——人物的在途上下文已不再可信。 */
    private fun stopForegroundOperations() {
        stopReplyGeneration()
        coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.SHARE)
        _uiState.update { it.copy(sharePhase = SharePhase.IDLE, shareResults = emptyList()) }
    }

    private fun observePersonArtifacts(personId: PersonId?) {
        personScopedJob?.cancel()
        _uiState.update { it.copy(guideCache = null, archivedCandidateCount = 0, archivedRoundCount = null) }
        if (personId == null) return
        personScopedJob = scope.launch {
            combine(
                guideCacheRepository.observeForPerson(personId),
                candidateRepository.observeForPerson(personId),
                knowledge.observeDetail(personId)
            ) { guide, archived, detail ->
                Triple(guide, archived.size, detail?.archivedRoundCount)
            }.collect { (guide, count, rounds) ->
                _uiState.update {
                    if (it.activePerson?.id != personId) return@update it
                    it.copy(guideCache = guide, archivedCandidateCount = count, archivedRoundCount = rounds)
                }
            }
        }
    }

    fun onPanelOpened() {
        _uiState.update { it.copy(settings = readFloatingSettings()) }
    }

    fun onCapturedMessage(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return appendMessage(trimmed, MessageRole.OTHER)
    }

    fun dispose() {
        coordinator.shutdownAll()
        scope.cancel()
    }

    fun dispatch(intent: FloatingIntent) {
        when (intent) {
            is FloatingIntent.SwitchScreen -> {
                val current = _uiState.value.screen
                if (intent.screen == PanelScreen.SETTINGS && current != PanelScreen.SETTINGS) {
                    screenBeforeSettings = current
                }
                _uiState.update { it.copy(screen = intent.screen, lastError = null) }
            }
            FloatingIntent.CloseSettings -> _uiState.update {
                if (it.screen != PanelScreen.SETTINGS) return@update it
                it.copy(screen = screenBeforeSettings, lastError = null)
            }
            is FloatingIntent.UpdateInputDraft -> _uiState.update { it.copy(inputDraft = intent.text) }
            is FloatingIntent.AddManualMessage -> {
                val text = _uiState.value.inputDraft.trim()
                if (text.isEmpty()) _effects.tryEmit(FloatingEffect.ShowMessage("请输入一条消息。"))
                else appendMessage(text, intent.role, clearInput = true)
            }
            is FloatingIntent.CaptureMessage -> {
                val text = intent.text.trim()
                if (text.isNotEmpty()) appendMessage(text, intent.role)
            }
            is FloatingIntent.ToggleMessageRole -> updateEditingMessages { list ->
                list.map { if (it.id == intent.messageId) it.copy(role = intent.role) else it }
            }
            is FloatingIntent.RemoveMessage -> updateEditingMessages { list ->
                list.filterNot { it.id == intent.messageId }
            }
            is FloatingIntent.SetEditingAdvisorNote -> _uiState.update {
                it.copy(editingAdvisorNote = intent.editing)
            }
            is FloatingIntent.UpdateAdvisorNoteDraft -> _uiState.update {
                it.copy(advisorNoteDraft = intent.note)
            }
            FloatingIntent.ConfirmAdvisorNote -> {
                val note = _uiState.value.advisorNoteDraft.trim()
                _uiState.update { state ->
                    val updatedRound = when (val r = state.round) {
                        is RoundState.Editing -> r.copy(advisorNote = note)
                        is RoundState.Results -> r.copy(advisorNote = note)
                        else -> r
                    }
                    state.copy(round = updatedRound, editingAdvisorNote = false)
                }
            }
            FloatingIntent.ClearAdvisorNote -> _uiState.update { state ->
                val updatedRound = when (val r = state.round) {
                    is RoundState.Editing -> r.copy(advisorNote = "")
                    is RoundState.Results -> r.copy(advisorNote = "")
                    else -> r
                }
                state.copy(round = updatedRound, advisorNoteDraft = "", editingAdvisorNote = false)
            }
            FloatingIntent.GenerateReply -> launchReplyGeneration(isRegenerate = false)
            FloatingIntent.NextLocalBatch -> advanceLocalBatch()
            FloatingIntent.RegenerateReply -> launchReplyGeneration(isRegenerate = true)
            FloatingIntent.StopGeneration -> {
                stopReplyGeneration()
                coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.SHARE)
            }
            is FloatingIntent.ToggleSelectCandidate -> _uiState.update { state ->
                val r = state.round as? RoundState.Results ?: return@update state
                if (r.allCandidates.none { it.id == intent.id }) return@update state
                val next = if (intent.id in r.selectedIds) emptySet() else setOf(intent.id)
                state.copy(round = r.copy(selectedIds = next))
            }
            is FloatingIntent.ToggleCandidateFeedback -> toggleCandidateFeedback(intent.id, intent.feedback)
            FloatingIntent.NextRound -> commitNextRound()
            FloatingIntent.DiscardRound -> {
                // 放弃本轮：在途的回复生成一并作废，否则回包会把已放弃的轮次重新立起来
                stopReplyGeneration()
                _uiState.update {
                    it.copy(
                        round = RoundState.Empty,
                        screen = PanelScreen.INITIAL,
                        advisorNoteDraft = "",
                        editingAdvisorNote = false,
                        lastError = null
                    )
                }
            }
            FloatingIntent.OpenShareTags -> _uiState.update {
                it.copy(screen = PanelScreen.INITIAL, sharePhase = SharePhase.TAGS, lastError = null)
            }
            FloatingIntent.ExitShare -> {
                // 退出分享：在途的分享生成一并作废，否则回包会把界面强切回分享结果页
                coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.SHARE)
                _uiState.update {
                    it.copy(
                        sharePhase = SharePhase.IDLE,
                        shareMaterial = "",
                        selectedShareTypes = emptySet(),
                        selectedShareStyles = emptySet(),
                        selectedShareGoals = emptySet(),
                        shareResults = emptyList()
                    )
                }
            }
            is FloatingIntent.UpdateShareMaterial -> _uiState.update { it.copy(shareMaterial = intent.text) }
            is FloatingIntent.ToggleShareType -> _uiState.update {
                it.copy(selectedShareTypes = toggleSet(it.selectedShareTypes, intent.tag))
            }
            is FloatingIntent.ToggleShareStyle -> _uiState.update {
                it.copy(selectedShareStyles = toggleSet(it.selectedShareStyles, intent.tag))
            }
            is FloatingIntent.ToggleShareGoal -> _uiState.update {
                it.copy(selectedShareGoals = toggleSet(it.selectedShareGoals, intent.tag))
            }
            FloatingIntent.GenerateShare -> launchShareGeneration()
            is FloatingIntent.SelectTopic -> _uiState.update {
                it.copy(selectedTopicId = if (it.selectedTopicId == intent.topicId) null else intent.topicId)
            }
            is FloatingIntent.UpdateBackdropOpacity -> {
                val snapped = PanelBackdropOpacity.snapPercent(intent.percent)
                settingsStore.panelBackdropOpacityPercent = snapped
                _uiState.update { it.copy(settings = it.settings.copy(backdropOpacityPercent = snapped)) }
                assistantService.refreshOverlayDisplaySettings()
            }
            is FloatingIntent.UpdateAutoCollapseOutside -> {
                settingsStore.autoCollapseOutside = intent.enabled
                _uiState.update { it.copy(settings = it.settings.copy(autoCollapseOutside = intent.enabled)) }
            }
            is FloatingIntent.UpdateReplyCardLayout -> {
                settingsStore.replyCardLayout = intent.layout
                _uiState.update { it.copy(settings = it.settings.copy(replyCardLayout = intent.layout)) }
            }
            is FloatingIntent.UpdateBubbleSize -> {
                val snapped = BubbleSizeTier.snapDp(intent.sizeDp)
                settingsStore.bubbleSizeDp = snapped
                _uiState.update { it.copy(settings = it.settings.copy(bubbleSizeDp = snapped)) }
                assistantService.refreshOverlayDisplaySettings()
            }
            is FloatingIntent.UpdatePersistentIntention -> {
                val updated = PersistentIntention(text = intent.text, enabled = intent.enabled)
                settingsStore.persistentIntention = updated
                _uiState.update { it.copy(settings = it.settings.copy(persistentIntention = updated)) }
            }
            FloatingIntent.DismissError -> _uiState.update { it.copy(lastError = null) }
        }
    }

    private fun appendMessage(text: String, role: MessageRole, clearInput: Boolean = false): Boolean {
        val person = _uiState.value.activePerson
        if (person == null) {
            _effects.tryEmit(FloatingEffect.ShowMessage("请先在知识库中创建或选择人物"))
            return false
        }
        stopReplyGeneration()
        val msg = CapturedMessage(id = "msg_${UUID.randomUUID().toString().take(8)}", role = role, text = text)
        _uiState.update { state ->
            val nextRound = when (val r = state.round) {
                RoundState.Empty -> RoundState.Editing(
                    context = RoundContext(RoundId("rnd_${UUID.randomUUID().toString().take(8)}"), person.id),
                    messages = listOf(msg),
                    advisorNote = state.advisorNoteDraft.trim()
                )
                is RoundState.Editing -> {
                    if (!ResolveContext.roundCanAccept(r.context, person.id)) {
                        RoundState.Editing(
                            context = RoundContext(RoundId("rnd_${UUID.randomUUID().toString().take(8)}"), person.id),
                            messages = listOf(msg)
                        )
                    } else {
                        r.copy(messages = r.messages + msg)
                    }
                }
                is RoundState.Results -> RoundState.Editing(
                    context = r.context,
                    messages = r.capturedMessages + msg,
                    advisorNote = r.advisorNote
                )
            }
            state.copy(
                round = nextRound,
                screen = PanelScreen.MESSAGES,
                inputDraft = if (clearInput) "" else state.inputDraft,
                lastError = null
            )
        }
        return true
    }

    private fun updateEditingMessages(transform: (List<CapturedMessage>) -> List<CapturedMessage>) {
        _uiState.update { state ->
            val r = state.round as? RoundState.Editing ?: return@update state
            val updated = transform(r.messages)
            if (updated.isEmpty()) {
                state.copy(round = RoundState.Empty, screen = PanelScreen.INITIAL)
            } else {
                state.copy(round = r.copy(messages = updated))
            }
        }
    }

    private fun advanceLocalBatch() {
        if (replyPreview != null) return
        _uiState.update { state ->
            val r = state.round as? RoundState.Results ?: return@update state
            if (r.hasNextLocalBatch) {
                state.copy(round = r.copy(batchIndex = r.batchIndex + 1))
            } else {
                state
            }
        }
    }

    private fun launchReplyGeneration(isRegenerate: Boolean) {
        val state = _uiState.value
        val selectedModel = ResolveContext.model(latestProviderSnapshot)
        if (selectedModel == null) {
            _uiState.update { it.copy(lastError = "请先在首页配置并启用模型供应商") }
            return
        }
        val (context, messages, advisorNote) = when (val r = state.round) {
            is RoundState.Editing -> Triple(r.context, r.messages, r.advisorNote)
            is RoundState.Results -> {
                if (!isRegenerate && r.hasNextLocalBatch) {
                    advanceLocalBatch()
                    return
                }
                Triple(r.context, r.capturedMessages, r.advisorNote)
            }
            RoundState.Empty -> {
                _uiState.update { it.copy(lastError = "请先添加对话消息") }
                return
            }
        }
        if (messages.isEmpty()) {
            _uiState.update { it.copy(lastError = "请先添加对话消息") }
            return
        }

        val requestId = "gen_${UUID.randomUUID()}"
        coordinator.start(
            type = ForegroundOperationCoordinator.OperationType.REPLY,
            requestId = requestId
        ) { lease ->
            try {
                val detail = knowledge.getDetail(context.personId)
                val selfProfile = profileRepository.getProfile().toPromptSummary()
                val partnerProfile = detail?.let { promptComposer.formatPartnerProfile(it) }.orEmpty()
                val recentContext = detail?.let { promptComposer.formatRecentContext(it) }.orEmpty()
                val historyLines = knowledge.getRecentHistoryLines(context.personId, maxRounds = 3)
                val intentionText = settingsStore.persistentIntention.effectiveText

                val request = GenerationRequest(
                    id = GenerationId(requestId),
                    round = context,
                    selectedModel = selectedModel,
                    kind = UsageKind.REPLY,
                    messages = messages,
                    advisorNote = advisorNote,
                    persistentIntention = intentionText,
                    selfProfileSummary = selfProfile,
                    partnerProfileSummary = partnerProfile,
                    recentContextSummary = recentContext,
                    historyLines = historyLines,
                    supplementLines = detail?.let { promptComposer.formatSupplementLines(it) }.orEmpty()
                )

                val outcome = generateReply(request) { candidate ->
                    withContext(Dispatchers.Main.immediate) {
                        if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != context.personId) {
                            return@withContext
                        }
                        val current = _uiState.value
                        if (replyPreview == null) {
                            val originalScreen = if (current.screen == PanelScreen.SETTINGS) screenBeforeSettings else current.screen
                            replyPreview = ReplyPreview(request.id, current.round, originalScreen)
                        }
                        val partial = current.round.previewFor(request.id)?.allCandidates.orEmpty()
                        publishReplyResults(request, partial + candidate)
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != context.personId) {
                        return@withContext
                    }
                    when (outcome) {
                        is GenerationOutcome.Completed -> {
                            publishReplyResults(request, outcome.result.candidates)
                            replyPreview = null
                        }
                        is GenerationOutcome.Failure -> {
                            clearReplyPreview(request.id)
                            _uiState.update { it.copy(lastError = outcome.message) }
                        }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    clearReplyPreview(GenerationId(requestId))
                }
            }
        }
    }

    private fun publishReplyResults(request: GenerationRequest, candidates: List<ReplyCandidate>) {
        if (_uiState.value.screen == PanelScreen.SETTINGS) screenBeforeSettings = PanelScreen.RESULTS
        _uiState.update { state ->
            val current = state.round.previewFor(request.id)
            state.copy(
                round = current?.copy(allCandidates = candidates) ?: RoundState.Results(
                    context = request.round,
                    capturedMessages = request.messages,
                    allCandidates = candidates,
                    advisorNote = request.advisorNote
                ),
                screen = if (state.screen == PanelScreen.SETTINGS) state.screen else PanelScreen.RESULTS,
                lastError = null
            )
        }
    }

    private fun RoundState.previewFor(id: GenerationId): RoundState.Results? =
        (this as? RoundState.Results)?.takeIf { it.allCandidates.firstOrNull()?.generationId == id }

    private fun stopReplyGeneration() {
        coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.REPLY)
        replyPreview?.let { clearReplyPreview(it.id) }
    }

    private fun clearReplyPreview(id: GenerationId) {
        val preview = replyPreview?.takeIf { it.id == id } ?: return
        replyPreview = null
        if (_uiState.value.screen == PanelScreen.SETTINGS && screenBeforeSettings == PanelScreen.RESULTS) {
            screenBeforeSettings = preview.originalScreen
        }
        _uiState.update { state ->
            if (state.round.previewFor(id) == null) return@update state
            state.copy(
                round = preview.originalRound,
                screen = if (state.screen == PanelScreen.RESULTS) preview.originalScreen else state.screen
            )
        }
    }

    private fun launchShareGeneration() {
        val state = _uiState.value
        val selectedModel = ResolveContext.model(latestProviderSnapshot)
        if (selectedModel == null) {
            _uiState.update { it.copy(lastError = "请先在首页配置并启用模型供应商") }
            return
        }
        val requestId = "share_${UUID.randomUUID()}"
        coordinator.start(
            type = ForegroundOperationCoordinator.OperationType.SHARE,
            requestId = requestId
        ) { lease ->
            try {
                val personId = state.activePerson?.id
                val detail = personId?.let { knowledge.getDetail(it) }
                val request = ShareGenerationRequest(
                    id = GenerationId(requestId),
                    personId = personId,
                    selectedModel = selectedModel,
                    material = state.shareMaterial,
                    shareTypes = state.selectedShareTypes.toList(),
                    shareStyles = state.selectedShareStyles.toList(),
                    shareGoals = state.selectedShareGoals.toList(),
                    selfProfileSummary = profileRepository.getProfile().toPromptSummary(),
                    partnerProfileSummary = detail?.let { promptComposer.formatPartnerProfile(it) }.orEmpty(),
                    recentContextSummary = detail?.let { promptComposer.formatRecentContext(it) }.orEmpty(),
                    historyLines = personId?.let { knowledge.getRecentHistoryLines(it, maxRounds = 3) }.orEmpty(),
                    supplementLines = detail?.let { promptComposer.formatSupplementLines(it) }.orEmpty()
                )
                val outcome = generateShare(request)
                // 与回复生成同一道复核：租约有效之外，人物也必须还是发起时的那一个
                if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != personId) return@start

                when (outcome) {
                    is ShareGenerationOutcome.Completed -> {
                        _uiState.update { cur ->
                            if (cur.activePerson?.id != personId) return@update cur
                            cur.copy(
                                shareResults = outcome.result.results,
                                sharePhase = SharePhase.RESULTS,
                                lastError = null
                            )
                        }
                    }
                    is ShareGenerationOutcome.Failure -> {
                        _uiState.update { it.copy(lastError = outcome.message) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun toggleCandidateFeedback(id: com.lovebrain.app.model.CandidateId, target: CandidateFeedback) {
        val r = _uiState.value.round as? RoundState.Results ?: return
        if (replyPreview != null || r.allCandidates.none { it.id == id }) return
        val current = r.feedbackMap[id] ?: CandidateFeedback.NONE
        val next = if (current == target) CandidateFeedback.NONE else target
        _uiState.update { state ->
            val curR = state.round as? RoundState.Results ?: return@update state
            state.copy(round = curR.copy(feedbackMap = curR.feedbackMap + (id to next)))
        }
        scope.launch { candidateRepository.updateFeedback(id, next) }
    }

    private fun commitNextRound() {
        if (coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) return
        val r = _uiState.value.round as? RoundState.Results ?: return
        scope.launch {
            when (val res = knowledge.commitRoundAndArchive(r.context, r.capturedMessages, r.selectedIds.toList())) {
                CommitResult.Success -> {
                    _uiState.update { state ->
                        val current = state.round as? RoundState.Results
                        if (current?.context != r.context || state.activePerson?.id != r.context.personId) {
                            return@update state
                        }
                        state.copy(
                            round = RoundState.Empty,
                            screen = PanelScreen.INITIAL,
                            advisorNoteDraft = "",
                            editingAdvisorNote = false,
                            lastError = null
                        )
                    }
                    // 后台异步检测 10 轮 facts / 20 轮 profile 触发；走应用级作用域，避免悬浮窗关闭取消后台抽取
                    backgroundScope.launch {
                        try {
                            backgroundCoordinator.onRoundArchivedOrSupplementAdded(r.context.personId)
                        } catch (e: CancellationException) {
                            throw e
                        }
                    }
                }
                is CommitResult.Failure -> _uiState.update { state ->
                    if ((state.round as? RoundState.Results)?.context == r.context) {
                        state.copy(lastError = res.message)
                    } else state
                }
            }
        }
    }

    private fun readFloatingSettings(): FloatingSettings = FloatingSettings(
        backdropOpacityPercent = settingsStore.panelBackdropOpacityPercent,
        autoCollapseOutside = settingsStore.autoCollapseOutside,
        replyCardLayout = settingsStore.replyCardLayout,
        bubbleSizeDp = settingsStore.bubbleSizeDp,
        persistentIntention = settingsStore.persistentIntention
    )

    private fun toggleSet(source: Set<String>, item: String): Set<String> =
        if (item in source) source - item else source + item
}
