package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.ConnectionVerification
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.InspirationTab
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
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
 * 首页及 7 个二级详情页 ViewModel（零 Context/Service/Data 具体类依赖）。
 */
class HomeViewModel(
    private val knowledge: KnowledgeRepository,
    private val personContext: PersonContextRepository,
    private val providers: ProviderRepository,
    private val capture: CaptureRepository,
    private val inspiration: InspirationRepository,
    private val usage: UsageRepository,
    private val themeRepository: ThemeRepository,
    private val selectTheme: SelectThemeUseCase,
    private val assistantService: AssistantServicePort,
    private val captureRuntime: CaptureRuntimePort
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(themeId = themeRepository.selectedTheme.value))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<HomeEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<HomeEffect> = _effects.asSharedFlow()

    private var usageEntriesJob: Job? = null
    private var verifyRequestId: String? = null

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
            combine(capture.settings, assistantService.permissions) { settings, perms ->
                CaptureUiState(
                    settings = settings,
                    permissions = perms,
                    diagnostics = captureRuntime.diagnostics()
                )
            }.collect { captureUi ->
                _uiState.update { state ->
                    // 授权后返回本页：引导抽屉自己收起，「等待授权」的临时态复位回空闲——
                    // 弹层文案承诺「去授权后返回本页会自动刷新状态」，状态与真实权限必须一致
                    val permissionResolved = captureUi.permissions.overlayGranted &&
                        state.showOverlayPermissionSheet &&
                        state.assistant == AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION)
                    state.copy(
                        capture = captureUi,
                        showOverlayPermissionSheet = state.showOverlayPermissionSheet && !captureUi.permissions.overlayGranted,
                        assistant = if (permissionResolved) AssistantState.Idle else state.assistant
                    )
                }
            }
        }
        viewModelScope.launch {
            assistantService.windowState.collect { winState ->
                val mapped = when (winState) {
                    AssistantWindowState.STOPPED -> AssistantState.Idle
                    AssistantWindowState.VISIBLE_BUBBLE,
                    AssistantWindowState.VISIBLE_PANEL,
                    AssistantWindowState.TEMP_HIDDEN -> AssistantState.Running
                }
                _uiState.update { it.copy(assistant = mapped) }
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
            is HomeIntent.Open -> _uiState.update { it.copy(page = intent.page) }
            HomeIntent.Back -> {
                _uiState.update { it.copy(page = HomePage.OVERVIEW) }
                closeProviderEditor()
            }
            HomeIntent.ToggleAssistant -> toggleAssistant()
            HomeIntent.RefreshPermissions -> assistantService.refreshPermissions()
            HomeIntent.RequestAccessibilityPermission ->
                _effects.tryEmit(HomeEffect.RequestAccessibilityPermission)
            HomeIntent.DismissPermissionSheet -> _uiState.update { it.copy(showOverlayPermissionSheet = false) }
            is HomeIntent.EditProvider -> openProviderEditor(intent.id)
            is HomeIntent.UpdateProviderDraft -> _uiState.update { state ->
                val editor = state.providerEditor as? ProviderEditorState.Editing ?: return@update state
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
            HomeIntent.ToggleCapture -> toggleCapture()
            is HomeIntent.AcceptCaptureConsent -> viewModelScope.launch {
                val cur = _uiState.value.capture.settings
                capture.save(cur.copy(consentVersion = intent.version))
            }
            is HomeIntent.SetCaptureScope -> viewModelScope.launch {
                val cur = _uiState.value.capture.settings
                val next = if (intent.allowed) cur.allowedPackageNames + intent.packageName
                else cur.allowedPackageNames - intent.packageName
                capture.save(cur.copy(allowedPackageNames = next))
            }
            is HomeIntent.UpdateCaptureSearch -> _uiState.update { it.copy(captureSearch = intent.query) }
            is HomeIntent.SelectPerson -> viewModelScope.launch {
                personContext.remember(intent.id)
                _effects.tryEmit(HomeEffect.NavigateToKnowledge(intent.id))
            }
            is HomeIntent.SelectTheme -> viewModelScope.launch {
                val res = selectTheme(intent.themeId)
                if (res is CommitResult.Failure) _effects.tryEmit(HomeEffect.ShowMessage(res.message))
            }
            HomeIntent.NextInspiration -> viewModelScope.launch { inspiration.next() }
            is HomeIntent.SelectInspiration -> {
                // 原型 choose-quote：选中并回到今日页，说明与取消收藏都在那一页
                viewModelScope.launch { inspiration.select(intent.id) }
                _uiState.update { it.copy(inspirationTab = InspirationTab.TODAY) }
            }
            is HomeIntent.ToggleInspirationFavorite -> viewModelScope.launch {
                val id = intent.id ?: _uiState.value.inspiration.currentId ?: return@launch
                inspiration.toggleFavorite(id)
            }
            is HomeIntent.SelectProviderTab -> _uiState.update { it.copy(providerTab = intent.tab) }
            is HomeIntent.SelectCaptureTab -> _uiState.update { it.copy(captureTab = intent.tab) }
            is HomeIntent.SelectInspirationTab -> _uiState.update { it.copy(inspirationTab = intent.tab) }
            is HomeIntent.SelectWeekTab -> _uiState.update { it.copy(weekTab = intent.tab) }
            is HomeIntent.FilterUsage -> observeUsageEntries(intent.filter)
        }
    }

    private fun toggleAssistant() {
        assistantService.refreshPermissions()
        val current = assistantService.windowState.value
        if (current != AssistantWindowState.STOPPED) {
            assistantService.stop()
            return
        }
        val perms = assistantService.permissions.value
        if (!perms.overlayGranted) {
            _uiState.update {
                it.copy(
                    assistant = AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION),
                    showOverlayPermissionSheet = true
                )
            }
            _effects.tryEmit(HomeEffect.RequestOverlayPermission)
            return
        }
        _uiState.update { it.copy(assistant = AssistantState.Checking, showOverlayPermissionSheet = false) }
        val started = assistantService.start()
        if (!started) {
            _uiState.update { it.copy(assistant = AssistantState.Blocked(AssistantBlocker.SERVICE_FAILURE)) }
            _effects.tryEmit(HomeEffect.ShowMessage("启动悬浮窗失败，请检查悬浮窗权限"))
        }
    }

    private fun toggleCapture() {
        viewModelScope.launch {
            val cur = _uiState.value.capture.settings
            val nextEnabled = !cur.requestedEnabled
            if (!nextEnabled) {
                captureRuntime.discardPendingCapture()
            }
            capture.save(cur.copy(requestedEnabled = nextEnabled))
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
            models = listOf(ModelConfig(ModelId("deepseek-chat"), "deepseek-chat", thinking = false)),
            activeModelId = ModelId("deepseek-chat"),
            timeoutSeconds = 120
        )
        // 换了一张表：上一张表的在途探测不得再回写任何东西（草稿、验证态、提示语都算）
        verifyRequestId = null
        _uiState.update {
            it.copy(
                providerEditor = ProviderEditorState.Editing(originalId = existing?.id, draft = draft),
                verifyingModelId = null,
                verificationStatus = ConnectionVerification.UNTESTED
            )
        }
    }

    private fun closeProviderEditor() {
        // 同上：关表单即作废在途探测的回写资格
        verifyRequestId = null
        _uiState.update {
            it.copy(
                providerEditor = ProviderEditorState.Closed,
                verifyingModelId = null,
                verificationStatus = ConnectionVerification.UNTESTED
            )
        }
    }

    private fun saveProviderDraft() {
        val editing = _uiState.value.providerEditor as? ProviderEditorState.Editing ?: return
        viewModelScope.launch {
            when (val res = providers.save(editing.draft, editing.apiKeyDraft.takeIf { it.isNotBlank() })) {
                CommitResult.Success -> closeProviderEditor()
                is CommitResult.Failure -> _uiState.update {
                    it.copy(providerEditor = editing.copy(error = res.message))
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
     * 连接验证的唯一执行器：置 CHECKING → 探测 → 按 requestId 复核后落结果。
     * Why 复核：探测期间用户可能关掉表单或点了另一家，旧结果回来不得盖到新的验证状态上。
     *
     * @param onResolved 仅测通时调用，参数是收敛后的完整端点；列表入口传 null（不回写任何东西）。
     */
    private fun runVerification(
        modelId: ModelId,
        probe: suspend () -> ConnectionTestResult,
        onResolved: ((String) -> Unit)?
    ) {
        val reqId = UUID.randomUUID().toString()
        verifyRequestId = reqId
        _uiState.update {
            it.copy(verifyingModelId = modelId, verificationStatus = ConnectionVerification.CHECKING)
        }
        viewModelScope.launch {
            try {
                val result = probe()
                if (verifyRequestId != reqId) return@launch
                // 测通必然带回收敛后的完整端点；失败时 resolvedUrl 为空属正常，不进回写
                if (result.success) {
                    val resolvedUrl = checkNotNull(result.resolvedUrl) { "连接探测成功但未携带 resolvedUrl" }
                    onResolved?.invoke(resolvedUrl)
                }
                _uiState.update {
                    it.copy(
                        verifyingModelId = null,
                        verificationStatus = if (result.success) ConnectionVerification.VERIFIED else ConnectionVerification.FAILED
                    )
                }
                _effects.tryEmit(
                    HomeEffect.ShowMessage(
                        if (result.success) "连接验证成功" else (result.message ?: "连接失败")
                    )
                )
            } catch (e: CancellationException) {
                throw e
            }
        }
    }
}
