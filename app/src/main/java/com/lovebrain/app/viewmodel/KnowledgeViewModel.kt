package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonCatalogField
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.feature.knowledge.ContentEditorSubmission
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.FormSaveState
import com.lovebrain.app.feature.knowledge.KnowledgeEffect
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.feature.knowledge.KnowledgeUiState
import com.lovebrain.app.feature.knowledge.MANUAL_RECORD_LIMIT
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.feature.knowledge.calibrateTrend
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** 导入导出的进行中文案。这三步都在 IO 线程上跑、可能要好几秒，是全 App 最慢的操作，必须有可见反馈。 */
enum class TransferStage(val label: String) {
    EXPORTING("正在导出…"),
    READING("正在读取备份…"),
    IMPORTING("正在导入…")
}

/** 备份导入预览（由 [KnowledgeViewModel] 持有，配置变更/屏幕旋转时不丢失）。 */
data class BackupPreview(
    val source: String,
    val envelope: KnowledgeExportEnvelope,
    val personId: PersonId?
)

/**
 * 导出/预览/导入在 [KnowledgeViewModel.viewModelScope] 中运行的状态快照：
 * 屏幕旋转或重组不取消写盘协程，也不丢失进度、预览与错误提示。
 */
data class BackupTransferState(
    val stage: TransferStage? = null,
    val exportPending: Boolean = false,
    val preview: BackupPreview? = null,
    val error: String? = null,
    val completedExport: Boolean = false,
    val completedImport: Boolean = false
)

private val TRANSFER_CJK_REGEX = Regex("""[\u4E00-\u9FFF]""")

private fun isUserFacingTransferMessage(message: String?): Boolean {
    val trimmed = message?.trim() ?: return false
    return trimmed.isNotEmpty() &&
        !trimmed.contains('\n') &&
        !trimmed.contains('\r') &&
        TRANSFER_CJK_REGEX.containsMatchIn(trimmed)
}

/**
 * 知识库双视图（列表 / 人物详情 3 Tab）与编辑/导入导出 ViewModel。
 */
class KnowledgeViewModel(
    private val repository: KnowledgeRepository,
    private val savePerson: SavePersonUseCase,
    private val personContext: PersonContextRepository,
    private val candidates: ReplyCandidateRepository,
    private val backgroundCoordinator: BackgroundKnowledgeCoordinator,
    private val archive: KnowledgeArchivePort,
    private val profile: ProfileRepository,
    private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(KnowledgeUiState())
    val uiState: StateFlow<KnowledgeUiState> = _uiState.asStateFlow()

    /** 「我」的真实资料：纪事页聊天记录右侧头像用它渲染。 */
    val selfProfile: StateFlow<UserProfile?>

    private val _effects = MutableSharedFlow<KnowledgeEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<KnowledgeEffect> = _effects.asSharedFlow()

    private val _transferState = MutableStateFlow(BackupTransferState())
    val transferState: StateFlow<BackupTransferState> = _transferState.asStateFlow()

    private var detailJob: Job? = null
    private var detailRequestId = 0L
    private var editorOpenRequestId: Long = 0L
    private val personWrites = Mutex()
    private var catalogRequestId = 0L
    private val catalogRequestIds = mutableMapOf<Pair<PersonId, CatalogKind>, Long>()
    private var transferJob: Job? = null
    private var transferRequestId = 0L

    init {
        selfProfile = MutableStateFlow<UserProfile?>(null).also { flow ->
            viewModelScope.launch {
                profile.observeProfile().collect { value -> flow.value = value }
            }
        }
        viewModelScope.launch {
            repository.observeSnapshot().collect { snapshot ->
                _uiState.update { state ->
                    val screen = state.screen
                    val deletedActive = screen is KnowledgeScreenState.Detail &&
                        snapshot.people.none { it.id == screen.id }
                    val validScreen = if (deletedActive) {
                        detailJob?.cancel()
                        KnowledgeScreenState.ListScreen
                    } else screen
                    state.copy(
                        snapshot = snapshot,
                        screen = validScreen,
                        activeDetail = if (validScreen is KnowledgeScreenState.ListScreen) null else state.activeDetail,
                        archivedCandidates = if (deletedActive) emptyList() else state.archivedCandidates,
                        chatSearchQuery = if (deletedActive) "" else state.chatSearchQuery,
                        selectedChatDay = if (deletedActive) null else state.selectedChatDay
                    )
                }
            }
        }
    }

    fun dispatch(intent: KnowledgeIntent) {
        when (intent) {
            KnowledgeIntent.GoList -> {
                editorOpenRequestId++
                detailRequestId++
                detailJob?.cancel()
                _uiState.update {
                    it.copy(
                        screen = KnowledgeScreenState.ListScreen,
                        activeDetail = null,
                        archivedCandidates = emptyList(),
                        chatSearchQuery = "",
                        selectedChatDay = null
                    )
                }
            }
            is KnowledgeIntent.OpenPerson -> openPerson(intent.id)
            is KnowledgeIntent.SelectTab -> _uiState.update { state ->
                val detail = state.screen as? KnowledgeScreenState.Detail ?: return@update state
                state.copy(screen = detail.copy(tab = intent.tab))
            }
            is KnowledgeIntent.SelectCatalog -> _uiState.update { it.copy(catalog = intent.kind) }
            is KnowledgeIntent.UpdatePersonCatalog -> updatePersonCatalog(intent.id, intent.kind, intent.value)
            is KnowledgeIntent.EditPerson -> openEditor(intent.id)
            is KnowledgeIntent.UpdateDraft -> _uiState.update { state ->
                // 上次保存失败的红字说的是「改之前的那份草稿」：一改稿就过期了，留在页脚会和
                // 已经消失的字段红描边自相矛盾。Saving 不动——保存中改稿不改变「正在保存」这件事。
                val save = if (state.save is SaveStatus.Failed) SaveStatus.Idle else state.save
                when (val ed = state.editor) {
                    is EditorState.New -> state.copy(editor = ed.copy(draft = intent.draft, touched = true), save = save)
                    is EditorState.Editing -> state.copy(editor = ed.copy(draft = intent.draft, touched = true), save = save)
                    EditorState.Closed -> state
                }
            }
            KnowledgeIntent.SaveDraft -> saveDraft()
            KnowledgeIntent.RequestCloseEditor -> {
                val dirty = when (val ed = _uiState.value.editor) {
                    is EditorState.New -> ed.touched
                    is EditorState.Editing -> ed.touched && ed.draft != ed.original
                    EditorState.Closed -> false
                }
                if (dirty) {
                    _uiState.update { it.copy(showDiscardConfirm = true) }
                } else {
                    editorOpenRequestId++
                    _uiState.update { it.copy(editor = EditorState.Closed, save = SaveStatus.Idle) }
                }
            }
            KnowledgeIntent.DismissDiscardConfirm -> _uiState.update { it.copy(showDiscardConfirm = false) }
            KnowledgeIntent.ConfirmDiscard -> {
                editorOpenRequestId++
                _uiState.update {
                    it.copy(editor = EditorState.Closed, showDiscardConfirm = false, save = SaveStatus.Idle)
                }
            }
            is KnowledgeIntent.TogglePin -> viewModelScope.launch {
                val res = repository.togglePin(intent.id)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.DeletePerson -> viewModelScope.launch {
                val res = personWrites.withLock { repository.deletePerson(intent.id) }
                when (res) {
                    CommitResult.Success -> {
                        if (personContext.selectedPerson.value == intent.id) {
                            personContext.remember(null)
                        }
                        _effects.tryEmit(KnowledgeEffect.ShowMessage("已删除人物，历史费用统计已匿名保留"))
                    }
                    is CommitResult.Failure -> _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
                }
            }
            is KnowledgeIntent.UpdateChatSearch -> _uiState.update { it.copy(chatSearchQuery = intent.query) }
            is KnowledgeIntent.SelectChatDay -> _uiState.update { it.copy(selectedChatDay = intent.dayKey) }
            is KnowledgeIntent.SaveSupplement -> saveForm(
                requestId = intent.requestId,
                persist = { repository.saveSupplement(intent.item) },
                onSuccess = {
                    _effects.tryEmit(KnowledgeEffect.ShowMessage("补充互动已保存"))
                    appScope.launch {
                        backgroundCoordinator.onRoundArchivedOrSupplementAdded(intent.item.personId, forceFacts = true)
                    }
                }
            )
            is KnowledgeIntent.DeleteSupplement -> viewModelScope.launch {
                val res = repository.deleteSupplement(intent.personId, intent.supplementId)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.SaveContent -> saveForm(
                requestId = intent.requestId,
                persist = { persistContent(intent.personId, intent.submission) }
            )
            is KnowledgeIntent.AcknowledgeFormSave -> _uiState.update { state ->
                if (state.formSave == FormSaveState.Saved(intent.requestId)) state.copy(formSave = null)
                else state
            }
            is KnowledgeIntent.ImportPortable -> viewModelScope.launch {
                when (val res = personWrites.withLock { repository.importPortable(intent.envelope) }) {
                    CommitResult.Success -> _effects.tryEmit(KnowledgeEffect.ShowMessage("增量导入成功"))
                    is CommitResult.Failure -> _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
                }
            }
            is KnowledgeIntent.SetLocalModalOpen -> _uiState.update { it.copy(localModalOpen = intent.open) }
        }
    }

    fun beginExportPicker() {
        if (transferJob?.isActive == true || _transferState.value.stage != null) return
        _transferState.update {
            it.copy(
                stage = TransferStage.EXPORTING,
                exportPending = true,
                error = null,
                completedExport = false,
                completedImport = false
            )
        }
    }

    fun cancelPendingExport() {
        if (_transferState.value.exportPending) {
            _transferState.update {
                it.copy(
                    stage = null,
                    exportPending = false
                )
            }
        }
    }

    fun startExportBackup(targetUri: String, personId: PersonId?) {
        if (transferJob?.isActive == true) return
        val requestId = ++transferRequestId
        _transferState.update {
            it.copy(
                stage = TransferStage.EXPORTING,
                exportPending = false,
                error = null,
                completedExport = false,
                completedImport = false
            )
        }
        transferJob = viewModelScope.launch {
            val errorMessage = runTransferIo(
                op = "export",
                fallbackError = "导出失败，请换个位置重试。",
                ioFallbackError = "导出失败，请检查存储空间或更换位置重试。"
            ) {
                archive.exportTo(targetUri, personId?.let(::listOf))
            }
            if (requestId != transferRequestId) return@launch
            _transferState.update { state ->
                if (errorMessage == null) {
                    state.copy(
                        stage = null,
                        exportPending = false,
                        error = null,
                        completedExport = true
                    )
                } else {
                    state.copy(
                        stage = null,
                        exportPending = false,
                        error = errorMessage
                    )
                }
            }
        }
    }

    fun beginImportPicker() {
        if (transferJob?.isActive == true || _transferState.value.stage != null) return
        _transferState.update {
            it.copy(
                stage = TransferStage.READING,
                exportPending = false,
                preview = null,
                error = null,
                completedExport = false,
                completedImport = false
            )
        }
    }

    fun cancelPendingImport() {
        val current = _transferState.value
        if (!current.exportPending &&
            current.stage == TransferStage.READING &&
            current.preview == null &&
            transferJob?.isActive != true
        ) {
            _transferState.update { it.copy(stage = null) }
        }
    }

    fun startPreviewBackup(sourceUri: String, personId: PersonId?) {
        val requestId = ++transferRequestId
        transferJob?.cancel()
        _transferState.update {
            it.copy(
                stage = TransferStage.READING,
                exportPending = false,
                preview = null,
                error = null,
                completedExport = false,
                completedImport = false
            )
        }
        transferJob = viewModelScope.launch {
            var loaded: BackupPreview? = null
            val errorMessage = runTransferIo(
                op = "preview",
                fallbackError = "无法读取备份。",
                ioFallbackError = "无法读取备份文件，请确认文件完整且有访问权限。"
            ) {
                val envelope = archive.preview(sourceUri)
                loaded = BackupPreview(source = sourceUri, envelope = envelope, personId = personId)
            }
            if (requestId != transferRequestId) return@launch
            _transferState.update { state ->
                if (errorMessage == null && loaded != null) {
                    state.copy(
                        stage = null,
                        preview = loaded,
                        error = null
                    )
                } else {
                    state.copy(
                        stage = null,
                        preview = null,
                        error = errorMessage ?: "无法读取备份。"
                    )
                }
            }
        }
    }

    fun startImportBackup() {
        val current = _transferState.value.preview ?: return
        if (transferJob?.isActive == true) return
        val requestId = ++transferRequestId
        _transferState.update {
            it.copy(
                stage = TransferStage.IMPORTING,
                exportPending = false,
                error = null,
                completedExport = false,
                completedImport = false
            )
        }
        transferJob = viewModelScope.launch {
            var failureMessage: String? = null
            var unexpectedError: String? = null
            try {
                when (val result = personWrites.withLock { archive.importFrom(current.source, current.envelope) }) {
                    CommitResult.Success -> Unit
                    is CommitResult.Failure -> failureMessage = result.message
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                unexpectedError = e.message?.takeIf(::isUserFacingTransferMessage) ?: "导入失败。"
            } catch (e: Exception) {
                L.w("backup transfer failed op=import cause=${e.javaClass.simpleName}")
                unexpectedError = "导入失败。"
            }
            if (requestId != transferRequestId) return@launch
            val finalError = unexpectedError ?: failureMessage
            _transferState.update { state ->
                if (finalError == null) {
                    state.copy(
                        stage = null,
                        preview = null,
                        error = null,
                        completedImport = true
                    )
                } else {
                    state.copy(
                        stage = null,
                        error = finalError
                    )
                }
            }
        }
    }

    fun clearTransferPreview() {
        if (_transferState.value.stage == TransferStage.IMPORTING) return
        _transferState.update { it.copy(preview = null, error = null) }
    }

    fun resetTransferState() {
        val current = _transferState.value
        if (!current.exportPending && current.stage != null) return
        transferRequestId++
        if (current.exportPending) transferJob?.cancel()
        _transferState.value = BackupTransferState()
    }

    private suspend fun runTransferIo(
        op: String,
        fallbackError: String,
        ioFallbackError: String,
        block: suspend () -> Unit
    ): String? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        e.message?.takeIf(::isUserFacingTransferMessage) ?: ioFallbackError
    } catch (e: Exception) {
        L.w("backup transfer failed op=$op cause=${e.javaClass.simpleName}")
        fallbackError
    }

    private fun saveForm(
        requestId: String,
        persist: suspend () -> CommitResult,
        onSuccess: () -> Unit = {}
    ) {
        if (_uiState.value.formSave != null) return
        val saving = FormSaveState.Saving(requestId)
        _uiState.update { it.copy(formSave = saving) }
        viewModelScope.launch {
            try {
                when (val result = persist()) {
                    CommitResult.Success -> {
                        _uiState.update { state ->
                            if (state.formSave == saving) state.copy(formSave = FormSaveState.Saved(requestId))
                            else state
                        }
                        onSuccess()
                    }
                    is CommitResult.Failure -> _effects.emit(KnowledgeEffect.ShowMessage(result.message))
                }
            } finally {
                _uiState.update { state ->
                    if (state.formSave == saving) state.copy(formSave = null) else state
                }
            }
        }
    }

    private suspend fun persistContent(id: PersonId, content: ContentEditorSubmission): CommitResult = when (content) {
        is ContentEditorSubmission.ObservationResult ->
            repository.updateObservation(id, content.trait, content.observation)
        is ContentEditorSubmission.LifeResult ->
            if (content.items.size > MANUAL_RECORD_LIMIT) CommitResult.Failure("生活切片最多保留 ${MANUAL_RECORD_LIMIT} 条")
            else repository.editLifeItems(id, content.original, content.items)
        is ContentEditorSubmission.MemoriesResult ->
            if (content.items.size > MANUAL_RECORD_LIMIT) CommitResult.Failure("共同记忆最多保留 ${MANUAL_RECORD_LIMIT} 条")
            else repository.editMemories(id, content.original, content.items)
        is ContentEditorSubmission.RecentResult -> repository.updateRecentStatus(id, content.recent)
        is ContentEditorSubmission.InsightResult -> repository.updateInsight(id, content.insight)
    }

    private fun openPerson(id: PersonId) {
        val current = _uiState.value.screen as? KnowledgeScreenState.Detail
        if (current?.id == id) {
            // 配置重建后的壳层会重复派发同一人物：保留 tab、搜索与日期，详情流也不重启。
            viewModelScope.launch { personContext.remember(id) }
            return
        }
        detailJob?.cancel()
        val requestId = ++detailRequestId
        _uiState.update { state ->
            state.copy(
                screen = KnowledgeScreenState.Detail(id, KnowledgeTab.PERSON),
                activeDetail = null,
                archivedCandidates = emptyList(),
                chatSearchQuery = "",
                selectedChatDay = null
            )
        }
        viewModelScope.launch { personContext.remember(id) }
        detailJob = viewModelScope.launch {
            combine(repository.observeDetail(id), candidates.observeForPerson(id)) { detail, cands ->
                detail?.let { it.copy(trend = calibrateTrend(it.trend, it.chats)) } to cands
            }.collect { (detail, cands) ->
                _uiState.update { state ->
                    if (detailRequestId == requestId && (state.screen as? KnowledgeScreenState.Detail)?.id == id) {
                        state.copy(activeDetail = detail, archivedCandidates = cands)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun updatePersonCatalog(id: PersonId, kind: CatalogKind, value: String?) {
        val key = id to kind
        val field = when (kind) {
            CatalogKind.MBTI -> PersonCatalogField.MBTI
            CatalogKind.ZODIAC -> PersonCatalogField.ZODIAC
        }
        val requestId = ++catalogRequestId
        catalogRequestIds[key] = requestId
        viewModelScope.launch {
            try {
                personWrites.withLock {
                    if (catalogRequestIds[key] != requestId) return@withLock
                    val result = repository.updatePersonCatalog(id, field, value)
                    if (result is CommitResult.Failure && catalogRequestIds[key] == requestId) {
                        _effects.tryEmit(KnowledgeEffect.ShowMessage(result.message))
                    }
                }
            } finally {
                if (catalogRequestIds[key] == requestId) catalogRequestIds.remove(key)
            }
        }
    }

    private fun openEditor(id: PersonId?) {
        val requestId = ++editorOpenRequestId
        if (id == null) {
            _uiState.update { it.copy(editor = EditorState.New(), save = SaveStatus.Idle) }
            return
        }
        viewModelScope.launch {
            val detail = personWrites.withLock { repository.getDetail(id) } ?: return@launch
            if (requestId != editorOpenRequestId) return@launch
            val draft = detail.toDraft()
            _uiState.update { it.copy(editor = EditorState.Editing(draft, draft), save = SaveStatus.Idle) }
        }
    }

    private fun saveDraft() {
        if (_uiState.value.save == SaveStatus.Saving) return
        val editor = _uiState.value.editor
        val draft = when (editor) {
            is EditorState.New -> editor.draft
            is EditorState.Editing -> editor.draft
            EditorState.Closed -> return
        }
        val requestId = editorOpenRequestId
        _uiState.update { it.copy(save = SaveStatus.Saving) }
        viewModelScope.launch {
            val res = personWrites.withLock {
                if (requestId != editorOpenRequestId) return@launch
                savePerson(draft, original = (editor as? EditorState.Editing)?.original)
            }
            if (requestId != editorOpenRequestId) return@launch
            when (res) {
                CommitResult.Success -> _uiState.update {
                    it.copy(editor = EditorState.Closed, save = SaveStatus.Idle)
                }
                is CommitResult.Failure -> _uiState.update {
                    // 保存失败严格保留草稿，绝不假装成功
                    it.copy(save = SaveStatus.Failed(res.message))
                }
            }
        }
    }

    private fun PersonDetail.toDraft() = PersonDraft(
        id = summary.id,
        name = summary.name,
        ageText = ageText,
        city = city,
        job = job,
        mbti = summary.mbti,
        zodiac = summary.zodiac,
        paletteIndex = summary.paletteIndex,
        avatarIndex = summary.avatarIndex,
        photoPath = summary.photoPath
    )
}
