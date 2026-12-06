package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp

/**
 * 关系阶段标（原型 `.phase`）在两处的终态取值。同一个元素在列表卡与详情封面上内边距、圆角、
 * 圆点间距都不同，圆点在封面上还是实心的（`background:currentColor`）——差异列在这里，
 * [PhaseBadge] 只负责按规格画，不认识「这是哪一处」。
 */
internal data class PhaseBadgeSpec(
    val radius: Dp,
    val paddingH: Dp,
    val paddingV: Dp,
    val dot: Dp,
    val dotGap: Dp,
    /** 圆点不透明度：列表卡 `.phase:before{opacity:.65}`；封面无此声明，取 1。 */
    val dotAlpha: Float
)

/**
 * 关系阶段标（原型 `.phase`）：浅底圆角小牌 + 左侧圆点 + 文案。圆点与文字同用 [ink]。
 * 压在立绘上时由调用方给人物的墨色，封面上给主题强调色。
 */
@Composable
internal fun PhaseBadge(text: String, ink: Color, plate: Color, style: TextStyle, spec: PhaseBadgeSpec, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(spec.radius))
            .background(plate)
            .padding(horizontal = spec.paddingH, vertical = spec.paddingV),
        horizontalArrangement = Arrangement.spacedBy(spec.dotGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(spec.dot)
                .clip(RoundedCornerShape(50))
                .background(ink.copy(alpha = spec.dotAlpha))
        )
        Text(text = text, style = style, color = ink)
    }
}

/**
 * 「置顶」标（原型 `.pinned`）：11dp 图钉线稿 + 文字，只在置顶大卡右上角出现。
 * 装饰性元素，不进语义树——卡片自身的 contentDescription 已经说明了这张卡是谁。
 */
@Composable
internal fun PinnedMark(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clearAndSetSemantics { },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.size(KnowledgeSpec.PINNED_ICON)) {
            // 原型图钉的 path 逐段转录（viewBox 16 → 11dp 等比缩放）：钉帽 → 钉身 → 底座 → 钉尖
            val k = size.width / 16f
            fun at(x: Float, y: Float) = Offset(x * k, y * k)
            val path = Path().apply {
                moveTo(at(5f, 2f).x, at(5f, 2f).y)
                lineTo(at(11f, 2f).x, at(11f, 2f).y)
                lineTo(at(10f, 7f).x, at(10f, 7f).y)
                lineTo(at(13f, 10f).x, at(13f, 10f).y)
                lineTo(at(3f, 10f).x, at(3f, 10f).y)
                lineTo(at(6f, 7f).x, at(6f, 7f).y)
                close()
                moveTo(at(8f, 10f).x, at(8f, 10f).y)
                lineTo(at(8f, 15f).x, at(8f, 15f).y)
            }
            drawPath(path, KnowledgeSpec.PINNED_INK, style = Stroke(width = KnowledgeSpec.PINNED_ICON_STROKE * k))
        }
        Text(
            text = "置顶",
            style = KnowledgeSpec.PINNED_STYLE,
            modifier = Modifier.padding(start = KnowledgeSpec.PINNED_GAP)
        )
    }
}

/**
 * 列表卡的两向压暗（原型 `.card:after` 底部层 + 置顶大卡独有的 `.hero:before` 右侧层）。
 * 压暗画在立绘之上、文字之下，白字才读得清。
 */
@Composable
internal fun CardShades(hero: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
    ) {
        if (hero) {
            Box(modifier = Modifier.fillMaxSize().background(KnowledgeSpec.heroSideShade()))
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (hero) KnowledgeSpec.heroBottomShade() else KnowledgeSpec.gridBottomShade())
        )
    }
}
