package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.SupplementKind

/**
 * 活动类型网格（原型 `.kindgrid`）：3 列、间距 6；每格是 14dp 图标 + 文字，选中格换柔色底、加深描边、加粗。
 * 工程有 5 类，比原型的 5 类名目不同，图标按 [supplementIcon] 取最贴近的一枚。
 */
@Composable
internal fun KindGrid(selected: SupplementKind, enabled: Boolean, onSelect: (SupplementKind) -> Unit) {
    val columns = KnowledgeSpec.KIND_COLUMNS
    val rows = SupplementKind.entries.chunked(columns)
    // tag 落在整张网格的唯一节点上：它是「类型选择区」这个结构的锚点，分行各挂一个会让语义树里出现重名
    Column(modifier = Modifier.fillMaxWidth().testTag(KnowledgeTags.SUPPLEMENT_KINDS)) {
        rows.forEachIndexed { rowIndex, rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (rowIndex == 0) 0.dp else KnowledgeSpec.KIND_GAP),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.KIND_GAP)
            ) {
                rowItems.forEach { option ->
                    KindTile(
                        icon = supplementIcon(option),
                        label = option.label,
                        selected = option == selected,
                        enabled = enabled,
                        onClick = { onSelect(option) },
                        modifier = Modifier.weight(1f)
                    )
                }
                // 最后一行不满 3 格时补空位，保持三列对齐
                repeat(columns - rowItems.size) { Box(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

/** 一格活动类型（原型 `.kindgrid button`）。 */
@Composable
private fun KindTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.KIND_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.RadioButton,
        modifier = modifier
            .heightIn(min = KnowledgeSpec.KIND_MIN_HEIGHT)
            .clip(shape)
            .background(if (selected) KnowledgeSpec.tile(palette) else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) KnowledgeSpec.KIND_CHOSEN_EDGE else palette.line, shape)
            .padding(horizontal = KnowledgeSpec.KIND_PADDING_H, vertical = KnowledgeSpec.KIND_PADDING_V)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.KIND_ICON_GAP)
        ) {
            KnowledgeIcon(
                imageVector = icon,
                tint = if (selected) palette.accent else KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                modifier = Modifier.size(KnowledgeSpec.KIND_ICON)
            )
            Text(
                text = label,
                style = if (selected) KnowledgeSpec.KIND_CHOSEN else KnowledgeSpec.KIND,
                color = if (selected) palette.accent else KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 录音面板（原型 `.voice-panel`）：柔色圆角块里是 动作行（开始/结束录音 + 选择录音）+ 状态行 + 试听条。
 */
@Composable
internal fun VoicePanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.VOICE_PANEL_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.VOICE_PANEL_TOP)
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .padding(KnowledgeSpec.VOICE_PANEL_PADDING)
    ) {
        content()
    }
}

/** 录音面板里的小按钮（原型 `.voice-actions button`）；录音中换成实心深底白字（`button.recording`）。 */
@Composable
internal fun VoiceAction(
    icon: ImageVector,
    text: String,
    recording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.VOICE_ACTION_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .clip(shape)
            .background(if (recording) KnowledgeSpec.VOICE_RECORDING else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (recording) KnowledgeSpec.VOICE_RECORDING else palette.line, shape)
            .padding(horizontal = KnowledgeSpec.VOICE_ACTION_PADDING_H, vertical = KnowledgeSpec.VOICE_ACTION_PADDING_V)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.KIND_ICON_GAP)) {
            KnowledgeIcon(imageVector = icon, tint = if (recording) palette.paper else palette.accent, modifier = Modifier.size(KnowledgeSpec.VOICE_ACTION_ICON))
            Text(text, style = KnowledgeSpec.VOICE_ACTION, color = if (recording) palette.paper else palette.dark, maxLines = 1)
        }
    }
}
