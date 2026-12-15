package com.lovebrain.app.ui.knowledge

import android.widget.Toast
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.FormSaveState
import com.lovebrain.app.feature.knowledge.KnowledgeEffect
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import java.util.UUID

/** 路由内自持的抽屉：开关留在这里，同时经 `SetLocalModalOpen` 让 `hasOpenModal` 跟上底栏锁。 */
enum class LocalSheet { MANAGE_PERSON, TRANSFER, ASSET_PICKER, SUPPLEMENT, CONTENT_EDITOR }

/**
 * 本地抽屉的过渡目标。同时作为 AnimatedContent 的 contentKey 与退场判定依据，
 * 必须跨重组稳定，且能区分不同抽屉（含同类抽屉的不同表单）。
 */
private data class LocalDrawerTarget(
    val sheet: LocalSheet,
    val personId: String?,
    val supplementId: String?,
    val editorKind: ContentEditorKind?,
    val exportPersonId: String?,
    val requestId: String?
) {
    val key: String = listOf(sheet.name, personId, supplementId, editorKind?.name, exportPersonId, requestId)
        .joinToString("|")
}

/** 人物编辑器目标：保留 editor 本体供退场中继续渲染，key 区分 New/Editing 与具体人物。 */
private data class EditorDrawerTarget(val editor: EditorState) {
    val key: String = when (editor) {
        is EditorState.New -> "New"
        is EditorState.Editing -> "Editing:${editor.draft.id?.value ?: editor.original.id?.value ?: ""}"
        EditorState.Closed -> ""
    }
}

/**
 * 知识库双视图（人物列表 / 人物详情 3 Tab）的路由壳：订阅 state、收集 effects、叠放抽屉。
 */
@Composable
fun KnowledgeRoute(viewModel: KnowledgeViewModel) {
    val state by viewModel.uiState.collectAsState()
    val selfProfile by viewModel.selfProfile.collectAsState()
    val palette = LoveBrainTheme.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var localSheet by rememberSaveable { mutableStateOf<LocalSheet?>(null) }
    var sheetPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    /** 新建和编辑各自使用当前表单的互动 ID。 */
    var supplementId by rememberSaveable { mutableStateOf<String?>(null) }
    var contentEditorKind by rememberSaveable { mutableStateOf<ContentEditorKind?>(null) }
    var formRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    /** 「只导出这一个人」的意图；null 表示全量。 */
    var exportPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(true) }
    val restored = opening && localSheet != null
    LaunchedEffect(Unit) { opening = false }

    fun closeSheet() {
        localSheet = null
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is KnowledgeEffect.ShowMessage -> Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val savedForm = state.formSave as? FormSaveState.Saved
    LaunchedEffect(viewModel, savedForm, formRequestId) {
        if (savedForm != null) {
            if (savedForm.requestId == formRequestId) {
                LoveBrainHaptics.success(haptics)
                closeSheet()
            }
            viewModel.dispatch(KnowledgeIntent.AcknowledgeFormSave(savedForm.requestId))
        }
    }

    val editorTargetForHaptic = when (val ed = state.editor) {
        is EditorState.New -> ed
        is EditorState.Editing -> ed
        EditorState.Closed -> null
    }
    val editorSaveStatus = state.save
    var pendingEditorSave by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(viewModel, editorTargetForHaptic, editorSaveStatus) {
        if (editorTargetForHaptic != null && editorSaveStatus is SaveStatus.Saving) {
            pendingEditorSave = true
        } else if (pendingEditorSave) {
            pendingEditorSave = false
            if (editorTargetForHaptic == null && editorSaveStatus == SaveStatus.Idle) {
                LoveBrainHaptics.success(haptics)
            }
        }
    }

    if (restored && localSheet != null) {
        val detailId = (state.screen as? KnowledgeScreenState.Detail)?.id
        val sheetSupported = when (localSheet) {
            LocalSheet.MANAGE_PERSON -> sheetPersonId != null && state.snapshot.people.any { it.id.value == sheetPersonId }
            LocalSheet.SUPPLEMENT -> formRequestId != null && supplementId != null && detailId?.value == sheetPersonId
            LocalSheet.CONTENT_EDITOR -> formRequestId != null && contentEditorKind != null &&
                detailId?.value == sheetPersonId && state.activeDetail != null
            LocalSheet.ASSET_PICKER -> sheetPersonId != null && state.snapshot.people.any { it.id.value == sheetPersonId }
            LocalSheet.TRANSFER -> true
            null -> true
        }
        if (!sheetSupported) {
            LaunchedEffect(localSheet) { closeSheet() }
        }
    }

    // 两个图层各自持有 updateTransition：关闭时 target 变 null，退场动画期间旧抽屉仍被合成。
    // 必须在派生可见状态之前创建：currentState 直到退场结束才回到 null，是「仍可见」的依据。
    val localDrawerTarget = localSheet?.let { sheet ->
        LocalDrawerTarget(
            sheet = sheet,
            personId = sheetPersonId,
            supplementId = supplementId,
            editorKind = contentEditorKind,
            exportPersonId = exportPersonId,
            requestId = formRequestId
        )
    }
    val localDrawerTransition = updateTransition(targetState = localDrawerTarget, label = "knowledgeLocalDrawer")

    val editorTarget = when (state.editor) {
        is EditorState.New -> EditorDrawerTarget(state.editor)
        is EditorState.Editing -> EditorDrawerTarget(state.editor)
        EditorState.Closed -> null
    }
    val editorTransition = updateTransition(targetState = editorTarget, label = "knowledgePersonEditor")

    // target 立即变 null，但退场期间旧内容仍在组合：按 transition 实际状态判定可见，
    // 让底层返回、底栏锁与暂存媒体结算都等到动画真正结束才恢复。
    val hasVisibleSheet =
        localDrawerTransition.currentState != null || localDrawerTransition.targetState != null ||
            editorTransition.currentState != null || editorTransition.targetState != null

    DisposableEffect(viewModel, hasVisibleSheet) {
        viewModel.dispatch(KnowledgeIntent.SetLocalModalOpen(hasVisibleSheet))
        onDispose {
            if (hasVisibleSheet) viewModel.dispatch(KnowledgeIntent.SetLocalModalOpen(false))
        }
    }

    val stagedMedia = rememberStagedMedia(viewModel, state, hasVisibleSheet)

    val openManage: (PersonId) -> Unit = { id ->
        sheetPersonId = id.value
        localSheet = LocalSheet.MANAGE_PERSON
    }
    val openTransfer: (PersonId?) -> Unit = { id ->
        exportPersonId = id?.value
        localSheet = LocalSheet.TRANSFER
    }
    /** 详情封面点 MBTI / 星座胶囊：直接弹出图鉴选择器，点图标即时保存。 */
    val pickAssetFromDetail: (PersonId, CatalogKind) -> Unit = { id, kind ->
        if (state.catalog != kind) LoveBrainHaptics.threshold(haptics)
        sheetPersonId = id.value
        viewModel.dispatch(KnowledgeIntent.SelectCatalog(kind))
        localSheet = LocalSheet.ASSET_PICKER
    }
    fun openEditSupplement(personId: PersonId, id: String) {
        sheetPersonId = personId.value
        supplementId = id
        formRequestId = UUID.randomUUID().toString()
        localSheet = LocalSheet.SUPPLEMENT
    }
    fun openNewSupplement(personId: PersonId) {
        openEditSupplement(personId, "sup_${UUID.randomUUID()}")
    }
    fun openContentEditor(personId: PersonId, kind: ContentEditorKind) {
        sheetPersonId = personId.value
        contentEditorKind = kind
        formRequestId = UUID.randomUUID().toString()
        localSheet = LocalSheet.CONTENT_EDITOR
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
            .testTag(KnowledgeTags.ROOT)
    ) {
        when (val screen = state.screen) {
            KnowledgeScreenState.ListScreen -> KnowledgeListScreen(
                snapshot = state.snapshot,
                callbacks = KnowledgeListCallbacks(
                    onAddPerson = { viewModel.dispatch(KnowledgeIntent.EditPerson(null)) },
                    onOpenTransfer = { openTransfer(null) },
                    onOpenPerson = { viewModel.dispatch(KnowledgeIntent.OpenPerson(it)) },
                    onManagePerson = openManage
                )
            )
            is KnowledgeScreenState.Detail -> KnowledgeDetailScreen(
                detail = state.activeDetail?.takeIf { it.summary.id == screen.id },
                backEnabled = !hasVisibleSheet && state.editor == EditorState.Closed,
                tab = screen.tab,
                chatSearchQuery = state.chatSearchQuery,
                selectedChatDay = state.selectedChatDay,
                archivedCandidates = state.archivedCandidates,
                selfProfile = selfProfile,
                callbacks = DetailCallbacks(
                    onBack = { viewModel.dispatch(KnowledgeIntent.GoList) },
                    onSelectTab = { nextTab ->
                        if (nextTab != screen.tab) LoveBrainHaptics.threshold(haptics)
                        viewModel.dispatch(KnowledgeIntent.SelectTab(nextTab))
                    },
                    onManage = { openManage(screen.id) },
                    onPickMbti = { pickAssetFromDetail(screen.id, CatalogKind.MBTI) },
                    onPickZodiac = { pickAssetFromDetail(screen.id, CatalogKind.ZODIAC) },
                    onSearch = { viewModel.dispatch(KnowledgeIntent.UpdateChatSearch(it)) },
                    onSelectDay = { viewModel.dispatch(KnowledgeIntent.SelectChatDay(it)) },
                    onAddSupplement = { openNewSupplement(screen.id) },
                    onEditSupplement = { item -> openEditSupplement(screen.id, item.id) },
                    onDeleteSupplement = { item ->
                        viewModel.dispatch(KnowledgeIntent.DeleteSupplement(item.personId, item.id))
                    },
                    onEditObservation = { openContentEditor(screen.id, ContentEditorKind.OBSERVATION) },
                    onEditLife = { openContentEditor(screen.id, ContentEditorKind.LIFE) },
                    onEditMemories = { openContentEditor(screen.id, ContentEditorKind.MEMORIES) },
                    onEditRecent = { openContentEditor(screen.id, ContentEditorKind.RECENT) },
                    onEditInsight = { openContentEditor(screen.id, ContentEditorKind.INSIGHT) }
                )
            )
        }

        // —— 本地抽屉：叠在内容之上，由 updateTransition 承载 enter/exit ——
        KnowledgeDrawerLayer(
            transition = localDrawerTransition,
            contentKey = { it.key }
        ) { drawer, _ ->
            when (drawer.sheet) {
                LocalSheet.MANAGE_PERSON -> PersonManageSheet(
                    personId = drawer.personId?.let(::PersonId),
                    snapshot = state.snapshot,
                    onDismiss = { closeSheet() },
                    onTogglePin = { id -> viewModel.dispatch(KnowledgeIntent.TogglePin(id)); closeSheet() },
                    onEdit = { id -> closeSheet(); viewModel.dispatch(KnowledgeIntent.EditPerson(id)) },
                    onExportPerson = openTransfer,
                    onDelete = { id -> viewModel.dispatch(KnowledgeIntent.DeletePerson(id)); closeSheet() }
                )
                LocalSheet.TRANSFER -> TransferSheet(
                    viewModel = viewModel,
                    onlyPersonId = drawer.exportPersonId?.let(::PersonId),
                    peopleCount = state.snapshot.people.size,
                    onDismiss = { closeSheet(); exportPersonId = null }
                )
                LocalSheet.SUPPLEMENT -> {
                    val personId = drawer.personId?.let(::PersonId)
                    val id = drawer.supplementId
                    val requestId = drawer.requestId
                    if (personId != null && id != null && requestId != null) {
                        SupplementSheet(
                            personId = personId,
                            supplementId = id,
                            existing = state.activeDetail?.takeIf { it.summary.id == personId }?.supplements?.firstOrNull { it.id == id },
                            saving = state.formSave?.requestId == requestId,
                            callbacks = SupplementCallbacks(
                                onSave = { viewModel.dispatch(KnowledgeIntent.SaveSupplement(it, requestId)) },
                                onDelete = { item ->
                                    viewModel.dispatch(KnowledgeIntent.DeleteSupplement(item.personId, item.id))
                                    closeSheet()
                                },
                                onDismiss = { closeSheet() }
                            )
                        )
                    }
                }
                LocalSheet.CONTENT_EDITOR -> {
                    val kind = drawer.editorKind
                    val detail = state.activeDetail?.takeIf { it.summary.id.value == drawer.personId }
                    val requestId = drawer.requestId
                    if (kind != null && detail != null && requestId != null) {
                        ContentEditorSheet(
                            kind = kind,
                            detail = detail,
                            saving = state.formSave?.requestId == requestId,
                            onDismiss = { closeSheet() },
                            onSave = { submission ->
                                viewModel.dispatch(KnowledgeIntent.SaveContent(detail.summary.id, submission, requestId))
                            }
                        )
                    }
                }
                LocalSheet.ASSET_PICKER -> {
                    val targetId = drawer.personId?.let(::PersonId)
                    val targetPerson = targetId?.let { id ->
                        state.activeDetail?.summary?.takeIf { it.id == id }
                            ?: state.snapshot.people.firstOrNull { it.id == id }
                    }
                    if (targetPerson != null) {
                        AssetPickerSheet(
                            kind = state.catalog,
                            selected = if (state.catalog == CatalogKind.MBTI) targetPerson.mbti else targetPerson.zodiac,
                            onPick = { value ->
                                LoveBrainHaptics.confirm(haptics)
                                viewModel.dispatch(KnowledgeIntent.UpdatePersonCatalog(targetPerson.id, state.catalog, value))
                                closeSheet()
                            },
                            onDismiss = { closeSheet() }
                        )
                    }
                }
            }
        }

        // —— 人物编辑器：独立图层，叠在本地抽屉之上 ——
        KnowledgeDrawerLayer(
            transition = editorTransition,
            contentKey = { it.key }
        ) { target, _ ->
            PersonEditorSheet(
                editor = target.editor,
                save = state.save,
                showDiscardConfirm = state.showDiscardConfirm,
                saving = state.save is SaveStatus.Saving,
                callbacks = EditorCallbacks(
                    dispatch = viewModel::dispatch,
                    onPhotoStaged = stagedMedia
                )
            )
        }
    }
}
