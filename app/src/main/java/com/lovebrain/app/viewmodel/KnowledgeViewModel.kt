package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.KnowledgeEffect
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.feature.knowledge.KnowledgeUiState
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.SupplementItem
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
    private val appScope: CoroutineScope
) : ViewModel() {

    private val _uiState = MutableStateFlow(KnowledgeUiState())
    val uiState: StateFlow<KnowledgeUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<KnowledgeEffect>(extraBufferCapacity = 16)
    val effects: SharedFlow<KnowledgeEffect> = _effects.asSharedFlow()

    private var detailJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeSnapshot().collect { snapshot ->
                _uiState.update { state ->
                    val screen = state.screen
                    val validScreen = if (screen is KnowledgeScreenState.Detail &&
                        snapshot.people.none { it.id == screen.id }
                    ) {
                        detailJob?.cancel()
                        KnowledgeScreenState.ListScreen
                    } else screen
                    state.copy(
                        snapshot = snapshot,
                        screen = validScreen,
                        activeDetail = if (validScreen is KnowledgeScreenState.ListScreen) null else state.activeDetail
                    )
                }
            }
        }
    }

    fun dispatch(intent: KnowledgeIntent) {
        when (intent) {
            KnowledgeIntent.GoList -> {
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
            is KnowledgeIntent.EditPerson -> openEditor(intent.id)
            is KnowledgeIntent.UpdateDraft -> _uiState.update { state ->
                when (val ed = state.editor) {
                    is EditorState.New -> state.copy(editor = ed.copy(draft = intent.draft, touched = true))
                    is EditorState.Editing -> state.copy(editor = ed.copy(draft = intent.draft, touched = true))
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
                    _uiState.update { it.copy(editor = EditorState.Closed, save = SaveStatus.Idle) }
                }
            }
            KnowledgeIntent.DismissDiscardConfirm -> _uiState.update { it.copy(showDiscardConfirm = false) }
            KnowledgeIntent.ConfirmDiscard -> _uiState.update {
                it.copy(editor = EditorState.Closed, showDiscardConfirm = false, save = SaveStatus.Idle)
            }
            is KnowledgeIntent.TogglePin -> viewModelScope.launch {
                val res = repository.togglePin(intent.id)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.DeletePerson -> viewModelScope.launch {
                val res = repository.deletePerson(intent.id)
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
            is KnowledgeIntent.SaveSupplement -> saveSupplement(intent.item)
            is KnowledgeIntent.DeleteSupplement -> viewModelScope.launch {
                val res = repository.deleteSupplement(intent.personId, intent.supplementId)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.UpdateObservation -> viewModelScope.launch {
                val res = repository.updateObservation(intent.personId, intent.trait, intent.observation)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.ReplaceLifeItems -> viewModelScope.launch {
                val res = repository.replaceLifeItems(intent.personId, intent.items)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.ReplaceMemories -> viewModelScope.launch {
                val res = repository.replaceMemories(intent.personId, intent.items)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.UpdateRecentStatus -> viewModelScope.launch {
                val res = repository.updateRecentStatus(intent.personId, intent.recent)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.UpdateInsight -> viewModelScope.launch {
                val res = repository.updateInsight(intent.personId, intent.insight)
                if (res is CommitResult.Failure) _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
            }
            is KnowledgeIntent.ImportPortable -> viewModelScope.launch {
                when (val res = repository.importPortable(intent.envelope)) {
                    CommitResult.Success -> _effects.tryEmit(KnowledgeEffect.ShowMessage("增量导入成功"))
                    is CommitResult.Failure -> _effects.tryEmit(KnowledgeEffect.ShowMessage(res.message))
                }
            }
            is KnowledgeIntent.SetLocalModalOpen -> _uiState.update { it.copy(localModalOpen = intent.open) }
        }
    }

    suspend fun exportBackup(target: String, personId: PersonId?) =
        archive.exportTo(target, personId?.let(::listOf))

    suspend fun previewBackup(source: String) = archive.preview(source)

    suspend fun importBackup(source: String, preview: KnowledgeExportEnvelope) =
        archive.importFrom(source, preview)

    private fun saveSupplement(item: SupplementItem) {
        if (item.id in _uiState.value.savingSupplements) return
        _uiState.update { it.copy(savingSupplements = it.savingSupplements + item.id) }
        viewModelScope.launch {
            val result = try {
                repository.saveSupplement(item)
            } finally {
                _uiState.update { it.copy(savingSupplements = it.savingSupplements - item.id) }
            }
            when (result) {
                CommitResult.Success -> {
                    _effects.tryEmit(KnowledgeEffect.ShowMessage("补充互动已保存"))
                    appScope.launch {
                        backgroundCoordinator.onRoundArchivedOrSupplementAdded(item.personId, forceFacts = true)
                    }
                }
                is CommitResult.Failure -> _effects.tryEmit(KnowledgeEffect.ShowMessage(result.message))
            }
        }
    }

    private fun openPerson(id: PersonId) {
        detailJob?.cancel()
        _uiState.update { it.copy(screen = KnowledgeScreenState.Detail(id, KnowledgeTab.PERSON)) }
        viewModelScope.launch { personContext.remember(id) }
        detailJob = viewModelScope.launch {
            combine(repository.observeDetail(id), candidates.observeForPerson(id)) { detail, cands ->
                detail to cands
            }.collect { (detail, cands) ->
                _uiState.update { it.copy(activeDetail = detail, archivedCandidates = cands) }
            }
        }
    }

    private fun openEditor(id: PersonId?) {
        if (id == null) {
            _uiState.update { it.copy(editor = EditorState.New(), save = SaveStatus.Idle) }
            return
        }
        viewModelScope.launch {
            val detail = repository.getDetail(id) ?: return@launch
            val draft = PersonDraft(
                id = detail.summary.id,
                name = detail.summary.name,
                ageText = detail.ageText,
                city = detail.city,
                job = detail.job,
                mbti = detail.summary.mbti,
                zodiac = detail.summary.zodiac,
                paletteIndex = detail.summary.paletteIndex,
                avatarIndex = detail.summary.avatarIndex,
                photoPath = detail.summary.photoPath
            )
            _uiState.update { it.copy(editor = EditorState.Editing(draft, draft), save = SaveStatus.Idle) }
        }
    }

    private fun saveDraft() {
        if (_uiState.value.save == SaveStatus.Saving) return
        val draft = when (val ed = _uiState.value.editor) {
            is EditorState.New -> ed.draft
            is EditorState.Editing -> ed.draft
            EditorState.Closed -> return
        }
        _uiState.update { it.copy(save = SaveStatus.Saving) }
        viewModelScope.launch {
            when (val res = savePerson(draft)) {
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
}
