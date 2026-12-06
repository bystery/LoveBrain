package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.PersonSummary

/**
 * 人物海报卡的三档（原型 `.card.hero` / `.grid .card` / `.preview .card`）。每档把全部差异列在这里，
 * 页面不靠 `if` 链反推——三档之间有 7 处尺寸不同，散落成条件分支后没法一眼对回原型。
 */
enum class PersonCardSize(
    val height: Dp,
    val radius: Dp,
    val radar: Dp,
    val radarEnd: Dp,
    val radarBottom: Dp,
    val identityStart: Dp,
    val identityBottom: Dp,
    /** 名字块的右边界：大卡用比例（给雷达留出右侧 43%），小卡与预览用固定 dp。 */
    val identityEndFraction: Float,
    val identityEnd: Dp,
    val nameStyle: TextStyle,
    val bio: TextStyle,
    val tag: TextStyle,
    val tagPaddingH: Dp,
    val tagPaddingV: Dp
) {
    HERO(
        height = KnowledgeSpec.HERO_HEIGHT, radius = KnowledgeSpec.HERO_RADIUS,
        radar = KnowledgeSpec.RADAR_HERO_SIZE, radarEnd = KnowledgeSpec.RADAR_HERO_END, radarBottom = KnowledgeSpec.RADAR_HERO_BOTTOM,
        identityStart = KnowledgeSpec.HERO_IDENTITY_START, identityBottom = KnowledgeSpec.HERO_IDENTITY_BOTTOM,
        identityEndFraction = KnowledgeSpec.HERO_IDENTITY_END_FRACTION, identityEnd = 0.dp,
        nameStyle = KnowledgeSpec.HERO_NAME, bio = KnowledgeSpec.HERO_BIO,
        tag = KnowledgeSpec.HERO_TAG, tagPaddingH = KnowledgeSpec.HERO_TAG_PADDING_H, tagPaddingV = KnowledgeSpec.HERO_TAG_PADDING_V
    ),
    GRID(
        height = KnowledgeSpec.GRID_HEIGHT, radius = KnowledgeSpec.GRID_RADIUS,
        radar = KnowledgeSpec.RADAR_SIZE, radarEnd = KnowledgeSpec.RADAR_END, radarBottom = KnowledgeSpec.RADAR_BOTTOM,
        identityStart = KnowledgeSpec.IDENTITY_START, identityBottom = KnowledgeSpec.IDENTITY_BOTTOM,
        identityEndFraction = 0f, identityEnd = KnowledgeSpec.GRID_IDENTITY_END,
        nameStyle = KnowledgeSpec.CARD_NAME, bio = KnowledgeSpec.CARD_BIO,
        tag = KnowledgeSpec.TAG, tagPaddingH = KnowledgeSpec.TAG_PADDING_H, tagPaddingV = KnowledgeSpec.TAG_PADDING_V
    ),
    PREVIEW(
        height = KnowledgeSpec.PREVIEW_HEIGHT, radius = KnowledgeSpec.GRID_RADIUS,
        radar = KnowledgeSpec.PREVIEW_RADAR_SIZE, radarEnd = KnowledgeSpec.RADAR_END, radarBottom = KnowledgeSpec.RADAR_BOTTOM,
        identityStart = KnowledgeSpec.IDENTITY_START, identityBottom = KnowledgeSpec.IDENTITY_BOTTOM,
        identityEndFraction = 0f, identityEnd = KnowledgeSpec.PREVIEW_IDENTITY_END,
        nameStyle = KnowledgeSpec.PREVIEW_NAME, bio = KnowledgeSpec.CARD_BIO,
        tag = KnowledgeSpec.PREVIEW_TAG, tagPaddingH = KnowledgeSpec.TAG_PADDING_H, tagPaddingV = KnowledgeSpec.TAG_PADDING_V
    );

    val hero: Boolean get() = this == HERO
}

/**
 * 统一人物海报卡（对齐原型 `card()` / `viewCard()`）：立绘铺满 → 两向压暗 → 左上阶段标 → 右上置顶标（仅大卡）→
 * 左下白字名字 / 简介 / 标签 → 右下雷达。
 *
 * @param pinned 仅置顶大卡显示「置顶」标。
 * @param preview 编辑器实时预览：不显示雷达（新人物尚无分数，画「待分析」会误导）。
 */
@Composable
fun PersonCard(
    summary: PersonSummary,
    size: PersonCardSize,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
    preview: Boolean = false
) {
    val tone: PersonPalette = LoveBrainDesignTokens.personPalette(summary.paletteIndex)
    // 预览卡不是列表项，不挂 tag：否则会与真正的卡片或抽屉节点在语义树里撞名
    val cardTag = when (size) {
        PersonCardSize.HERO -> KnowledgeTags.HERO_CARD
        PersonCardSize.GRID -> KnowledgeTags.PERSON_CARD
        PersonCardSize.PREVIEW -> null
    }
    Box(
        modifier = modifier
            .then(
                when (size) {
                    PersonCardSize.HERO, PersonCardSize.GRID -> Modifier.fillMaxWidth().testTag(cardTag!!)
                    PersonCardSize.PREVIEW -> Modifier.width(KnowledgeSpec.PREVIEW_WIDTH)
                }
            )
            .height(size.height)
            .shadow(KnowledgeSpec.CARD_ELEVATION, RoundedCornerShape(size.radius), clip = false, ambientColor = KnowledgeSpec.CARD_SHADOW, spotColor = KnowledgeSpec.CARD_SHADOW)
            .clip(RoundedCornerShape(size.radius))
            .background(tone.bg)
    ) {
        CardPortrait(summary, hero = size.hero)
        CardShades(hero = size.hero)
        PhaseBadge(
            text = summary.phase.wireValue,
            ink = tone.ink,
            plate = KnowledgeSpec.PHASE_BACKGROUND,
            style = KnowledgeSpec.PHASE,
            spec = KnowledgeSpec.PHASE_BADGE,
            modifier = Modifier.align(Alignment.TopStart).padding(KnowledgeSpec.PHASE_OFFSET)
        )
        if (pinned && !preview) {
            PinnedMark(modifier = Modifier.align(Alignment.TopEnd).padding(top = KnowledgeSpec.PINNED_TOP, end = KnowledgeSpec.PINNED_END))
        }
        CardIdentity(summary, metrics = size, modifier = Modifier.align(Alignment.BottomStart))
        if (!preview) {
            RadarChart(
                scores = summary.scores,
                tint = tone.light,
                frame = if (size.hero) RadarFrame.HERO else RadarFrame.GRID,
                side = size.radar,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = size.radarEnd, bottom = size.radarBottom)
            )
        }
    }
}

/** 立绘：大卡铺满全高、只占左侧 75% 宽并把右缘羽化进人物底色（原型 `.hero .portrait{right:25%}`），其余铺满。照片优先于立绘。 */
@Composable
private fun CardPortrait(summary: PersonSummary, hero: Boolean) {
    if (hero) {
        PersonPortrait(
            avatarIndex = summary.avatarIndex,
            photoFileName = summary.photoPath,
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(KnowledgeSpec.HERO_PORTRAIT_END)
                .feather { KnowledgeSpec.heroPortraitMask() }
        )
    } else {
        PersonPortrait(avatarIndex = summary.avatarIndex, photoFileName = summary.photoPath, modifier = Modifier.fillMaxSize())
    }
}

/**
 * 左下名字块：名字、简介（有才画）、标签（有才画，最多三枚）。
 *
 * 右缘一律给右下角的雷达让位：大卡按卡宽比例留出右侧 43%（原型 `.hero .identity{left:15px;right:43%}`），
 * 小卡与预览卡留固定内边距（`.grid .identity{right:48px}` / `.preview .card .identity{right:45px}`）。
 * [modifier] 由父 `Box` 用 `Modifier.align(...)` 给出对齐。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardIdentity(summary: PersonSummary, metrics: PersonCardSize, modifier: Modifier = Modifier) {
    // 大卡的比例约束必须排在 start 内边距之前：fillMaxWidth 以外层（整张卡）为基准，
    // 排在 padding 之后会按「扣掉 start 之后的宽度」再取比例，右缘就不是 43% 了
    val width = if (metrics.identityEndFraction > 0f) {
        Modifier
            .fillMaxWidth(1f - metrics.identityEndFraction)
            .padding(start = metrics.identityStart)
    } else {
        Modifier.padding(start = metrics.identityStart, end = metrics.identityEnd)
    }
    Column(
        modifier = modifier
            .then(width)
            .padding(bottom = metrics.identityBottom)
    ) {
        Text(
            text = summary.name.ifBlank { "新人物" },
            style = metrics.nameStyle,
            color = KnowledgeSpec.CARD_INK,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (summary.bio.isNotBlank()) {
            Text(
                text = summary.bio,
                style = metrics.bio,
                color = KnowledgeSpec.CARD_INK_SOFT,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = KnowledgeSpec.BIO_TOP)
            )
        }
        if (summary.tags.isNotEmpty()) {
            // 原型 `.tags{flex-wrap:wrap;max-height:34px;overflow:hidden}`：放不下就换行，最多两行，超出裁掉
            FlowRow(
                modifier = Modifier
                    .padding(top = KnowledgeSpec.TAGS_TOP)
                    .heightIn(max = KnowledgeSpec.TAGS_MAX_HEIGHT)
                    .clipToBounds(),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TAG_GAP),
                verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.TAG_GAP)
            ) {
                summary.tags.take(3).forEach { tag -> PosterTag(text = tag, metrics = metrics) }
            }
        }
    }
}

@Composable
private fun PosterTag(text: String, metrics: PersonCardSize) {
    val shape = RoundedCornerShape(KnowledgeSpec.TAG_RADIUS)
    Text(
        text = text,
        style = metrics.tag,
        color = KnowledgeSpec.TAG_INK,
        modifier = Modifier
            .clip(shape)
            .background(KnowledgeSpec.TAG_BACKGROUND)
            .border(KnowledgeSpec.TAG_BORDER_WIDTH, KnowledgeSpec.TAG_BORDER, shape)
            .padding(horizontal = metrics.tagPaddingH, vertical = metrics.tagPaddingV)
    )
}
