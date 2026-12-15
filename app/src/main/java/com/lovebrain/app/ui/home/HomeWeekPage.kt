package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.ActivityKind
import com.lovebrain.app.model.ActivityRecord
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.WeekTab
import com.lovebrain.app.model.WeeklyDayPoint
import com.lovebrain.app.model.WeeklySummary
import com.lovebrain.app.ui.home.HomeSpec as Spec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
            onSelect = { onIntent(HomeIntent.SelectWeekTab(it)) },
            modifier = Modifier.padding(bottom = Spec.SEG_BUTTON_BOTTOM)
        )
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
    HeroPanel(
        eyebrow = stringResource(R.string.home7_week_hero_eyebrow),
        title = stringResource(R.string.home7_week_hero_title),
        body = dayRangeBody(summary.dailyPoints, R.string.home7_week_hero_range),
        artPath = themeArtPath(themeId, ThemeArtSlot.CHESS),
        modifier = Modifier.padding(bottom = Spec.HERO_BOTTOM)
    )
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spec.METRIC_GRID_GAP)) {
        MetricCard(
            eyebrow = stringResource(R.string.home7_week_replies_en),
            value = summary.replyCount,
            label = stringResource(R.string.home7_stat_replies),
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        MetricCard(
            eyebrow = stringResource(R.string.home7_week_memory_en),
            value = summary.profileUpdateCount,
            // profileUpdateCount 数的是 UsageKind.MEMORY；用与用量页同一句「记忆更新」，不再叫「画像更新」
            label = stringResource(R.string.home7_usage_kind_memory),
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
    SectionTitle(title = stringResource(R.string.home7_week_rhythm))
    RhythmCard(points = summary.dailyPoints)
}

/** 统计格：眉标 + 27sp 数字 + 标签。 */
@Composable
private fun MetricCard(eyebrow: String, value: Int, label: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .padding(Spec.METRIC_PADDING),
        verticalArrangement = Arrangement.spacedBy(Spec.METRIC_GAP)
    ) {
        Text(eyebrow, style = HomeText.Eyebrow, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value.toString(), style = HomeText.MetricNumber, color = Spec.stateText(palette), maxLines = 1)
        Text(label, style = Spec.METRIC_LABEL, color = Spec.subText(palette), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RhythmCard(points: List<WeeklyDayPoint>) {
    val palette = LoveBrainTheme.colors
    SubCard {
        Text(stringResource(R.string.home7_week_chart_title), style = HomeText.CardTitle, color = Spec.stateText(palette))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.home7_week_chart_sub), style = HomeText.Small, color = Spec.subText(palette))
        if (points.isEmpty()) {
            Text(
                text = stringResource(R.string.home7_week_empty),
                style = HomeText.Small,
                color = Spec.subText(palette),
                modifier = Modifier.padding(top = 8.dp)
            )
        } else {
            val values = points.map { it.replyCount }
            val chartMax = values.maxOrNull() ?: 0
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                WeekChartTicks(max = chartMax, modifier = Modifier.height(132.dp))
                WeekLineChart(values = values, max = chartMax, modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Spacer(Modifier.width(Spec.TIMELINE_TRACK + 5.dp))
                points.forEach { point ->
                    Text(
                        text = point.label,
                        style = HomeText.Tiny,
                        color = Spec.subText(palette),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * 纵轴刻度：与折线的四条水平网格线同高，自上而下 max → 0。
 * 数值按整数分档，由调用方传入与折线同一个 max，避免图和刻度各算一套。
 */
@Composable
private fun WeekChartTicks(max: Int, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier.testTag(HomeTags.WEEK_CHART_TICKS).padding(end = 5.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.End
    ) {
        repeat(4) { i ->
            Text((max - max * i / 3).toString(), style = HomeText.Tiny, color = Spec.subText(palette))
        }
    }
}

/**
 * 过去 7 天回复折线：x 均分，y 以 [max] 归一，四条水平虚线做网格。
 * 全 0 时不编造高度——所有点落在贴底基线，空态就该长得像空态。
 */
@Composable
private fun WeekLineChart(values: List<Int>, max: Int, modifier: Modifier = Modifier) {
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
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f)

        repeat(4) { i ->
            val y = top + (bottom - top) * i / 3f
            drawLine(
                color = palette.line.copy(alpha = 0.5f),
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
        // 33% 的面积填充
        drawPath(area, color = palette.accent.copy(alpha = 0.33f))
        drawPath(line, color = palette.action, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

        points.forEach { point ->
            drawCircle(color = Spec.ON_ACTION, radius = 3.dp.toPx(), center = point)
            drawCircle(color = palette.action, radius = 3.dp.toPx(), center = point, style = Stroke(width = 1.dp.toPx()))
        }
    }
}

@Composable
private fun WeekMemoriesTab(activities: List<ActivityRecord>, dayPoints: List<WeeklyDayPoint>, themeId: ThemeId) {
    HeroPanel(
        eyebrow = stringResource(R.string.home7_week_mem_hero_eyebrow),
        title = stringResource(R.string.home7_week_mem_hero_title),
        body = dayRangeBody(dayPoints, R.string.home7_week_mem_hero_range),
        artPath = themeArtPath(themeId, ThemeArtSlot.FLOWERS),
        modifier = Modifier.padding(bottom = Spec.HERO_BOTTOM)
    )
    SubCard {
        if (activities.isEmpty()) {
            Text(stringResource(R.string.home7_week_empty), style = HomeText.Body, color = Spec.subText(LoveBrainTheme.colors))
        } else {
            // 按数据层给定顺序渲染，不在 UI 侧排序或过滤
            ActivityTimeline(activities = activities)
        }
    }
}

/**
 * 时间轴：左列 16dp 轨道里画 1dp 竖线与 7dp 圆点（同心于 x=3.5dp），右列是标题与类型。
 * 位置全由布局决定，不用负偏移把圆点「顶」回轴上。
 */
@Composable
private fun ActivityTimeline(activities: List<ActivityRecord>) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spec.TIMELINE_LEFT, end = Spec.TIMELINE_RIGHT, top = Spec.TIMELINE_TOP)
    ) {
        activities.forEachIndexed { index, activity ->
            ActivityEvent(
                title = activity.personName + " " + MIDDLE_DOT + " " + activity.title,
                date = formatActivityDate(activity.createdAtMillis),
                subtitle = stringResource(activityKindLabel(activity.kind)),
                // 末条不留底距，由面板内边距收口
                modifier = Modifier.padding(bottom = if (index < activities.lastIndex) Spec.TIMELINE_EVENT_BOTTOM else 0.dp)
            )
        }
    }
}

/** 时间轴一节：左侧圆点 + 右侧标题与类型小字。 */
@Composable
private fun ActivityEvent(title: String, date: String, subtitle: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    // 高度取内容最小固有高度，轨道列才能跟着文本一起撑满这一节
    Row(modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .width(Spec.TIMELINE_TRACK)
                .fillMaxHeight()
                .drawBehind {
                    val x = size.width / 2f
                    drawLine(palette.line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(Spec.TIMELINE_DOT)
                    .clip(CircleShape)
                    .background(palette.action)
            )
        }
        Column(modifier = Modifier.weight(1f).padding(start = Spec.TIMELINE_PADDING_LEFT)) {
            Text(title, style = HomeText.Body.copy(fontWeight = FontWeight.Medium), color = Spec.stateText(palette))
            Text(
                date,
                style = HomeText.Tiny,
                color = palette.accent,
                modifier = Modifier.padding(top = 3.dp).testTag(HomeTags.WEEK_TIMELINE_DATE)
            )
            Text(subtitle, style = HomeText.Tiny, color = Spec.subText(palette), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

// U+00B7 是标点而非文案，资源表没有它的 key；写码位转义，与 home7_usage_entry_meta 里的间隔点同一码位
private const val MIDDLE_DOT = "\u00B7"

// 时间线只标日期（与用量明细同为 MM.dd）； SimpleDateFormat 非线程安全，每次格式化各建各的
private fun formatActivityDate(createdAtMillis: Long): String =
    SimpleDateFormat("MM.dd", Locale.getDefault()).format(Date(createdAtMillis))

private fun activityKindLabel(kind: ActivityKind): Int = when (kind) {
    ActivityKind.MEMORY -> R.string.home7_usage_kind_memory
    ActivityKind.SUPPLEMENT -> R.string.home7_usage_kind_supplement
    ActivityKind.PROFILE_UPDATE -> R.string.home7_stat_updates
}
