package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.SupplementItem

@Composable
internal fun SupplementRow(
    item: SupplementItem,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
    focused: Boolean = false,
    audio: (@Composable (String, String?) -> Unit)? = null
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(13.dp)
    val action = if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "在纪事中查看", onClick = onOpen)
    val highlight = if (focused) Modifier.border(1.dp, palette.accent, shape)
        .semantics { stateDescription = "已定位" } else Modifier
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.sm)
            .clip(shape)
            .background(palette.soft)
            .then(action)
            .then(highlight)
            .testTag("kb_supplement_row_${item.id}")
            .padding(Spacing.md)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.kind.label,
                style = KnowledgeText.Caption,
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(palette.accent.copy(alpha = 0.12f))
                    .padding(horizontal = Spacing.sm, vertical = 2.dp)
            )
            Spacer(Modifier.size(Spacing.sm))
            Text(item.date, style = KnowledgeText.Caption, color = palette.textSecondary, modifier = Modifier.weight(1f))
            if (onEdit != null) {
                PressScaleBox(onClick = onEdit) { Text("编辑", style = KnowledgeText.Small, color = palette.accent) }
            }
        }
        if (item.text.isNotBlank()) {
            Spacer(Modifier.height(Spacing.xs))
            Text(item.text, style = KnowledgeText.Body, color = palette.dark)
        }
        if (audio != null && !item.audioPath.isNullOrBlank()) {
            Spacer(Modifier.height(Spacing.xs))
            audio(item.audioPath, item.audioMime)
        }
    }
}
