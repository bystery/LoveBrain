package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary

/**
 * 人物管理抽屉：特别关注切换 / 编辑 / 导出单人 / 删除。
 *
 * 删除走居中确认层，不用 AlertDialog。
 * [personId] 对应的人物已不在快照里时整张抽屉不渲染——删完人之后抽屉自然消失。
 */
@Composable
fun PersonManageSheet(
    personId: PersonId?,
    snapshot: KnowledgeSnapshot,
    onDismiss: () -> Unit,
    onTogglePin: (PersonId) -> Unit,
    onEdit: (PersonId) -> Unit,
    onExportPerson: (PersonId) -> Unit,
    onDelete: (PersonId) -> Unit
) {
    val person: PersonSummary = snapshot.people.firstOrNull { it.id == personId } ?: return
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val isPinned = person.id == snapshot.pinnedId
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    KnowledgeSheet(
        title = "人物管理",
        subtitle = "你的收藏，由你决定",
        closeLabel = "关闭人物管理",
        onDismiss = onDismiss,
        tag = KnowledgeTags.MANAGE_SHEET,
        footer = {
            SecondaryButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = KnowledgeSpec.ACTION_CANCEL_TOP)
            )
        }
    ) {
        // 人物头：51dp 圆角头像 + 衬线名字 + 阶段，底下一根分隔线
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = KnowledgeSpec.MANAGE_HEAD_BOTTOM),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PersonPortrait(
                avatarIndex = person.avatarIndex,
                photoFileName = person.photoPath,
                modifier = Modifier
                    .size(KnowledgeSpec.MANAGE_AVATAR)
                    .clip(RoundedCornerShape(KnowledgeSpec.MANAGE_AVATAR_RADIUS))
                    .background(palette.soft)
            )
            Spacer(modifier = Modifier.width(KnowledgeSpec.MANAGE_HEAD_GAP))
            Column {
                Text(person.name, style = KnowledgeText.ManageName, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = person.phase.wireValue,
                    style = KnowledgeText.ManageNote,
                    color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                    modifier = Modifier.padding(top = KnowledgeSpec.MANAGE_NOTE_TOP)
                )
            }
        }
        HorizontalRule()
        Spacer(modifier = Modifier.height(KnowledgeSpec.MANAGE_HEAD_MARGIN_BOTTOM))
        ActionRow(
            icon = LbIcons.PushPin,
            title = if (isPinned) "取消特别关注" else "设为特别关注",
            note = if (isPinned) null else if (snapshot.pinnedId != null) "替换当前主角" else "主角展示",
            onClick = { onTogglePin(person.id) }
        )
        ActionRow(icon = LbIcons.Edit, title = "编辑人物", note = "昵称、头像、配色等", onClick = { onEdit(person.id) })
        ActionRow(icon = LbIcons.Export, title = "导出人物", note = null, onClick = { onExportPerson(person.id) })
        ActionRow(icon = LbIcons.Trash, title = "删除人物", note = null, danger = true, onClick = { confirmDelete = true })
    }

    if (confirmDelete) {
        ConfirmLayer(
            title = "删除「${person.name}」",
            body = "此操作将移除该人物档案，历史费用统计仍会匿名保留",
            cancelText = "取消",
            confirmText = "确认删除",
            danger = true,
            confirmTag = KnowledgeTags.DELETE_CONFIRM,
            onCancel = { confirmDelete = false },
            onConfirm = {
                LoveBrainHaptics.confirm(haptics)
                onDelete(person.id)
            }
        )
    }
}
