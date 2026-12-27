package com.lovebrain.app.viewmodel

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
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
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.ParseVisionUseCase
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.FloatingUsageStat
import com.lovebrain.app.feature.floating.FloatingWindowSettings
import com.lovebrain.app.feature.floating.PendingMessageRemoval
import com.lovebrain.app.feature.floating.readFloatingWindowSettings
import com.lovebrain.app.feature.floating.roundFingerprint
import com.lovebrain.app.feature.floating.roundMessages
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.ReplyGenerationProgress
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.feature.floating.StreamingCandidate
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.MediaParseStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.ShareGenerationOutcome
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.VisionParseOutcome
import com.lovebrain.app.model.VisionParseRequest
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

/**
 * 悬浮窗专属 ViewModel：
 * - 4 屏（INITIAL / MESSAGES / RESULTS / SETTINGS）+ SharePhase（IDLE / TAGS / RESULTS）；
 * - 01_reply 真流式：一开始生成就切结果屏，正在吐字的那条经 `streamingCandidate` 逐字直出，
 *   闭合一条进一条候选并带实时进度与停止，「换一批」真重调（失败/停止保留旧结果）；
 * - 单选/复制自动单选（普通点击可取消）、恢复返回消息/放弃本轮；
 * - 一键截屏与相册上传：带图消息入轮次后立刻并发触发 06_vision_parse 转文字，按 `messageId` 管理解析任务，
 *   多图乱序回包原位回填以保持添加顺序，删图/换人/下一轮/取消时清理对应任务与孤儿图片；
 * - NextRound 独占持久化且防重入（选中候选归档 + 携带已解析或用户编辑的 `mediaSummary` 写入真实对话流水并触发 10/20 轮后台）；
 * - SETTINGS 屏包含独立「持续意图」草稿/开关/保存回执，持久化并透传至 01_reply INTENTION。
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
    private val captureRepository: CaptureRepository,
    captureRuntime: CaptureRuntimePort,
    private val assistantService: AssistantServicePort,
    private val promptComposer: PromptComposer,
    private val generateReply: GenerateReplyUseCase,
    private val generateShare: GenerateShareUseCase,
    private val parseVision: ParseVisionUseCase,
    private val backgroundCoordinator: BackgroundKnowledgeCoordinator,
    private val coordinator: ForegroundOperationCoordinator,
    private val media: PrivateMediaStorePort,
    appScope: CoroutineScope? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val backgroundScope: CoroutineScope = appScope ?: scope

    private val _uiState = MutableStateFlow(
        FloatingUiState(
            theme = themeRepository.selectedTheme.value,
            settings = settingsStore.readFloatingWindowSettings()
        )
    )
    val uiState: StateFlow<FloatingUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<FloatingEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<FloatingEffect> = _effects.asSharedFlow()
    private val settings = FloatingWindowSettings(
        scope, _uiState, _effects, settingsStore, personContext, assistantService
    )

    private var latestProviderSnapshot: ProviderSnapshot = ProviderSnapshot()
    private var personScopedJob: Job? = null
    private var screenBeforeSettings = PanelScreen.INITIAL
    private var replyPreview: ReplyPreview? = null
    private var activeReplyRequestId: GenerationId? = null
    private var activeShareRequestId: GenerationId? = null
    /** 撤销条的超时任务：换一条待撤销记录时取消旧的，人物/轮次作废时也取消 */
    private var removalExpiryJob: Job? = null
    /** 本次进行中媒体采集（截屏或相册选图）发起时的人物 ID：回传时统一校验防跨人污染，结束/失败/销毁时清空 */
    private var inFlightMediaPersonId: PersonId? = null
    /** 按 messageId 管理的在途 06_vision_parse 任务（token 用于防旧任务乱序回写）：换人/删图/下一轮/放弃/销毁时取消对应任务 */
    private var visionParseSeq = 0L
    private val visionParseJobs = mutableMapOf<String, Pair<Long, Job>>()
    /** 06_vision_parse 并发限流：最多同时 2 路请求，防止多图连传触发 429 */
    private val visionParseSemaphore = Semaphore(2)

    private data class ReplyPreview(
        val id: GenerationId,
        val originalRound: RoundState,
        val originalScreen: PanelScreen
    )

    init {
        scope.launch {
            themeRepository.selectedTheme.collect { theme ->
                _uiState.update { it.copy(theme = theme) }
            }
        }
        scope.launch {
            profileRepository.observeProfile().collect { profile ->
                _uiState.update { it.copy(selfProfile = profile) }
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
                snap to ResolveContext.person(snap, recent)
            }.collect { (snap, resolved) ->
                val prevId = _uiState.value.activePerson?.id
                // 旧轮次若不属于即将登场的人物就会被整体清空：趁它还在，先把它的图记下来待回收
                val roundDropped = when (val r = _uiState.value.round) {
                    RoundState.Empty -> false
                    is RoundState.Editing -> !ResolveContext.roundCanAccept(r.context, resolved?.id)
                    is RoundState.Results -> !ResolveContext.roundCanAccept(r.context, resolved?.id)
                }
                val imagesOfDroppedRound = if (roundDropped) {
                    _uiState.value.round.roundMessages
                } else {
                    emptyList()
                }
                // 旧人物的待撤销条跟着作废：它的图不属于旧轮次列表，单独记下来一并待回收
                val supersededRemoval = if (resolved?.id != prevId || roundDropped) {
                    _uiState.value.pendingMessageRemoval?.message
                } else {
                    null
                }
                _uiState.update { state ->
                    // 换人物后若原轮次不属于当前人物则自动清空，防跨人污染（含 advisorNoteDraft）
                    val roundValid = when (val r = state.round) {
                        RoundState.Empty -> true
                        is RoundState.Editing -> ResolveContext.roundCanAccept(r.context, resolved?.id)
                        is RoundState.Results -> ResolveContext.roundCanAccept(r.context, resolved?.id)
                    }
                    if (!roundValid && state.screen == PanelScreen.SETTINGS) {
                        screenBeforeSettings = PanelScreen.INITIAL
                    }
                    val personChanged = resolved?.id != prevId
                    state.copy(
                        people = snap.people,
                        activePerson = resolved,
                        round = if (roundValid) state.round else RoundState.Empty,
                        screen = when {
                            roundValid -> state.screen
                            state.screen == PanelScreen.SETTINGS -> PanelScreen.SETTINGS
                            else -> PanelScreen.INITIAL
                        },
                        // 人物换了或轮次已不属于当前人物：旧人物身上删掉的那条不许再被撤销回来
                        pendingMessageRemoval = if (roundValid && !personChanged) state.pendingMessageRemoval else null,
                        advisorNoteDraft = if (!roundValid || personChanged) "" else state.advisorNoteDraft,
                        editingAdvisorNote = if (!roundValid || personChanged) false else state.editingAdvisorNote,
                        inputDraft = if (personChanged) "" else state.inputDraft,
                        selectedTopicId = if (personChanged) null else state.selectedTopicId,
                        // 同理：旧人物的「放弃本轮」确认态不带到新人物身上
                        confirmDiscardRoundId = if (roundValid && !personChanged) state.confirmDiscardRoundId else null,
                        pendingCaptureNotice = if (resolved != null) null else state.pendingCaptureNotice
                    )
                }
                if (resolved?.id != prevId) {
                    // 换人 = 旧人物身上的一切在途生成都作废：不取消的话回包仍是「当前租约」，
                    // 会把旧人物的候选/分享建议盖到新人物脸上
                    cancelVisionParseJobs(clearPendingParse = false)
                    // 与 clearPendingRemoval 同一回收口径：待撤销条立即作废，未引用的私有图立刻回收，
                    // 不留到下次启动 sweep。旧人物的一切已整体作废：引用列表为空，dropped 轮次与
                    // 待撤销条的图（含极端共享同一 key 的情形）一并交媒体库按 Room 引用兜底筛选
                    removalExpiryJob?.cancel()
                    recycleImages(emptyList(), listOfNotNull(supersededRemoval) + imagesOfDroppedRound)
                    stopForegroundOperations()
                    observePersonArtifacts(resolved?.id)
                }
            }
        }
        scope.launch {
            combine(captureRepository.settings, assistantService.permissions) { captureSettings, perms ->
                val consentAgreed = (captureSettings.consentVersion ?: 0) >= AppConfig.CAPTURE_DISCLOSURE_VERSION
                val enabled = captureSettings.requestedEnabled &&
                    consentAgreed &&
                    perms.accessibilityGranted &&
                    captureRuntime.supportsScreenshotCapture()
                captureSettings to enabled
            }.collect { (captureSettings, enabled) ->
                _uiState.update {
                    it.copy(
                        captureSettings = captureSettings,
                        screenshotCaptureEnabled = enabled
                    )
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
        // 顶部花费统计行要的是逐条账本（「今日」切分、「本次」与「首字」取最近一条），与上面那份汇总同源。
        // 聚合是纯函数，时刻与时区每次收集时现取：跨天不用另起定时器，下一条账本变动自然滚到新的一天。
        scope.launch {
            usageRepository.entries(UsageFilter.ALL).collect { entries ->
                val usageStat = UsageStatAggregator.aggregate(
                    entries = entries,
                    nowMillis = System.currentTimeMillis(),
                    zone = ZoneId.systemDefault()
                )
                _uiState.update { it.copy(usageStat = usageStat) }
            }
        }
    }

    /** 取消在途的 REPLY / SHARE 并清掉分享态——人物的在途上下文已不再可信。 */
    private fun stopForegroundOperations() {
        stopReplyGeneration()
        resetShareState()
    }

    /** 取消在途 SHARE 并复位分享状态：换人、退出分享、或有新消息/新截屏到达时复用。 */
    private fun resetShareState() {
        activeShareRequestId = null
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
        assistantService.refreshPermissions()
        settings.refresh()
    }

    /**
     * 截屏成功回传：把这张图作为本轮的带图消息追加进去并立即启动 06_vision_parse。
     *
     * 面板是用户点「截屏」的那一屏，取屏期间界面没换过屏，所以这里**不是**静默追加：
     * 停掉在途回复（输入变了，旧候选作废），落到消息屏，与相册上传、手打输入走同一条追加路径。
     *
     * 被拒绝时返回 false 并**立刻回收这张图**：图在取屏那一刻就已落盘，而它拍的很可能是
     * 别人的聊天画面——没人认领就不许在私密目录里多留一秒，不等周期清理。
     */
    fun onCapturedScreenshot(mediaKey: String): Boolean =
        handleIncomingMedia(
            mediaKey = mediaKey,
            isScreenshot = true,
            sourceLabel = "screenshot",
            personChangedNotice = CAPTURE_PERSON_CHANGED_NOTICE
        )

    /**
     * 相册上传图片成功回传：与 [onCapturedScreenshot] 共用发起人物归属校验、孤儿回收、追加与自动 06_vision_parse 入口。
     * 被拒绝时返回 false 并立刻回收孤儿图片。
     */
    fun onUploadedImage(mediaKey: String): Boolean =
        handleIncomingMedia(
            mediaKey = mediaKey,
            isScreenshot = false,
            sourceLabel = "uploaded image",
            personChangedNotice = UPLOAD_PERSON_CHANGED_NOTICE
        )

    private fun handleIncomingMedia(
        mediaKey: String,
        isScreenshot: Boolean,
        sourceLabel: String,
        personChangedNotice: String
    ): Boolean {
        fun resetAcquisitionFlag(state: FloatingUiState): FloatingUiState =
            if (isScreenshot) state.copy(capturingScreenshot = false) else state.copy(pickingImage = false)
        val state = _uiState.value
        val person = state.activePerson
        val initiatedForPersonId = inFlightMediaPersonId
        if (person == null) {
            L.w("$sourceLabel dropped: no active person")
            recycleImages(emptyList(), listOf(capturedImage(mediaKey)))
            clearInFlightMediaOwner(personId = null)
            // 瞬时提示归 pendingCaptureNotice 单通道：气泡 UI 专门消费它，不与 lastError/ShowMessage 同文案三发
            _uiState.update {
                resetAcquisitionFlag(it).copy(pendingCaptureNotice = NO_ACTIVE_PERSON_NOTICE)
            }
            return false
        }
        if (initiatedForPersonId != null && person.id != initiatedForPersonId) {
            L.w("$sourceLabel dropped: active person changed since capture started")
            recycleImages(emptyList(), listOf(capturedImage(mediaKey)))
            clearInFlightMediaOwner(personId = initiatedForPersonId)
            // 换人提示归气泡通道：常驻错误条会在新人物的消息页顶一条与本轮无关的错误
            _uiState.update {
                resetAcquisitionFlag(it).copy(pendingCaptureNotice = personChangedNotice)
            }
            return false
        }
        if (state.committingRound) {
            L.w("$sourceLabel dropped: round is committing")
            recycleImages(emptyList(), listOf(capturedImage(mediaKey)))
            clearInFlightMediaOwner(personId = initiatedForPersonId)
            // 提交是瞬时态，误触提示同样归气泡通道单发
            _uiState.update {
                resetAcquisitionFlag(it).copy(pendingCaptureNotice = CAPTURE_BLOCKED_NOTICE)
            }
            return false
        }
        clearInFlightMediaOwner(personId = initiatedForPersonId)
        _uiState.update(::resetAcquisitionFlag)
        return appendMediaMessage(mediaKey)
    }

    private fun appendMediaMessage(mediaKey: String): Boolean {
        val appended = appendMessage(
            text = "",
            role = MessageRole.OTHER,
            mediaKey = mediaKey,
            mediaParseStatus = MediaParseStatus.PARSING
        )
        if (appended != null) {
            startVisionParse(appended)
        }
        val pending = _uiState.value.pendingMessageRemoval
        if (pending != null) {
            scheduleRemovalExpiry(pending.message, pending.originalIndex)
        }
        return appended != null
    }

    private fun capturedImage(mediaKey: String): CapturedMessage =
        CapturedMessage(id = "", role = MessageRole.OTHER, text = "", mediaKey = mediaKey)

    private fun clearInFlightMediaOwner(personId: PersonId?) {
        if (inFlightMediaPersonId == personId) {
            inFlightMediaPersonId = null
        }
    }

    fun onScreenshotCaptureStateChanged(capturing: Boolean) {
        inFlightMediaPersonId = if (capturing) _uiState.value.activePerson?.id else null
        _uiState.update { it.copy(capturingScreenshot = capturing) }
    }

    fun onScreenshotCaptureFailed(message: String) {
        inFlightMediaPersonId = null
        // 常驻错误态归 lastError 单通道：截屏面板本就在眼前，不与 ShowMessage 气泡同文案双发叠两条
        _uiState.update {
            it.copy(
                capturingScreenshot = false,
                lastError = message,
                lastErrorKind = ReplyFailureKind.Unknown(message)
            )
        }
    }

    fun onImagePickerStateChanged(picking: Boolean) {
        inFlightMediaPersonId = if (picking) _uiState.value.activePerson?.id else null
        _uiState.update { it.copy(pickingImage = picking) }
    }

    fun onImagePickerFailed(message: String) {
        inFlightMediaPersonId = null
        // 与截屏失败同一去重口径：lastError 常驻单通道，不再 ShowMessage 双发
        _uiState.update {
            it.copy(
                pickingImage = false,
                lastError = message,
                lastErrorKind = ReplyFailureKind.Unknown(message)
            )
        }
    }

    fun dispose() {
        cancelAndCollectOrphansOnDispose()?.let { orphans ->
            launchDetachedCleanup(orphans)
        }
    }

    internal suspend fun disposeAndAwait() {
        cancelAndCollectOrphansOnDispose()?.let { orphans ->
            discardOrphansNonCancellable(orphans)
        }
    }

    private fun cancelAndCollectOrphansOnDispose(): List<String>? {
        val wasCommitting = _uiState.value.committingRound
        removalExpiryJob?.cancel()
        removalExpiryJob = null
        personScopedJob?.cancel()
        personScopedJob = null
        cancelVisionParseJobs(clearPendingParse = true)
        coordinator.shutdownAll()
        scope.cancel()
        inFlightMediaPersonId = null
        _uiState.update { it.copy(capturingScreenshot = false, pickingImage = false) }
        val state = _uiState.value
        if (wasCommitting || state.committingRound) return null
        val candidates = buildList {
            addAll(state.round.roundMessages)
            state.pendingMessageRemoval?.message?.let(::add)
        }
        return collectUnreferencedMediaKeys(emptyList(), candidates).takeIf { it.isNotEmpty() }
    }

    private fun launchDetachedCleanup(orphans: List<String>) {
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                discardOrphansNonCancellable(orphans)
            }
        }
    }

    private suspend fun discardOrphansNonCancellable(orphans: List<String>) {
        try {
            withContext(NonCancellable) {
                media.discardUnreferenced(orphans)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.w("screenshot orphan recycle failed: ${e::class.simpleName}")
        }
    }

    fun dispatch(intent: FloatingIntent) {
        when (intent) {
            is FloatingIntent.SwitchScreen -> {
                if (_uiState.value.committingRound) return
                when (intent.screen) {
                    PanelScreen.SETTINGS -> {
                        val current = _uiState.value.screen
                        if (current != PanelScreen.SETTINGS) {
                            screenBeforeSettings = current
                        }
                        _uiState.update { it.copy(screen = PanelScreen.SETTINGS, lastError = null, lastErrorKind = null) }
                    }
                    PanelScreen.MESSAGES -> returnToMessages(allowEmptyToMessages = true)
                    else -> _uiState.update { it.copy(screen = intent.screen, lastError = null, lastErrorKind = null) }
                }
            }
            FloatingIntent.CloseSettings -> _uiState.update {
                if (it.screen != PanelScreen.SETTINGS) return@update it
                it.copy(screen = screenBeforeSettings, lastError = null, lastErrorKind = null)
            }
            FloatingIntent.BackToMessages -> returnToMessages(allowEmptyToMessages = false)
            is FloatingIntent.UpdateInputDraft -> _uiState.update { it.copy(inputDraft = intent.text) }
            is FloatingIntent.AddManualMessage -> {
                if (_uiState.value.committingRound || _uiState.value.capturingScreenshot || _uiState.value.pickingImage) return
                val text = _uiState.value.inputDraft.trim()
                if (text.isEmpty()) _effects.tryEmit(FloatingEffect.ShowMessage("请输入一条消息。"))
                else appendMessage(text, intent.role, mediaKey = null)
            }
            is FloatingIntent.ToggleMessageRole -> {
                if (_uiState.value.committingRound || coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) {
                    return
                }
                updateRoundMessages { list ->
                    list.map { if (it.id == intent.messageId) it.copy(role = intent.role) else it }
                }
            }
            is FloatingIntent.UpdateMessageMediaSummary -> {
                if (_uiState.value.committingRound || coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) {
                    return
                }
                val target = _uiState.value.round.roundMessages.firstOrNull { it.id == intent.messageId } ?: return
                if (!target.hasMedia) return
                cancelVisionParse(intent.messageId)
                val normalized = normalizeMediaSummary(intent.summary)
                val nextSummary = normalized.takeIf { it.isNotEmpty() }
                val nextStatus = if (nextSummary != null) MediaParseStatus.READY else MediaParseStatus.NONE
                updateRoundMessages { list ->
                    list.map { msg ->
                        if (msg.id == intent.messageId) {
                            msg.copy(
                                mediaSummary = nextSummary,
                                mediaParseStatus = nextStatus,
                                mediaParseError = null
                            )
                        } else {
                            msg
                        }
                    }
                }
            }
            is FloatingIntent.RetryVisionParse -> {
                if (_uiState.value.committingRound) return
                val target = _uiState.value.round.roundMessages.firstOrNull { it.id == intent.messageId } ?: return
                val mediaKey = target.mediaKey?.takeIf { target.hasMedia } ?: return
                cancelVisionParse(intent.messageId)
                updateRoundMessages { list ->
                    list.map { msg ->
                        if (msg.id == intent.messageId) {
                            msg.copy(
                                mediaParseStatus = MediaParseStatus.PARSING,
                                mediaParseError = null
                            )
                        } else {
                            msg
                        }
                    }
                }
                startVisionParse(target.copy(mediaParseStatus = MediaParseStatus.PARSING, mediaParseError = null), mediaKey)
            }
            is FloatingIntent.CancelVisionParse -> {
                if (_uiState.value.committingRound) return
                val target = _uiState.value.round.roundMessages.firstOrNull { it.id == intent.messageId } ?: return
                if (!target.hasMedia || target.mediaParseStatus != MediaParseStatus.PARSING) return
                cancelVisionParse(intent.messageId)
                updateRoundMessages { list ->
                    list.map { msg ->
                        if (msg.id == intent.messageId) {
                            msg.copy(
                                mediaParseStatus = MediaParseStatus.FAILED,
                                mediaParseError = VISION_PARSE_CANCELLED_ERROR
                            )
                        } else {
                            msg
                        }
                    }
                }
                _effects.tryEmit(FloatingEffect.ShowMessage(VISION_PARSE_CANCELLED_ERROR))
            }
            is FloatingIntent.RemoveMessage -> {
                if (_uiState.value.committingRound || coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) {
                    return
                }
                // Editing 与 Results 都支持删除；Results 删除保留候选，指纹失配 ⇒ isStale 自动置真
                val messages = _uiState.value.round.roundMessages
                val index = messages.indexOfFirst { it.id == intent.messageId }
                if (index < 0) return
                // 删图时立即取消该图在途 06_vision_parse，避免迟到回包写错或泄漏
                cancelVisionParse(intent.messageId)
                // 先记下这一条与它的位置，撤销时原样放回；删掉最后一条会让轮次归 Empty，
                // 所以待撤销记录放在 UiState 而不是轮次里。
                // 带图消息：图不随「删」立刻回收——撤销窗口（[REMOVAL_UNDO_WINDOW_MS]）过了才回收
                scheduleRemovalExpiry(messages[index], index)
                updateRoundMessages { list ->
                    list.filterNot { it.id == intent.messageId }
                }
            }
            FloatingIntent.UndoRemoveMessage -> {
                if (_uiState.value.committingRound) return
                val pending = _uiState.value.pendingMessageRemoval ?: return
                removalExpiryJob?.cancel()
                val shouldRestartVisionParse = pending.message.hasMedia &&
                    pending.message.mediaSummary.isNullOrBlank() &&
                    pending.message.mediaParseStatus == MediaParseStatus.PARSING
                _uiState.update { state ->
                    val restored = when (val r = state.round) {
                        // 删光了又撤销：以这一条重新立起同一个人物的轮次
                        RoundState.Empty -> {
                            val person = state.activePerson ?: return@update state
                            RoundState.Editing(
                                context = RoundContext(RoundId("rnd_${UUID.randomUUID().toString().take(8)}"), person.id),
                                messages = listOf(pending.message),
                                advisorNote = ""
                            )
                        }
                        is RoundState.Editing -> r.copy(
                            messages = r.messages.toMutableList().apply {
                                add(pending.originalIndex.coerceIn(0, r.messages.size), pending.message)
                            }
                        )
                        // 结果轮次里的删除同样可撤销：候选与选中原样保留，只把消息放回原位
                        is RoundState.Results -> r.copy(
                            capturedMessages = r.capturedMessages.toMutableList().apply {
                                add(pending.originalIndex.coerceIn(0, r.capturedMessages.size), pending.message)
                            }
                        )
                    }
                    state.copy(
                        round = restored,
                        pendingMessageRemoval = null,
                        screen = if (state.round is RoundState.Empty) PanelScreen.MESSAGES else state.screen
                    )
                }
                if (shouldRestartVisionParse) {
                    startVisionParse(pending.message)
                }
            }
            is FloatingIntent.MoveMessage -> {
                if (_uiState.value.committingRound || coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) {
                    return
                }
                updateRoundMessages { list ->
                    val from = list.indexOfFirst { it.id == intent.messageId }
                    if (from == intent.toIndex || from < 0 || intent.toIndex !in list.indices) {
                        list
                    } else {
                        list.toMutableList().apply { add(intent.toIndex, removeAt(from)) }
                    }
                }
            }
            is FloatingIntent.SetEditingAdvisorNote -> {
                if (_uiState.value.committingRound) return
                _uiState.update { state ->
                    if (!intent.editing) {
                        state.copy(editingAdvisorNote = false, advisorNoteDraft = "")
                    } else {
                        val currentNote = when (val r = state.round) {
                            is RoundState.Editing -> r.advisorNote
                            is RoundState.Results -> r.advisorNote
                            RoundState.Empty -> return@update state.copy(editingAdvisorNote = false, advisorNoteDraft = "")
                        }
                        state.copy(
                            editingAdvisorNote = true,
                            advisorNoteDraft = if (state.editingAdvisorNote) state.advisorNoteDraft else currentNote
                        )
                    }
                }
            }
            is FloatingIntent.UpdateAdvisorNoteDraft -> _uiState.update { state ->
                if (state.round is RoundState.Empty) state else state.copy(advisorNoteDraft = intent.note)
            }
            FloatingIntent.ConfirmAdvisorNote -> {
                if (_uiState.value.committingRound) return
                val note = _uiState.value.advisorNoteDraft.trim()
                _uiState.update { state ->
                    val updatedRound = when (val r = state.round) {
                        is RoundState.Editing -> r.copy(advisorNote = note)
                        is RoundState.Results -> r.copy(advisorNote = note)
                        RoundState.Empty -> r
                    }
                    state.copy(round = updatedRound, editingAdvisorNote = false, advisorNoteDraft = "")
                }
            }
            FloatingIntent.ClearAdvisorNote -> {
                if (_uiState.value.committingRound) return
                _uiState.update { state ->
                    val updatedRound = when (val r = state.round) {
                        is RoundState.Editing -> r.copy(advisorNote = "")
                        is RoundState.Results -> r.copy(advisorNote = "")
                        RoundState.Empty -> r
                    }
                    state.copy(round = updatedRound, advisorNoteDraft = "", editingAdvisorNote = false)
                }
            }
            FloatingIntent.GenerateReply -> launchReplyGeneration()
            FloatingIntent.RegenerateReply -> launchReplyGeneration()
            FloatingIntent.StopGeneration -> {
                stopReplyGeneration()
                coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.SHARE)
            }
            is FloatingIntent.ToggleSelectCandidate -> {
                if (_uiState.value.committingRound) return
                _uiState.update { state ->
                    val r = state.round as? RoundState.Results ?: return@update state
                    if (r.candidates.none { it.id == intent.id }) return@update state
                    val next = if (r.selectedId == intent.id) null else intent.id
                    state.copy(round = r.copy(selectedId = next))
                }
            }
            is FloatingIntent.CopyCandidate -> {
                val r = _uiState.value.round as? RoundState.Results ?: return
                val candidate = r.candidates.firstOrNull { it.id == intent.id } ?: return
                if (!_uiState.value.committingRound) {
                    _uiState.update { state ->
                        val cur = state.round as? RoundState.Results ?: return@update state
                        if (cur.candidates.none { it.id == candidate.id }) return@update state
                        state.copy(round = cur.copy(selectedId = candidate.id))
                    }
                }
                _effects.tryEmit(FloatingEffect.CopyText(candidate.text))
            }
            is FloatingIntent.TapCandidate -> {
                if (_uiState.value.committingRound) return
                _uiState.update { state ->
                    val r = state.round as? RoundState.Results ?: return@update state
                    if (r.candidates.none { it.id == intent.id }) return@update state
                    if (r.selectedId == intent.id) {
                        // 已选中同一条：仅取消选中，绝不重复复制
                        state.copy(round = r.copy(selectedId = null))
                    } else {
                        // 未选中或选中的是别的条：选中它并复制
                        _effects.tryEmit(FloatingEffect.CopyText(r.candidates.first { it.id == intent.id }.text))
                        state.copy(round = r.copy(selectedId = intent.id))
                    }
                }
            }
            FloatingIntent.NextRound -> commitNextRound()
            FloatingIntent.DiscardRound -> {
                if (_uiState.value.committingRound) return
                val round = _uiState.value.round
                // 刚花完钱生成出来的候选：一次误触不能全部清空。有候选就先进入确认态，
                // 由用户在结果屏上再点一次「确认放弃」
                if (round is RoundState.Results && round.candidates.isNotEmpty()) {
                    val roundId = round.context.roundId
                    _uiState.update { if (it.confirmDiscardRoundId == roundId) it else it.copy(confirmDiscardRoundId = roundId) }
                    return
                }
                discardRoundNow()
            }
            FloatingIntent.ConfirmDiscardRound -> {
                if (_uiState.value.committingRound || !_uiState.value.confirmDiscardRound) return
                discardRoundNow()
            }
            FloatingIntent.CancelDiscardRound -> _uiState.update {
                if (it.confirmDiscardRound) it.copy(confirmDiscardRoundId = null) else it
            }
            FloatingIntent.OpenShareTags -> _uiState.update {
                it.copy(screen = PanelScreen.INITIAL, sharePhase = SharePhase.TAGS, lastError = null, lastErrorKind = null)
            }
            FloatingIntent.ExitShare -> {
                // 退出分享：在途的分享生成一并作废，否则回包会把界面强切回分享结果页
                resetShareState()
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
            FloatingIntent.BackToShareTags -> {
                // 从分享生成中退回标签页：在途生成一并中断，素材与已选标签全保留，回来接着改接着发
                activeShareRequestId = null
                coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.SHARE)
                _uiState.update { it.copy(sharePhase = SharePhase.TAGS) }
            }
            is FloatingIntent.SelectTopic -> _uiState.update {
                it.copy(selectedTopicId = if (it.selectedTopicId == intent.topicId) null else intent.topicId)
            }
            is FloatingIntent.Settings -> settings.dispatch(intent)
            FloatingIntent.DismissError -> _uiState.update { it.copy(lastError = null, lastErrorKind = null) }
            FloatingIntent.ConsumeCaptureNotice -> _uiState.update { it.copy(pendingCaptureNotice = null) }
        }
    }

    /** 真正执行「放弃本轮」：清空候选与消息、取消在途解析与生成、回到初始屏 */
    private fun discardRoundNow() {
        stopReplyGeneration()
        cancelVisionParseJobs(clearPendingParse = true)
        recycleImages(emptyList(), _uiState.value.round.roundMessages)
        clearPendingRemoval()
        if (_uiState.value.screen == PanelScreen.SETTINGS) {
            screenBeforeSettings = PanelScreen.INITIAL
        }
        _uiState.update {
            it.copy(
                round = RoundState.Empty,
                confirmDiscardRoundId = null,
                screen = if (it.screen == PanelScreen.SETTINGS) PanelScreen.SETTINGS else PanelScreen.INITIAL,
                advisorNoteDraft = "",
                editingAdvisorNote = false,
                lastError = null,
                lastErrorKind = null
            )
        }
    }

    private fun returnToMessages(allowEmptyToMessages: Boolean) {
        if (_uiState.value.committingRound) return
        if (coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) {
            stopReplyGeneration()
        }
        _uiState.update { state ->
            when (state.round) {
                // 切回消息页只切屏：候选与选中原样留在 Results 里，用户浏览/编辑后还能回结果屏继续选。
                // 生成在途时上面已停掉并按预览回滚——此刻要么还是 Editing，要么已是上一代旧结果
                is RoundState.Results -> state.copy(
                    screen = PanelScreen.MESSAGES,
                    confirmDiscardRoundId = null,
                    advisorNoteDraft = "",
                    editingAdvisorNote = false,
                    lastError = null,
                    lastErrorKind = null
                )
                is RoundState.Editing -> state.copy(
                    screen = PanelScreen.MESSAGES,
                    confirmDiscardRoundId = null,
                    lastError = null,
                    lastErrorKind = null
                )
                RoundState.Empty -> if (allowEmptyToMessages) {
                    state.copy(
                        screen = PanelScreen.MESSAGES,
                        confirmDiscardRoundId = null,
                        lastError = null,
                        lastErrorKind = null
                    )
                } else {
                    state.copy(
                        screen = PanelScreen.INITIAL,
                        confirmDiscardRoundId = null,
                        lastError = null,
                        lastErrorKind = null
                    )
                }
            }
        }
    }

    /**
     * 往本轮追加一条消息——手打输入、截屏与相册图片共用这一条路。
     * 输入变了，在途的回复作废；消息落到消息屏上，与它来自哪一屏无关。
     * [mediaKey] 非空即带图消息，[mediaParseStatus] 标明其初始看图解析态。
     *
     * 带图消息落进**同一轮**时不打断「补充」编辑：上传按钮在编辑态常驻，用户可能边写备注边补图，
     * 图进来了草稿却没了是丢用户输入；编辑态下输入框被补充框顶替，切换前打的半句话同样不可见，
     * 一并原样保留。另立新轮（跨人物 / 空轮次）或纯手打文字仍照旧清空草稿并退出编辑。
     */
    private fun appendMessage(
        text: String,
        role: MessageRole,
        mediaKey: String?,
        mediaParseStatus: MediaParseStatus = MediaParseStatus.NONE
    ): CapturedMessage? {
        val person = _uiState.value.activePerson
        if (person == null) {
            // 没有当前人物就没人认领这条消息；带图的那张已落盘，同样立刻回收
            mediaKey?.let { recycleImages(emptyList(), listOf(capturedImage(it))) }
            _effects.tryEmit(FloatingEffect.ShowMessage(NO_ACTIVE_PERSON_NOTICE))
            return null
        }
        stopReplyGeneration()
        val state = _uiState.value
        if (state.sharePhase != SharePhase.IDLE ||
            coordinator.isBusy(ForegroundOperationCoordinator.OperationType.SHARE)
        ) {
            resetShareState()
        }
        val msg = CapturedMessage(
            id = "msg_${UUID.randomUUID().toString().take(8)}",
            role = role,
            text = text,
            mediaKey = mediaKey,
            mediaSummary = null,
            mediaParseStatus = mediaParseStatus
        )
        _uiState.update { state ->
            val nextRound = appendIntoRound(state.round, person.id, msg)
            val keepAdvisorNoteDraft = mediaKey != null && roundContextOf(nextRound) == roundContextOf(state.round)
            state.copy(
                round = nextRound,
                screen = PanelScreen.MESSAGES,
                inputDraft = if (keepAdvisorNoteDraft && state.editingAdvisorNote) state.inputDraft else "",
                advisorNoteDraft = if (keepAdvisorNoteDraft) state.advisorNoteDraft else "",
                editingAdvisorNote = if (keepAdvisorNoteDraft) state.editingAdvisorNote else false,
                lastError = null,
                lastErrorKind = null
            )
        }
        return msg
    }

    private fun roundContextOf(round: RoundState): RoundContext? = when (round) {
        RoundState.Empty -> null
        is RoundState.Editing -> round.context
        is RoundState.Results -> round.context
    }

    /**
     * 往轮次里追加一条消息：Editing 与 Results 都**就地追加**（Results 改 `capturedMessages`，
     * 候选与选中原样保留，指纹失配 ⇒ isStale 自动置真）；只有跨人物或空轮次才另立新轮。
     */
    private fun appendIntoRound(round: RoundState, personId: PersonId, msg: CapturedMessage): RoundState =
        when (round) {
            RoundState.Empty -> newEditingRound(personId, msg)
            is RoundState.Editing -> {
                if (ResolveContext.roundCanAccept(round.context, personId)) {
                    round.copy(messages = round.messages + msg)
                } else {
                    newEditingRound(personId, msg)
                }
            }
            is RoundState.Results -> {
                if (ResolveContext.roundCanAccept(round.context, personId)) {
                    round.copy(capturedMessages = round.capturedMessages + msg)
                } else {
                    newEditingRound(personId, msg)
                }
            }
        }

    private fun newEditingRound(personId: PersonId, msg: CapturedMessage): RoundState.Editing =
        RoundState.Editing(
            context = RoundContext(RoundId("rnd_${UUID.randomUUID().toString().take(8)}"), personId),
            messages = listOf(msg),
            advisorNote = ""
        )

    /**
     * 就地改轮次的消息列表：Editing 改 `messages`，Results 改 `capturedMessages` 且**保留候选与选中**
     * （指纹失配 ⇒ isStale 自动置真，浏览不修改则原样保持 not stale）。删光时轮次归 Empty。
     */
    private fun updateRoundMessages(transform: (List<CapturedMessage>) -> List<CapturedMessage>) {
        _uiState.update { state ->
            when (val r = state.round) {
                is RoundState.Editing -> {
                    val updated = transform(r.messages)
                    if (updated.isEmpty()) {
                        if (state.screen == PanelScreen.SETTINGS) {
                            screenBeforeSettings = PanelScreen.INITIAL
                        }
                        state.copy(
                            round = RoundState.Empty,
                            screen = if (state.screen == PanelScreen.SETTINGS) PanelScreen.SETTINGS else PanelScreen.INITIAL,
                            advisorNoteDraft = "",
                            editingAdvisorNote = false
                        )
                    } else {
                        state.copy(round = r.copy(messages = updated))
                    }
                }
                is RoundState.Results -> {
                    val updated = transform(r.capturedMessages)
                    if (updated.isEmpty()) {
                        if (state.screen == PanelScreen.SETTINGS) {
                            screenBeforeSettings = PanelScreen.INITIAL
                        }
                        state.copy(
                            round = RoundState.Empty,
                            screen = if (state.screen == PanelScreen.SETTINGS) PanelScreen.SETTINGS else PanelScreen.INITIAL,
                            advisorNoteDraft = "",
                            editingAdvisorNote = false
                        )
                    } else {
                        state.copy(round = r.copy(capturedMessages = updated))
                    }
                }
                RoundState.Empty -> state
            }
        }
    }

    private fun startVisionParse(message: CapturedMessage, mediaKeyOverride: String? = null) {
        val key = mediaKeyOverride ?: message.mediaKey ?: return
        val messageId = message.id
        val expectedPersonId = _uiState.value.activePerson?.id
        val token = ++visionParseSeq
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val selectedModel = ResolveContext.model(latestProviderSnapshot)
                val outcome = if (selectedModel == null) {
                    VisionParseOutcome.Failure(NO_PROVIDER_VISION_ERROR, ReplyFailureKind.ProviderMissing)
                } else {
                    visionParseSemaphore.withPermit {
                        parseVision(
                            VisionParseRequest(
                                mediaKey = key,
                                selectedModel = selectedModel,
                                personId = expectedPersonId
                            )
                        )
                    }
                }
                if (visionParseJobs[messageId]?.first != token) {
                    return@launch
                }
                visionParseJobs.remove(messageId)
                applyVisionParseOutcome(messageId, expectedPersonId, outcome)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (visionParseJobs[messageId]?.first != token) {
                    return@launch
                }
                visionParseJobs.remove(messageId)
                L.w("vision parse threw: messageId=$messageId error=${e::class.simpleName}")
                applyVisionParseOutcome(
                    messageId = messageId,
                    expectedPersonId = expectedPersonId,
                    outcome = VisionParseOutcome.Failure(e.message ?: VISION_PARSE_FAILED_FALLBACK)
                )
            }
        }
        visionParseJobs[messageId] = token to job
        job.start()
    }

    private fun applyVisionParseOutcome(
        messageId: String,
        expectedPersonId: PersonId?,
        outcome: VisionParseOutcome
    ) {
        var failureNotice: String? = null
        _uiState.update { state ->
            val activeId = state.activePerson?.id
            if (expectedPersonId != null && activeId != expectedPersonId) return@update state
            val currentMsg = state.round.roundMessages.firstOrNull { it.id == messageId }
                ?: return@update state
            if (!currentMsg.hasMedia || currentMsg.mediaParseStatus != MediaParseStatus.PARSING) {
                return@update state
            }
            when (outcome) {
                is VisionParseOutcome.Completed -> {
                    val summary = normalizeMediaSummary(outcome.text)
                    if (summary.isEmpty()) {
                        failureNotice = VISION_PARSE_EMPTY_ERROR
                        state.withUpdatedMediaMessage(messageId) { msg ->
                            msg.copy(
                                mediaParseStatus = MediaParseStatus.FAILED,
                                mediaParseError = VISION_PARSE_EMPTY_ERROR
                            )
                        }
                    } else {
                        state.withUpdatedMediaMessage(messageId) { msg ->
                            msg.copy(
                                mediaSummary = summary,
                                mediaParseStatus = MediaParseStatus.READY,
                                mediaParseError = null
                            )
                        }
                    }
                }
                is VisionParseOutcome.Failure -> {
                    val errorText = outcome.message.ifBlank { VISION_PARSE_FAILED_FALLBACK }
                    failureNotice = VISION_PARSE_FAILED_NOTICE_PREFIX + errorText
                    state.withUpdatedMediaMessage(messageId) { msg ->
                        msg.copy(
                            mediaParseStatus = MediaParseStatus.FAILED,
                            mediaParseError = errorText
                        )
                    }
                }
            }
        }
        failureNotice?.let { _effects.tryEmit(FloatingEffect.ShowMessage(it)) }
    }

    private fun FloatingUiState.withUpdatedMediaMessage(
        messageId: String,
        transform: (CapturedMessage) -> CapturedMessage
    ): FloatingUiState = when (val r = round) {
        is RoundState.Editing -> copy(round = r.copy(messages = r.messages.map { if (it.id == messageId) transform(it) else it }))
        is RoundState.Results -> copy(round = r.copy(capturedMessages = r.capturedMessages.map { if (it.id == messageId) transform(it) else it }))
        RoundState.Empty -> this
    }

    private fun cancelVisionParse(messageId: String) {
        visionParseJobs.remove(messageId)?.second?.cancel()
    }

    private fun cancelVisionParseJobs(clearPendingParse: Boolean) {
        val activeJobs = visionParseJobs.values.map { it.second }
        visionParseJobs.clear()
        activeJobs.forEach { it.cancel() }
        if (clearPendingParse) {
            _uiState.update { state ->
                when (val r = state.round) {
                    RoundState.Empty -> state
                    is RoundState.Editing -> state.copy(round = r.copy(messages = r.messages.clearParsingStatus()))
                    is RoundState.Results -> state.copy(round = r.copy(capturedMessages = r.capturedMessages.clearParsingStatus()))
                }
            }
        }
    }

    private fun List<CapturedMessage>.clearParsingStatus(): List<CapturedMessage> =
        map { msg ->
            if (msg.mediaParseStatus == MediaParseStatus.PARSING) {
                msg.copy(
                    mediaParseStatus = if (msg.mediaSummary.isNullOrBlank()) {
                        MediaParseStatus.NONE
                    } else {
                        MediaParseStatus.READY
                    }
                )
            } else {
                msg
            }
        }

    /**
     * 记下一条待撤销的删除，[REMOVAL_UNDO_WINDOW_MS] 后自动作废。
     * 只保留最近一条：连删两条时，前一条的撤销机会让给后一条，它的图也在此刻回收。
     */
    private fun scheduleRemovalExpiry(message: CapturedMessage, index: Int) {
        removalExpiryJob?.cancel()
        // 被顶掉的那条待撤销记录从此再也回不来：它的图若没人再用，现在就是回收时机
        _uiState.value.pendingMessageRemoval?.message?.let { superseded ->
            recycleImages(_uiState.value.round.roundMessages, listOf(superseded))
        }
        _uiState.update { it.copy(pendingMessageRemoval = PendingMessageRemoval(message, index)) }
        removalExpiryJob = scope.launch {
            delay(REMOVAL_UNDO_WINDOW_MS)
            // 只清自己这一条：取消与醒来之间若已换上更新的待撤销记录，不许把它一并抹掉
            // （那条记录的图已在它被顶掉时回收过，这里不能再回收一次）
            var expired = false
            _uiState.update { state ->
                if (state.pendingMessageRemoval?.message?.id == message.id) {
                    expired = true
                    state.copy(pendingMessageRemoval = null)
                } else state
            }
            if (expired) recycleImages(_uiState.value.round.roundMessages, listOf(message))
        }
    }

    /** 轮次被整体放弃或提交：那条待撤销的删除随之作废（图同样作废） */
    private fun clearPendingRemoval() {
        removalExpiryJob?.cancel()
        _uiState.value.pendingMessageRemoval?.let { pending ->
            _uiState.update { it.copy(pendingMessageRemoval = null) }
            recycleImages(_uiState.value.round.roundMessages, listOf(pending.message))
        }
    }

    /**
     * 孤儿候选筛选：[candidates] 里每一张图，若 [stillReferenced] 中没有任何一条消息还在用，
     * 就纳入待回收列表交给媒体库删掉。
     * 媒体库内部还会再查一遍 Room 引用（已归档入库的图不会被误删），这里只筛出「本轮不再需要」的候选。
     */
    private fun collectUnreferencedMediaKeys(
        stillReferenced: List<CapturedMessage>,
        candidates: List<CapturedMessage>
    ): List<String> {
        val referenced = stillReferenced.flatMapTo(mutableSetOf()) { listOfNotNull(it.mediaKey) }
        return candidates.mapNotNull { it.mediaKey }.filter { it.isNotBlank() && it !in referenced }.distinct()
    }

    private fun recycleImages(stillReferenced: List<CapturedMessage>, candidates: List<CapturedMessage>) {
        val orphans = collectUnreferencedMediaKeys(stillReferenced, candidates)
        if (orphans.isEmpty()) return
        backgroundScope.launch {
            discardOrphansNonCancellable(orphans)
        }
    }

    private fun launchReplyGeneration() {
        val state = _uiState.value
        if (state.committingRound || state.capturingScreenshot || state.pickingImage) return
        if (state.hasParsingMedia) {
            _effects.tryEmit(FloatingEffect.ShowMessage(MEDIA_PARSING_BLOCK_REPLY_NOTICE))
            return
        }
        val selectedModel = ResolveContext.model(latestProviderSnapshot)
        if (selectedModel == null) {
            _uiState.update {
                it.copy(
                    lastError = "请先在首页配置并启用模型供应商",
                    lastErrorKind = ReplyFailureKind.ProviderMissing
                )
            }
            return
        }
        val (context, messages, advisorNote) = when (val r = state.round) {
            is RoundState.Editing -> Triple(r.context, r.messages, r.advisorNote)
            is RoundState.Results -> Triple(r.context, r.capturedMessages, r.advisorNote)
            RoundState.Empty -> {
                _uiState.update { it.copy(lastError = "请先添加对话消息", lastErrorKind = null) }
                return
            }
        }
        if (messages.isEmpty()) {
            _uiState.update { it.copy(lastError = "请先添加对话消息", lastErrorKind = null) }
            return
        }
        val hasEmptyFailedMedia = messages.any { msg ->
            msg.hasMedia &&
                msg.mediaParseStatus == MediaParseStatus.FAILED &&
                msg.mediaSummary.isNullOrBlank() &&
                msg.text.isBlank()
        }
        if (hasEmptyFailedMedia) {
            _effects.tryEmit(FloatingEffect.ShowMessage(MEDIA_FAILED_EMPTY_BLOCK_REPLY_NOTICE))
            return
        }
        // 与 commitNextRound / share 同一语义：REPLY 在途时拒绝并发重入。
        // 双击生成的第二次触发在这里直接返回：若放行，它会用新 generationId 覆盖在途请求的
        // activeReplyRequestId，又在抢不到租约时把它清空，令在途回包被静默作废、进度条永久卡死。
        if (coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) return

        // 轮次一旦进入生成，消息列表的索引就不再对应可编辑的列表：撤销条随之作废
        clearPendingRemoval()

        val requestId = "gen_${UUID.randomUUID()}"
        val generationId = GenerationId(requestId)
        // 租约前登记：body 的准入检查依赖它识别「自己这代」。上方守卫已保证登记时无并发 REPLY，
        // 拿不到租约（仅剩 SHARE 占用互斥槽）时才会在下方清掉自己这条登记，不动任何在途任务
        activeReplyRequestId = generationId
        val lease = coordinator.start(
            type = ForegroundOperationCoordinator.OperationType.REPLY,
            requestId = requestId
        ) { lease ->
            try {
                val shouldProceed = withContext(Dispatchers.Main.immediate) {
                    if (!coordinator.isCurrent(lease) ||
                        activeReplyRequestId != generationId ||
                        _uiState.value.activePerson?.id != context.personId
                    ) {
                        L.w(
                            "reply dropped before start: gen=$generationId " +
                                "leaseStale=${!coordinator.isCurrent(lease)} " +
                                "personChanged=${_uiState.value.activePerson?.id != context.personId}"
                        )
                        false
                    } else {
                        val current = _uiState.value
                        // 预览轮次要在切屏**之前**立起来：它记的 originalScreen 是「停止/失败后回哪儿」，
                        // 等首字到达再记，那时屏已经是 RESULTS，停止就回不到消息页了。
                        // 从设置页发起时屏本身不动，记的是「关设置本该回的那一屏」
                        replyPreview = ReplyPreview(
                            id = generationId,
                            originalRound = current.round,
                            originalScreen = if (current.screen == PanelScreen.SETTINGS) screenBeforeSettings else current.screen
                        )
                        // 生成一开始就切到结果屏：用户不该死停在消息页干等，流式首字直接落在结果屏上。
                        // 停在设置页时不打断——记下「关设置回结果屏」，与 publishReplyResults 同一口径
                        if (current.screen == PanelScreen.SETTINGS) {
                            screenBeforeSettings = PanelScreen.RESULTS
                        }
                        _uiState.update { state ->
                            state.copy(
                                screen = if (state.screen == PanelScreen.SETTINGS) PanelScreen.SETTINGS else PanelScreen.RESULTS,
                                replyProgress = ReplyGenerationProgress(
                                    receivedCount = 0,
                                    totalCount = PromptComposer.REPLY_CANDIDATE_COUNT
                                ),
                                streamingCandidate = null,
                                lastError = null,
                                lastErrorKind = null
                            )
                        }
                        true
                    }
                }
                if (!shouldProceed) return@start

                val detail = knowledge.getDetail(context.personId)
                val selfProfile = profileRepository.getProfile().toPromptSummary()
                val partnerProfile = detail?.let { promptComposer.formatPartnerProfile(it) }.orEmpty()
                val recentContext = detail?.let { promptComposer.formatRecentContext(it) }.orEmpty()
                val historyLines = knowledge.getRecentHistoryLines(context.personId, maxRounds = AppConfig.HISTORY_MAX_ROUNDS)
                val intentionText = state.settings.persistentIntention.effectiveText

                val request = GenerationRequest(
                    id = generationId,
                    round = context,
                    selectedModel = selectedModel,
                    kind = UsageKind.REPLY,
                    messages = messages,
                    chatStyle = settingsStore.chatStyle,
                    advisorNote = advisorNote,
                    persistentIntention = intentionText,
                    selfProfileSummary = selfProfile,
                    partnerProfileSummary = partnerProfile,
                    recentContextSummary = recentContext,
                    historyLines = historyLines,
                    supplementLines = detail?.let { promptComposer.formatSupplementLines(it) }.orEmpty()
                )

                val streamed = mutableListOf<ReplyCandidate>()
                val outcome = generateReply(
                    request,
                    onPartialCandidate = { partial ->
                        withContext(Dispatchers.Main.immediate) {
                            // 与候选回调同一道复核：租约已被顶掉或人物已换，半截文字不许再画到屏上
                            if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != context.personId) {
                                return@withContext
                            }
                            // 预览轮次在准入时就立好了（originalScreen 记的是切屏前的屏），这里只吐字
                            _uiState.update {
                                it.copy(streamingCandidate = StreamingCandidate(
                                    index = partial.index,
                                    key = partial.key,
                                    tone = partial.tag,
                                    text = partial.text
                                ))
                            }
                        }
                    },
                    onCandidate = { candidate ->
                        withContext(Dispatchers.Main.immediate) {
                            if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != context.personId) {
                                return@withContext
                            }
                            val existingIdx = streamed.indexOfFirst { it.id == candidate.id }
                            if (existingIdx >= 0) {
                                streamed[existingIdx] = candidate
                            } else {
                                streamed.add(candidate)
                            }
                            _uiState.update {
                                it.copy(
                                    replyProgress = ReplyGenerationProgress(
                                        receivedCount = streamed.size,
                                        totalCount = maxOf(PromptComposer.REPLY_CANDIDATE_COUNT, streamed.size)
                                    ),
                                    // 这一条闭合进候选了：同 key 的流式字随之让位给正式卡
                                    streamingCandidate = it.streamingCandidate?.takeIf { it.key != candidate.key }
                                )
                            }
                            publishReplyResults(request, streamed.toList())
                        }
                    }
                )
                withContext(Dispatchers.Main.immediate) {
                    if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != context.personId) {
                        L.w(
                            "reply outcome dropped: gen=$generationId " +
                                "leaseStale=${!coordinator.isCurrent(lease)} " +
                                "personChanged=${_uiState.value.activePerson?.id != context.personId}"
                        )
                        return@withContext
                    }
                    when (outcome) {
                        is GenerationOutcome.Completed -> {
                            publishReplyResults(request, outcome.result.candidates)
                            replyPreview = null
                            if (activeReplyRequestId == request.id) {
                                activeReplyRequestId = null
                                _uiState.update { it.copy(replyProgress = null, streamingCandidate = null) }
                            }
                        }
                        is GenerationOutcome.Failure -> {
                            clearReplyPreview(request.id)
                            if (activeReplyRequestId == request.id) {
                                activeReplyRequestId = null
                            }
                            _uiState.update {
                                it.copy(
                                    replyProgress = if (activeReplyRequestId == null) null else it.replyProgress,
                                    streamingCandidate = if (activeReplyRequestId == null) null else it.streamingCandidate,
                                    lastError = outcome.message,
                                    lastErrorKind = outcome.kind
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main.immediate) {
                    if (coordinator.isCurrent(lease) && _uiState.value.activePerson?.id == context.personId) {
                        clearReplyPreview(generationId)
                        if (activeReplyRequestId == generationId) {
                            activeReplyRequestId = null
                        }
                        val failure = ProviderFailure.fromThrowable(e)
                        _uiState.update {
                            it.copy(
                                replyProgress = if (activeReplyRequestId == null) null else it.replyProgress,
                                streamingCandidate = if (activeReplyRequestId == null) null else it.streamingCandidate,
                                lastError = failure.message,
                                lastErrorKind = failure.kind
                            )
                        }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    clearReplyPreview(generationId)
                    if (activeReplyRequestId == generationId) {
                        activeReplyRequestId = null
                        _uiState.update { it.copy(replyProgress = null, streamingCandidate = null) }
                    }
                }
            }
        }
        // 没抢到租约（互斥槽被 SHARE 占用）：清掉自己刚登记的 ID，绝不动任何在途请求
        if (lease == null && activeReplyRequestId == generationId) {
            activeReplyRequestId = null
        }
    }

    private fun publishReplyResults(
        request: GenerationRequest,
        candidates: List<ReplyCandidate>
    ) {
        if (_uiState.value.screen == PanelScreen.SETTINGS) screenBeforeSettings = PanelScreen.RESULTS
        _uiState.update { state ->
            val current = state.round.previewFor(request.id)
            val latestMessages = when (val r = state.round) {
                is RoundState.Editing -> if (r.context == request.round) r.messages else request.messages
                is RoundState.Results -> if (r.context == request.round) r.capturedMessages else request.messages
                RoundState.Empty -> request.messages
            }
            val latestAdvisorNote = when (val r = state.round) {
                is RoundState.Editing -> if (r.context == request.round) r.advisorNote else request.advisorNote
                is RoundState.Results -> if (r.context == request.round) r.advisorNote else request.advisorNote
                RoundState.Empty -> request.advisorNote
            }
            val preservedSelectedId = current?.selectedId?.takeIf { sel -> candidates.any { it.id == sel } }
            val generatedMessageIds = request.messages.map { it.id }.toSet()
            val fingerprint = roundFingerprint(latestMessages, latestAdvisorNote)
            state.copy(
                round = current?.copy(
                    capturedMessages = latestMessages,
                    candidates = candidates,
                    selectedId = preservedSelectedId,
                    advisorNote = latestAdvisorNote,
                    generatedMessageIds = generatedMessageIds,
                    generatedFingerprint = fingerprint
                ) ?: RoundState.Results(
                    context = request.round,
                    capturedMessages = latestMessages,
                    candidates = candidates,
                    selectedId = preservedSelectedId,
                    advisorNote = latestAdvisorNote,
                    generatedMessageIds = generatedMessageIds,
                    generatedFingerprint = fingerprint
                ),
                screen = if (state.screen == PanelScreen.SETTINGS) state.screen else PanelScreen.RESULTS,
                lastError = null,
                lastErrorKind = null
            )
        }
    }

    private fun RoundState.previewFor(id: GenerationId): RoundState.Results? =
        (this as? RoundState.Results)?.takeIf { it.candidates.firstOrNull()?.generationId == id }

    private fun stopReplyGeneration() {
        coordinator.stopCurrent(ForegroundOperationCoordinator.OperationType.REPLY)
        replyPreview?.let { clearReplyPreview(it.id) }
        activeReplyRequestId = null
        _uiState.update { it.copy(replyProgress = null, streamingCandidate = null) }
    }

    /**
     * 作废一代回复的预览：把它对界面的两处改动分别还原。
     * - **屏**：这一代在准入时把屏切到了 RESULTS，所以只要屏还停在 RESULTS 就送回 [ReplyPreview.originalScreen]；
     * - **轮次**：只有当前结果轮次确实是这一代立起来的才回滚到 [ReplyPreview.originalRound]。
     *   流式吐字期间轮次还是原来的 Editing（没换过，无需回滚），「换一批」时屏上是上一代的旧结果
     *   （不是本代的，要原样保留）——两种情况都只还屏、不动轮次。
     */
    private fun clearReplyPreview(id: GenerationId) {
        val preview = replyPreview?.takeIf { it.id == id } ?: return
        replyPreview = null
        if (_uiState.value.screen == PanelScreen.SETTINGS && screenBeforeSettings == PanelScreen.RESULTS) {
            screenBeforeSettings = preview.originalScreen
        }
        _uiState.update { state ->
            val ownResults = state.round.previewFor(id) != null
            state.copy(
                round = if (ownResults) preview.originalRound else state.round,
                screen = if (state.screen == PanelScreen.RESULTS) preview.originalScreen else state.screen
            )
        }
    }

    private fun launchShareGeneration() {
        val state = _uiState.value
        val selectedModel = ResolveContext.model(latestProviderSnapshot)
        if (selectedModel == null) {
            _uiState.update {
                it.copy(
                    lastError = "请先在首页配置并启用模型供应商",
                    lastErrorKind = ReplyFailureKind.ProviderMissing
                )
            }
            return
        }
        val personId = state.activePerson?.id
        if (activeReplyRequestId != null && coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) {
            stopReplyGeneration()
        }
        val requestId = "share_${UUID.randomUUID()}"
        val generationId = GenerationId(requestId)
        activeShareRequestId = generationId
        val lease = coordinator.start(
            type = ForegroundOperationCoordinator.OperationType.SHARE,
            requestId = requestId
        ) { lease ->
            try {
                val shouldProceed = withContext(Dispatchers.Main.immediate) {
                    if (!coordinator.isCurrent(lease) ||
                        activeShareRequestId != generationId ||
                        _uiState.value.activePerson?.id != personId
                    ) {
                        false
                    } else {
                        // 仅在成功拿到 SHARE 租约后再切结果面板，杜绝拿到空租约却切入 RESULTS 态
                        _uiState.update {
                            it.copy(
                                sharePhase = SharePhase.RESULTS,
                                lastError = null,
                                lastErrorKind = null
                            )
                        }
                        true
                    }
                }
                if (!shouldProceed) return@start

                val detail = personId?.let { knowledge.getDetail(it) }
                val request = ShareGenerationRequest(
                    id = generationId,
                    personId = personId,
                    selectedModel = selectedModel,
                    material = state.shareMaterial,
                    shareTypes = state.selectedShareTypes.toList(),
                    shareStyles = state.selectedShareStyles.toList(),
                    shareGoals = state.selectedShareGoals.toList(),
                    selfProfileSummary = profileRepository.getProfile().toPromptSummary(),
                    partnerProfileSummary = detail?.let { promptComposer.formatPartnerProfile(it) }.orEmpty(),
                    recentContextSummary = detail?.let { promptComposer.formatRecentContext(it) }.orEmpty(),
                    historyLines = personId?.let { knowledge.getRecentHistoryLines(it, maxRounds = AppConfig.HISTORY_MAX_ROUNDS) }.orEmpty(),
                    supplementLines = detail?.let { promptComposer.formatSupplementLines(it) }.orEmpty()
                )
                val outcome = generateShare(request)
                // 与回复生成同一道复核：租约有效之外，人物也必须还是发起时的那一个
                if (!coordinator.isCurrent(lease) || _uiState.value.activePerson?.id != personId) {
                    L.w(
                        "share outcome dropped: gen=$generationId " +
                            "leaseStale=${!coordinator.isCurrent(lease)} " +
                            "personChanged=${_uiState.value.activePerson?.id != personId}"
                    )
                    return@start
                }

                when (outcome) {
                    is ShareGenerationOutcome.Completed -> {
                        _uiState.update { cur ->
                            if (cur.activePerson?.id != personId) return@update cur
                            cur.copy(
                                shareResults = outcome.result.results,
                                sharePhase = SharePhase.RESULTS,
                                lastError = null,
                                lastErrorKind = null
                            )
                        }
                    }
                    is ShareGenerationOutcome.Failure -> {
                        // 结果面板上没有可改的标签：失败时送回标签页，让用户改素材重发
                        _uiState.update {
                            it.copy(
                                sharePhase = SharePhase.TAGS,
                                lastError = outcome.message,
                                lastErrorKind = outcome.kind
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (coordinator.isCurrent(lease) && _uiState.value.activePerson?.id == personId) {
                    val failure = ProviderFailure.fromThrowable(e)
                    _uiState.update {
                        it.copy(
                            sharePhase = SharePhase.TAGS,
                            lastError = failure.message,
                            lastErrorKind = failure.kind
                        )
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (activeShareRequestId == generationId) {
                        activeShareRequestId = null
                    }
                }
            }
        }
        if (lease == null) {
            if (activeShareRequestId == generationId) {
                activeShareRequestId = null
            }
            _uiState.update {
                it.copy(
                    lastError = SHARE_BUSY_NOTICE,
                    lastErrorKind = null
                )
            }
        }
    }

    private fun commitNextRound() {
        val stateSnapshot = _uiState.value
        if (stateSnapshot.committingRound) return
        if (coordinator.isBusy(ForegroundOperationCoordinator.OperationType.REPLY)) return
        if (stateSnapshot.hasParsingMedia) {
            _effects.tryEmit(FloatingEffect.ShowMessage(MEDIA_PARSING_BLOCK_REPLY_NOTICE))
            return
        }
        val r = stateSnapshot.round as? RoundState.Results ?: return
        if (r.isStale) return
        // 没显式选中时默认记入第 1 条：下一轮不该因为没有点选就什么都没落库
        val selected = r.effectiveSelectedId ?: return
        cancelVisionParseJobs(clearPendingParse = false)
        clearPendingRemoval()
        _uiState.update { it.copy(committingRound = true, lastError = null, lastErrorKind = null) }
        scope.launch {
            try {
                when (val res = knowledge.commitRoundAndArchive(r.context, r.capturedMessages, listOf(selected))) {
                    CommitResult.Success -> {
                        if (_uiState.value.activePerson?.id == r.context.personId) {
                            _effects.tryEmit(FloatingEffect.RoundArchived)
                        }
                        _uiState.update { state ->
                            val current = state.round as? RoundState.Results
                            if (current?.context != r.context || state.activePerson?.id != r.context.personId) {
                                return@update state.copy(committingRound = false)
                            }
                            if (state.screen == PanelScreen.SETTINGS) {
                                screenBeforeSettings = PanelScreen.INITIAL
                            }
                            state.copy(
                                round = RoundState.Empty,
                                screen = if (state.screen == PanelScreen.SETTINGS) PanelScreen.SETTINGS else PanelScreen.INITIAL,
                                pendingMessageRemoval = null,
                                advisorNoteDraft = "",
                                editingAdvisorNote = false,
                                committingRound = false,
                                lastError = null,
                                lastErrorKind = null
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
                    is CommitResult.Failure -> {
                        _uiState.update { state ->
                            val current = state.round as? RoundState.Results
                            if (current?.context == r.context) {
                                state.copy(
                                    committingRound = false,
                                    lastError = res.message,
                                    lastErrorKind = ReplyFailureKind.Storage
                                )
                            } else {
                                state.copy(committingRound = false)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    val current = state.round as? RoundState.Results
                    if (current?.context == r.context) {
                        val failure = ProviderFailure.fromThrowable(e)
                        state.copy(
                            committingRound = false,
                            lastError = failure.message,
                            lastErrorKind = failure.kind
                        )
                    } else {
                        state.copy(committingRound = false)
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    _uiState.update { if (it.committingRound) it.copy(committingRound = false) else it }
                }
            }
        }
    }

    private fun normalizeMediaSummary(raw: String): String {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
        return if (normalized.length > IMAGE_SUMMARY_MAX_LENGTH) {
            normalized.take(IMAGE_SUMMARY_MAX_LENGTH)
        } else {
            normalized
        }
    }

    private fun toggleSet(source: Set<String>, item: String): Set<String> =
        if (item in source) source - item else source + item

    companion object {
        internal const val IMAGE_SUMMARY_MAX_LENGTH = 2000
        internal const val CAPTURE_BLOCKED_NOTICE = "正在保存本轮对话，请稍后再试"
        internal const val CAPTURE_PERSON_CHANGED_NOTICE = "当前人物已切换，本次截屏未导入"
        internal const val UPLOAD_PERSON_CHANGED_NOTICE = "当前人物已切换，本次选图未导入"
        internal const val NO_ACTIVE_PERSON_NOTICE = "请先在知识库中创建或选择人物"
        internal const val MEDIA_PARSING_BLOCK_REPLY_NOTICE = "图片正在解析中，请稍候完成后再生成"
        internal const val MEDIA_FAILED_EMPTY_BLOCK_REPLY_NOTICE = "有图片解析失败且未补充文字，请重试解析、删除该图或手动补字后再生成"
        internal const val NO_PROVIDER_VISION_ERROR = "请先在首页配置并启用模型供应商"
        internal const val VISION_PARSE_EMPTY_ERROR = "未识别出有效聊天文字，请重试或手动补字"
        internal const val VISION_PARSE_CANCELLED_ERROR = "已取消图片解析，可重试、删除该图或手动补字"
        internal const val VISION_PARSE_FAILED_FALLBACK = "图片解析失败，请重试"
        internal const val VISION_PARSE_FAILED_NOTICE_PREFIX = "图片解析失败："
        internal const val SHARE_BUSY_NOTICE = "上一轮操作仍在收尾，请稍后再试"
        /** 横滑删掉一条消息后，「撤销」条停留的时长 */
        internal const val REMOVAL_UNDO_WINDOW_MS = 4_000L
    }
}

/**
 * 悬浮窗顶部花费统计行的聚合：逐条账本 → [FloatingUsageStat]，**纯函数**（时刻与时区都是入参）。
 *
 * 账本真源是 `UsageRepository.entries(UsageFilter.ALL)`。这一层只做「读数」与「念法」，一个数都不猜：
 *
 * - **今日**：时间落在 `[今日零点, 明日零点)` 的可计费金额之和；一条都没有念「—」；
 * - **本次**：最近一条**前台**生成（回复 / 有事分享）的金额；未计费或没有记录念「—」
 *   ——后台记忆抽取不算「本次」，用户点完「生成」花的那笔才是；
 * - **首字**：最近一条带 `firstTokenMillis` 的记录；没有就不画这一格；
 * - **累计**：前台生成（回复 + 有事分享）次数，与 `UsageFilter.REPLY` 同一把尺；
 * - **已统计**：全部可计费记录之和，与顶栏金额同源。
 *
 * 念法分三岔：未知 →「—」；有记录但不足一分 →「不足 ¥0.01」；足一分 → 三位小数。
 * **没有「念成 0」这条路**（未知 ≠ 免费）。
 */
internal object UsageStatAggregator {

    /** 一分 = 0.01 元：低于这一档两位小数会念成 0.00，所以另走「不足一分」 */
    private const val CENT_YUAN = 0.01
    private const val MICROS_PER_YUAN = 1_000_000.0

    const val COST_UNKNOWN = "—"
    const val COST_BELOW_CENT = "不足 ¥0.01"

    fun aggregate(entries: List<UsageEntry>, nowMillis: Long, zone: ZoneId): FloatingUsageStat {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        var todayMicros = 0L
        var todayMeasured = false
        var totalMicros = 0L
        var totalMeasured = false
        var generateCount = 0
        // 「最近一条」：按时间取最新；同一时刻取后遍历到的那条。
        // 比较时先取快照到局部 val：被 lambda 捕获的 var 不能 smart cast，而且读的应是「赋值前」的旧值
        var latestForeground: UsageEntry? = null
        var latestFirstToken: UsageEntry? = null

        entries.forEach { entry ->
            val micros = entry.amountMicros
            if (micros != null) {
                totalMicros += micros
                totalMeasured = true
                if (entry.epochMillis >= dayStart && entry.epochMillis < dayEnd) {
                    todayMicros += micros
                    todayMeasured = true
                }
            }
            if (entry.kind == UsageKind.REPLY || entry.kind == UsageKind.SHARE) {
                generateCount++
                val current = latestForeground
                if (current == null || entry.epochMillis >= current.epochMillis) {
                    latestForeground = entry
                }
            }
            val firstToken = entry.firstTokenMillis
            if (firstToken != null) {
                val current = latestFirstToken
                if (current == null || entry.epochMillis >= current.epochMillis) {
                    latestFirstToken = entry
                }
            }
        }

        return FloatingUsageStat(
            todayCost = readout(todayMicros, todayMeasured),
            lastCost = latestForeground?.amountMicros?.let(::formatYuan) ?: COST_UNKNOWN,
            firstTokenSeconds = latestFirstToken?.firstTokenMillis?.takeIf { it > 0 }?.let { "%.1fs".format(it / 1000.0) },
            generateCount = generateCount,
            totalCost = readout(totalMicros, totalMeasured)
        )
    }

    /** 「今日」与「已统计」共用：无一条可计价记录念「—」，有但不足一分念「不足 ¥0.01」 */
    private fun readout(micros: Long, measured: Boolean): String = when {
        !measured || micros <= 0L -> COST_UNKNOWN
        micros < CENT_YUAN * MICROS_PER_YUAN -> COST_BELOW_CENT
        else -> formatYuan(micros)
    }

    /** 面板口径：三位小数、锁 `Locale.US`（小数点恒为 `.`） */
    private fun formatYuan(micros: Long): String =
        String.format(Locale.US, "¥%.3f", micros / MICROS_PER_YUAN)
}
