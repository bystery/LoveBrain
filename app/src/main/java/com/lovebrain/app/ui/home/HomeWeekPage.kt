package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.ActivityKind
import com.lovebrain.app.model.ActivityRecord
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.WeekTab
import com.lovebrain.app.model.WeeklyDayPoint
import com.lovebrain.app.model.WeeklySummary

/** 本周回顾：两个 Tab 与全部数据都在 [HomeUiState]，本页只渲染并转发意图。 */
@Composable
fun HomeWeekPage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val weekly = state.weekly
    HomeSubPage(
        title = stringResource(R.string.home7_page_week),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_week_en)
    ) {
        HomeSegmentTabs(
            options = WeekTab.entries,
            selected = state.weekTab,
            label = { tab ->
                stringResource(
                    when (tab) {
                        WeekTab.SUMMARY -> R.string.home7_week_tab_summary
                        WeekTab.MEMORIES -> R.string.home7_week_tab_memories
                    }
                )
            },
            onSelect = { onIntent(HomeIntent.SelectWeekTab(it)) }
        )
        Spacer(Modifier.height(Spacing.md))
        when (state.weekTab) {
            WeekTab.SUMMARY -> WeekSummaryTab(summary = weekly, themeId = state.themeId)
            WeekTab.MEMORIES -> WeekMemoriesTab(
                activities = weekly.recentActivities,
                dayPoints = weekly.dailyPoints,
                themeId = state.themeId
            )
        }
    }
}

/** 起止日取首末点的 dayKey（已是 yyyy-MM-dd，原样显示）；没有点时给空串，不塞一段缺参数的格式化文案。 */
@Composable
private fun dayRangeBody(points: List<WeeklyDayPoint>, formatRes: Int): String {
    val start = points.firstOrNull()?.dayKey
    val end = points.lastOrNull()?.dayKey
    return if (start == null || end == null) "" else stringResource(formatRes, start, end)
}

@Composable
private fun WeekSummaryTab(summary: WeeklySummary, themeId: ThemeId) {
    val palette = LoveBrainTheme.colors
    val points = summary.dailyPoints
    HeroPanel(
        eyebrow = stringResource(R.string.home7_week_hero_eyebrow),
        title = stringResource(R.string.home7_week_hero_title),
        body = dayRangeBody(points, R.string.home7_week_hero_range),
        artPath = themeArtPath(themeId, ThemeArtSlot.CHESS)
    )
    Spacer(Modifier.height(Spacing.md))
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        StatCard(
            eyebrow = stringResource(R.string.home7_week_replies_en),
            value = summary.replyCount,
            label = stringResource(R.string.home7_stat_replies),
            modifier = Modifier.weight(1f)
        )
        StatCard(
            eyebrow = stringResource(R.string.home7_week_memory_en),
            value = summary.profileUpdateCount,
            label = stringResource(R.string.home7_stat_updates),
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(Modifier.height(Spacing.md))
    SectionTitle(title = stringResource(R.string.home7_week_rhythm))
    Spacer(Modifier.height(Spacing.xs))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .padding(13.dp)
    ) {
        Text(stringResource(R.string.home7_week_chart_title), style = HomeText.CardTitle, color = palette.dark)
        Spacer(Modifier.height(Spacing.xs))
        Text(stringResource(R.string.home7_week_chart_sub), style = HomeText.Tiny, color = palette.textSecondary)
        Spacer(Modifier.height(Spacing.sm))
        if (points.isEmpty()) {
            Text(stringResource(R.string.home7_week_empty), style = HomeText.Small, color = palette.textSecondary)
        } else {
            WeekLineChart(values = points.map { it.replyCount }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(Spacing.xs))
            Row(modifier = Modifier.fillMaxWidth()) {
                points.forEach { point ->
                    Text(
                        text = point.label,
                        style = HomeText.Tiny,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCard(eyebrow: String, value: Int, label: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .padding(13.dp)
    ) {
        Text(eyebrow, style = HomeText.Eyebrow, color = palette.accent)
        Spacer(Modifier.height(Spacing.xs))
        Text(value.toString(), style = HomeText.StatNumber, color = palette.dark)
        Spacer(Modifier.height(Spacing.xs))
        Text(label, style = HomeText.Small, color = palette.textSecondary)
    }
}

/**
 * 过去 7 天回复折线：x 均分，y 以最大值归一，四条水平虚线做网格。
 * 全 0 时不编造高度——所有点落在贴底基线，空态就该长得像空态。
 */
@Composable
private fun WeekLineChart(values: List<Int>, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = modifier.height(132.dp)) {
        // 上下各留 3dp，描边圆点不被画布边缘切掉
        val inset = 3.dp.toPx()
        val left = inset
        val right = size.width - inset
        val top = inset
        val bottom = size.height - inset
        // 单点时居中，避免除零
        val stepX = if (values.size > 1) (right - left) / (values.size - 1) else 0f
        val startX = if (values.size > 1) left else size.width / 2f
        val max = values.maxOrNull() ?: 0
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)

        repeat(4) { i ->
            val y = top + (bottom - top) * i / 3f
            drawLine(
                color = palette.line,
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dash
            )
        }

        val points = values.mapIndexed { index, value ->
            val ratio = if (max == 0) 0f else value.toFloat() / max
            Offset(x = startX + stepX * index, y = bottom - (bottom - top) * ratio)
        }
        val line = Path()
        line.moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) line.lineTo(points[i].x, points[i].y)
        // 面积 = 折线沿基线闭合；折线单独再描一次，闭合边才不会被染色
        val area = Path()
        area.moveTo(points[0].x, bottom)
        for (point in points) area.lineTo(point.x, point.y)
        area.lineTo(points.last().x, bottom)
        area.close()
        drawPath(area, color = palette.accent.copy(alpha = 0.3f))
        drawPath(line, color = palette.accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

        points.forEach { point ->
            drawCircle(color = Color.White, radius = 3.dp.toPx(), center = point)
            drawCircle(color = palette.accent, radius = 3.dp.toPx(), center = point, style = Stroke(width = 1.dp.toPx()))
        }
    }
}

@Composable
private fun WeekMemoriesTab(activities: List<ActivityRecord>, dayPoints: List<WeeklyDayPoint>, themeId: ThemeId) {
    HeroPanel(
        eyebrow = stringResource(R.string.home7_week_mem_hero_eyebrow),
        title = stringResource(R.string.home7_week_mem_hero_title),
        body = dayRangeBody(dayPoints, R.string.home7_week_mem_hero_range),
        artPath = themeArtPath(themeId, ThemeArtSlot.FLOWERS)
    )
    Spacer(Modifier.height(Spacing.md))
    if (activities.isEmpty()) {
        EmptyCard(stringResource(R.string.home7_week_empty))
        return
    }
    // 按数据层给定顺序渲染，不在 UI 侧排序或过滤
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        activities.forEach { activity ->
            ActivityRow(
                title = activity.personName + " " + MIDDLE_DOT + " " + activity.title,
                subtitle = stringResource(activityKindLabel(activity.kind))
            )
        }
    }
}

// U+00B7 是标点而非文案，资源表没有它的 key；写码位转义，与 home7_usage_entry_meta 里的间隔点同一码位
private const val MIDDLE_DOT = "\u00B7"

private fun activityKindLabel(kind: ActivityKind): Int = when (kind) {
    ActivityKind.MEMORY -> R.string.home7_stat_updates
    ActivityKind.SUPPLEMENT -> R.string.home7_usage_kind_supplement
    ActivityKind.PROFILE_UPDATE -> R.string.home7_stat_updates
}

/** 时间轴一行：左侧 1dp 竖线 + 7dp 圆点，右侧标题与类型小字。 */
@Composable
private fun ActivityRow(title: String, subtitle: String) {
    val palette = LoveBrainTheme.colors
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier
                .width(16.dp)
                .fillMaxHeight()
        ) {
            // 1dp 竖线左偏 3dp：中心落在 3.5dp，与 7dp 圆点（贴轨道左缘，中心 3.5dp）重合
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 3.dp)
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(palette.line)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 4.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = HomeText.CardTitle, color = palette.dark)
            Text(subtitle, style = HomeText.Small, color = palette.textSecondary)
        }
    }
}

@Composable
private fun EmptyCard(text: String) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .padding(13.dp)
    ) {
        Text(text, style = HomeText.Body, color = palette.textSecondary)
    }
}
