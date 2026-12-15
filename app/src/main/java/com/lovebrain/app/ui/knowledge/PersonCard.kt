package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.PersonSummary

/**
 * 人物海报卡的三档尺寸规格（置顶大卡 / 双列网格卡 / 编辑器实时预览）。
 */
enum class PersonCardSize(
    val height: Dp,
    val radius: Dp,
    val radar: Dp,
    val radarEnd: Dp,
    val radarBottom: Dp,
    val identityStart: Dp,
    val identityBottom: Dp,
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
 * 统一人物海报卡：立绘铺满 → 两向压暗 → 左上阶段标 → 右上置顶标与显式管理按钮 →
 * 左下白字名字 / 简介 / 标签 → 右下雷达。
 *
 * @param pinned 仅置顶大卡显示「置顶」标。
 * @param preview 编辑器实时预览：不显示雷达与管理入口。
 * @param onManage 显式管理入口回调（除长按外提供可直接点击的「…」管理按钮）。
 */
@Composable
fun PersonCard(
    summary: PersonSummary,
    size: PersonCardSize,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
    preview: Boolean = false,
    onManage: (() -> Unit)? = null
) {
    val tone: PersonPalette = LoveBrainDesignTokens.personPalette(summary.paletteIndex)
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
            .clip(RoundedCornerShape(size.radius))
            .background(tone.bg)
            // 层次靠 1dp 主题色细描边承接，不再画硬件阴影
            .border(1.dp, LoveBrainTheme.colors.line.copy(alpha = 0.7f), RoundedCornerShape(size.radius))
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
        if (!preview && (pinned || onManage != null)) {
            Row(
                modifier = Modifier.align(Alignment.TopEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pinned) {
                    PinnedMark(
                        modifier = Modifier.padding(
                            top = if (onManage != null) 0.dp else KnowledgeSpec.PINNED_TOP,
                            end = if (onManage != null) 2.dp else KnowledgeSpec.PINNED_END
                        )
                    )
                }
                if (onManage != null) {
                    PressScaleBox(
                        onClick = onManage,
                        role = Role.Button,
                        contentDescription = "管理 ${summary.name}",
                        modifier = Modifier.size(AppDimens.TOUCH_TARGET_MIN_DP.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.28f))
                                .border(1.dp, Color.White.copy(alpha = 0.26f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            KnowledgeIcon(
                                imageVector = LbIcons.More,
                                tint = KnowledgeSpec.CARD_INK,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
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

/** 立绘：大卡铺满全高、只占左侧 75% 宽并把右缘羽化进人物底色，其余铺满。照片优先于立绘。 */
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
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardIdentity(summary: PersonSummary, metrics: PersonCardSize, modifier: Modifier = Modifier) {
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
            val maxTagsHeight = with(LocalDensity.current) {
                (KnowledgeSpec.TAGS_MAX_HEIGHT.value * fontScale.coerceIn(1f, 1.8f)).dp
            }
            FlowRow(
                modifier = Modifier
                    .padding(top = KnowledgeSpec.TAGS_TOP)
                    .heightIn(max = maxTagsHeight)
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
    // 标签最长 20 字（导入 cleaned(3,20) / AI 回填 take(20)），远宽于网格卡 104dp 的名字块：
    // 不限行数会软换行成多行块，第二枚长标签随即被 34dp 的标签区拦腰裁掉。
    // 单行 + 省略号，宽度由 FlowRow 传入的名字块约束兜住
    Text(
        text = text,
        style = metrics.tag,
        color = KnowledgeSpec.TAG_INK,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(shape)
            .background(KnowledgeSpec.TAG_BACKGROUND)
            .border(KnowledgeSpec.TAG_BORDER_WIDTH, KnowledgeSpec.TAG_BORDER, shape)
            .padding(horizontal = metrics.tagPaddingH, vertical = metrics.tagPaddingV)
    )
}
