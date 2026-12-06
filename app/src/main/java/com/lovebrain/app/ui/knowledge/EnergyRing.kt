package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette

/**
 * 互动能量环（原型 `.kb-cover-energy`）：一整圈 conic 环，我方占 [ratio]% 用主题强调色，其余用人物墨色。
 * [ratio] 为 null 时整环是分割线色，数值显「—」、结论显「待积累」。
 *
 * @param tone 人物配色：环上「对方」那一段用它的 [PersonPalette.ink]（原型内联 `--kb-person`）。
 */
@Composable
fun EnergyRing(
    ratio: Int?,
    tone: PersonPalette,
    modifier: Modifier = Modifier,
    side: Dp = KnowledgeSpec.RING_SIZE
) {
    val palette = LoveBrainTheme.colors
    // 原型径向遮罩 `transparent 82.5%, #000 83.5%`：环带占半径最外侧的 16.5%（直径的 8.25%）
    val ringWidth = side * (1f - KnowledgeSpec.RING_INNER_FRACTION) / 2f
    Box(
        modifier = modifier
            .size(side)
            .testTag(KnowledgeTags.RING)
            .semantics { contentDescription = "互动能量：${ringNote(ratio)}" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 描边圆的半径要从中心线量起：再收入半个环宽，外沿才贴住容器边缘
            val stroke = Stroke(width = ringWidth.toPx())
            val radius = (size.minDimension - ringWidth.toPx()) / 2f
            if (ratio == null) {
                drawCircle(color = palette.line, radius = radius, style = stroke)
            } else {
                val (start, sweep) = ringArc(ratio)
                drawArc(
                    color = palette.accent,
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = center - Offset(radius, radius),
                    size = Size(radius * 2, radius * 2),
                    style = stroke
                )
                drawArc(
                    color = tone.ink,
                    startAngle = start + sweep,
                    sweepAngle = 360f - sweep,
                    useCenter = false,
                    topLeft = center - Offset(radius, radius),
                    size = Size(radius * 2, radius * 2),
                    style = stroke
                )
            }
        }
        // 原型 `.kb-ring-text{flex-direction:column;gap:2px}`：数值与结论两行之间留 2
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.RING_TEXT_GAP)
        ) {
            Text(text = ringValue(ratio), style = KnowledgeSpec.RING_VALUE, color = KnowledgeSpec.RING_INK)
            Text(text = ringNote(ratio), style = KnowledgeSpec.RING_NOTE, color = KnowledgeSpec.RING_INK)
        }
    }
}
