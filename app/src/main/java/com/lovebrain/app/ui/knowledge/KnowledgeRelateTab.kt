package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.RecentStatus

/**
 * Tab「相处」（原型 `relatePanel`）：互动趋势合并卡 → 最近状态卡。
 * 两张卡的「编辑」分别打开「近期观察」与「最近状态」的内容编辑器。
 */
@Composable
fun RelateTab(detail: PersonDetail, edits: DetailEditCallbacks) {
    TrendCard(detail, edits)
    DetailCard {
        CardHeader(title = "最近状态", icon = LbIcons.Life, onEdit = edits.onEditRecent)
        val recent = detail.recent
        if (recent == null) {
            EmptyBlock("暂无近期状态。", LbIcons.Trend, "添加状态", edits.onEditRecent)
        } else {
            StateBody(recent)
        }
    }
}

/**
 * 趋势合并卡（原型 `.card.trendCombined`）：原型是 标题行 → 洞察标题 → 图 → 编辑行 → 近期观察摘要。
 * 视口在这里建一次，标题行的翻页钮与图表读写的是同一个 [TrendViewport]。
 */
@Composable
private fun TrendCard(detail: PersonDetail, edits: DetailEditCallbacks) {
    val palette = LoveBrainTheme.colors
    val insight = detail.insight
    val viewport = rememberTrendViewport(initialSelected = detail.trend.lastIndex)
    DetailCard {
        TrendHeadingRow(trend = detail.trend, viewport = viewport)
        Text(
            text = insight?.title ?: "等待更多互动",
            style = KnowledgeText.TrendInsightTitle,
            color = palette.dark,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = KnowledgeSpec.TREND_INSIGHT_TITLE_TOP, bottom = KnowledgeSpec.TREND_INSIGHT_TITLE_BOTTOM)
        )
        TrendChart(trend = detail.trend, viewport = viewport)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.TREND_INTRO_TOP),
            horizontalArrangement = Arrangement.End
        ) {
            PressScaleBox(onClick = edits.onEditInsight, role = Role.Button) {
                Text("编辑", style = KnowledgeText.InlineMore, color = palette.dark)
            }
        }
        if (insight == null) {
            Text("暂无近期观察。", style = KnowledgeText.Body, color = palette.dark)
        } else {
            ExpandableText(text = insight.description, limit = 44)
        }
    }
}

/** 最近状态正文：摘要标题 → 带图标的高亮芯片流 → 展开正文。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StateBody(recent: RecentStatus) {
    val palette = LoveBrainTheme.colors
    Text(
        text = recent.title,
        style = KnowledgeText.StateSummary,
        color = palette.dark,
        modifier = Modifier.padding(bottom = KnowledgeSpec.STATE_SUMMARY_BOTTOM)
    )
    if (recent.highlights.isNotEmpty()) {
        FlowRow(
            modifier = Modifier.padding(top = KnowledgeSpec.STATE_CHIPS_TOP),
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.STATE_CHIP_GAP),
            verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.STATE_CHIP_GAP)
        ) {
            recent.highlights.forEachIndexed { index, highlight ->
                StateChip(text = highlight, icon = STATE_ICONS[index % STATE_ICONS.size])
            }
        }
    }
    ExpandableText(text = recent.description, limit = 40)
}

/** 状态芯片（原型 `.statechip`）：柔色底 + 细描边，12dp 图标按 日历 / 时钟 / 聊天 / 叶子 轮换。 */
@Composable
private fun StateChip(text: String, icon: ImageVector) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.STATE_CHIP_RADIUS)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .padding(horizontal = KnowledgeSpec.STATE_CHIP_PADDING_H, vertical = KnowledgeSpec.STATE_CHIP_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.STATE_CHIP_ICON_GAP)
    ) {
        KnowledgeIcon(imageVector = icon, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.STATE_CHIP_ICON))
        Text(text, style = KnowledgeText.StateChip, color = palette.dark)
    }
}

/** 原型 `dicon(['calendar','clock','chat','leaf'][i % 4])`：芯片图标按顺序轮换。 */
private val STATE_ICONS = listOf(LbIcons.Calendar, LbIcons.Clock, LbIcons.Chat, LbIcons.Leaf)
