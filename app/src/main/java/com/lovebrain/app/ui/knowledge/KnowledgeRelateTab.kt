package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.RadarScores
import com.lovebrain.app.model.RecentStatus

/**
 * Tab「相处」：顶部互动能量环 + 五维雷达/分数 → 互动趋势合并卡 → 最近状态卡。
 */
@Composable
fun RelateTab(detail: PersonDetail, tone: PersonPalette, edits: DetailEditCallbacks) {
    RelateOverviewCard(detail = detail, tone = tone)
    TrendCard(detail = detail, edits = edits)
    DetailCard {
        CardHeader(title = "最近状态", icon = LbIcons.Life, onEdit = edits.onEditRecent)
        val recent = detail.recent
        if (recent == null) {
            EmptyBlock("暂无近期状态。", LbIcons.Life, "添加状态", edits.onEditRecent)
        } else {
            StateBody(recent)
        }
    }
}

/**
 * 相处顶部概览卡：左侧互动能量环 + 图例，右侧五维雷达图 + 五维分数明细。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelateOverviewCard(detail: PersonDetail, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    val ratio = detail.ratio
    val scores = detail.summary.scores

    DetailCard {
        CardHeader(title = "关系概览", icon = LbIcons.Heart)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EnergyRing(
                    ratio = ratio,
                    tone = tone,
                    side = 86.dp,
                    onDark = false
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RingLegendItem(
                        color = palette.accent,
                        label = if (ratio != null) "我 $ratio%" else "我 —"
                    )
                    RingLegendItem(
                        color = tone.ink,
                        label = if (ratio != null) "对方 ${100 - ratio}%" else "对方 —"
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RadarChart(
                    scores = scores,
                    tint = tone.tone,
                    frame = RadarFrame.HERO,
                    side = 128.dp,
                    onDark = false
                )
                if (scores != null) {
                    ScoreChips(scores = scores, tone = tone)
                } else {
                    Text(
                        text = "积累对话后生成五维评分",
                        style = KnowledgeText.CardNote,
                        color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun RingLegendItem(color: Color, label: String) {
    val palette = LoveBrainTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = KnowledgeText.CardNote,
            color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScoreChips(scores: RadarScores, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(8.dp)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        RADAR_DIMS.zip(scores.toOrderedList()).forEach { (dim, value) ->
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(KnowledgeSpec.tile(palette))
                    .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = dim,
                    fontSize = 10.sp,
                    color = KnowledgeInk.ink(palette, KnowledgeInk.SUB)
                )
                Text(
                    text = "$value",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = LoveBrainType.Body13.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                    color = tone.ink
                )
            }
        }
    }
}

/**
 * 趋势合并卡：标题行 → 洞察标题 → 图 → 编辑行 → 近期观察摘要。
 */
@Composable
private fun TrendCard(detail: PersonDetail, edits: DetailEditCallbacks) {
    val palette = LoveBrainTheme.colors
    val insight = detail.insight
    val calibratedTrend = detail.trend
    val viewport = rememberTrendViewport(
        initialSelected = calibratedTrend.lastIndex,
        personKey = detail.summary.id.value
    )
    DetailCard {
        TrendHeadingRow(trend = calibratedTrend, viewport = viewport)
        Text(
            text = insight?.title ?: "等待更多互动",
            style = KnowledgeText.TrendInsightTitle,
            color = palette.dark,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = KnowledgeSpec.TREND_INSIGHT_TITLE_TOP, bottom = KnowledgeSpec.TREND_INSIGHT_TITLE_BOTTOM)
        )
        TrendChart(trend = calibratedTrend, viewport = viewport)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.TREND_INTRO_TOP),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "近期观察",
                style = KnowledgeText.CardTitle,
                color = palette.dark
            )
            PressScaleBox(
                onClick = edits.onEditInsight,
                role = Role.Button,
                modifier = Modifier.heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp).padding(horizontal = 6.dp)
            ) {
                Text("编辑", style = KnowledgeText.CardNote, color = palette.accent)
            }
        }
        if (insight == null) {
            EmptyBlock("暂无近期观察。", KnowledgeIcons.Spark, "添加观察", edits.onEditInsight)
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
            modifier = Modifier.padding(top = KnowledgeSpec.STATE_CHIPS_TOP, bottom = 6.dp),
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

/** 状态芯片：柔色底 + 细描边，12dp 图标按 日历 / 时钟 / 聊天 / 叶子 轮换。 */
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

/** 状态芯片图标按 日历 / 时钟 / 聊天 / 叶子 顺序轮换。 */
private val STATE_ICONS = listOf(LbIcons.Calendar, LbIcons.Clock, LbIcons.Chat, LbIcons.Leaf)
