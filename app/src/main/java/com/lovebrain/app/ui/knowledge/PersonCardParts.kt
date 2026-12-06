package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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

/**
 * 关系阶段标（原型 `.phase`）：浅底圆角小牌 + 左侧 5dp 圆点 + 文案。圆点与文字同用 [ink]，
 * 圆点再降到 65% 不透明度。压在立绘上时由调用方给人物的墨色，封面上给主题强调色。
 */
@Composable
internal fun PhaseBadge(text: String, ink: Color, plate: Color, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(KnowledgeSpec.PHASE_RADIUS))
            .background(plate)
            .padding(horizontal = KnowledgeSpec.PHASE_PADDING_H, vertical = KnowledgeSpec.PHASE_PADDING_V),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(KnowledgeSpec.PHASE_DOT)
                .clip(RoundedCornerShape(50))
                .background(ink.copy(alpha = KnowledgeSpec.PHASE_DOT_ALPHA))
        )
        Text(text = text, style = style, color = ink, modifier = Modifier.padding(start = KnowledgeSpec.PHASE_DOT_GAP))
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
