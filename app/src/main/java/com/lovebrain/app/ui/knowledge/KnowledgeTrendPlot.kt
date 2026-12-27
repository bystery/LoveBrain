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
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.model.TrendPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 趋势图的共享滚动状态：视口宽、横向偏移、选中点。
 */
@Composable
internal fun rememberTrendViewport(initialSelected: Int, personKey: String? = null): TrendViewport {
    // 初值只在首次组合（或换人）时取一次：详情流因聊天/补充写入重发、趋势多一天时，
    // 不许把选中点与滚动位置重置回最新。所以 safeInitial 绝不能进 rememberSaveable 的 key。
    val safeInitial = remember(personKey) { initialSelected.coerceAtLeast(0) }
    val selected = rememberSaveable(personKey) { mutableFloatStateOf(safeInitial.toFloat()) }
    // 按相对比例 [0, 1] 保存滚动位置（默认 1f 贴最右/最新），避免切 Tab 或旋转/变宽后选中点移出视口
    val scrollFraction = rememberSaveable(personKey) { mutableFloatStateOf(1f) }
    return remember(personKey, selected, scrollFraction) {
        TrendViewport(selected = selected, scrollFraction = scrollFraction)
    }
}

@Stable
internal class TrendViewport(
    val selected: MutableFloatState,
    private val scrollFraction: MutableFloatState
) {
    // 初值 1f 只是占位：画布 onSizeChanged 之前 widthPx 不是真实视口宽，
    // 此时 step/maxScroll 都不可信，标题行的翻页钮与区间文案必须按 [measured] 藏起错误状态。
    var widthPx by mutableFloatStateOf(1f)
    var measured by mutableStateOf(false)
        private set
    private var maxScrollPx by mutableFloatStateOf(0f)
    var scrollPx: Float
        get() = if (maxScrollPx <= 0f) 0f else (scrollFraction.floatValue * maxScrollPx).coerceIn(0f, maxScrollPx)
        set(value) {
            scrollFraction.floatValue = if (maxScrollPx <= 0f) 1f else (value / maxScrollPx).coerceIn(0f, 1f)
        }

    fun onMeasured(measuredWidthPx: Float, measuredMaxScrollPx: Float) {
        widthPx = measuredWidthPx
        maxScrollPx = measuredMaxScrollPx.coerceAtLeast(0f)
        measured = true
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
    val tapHitRadiusPx = with(density) { 28.dp.toPx() }
    val stepPx = TrendLayout.step(viewport.widthPx, padPx)
    val maxScrollPx = TrendLayout.maxScroll(viewport.widthPx, padPx, trend.size, stepPx)

    fun clampScroll(raw: Float): Float = raw.coerceIn(0f, maxScrollPx)
    fun xOf(index: Int): Float = padPx + index * stepPx

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(KnowledgeSpec.TREND_PLOT_HEIGHT)
            .testTag(KnowledgeTags.TREND_CHART)
            .semantics { contentDescription = "互动变化折线图，共 ${trend.size} 个数据点，可左右拖动或点选查看" }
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
                                    val prevIndex = viewport.selected.floatValue.roundToInt()
                                    val nextIndex = TrendLayout.syncFocusOnScroll(
                                        viewport.scrollPx, stepPx, trend.size
                                    )
                                    viewport.selected.floatValue = nextIndex.toFloat()
                                    if (nextIndex != prevIndex) LoveBrainHaptics.threshold(haptics)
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
            .pointerInput(trend, stepPx, maxScrollPx, tapHitRadiusPx) {
                detectTapGestures { offset ->
                    val hit = TrendLayout.nearestPointIndex(
                        points = trend,
                        tapX = offset.x,
                        tapY = offset.y,
                        scrollPx = viewport.scrollPx,
                        padPx = padPx,
                        stepPx = stepPx,
                        canvasHeightPx = size.height.toFloat(),
                        hitRadiusPx = tapHitRadiusPx
                    )
                    if (hit != null) {
                        val prevIndex = viewport.selected.floatValue.roundToInt()
                        viewport.selected.floatValue = hit.toFloat()
                        if (hit != prevIndex) LoveBrainHaptics.threshold(haptics)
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
            // 选中节点纵向虚线基准线：直观连接折线节点与日期轴
            val selectedX = xOf(selectedIndex) - scroll
            val selectedY = TrendLayout.yOf(trend[selectedIndex].score, size.height)
            if (selectedX in -stepPx..(size.width + stepPx)) {
                val guideDash = PathEffect.dashPathEffect(floatArrayOf(3f * scaleY, 3f * scaleY))
                drawLine(
                    color = palette.accent.copy(alpha = 0.34f),
                    start = Offset(selectedX, selectedY),
                    end = Offset(selectedX, baseline),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = guideDash
                )
            }

            trend.forEachIndexed { index, point ->
                val x = xOf(index) - scroll
                if (x < -stepPx || x > size.width + stepPx) return@forEachIndexed
                val y = TrendLayout.yOf(point.score, size.height)
                val center = Offset(x, y)
                val isSelected = index == selectedIndex
                val radius = when {
                    isSelected -> maxOf(KnowledgeSpec.TREND_DOT_LAST, KnowledgeSpec.TREND_DOT + 1.0f) * scaleY
                    index == lastIndex -> KnowledgeSpec.TREND_DOT_LAST * scaleY
                    else -> KnowledgeSpec.TREND_DOT * scaleY
                }
                if (isSelected) {
                    drawCircle(
                        palette.accent.copy(alpha = 0.14f),
                        radius = KnowledgeSpec.TREND_HALO_RADIUS * 1.35f * scaleY,
                        center = center
                    )
                    drawCircle(
                        palette.accent.copy(alpha = 0.28f),
                        radius = KnowledgeSpec.TREND_HALO_RADIUS * scaleY,
                        center = center
                    )
                }
                val ring = if (isSelected) KnowledgeSpec.TREND_DOT_RING * 1.2f else KnowledgeSpec.TREND_DOT_RING
                drawCircle(palette.card, radius = radius + ring * scaleY, center = center)
                drawCircle(if (isSelected) palette.accentDeep else palette.accent, radius = radius, center = center)
            }

            val normalLabelStyle = TextStyle(
                fontSize = KnowledgeSpec.TREND_AXIS_LABEL_SIZE.sp,
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                fontFeatureSettings = LoveBrainType.TABULAR_NUMS
            )
            val selectedLabelStyle = TextStyle(
                fontSize = KnowledgeSpec.TREND_AXIS_LABEL_SIZE.sp,
                color = palette.accentDeep,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = LoveBrainType.TABULAR_NUMS
            )
            val labelBaseline = KnowledgeSpec.TREND_AXIS_Y * scaleY
            trend.forEachIndexed { index, point ->
                val x = xOf(index) - scroll
                if (x < -stepPx || x > size.width + stepPx) return@forEachIndexed
                val style = if (index == selectedIndex) selectedLabelStyle else normalLabelStyle
                val measured = measurer.measure(shortDate(point.date), style)
                val left = (x - measured.size.width / 2f).coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                drawText(measured, topLeft = Offset(left, labelBaseline - measured.size.height))
            }
        }
    }
}
