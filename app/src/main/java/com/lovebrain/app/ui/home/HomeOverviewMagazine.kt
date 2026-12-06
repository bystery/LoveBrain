package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainElevation
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.home.HomeSpec as Spec
/** 2×2 杂志宫格（原型 `.maggrid`）：灵感 / 最近人物 / 本周回顾 / 累计使用。 */
@Composable
internal fun MagazineGrid(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val person = ResolveContext.person(state.knowledge, state.personId)
    // 同一行两张卡等高：行高取两张卡里较高者，矮的那张由 GridCard 的 fillMaxHeight 铺满，底沿才对得齐
    Column(modifier = Modifier.padding(top = Spec.GRID_TOP), verticalArrangement = Arrangement.spacedBy(Spec.GRID_GAP)) {
        Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spec.GRID_GAP)) {
            GridCard(
                title = stringResource(R.string.home7_card_inspiration),
                tag = HomeTags.CARD_INSPIRATION,
                icon = LbIcons.Leaf,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.INSPIRATION)) }
            ) {
                InspirationCardContent(state)
            }
            GridCard(
                title = stringResource(R.string.home7_card_recent),
                tag = HomeTags.CARD_RECENT,
                icon = LbIcons.Person,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (person != null) onIntent(HomeIntent.SelectPerson(person.id))
                    else onIntent(HomeIntent.Open(HomePage.RECENT_PEOPLE))
                }
            ) {
                RecentPersonCardContent(person)
            }
        }
        Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spec.GRID_GAP)) {
            GridCard(
                title = stringResource(R.string.home7_card_week),
                tag = HomeTags.CARD_WEEK,
                icon = LbIcons.Chart,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.WEEK)) }
            ) {
                WeekCardContent(state)
            }
            GridCard(
                title = stringResource(R.string.home7_card_usage),
                tag = HomeTags.CARD_USAGE,
                icon = LbIcons.Notebook,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.USAGE)) }
            ) {
                UsageCardContent(state)
            }
        }
    }
}

/**
 * 宫格卡壳（原型 `.feature.glass`）：22dp 圆角玻璃渐变底 + `card 89% + line` 细边 + 内高光与微投影（08-C），
 * 卡头为「线框图标 + 标题 + 右上角轻箭头」；整卡可点。
 */
@Composable
private fun GridCard(
    title: String,
    tag: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_RADIUS)
    PressScaleBoxScope(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .testTag(tag)
            .fillMaxHeight()
            .heightIn(min = Spec.CARD_MIN_HEIGHT)
            .shadow(LoveBrainElevation.Card, shape, clip = false, ambientColor = palette.dark.copy(alpha = 0.08f), spotColor = palette.dark.copy(alpha = 0.08f))
            .clip(shape)
            .background(Spec.glassFill(palette))
            .border(1.dp, Spec.cardBorder(palette), shape)
            // Why 高光画在内容之下、边框之内：原型 `inset 0 1px 1px #fff9` 只提亮上沿
            .drawBehind {
                drawLine(
                    color = LoveBrainGlass.InnerHighlight.copy(alpha = 0.60f),
                    start = Offset(Spec.CARD_RADIUS.toPx(), 1.dp.toPx()),
                    end = Offset(size.width - Spec.CARD_RADIUS.toPx(), 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .semantics { contentDescription = title }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spec.CARD_PADDING)
        ) {
            Row(modifier = Modifier.height(Spec.CARD_HEAD_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                HomeIcon(icon, tint = palette.accent, modifier = Modifier.size(Spec.CARD_HEAD_ICON))
                Spacer(Modifier.width(Spec.CARD_HEAD_GAP))
                Text(title, style = HomeText.CardTitle, color = palette.dark, maxLines = 1)
                Spacer(Modifier.weight(1f))
                HomeIcon(
                    LbIcons.ChevronRight,
                    tint = palette.accent.copy(alpha = Spec.CARD_HEAD_ARROW_ALPHA),
                    modifier = Modifier.size(Spec.CARD_HEAD_ARROW)
                )
            }
            Spacer(Modifier.height(Spec.CARD_HEAD_BOTTOM))
            Box(modifier = Modifier.fillMaxWidth()) { content() }
        }
    }
}

// ───────────────────────── 今日灵感 ─────────────────────────

/**
 * 灵感卡（原型 `.quoteCard`，`lb-r2` 定稿）：引语在上、占满卡宽，
 * 底部 60dp 咖啡饰图以 `50% 58%` 为中心的径向蒙版羽化（`#000 29% → #000b 57% → transparent 79%`）。
 */
@Composable
private fun InspirationCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    val quote = state.inspiration.items.firstOrNull { it.id == state.inspiration.currentId }?.quote.orEmpty()
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = quote.ifBlank { stringResource(R.string.home7_inspiration_empty) },
            style = LoveBrainType.Body13.copy(lineHeight = Spec.QUOTE_LINE_HEIGHT),
            color = if (quote.isBlank()) Spec.subText(palette) else palette.dark,
            modifier = Modifier.heightIn(min = Spec.QUOTE_TEXT_MIN_HEIGHT)
        )
        Spacer(Modifier.height(Spec.QUOTE_ART_GAP))
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.COFFEE),
            modifier = Modifier
                .fillMaxWidth()
                .height(Spec.QUOTE_ART_HEIGHT)
                .feather {
                    Brush.radialGradient(
                        0.29f to Color.Black,
                        0.57f to Color.Black.copy(alpha = 0.73f),
                        0.79f to Color.Transparent,
                        center = Offset(size.width * 0.50f, size.height * 0.58f),
                        radius = size.maxDimension * 0.79f
                    )
                }
        )
    }
}

// ───────────────────────── 最近人物 ─────────────────────────

@Composable
private fun RecentPersonCardContent(person: PersonSummary?) {
    val palette = LoveBrainTheme.colors
    if (person == null) {
        Column(modifier = Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.home7_recent_empty), style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold), color = palette.dark)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.home7_recent_empty_action), style = HomeText.Tiny, color = Spec.subText(palette))
        }
        return
    }
    // Why 必须包一层 Column：GridCard 的内容槽是 Box，直接发射多个子节点会让标签行叠到头像所在的 (0,0) 上
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spec.PERSON_ROW_GAP)) {
            HomePersonAvatar(
                person = person,
                modifier = Modifier
                    .size(Spec.PERSON_PHOTO_WIDTH, Spec.PERSON_PHOTO_HEIGHT)
                    .clip(RoundedCornerShape(Spec.PERSON_PHOTO_RADIUS))
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = person.name,
                    style = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = Spec.PERSON_NAME_SIZE, lineHeight = Spec.PERSON_NAME_LINE_HEIGHT, fontWeight = FontWeight(Spec.PERSON_NAME_WEIGHT)),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val bioPreview = person.bio.split(" · ").filter { it.isNotBlank() }.take(2).joinToString(" · ")
                if (bioPreview.isNotBlank()) {
                    Text(
                        text = bioPreview,
                        style = HomeText.Tiny.copy(lineHeight = 12.6.sp),
                        color = Spec.subText(palette),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = Spec.PERSON_BIO_MARGIN_VERTICAL)
                    )
                }
                MiniArts(person)
            }
        }
        Spacer(Modifier.height(Spec.PERSON_TAG_TOP))
        Row(horizontalArrangement = Arrangement.spacedBy(Spec.PERSON_TAG_GAP)) {
            PersonTag(text = person.phase.wireValue, emphasized = true)
            person.tags.take(2).forEach { tag -> PersonTag(text = tag, emphasized = false) }
        }
    }
}

/** MBTI 与星座两枚原画图鉴（原型 `.lb-mini-arts`）：32dp、22% 圆角、细金边；库内无对应图则不画。 */
@Composable
private fun MiniArts(person: PersonSummary) {
    val arts = listOfNotNull(mbtiArtPath(person.mbti), zodiacArtPath(person.zodiac))
    if (arts.isEmpty()) return
    Row(modifier = Modifier.padding(top = Spec.PERSON_MINI_TOP), horizontalArrangement = Arrangement.spacedBy(Spec.PERSON_MINI_GAP)) {
        arts.forEach { path ->
            AssetImage(
                assetPath = path,
                modifier = Modifier
                    .size(Spec.PERSON_MINI_ART)
                    .clip(RoundedCornerShape(Spec.PERSON_MINI_ART_RADIUS))
                    .border(1.dp, Spec.PERSON_MINI_ART_BORDER, RoundedCornerShape(Spec.PERSON_MINI_ART_RADIUS)),
                contentScale = ContentScale.Fit
            )
        }
    }
}

/** 关系阶段与特质标签共用的小胶囊；阶段用 accent 淡底 + 加粗，与普通标签区分。 */
@Composable
private fun PersonTag(text: String, emphasized: Boolean) {
    val palette = LoveBrainTheme.colors
    Text(
        text = text,
        style = HomeText.Tiny.copy(fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal),
        color = if (emphasized) palette.accent else palette.dark,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(Spec.PERSON_TAG_RADIUS))
            .background(if (emphasized) palette.accent.copy(alpha = 0.20f) else palette.soft)
            .padding(horizontal = Spec.PERSON_TAG_HORIZONTAL, vertical = Spec.PERSON_TAG_VERTICAL)
    )
}

// ───────────────────────── 本周回顾 ─────────────────────────

/** 本周回顾卡（原型 `.weekCard`）：一句引语 + 两列等宽统计（accent 24% 细竖线分隔）+ 底部 36dp 回复波形。 */
@Composable
private fun WeekCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    Column {
        Text(stringResource(R.string.home7_week_motto), style = HomeText.Tiny.copy(fontSize = Spec.WEEK_MOTTO_SIZE, lineHeight = 13.sp), color = Spec.cardSubText(palette))
        Spacer(Modifier.height(Spec.WEEK_NUMS_TOP))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            WeekStat(value = state.weekly.replyCount, label = stringResource(R.string.home7_stat_replies), modifier = Modifier.weight(1f))
            Box(modifier = Modifier.width(1.dp).height(30.dp).background(palette.accent.copy(alpha = Spec.WEEK_DIVIDER_ALPHA)))
            WeekStat(value = state.weekly.profileUpdateCount, label = stringResource(R.string.home7_stat_updates), modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        WeekWave(
            values = state.weekly.dailyPoints.map { it.replyCount },
            modifier = Modifier.fillMaxWidth().height(Spec.WEEK_WAVE_HEIGHT)
        )
    }
}

@Composable
private fun WeekStat(value: Int, label: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = HomeText.StatNumber.copy(fontSize = Spec.WEEK_NUM_SIZE, lineHeight = 21.sp), color = palette.dark)
        Spacer(Modifier.height(Spec.WEEK_NUM_BOTTOM))
        Text(label, style = HomeText.Tiny.copy(fontSize = Spec.WEEK_LABEL_SIZE, lineHeight = Spec.WEEK_LABEL_LINE_HEIGHT), color = Spec.cardSubText(palette), maxLines = 1)
    }
}

/**
 * 7 日回复波形（原型 `liveOverviewWeek` 的 `.wave`）：`viewBox 0 0 160 42`，
 * x 均分（`j*160/6`）、y 以 36 为满幅归一；全 0 时贴底，空态就该长得像空态。
 */
@Composable
private fun WeekWave(values: List<Int>, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val trace = palette.accent
    Canvas(modifier = modifier) {
        if (values.isEmpty()) return@Canvas
        val w = size.width
        val h = size.height
        val unit = h / 42f
        val stepX = if (values.size > 1) w / (values.size - 1) else 0f
        val scale = 36f / (values.maxOrNull() ?: 0).coerceAtLeast(1)
        val points = values.mapIndexed { index, value -> Offset(index * stepX, (40f - value * scale) * unit) }
        val area = Path().apply {
            moveTo(points.first().x, h)
            points.forEach { lineTo(it.x, it.y) }
            lineTo(points.last().x, h)
            close()
        }
        drawPath(area, trace.copy(alpha = 0.31f))
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        // 原型 stroke-width 1.2（viewBox 160 宽）：按画布宽等比换算，窄卡上不显得过粗
        drawPath(line, trace, style = Stroke(width = (1.2f * w / 160f).coerceAtLeast(1f), cap = StrokeCap.Round))
        points.forEach { point ->
            drawCircle(Spec.ON_ACTION, radius = 2f * unit, center = point)
            drawCircle(trace, radius = 2f * unit, center = point, style = Stroke(width = 1f))
        }
    }
}

// ───────────────────────── 累计使用 ─────────────────────────

/**
 * 累计使用卡（原型 `.r2-usage`）：78dp 双段环（中心主值 + 小副标题）+ 清晰图例。
 * 环表示「生成回复 / 记忆更新」的**次数**占比——真实数据只有总额，没有按类拆分的金额，
 * 不拿次数冒充分额去标金额。
 */
@Composable
private fun UsageCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    val micros = state.usage.measuredAmountMicros
    // 未计费时显示「—」；绝不能把 null 画成 ¥0.00
    val amount = if (micros == null) stringResource(R.string.cost_unknown) else "¥%.2f".format(micros / 1_000_000.0)
    val total = state.usage.replyCount + state.usage.memoryCount
    val replyFraction = if (total == 0) 0f else state.usage.replyCount.toFloat() / total
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(Spec.USAGE_SECTION_GAP))
        Box(modifier = Modifier.size(Spec.USAGE_RING_SIZE), contentAlignment = Alignment.Center) {
            // 一条记录都没有时不画环：实心整环会让人误读成「有一类占了 100%」
            if (total > 0) UsageRing(replyFraction = replyFraction, modifier = Modifier.fillMaxSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(amount, style = HomeText.RingAmount, color = palette.dark, maxLines = 1)
                Text(stringResource(R.string.home7_usage_total), style = HomeText.Tiny.copy(fontSize = 8.sp, lineHeight = 10.4.sp), color = palette.dark.copy(alpha = Spec.USAGE_CAPTION_ALPHA), maxLines = 1)
            }
        }
        Spacer(Modifier.height(Spec.USAGE_SECTION_GAP))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spec.USAGE_LEGEND_GAP)) {
            UsageLegend(color = palette.accent, label = stringResource(R.string.home7_stat_replies), value = state.usage.replyCount)
            UsageLegend(color = palette.wall, label = stringResource(R.string.home7_usage_memory), value = state.usage.memoryCount)
        }
    }
}

@Composable
private fun UsageLegend(color: Color, label: String, value: Int) {
    val palette = LoveBrainTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(Spec.USAGE_LEGEND_DOT).clip(CircleShape).background(color))
        Spacer(Modifier.width(Spec.USAGE_LEGEND_GAP_INNER))
        Text(label, style = HomeText.Tiny, color = palette.dark, maxLines = 1, modifier = Modifier.weight(1f))
        Text(value.toString(), style = HomeText.LegendValue, color = palette.dark, maxLines = 1)
    }
}

/**
 * 用量环（原型 `.e3-ring-svg`）：`viewBox 0 0 88 88`、`r=38.5`、`stroke-width=11`、平头端点，起于 12 点方向；
 * 回复段走 accent，记忆段走 `#d4a9b5`（主题 wall 色），两段首尾相接。仅「有记忆、零回复」时是记忆色整环——调用方保证总次数为 0 时不调用。
 */
@Composable
private fun UsageRing(replyFraction: Float, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val track = palette.wall
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * Spec.USAGE_RING_STROKE_RATIO
        val diameter = size.minDimension * Spec.USAGE_RING_RADIUS_RATIO * 2f
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)
        val arcStroke = Stroke(width = stroke)
        if (replyFraction <= 0f) {
            drawArc(track, -90f, 360f, false, topLeft, arcSize, style = arcStroke)
            return@Canvas
        }
        if (replyFraction < 1f) {
            drawArc(track, -90f + 360f * replyFraction, 360f * (1f - replyFraction), false, topLeft, arcSize, style = arcStroke)
        }
        drawArc(palette.accent, -90f, 360f * replyFraction, false, topLeft, arcSize, style = arcStroke)
    }
}
