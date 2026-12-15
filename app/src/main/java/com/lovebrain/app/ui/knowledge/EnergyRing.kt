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
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.PersonPalette

/**
 * 互动能量环：一整圈环形图，我方占 [ratio]% 用主题强调色，其余用人物墨色。
 * [ratio] 为 null 时整环是分割线色，数值显「—」、结论显「待积累」。
 *
 * @param tone 人物配色：环上「对方」那一段用它的 [PersonPalette.ink]。
 * @param onDark 是否画在深色封面底图上；在浅色卡片（「相处」Tab）上取 false 以保证对比度。
 */
@Composable
fun EnergyRing(
    ratio: Int?,
    tone: PersonPalette,
    modifier: Modifier = Modifier,
    side: Dp = KnowledgeSpec.RING_SIZE,
    onDark: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    // 环带占半径最外侧的 16.5%（直径的 8.25%）
    val ringWidth = side * (1f - KnowledgeSpec.RING_INNER_FRACTION) / 2f
    val valueStyle = (if (onDark) KnowledgeSpec.RING_VALUE else KnowledgeSpec.RING_VALUE.copy(shadow = null))
        .copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS)
    val noteStyle = if (onDark) KnowledgeSpec.RING_NOTE else KnowledgeSpec.RING_NOTE.copy(shadow = null)
    val valueColor = if (onDark) KnowledgeSpec.RING_INK else palette.dark
    val noteColor = if (onDark) KnowledgeSpec.RING_INK else KnowledgeInk.ink(palette, KnowledgeInk.SUB)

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
        // 数值与结论两行之间留 2dp 间距
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.RING_TEXT_GAP)
        ) {
            Text(text = ringValue(ratio), style = valueStyle, color = valueColor)
            Text(text = ringNote(ratio), style = noteStyle, color = noteColor)
        }
    }
}
