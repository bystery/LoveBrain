package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary

/**
 * 人物管理抽屉（对齐原型 `openManage`）：特别关注切换 / 编辑 / 导出单人 / 删除（内联二次确认）。
 *
 * 删除确认走抽屉内的「点一次变红字、再点才执行」（原型同款），不用 AlertDialog。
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
    val isPinned = person.id == snapshot.pinnedId
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    KnowledgeSheet(
        title = "人物管理",
        subtitle = "你的收藏，由你决定",
        closeLabel = "关闭人物管理",
        onDismiss = onDismiss,
        tag = KnowledgeTags.MANAGE_SHEET
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PersonPortrait(
                avatarIndex = person.avatarIndex,
                photoFileName = person.photoPath,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(28.dp))
            )
            Spacer(Modifier.size(Spacing.md))
            Column {
                Text(person.name, style = KnowledgeText.PageTitle, color = palette.dark)
                Text(person.phase.wireValue, style = KnowledgeText.Caption, color = palette.textSecondary)
            }
        }

        ManageAction(
            title = if (isPinned) "取消特别关注" else "设为特别关注",
            note = if (isPinned) null else if (snapshot.pinnedId != null) "替换当前主角" else "主角展示",
            onClick = { onTogglePin(person.id) }
        )
        ManageAction(title = "编辑人物", note = "昵称、头像、配色等", onClick = { onEdit(person.id) })
        ManageAction(title = "导出人物", note = null, onClick = { onExportPerson(person.id) })

        if (confirmDelete) {
            ManageAction(
                title = "确认删除「${person.name}」",
                note = "此操作将移除该人物档案，历史费用统计仍会匿名保留",
                danger = true,
                onClick = { onDelete(person.id) },
                modifier = Modifier.testTag(KnowledgeTags.DELETE_CONFIRM)
            )
        } else {
            ManageAction(title = "删除人物", note = null, danger = true, onClick = { confirmDelete = true })
        }

        SecondaryButton(text = "取消", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ManageAction(
    title: String,
    note: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.sm)
    ) {
        PressScaleBox(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(palette.card)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            contentAlignment = Alignment.CenterStart,
            centerContent = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        title,
                        style = KnowledgeText.Body.copy(fontWeight = FontWeight.Medium),
                        color = if (danger) palette.error else palette.dark
                    )
                    note?.let { Text(it, style = KnowledgeText.Caption, color = palette.textSecondary) }
                }
            }
        )
    }
}
