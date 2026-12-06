package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.TrendPoint
import kotlin.math.roundToInt

/**
 * 「互动变化」标题行（原型 `.trendHeading`）：趋势图标 + 标题在左；有数据时右侧是 更早 / 日期范围 / 更新。
 * 翻页钮改的就是 [viewport] 里那条视口——标题行与图表共用它，没有第二份状态。
 * 不足成图时不挂翻页钮与日期范围（原型 `d.trend ? <controls> : ''`）。
 */
@Composable
internal fun TrendHeadingRow(trend: List<TrendPoint>, viewport: TrendViewport, modifier: Modifier = Modifier) {
    val padPx = with(LocalDensity.current) { KnowledgeSpec.TREND_PAD.toPx() }
    val stepPx = TrendLayout.step(viewport.widthPx, padPx)
    val maxScrollPx = TrendLayout.maxScroll(viewport.widthPx, padPx, trend.size, stepPx)
    val step = stepPx * (TrendLayout.POINTS_PER_WINDOW - 1)

    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = KnowledgeSpec.TREND_HEADING_BOTTOM),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KnowledgeIcon(imageVector = LbIcons.Trend, tint = KnowledgeSpec.TREND_TITLE_INK, modifier = Modifier.size(KnowledgeSpec.TREND_TITLE_ICON))
        Spacer(modifier = Modifier.width(KnowledgeSpec.TREND_TITLE_GAP))
        Text("互动变化", style = KnowledgeText.TrendTitle, color = LoveBrainTheme.colors.dark, modifier = Modifier.weight(1f))
        if (trend.hasTrend()) {
            StepButton(label = "查看更早互动", back = true, enabled = viewport.scrollPx > 1f) {
                viewport.scrollPx = (viewport.scrollPx - step).coerceIn(0f, maxScrollPx)
            }
            Text(
                text = TrendLayout.rangeLabel(trend, viewport.scrollPx, stepPx),
                style = KnowledgeText.TrendDate,
                color = KnowledgeSpec.TREND_RANGE_INK,
                modifier = Modifier
                    .padding(horizontal = KnowledgeSpec.TREND_STEP_GAP)
                    .testTag(KnowledgeTags.TREND_RANGE)
            )
            StepButton(label = "查看更新互动", back = false, enabled = viewport.scrollPx < maxScrollPx - 1f) {
                viewport.scrollPx = (viewport.scrollPx + step).coerceIn(0f, maxScrollPx)
            }
        }
    }
}

/** 翻页钮（原型 `.trendControls button`）：25dp 圆角小方块；禁用时整体降到 35% 不透明度（`button:disabled{opacity:.35}`）。 */
@Composable
private fun StepButton(label: String, back: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(KnowledgeSpec.TREND_STEP_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentDescription = label,
        modifier = Modifier
            .graphicsLayer { alpha = if (enabled) 1f else KnowledgeSpec.TREND_STEP_DISABLED_ALPHA }
            .size(KnowledgeSpec.TREND_STEP)
            .clip(shape)
            .background(KnowledgeSpec.TREND_STEP_PLATE)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, KnowledgeSpec.TREND_STEP_EDGE, shape)
    ) {
        KnowledgeIcon(
            imageVector = if (back) KnowledgeIcons.ChevronLeft else LbIcons.ChevronRight,
            tint = KnowledgeSpec.TREND_STEP_INK,
            modifier = Modifier.size(KnowledgeSpec.TREND_STEP_ICON)
        )
    }
}
