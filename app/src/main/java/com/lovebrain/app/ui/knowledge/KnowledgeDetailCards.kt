package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType

/**
 * 详情页通用卡：卡片底、细描边、15 圆角、13 内边距，卡与卡之间由父容器的
 * [KnowledgeSpec.CARD_GAP] 分隔。传 [background] 时改用渐变底——人格观察卡是它唯一的变体。
 */
@Composable
internal fun DetailCard(
    modifier: Modifier = Modifier,
    background: Brush? = null,
    outline: Color = LoveBrainTheme.colors.line,
    content: @Composable () -> Unit
) {
    val card = LoveBrainTheme.colors.card
    val shape = RoundedCornerShape(KnowledgeSpec.CARD_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (background != null) Modifier.background(background) else Modifier.background(card))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, outline, shape)
            .padding(KnowledgeSpec.CARD_PADDING)
    ) {
        content()
    }
}

/**
 * 卡头：左侧 15dp 强调色图标 + 标题，右侧是「编辑」或一行小注。
 * 「编辑」的 tag 是 `kb_card_edit` + 卡片标题，保留充足触控热区。
 */
@Composable
internal fun CardHeader(title: String, icon: ImageVector, note: String? = null, onEdit: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = KnowledgeSpec.CARD_HEAD_BOTTOM),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(modifier = Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
            KnowledgeIcon(imageVector = icon, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.CARD_TITLE_ICON))
            Spacer(modifier = Modifier.width(KnowledgeSpec.CARD_TITLE_GAP))
            Text(title, style = KnowledgeText.CardTitle, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onEdit != null) {
            PressScaleBox(
                onClick = onEdit,
                role = Role.Button,
                contentDescription = "编辑$title",
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 8.dp)
                    .testTag("${KnowledgeTags.CARD_EDIT}$title")
            ) {
                Text("编辑", style = KnowledgeText.CardNote, color = palette.accent, maxLines = 1)
            }
        } else if (note != null) {
            Text(
                note,
                style = KnowledgeText.CardNote.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 三 Tab 统一空态块：31dp 淡图标 + 居中引导语 + 可选的描边操作按钮（48dp 最小触控热区）。 */
@Composable
internal fun EmptyBlock(text: String, icon: ImageVector, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = KnowledgeSpec.EMPTY_BLOCK_PADDING_V, horizontal = KnowledgeSpec.EMPTY_BLOCK_PADDING_H)
            .testTag(KnowledgeTags.CARD_EMPTY),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        KnowledgeIcon(
            imageVector = icon,
            tint = palette.accent.copy(alpha = KnowledgeSpec.EMPTY_BLOCK_ICON_ALPHA),
            modifier = Modifier.size(KnowledgeSpec.EMPTY_BLOCK_ICON)
        )
        Text(
            text = text,
            style = KnowledgeText.EmptyBlockBody,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = KnowledgeSpec.EMPTY_BLOCK_TEXT_TOP)
        )
        if (actionLabel != null && onAction != null) {
            PressScaleBox(
                onClick = onAction,
                role = Role.Button,
                modifier = Modifier
                    .padding(top = KnowledgeSpec.EMPTY_BLOCK_ACTION_TOP)
                    .heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp)
                    .clip(RoundedCornerShape(KnowledgeSpec.EMPTY_BLOCK_ACTION_RADIUS))
                    .background(palette.card)
                    .border(KnowledgeSpec.EMPTY_BLOCK_ACTION_BORDER_WIDTH, palette.line, RoundedCornerShape(KnowledgeSpec.EMPTY_BLOCK_ACTION_RADIUS))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(actionLabel, style = KnowledgeText.InlineMore, color = palette.accent)
            }
        }
    }
}

/**
 * 摘要折叠文本：超过 [limit] 字先显摘要，下方跟「展开」/「收起」。
 */
@Composable
internal fun ExpandableText(text: String, limit: Int, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return
    var expanded by rememberSaveable(trimmed) { mutableStateOf(false) }
    val overflow = trimmed.length > limit
    Column(modifier = modifier.animateContentSize(tween(LoveBrainMotion.COMPONENT_MS))) {
        Text(
            text = if (expanded || !overflow) trimmed else trimmed.take(limit) + "…",
            style = KnowledgeText.Body,
            color = palette.dark
        )
        if (overflow) {
            PressScaleBox(
                onClick = { expanded = !expanded },
                role = Role.Button,
                modifier = Modifier
                    .padding(top = KnowledgeSpec.INLINE_MORE_TOP)
                    .heightIn(min = 36.dp)
                    .padding(end = 8.dp)
            ) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = KnowledgeText.InlineMore.copy(fontWeight = FontWeight.Medium),
                    color = palette.accent
                )
            }
        }
    }
}
