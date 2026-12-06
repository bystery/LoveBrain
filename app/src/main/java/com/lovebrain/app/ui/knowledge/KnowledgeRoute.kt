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
import com.lovebrain.app.feature.knowledge.KnowledgeUiState
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.PersonDetail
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
 * 屏上这个人物的详情；不在详情页、或详情还是**上一个人**的（切人物后新详情尚未加载）都返回 null。
 *
 * 切人物存在一个窗口：`screen` 已是新人物，`activeDetail` 还是旧人物的。此时旧详情里的音频引用
 * 不能当作「可见」——它们属于已经离开视野的人。
 */
private fun onScreenDetail(state: KnowledgeUiState): PersonDetail? {
    val id = (state.screen as? KnowledgeScreenState.Detail)?.id ?: return null
    return state.activeDetail?.takeIf { it.summary.id == id }
}

/**
 * 本次路由**确实可见**的持久引用：快照里全部人物的照片 + 屏上这个人物详情里的音频。
 * 快照只含人物摘要，音频引用只在详情在屏时可见，所以音频那一半由 [onScreenDetail] 决定有没有。
 */
private class VisibleReferences(state: KnowledgeUiState) {
    val files: Set<String> = referencedMediaFiles(
        photoPaths = state.snapshot.people.map { it.photoPath },
        audioPaths = onScreenDetail(state)?.supplements?.map { it.audioPath }.orEmpty()
    )

    /** 音频引用当前是否可见。为 false 时任何音频都不参与结算：看不见引用不等于没有引用。 */
    val audio: Boolean = onScreenDetail(state) != null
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
 * 文件结算只做集合差：「本会话写过的」减「状态里仍被引用的」，在编辑器与抽屉全部关闭时执行。
 * 不推断保存成功与否——那要靠一串副作用的先后顺序，时序一错或进程一重建就会误删。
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
    /** 本次会话写过的照片与音频：挺过旋转与进程重建。 */
    var ledger by rememberSaveable(stateSaver = SessionFileLedger.Saver) { mutableStateOf(SessionFileLedger()) }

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
        // SharedFlow 是广播：这里只落地轻提示，ExportReady 由 TransferSheet 自己收集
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

    // 快照就绪闸门：仓库发射过一次之后，引用集合才可信。进程重建的首帧是 ViewModel 的默认空快照，
    // 此时结算会把有效文件当孤儿。「快照非空」或「详情已加载」都是仓库已发射的证据
    val snapshotReady = state.snapshot.people.isNotEmpty() || state.activeDetail != null

    // 结算：编辑器与抽屉全部关闭时，草稿已消失、引用关系是最终态。
    // 只删「写过、不在等确认、且确实无人引用」的文件；音频只在它的详情在屏时才参与结算。
    //
    // Why 以快照为键而不是以「关闭」为键：保存成功后编辑器立刻关闭，而真实数据库的快照回流是异步的。
    // 若在关闭那一刻就结算，会赶在快照吐出新引用之前把刚保存的文件当孤儿删掉。
    // 以快照为键意味着每一次结算看到的都是**已经到达**的引用；写库成功后快照总会再发射一次，
    // 那一次结算里新引用已在场，文件自然被保留。
    //
    // 等确认的文件只在「这次保存确定没成」时才释放豁免，而唯一无时序依赖的证据是 [SaveStatus.Failed]：
    // 它出现时编辑器还开着，此刻释放不会触发结算；等用户放弃、编辑器关闭时文件无人引用，才会被清理。
    // 成功路径不经过 Failed，豁免由引用确认自然消解
    val everythingClosed = state.editor == EditorState.Closed && !hasLocalSheet
    LaunchedEffect(everythingClosed, snapshotReady, state.snapshot, state.activeDetail, state.screen, ledger) {
        if (!everythingClosed || !snapshotReady) return@LaunchedEffect
        val visible = VisibleReferences(state)
        val result = ledger.settle(visible.files, audioReferenced = visible.audio)
        if (result.orphans.isEmpty() && result.ledger == ledger) return@LaunchedEffect
        deleteOwnedFiles(context, result.orphans)
        ledger = result.ledger
    }
    LaunchedEffect(state.save is SaveStatus.Failed) {
        if (state.save is SaveStatus.Failed && ledger.awaiting.isNotEmpty()) ledger = ledger.finishSave()
    }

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
                detail = state.activeDetail,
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
                onDismiss = { closeSheet(); exportPersonId = null },
                onImport = { envelope -> closeSheet(); viewModel.dispatch(KnowledgeIntent.ImportPortable(envelope)) }
            )
            LocalSheet.SUPPLEMENT -> {
                val personId = sheetPersonId?.let(::PersonId)
                if (personId != null) {
                    SupplementSheet(
                        personId = personId,
                        supplementId = supplementId.orEmpty(),
                        existing = state.activeDetail?.supplements?.firstOrNull { it.id == supplementId },
                        callbacks = SupplementCallbacks(
                            onSave = { item ->
                                // 保存请求在飞：这段音频的去留等快照确认引用，期间不算孤儿
                                ledger = ledger.await(listOf(item.audioPath))
                                closeSheet()
                                viewModel.dispatch(KnowledgeIntent.SaveSupplement(item))
                            },
                            onDelete = { item ->
                                viewModel.dispatch(KnowledgeIntent.DeleteSupplement(item.personId, item.id))
                                closeSheet()
                            },
                            onDismiss = { closeSheet() },
                            onAudioWritten = { name -> ledger = ledger.record(name) }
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
                    onPhotoStaged = { name -> ledger = ledger.record(name) },
                    // 保存成功后编辑器立刻关闭并触发结算，而快照回流是异步的：先把草稿照片标成等确认
                    onSaveRequested = { draft -> ledger = ledger.await(listOf(draft.photoPath)) }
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
