package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.SupplementKind

/**
 * 活动类型网格：2×2 均分四档（见面 / 通话 / 礼物 / 其他），保证 48dp 最小触控热区。
 */
@Composable
internal fun KindGrid(selected: SupplementKind, enabled: Boolean, onSelect: (SupplementKind) -> Unit) {
    val rows = SupplementKind.entries.chunked(2)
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
                        haptic = option != selected,
                        onClick = { onSelect(option) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** 一格活动类型。 */
@Composable
private fun KindTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    haptic: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.KIND_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        haptic = haptic,
        role = Role.RadioButton,
        selected = selected,
        modifier = modifier
            .heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp)
            .clip(shape)
            .background(if (selected) KnowledgeSpec.tile(palette) else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = 10.dp, vertical = 10.dp)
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
