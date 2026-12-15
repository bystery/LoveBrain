package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 编辑抽屉对外的事件；全部由路由层转成 `KnowledgeIntent` 或暂存台账操作。 */
class EditorCallbacks(
    val dispatch: (KnowledgeIntent) -> Unit,
    /** 一张照片已落成私有文件：路由层登记台账，去留由保存后的引用关系决定。 */
    val onPhotoStaged: (String) -> Unit
)

/**
 * 年龄输入的即时校验：与 `SavePersonUseCase` 是同一条规则（留空合法，否则须在 1–120）。
 * 输入框只放行数字，所以这里只需判范围；返回 null 表示合法。
 */
internal fun ageInputError(raw: String): String? {
    val age = raw.trim()
    if (age.isEmpty()) return null
    val valid = age.toIntOrNull()?.let { it in 1..120 } == true
    return if (valid) null else "请输入 1–120 之间的年龄，或留空。"
}

/**
 * 新建 / 编辑人物抽屉。
 *
 * 解锁闭环：保存成功或放弃后 ViewModel 把 `editor` 置回 `Closed`，`hasOpenModal` 随之为 false，
 * 底栏自动解锁——抽屉自己不碰导航状态。
 *
 * 照片是真实流程：系统选择器返回 → 共享媒体端口 落成唯一私有文件 → 校验请求代次 → 登记台账 → 回写草稿。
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
    val media = LocalPrivateMediaStore.current
    val haptics = LocalHapticFeedback.current
    val latestDraft by rememberUpdatedState(draft)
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
                written = media.saveAvatar(uri.toString())
                if (epochAtPick != photoEpoch) {
                    // 用户已换图或抽屉已关：这张图没人要了，立刻删
                    media.discardUnreferenced(listOf(written))
                    written = null
                    return@launch
                }
                callbacks.onPhotoStaged(written)
                // 回写草稿是选图的唯一目的：不写的话预览与保存的数据都不会变。
                callbacks.dispatch(KnowledgeIntent.UpdateDraft(latestDraft.copy(photoPath = written)))
            } catch (e: CancellationException) {
                written?.let { key ->
                    withContext(NonCancellable) {
                        try {
                            media.discardUnreferenced(listOf(key))
                        } catch (cleanup: IOException) {
                            e.addSuppressed(cleanup)
                        }
                    }
                }
                throw e
            } catch (e: IOException) {
                if (epochAtPick == photoEpoch) photoError = e.message ?: "图片读取失败，请重试。"
            } finally {
                if (epochAtPick == photoEpoch) photoPending = false
            }
        }
    }

    // 离开组合只让晚到的回调失效，绝不在这里删暂存文件（配置变更时抽屉会重建，文件还要用）
    DisposableEffect(Unit) {
        onDispose { photoEpoch++ }
    }

    /** 任何改稿的唯一出口。页脚错误说的都是「改之前那份草稿」的问题：一改稿就一并复位——保存失败的由 ViewModel 清，选图失败的在这里清，年龄的是纯派生自然跟上。 */
    val update: (PersonDraft) -> Unit = {
        photoError = null
        callbacks.dispatch(KnowledgeIntent.UpdateDraft(it))
    }

    // 年龄规则前移到输入框：与 `SavePersonUseCase` 同一条判定、同一句文案，
    // 填了 0 或 121 立刻红描边，而不是等按了保存才被用例拒绝
    val ageError = ageInputError(draft.ageText)

    KnowledgeSheet(
        title = if (editor is EditorState.Editing) "编辑人物" else "新建人物",
        subtitle = if (editor is EditorState.Editing) "调整你的专属收藏卡" else "为一个新的故事留个位置",
        closeLabel = "关闭编辑",
        onDismiss = { if (!savingNow) callbacks.dispatch(KnowledgeIntent.RequestCloseEditor) },
        tag = KnowledgeTags.EDITOR_SHEET,
        dismissEnabled = !savingNow,
        // 三者都是「当前草稿」的错误，改稿即复位：保存失败（ViewModel 在 UpdateDraft 清）、选图失败（update 清）、年龄超范围（派生）
        error = (save as? SaveStatus.Failed)?.message ?: photoError ?: ageError,
        errorTag = KnowledgeTags.EDITOR_ERROR,
        footer = {
            PrimaryButton(
                text = if (editor is EditorState.Editing) "保存修改" else "创建人物",
                onClick = { callbacks.dispatch(KnowledgeIntent.SaveDraft) },
                enabled = draft.name.isNotBlank() && !savingNow && !photoPending,
                modifier = Modifier.fillMaxWidth().testTag(KnowledgeTags.EDITOR_SAVE)
            )
            Text(
                text = if (editor is EditorState.Editing) "仅修改人物展示信息，不会改变已有聊天记录。" else "创建后可随时编辑，关系分析将随聊天积累更新。",
                style = KnowledgeText.FooterNote,
                color = KnowledgeInk.ink(LoveBrainTheme.colors, KnowledgeInk.MUTED),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.FOOTER_NOTE_TOP)
            )
        }
    ) {
        // 实时预览：使用 preview=true 隐藏雷达，所见即所得
        Box(modifier = Modifier.fillMaxWidth().padding(bottom = KnowledgeSpec.PREVIEW_BOTTOM), contentAlignment = Alignment.Center) {
            PersonCard(summary = draft.toPreviewSummary(), size = PersonCardSize.PREVIEW, preview = true)
        }

        PersonEditorFieldLabel(text = "人物昵称", hint = "必填")
        LbFieldInput(
            value = draft.name,
            onValueChange = { update(draft.copy(name = it.take(20))) },
            placeholder = "给 TA 起个名字",
            modifier = Modifier.testTag(KnowledgeTags.EDITOR_NAME),
            enabled = !savingNow,
            textStyle = KnowledgeText.FieldInput
        )

        PersonEditorSectionLabel(text = "人物头像", hint = "上传照片或左右滑选 12 张")
        AvatarRail(
            selected = draft.avatarIndex,
            photoPath = draft.photoPath,
            enabled = !savingNow && !photoPending,
            onSelect = { index ->
                photoEpoch++
                if (!draft.photoPath.isNullOrBlank() || index != draft.avatarIndex) {
                    LoveBrainHaptics.threshold(haptics)
                }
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

        PersonEditorSectionLabel(text = "主题色")
        PaletteSwatches(selected = draft.paletteIndex, enabled = !savingNow) { index ->
            if (index != draft.paletteIndex) LoveBrainHaptics.threshold(haptics)
            update(draft.copy(paletteIndex = index))
        }

        // 「补充基本资料（选填）」始终展开——字段不多，折叠只会增加一次多余点击
        HorizontalRule(modifier = Modifier.padding(top = KnowledgeSpec.MORE_TOP))
        Text(
            text = "补充基本资料（选填）",
            style = KnowledgeSpec.MORE,
            color = KnowledgeInk.ink(LoveBrainTheme.colors, KnowledgeInk.MUTED),
            modifier = Modifier.padding(top = KnowledgeSpec.MORE_PADDING_TOP)
        )
        PersonEditorFieldLabel(text = "年龄")
        LbFieldInput(
            value = draft.ageText,
            onValueChange = { raw -> update(draft.copy(ageText = raw.filter { it.isDigit() }.take(3))) },
            placeholder = "年龄，例如 24",
            enabled = !savingNow,
            hasError = ageError != null,
            textStyle = KnowledgeText.FieldInput
        )
        Row(modifier = Modifier.padding(top = KnowledgeSpec.FIELD_GAP), horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.INPUTS_GAP)) {
            // 两栏各自是「字段名在上、输入框在下」：必须纵向排，叠放会让字段名盖在输入框上
            Column(modifier = Modifier.weight(1f)) {
                PersonEditorFieldLabel(text = "城市")
                LbFieldInput(
                    value = draft.city,
                    onValueChange = { update(draft.copy(city = it.take(20))) },
                    placeholder = "城市，例如 杭州",
                    enabled = !savingNow,
                    textStyle = KnowledgeText.FieldInput
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                PersonEditorFieldLabel(text = "职业")
                LbFieldInput(
                    value = draft.job,
                    onValueChange = { update(draft.copy(job = it.take(24))) },
                    placeholder = "职业，例如 设计师",
                    enabled = !savingNow,
                    textStyle = KnowledgeText.FieldInput
                )
            }
        }
        CatalogPicker(
            title = "MBTI",
            entries = KnowledgeCatalog.mbti,
            selected = draft.mbti,
            enabled = !savingNow
        ) { picked ->
            if (picked != draft.mbti) LoveBrainHaptics.threshold(haptics)
            update(draft.copy(mbti = picked))
        }
        CatalogPicker(
            title = "星座",
            entries = KnowledgeCatalog.zodiac,
            selected = draft.zodiac,
            enabled = !savingNow
        ) { picked ->
            if (picked != draft.zodiac) LoveBrainHaptics.threshold(haptics)
            update(draft.copy(zodiac = picked))
        }
    }

    // 脏检查确认浮层：盖在抽屉之上，用 Compose 内嵌层而不是 AlertDialog
    if (showDiscardConfirm) {
        ConfirmLayer(
            title = "放弃本次修改？",
            body = "尚未保存的内容将丢失。",
            cancelText = "继续编辑",
            confirmText = "放弃修改",
            danger = true,
            confirmTag = KnowledgeTags.DISCARD_CONFIRM,
            onCancel = { callbacks.dispatch(KnowledgeIntent.DismissDiscardConfirm) },
            onConfirm = { callbacks.dispatch(KnowledgeIntent.ConfirmDiscard) }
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

/** 输入框上方的字段名 + 右侧提示。 */
@Composable
internal fun PersonEditorFieldLabel(text: String, hint: String? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.FIELD_LABEL_TOP, bottom = KnowledgeSpec.FIELD_LABEL_BOTTOM),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text, style = KnowledgeText.FieldLabel, color = palette.dark)
        hint?.let {
            Text(
                text = it,
                style = KnowledgeText.FieldHint,
                color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                modifier = Modifier.padding(start = KnowledgeSpec.FIELD_GAP)
            )
        }
    }
}

/** 分区名：头像、主题色这类非输入项的标题。 */
@Composable
private fun PersonEditorSectionLabel(text: String, hint: String? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.SECTION_LABEL_TOP, bottom = KnowledgeSpec.SECTION_LABEL_BOTTOM),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = KnowledgeText.SectionLabel, color = palette.dark)
        hint?.let {
            Text(
                text = it,
                style = KnowledgeText.FieldHint,
                color = KnowledgeInk.ink(palette, KnowledgeInk.ACTION),
                modifier = Modifier.padding(start = KnowledgeSpec.FIELD_GAP)
            )
        }
    }
}
