package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.model.TrendPoint

/**
 * 「互动变化」标题行：趋势图标 + 标题在左；有数据时右侧是 更早 / 日期范围 / 更新。
 * 翻页钮同步更新视口偏移与焦点日期，配色跟随当前主题。
 */
@Composable
internal fun TrendHeadingRow(trend: List<TrendPoint>, viewport: TrendViewport, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val padPx = with(LocalDensity.current) { KnowledgeSpec.TREND_PAD.toPx() }
    val stepPx = TrendLayout.step(viewport.widthPx, padPx)
    val maxScrollPx = TrendLayout.maxScroll(viewport.widthPx, padPx, trend.size, stepPx)
    val step = stepPx * (TrendLayout.POINTS_PER_WINDOW - 1)

    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = KnowledgeSpec.TREND_HEADING_BOTTOM),
        verticalAlignment = Alignment.CenterVertically
    ) {
        KnowledgeIcon(imageVector = LbIcons.Trend, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.TREND_TITLE_ICON))
        Spacer(modifier = Modifier.width(KnowledgeSpec.TREND_TITLE_GAP))
        Text("互动变化", style = KnowledgeText.TrendTitle, color = palette.dark, modifier = Modifier.weight(1f))
        if (trend.hasTrend()) {
            // 画布尚未 onSizeChanged 时 widthPx 还是占位值，step/maxScroll 不可信：钮全禁、文案留空，避免首帧闪出错误区间
            val ready = viewport.measured
            StepButton(label = "查看更早互动", back = true, enabled = ready && viewport.scrollPx > 1f) {
                val nextScroll = (viewport.scrollPx - step).coerceIn(0f, maxScrollPx)
                viewport.scrollPx = nextScroll
                viewport.selected.floatValue = TrendLayout.syncFocusOnScroll(nextScroll, stepPx, trend.size).toFloat()
                LoveBrainHaptics.threshold(haptics)
            }
            Text(
                text = if (ready) TrendLayout.rangeLabel(trend, viewport.scrollPx, stepPx) else " ",
                style = KnowledgeText.TrendDate.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .testTag(KnowledgeTags.TREND_RANGE)
            )
            StepButton(label = "查看更新互动", back = false, enabled = ready && viewport.scrollPx < maxScrollPx - 1f) {
                val nextScroll = (viewport.scrollPx + step).coerceIn(0f, maxScrollPx)
                viewport.scrollPx = nextScroll
                viewport.selected.floatValue = TrendLayout.syncFocusOnScroll(nextScroll, stepPx, trend.size).toFloat()
                LoveBrainHaptics.threshold(haptics)
            }
        }
    }
}

/** 翻页钮：48dp 触控热区内嵌 28dp 圆角小方块；禁用透明度统一由 PressScaleBox 处理。 */
@Composable
private fun StepButton(label: String, back: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.TREND_STEP_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentDescription = label,
        modifier = Modifier.size(AppDimens.TOUCH_TARGET_MIN_DP.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(shape)
                .background(palette.soft)
                .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape),
            contentAlignment = Alignment.Center
        ) {
            KnowledgeIcon(
                imageVector = if (back) KnowledgeIcons.ChevronLeft else LbIcons.ChevronRight,
                tint = palette.accent,
                modifier = Modifier.size(KnowledgeSpec.TREND_STEP_ICON)
            )
        }
    }
}
