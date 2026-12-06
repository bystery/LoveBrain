package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp

/** 一段二次贝塞尔：控制点 + 终点，坐标是原型 `viewBox 340×170` 里的单位。 */
private class Quad(val cx: Float, val cy: Float, val x: Float, val y: Float)

/** 一笔花枝：起点 + 连续的若干段曲线。 */
private class Bough(val x: Float, val y: Float, val curves: List<Quad>)

/** 原型 `<path d="M8 145Q35 97 64 72M20 124Q5 103 13 93…">` 逐笔转录，共 6 笔。 */
private val COVER_BOUGHS = listOf(
    Bough(8f, 145f, listOf(Quad(35f, 97f, 64f, 72f))),
    Bough(20f, 124f, listOf(Quad(5f, 103f, 13f, 93f))),
    Bough(32f, 110f, listOf(Quad(48f, 98f, 49f, 87f))),
    Bough(43f, 95f, listOf(Quad(25f, 72f, 33f, 65f))),
    Bough(315f, 8f, listOf(Quad(292f, 29f, 297f, 56f))),
    Bough(302f, 23f, listOf(Quad(322f, 24f, 326f, 38f)))
)

/**
 * 封面上的花枝线稿（原型 `<svg class="decor" viewBox="0 0 340 170" preserveAspectRatio="none">`）：
 * 左下四笔、右上两笔，纯装饰。`preserveAspectRatio="none"` 意味着它随封面拉伸而不是等比缩放。
 */
@Composable
internal fun CoverDecor(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.clearAndSetSemantics { }) {
        // x、y 各自按封面尺寸拉伸，所以两个方向分别缩放
        val sx = size.width / KnowledgeSpec.DECOR_VIEW_W
        val sy = size.height / KnowledgeSpec.DECOR_VIEW_H
        // 线宽是 viewBox 单位（`.decor g{stroke-width:.7}`），要乘换算比才落到像素；
        // 两个方向拉伸比不同，取较紧的一轴，线在任何封面上都不会粗过设计
        val strokeScale = minOf(sx, sy)
        COVER_BOUGHS.forEach { bough ->
            val path = Path()
            path.moveTo(bough.x * sx, bough.y * sy)
            bough.curves.forEach { q ->
                path.quadraticBezierTo(q.cx * sx, q.cy * sy, q.x * sx, q.y * sy)
            }
            drawPath(path, KnowledgeSpec.DECOR_INK, style = Stroke(width = KnowledgeSpec.DECOR_STROKE * strokeScale))
        }
    }
}

/**
 * 图鉴未选时的占位（原型 `unknownArt()`）：淡底虚线圆 + 问号。它不是「图片加载失败」的替代图，
 * 而是明确告诉用户这一格还没填——所以和真实图鉴一样大、一样能点。
 */
@Composable
internal fun UnknownExhibitArt(size: Dp, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics { }
    ) {
        // 原型 viewBox 80×66，图形以 (40,33) 为中心：按较紧的一轴等比缩放并居中
        val scale = minOf(this.size.width / 80f, this.size.height / 66f)
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        fun at(x: Float, y: Float) = Offset(center.x + (x - 40f) * scale, center.y + (y - 33f) * scale)
        drawCircle(KnowledgeSpec.EXHIBIT_UNKNOWN_PLATE, radius = 23f * scale, center = center)
        drawCircle(
            color = KnowledgeSpec.EXHIBIT_UNKNOWN_INK,
            radius = 23f * scale,
            center = center,
            style = Stroke(
                width = 1f * scale,
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(KnowledgeSpec.EXHIBIT_UNKNOWN_DASH_ON * scale, KnowledgeSpec.EXHIBIT_UNKNOWN_DASH_OFF * scale)
                )
            )
        )
        // 问号：M31 25 q0 -9 10 -9 q10 0 10 9 q0 5 -8 9 l-3 5
        val hook = Path().apply {
            moveTo(at(31f, 25f).x, at(31f, 25f).y)
            quadraticBezierTo(at(31f, 16f).x, at(31f, 16f).y, at(41f, 16f).x, at(41f, 16f).y)
            quadraticBezierTo(at(51f, 16f).x, at(51f, 16f).y, at(51f, 25f).x, at(51f, 25f).y)
            quadraticBezierTo(at(51f, 30f).x, at(51f, 30f).y, at(43f, 34f).x, at(43f, 34f).y)
            lineTo(at(40f, 39f).x, at(40f, 39f).y)
        }
        drawPath(hook, KnowledgeSpec.EXHIBIT_UNKNOWN_INK, style = Stroke(width = KnowledgeSpec.EXHIBIT_UNKNOWN_STROKE * scale))
        drawCircle(KnowledgeSpec.EXHIBIT_UNKNOWN_INK, radius = 2f * scale, center = at(40f, 47f))
    }
}
