package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.cos
import kotlin.math.sin

/** 雷达五维的固定顺序：亲密 / 情绪 / 信任 / 安全 / 主动。 */
val RADAR_DIMS = listOf("亲密", "情绪", "信任", "安全", "主动")

/** 雷达图交互态的顶点触控命中半径（dp）。 */
internal const val RADAR_HIT_RADIUS_DP: Float = 28f

/** 雷达图点选命中的维度与分值。 */
internal data class RadarSelection(val index: Int, val label: String, val score: Int)

/**
 * 在雷达五维各数据顶点中查找距离点击坐标 `(tapX, tapY)` 最近且不超过 [maxDistancePx] 的顶点下标。
 * [points] 为空或 [maxDistancePx] 非正时返回 null。
 */
internal fun nearestRadarVertexIndex(
    points: List<Offset>,
    tapX: Float,
    tapY: Float,
    maxDistancePx: Float
): Int? {
    if (points.isEmpty() || maxDistancePx <= 0f) return null
    val maxDistSq = maxDistancePx * maxDistancePx
    var bestIndex = -1
    var bestDistSq = maxDistSq
    points.forEachIndexed { index, point ->
        val dx = tapX - point.x
        val dy = tapY - point.y
        val distSq = dx * dx + dy * dy
        if (distSq <= bestDistSq) {
            bestDistSq = distSq
            bestIndex = index
        }
    }
    return bestIndex.takeIf { it >= 0 }
}

/** 顶点方向：从正上方起顺时针 5 等分（`i * 2π/5 - π/2`）。 */
internal fun radarVertex(index: Int, radius: Float, cx: Float, cy: Float): Offset {
    val angle = Math.PI * 2 * index / RADAR_DIMS.size - Math.PI / 2
    return Offset(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat())
}

/** 五个顶点依次连线并闭合；[fractions] 的每一项是该顶点占 [radius] 的比例。 */
internal fun radarPolygon(fractions: List<Float>, radius: Float, cx: Float, cy: Float): Path = Path().apply {
    fractions.forEachIndexed { index, fraction ->
        val point = radarVertex(index, radius * fraction, cx, cy)
        if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
    }
    close()
}

/**
 * 五维雷达图的两档画法。两档共用 140×130 规范画布，区别只在数据区半径与线宽：
 * `hero` 版数据区半径 35、外面留一圈放维度名；网格小卡数据区撑到 53、不标名字。
 * 字段都是规范画布的无量纲单位（[KnowledgeSpec] 里同样以 `Float` 声明），画的时候乘 [RadarScale] 得到像素。
 */
internal enum class RadarFrame(val dataRadius: Float, val stroke: Float, val dot: Float) {
    /** 置顶大卡：带维度名标签环。 */
    HERO(KnowledgeSpec.RADAR_VIEW_R_HERO, KnowledgeSpec.RADAR_HERO_STROKE, KnowledgeSpec.RADAR_DOT_HERO),

    /** 网格小卡：无标签，线更粗才在小尺寸下看得清。 */
    GRID(KnowledgeSpec.RADAR_VIEW_R, KnowledgeSpec.RADAR_STROKE, KnowledgeSpec.RADAR_DOT);
}

/**
 * 把 140×130 规范坐标等比缩放进画布：缩放比取较紧的一轴，图形不会被拉扁。
 * 只提供 `scale * unit` 一种乘法（成员运算符只能挂在左操作数上）：规范单位 → 像素。
 */
internal data class RadarScale(val factor: Float, val cx: Float, val cy: Float) {
    operator fun times(unit: Float): Float = unit * factor

    companion object {
        fun fit(width: Float, height: Float): RadarScale {
            val factor = minOf(width / KnowledgeSpec.RADAR_VIEW_W, height / KnowledgeSpec.RADAR_VIEW_H)
            val drawnW = KnowledgeSpec.RADAR_VIEW_W * factor
            val drawnH = KnowledgeSpec.RADAR_VIEW_H * factor
            // 圆心 (70,65) 恰在规范画布正中，把画好的区域在画布里居中即可
            return RadarScale(factor, (width - drawnW) / 2f + KnowledgeSpec.RADAR_VIEW_CX * factor, (height - drawnH) / 2f + KnowledgeSpec.RADAR_VIEW_CY * factor)
        }
    }
}
