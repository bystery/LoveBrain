package com.lovebrain.app.ui.knowledge

import android.widget.Toast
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
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.KnowledgeEffect
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import java.util.UUID

/** 路由内自持的抽屉：开关留在这里，同时经 `SetLocalModalOpen` 让 `hasOpenModal` 跟上底栏锁。 */
enum class LocalSheet { MANAGE_PERSON, TRANSFER, ASSET_PICKER, SUPPLEMENT, CONTENT_EDITOR }

/** 当前编辑器里的草稿；编辑器关闭时为 null。 */
private fun currentDraft(editor: EditorState): PersonDraft? = when (editor) {
    is EditorState.New -> editor.draft
    is EditorState.Editing -> editor.draft
    EditorState.Closed -> null
}

/**
 * 知识库双视图（人物列表 / 人物详情 3 Tab）的路由壳：订阅 state、收集 effects、叠放抽屉。
 *
 * `MainActivity` 没有订阅 `viewModel.effects`，所以 [KnowledgeEffect] 在这里落地：
 * 轻提示走 Toast，与首页 `HomeEffect.ShowMessage` 的处理方式一致。
 *
 * 返回键优先级：抽屉各自带 `BackHandler` 且后组合者优先；详情页的返回只在没有任何抽屉时启用，
 * 所以「有抽屉 → 先关抽屉；无抽屉 → 回列表」。
 *
 */
@Composable
fun KnowledgeRoute(viewModel: KnowledgeViewModel) {
    val state by viewModel.uiState.collectAsState()
    val palette = LoveBrainTheme.colors
    val context = LocalContext.current

    var localSheet by rememberSaveable { mutableStateOf<LocalSheet?>(null) }
    var sheetPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    /** 正在编辑的补充互动 id；null 表示新建。 */
    var supplementId by rememberSaveable { mutableStateOf<String?>(null) }
    var contentEditorKind by rememberSaveable { mutableStateOf<ContentEditorKind?>(null) }
    /** 「只导出这一个人」的意图；null 表示全量。 */
    var exportPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    /**
     * 本组合是否还没处理完开场。`remember` 不保存状态，所以首次组合与进程重建后的组合它都是 false；
     * 区别在于 [localSheet]：首次组合它必然为空，只有重建才会带着非空值进场。
     * 所以「开场未处理完 + 抽屉非空」= 这抽屉是恢复带回来的，不是运行期打开的。
     */
    var opening by remember { mutableStateOf(true) }
    val restored = opening && localSheet != null
    LaunchedEffect(Unit) { opening = false }

    fun closeSheet() {
        localSheet = null
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            if (effect is KnowledgeEffect.ShowMessage) {
                Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 进程重建后，恢复出来的抽屉若依赖的状态已不在（新 ViewModel 的详情与编辑器是空的），渲染不出来，
    // 却仍把底栏锁住：先关掉它。
    //
    // Why 只查「恢复出来的」而不查运行期打开的：运行期点展牌时编辑器要等仓库查完详情才开，
    // 那几帧里 editor 还是 Closed。若把「编辑器还没加载好」也当悬空关掉，图鉴选择器会在编辑抽屉
    // 弹出之前就被秒关，用户永远看不到它。恢复出来的抽屉则是另一回事：新 ViewModel 从空状态起步，
    // 不会自己把编辑器或详情加载出来，只能由这里关掉
    if (restored && localSheet != null) {
        val detailId = (state.screen as? KnowledgeScreenState.Detail)?.id
        val sheetSupported = when (localSheet) {
            LocalSheet.MANAGE_PERSON -> sheetPersonId != null && state.snapshot.people.any { it.id.value == sheetPersonId }
            LocalSheet.SUPPLEMENT -> sheetPersonId != null && detailId?.value == sheetPersonId
            LocalSheet.CONTENT_EDITOR -> contentEditorKind != null && state.activeDetail != null
            LocalSheet.ASSET_PICKER -> currentDraft(state.editor) != null
            LocalSheet.TRANSFER -> true
            null -> true
        }
        if (!sheetSupported) {
            LaunchedEffect(localSheet) { closeSheet() }
        }
    }

    val hasLocalSheet = localSheet != null
    // 进出抽屉都同步给 ViewModel：进入时派 true；离开时在 onDispose 里必派 false，杜绝异常离场把底栏永久锁死
    DisposableEffect(viewModel, hasLocalSheet) {
        viewModel.dispatch(KnowledgeIntent.SetLocalModalOpen(hasLocalSheet))
        onDispose {
            if (hasLocalSheet) viewModel.dispatch(KnowledgeIntent.SetLocalModalOpen(false))
        }
    }

    val stagedMedia = rememberStagedMedia(viewModel, state, hasLocalSheet)

    val openManage: (PersonId) -> Unit = { id ->
        sheetPersonId = id.value
        localSheet = LocalSheet.MANAGE_PERSON
    }
    val openTransfer: (PersonId?) -> Unit = { id ->
        exportPersonId = id?.value
        localSheet = LocalSheet.TRANSFER
    }
    /** 详情页展牌：打开编辑抽屉并弹出图鉴选值。 */
    val pickAssetFromDetail: (PersonId, CatalogKind) -> Unit = { id, kind ->
        viewModel.dispatch(KnowledgeIntent.SelectCatalog(kind))
        viewModel.dispatch(KnowledgeIntent.EditPerson(id))
        localSheet = LocalSheet.ASSET_PICKER
    }
    /** 新建补充互动的会话级 id：路由层生成，保存时作为互动 id。 */
    fun openNewSupplement(personId: PersonId) {
        sheetPersonId = personId.value
        supplementId = "sup_${UUID.randomUUID().toString().take(8)}"
        localSheet = LocalSheet.SUPPLEMENT
    }
    fun openEditSupplement(personId: PersonId, id: String) {
        sheetPersonId = personId.value
        supplementId = id
        localSheet = LocalSheet.SUPPLEMENT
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
                backEnabled = !hasLocalSheet && state.editor == EditorState.Closed,
                tab = screen.tab,
                chatSearchQuery = state.chatSearchQuery,
                selectedChatDay = state.selectedChatDay,
                archivedCandidates = state.archivedCandidates,
                audio = { path, _ -> AudioBar(audioPath = path) },
                callbacks = DetailCallbacks(
                    onBack = { viewModel.dispatch(KnowledgeIntent.GoList) },
                    onSelectTab = { viewModel.dispatch(KnowledgeIntent.SelectTab(it)) },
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
                    onEditObservation = { contentEditorKind = ContentEditorKind.OBSERVATION; localSheet = LocalSheet.CONTENT_EDITOR },
                    onEditLife = { contentEditorKind = ContentEditorKind.LIFE; localSheet = LocalSheet.CONTENT_EDITOR },
                    onEditMemories = { contentEditorKind = ContentEditorKind.MEMORIES; localSheet = LocalSheet.CONTENT_EDITOR },
                    onEditRecent = { contentEditorKind = ContentEditorKind.RECENT; localSheet = LocalSheet.CONTENT_EDITOR },
                    onEditInsight = { contentEditorKind = ContentEditorKind.INSIGHT; localSheet = LocalSheet.CONTENT_EDITOR }
                )
            )
        }

        // —— 本地抽屉：叠在内容之上 ——
        when (localSheet) {
            LocalSheet.MANAGE_PERSON -> PersonManageSheet(
                personId = sheetPersonId?.let(::PersonId),
                snapshot = state.snapshot,
                onDismiss = { closeSheet() },
                onTogglePin = { id -> viewModel.dispatch(KnowledgeIntent.TogglePin(id)); closeSheet() },
                onEdit = { id -> closeSheet(); viewModel.dispatch(KnowledgeIntent.EditPerson(id)) },
                onExportPerson = openTransfer,
                onDelete = { id -> viewModel.dispatch(KnowledgeIntent.DeletePerson(id)); closeSheet() }
            )
            LocalSheet.TRANSFER -> TransferSheet(
                viewModel = viewModel,
                onlyPersonId = exportPersonId?.let(::PersonId),
                peopleCount = state.snapshot.people.size,
                onDismiss = { closeSheet(); exportPersonId = null }
            )
            LocalSheet.SUPPLEMENT -> {
                val personId = sheetPersonId?.let(::PersonId)
                if (personId != null) {
                    SupplementSheet(
                        personId = personId,
                        supplementId = supplementId.orEmpty(),
                        existing = state.activeDetail?.takeIf { it.summary.id == personId }?.supplements?.firstOrNull { it.id == supplementId },
                        callbacks = SupplementCallbacks(
                            onSave = { item ->
                                closeSheet()
                                viewModel.dispatch(KnowledgeIntent.SaveSupplement(item))
                            },
                            onDelete = { item ->
                                viewModel.dispatch(KnowledgeIntent.DeleteSupplement(item.personId, item.id))
                                closeSheet()
                            },
                            onDismiss = { closeSheet() },
                            onAudioWritten = stagedMedia
                        )
                    )
                }
            }
            LocalSheet.CONTENT_EDITOR -> {
                val kind = contentEditorKind
                val detail = state.activeDetail
                if (kind != null && detail != null) {
                    ContentEditorSheet(
                        kind = kind,
                        detail = detail,
                        onDismiss = { closeSheet() },
                        onSave = { editorKind, result ->
                            val personId = detail.summary.id
                            val v = result.values
                            when (editorKind) {
                                ContentEditorKind.OBSERVATION -> viewModel.dispatch(
                                    KnowledgeIntent.UpdateObservation(
                                        personId, v[2], ContentEditing.buildObservation(v[0], v[1], v[3], v[4], v[5])
                                    )
                                )
                                ContentEditorKind.LIFE -> viewModel.dispatch(
                                    KnowledgeIntent.ReplaceLifeItems(personId, ContentEditing.parseLife(v[0], detail.life))
                                )
                                ContentEditorKind.MEMORIES -> viewModel.dispatch(
                                    KnowledgeIntent.ReplaceMemories(personId, ContentEditing.parseMemories(v[0], detail.memories))
                                )
                                ContentEditorKind.RECENT -> viewModel.dispatch(
                                    KnowledgeIntent.UpdateRecentStatus(personId, ContentEditing.buildRecent(v[0], v[1], v[2]))
                                )
                                ContentEditorKind.INSIGHT -> viewModel.dispatch(
                                    KnowledgeIntent.UpdateInsight(personId, ContentEditing.buildInsight(v[0], v[1]))
                                )
                            }
                            closeSheet()
                        }
                    )
                }
            }
            // 图鉴选择器不在这里：它要盖在编辑抽屉之上，在编辑抽屉之后单独组合
            LocalSheet.ASSET_PICKER -> Unit
            null -> Unit
        }

        // —— 编辑抽屉：唯一进 hasOpenModal 的模态，盖在本地抽屉之上 ——
        if (state.editor is EditorState.New || state.editor is EditorState.Editing) {
            PersonEditorSheet(
                editor = state.editor,
                save = state.save,
                showDiscardConfirm = state.showDiscardConfirm,
                saving = state.save is SaveStatus.Saving,
                callbacks = EditorCallbacks(
                    dispatch = viewModel::dispatch,
                    onPhotoStaged = stagedMedia
                )
            )
        }

        // —— 图鉴选择器：从详情展牌进来时编辑抽屉同时在开，它必须盖在最上面才看得见 ——
        if (localSheet == LocalSheet.ASSET_PICKER) {
            val picked = currentDraft(state.editor)
            if (picked != null) {
                AssetPickerSheet(
                    kind = state.catalog,
                    selected = if (state.catalog == CatalogKind.MBTI) picked.mbti else picked.zodiac,
                    onPick = { value ->
                        // 用派发时刻的最新草稿：进选择器之后用户可能已经在编辑器里选过照片，旧快照会把它冲掉
                        val latest = currentDraft(viewModel.uiState.value.editor)
                        if (latest != null) {
                            viewModel.dispatch(
                                KnowledgeIntent.UpdateDraft(
                                    if (state.catalog == CatalogKind.MBTI) latest.copy(mbti = value) else latest.copy(zodiac = value)
                                )
                            )
                        }
                        closeSheet()
                    },
                    onDismiss = { closeSheet() }
                )
            }
        }
    }
}
