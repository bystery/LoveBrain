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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.home.HomeSpec as Spec
import com.lovebrain.app.ui.knowledge.KnowledgeCatalog
import com.lovebrain.app.util.UsagePricer
import java.util.Locale
/** 2×2 杂志宫格：灵感 / 最近人物 / 本周回顾 / 累计使用。 */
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
 * 宫格卡壳：22dp 圆角玻璃渐变底 + 细边 + 内高光（全仓已去硬件阴影，层次靠 1dp 描边），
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
            .clip(shape)
            .background(Spec.glassFill(palette))
            .border(1.dp, Spec.cardBorder(palette), shape)
            // 内高光画在内容之下、边框之内，仅提亮上沿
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
            Row(modifier = Modifier.heightIn(min = Spec.CARD_HEAD_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                HomeIcon(icon, tint = palette.accent, modifier = Modifier.size(Spec.CARD_HEAD_ICON))
                Spacer(Modifier.width(Spec.CARD_HEAD_GAP))
                Text(title, style = HomeText.CardTitle, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
 * 灵感卡：引语在上、占满卡宽，
 * 底部 60dp 咖啡饰图以 `50% 58%` 为中心的径向蒙版羽化。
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
                val badges = recentPersonBadges(person.mbti, person.zodiac)
                if (badges.isNotEmpty()) {
                    // Why weight(1f, fill = false)：窄卡宽下优先完整展示 MBTI，空间紧张时仅压缩省略后者，绝不溢出裁切
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Spec.PERSON_BADGE_TOP),
                        horizontalArrangement = Arrangement.spacedBy(Spec.PERSON_BADGE_GAP)
                    ) {
                        badges.forEach { badge ->
                            PersonBadge(
                                badge = badge,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Spec.PERSON_TAG_TOP))
        Row(horizontalArrangement = Arrangement.spacedBy(Spec.PERSON_TAG_GAP)) {
            PersonTag(text = person.phase.wireValue, emphasized = true)
            person.tags.take(2).forEach { tag -> PersonTag(text = tag, emphasized = false) }
        }
    }
}

/** 最近人物卡里的 MBTI / 星座展示项。 */
internal enum class RecentPersonBadgeKind { MBTI, ZODIAC }

internal data class RecentPersonBadge(
    val kind: RecentPersonBadgeKind,
    val label: String
)

/**
 * 提取最近人物卡的 MBTI / 星座胶囊文案（按 MBTI → 星座顺序）。
 *
 * Why 走 [KnowledgeCatalog] 校验：首页卡片空间紧，不渲染空白或「未填写」占位，也不把未命中 schema 枚举的
 * 脏串硬塞进胶囊；MBTI 先按 `Locale.ROOT` 归一大写再对目录核验，星座按中文枚举精确匹配。
 * 两者皆无时返回空列表，调用方直接省略整行、不占垂直高度。
 */
internal fun recentPersonBadges(mbti: String?, zodiac: String?): List<RecentPersonBadge> = buildList {
    val normalizedMbti = mbti?.trim()?.uppercase(Locale.ROOT)
    if (normalizedMbti != null && KnowledgeCatalog.find(CatalogKind.MBTI, normalizedMbti) != null) {
        add(RecentPersonBadge(RecentPersonBadgeKind.MBTI, normalizedMbti))
    }
    val trimmedZodiac = zodiac?.trim()
    if (trimmedZodiac != null && KnowledgeCatalog.find(CatalogKind.ZODIAC, trimmedZodiac) != null) {
        add(RecentPersonBadge(RecentPersonBadgeKind.ZODIAC, trimmedZodiac))
    }
}

/** 胶囊实色：叠在玻璃卡面最浅端 `card` 上，86% 不透明度兼顾玻璃透感与 9sp 小字对比度。 */
internal fun recentPersonBadgeBackground(
    kind: RecentPersonBadgeKind,
    palette: LoveBrainPalette
): Color {
    val tint = when (kind) {
        RecentPersonBadgeKind.MBTI -> palette.accent.copy(alpha = 0.10f)
        RecentPersonBadgeKind.ZODIAC -> palette.soft
    }
    return tint.compositeOver(palette.card).copy(alpha = Spec.PERSON_BADGE_BG_ALPHA)
}

/** 胶囊字色：MBTI 用高对比主题深色（accent/dark 50% 混色），星座用主字色 `dark`；五套主题下均满足 WCAG AA（≥ 5.0:1）。 */
internal fun recentPersonBadgeInk(
    kind: RecentPersonBadgeKind,
    palette: LoveBrainPalette
): Color = when (kind) {
    RecentPersonBadgeKind.MBTI -> lerp(palette.accent, palette.dark, 0.50f)
    RecentPersonBadgeKind.ZODIAC -> palette.dark
}

/** 胶囊细描边：MBTI 带淡主题边，星座带浅灰线边，在浅玻璃面上轮廓清晰。 */
internal fun recentPersonBadgeBorder(
    kind: RecentPersonBadgeKind,
    palette: LoveBrainPalette
): Color = when (kind) {
    RecentPersonBadgeKind.MBTI -> palette.accent.copy(alpha = Spec.PERSON_BADGE_ACCENT_BORDER_ALPHA)
    RecentPersonBadgeKind.ZODIAC -> palette.line
}

/** 最近人物卡 MBTI / 星座纯文字小胶囊：圆角、字阶、内边距与 [PersonTag] 统一。 */
@Composable
private fun PersonBadge(badge: RecentPersonBadge, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.PERSON_BADGE_RADIUS)
    Text(
        text = badge.label,
        style = Spec.PERSON_BADGE_TEXT,
        color = recentPersonBadgeInk(badge.kind, palette),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(shape)
            .background(recentPersonBadgeBackground(badge.kind, palette))
            .border(1.dp, recentPersonBadgeBorder(badge.kind, palette), shape)
            .padding(horizontal = Spec.PERSON_BADGE_HORIZONTAL, vertical = Spec.PERSON_BADGE_VERTICAL)
    )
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

/** 本周回顾卡：一句引语 + 两列等宽统计（accent 24% 细竖线分隔）+ 底部 36dp 回复波形。 */
@Composable
private fun WeekCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    Column {
        Text(stringResource(R.string.home7_week_motto), style = HomeText.Tiny.copy(fontSize = Spec.WEEK_MOTTO_SIZE, lineHeight = 13.sp), color = Spec.cardSubText(palette))
        Spacer(Modifier.height(Spec.WEEK_NUMS_TOP))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            WeekStat(value = state.weekly.replyCount, label = stringResource(R.string.home7_stat_replies), modifier = Modifier.weight(1f))
            Box(modifier = Modifier.width(1.dp).height(30.dp).background(palette.accent.copy(alpha = Spec.WEEK_DIVIDER_ALPHA)))
            WeekStat(value = state.weekly.profileUpdateCount, label = stringResource(R.string.home7_usage_kind_memory), modifier = Modifier.weight(1f))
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
 * 7 日回复波形：按 160×42 坐标系绘制，
 * x 均分、y 以 36 为满幅归一；全 0 时贴底，保持空态真实。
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
        // 线宽按画布宽等比换算，窄卡上不显得过粗
        drawPath(line, trace, style = Stroke(width = (1.2f * w / 160f).coerceAtLeast(1f), cap = StrokeCap.Round))
        points.forEach { point ->
            drawCircle(Spec.ON_ACTION, radius = 2f * unit, center = point)
            drawCircle(trace, radius = 2f * unit, center = point, style = Stroke(width = 1f))
        }
    }
}

// ───────────────────────── 累计使用 ─────────────────────────

/**
 * 累计使用卡：78dp 双段环（中心主值 + 小副标题）+ 清晰图例。
 * 环表示「生成回复 / 记忆更新」的**次数**占比——真实数据只有总额，没有按类拆分的金额，
 * 不拿次数冒充分额去标金额。
 */
@Composable
private fun UsageCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    val micros = state.usage.measuredAmountMicros
    // 未计费时显示「—」；绝不能把 null 画成 ¥0.00
    val amount = if (micros == null) stringResource(R.string.cost_unknown) else UsagePricer.formatYuanMicros(micros)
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
 * 用量环：起于 12 点方向；
 * 回复段走 accent，记忆段走主题 wall 色，两段首尾相接。仅「有记忆、零回复」时是记忆色整环——调用方保证总次数为 0 时不调用。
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
