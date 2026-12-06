package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing

/** 卡片头（原型 `head`）：左标题 + 右侧「编辑」链接。 */
@Composable
internal fun CardHeader(title: String, note: String? = null, onEdit: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = KnowledgeText.SectionTitle, color = palette.dark)
        if (onEdit != null) {
            PressScaleBox(onClick = onEdit, modifier = Modifier.testTag("${KnowledgeTags.CARD_EDIT}$title")) {
                Text("编辑", style = KnowledgeText.Small, color = palette.accent)
            }
        } else if (note != null) {
            Text(note, style = KnowledgeText.Caption, color = palette.textSecondary)
        }
    }
}

@Composable
internal fun DetailCard(content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.md)
            .clip(RoundedCornerShape(18.dp))
            .background(palette.card)
            .padding(Spacing.lg)
    ) {
        content()
    }
}

/** 空态块（原型 `emptyBlock`）：一句引导 + 可选的动作入口。 */
@Composable
internal fun EmptyBlock(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Column(modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = Spacing.lg)
        .testTag(KnowledgeTags.CARD_EMPTY)) {
        Text(text, style = KnowledgeText.Body, color = palette.textSecondary)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Spacing.sm))
            PressScaleBox(onClick = onAction) {
                Text(actionLabel, style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.accent)
            }
        }
    }
}

/** 原型 `briefText`：超过 44 字先显摘要，点「展开」看全文。 */
@Composable
internal fun ExpandableText(text: String, limit: Int = 44) {
    val palette = LoveBrainTheme.colors
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return
    var expanded by rememberSaveable(trimmed) { mutableStateOf(false) }
    Column {
        Text(
            text = if (expanded || trimmed.length <= limit) trimmed else trimmed.take(limit) + "…",
            style = KnowledgeText.Body,
            color = palette.textSecondary
        )
        if (trimmed.length > limit) {
            PressScaleBox(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起" else "展开", style = KnowledgeText.Caption, color = palette.accent)
            }
        }
    }
}
