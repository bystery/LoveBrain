package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.model.RadarScores
import kotlin.math.cos
import kotlin.math.sin

/** 雷达五维的固定顺序：亲密 / 情绪 / 信任 / 安全 / 主动。 */
val RADAR_DIMS = listOf("亲密", "情绪", "信任", "安全", "主动")

/** 顶点方向：从正上方起顺时针 5 等分（对齐原型 `radar()` 的 `i * 2π/5 - π/2`）。 */
private fun vertexAt(index: Int, radius: Float, cx: Float, cy: Float): Offset {
    val angle = Math.PI * 2 * index / RADAR_DIMS.size - Math.PI / 2
    return Offset(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat())
}

private fun polygonOf(fractions: List<Float>, radius: Float, cx: Float, cy: Float): Path = Path().apply {
    fractions.forEachIndexed { index, fraction ->
        val point = vertexAt(index, radius * fraction, cx, cy)
        if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
    }
    close()
}

/**
 * 五维雷达图，标签与图形画在同一坐标系里（对齐原型 `radar()`：`hero` 时标维度名）。
 *
 * [scores] 为 null 时画一个空五边形并显「待分析」——**绝不用 0 假装有值**：
 * 「还没分析过」和「五项都是 0 分」在用户眼里是两回事，后者会被读成关系很差。
 *
 * @param tint 数据多边形的颜色（人物配色或封面主色）。
 * @param labelColor 网格、标签与「待分析」的颜色：封面叠在深色立绘上用白，浅色卡片上用深色。
 */
@Composable
fun RadarChart(
    scores: RadarScores?,
    tint: Color,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    labelColor: Color = Color.White
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 9.5.sp, color = labelColor.copy(alpha = 0.95f))
    Box(
        modifier = modifier
            .aspectRatio(1f)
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
            val cx = size.width / 2f
            val cy = size.height / 2f
            // 留出标签的环形带：数据区半径是标签半径的 0.8
            val labelRadius = minOf(cx, cy)
            val radius = labelRadius * 0.8f
            val grid = labelColor.copy(alpha = 0.28f)

            listOf(0.25f, 0.5f, 0.75f, 1f).forEach { ring ->
                drawPath(polygonOf(List(RADAR_DIMS.size) { ring }, radius, cx, cy), grid, style = Stroke(1f))
            }
            RADAR_DIMS.indices.forEach { index ->
                drawLine(grid, Offset(cx, cy), vertexAt(index, radius, cx, cy), strokeWidth = 1f)
            }

            if (scores == null) {
                val empty = polygonOf(List(RADAR_DIMS.size) { 0.55f }, radius, cx, cy)
                drawPath(empty, labelColor.copy(alpha = 0.55f), style = Stroke(1.5f))
            } else {
                val fractions = scores.toOrderedList().map { it / 100f }
                val shape = polygonOf(fractions, radius, cx, cy)
                drawPath(shape, tint.copy(alpha = 0.28f))
                drawPath(shape, tint, style = Stroke(2f))
                fractions.forEachIndexed { index, fraction ->
                    drawCircle(tint, radius = 3f, center = vertexAt(index, radius * fraction, cx, cy))
                }
            }

            if (showLabels) {
                RADAR_DIMS.forEachIndexed { index, label ->
                    val anchor = vertexAt(index, labelRadius, cx, cy)
                    val measured = measurer.measure(label, labelStyle)
                    // 文本框中心对到锚点上：五个方向的标签都贴着各自顶点的外侧
                    drawText(
                        measured,
                        topLeft = Offset(
                            anchor.x - measured.size.width / 2f,
                            anchor.y - measured.size.height / 2f
                        )
                    )
                }
            }
        }
        if (scores == null) {
            Text("待分析", style = KnowledgeText.Caption, color = labelColor.copy(alpha = 0.95f))
        }
    }
}
