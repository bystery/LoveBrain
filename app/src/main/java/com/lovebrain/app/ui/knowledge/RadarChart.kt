package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.RadarScores

/**
 * 五维雷达图。[scores] 为 null 时画虚线空五边形并显「待分析」——
 * **绝不用 0 假装有值**：「还没分析过」和「五项都是 0 分」在用户眼里是两回事，后者会被读成关系很差。
 *
 * @param tint 数据多边形的颜色（深色列表卡取人物 `light`，浅色详情卡取人物 `tone`）。
 * @param frame [RadarFrame.HERO] 标维度名；[RadarFrame.GRID] 只画图形。
 * @param side 画布边长：由调用方按容器指定。
 * @param onDark 是否绘制在深色压暗底图上；浅色卡片（「相处」Tab）传 false 以保证网格与文字可读性。
 */
@Composable
internal fun RadarChart(
    scores: RadarScores?,
    tint: Color,
    modifier: Modifier = Modifier,
    frame: RadarFrame = RadarFrame.GRID,
    side: Dp,
    onDark: Boolean = true
) {
    val palette = LoveBrainTheme.colors
    val measurer = rememberTextMeasurer()
    val gridColor = if (onDark) KnowledgeSpec.RADAR_GRID else palette.dark.copy(alpha = 0.14f)
    val axisColor = if (onDark) KnowledgeSpec.RADAR_AXIS else palette.dark.copy(alpha = 0.12f)
    val labelColor = if (onDark) KnowledgeSpec.RADAR_LABEL else KnowledgeInk.ink(palette, KnowledgeInk.SUB)
    val pendingOuterColor = if (onDark) KnowledgeSpec.RADAR_PENDING else palette.accent.copy(alpha = 0.45f)
    val pendingInnerColor = if (onDark) KnowledgeSpec.RADAR_PENDING_INNER else palette.dark.copy(alpha = 0.12f)
    val pendingTextColor = if (onDark) KnowledgeSpec.RADAR_PENDING_TEXT else KnowledgeInk.ink(palette, KnowledgeInk.MUTED)
    val labelStyle = TextStyle(fontSize = KnowledgeSpec.RADAR_LABEL_SIZE.sp, color = labelColor)

    Box(
        modifier = modifier
            .size(side)
            .testTag(KnowledgeTags.RADAR)
            .semantics {
                contentDescription = if (scores == null) {
                    "五维雷达：待分析"
                } else {
                    "五维雷达：" + RADAR_DIMS.zip(scores.toOrderedList())
                        .joinToString("，") { (dim, value) -> "$dim $value" }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s: RadarScale = RadarScale.fit(size.width, size.height)
            val r = s * frame.dataRadius
            val ring = { fraction: Float -> radarPolygon(List(RADAR_DIMS.size) { fraction }, r, s.cx, s.cy) }
            listOf(0.25f, 0.5f, 0.75f, 1f).forEach { drawPath(ring(it), gridColor, style = Stroke(s * 1f)) }
            RADAR_DIMS.indices.forEach { index ->
                drawLine(axisColor, Offset(s.cx, s.cy), radarVertex(index, r, s.cx, s.cy), strokeWidth = s * 1f)
            }
            if (scores == null) {
                // 待分析态：外圈虚线 + 内圈实线淡五边形，不画数据
                val dash = PathEffect.dashPathEffect(floatArrayOf(s * 3f, s * 3f))
                drawPath(ring(0.86f), pendingOuterColor, style = Stroke(s * 1f, pathEffect = dash))
                drawPath(ring(0.57f), pendingInnerColor, style = Stroke(s * 1f))
            } else {
                val fractions = scores.toOrderedList().map { it.coerceIn(0, 100) / 100f }
                val shape = radarPolygon(fractions, r, s.cx, s.cy)
                drawPath(shape, tint.copy(alpha = KnowledgeSpec.RADAR_FILL_ALPHA))
                drawPath(shape, tint, style = Stroke(s * frame.stroke))
                fractions.forEachIndexed { index, fraction ->
                    drawCircle(tint, radius = s * frame.dot, center = radarVertex(index, r * fraction, s.cx, s.cy))
                }
            }
            if (frame == RadarFrame.HERO) {
                RADAR_DIMS.forEachIndexed { index, label ->
                    val anchor = radarVertex(index, s * KnowledgeSpec.RADAR_VIEW_LABEL_R, s.cx, s.cy)
                    val measured = measurer.measure(label, labelStyle)
                    // 水平居中、基线落在锚点下 3 个规范单位
                    val baseline = anchor.y + (s * 3f)
                    drawText(measured, topLeft = Offset(anchor.x - measured.size.width / 2f, baseline - measured.size.height))
                }
            }
        }
        if (scores == null) {
            Text(text = "待分析", style = KnowledgeText.Pending.copy(color = pendingTextColor))
        }
    }
}
