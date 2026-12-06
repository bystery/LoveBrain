package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonSummary

@Composable
internal fun MagazineGrid(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val person = ResolveContext.person(state.knowledge, state.personId)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GridCard(
                title = stringResource(R.string.home7_card_inspiration),
                tag = HomeTags.CARD_INSPIRATION,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.INSPIRATION)) }
            ) {
                InspirationCardContent(state)
            }
            GridCard(
                title = stringResource(R.string.home7_card_recent),
                tag = HomeTags.CARD_RECENT,
                modifier = Modifier.weight(1f),
                artPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
                onClick = {
                    if (person != null) onIntent(HomeIntent.SelectPerson(person.id))
                    else onIntent(HomeIntent.Open(HomePage.RECENT_PEOPLE))
                }
            ) {
                RecentPersonCardContent(person)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GridCard(
                title = stringResource(R.string.home7_card_week),
                tag = HomeTags.CARD_WEEK,
                modifier = Modifier.weight(1f),
                artPath = themeArtPath(state.themeId, ThemeArtSlot.MOTIF),
                onClick = { onIntent(HomeIntent.Open(HomePage.WEEK)) }
            ) {
                WeekCardContent(state)
            }
            GridCard(
                title = stringResource(R.string.home7_card_usage),
                tag = HomeTags.CARD_USAGE,
                modifier = Modifier.weight(1f),
                artPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS),
                onClick = { onIntent(HomeIntent.Open(HomePage.USAGE)) }
            ) {
                UsageCardContent(state)
            }
        }
    }
}

/** 宫格卡壳：卡头（图标位 + 标题 + chevron）+ 正文槽；整卡可点。 */
@Composable
private fun GridCard(
    title: String,
    tag: String,
    modifier: Modifier = Modifier,
    artPath: String? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    PressScaleBoxScope(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .testTag(tag)
            .heightIn(min = 140.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(22.dp))
            .semantics { contentDescription = title }
    ) {
        artPath?.let {
            AssetImage(
                assetPath = it,
                modifier = Modifier.align(Alignment.BottomEnd).size(66.dp).alpha(0.20f),
                contentScale = ContentScale.Fit
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.accent.copy(alpha = 0.35f))
                )
                Spacer(Modifier.width(6.dp))
                Text(title, style = HomeText.CardTitle, color = palette.dark, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text("›", style = HomeText.Body, color = palette.textSecondary)
            }
            Spacer(Modifier.height(7.dp))
            Box(modifier = Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun InspirationCardContent(state: HomeUiState) {
    val quote = state.inspiration.items.firstOrNull { it.id == state.inspiration.currentId }?.quote.orEmpty()
    Box(modifier = Modifier.height(96.dp)) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.COFFEE),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(60.dp)
        )
        if (quote.isNotBlank()) {
            Text(
                text = quote,
                style = HomeText.Body.copy(lineHeight = 18.sp),
                color = paletteDark(),
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
    }
}

@Composable
private fun paletteDark(): Color = LoveBrainTheme.colors.dark

@Composable
private fun RecentPersonCardContent(person: PersonSummary?) {
    val palette = LoveBrainTheme.colors
    if (person == null) {
        Column(modifier = Modifier.padding(top = 14.dp)) {
            Text(stringResource(R.string.home7_recent_empty), style = HomeText.Body, color = palette.textSecondary)
            Text(stringResource(R.string.home7_recent_empty_action), style = HomeText.Caption, color = palette.textHint)
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HomePersonAvatar(
            person = person,
            modifier = Modifier
                .size(53.dp, 74.dp)
                .clip(RoundedCornerShape(24.dp))
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(person.name, style = HomeText.Body.copy(fontWeight = FontWeight.SemiBold), color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val bioPreview = person.bio.split(" · ").filter { it.isNotBlank() }.take(2).joinToString(" · ")
            if (bioPreview.isNotBlank()) {
                Text(bioPreview, style = HomeText.Tiny, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                mbtiArtPath(person.mbti)?.let {
                    AssetImage(assetPath = it, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(22)))
                }
                person.phase.wireValue.let {
                    Text(
                        text = it,
                        style = HomeText.Tiny,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.soft)
                            .padding(horizontal = 5.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    Column {
        Text(stringResource(R.string.home7_week_motto), style = HomeText.Caption, color = palette.textSecondary)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WeekStat(value = state.weekly.replyCount, label = stringResource(R.string.home7_stat_replies), modifier = Modifier.weight(1f))
            Box(modifier = Modifier.width(1.dp).height(30.dp).background(palette.accent.copy(alpha = 0.24f)))
            WeekStat(value = state.weekly.profileUpdateCount, label = stringResource(R.string.home7_stat_updates), modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        WeekSparkline(
            values = state.weekly.dailyPoints.map { it.replyCount },
            modifier = Modifier.fillMaxWidth().height(36.dp)
        )
    }
}

@Composable
private fun WeekStat(value: Int, label: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = HomeText.StatNumber, color = palette.dark)
        Text(label, style = HomeText.Tiny, color = palette.textSecondary)
    }
}

/** 7 日回复折线；全 0 时画一条贴底平线，不假装有值。 */
@Composable
private fun WeekSparkline(values: List<Int>, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = modifier) {
        if (values.isEmpty()) return@Canvas
        val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
        val stepX = if (values.size == 1) 0f else size.width / (values.size - 1)
        val points = values.mapIndexed { index, value ->
            Offset(index * stepX, size.height - (value.toFloat() / max) * (size.height - 4f) - 2f)
        }
        val area = Path().apply {
            moveTo(points.first().x, size.height)
            points.forEach { lineTo(it.x, it.y) }
            lineTo(points.last().x, size.height)
            close()
        }
        drawPath(area, palette.accent.copy(alpha = 0.13f))
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(line, palette.accent, style = Stroke(width = 2f, cap = StrokeCap.Round))
    }
}

@Composable
private fun UsageCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    val micros = state.usage.measuredAmountMicros
    val amount = if (micros == null) stringResource(R.string.cost_unknown) else "¥%.2f".format(micros / 1_000_000.0)
    val total = state.usage.replyCount + state.usage.memoryCount
    val replyFraction = if (total == 0) 0f else state.usage.replyCount.toFloat() / total
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.size(78.dp), contentAlignment = Alignment.Center) {
            UsageRing(replyFraction = replyFraction, modifier = Modifier.fillMaxSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // 未计费时显示「—」；绝不能把 null 画成 ¥0.00
                Text(amount, style = HomeText.Caption, color = palette.dark)
                Text(stringResource(R.string.home7_usage_total), style = HomeText.Tiny, color = palette.textSecondary)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            UsageLegend(color = palette.accent, label = stringResource(R.string.home7_stat_replies), value = state.usage.replyCount)
            UsageLegend(color = palette.wall, label = stringResource(R.string.home7_usage_memory), value = state.usage.memoryCount)
        }
    }
}

@Composable
private fun UsageLegend(color: Color, label: String, value: Int) {
    val palette = LoveBrainTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, style = HomeText.Tiny, color = palette.textSecondary, modifier = Modifier.weight(1f))
        Text(value.toString(), style = HomeText.Caption, color = palette.dark)
    }
}

/** 用量圆环：底环 + 回复占比段 + 余下的记忆段，起于 12 点方向。 */
@Composable
private fun UsageRing(replyFraction: Float, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = modifier) {
        val stroke = 11.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(palette.soft, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
        if (replyFraction > 0f) {
            drawArc(palette.accent, -90f, 360f * replyFraction, false, topLeft, arcSize, style = Stroke(stroke))
        }
        if (replyFraction < 1f) {
            drawArc(palette.wall, -90f + 360f * replyFraction, 360f * (1f - replyFraction), false, topLeft, arcSize, style = Stroke(stroke))
        }
    }
}
