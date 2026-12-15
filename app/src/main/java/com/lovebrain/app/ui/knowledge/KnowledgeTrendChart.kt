package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.model.TrendPoint
import kotlin.math.roundToInt

/**
 * 图表本体：画布 + 焦点行。不足 2 点时显统一空态，不画图。
 * 标题行与翻页钮在 [TrendHeadingRow]——洞察标题夹在标题行与图之间，三者不能封在同一个组件里。
 */
@Composable
internal fun TrendChart(trend: List<TrendPoint>, viewport: TrendViewport, modifier: Modifier = Modifier) {
    if (!trend.hasTrend()) {
        Box(modifier = modifier.fillMaxWidth().testTag(KnowledgeTags.TREND_EMPTY)) {
            EmptyBlock(
                text = "继续积累对话后生成趋势",
                icon = LbIcons.Trend
            )
        }
        return
    }
    Column(modifier = modifier.fillMaxWidth()) {
        TrendPlot(trend = trend, viewport = viewport)
        TrendFocusRow(focused = trend[viewport.selected.floatValue.roundToInt().coerceIn(0, trend.size - 1)])
    }
}

/** 焦点行：圆点 + 完整日期 + 等宽分值在左，「聊天活跃度」在右（随主题配色）。 */
@Composable
private fun TrendFocusRow(focused: TrendPoint) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = KnowledgeSpec.TREND_FOCUS_MIN_HEIGHT)
            .padding(top = KnowledgeSpec.TREND_FOCUS_TOP)
            .testTag(KnowledgeTags.TREND_FOCUS),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TREND_FOCUS_DOT_GAP)
        ) {
            Box(
                modifier = Modifier
                    .size(KnowledgeSpec.TREND_FOCUS_DOT_SIZE)
                    .clip(RoundedCornerShape(50))
                    .background(palette.accent)
            )
            Text(
                text = focused.date,
                style = KnowledgeText.TrendFocus.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${focused.score}",
                style = KnowledgeSpec.TREND_FOCUS_VALUE.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                color = palette.accentDeep,
                maxLines = 1
            )
        }
        Text(
            text = "聊天活跃度",
            style = KnowledgeSpec.TREND_FOCUS_RIGHT_STYLE,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
