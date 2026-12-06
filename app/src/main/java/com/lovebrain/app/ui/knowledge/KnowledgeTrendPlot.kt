package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.lovebrain.app.model.TrendPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 趋势图的共享滚动状态：视口宽、横向偏移、选中点。**唯一**的状态来源——卡片、标题行、画布、焦点行
 * 都读写同一个实例，没有第二份副本可以失同步。[initialSelected] 是初始选中的点（最新一条）。
 *
 * 三个量里只有「选中点」跨进程重建保留：视口宽是布局量出来的，重建后下一帧就会重新量，
 * 横向偏移随之在首次量宽时滚回最右（停在最新一条）——这两样都不必进 Bundle。
 */
@Composable
internal fun rememberTrendViewport(initialSelected: Int): TrendViewport {
    // key 取初始选中下标（即最新一条）：数据条数变了（导入、换人）就是另一张图，选中从头来
    val selected = rememberSaveable(initialSelected) { mutableFloatStateOf(initialSelected.toFloat()) }
    return remember(selected) { TrendViewport(selected = selected) }
}

/**
 * [selected] 由调用方用 `rememberSaveable` 持有，所以能跨进程重建；其余状态只在内存里。
 * 把它作为构造入参而不是事后塞进来，是为了让「选中点可保存」这件事在类型上成立，不留可空分支。
 */
@Stable
internal class TrendViewport(val selected: MutableFloatState) {
    /** 视口宽（px）。初值 1px 只是占位：画布量到真实宽度之前算不出步距。 */
    var widthPx by mutableFloatStateOf(1f)
    /** 横向偏移（px），0 表示停在最早一条。 */
    var scrollPx by mutableFloatStateOf(0f)
    /** 还没按真实宽度定位过。 */
    private var positioned = false

    /**
     * 画布把量到的宽度交进来。首次拿到真实宽度时滚到最右——原型 `paint()` 打开即停在最新一条
     * （`scrollLeft = scrollWidth - clientWidth`）；之后宽度变了只更新宽度，滚动位置交给用户操作。
     *
     * 由布局回调（`onSizeChanged`）调用，不在绘制阶段写状态。
     */
    fun onMeasured(measuredWidthPx: Float, maxScrollPx: Float) {
        widthPx = measuredWidthPx
        if (!positioned) {
            scrollPx = maxScrollPx
            positioned = true
        }
    }
}

/**
 * 趋势画布（原型 `trendChart` 的 SVG）：虚线网格、面积、折线、数据点、x 轴日期。
 * 整条折线按固定步距画在一个比视口更宽的坐标系里，视口只平移不缩放。
 */
@Composable
internal fun TrendPlot(trend: List<TrendPoint>, viewport: TrendViewport, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val padPx = with(density) { KnowledgeSpec.TREND_PAD.toPx() }
    // 原型 `initTrend`：累计横向位移超过 5px 才算拖拽，之前的小抖动不移动视口（按密度换算，高密度屏不吃亏）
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
            // 宽度是布局量出来的：在布局回调里交给视口，绘制阶段只读
            .onSizeChanged { measured ->
                // 步距与最大偏移都随宽度变，必须按量到的宽度重算，不能用上一帧的旧值
                val measuredStep = TrendLayout.step(measured.width.toFloat(), padPx)
                viewport.onMeasured(measured.width.toFloat(), TrendLayout.maxScroll(measured.width.toFloat(), padPx, trend.size, measuredStep))
            }
            .pointerInput(trend.size, stepPx, maxScrollPx) {
                var dragging = false
                var accumulatedX = 0f
                detectDragGestures(
                    onDragStart = {
                        dragging = false
                        accumulatedX = 0f
                    },
                    onDragEnd = {
                        if (dragging) {
                            viewport.selected.floatValue = ((viewport.scrollPx + viewport.widthPx - padPx) / stepPx).roundToInt()
                                .coerceIn(0, trend.size - 1).toFloat()
                        }
                    }
                ) { change, dragAmount ->
                    change.consume()
                    accumulatedX += abs(dragAmount.x)
                    if (!dragging && accumulatedX > dragSlopPx) dragging = true
                    if (dragging) viewport.scrollPx = clampScroll(viewport.scrollPx - dragAmount.x)
                }
            }
            .pointerInput(trend.size, stepPx, maxScrollPx) {
                detectTapGestures { offset ->
                    val index = ((offset.x + viewport.scrollPx - padPx) / stepPx).roundToInt()
                    if (index in trend.indices && abs(offset.x + viewport.scrollPx - xOf(index)) < stepPx / 2f) {
                        viewport.selected.floatValue = index.toFloat()
                    }
                }
            }
    ) {
        // 原型 SVG 的 `viewBox 0 0 … 138`：下面所有几何量（线宽、点径、虚线步长）都是 viewBox 单位，
        // 必须乘上这个换算比才落到像素。不乘的话它们会被当成物理 px，3× 屏上只有设计值的三分之一
        val scaleY = size.height / KnowledgeSpec.TREND_PLOT_HEIGHT.value
        val scroll = viewport.scrollPx
        val baseline = TrendLayout.yOf(0, size.height)

        // 四条水平虚线：y = 21 / 51 / 82 / 112
        val gridDash = PathEffect.dashPathEffect(
            floatArrayOf(KnowledgeSpec.TREND_GRID_DASH_ON * scaleY, KnowledgeSpec.TREND_GRID_DASH_OFF * scaleY)
        )
        listOf(21f, 51f, 82f, 112f).forEach { gridY ->
            val y = gridY * scaleY
            drawLine(KnowledgeSpec.TREND_GRID, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f * scaleY, pathEffect = gridDash)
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
                    KnowledgeSpec.TREND_AREA.copy(alpha = KnowledgeSpec.TREND_AREA_TOP_ALPHA),
                    KnowledgeSpec.TREND_AREA.copy(alpha = KnowledgeSpec.TREND_AREA_BOTTOM_ALPHA)
                )
            )
        )
        drawPath(
            line,
            KnowledgeSpec.TREND_LINE,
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
                    KnowledgeSpec.TREND_HALO.copy(alpha = KnowledgeSpec.TREND_HALO_ALPHA),
                    radius = KnowledgeSpec.TREND_HALO_RADIUS * scaleY,
                    center = center
                )
            }
            drawCircle(Color.White, radius = radius + KnowledgeSpec.TREND_DOT_RING * scaleY, center = center)
            drawCircle(KnowledgeSpec.TREND_LINE, radius = radius, center = center)
        }

        // 字号是 sp，本身已随系统密度与字体缩放，不再乘 scaleY
        val labelStyle = TextStyle(fontSize = KnowledgeSpec.TREND_AXIS_LABEL_SIZE.sp, color = KnowledgeSpec.TREND_AXIS_LABEL)
        val labelBaseline = KnowledgeSpec.TREND_AXIS_Y * scaleY
        trend.forEachIndexed { index, point ->
            val x = xOf(index) - scroll
            if (x < -stepPx || x > size.width + stepPx) return@forEachIndexed
            val measured = measurer.measure(shortDate(point.date), labelStyle)
            drawText(measured, topLeft = Offset(x - measured.size.width / 2f, labelBaseline - measured.size.height))
        }
    }
}
