package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.TrendPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 趋势图的共享滚动状态：视口宽、横向偏移、选中点。
 */
@Composable
internal fun rememberTrendViewport(initialSelected: Int, personKey: String? = null): TrendViewport {
    val selected = rememberSaveable(personKey, initialSelected) { mutableFloatStateOf(initialSelected.coerceAtLeast(0).toFloat()) }
    return remember(personKey, selected) { TrendViewport(selected = selected) }
}

@Stable
internal class TrendViewport(val selected: MutableFloatState) {
    var widthPx by mutableFloatStateOf(1f)
    var scrollPx by mutableFloatStateOf(0f)
    private var positioned = false

    fun onMeasured(measuredWidthPx: Float, maxScrollPx: Float) {
        widthPx = measuredWidthPx
        if (!positioned) {
            scrollPx = maxScrollPx
            positioned = true
        } else if (scrollPx > maxScrollPx) {
            scrollPx = maxScrollPx
        }
    }
}

/**
 * 趋势画布：虚线网格、面积、折线、数据点、x 轴日期。
 * 仅处理水平拖拽（不截获页面竖向滚动）；绘图区严格 clipRect；全套色槽跟随五主题。
 */
@Composable
internal fun TrendPlot(trend: List<TrendPoint>, viewport: TrendViewport, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val padPx = with(density) { KnowledgeSpec.TREND_PAD.toPx() }
    val dragSlopPx = with(density) { KnowledgeSpec.TREND_DRAG_SLOP.toPx() }
    val stepPx = TrendLayout.step(viewport.widthPx, padPx)
    val maxScrollPx = TrendLayout.maxScroll(viewport.widthPx, padPx, trend.size, stepPx)

    fun clampScroll(raw: Float): Float = raw.coerceIn(0f, maxScrollPx)
    fun xOf(index: Int): Float = padPx + index * stepPx

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(KnowledgeSpec.TREND_PLOT_HEIGHT)
            .testTag(KnowledgeTags.TREND_CHART)
            .semantics { contentDescription = "互动变化折线图，共 ${trend.size} 个数据点，可左右拖动查看" }
            .onSizeChanged { measured ->
                val measuredStep = TrendLayout.step(measured.width.toFloat(), padPx)
                viewport.onMeasured(
                    measured.width.toFloat(),
                    TrendLayout.maxScroll(measured.width.toFloat(), padPx, trend.size, measuredStep)
                )
            }
            .then(
                if (maxScrollPx > 0f) {
                    Modifier.pointerInput(trend.size, stepPx, maxScrollPx) {
                        var dragging = false
                        var accumulatedX = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = false
                                accumulatedX = 0f
                            },
                            onDragEnd = {
                                if (dragging) {
                                    viewport.selected.floatValue = TrendLayout.syncFocusOnScroll(
                                        viewport.scrollPx, stepPx, trend.size
                                    ).toFloat()
                                    LoveBrainHaptics.threshold(haptics)
                                }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                accumulatedX += abs(dragAmount)
                                if (!dragging && accumulatedX > dragSlopPx) dragging = true
                                if (dragging) viewport.scrollPx = clampScroll(viewport.scrollPx - dragAmount)
                            }
                        )
                    }
                } else {
                    Modifier
                }
            )
            .pointerInput(trend.size, stepPx, maxScrollPx) {
                detectTapGestures { offset ->
                    val index = ((offset.x + viewport.scrollPx - padPx) / stepPx).roundToInt()
                    if (index in trend.indices && abs(offset.x + viewport.scrollPx - xOf(index)) < stepPx / 2f) {
                        viewport.selected.floatValue = index.toFloat()
                        LoveBrainHaptics.threshold(haptics)
                    }
                }
            }
    ) {
        clipRect {
            val scaleY = size.height / KnowledgeSpec.TREND_PLOT_HEIGHT.value
            val scroll = viewport.scrollPx
            val baseline = TrendLayout.yOf(0, size.height)

            val gridDash = PathEffect.dashPathEffect(
                floatArrayOf(KnowledgeSpec.TREND_GRID_DASH_ON * scaleY, KnowledgeSpec.TREND_GRID_DASH_OFF * scaleY)
            )
            listOf(21f, 51f, 82f, 112f).forEach { gridY ->
                val y = gridY * scaleY
                drawLine(palette.line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f * scaleY, pathEffect = gridDash)
            }

            val line = Path()
            trend.forEachIndexed { index, point ->
                val x = xOf(index) - scroll
                val y = TrendLayout.yOf(point.score, size.height)
                if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            val area = Path().apply {
                addPath(line)
                lineTo(xOf(trend.size - 1) - scroll, baseline)
                lineTo(xOf(0) - scroll, baseline)
                close()
            }
            drawPath(
                area,
                Brush.verticalGradient(
                    listOf(
                        palette.accent.copy(alpha = 0.24f),
                        palette.accent.copy(alpha = 0.02f)
                    )
                )
            )
            drawPath(
                line,
                palette.accent,
                style = Stroke(KnowledgeSpec.TREND_STROKE_WIDTH * scaleY, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            val selectedIndex = viewport.selected.floatValue.roundToInt().coerceIn(0, trend.size - 1)
            val lastIndex = trend.size - 1
            trend.forEachIndexed { index, point ->
                val x = xOf(index) - scroll
                if (x < -stepPx || x > size.width + stepPx) return@forEachIndexed
                val y = TrendLayout.yOf(point.score, size.height)
                val center = Offset(x, y)
                val radius = (if (index == lastIndex) KnowledgeSpec.TREND_DOT_LAST else KnowledgeSpec.TREND_DOT) * scaleY
                if (index == selectedIndex) {
                    drawCircle(
                        palette.accent.copy(alpha = 0.22f),
                        radius = KnowledgeSpec.TREND_HALO_RADIUS * scaleY,
                        center = center
                    )
                }
                drawCircle(palette.card, radius = radius + KnowledgeSpec.TREND_DOT_RING * scaleY, center = center)
                drawCircle(palette.accent, radius = radius, center = center)
            }

            val labelStyle = TextStyle(
                fontSize = KnowledgeSpec.TREND_AXIS_LABEL_SIZE.sp,
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB)
            )
            val labelBaseline = KnowledgeSpec.TREND_AXIS_Y * scaleY
            trend.forEachIndexed { index, point ->
                val x = xOf(index) - scroll
                if (x < -stepPx || x > size.width + stepPx) return@forEachIndexed
                val measured = measurer.measure(shortDate(point.date), labelStyle)
                drawText(measured, topLeft = Offset(x - measured.size.width / 2f, labelBaseline - measured.size.height))
            }
        }
    }
}
