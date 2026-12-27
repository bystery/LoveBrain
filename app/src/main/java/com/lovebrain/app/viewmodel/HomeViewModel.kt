package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.domain.usecase.SelectChatStyleUseCase
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.home.CaptureConfirmSheetMode
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeSheetMode
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.InspirationTab
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.UsageFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 首页及 6 个二级详情页 ViewModel（零 Context/Service/Data 具体类依赖）。
 */
class HomeViewModel(
    private val knowledge: KnowledgeRepository,
    private val personContext: PersonContextRepository,
    private val providers: ProviderRepository,
    private val capture: CaptureRepository,
    private val inspiration: InspirationRepository,
    private val usage: UsageRepository,
    private val themeRepository: ThemeRepository,
    private val chatStyleRepository: ChatStyleRepository,
    private val selectTheme: SelectThemeUseCase,
    private val selectChatStyle: SelectChatStyleUseCase,
    private val assistantService: AssistantServicePort,
    private val captureRuntime: CaptureRuntimePort
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(
            themeId = themeRepository.selectedTheme.value,
            chatStyle = chatStyleRepository.chatStyle.value
        )
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<HomeEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<HomeEffect> = _effects.asSharedFlow()

    private var usageEntriesJob: Job? = null
    /**
     * 每个模型各自的在途探测：value 是该模型最新一发探测的请求序号，完成时用它复核回写资格。
     * Why 按模型分开：表单上有几个模型就能同时测几个，各自的结果各回各家；单值门闩会让先点的那颗
     * 永远等不到结果（后点的把它顶掉），而它的 HTTP 还在白跑。
     */
    private val verifications = mutableMapOf<ModelId, PendingVerification>()
    private var verificationSeq = 0L
    /**
     * 本次 Checking 被用户取消：收集器按掉这次在途启动冒出的窗口。只活到服务回到 STOPPED 为止，
     * 之后从任何入口（悬浮球、通知等）再起来的窗口照常放行，不是常驻拦截。
     */
    private var assistantStartRevoked = false
    private var personNavigationRequestId = 0L

    /**
     * 悬浮窗权限「去系统设置开启」确认的同步门闩（lease）：
     * 非 null = 本授权回合已拉起过系统设置，连续确认只认第一发；null = 允许新一轮发一次 effect。
     * Why 同步：判定与置位必须在 dispatch 里一次完成，放进协程会让连点在调度前一起穿过检查。
     */
    private var overlaySettingsLease: Long? = null
    private var overlayAuthRound = 0L

    /** 回合终态统一收口：关 Sheet / 重开 Sheet / 从设置返回（同意或未同意）都走到这里放行下一轮。 */
    private fun resetOverlayConfirmation() {
        overlaySettingsLease = null
    }

    init {
        observeCoreStreams()
        observeUsageEntries(UsageFilter.ALL)
    }

    private fun observeCoreStreams() {
        viewModelScope.launch {
            combine(knowledge.observeSnapshot(), personContext.selectedPerson) { snap, recentId ->
                val resolved = ResolveContext.person(snap, recentId)
                snap to resolved?.id
            }.collect { (snap, resolvedId) ->
                _uiState.update { it.copy(knowledge = snap, personId = resolvedId) }
            }
        }
        viewModelScope.launch {
            providers.configurations.collect { snap ->
                _uiState.update { it.copy(providers = snap) }
            }
        }
        viewModelScope.launch {
            combine(
                capture.settings,
                assistantService.permissions,
                assistantService.windowState
            ) { settings, perms, _ ->
                CaptureUiState(
                    settings = settings,
                    permissions = perms,
                    diagnostics = captureRuntime.diagnostics(),
                    supportsScreenshotCapture = captureRuntime.supportsScreenshotCapture()
                )
            }.collect { captureUi ->
                val before = _uiState.value
                val overlayResolved = captureUi.permissions.overlayGranted &&
                    before.activeSheet == HomeSheetMode.OverlayPermission &&
                    before.assistant == AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION)
                val captureEnabledResolved =
                    before.activeSheet == HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.ENABLE) &&
                        captureUi.effectiveEnabled
                // 授权后返回本页：引导弹层自动收起，临时态复位回空闲；
                // 若截屏采集已真正生效，同样收起原地确认弹层，状态与真实权限一致。
                _uiState.update { state ->
                    val nextSheet = when {
                        overlayResolved -> HomeSheetMode.None
                        captureEnabledResolved -> HomeSheetMode.None
                        else -> state.activeSheet
                    }
                    state.copy(
                        capture = captureUi,
                        activeSheet = nextSheet,
                        assistant = if (overlayResolved) AssistantState.Idle else state.assistant
                    )
                }
                if (overlayResolved) {
                    // 授权成功是明确的回合终态：放行下一轮（普通权限流发射不在此复位）
                    resetOverlayConfirmation()
                }
            }
        }
        viewModelScope.launch {
            assistantService.windowState.collect { winState ->
                if (assistantStartRevoked) {
                    if (winState == AssistantWindowState.STOPPED) {
                        // 这轮取消的终态：被取消的那次启动已彻底落幕，解除拦截
                        assistantStartRevoked = false
                    } else {
                        assistantService.stop()
                    }
                    return@collect
                }
                _uiState.update { state ->
                    if (winState != AssistantWindowState.STOPPED) {
                        state.copy(assistant = AssistantState.Running)
                    } else if (state.assistant == AssistantState.Running) {
                        state.copy(assistant = AssistantState.Idle)
                    } else {
                        state
                    }
                }
            }
        }
        viewModelScope.launch {
            inspiration.state.collect { insp ->
                _uiState.update { it.copy(inspiration = insp) }
            }
        }
        viewModelScope.launch {
            usage.usage.collect { summary ->
                _uiState.update { it.copy(usage = summary) }
            }
        }
        viewModelScope.launch {
            usage.weeklySummary().collect { weekly ->
                _uiState.update { it.copy(weekly = weekly) }
            }
        }
        viewModelScope.launch {
            themeRepository.selectedTheme.collect { theme ->
                _uiState.update { it.copy(themeId = theme) }
            }
        }
        viewModelScope.launch {
            chatStyleRepository.chatStyle.collect { style ->
                _uiState.update { it.copy(chatStyle = style) }
            }
        }
    }

    private fun observeUsageEntries(filter: UsageFilter) {
        usageEntriesJob?.cancel()
        usageEntriesJob = viewModelScope.launch {
            usage.entries(filter).collect { list ->
                _uiState.update { it.copy(usageFilter = filter, usageEntries = list) }
            }
        }
    }

    fun dispatch(intent: HomeIntent) {
        when (intent) {
            is HomeIntent.Open -> {
                personNavigationRequestId++
                _uiState.update { it.copy(page = intent.page) }
            }
            HomeIntent.Back -> {
                personNavigationRequestId++
                _uiState.update { it.copy(page = HomePage.OVERVIEW) }
                closeProviderEditor()
            }
            HomeIntent.ToggleAssistant -> toggleAssistant()
            HomeIntent.RefreshPermissions -> {
                // onResume：从系统设置返回。无论用户同意与否，本授权回合到此结束——放行下一次合法重试。
                // 这里复位的是「已发过设置 effect」的同步门闩，不是把普通 refresh 当成任意时刻可异步解除的开关。
                resetOverlayConfirmation()
                assistantService.refreshPermissions()
                reconcileCaptureAfterPermissionRefresh()
            }
            HomeIntent.RequestAccessibilityPermission ->
                _effects.tryEmit(HomeEffect.RequestAccessibilityPermission)
            HomeIntent.DismissSheet -> {
                if (_uiState.value.activeSheet == HomeSheetMode.OverlayPermission) {
                    resetOverlayConfirmation()
                }
                _uiState.update { it.copy(activeSheet = HomeSheetMode.None) }
            }
            HomeIntent.OpenOverlaySettings -> {
                // 判闩与置位同步完成：接连点确认只有第一发能穿过，避免重复拉起系统设置页。
                if (_uiState.value.activeSheet == HomeSheetMode.OverlayPermission && overlaySettingsLease == null) {
                    overlaySettingsLease = ++overlayAuthRound
                    _effects.tryEmit(HomeEffect.RequestOverlayPermission)
                }
            }
            is HomeIntent.EditProvider -> openProviderEditor(intent.id)
            is HomeIntent.UpdateProviderDraft -> _uiState.update { state ->
                val editor = state.providerEditor as? ProviderEditorState.Editing ?: return@update state
                // 保存中不改草稿：落盘的就是用户点保存那一刻看到的那份，杜绝「保存完成后后改的字被吞」
                if (editor.saving) return@update state
                state.copy(
                    providerEditor = editor.copy(
                        draft = intent.draft,
                        apiKeyDraft = intent.apiKeyDraft ?: editor.apiKeyDraft,
                        error = null
                    )
                )
            }
            HomeIntent.SaveProvider -> saveProviderDraft()
            HomeIntent.CancelProviderEdit -> closeProviderEditor()
            is HomeIntent.ActivateProvider -> viewModelScope.launch {
                val res = providers.activate(intent.id)
                if (res is CommitResult.Failure) _effects.tryEmit(HomeEffect.ShowMessage(res.message))
            }
            is HomeIntent.DeleteProvider -> viewModelScope.launch {
                val res = providers.remove(intent.id)
                if (res is CommitResult.Failure) {
                    _effects.tryEmit(HomeEffect.ShowMessage(res.message))
                    return@launch
                }
                // 删的正是手上这张表单时必须关掉它，否则留着一张幽灵表单，再点保存会把已删供应商原样建回来
                val editingId = (_uiState.value.providerEditor as? ProviderEditorState.Editing)?.draft?.id
                if (editingId == intent.id) {
                    closeProviderEditor()
                }
            }
            is HomeIntent.VerifyDraftModel -> verifyDraftModel(intent.modelId)
            is HomeIntent.VerifyProviderModel -> verifyProviderModel(intent.providerId, intent.modelId)
            HomeIntent.OpenCaptureConfirm -> openCaptureConfirm()
            HomeIntent.ConfirmCaptureAction -> confirmCaptureAction()
            is HomeIntent.SelectPerson -> selectPerson(intent.id)
            HomeIntent.NavigateToKnowledgeList -> {
                personNavigationRequestId++
                _uiState.update { it.copy(page = HomePage.OVERVIEW) }
                _effects.tryEmit(HomeEffect.NavigateToKnowledgeList)
            }
            is HomeIntent.SelectTheme -> viewModelScope.launch {
                val res = selectTheme(intent.themeId)
                if (res is CommitResult.Failure) _effects.tryEmit(HomeEffect.ShowMessage(res.message))
            }
            is HomeIntent.SelectChatStyle -> viewModelScope.launch {
                val res = selectChatStyle(intent.style)
                if (res is CommitResult.Failure) _effects.tryEmit(HomeEffect.ShowMessage(res.message))
            }
            HomeIntent.NextInspiration -> viewModelScope.launch { inspiration.next() }
            is HomeIntent.SelectInspiration -> {
                // 选中后切回今日页查看详情或取消收藏
                viewModelScope.launch { inspiration.select(intent.id) }
                _uiState.update { it.copy(inspirationTab = InspirationTab.TODAY) }
            }
            is HomeIntent.ToggleInspirationFavorite -> viewModelScope.launch {
                val id = intent.id ?: _uiState.value.inspiration.currentId ?: return@launch
                inspiration.toggleFavorite(id)
            }
            is HomeIntent.SelectProviderTab -> _uiState.update { it.copy(providerTab = intent.tab) }
            is HomeIntent.SelectInspirationTab -> _uiState.update { it.copy(inspirationTab = intent.tab) }
            is HomeIntent.SelectWeekTab -> _uiState.update { it.copy(weekTab = intent.tab) }
            is HomeIntent.FilterUsage -> observeUsageEntries(intent.filter)
        }
    }

    private fun selectPerson(id: PersonId) {
        val requestId = ++personNavigationRequestId
        viewModelScope.launch {
            val result = personContext.remember(id)
            if (requestId != personNavigationRequestId) return@launch
            when (result) {
                CommitResult.Success -> {
                    _uiState.update { it.copy(page = HomePage.OVERVIEW) }
                    _effects.tryEmit(HomeEffect.NavigateToKnowledge(id))
                }
                is CommitResult.Failure -> _effects.tryEmit(HomeEffect.ShowMessage(result.message))
            }
        }
    }

    private fun toggleAssistant() {
        assistantService.refreshPermissions()
        val ui = _uiState.value
        // Checking 态再点 = 取消启动。旧实现此刻 windowState 仍是 STOPPED，会再走一次 start() 把在途流程重启。
        if (ui.assistant == AssistantState.Checking) {
            assistantStartRevoked = true
            assistantService.stop()
            resetOverlayConfirmation()
            _uiState.update { it.copy(assistant = AssistantState.Idle, activeSheet = HomeSheetMode.None) }
            return
        }
        val current = assistantService.windowState.value
        if (current != AssistantWindowState.STOPPED) {
            assistantService.stop()
            return
        }
        // 悬浮窗与无障碍彻底解耦：启动悬浮助手只检查悬浮窗权限，绝不因缺无障碍拦截。
        val perms = assistantService.permissions.value
        if (!perms.overlayGranted) {
            // 每次（重新）弹出权限引导都是新一轮授权，门闩必须复位，否则上一轮确认后会挡住后续重试
            resetOverlayConfirmation()
            _uiState.update {
                it.copy(
                    assistant = AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION),
                    activeSheet = HomeSheetMode.OverlayPermission
                )
            }
            return
        }
        assistantStartRevoked = false
        _uiState.update { it.copy(assistant = AssistantState.Checking, activeSheet = HomeSheetMode.None) }
        val started = assistantService.start()
        if (!started) {
            _uiState.update { it.copy(assistant = AssistantState.Blocked(AssistantBlocker.SERVICE_FAILURE)) }
            _effects.tryEmit(HomeEffect.ShowMessage("启动悬浮窗失败，请检查悬浮窗权限"))
        }
    }

    private fun refreshCaptureUiState(): CaptureUiState {
        val livePermissions = assistantService.permissions.value
        val liveDiagnostics = captureRuntime.diagnostics()
        val supportsCapture = captureRuntime.supportsScreenshotCapture()
        val liveCapture = _uiState.value.capture.copy(
            permissions = livePermissions,
            diagnostics = liveDiagnostics,
            supportsScreenshotCapture = supportsCapture
        )
        _uiState.update { it.copy(capture = liveCapture) }
        return liveCapture
    }

    private fun openCaptureConfirm() {
        assistantService.refreshPermissions()
        // 同步读取最新权限快照：不依赖异步 combine 流是否已把新权限发射进 _uiState
        val freshCapture = refreshCaptureUiState()
        if (freshCapture.effectiveEnabled) {
            _uiState.update {
                it.copy(
                    capture = freshCapture,
                    activeSheet = HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.DISABLE)
                )
            }
            return
        }
        if (!freshCapture.supportsScreenshotCapture) {
            _uiState.update {
                it.copy(
                    capture = freshCapture,
                    activeSheet = HomeSheetMode.None
                )
            }
            _effects.tryEmit(HomeEffect.ShowMessage("截屏采集需要 Android 11 及以上系统"))
            return
        }
        _uiState.update {
            it.copy(
                capture = freshCapture,
                activeSheet = HomeSheetMode.CaptureConfirm(CaptureConfirmSheetMode.ENABLE)
            )
        }
    }

    private var captureSaveJob: Job? = null

    private fun confirmCaptureAction() {
        val sheet = _uiState.value.activeSheet as? HomeSheetMode.CaptureConfirm ?: return
        val captureUi = refreshCaptureUiState()
        when (sheet.mode) {
            CaptureConfirmSheetMode.ENABLE -> {
                if (!captureUi.supportsScreenshotCapture) {
                    _uiState.update {
                        it.copy(
                            capture = captureUi,
                            activeSheet = HomeSheetMode.None
                        )
                    }
                    _effects.tryEmit(HomeEffect.ShowMessage("截屏采集需要 Android 11 及以上系统"))
                    return
                }
                val cur = captureUi.settings
                val updated = cur.copy(
                    consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
                    requestedEnabled = true
                )
                val needsAccessibility = !captureUi.permissions.accessibilityGranted
                // 同步收起弹层并更新本地快照，防止连点重复落盘或重复拉起系统无障碍设置
                _uiState.update {
                    it.copy(
                        capture = captureUi.copy(settings = updated),
                        activeSheet = HomeSheetMode.None
                    )
                }
                if (updated != cur) {
                    captureSaveJob?.cancel()
                    captureSaveJob = viewModelScope.launch {
                        val result = capture.save(updated)
                        if (result is CommitResult.Failure) {
                            _effects.tryEmit(HomeEffect.ShowMessage(result.message))
                        }
                    }
                }
                if (needsAccessibility) {
                    _effects.tryEmit(HomeEffect.RequestAccessibilityPermission)
                }
            }
            CaptureConfirmSheetMode.DISABLE -> {
                val cur = captureUi.settings
                val updated = cur.copy(requestedEnabled = false)
                _uiState.update {
                    it.copy(
                        capture = captureUi.copy(settings = updated),
                        activeSheet = HomeSheetMode.None
                    )
                }
                if (updated != cur) {
                    captureSaveJob?.cancel()
                    captureSaveJob = viewModelScope.launch {
                        val result = capture.save(updated)
                        if (result is CommitResult.Failure) {
                            _effects.tryEmit(HomeEffect.ShowMessage(result.message))
                        }
                    }
                }
                assistantService.disableCaptureServiceIfRunning()
            }
        }
    }

    /**
     * 从系统设置返回（onResume）后的真状态收敛：
     * 1. 用户同意开启并跳转无障碍设置但返回仍未授权：清理未完成的 requestedEnabled（保留已同意的 consentVersion），杜绝“假开启”；
     * 2. 用户在系统设置中手动关闭无障碍服务：若服务仍存活则停用，并将 requestedEnabled 同步落盘为 false。
     */
    private fun reconcileCaptureAfterPermissionRefresh() {
        val freshCapture = refreshCaptureUiState()
        if (captureSaveJob?.isActive == true) return
        if (!freshCapture.permissions.accessibilityGranted) {
            if (freshCapture.diagnostics.isServiceRunning) {
                assistantService.disableCaptureServiceIfRunning()
            }
            if (freshCapture.settings.requestedEnabled) {
                val cleaned = freshCapture.settings.copy(requestedEnabled = false)
                _uiState.update { state ->
                    state.copy(
                        capture = freshCapture.copy(settings = cleaned)
                    )
                }
                viewModelScope.launch {
                    val result = capture.save(cleaned)
                    if (result is CommitResult.Failure) {
                        _effects.tryEmit(HomeEffect.ShowMessage(result.message))
                    }
                }
            }
        }
    }

    private fun openProviderEditor(id: ProviderId?) {
        val existing = id?.let { target -> _uiState.value.providers.providers.firstOrNull { it.id == target } }
        val draft = existing ?: ProviderConfig(
            id = ProviderId(UUID.randomUUID().toString()),
            name = "",
            // 完整端点而非 `/v1` 短地址：正式生成直接 POST 这个地址、不补路径，短地址会整条链路 404
            endpoint = "https://api.deepseek.com/v1/chat/completions",
            credentialRef = null,
            models = listOf(ModelConfig(ModelId("deepseek-chat"), "deepseek-chat")),
            activeModelId = ModelId("deepseek-chat"),
            timeoutSeconds = 120
        )
        // 换了一张表：上一张表的在途探测全部作废并取消（不再回写任何东西，HTTP 也不再白跑）
        cancelVerifications()
        _uiState.update {
            it.copy(
                providerEditor = ProviderEditorState.Editing(originalId = existing?.id, draft = draft),
                verifyingModelIds = emptySet()
            )
        }
    }

    private fun closeProviderEditor() {
        // 同上：关表单即作废并取消在途探测
        cancelVerifications()
        _uiState.update {
            it.copy(
                providerEditor = ProviderEditorState.Closed,
                verifyingModelIds = emptySet()
            )
        }
    }

    private fun cancelVerifications() {
        verifications.values.forEach { it.job.cancel() }
        verifications.clear()
    }

    private fun saveProviderDraft() {
        val editing = _uiState.value.providerEditor as? ProviderEditorState.Editing ?: return
        // 同步门闩：判闩与置位必须在 dispatch 里一次完成。providers.save 要落几次盘再回读快照，
        // 连点若各自起协程，第二次会拿点击时刻捕获的旧草稿把第一次的结果盖掉。
        if (editing.saving) return
        _uiState.update { state ->
            val open = state.providerEditor as? ProviderEditorState.Editing ?: return@update state
            state.copy(providerEditor = open.copy(saving = true, error = null))
        }
        viewModelScope.launch {
            val result = providers.save(editing.draft, editing.apiKeyDraft.takeIf { it.isNotBlank() })
            when (result) {
                CommitResult.Success -> {
                    // 与失败分支同口径：保存期间用户已关掉或换成了别的表单，这次落盘完成不得动它
                    val openId = (_uiState.value.providerEditor as? ProviderEditorState.Editing)?.draft?.id
                    if (openId == editing.draft.id) closeProviderEditor()
                }
                is CommitResult.Failure -> _uiState.update { state ->
                    // 保存期间用户已关掉或换掉了这张表单：失败原因不得把一张不存在的表单重新撑开
                    val open = state.providerEditor as? ProviderEditorState.Editing
                    if (open?.draft?.id != editing.draft.id) return@update state
                    // 只清保存中标记并带上原因；草稿与 Key 草稿原样保留，用户改完可直接再保存
                    state.copy(providerEditor = open.copy(saving = false, error = result.message))
                }
            }
        }
    }

    /**
     * 测的就是表单上这份草稿，不是已落盘的那份——新建未保存、或改了地址/Key/模型名还没保存时，
     * 读库去测要么「供应商不存在」，要么测的是旧配置。
     * 测通后把收敛出的完整端点回写进草稿：用户看得见地址被补全成了什么，保存时落盘的也就是它。
     */
    private fun verifyDraftModel(modelId: ModelId) {
        val editing = _uiState.value.providerEditor as? ProviderEditorState.Editing ?: return
        val model = editing.draft.models.firstOrNull { it.id == modelId } ?: return
        runVerification(model.id, {
            providers.verify(
                endpoint = editing.draft.endpoint,
                apiKey = editing.apiKeyDraft,
                modelName = model.name,
                providerId = editing.draft.id
            )
        }) { resolvedUrl ->
            _uiState.update { state ->
                val open = state.providerEditor as? ProviderEditorState.Editing ?: return@update state
                // 表单在途期间被换成另一家：旧探测带回的地址不得写进新表单
                if (open.draft.id != editing.draft.id) return@update state
                state.copy(
                    providerEditor = open.copy(
                        draft = open.draft.copy(
                            endpoint = resolvedUrl,
                            models = open.draft.models.map {
                                if (it.id == model.id) it.copy(verified = true) else it
                            }
                        ),
                        error = null
                    )
                )
            }
        }
    }

    /** 列表卡的「测试连接」：已落盘的配置就是事实源，不经过任何草稿。 */
    private fun verifyProviderModel(providerId: ProviderId, modelId: ModelId) {
        val provider = _uiState.value.providers.providers.firstOrNull { it.id == providerId } ?: return
        val model = provider.models.firstOrNull { it.id == modelId } ?: return
        runVerification(model.id, {
            providers.verify(
                endpoint = provider.endpoint,
                apiKey = "",
                modelName = model.name,
                providerId = provider.id
            )
        }, null)
    }

    /**
     * 连接验证的唯一执行器：置 CHECKING → 探测 → 按请求序号复核后落结果。
     * 各模型互不影响；同一模型连点只认最新一发（旧的被取消，HTTP 也一并掐断）。
     *
     * @param onResolved 仅测通时调用，参数是收敛后的完整端点；列表入口传 null（不回写任何东西）。
     */
    private fun runVerification(
        modelId: ModelId,
        probe: suspend () -> ConnectionTestResult,
        onResolved: ((String) -> Unit)?
    ) {
        // 同一模型的上一发探测作废：序号在下一次完成复核时自然失配，协程也直接取消
        verifications.remove(modelId)?.job?.cancel()
        val seq = ++verificationSeq
        _uiState.update {
            it.copy(verifyingModelIds = it.verifyingModelIds + modelId)
        }
        // 先登记再启动：viewModelScope 走 Main.immediate，probe 若不挂起，协程体会在 launch 返回前同步跑完，
        // 那一刻复核要能查到本发探测。Job() 只是占位，真正的 Job 在 launch 返回后回填（仅供取消用）。
        val pending = PendingVerification(seq, Job())
        verifications[modelId] = pending
        pending.job = viewModelScope.launch {
            try {
                val result = probe()
                // 请求序号复核：期间用户关了表单、换了表单或对同一模型又点了一次，旧结果不得回写
                if (verifications[modelId]?.takeIf { it.seq == seq } == null) return@launch
                // 测通必然带回收敛后的完整端点；失败时 resolvedUrl 为空属正常，不进回写
                if (result.success) {
                    val resolvedUrl = checkNotNull(result.resolvedUrl) { "连接探测成功但未携带 resolvedUrl" }
                    onResolved?.invoke(resolvedUrl)
                }
                finishVerification(modelId, seq)
                _effects.tryEmit(
                    HomeEffect.ShowMessage(
                        if (result.success) "连接验证成功" else (result.message ?: "连接失败")
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // viewModelScope 没有异常处理器：这里不接住，probe 抛出的任何异常都会直接击穿到进程崩溃。
                // 接住后翻成可见的失败态（按钮复位 + 明确提示），用户知道发生了什么、能重试。
                if (verifications[modelId]?.takeIf { it.seq == seq } == null) return@launch
                finishVerification(modelId, seq)
                _effects.tryEmit(HomeEffect.ShowMessage("连接验证失败：${e.message ?: "未知错误"}"))
            }
        }
    }

    /** 完成一发探测：只移除它自己那一格，别的模型的在途探测不受影响。 */
    private fun finishVerification(modelId: ModelId, seq: Long) {
        if (verifications[modelId]?.seq != seq) return
        verifications.remove(modelId)
        _uiState.update {
            it.copy(verifyingModelIds = it.verifyingModelIds - modelId)
        }
    }

    private class PendingVerification(val seq: Long, var job: Job)
}
