package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.TrendPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/** 原型 `ring()`：互动能量的三档解读。 */
fun energyVerdict(ratio: Int): String = when {
    ratio > 56 -> "你更主动"
    ratio < 44 -> "对方更主动"
    else -> "彼此呼应"
}

/** `MM.DD`：趋势图横轴的短日期（原型 `shortDate`：去年份、把连字符换成点）。 */
fun shortDate(fullDate: String): String =
    if (fullDate.length >= 10 && fullDate[4] == '-' && fullDate[7] == '-') {
        "${fullDate.substring(5, 7)}.${fullDate.substring(8, 10)}"
    } else {
        fullDate
    }

/**
 * 互动能量环（原型 `ring`）。
 *
 * [ratio] 为 null 时画一个空环并显「待积累」——与雷达同理，**不用 0 假装有值**。
 * 环从 12 点钟方向起，顺时针扫过 `ratio%`；底环是对方的那一份。
 */
@Composable
fun EnergyRing(ratio: Int?, tint: Color, modifier: Modifier = Modifier) {
    val text = if (ratio == null) "待积累" else energyVerdict(ratio)
    Box(
        modifier = modifier
            .size(62.dp)
            .testTag(KnowledgeTags.RING)
            .semantics {
                contentDescription = if (ratio == null) {
                    "互动能量：待积累"
                } else {
                    "互动能量：我 ${ratio}%，对方 ${100 - ratio}%，${energyVerdict(ratio)}"
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(62.dp)) {
            val stroke = Stroke(width = 5f, cap = StrokeCap.Round)
            val inset = stroke.width / 2 + 1f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val topLeft = Offset(inset, inset)
            drawArc(Color.White.copy(alpha = 0.35f), 0f, 360f, false, topLeft, arcSize, style = stroke)
            if (ratio != null) {
                drawArc(tint, -90f, 360f * ratio / 100f, false, topLeft, arcSize, style = stroke)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (ratio == null) "—" else "$ratio:${100 - ratio}",
                style = KnowledgeText.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White
            )
            Text(text, style = KnowledgeText.Tiny, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

/** 趋势图窗口能同时显示的点数（原型：一屏 6 段）。 */
private const val TREND_WINDOW_STEPS = 6

/** 低于这个点数时趋势图没有意义，显空态。 */
private const val TREND_MIN_POINTS = 2

/**
 * 互动变化折线图（原型 `initTrend` / `trendChart`）：
 * 横向拖拽滚动、左右步进、点选节点高亮；少于 2 点显「继续积累」空态。
 *
 * 整条折线按固定步距画在一个比视口更宽的坐标系里，视口只平移不缩放——拖拽与步进都只改 [scrollPx]。
 */
@Composable
fun TrendChart(trend: List<TrendPoint>, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val lineColor = palette.accent

    if (trend.size < TREND_MIN_POINTS) {
        Text(
            text = "继续积累对话后生成趋势",
            style = KnowledgeText.Caption,
            color = palette.textSecondary,
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.xl)
                .testTag(KnowledgeTags.TREND_EMPTY)
        )
        return
    }

    // dp→px 只能在带 Density 的组合作用域里换算，一次算好，后面的布局逻辑只用 px
    val density = LocalDensity.current
    val sidePadPx = with(density) { 19.dp.toPx() }
    val dragSlopPx = with(density) { 5.dp.toPx() }

    // 选中点的下标：跟随视口，初始停在最新的一点
    var selected by rememberSaveable(trend.size) { mutableFloatStateOf((trend.size - 1).toFloat()) }
    var viewportWidthPx by remember { mutableFloatStateOf(1f) }
    var scrollPx by remember { mutableFloatStateOf(0f) }
    val stepPx = (viewportWidthPx - 2f * sidePadPx) / TREND_WINDOW_STEPS
    val totalWidthPx = maxOf(viewportWidthPx, sidePadPx * 2 + (trend.size - 1) * stepPx)
    val maxScrollPx = (totalWidthPx - viewportWidthPx).coerceAtLeast(0f)

    fun clampScroll(raw: Float): Float = raw.coerceIn(0f, maxScrollPx)
    fun xOf(index: Int): Float = sidePadPx + index * stepPx

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("互动变化", style = KnowledgeText.SectionTitle, color = palette.dark, modifier = Modifier.weight(1f))
            StepButton(label = "查看更早互动", isPrevious = true, enabled = scrollPx > 1f, onClick = { scrollPx = clampScroll(scrollPx - stepPx * TREND_WINDOW_STEPS) })
            Spacer(Modifier.width(Spacing.sm))
            val visibleStart = (scrollPx / stepPx).roundToInt().coerceIn(0, trend.size - 1)
            val visibleEnd = (visibleStart + TREND_WINDOW_STEPS).coerceAtMost(trend.size - 1)
            Text(
                text = "${shortDate(trend[visibleStart].date)} – ${shortDate(trend[visibleEnd].date)}",
                style = KnowledgeText.Caption,
                color = palette.textSecondary,
                modifier = Modifier.testTag(KnowledgeTags.TREND_RANGE)
            )
            Spacer(Modifier.width(Spacing.sm))
            StepButton(label = "查看更新互动", isPrevious = false, enabled = scrollPx < maxScrollPx - 1f, onClick = { scrollPx = clampScroll(scrollPx + stepPx * TREND_WINDOW_STEPS) })
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .testTag(KnowledgeTags.TREND_CHART)
                .semantics { contentDescription = "互动变化折线图，共 ${trend.size} 个数据点，可左右拖动查看" }
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .pointerInput(trend.size, stepPx, maxScrollPx) {
                        // 原型同款：累计横向位移超过 5dp 才算拖拽，之前的小抖动不移动视口
                        var dragging = false
                        var accumulatedX = 0f
                        detectDragGestures(
                            onDragStart = {
                                dragging = false
                                accumulatedX = 0f
                            },
                            onDragEnd = {
                                if (dragging) {
                                    selected = ((scrollPx + viewportWidthPx - sidePadPx) / stepPx).roundToInt()
                                        .coerceIn(0, trend.size - 1).toFloat()
                                }
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            accumulatedX += abs(dragAmount.x)
                            if (!dragging && accumulatedX > dragSlopPx) dragging = true
                            if (dragging) scrollPx = clampScroll(scrollPx - dragAmount.x)
                        }
                    }
                    .pointerInput(trend.size, stepPx, maxScrollPx) {
                        detectTapGestures { offset ->
                            val index = ((offset.x + scrollPx - sidePadPx) / stepPx).roundToInt()
                            if (index in trend.indices && abs(offset.x + scrollPx - xOf(index)) < stepPx / 2f) {
                                selected = index.toFloat()
                            }
                        }
                    }
            ) {
                viewportWidthPx = size.width
                val baseY = size.height - 20f
                val topPad = 16f
                val plotHeight = baseY - topPad
                fun yOf(score: Int): Float = baseY - score / 100f * plotHeight

                listOf(21f, 51f, 82f, 112f).forEach { gridY ->
                    drawLine(palette.line, Offset(sidePadPx, gridY), Offset(size.width - sidePadPx, gridY), strokeWidth = 1f)
                }

                val line = Path()
                trend.forEachIndexed { index, point ->
                    val x = xOf(index) - scrollPx
                    val y = yOf(point.score)
                    if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
                }
                drawPath(line, lineColor, style = Stroke(width = 2.7f, cap = StrokeCap.Round))

                val fill = Path().apply {
                    addPath(line)
                    lineTrendClose(this, xOf(trend.size - 1) - scrollPx, baseY, xOf(0) - scrollPx)
                }
                drawPath(fill, lineColor.copy(alpha = 0.12f))

                val selectedX = xOf(selected.toInt()) - scrollPx
                val selectedY = yOf(trend[selected.toInt()].score)
                drawCircle(lineColor, radius = 8f, center = Offset(selectedX, selectedY), alpha = 0.25f)
                trend.forEachIndexed { index, point ->
                    val x = xOf(index) - scrollPx
                    if (x >= -stepPx && x <= size.width + stepPx) {
                        drawCircle(Color.White, radius = 4.3f, center = Offset(x, yOf(point.score)))
                        drawCircle(lineColor, radius = 3.2f, center = Offset(x, yOf(point.score)))
                    }
                }
            }
        }
        val focused = trend[selected.toInt()]
        Text(
            text = "${focused.date} · ${focused.score}",
            style = KnowledgeText.Caption,
            color = palette.textSecondary,
            modifier = Modifier.testTag(KnowledgeTags.TREND_FOCUS)
        )
    }
}

/** 把折线首尾接到基线，闭合成可填充的区域。 */
private fun lineTrendClose(path: Path, lastX: Float, baseY: Float, firstX: Float) {
    path.lineTo(lastX, baseY)
    path.lineTo(firstX, baseY)
    path.close()
}

@Composable
private fun StepButton(label: String, isPrevious: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(26.dp)
            .semantics { contentDescription = label }
    ) {
        Text(if (isPrevious) "‹" else "›", style = KnowledgeText.Body, color = palette.accent)
    }
}
