package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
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
 * @param interactive 是否启用顶点点击选中（详情「相处」Tab 开启，列表小卡关闭以避免与卡片点击冲突）。
 * @param selectedIndex 当前高亮的维度下标（0..4），null 表示无高亮。
 * @param onSelectDimension 命中某维度顶点时的回调。
 */
@Composable
internal fun RadarChart(
    scores: RadarScores?,
    tint: Color,
    modifier: Modifier = Modifier,
    frame: RadarFrame = RadarFrame.GRID,
    side: Dp,
    onDark: Boolean = true,
    interactive: Boolean = false,
    selectedIndex: Int? = null,
    onSelectDimension: ((Int) -> Unit)? = null
) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val gridColor = if (onDark) KnowledgeSpec.RADAR_GRID else palette.dark.copy(alpha = 0.14f)
    val axisColor = if (onDark) KnowledgeSpec.RADAR_AXIS else palette.dark.copy(alpha = 0.12f)
    val labelColor = if (onDark) KnowledgeSpec.RADAR_LABEL else KnowledgeInk.ink(palette, KnowledgeInk.SUB)
    val activeLabelColor = if (onDark) Color.White else palette.accentDeep
    val activeAxisColor = if (onDark) Color.White.copy(alpha = 0.52f) else palette.accent.copy(alpha = 0.45f)
    val pendingOuterColor = if (onDark) KnowledgeSpec.RADAR_PENDING else palette.accent.copy(alpha = 0.45f)
    val pendingInnerColor = if (onDark) KnowledgeSpec.RADAR_PENDING_INNER else palette.dark.copy(alpha = 0.12f)
    val pendingTextColor = if (onDark) KnowledgeSpec.RADAR_PENDING_TEXT else KnowledgeInk.ink(palette, KnowledgeInk.MUTED)
    val labelStyle = TextStyle(fontSize = KnowledgeSpec.RADAR_LABEL_SIZE.sp, color = labelColor)
    val activeLabelStyle = TextStyle(
        fontSize = KnowledgeSpec.RADAR_LABEL_SIZE.sp,
        color = activeLabelColor,
        fontWeight = FontWeight.SemiBold
    )
    val activeDim = selectedIndex?.takeIf { it in RADAR_DIMS.indices }
    val interactiveScores = scores?.takeIf { interactive && onSelectDimension != null }
    val hitRadiusPx = with(density) { RADAR_HIT_RADIUS_DP.dp.toPx() }

    Box(
        modifier = modifier
            .size(side)
            .testTag(KnowledgeTags.RADAR)
            .semantics {
                contentDescription = if (scores == null) {
                    "五维雷达：待分析"
                } else {
                    val base = "五维雷达：" + RADAR_DIMS.zip(scores.toOrderedList())
                        .joinToString("，") { (dim, value) -> "$dim $value" }
                    if (activeDim != null) "$base，当前选中 ${RADAR_DIMS[activeDim]}" else base
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (interactiveScores != null) {
                        Modifier.pointerInput(interactiveScores, onSelectDimension, hitRadiusPx) {
                            val values = interactiveScores.toOrderedList().map { it.coerceIn(0, 100) / 100f }
                            detectTapGestures { offset ->
                                val s = RadarScale.fit(size.width.toFloat(), size.height.toFloat())
                                val r = s * frame.dataRadius
                                val vertices = values.mapIndexed { idx, fraction ->
                                    radarVertex(idx, r * fraction, s.cx, s.cy)
                                }
                                val hit = nearestRadarVertexIndex(vertices, offset.x, offset.y, hitRadiusPx)
                                if (hit != null) {
                                    if (hit != activeDim) LoveBrainHaptics.threshold(haptics)
                                    onSelectDimension?.invoke(hit)
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            val s: RadarScale = RadarScale.fit(size.width, size.height)
            val r = s * frame.dataRadius
            val ring = { fraction: Float -> radarPolygon(List(RADAR_DIMS.size) { fraction }, r, s.cx, s.cy) }
            listOf(0.25f, 0.5f, 0.75f, 1f).forEach { drawPath(ring(it), gridColor, style = Stroke(s * 1f)) }
            RADAR_DIMS.indices.forEach { index ->
                val spokeColor = if (index == activeDim) activeAxisColor else axisColor
                val spokeWidth = if (index == activeDim) s * 1.4f else s * 1f
                drawLine(spokeColor, Offset(s.cx, s.cy), radarVertex(index, r, s.cx, s.cy), strokeWidth = spokeWidth)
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
                    val vertex = radarVertex(index, r * fraction, s.cx, s.cy)
                    if (index == activeDim) {
                        drawCircle(tint.copy(alpha = 0.24f), radius = s * (frame.dot * 3.4f), center = vertex)
                        drawCircle(tint.copy(alpha = 0.42f), radius = s * (frame.dot * 2.1f), center = vertex)
                        drawCircle(
                            if (onDark) Color.White else palette.card,
                            radius = s * (frame.dot * 1.45f),
                            center = vertex
                        )
                        drawCircle(tint, radius = s * (frame.dot * 1.15f), center = vertex)
                    } else {
                        drawCircle(tint, radius = s * frame.dot, center = vertex)
                    }
                }
            }
            if (frame == RadarFrame.HERO) {
                RADAR_DIMS.forEachIndexed { index, label ->
                    val anchor = radarVertex(index, s * KnowledgeSpec.RADAR_VIEW_LABEL_R, s.cx, s.cy)
                    val style = if (index == activeDim) activeLabelStyle else labelStyle
                    val measured = measurer.measure(label, style)
                    // 水平居中并夹在画布内，防止窄边或大字号下边缘字被裁切
                    val baseline = anchor.y + (s * 3f)
                    val left = (anchor.x - measured.size.width / 2f).coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                    drawText(measured, topLeft = Offset(left, baseline - measured.size.height))
                }
            }
        }
        if (scores == null) {
            Text(text = "待分析", style = KnowledgeText.Pending.copy(color = pendingTextColor))
        }
    }
}
