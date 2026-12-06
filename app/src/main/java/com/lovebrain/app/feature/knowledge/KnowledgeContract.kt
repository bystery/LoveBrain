package com.lovebrain.app.feature.knowledge

import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.SupplementItem

enum class KnowledgeTab { PERSON, RELATE, RECORD }
enum class CatalogKind { MBTI, ZODIAC }

sealed interface KnowledgeScreenState {
    data object ListScreen : KnowledgeScreenState
    data class Detail(val id: PersonId, val tab: KnowledgeTab = KnowledgeTab.PERSON) : KnowledgeScreenState
}

sealed interface EditorState {
    data object Closed : EditorState
    data class New(val draft: PersonDraft = PersonDraft(), val touched: Boolean = false) : EditorState
    data class Editing(val original: PersonDraft, val draft: PersonDraft, val touched: Boolean = false) : EditorState
}

sealed interface SaveStatus {
    data object Idle : SaveStatus
    data object Saving : SaveStatus
    data class Failed(val message: String) : SaveStatus
}

data class KnowledgeUiState(
    val snapshot: KnowledgeSnapshot = KnowledgeSnapshot(),
    val screen: KnowledgeScreenState = KnowledgeScreenState.ListScreen,
    val activeDetail: PersonDetail? = null,
    val archivedCandidates: List<ReplyCandidate> = emptyList(),
    val editor: EditorState = EditorState.Closed,
    val showDiscardConfirm: Boolean = false,
    val catalog: CatalogKind = CatalogKind.MBTI,
    val chatSearchQuery: String = "",
    val selectedChatDay: String? = null,
    val save: SaveStatus = SaveStatus.Idle,
    /** 人物编辑器之外的本地抽屉（管理 / 图鉴 / 补充 / 导入导出 / 内容编辑）是否有打开的。 */
    val localModalOpen: Boolean = false
) {
    val hasOpenModal: Boolean
        get() = editor != EditorState.Closed || showDiscardConfirm || localModalOpen
}

sealed interface KnowledgeIntent {
    data object GoList : KnowledgeIntent
    data class OpenPerson(val id: PersonId) : KnowledgeIntent
    data class SelectTab(val tab: KnowledgeTab) : KnowledgeIntent
    data class SelectCatalog(val kind: CatalogKind) : KnowledgeIntent
    data class EditPerson(val id: PersonId?) : KnowledgeIntent
    data class UpdateDraft(val draft: PersonDraft) : KnowledgeIntent
    data object SaveDraft : KnowledgeIntent
    data object RequestCloseEditor : KnowledgeIntent
    data object DismissDiscardConfirm : KnowledgeIntent
    data object ConfirmDiscard : KnowledgeIntent
    data class TogglePin(val id: PersonId) : KnowledgeIntent
    data class DeletePerson(val id: PersonId) : KnowledgeIntent
    data class UpdateChatSearch(val query: String) : KnowledgeIntent
    data class SelectChatDay(val dayKey: String?) : KnowledgeIntent
    data class SaveSupplement(val item: SupplementItem) : KnowledgeIntent
    data class DeleteSupplement(val personId: PersonId, val supplementId: String) : KnowledgeIntent
    data class UpdateObservation(val personId: PersonId, val trait: String, val observation: Observation?) : KnowledgeIntent
    data class ReplaceLifeItems(val personId: PersonId, val items: List<LifeItem>) : KnowledgeIntent
    data class ReplaceMemories(val personId: PersonId, val items: List<MemoryItem>) : KnowledgeIntent
    data class UpdateRecentStatus(val personId: PersonId, val recent: RecentStatus?) : KnowledgeIntent
    data class UpdateInsight(val personId: PersonId, val insight: RelationshipInsight?) : KnowledgeIntent
    data class ImportPortable(val envelope: KnowledgeExportEnvelope) : KnowledgeIntent
    /** 本地抽屉开关：唯一目的是让 `hasOpenModal` 跟上，从而锁住底栏。 */
    data class SetLocalModalOpen(val open: Boolean) : KnowledgeIntent
}

sealed interface KnowledgeEffect {
    data class ShowMessage(val message: String) : KnowledgeEffect
    data class ExportReady(val envelope: KnowledgeExportEnvelope) : KnowledgeEffect
}
