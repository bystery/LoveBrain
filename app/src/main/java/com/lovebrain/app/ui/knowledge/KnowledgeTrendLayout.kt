package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.model.TrendPoint
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 趋势图窗口的纯几何坐标换算。抽成不依赖 Compose 的函数，是为了让
 * 「一屏 7 点」「初始停在最新」「翻页步长 = 一屏」这些规则可以被单测钉住。
 */
internal object TrendLayout {
    /** 一屏显示的点数：共 7 个点、6 段。 */
    const val POINTS_PER_WINDOW = 7

    /** 相邻两点的横向间距（px）。视口宽度不足以放 7 个点时退化为 1，避免除零。 */
    fun step(viewportPx: Float, padPx: Float): Float {
        val usable = viewportPx - 2f * padPx
        if (usable <= 0f) return 1f
        return usable / (POINTS_PER_WINDOW - 1)
    }

    /** 画布总宽：至少一屏，否则 `pad + (n−1)×step + pad`。 */
    fun totalWidth(viewportPx: Float, padPx: Float, count: Int, stepPx: Float): Float =
        maxOf(viewportPx, padPx * 2f + (count - 1) * stepPx)

    /** 纵坐标：`y = 112 − value×0.91`，再按画布高度从 138 规范高度等比缩放。 */
    fun yOf(score: Int, canvasHeightPx: Float): Float {
        val scale = canvasHeightPx / KnowledgeSpec.TREND_PLOT_HEIGHT.value
        return (KnowledgeSpec.TREND_BASELINE - score.coerceIn(0, 100) * KnowledgeSpec.TREND_VALUE_SCALE) * scale
    }

    /** 当前视口最左与最右可见点的下标（闭区间）。 */
    fun visibleRange(scrollPx: Float, stepPx: Float, count: Int): IntRange {
        if (count == 0) return IntRange.EMPTY
        val first = (scrollPx / stepPx).roundToInt().coerceIn(0, count - 1)
        val last = (first + POINTS_PER_WINDOW - 1).coerceAtMost(count - 1)
        return first..last
    }

    /** 翻页或拖拽结束后，将焦点日期同步到当前可见窗口的末点（最新可见日期）。 */
    fun syncFocusOnScroll(scrollPx: Float, stepPx: Float, count: Int): Int {
        if (count <= 0) return 0
        return visibleRange(scrollPx, stepPx, count).last
    }

    /** 日期范围文案：`起 – 止`，短日期用 [shortDate]。 */
    fun rangeLabel(trend: List<TrendPoint>, scrollPx: Float, stepPx: Float): String {
        val range = visibleRange(scrollPx, stepPx, trend.size)
        return "${shortDate(trend[range.first].date)} – ${shortDate(trend[range.last].date)}"
    }

    /** 最大可滚动距离：画布总宽减去视口宽，不为负。 */
    fun maxScroll(viewportPx: Float, padPx: Float, count: Int, stepPx: Float): Float =
        (totalWidth(viewportPx, padPx, count, stepPx) - viewportPx).coerceAtLeast(0f)

    /**
     * 点击命中检测：在内容坐标系（已加回 scrollPx）里定位目标数据点。
     * 优先匹配横向距离 `<= stepPx * 0.65f` 的最近点；若略偏但在 [hitRadiusPx] 欧氏距离内，
     * 再放宽到 `stepPx * 0.85f` 并结合纵坐标防相邻高低点误判。
     */
    fun nearestPointIndex(
        points: List<TrendPoint>,
        tapX: Float,
        tapY: Float?,
        scrollPx: Float,
        padPx: Float,
        stepPx: Float,
        canvasHeightPx: Float,
        hitRadiusPx: Float
    ): Int? {
        if (points.isEmpty() || stepPx <= 0f) return null
        val contentX = tapX + scrollPx
        val rawIndex = ((contentX - padPx) / stepPx).roundToInt().coerceIn(0, points.lastIndex)
        val dx = abs(contentX - (padPx + rawIndex * stepPx))
        if (dx <= stepPx * 0.65f) return rawIndex
        if (tapY != null && canvasHeightPx > 0f && hitRadiusPx > 0f) {
            val dy = abs(tapY - yOf(points[rawIndex].score, canvasHeightPx))
            if (dx <= stepPx * 0.85f && dx * dx + dy * dy <= hitRadiusPx * hitRadiusPx) return rawIndex
        }
        return null
    }
}

/** 低于这个点数时趋势图没有意义，显空态。 */
internal const val TREND_MIN_POINTS = 2

internal fun List<TrendPoint>.hasTrend(): Boolean = size >= TREND_MIN_POINTS

/** `MM.DD`：趋势图横轴的短日期（去年份、把连字符换成点）。 */
fun shortDate(fullDate: String): String =
    if (fullDate.length >= 10 && fullDate[4] == '-' && fullDate[7] == '-') {
        "${fullDate.substring(5, 7)}.${fullDate.substring(8, 10)}"
    } else {
        fullDate
    }

/** 互动能量的三档解读。阈值是业务规则，所以是公开的顶层纯函数，供单测直接钉住。 */
fun energyVerdict(ratio: Int): String = when {
    ratio > 56 -> "你更主动"
    ratio < 44 -> "对方更主动"
    else -> "彼此呼应"
}
