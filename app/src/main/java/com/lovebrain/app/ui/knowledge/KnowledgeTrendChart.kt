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
import com.lovebrain.app.model.TrendPoint
import kotlin.math.roundToInt

/**
 * 图表本体（原型 `trendChart`）：画布 + 焦点行。不足 2 点时显「继续积累」空态，不画图。
 * 标题行与翻页钮在 [TrendHeadingRow]——原型把洞察标题夹在标题行与图之间，三者不能封在同一个组件里。
 */
@Composable
internal fun TrendChart(trend: List<TrendPoint>, viewport: TrendViewport, modifier: Modifier = Modifier) {
    if (!trend.hasTrend()) {
        Text(
            text = "继续积累对话后生成趋势",
            style = KnowledgeText.TrendEmpty,
            color = KnowledgeSpec.TREND_EMPTY_INK,
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = KnowledgeSpec.TREND_EMPTY_VERTICAL, horizontal = KnowledgeSpec.TREND_EMPTY_HORIZONTAL)
                .testTag(KnowledgeTags.TREND_EMPTY)
        )
        return
    }
    Column(modifier = modifier.fillMaxWidth()) {
        TrendPlot(trend = trend, viewport = viewport)
        TrendFocusRow(focused = trend[viewport.selected.floatValue.roundToInt().coerceIn(0, trend.size - 1)])
    }
}

/** 焦点行（原型 `.trendFocus`）：圆点 + 完整日期 + 分值在左，「聊天活跃度」在右。 */
@Composable
private fun TrendFocusRow(focused: TrendPoint) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = KnowledgeSpec.TREND_FOCUS_MIN_HEIGHT)
            .padding(top = KnowledgeSpec.TREND_FOCUS_TOP)
            .testTag(KnowledgeTags.TREND_FOCUS),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TREND_FOCUS_DOT_GAP)) {
            Box(
                modifier = Modifier
                    .size(KnowledgeSpec.TREND_FOCUS_DOT_SIZE)
                    .clip(RoundedCornerShape(50))
                    .background(KnowledgeSpec.TREND_FOCUS_DOT)
            )
            Text(focused.date, style = KnowledgeText.TrendFocus, color = KnowledgeSpec.TREND_FOCUS_LABEL)
            Text("${focused.score}", style = KnowledgeSpec.TREND_FOCUS_VALUE, color = KnowledgeSpec.TREND_FOCUS_INK)
        }
        Text("聊天活跃度", style = KnowledgeSpec.TREND_FOCUS_RIGHT_STYLE, color = KnowledgeSpec.TREND_FOCUS_RIGHT)
    }
}
