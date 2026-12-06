package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 编辑抽屉对外的事件；全部由路由层转成 `KnowledgeIntent` 或暂存台账操作。 */
class EditorCallbacks(
    val dispatch: (KnowledgeIntent) -> Unit,
    /** 一张照片已落成私有文件：路由层登记台账，去留由保存后的引用关系决定。 */
    val onPhotoStaged: (String) -> Unit,
    /**
     * 保存请求即将派发。路由层在这一刻把草稿里的照片标成「等快照确认」——
     * 保存成功后编辑器立刻关闭并触发结算，而真实数据库的快照回流是异步的，不先标记就会被当孤儿删掉。
     */
    val onSaveRequested: (PersonDraft) -> Unit
)

/**
 * 新建 / 编辑人物抽屉（对齐原型 `03-editor-view.js`）。
 *
 * 解锁闭环：保存成功或放弃后 ViewModel 把 `editor` 置回 `Closed`，`hasOpenModal` 随之为 false，
 * 底栏自动解锁——抽屉自己不碰导航状态。
 *
 * 照片是真实流程：系统选择器返回 → [importPickedPhoto] 落成唯一私有文件 → 校验请求代次 → 登记台账 → 回写草稿。
 * 晚到的回调（用户已换图 / 抽屉已关）会被丢弃并删除刚写的文件，绝不覆盖之后的选择。
 *
 * @param saving 当前是否保存中：期间禁用提交与关闭
 */
@Composable
fun PersonEditorSheet(
    editor: EditorState,
    save: SaveStatus,
    showDiscardConfirm: Boolean,
    saving: Boolean,
    callbacks: EditorCallbacks
) {
    val draft = when (editor) {
        is EditorState.New -> editor.draft
        is EditorState.Editing -> editor.draft
        EditorState.Closed -> return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savingNow = saving || save is SaveStatus.Saving
    var photoPending by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf<String?>(null) }

    /** 请求代次：旧一次选图的回调若晚到，不得覆盖用户之后的选择。 */
    var photoEpoch by remember { mutableIntStateOf(0) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) {
            photoPending = false
            return@rememberLauncherForActivityResult
        }
        val epochAtPick = photoEpoch
        scope.launch {
            var written: String? = null
            try {
                written = importPickedPhoto(context, uri)
                if (epochAtPick != photoEpoch) {
                    // 用户已换图或抽屉已关：这张图没人要了，立刻删
                    deleteOwnedPrivateFile(context, written)
                    written = null
                    return@launch
                }
                callbacks.onPhotoStaged(written)
                // 回写草稿是选图的唯一目的：不写的话预览与保存的数据都不会变。
                // 系统选择器在前台期间编辑器不可操作，所以这里的 draft 就是最新草稿
                callbacks.dispatch(KnowledgeIntent.UpdateDraft(draft.copy(photoPath = written)))
            } catch (e: CancellationException) {
                if (written != null) deleteOwnedPrivateFile(context, written)
                throw e
            } catch (e: PhotoFailure) {
                if (epochAtPick == photoEpoch) photoError = e.message
            } finally {
                if (epochAtPick == photoEpoch) photoPending = false
            }
        }
    }

    // 离开组合只让晚到的回调失效，绝不在这里删暂存文件（配置变更时抽屉会重建，文件还要用）
    DisposableEffect(Unit) {
        onDispose { photoEpoch++ }
    }

    val update: (PersonDraft) -> Unit = { callbacks.dispatch(KnowledgeIntent.UpdateDraft(it)) }

    KnowledgeSheet(
        title = if (editor is EditorState.Editing) "编辑人物" else "新建人物",
        subtitle = if (editor is EditorState.Editing) "调整你的专属收藏卡" else "为一个新的故事留个位置",
        closeLabel = "关闭编辑",
        onDismiss = { if (!savingNow) callbacks.dispatch(KnowledgeIntent.RequestCloseEditor) },
        tag = KnowledgeTags.EDITOR_SHEET,
        dismissEnabled = !savingNow,
        footer = {
            PrimaryButton(
                text = if (editor is EditorState.Editing) "保存修改" else "创建人物",
                onClick = {
                    callbacks.onSaveRequested(draft)
                    callbacks.dispatch(KnowledgeIntent.SaveDraft)
                },
                enabled = draft.name.isNotBlank() && !savingNow && !photoPending,
                modifier = Modifier.fillMaxWidth().testTag(KnowledgeTags.EDITOR_SAVE)
            )
            Text(
                text = if (editor is EditorState.Editing) "仅修改人物展示信息，不会改变已有聊天记录。" else "创建后可随时编辑，关系分析将随聊天积累更新。",
                style = KnowledgeText.Caption,
                color = LoveBrainTheme.colors.textSecondary
            )
        }
    ) {
        // 实时预览：直接复用人物卡片，所见即所得
        PersonCard(summary = draft.toPreviewSummary(), size = PersonCardSize.GRID, preview = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(Spacing.md))

        FieldLabel(text = "人物昵称", hint = "必填")
        LbFieldInput(
            value = draft.name,
            onValueChange = { update(draft.copy(name = it.take(20))) },
            placeholder = "给 TA 起个名字",
            modifier = Modifier.testTag(KnowledgeTags.EDITOR_NAME),
            enabled = !savingNow
        )

        FieldLabel(text = "人物头像", hint = "左右滑动 · 12 张")
        AvatarRail(
            selected = draft.avatarIndex,
            photoSet = !draft.photoPath.isNullOrBlank(),
            enabled = !savingNow && !photoPending,
            onSelect = { index ->
                photoEpoch++
                photoError = null
                // 切回默认立绘只清草稿引用；之前暂存的照片由路由层在结算时按引用关系清掉
                update(draft.copy(avatarIndex = index, photoPath = null))
            },
            onUpload = {
                photoError = null
                photoEpoch++
                photoPending = true
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )

        FieldLabel(text = "主题色")
        PaletteSwatches(selected = draft.paletteIndex, enabled = !savingNow, onSelect = { update(draft.copy(paletteIndex = it)) })

        FieldLabel(text = "补充基本资料（选填）")
        LbFieldInput(
            value = draft.ageText,
            onValueChange = { raw -> update(draft.copy(ageText = raw.filter { it.isDigit() }.take(3))) },
            placeholder = "年龄，例如 24",
            enabled = !savingNow
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box(Modifier.weight(1f)) {
                LbFieldInput(
                    value = draft.city,
                    onValueChange = { update(draft.copy(city = it.take(20))) },
                    placeholder = "城市，例如 杭州",
                    enabled = !savingNow
                )
            }
            Box(Modifier.weight(1f)) {
                LbFieldInput(
                    value = draft.job,
                    onValueChange = { update(draft.copy(job = it.take(24))) },
                    placeholder = "职业，例如 设计师",
                    enabled = !savingNow
                )
                }
            }
        Spacer(Modifier.height(Spacing.sm))
        CatalogPicker(
            title = "MBTI",
            entries = KnowledgeCatalog.mbti,
            selected = draft.mbti,
            enabled = !savingNow,
            onSelect = { update(draft.copy(mbti = it)) }
        )
        Spacer(Modifier.height(Spacing.sm))
        CatalogPicker(
            title = "星座",
            entries = KnowledgeCatalog.zodiac,
            selected = draft.zodiac,
            enabled = !savingNow,
            onSelect = { update(draft.copy(zodiac = it)) }
        )

        val saveError = (save as? SaveStatus.Failed)?.message
        val shownError = saveError ?: photoError
        if (shownError != null) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = shownError,
                style = KnowledgeText.Small,
                color = LoveBrainTheme.colors.error,
                modifier = Modifier.testTag(KnowledgeTags.EDITOR_ERROR)
            )
        }
    }

    // 脏检查确认浮层：盖在抽屉之上，用 Compose 内嵌层而不是 AlertDialog
    if (showDiscardConfirm) {
        DiscardConfirmLayer(
            onKeepEditing = { callbacks.dispatch(KnowledgeIntent.DismissDiscardConfirm) },
            onConfirmDiscard = { callbacks.dispatch(KnowledgeIntent.ConfirmDiscard) }
        )
    }
}

/** 预览用的摘要：没有 id 与分数，雷达区不画。 */
private fun PersonDraft.toPreviewSummary(): PersonSummary = PersonSummary(
    id = PersonId("draft"),
    name = name,
    bio = listOfNotNull(
        ageText.takeIf { it.isNotBlank() }?.let { "${it}岁" },
        city.takeIf { it.isNotBlank() },
        job.takeIf { it.isNotBlank() }
    ).joinToString(" · "),
    mbti = mbti,
    zodiac = zodiac,
    paletteIndex = paletteIndex,
    avatarIndex = avatarIndex,
    photoPath = photoPath
)

@Composable
private fun FieldLabel(text: String, hint: String? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm, bottom = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text, style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.dark)
        hint?.let { Text(it, style = KnowledgeText.Caption, color = palette.textSecondary) }
    }
}

@Composable
private fun AvatarRail(
    selected: Int,
    photoSet: Boolean,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onUpload: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AssetRegistry.ROLE_AVATAR_PATHS.indices.forEach { index ->
            val isSelected = index == selected && !photoSet
            PressScaleBox(
                onClick = { onSelect(index) },
                enabled = enabled,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(palette.soft)
                    .semantics { contentDescription = "默认头像 ${index + 1}" }
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.line, CircleShape)
            ) {
                RoleAvatar(avatarIndex = index, modifier = Modifier.size(48.dp).clip(CircleShape))
            }
        }
        PressScaleBox(
            onClick = onUpload,
            enabled = enabled,
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(palette.soft)
                .border(1.dp, if (photoSet) palette.accent else palette.line, CircleShape)
                .semantics { contentDescription = "上传照片" }
        ) {
            Text(
                if (photoSet) "已选" else "＋照片",
                style = KnowledgeText.Tiny,
                color = if (photoSet) palette.accent else palette.textSecondary
            )
        }
    }
}

/** 6 套人物配色点选。 */
@Composable
private fun PaletteSwatches(selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        LoveBrainDesignTokens.personPalettes.forEach { item: PersonPalette ->
            val isSelected = item.index == selected
            PressScaleBox(
                onClick = { onSelect(item.index) },
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(item.bg2)
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) item.tone else LoveBrainTheme.colors.line, RoundedCornerShape(10.dp))
                    .semantics { contentDescription = item.name }
            ) {
                Text(item.name, style = KnowledgeText.Tiny, color = item.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * MBTI / 星座的真实选择：一排可横滑的芯片，含「未填写」清空项。
 * 原型用原生 `<select>`；这里用芯片行而不是 Material 下拉菜单，16 型 MBTI 一屏可见、无需二次展开。
 */
@Composable
private fun CatalogPicker(
    title: String,
    entries: List<CatalogEntry>,
    selected: String?,
    enabled: Boolean,
    onSelect: (String?) -> Unit
) {
    FieldLabel(text = title)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Chip(text = "未填写", selected = selected == null, onClick = { onSelect(null) }, enabled = enabled)
        entries.forEach { entry ->
            Chip(
                text = if (title == "MBTI") entry.value else entry.title,
                selected = entry.value == selected,
                onClick = { onSelect(entry.value) },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = "${title} ${entry.title}" }
            )
        }
    }
}

/** 脏检查确认浮层（原型 `confirmUI`）：盖住整个内容区，吞掉点击不下传；不用 AlertDialog。 */
@Composable
fun DiscardConfirmLayer(onKeepEditing: () -> Unit, onConfirmDiscard: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .testTag(KnowledgeTags.DISCARD_CONFIRM),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(Spacing.xl)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.paper)
                .padding(Spacing.lg)
        ) {
            Text("放弃本次修改？", style = KnowledgeText.PageTitle, color = palette.dark)
            Spacer(Modifier.height(Spacing.xs))
            Text("尚未保存的内容将丢失。", style = KnowledgeText.Body, color = palette.textSecondary)
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton(text = "继续编辑", onClick = onKeepEditing, modifier = Modifier.weight(1f))
                DangerButton(text = "放弃修改", onClick = onConfirmDiscard, modifier = Modifier.weight(1f))
            }
        }
    }
}
