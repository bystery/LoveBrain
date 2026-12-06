package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.model.PersonSummary

/**
 * 人物详情封面（原型 `cover()`，终态见 `05-cover-alignment.css`）：一张 177dp、圆角 14 的卡——
 * 主题房间图打底，左半压一层深色渐变；立绘只占右侧 65%，左缘羽化融进深色；再叠花枝线稿、右上阶段标、
 * 左上名字块（名字 + 签名 + 能量环）、左下两枚图鉴。
 *
 * 封面上**没有雷达**：原型把五维雷达只放在列表卡里，详情页用能量环表达关系数据。
 */
@Composable
internal fun DetailCover(summary: PersonSummary?, trait: String?, ratio: Int?, callbacks: DetailCallbacks) {
    val palette = LoveBrainTheme.colors
    val tone: PersonPalette = LoveBrainDesignTokens.personPalette(summary?.paletteIndex ?: 0)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.COVER_TOP, start = KnowledgeSpec.COVER_HORIZONTAL, end = KnowledgeSpec.COVER_HORIZONTAL)
            .height(KnowledgeSpec.COVER_HEIGHT)
            .clip(RoundedCornerShape(KnowledgeSpec.COVER_RADIUS))
            .testTag(KnowledgeTags.COVER)
    ) {
        CoverBackdrop()
        CoverPortrait(summary, modifier = Modifier.align(Alignment.CenterEnd))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KnowledgeSpec.coverSideShade(palette))
                .background(KnowledgeSpec.coverBottomShade())
        )
        CoverDecor(modifier = Modifier.fillMaxSize())
        PhaseBadge(
            text = summary?.phase?.wireValue ?: "待了解",
            ink = palette.accent,
            plate = KnowledgeSpec.COVER_PHASE_BACKGROUND,
            style = KnowledgeSpec.COVER_PHASE,
            spec = KnowledgeSpec.COVER_PHASE_BADGE,
            modifier = Modifier.align(Alignment.TopEnd).padding(KnowledgeSpec.COVER_PHASE_OFFSET)
        )
        if (summary != null) {
            CoverNameBlock(summary = summary, trait = trait, ratio = ratio, tone = tone, modifier = Modifier.align(Alignment.TopStart))
            CoverExhibits(summary, callbacks, modifier = Modifier.align(Alignment.BottomStart))
        }
    }
}

/** 房间图打底，上面盖一层自左向右渐隐的主题深色（原型 `.cover-art` 的双层 background，第一层在上）。 */
@Composable
private fun CoverBackdrop() {
    val theme = LoveBrainTheme.themeId
    Box(modifier = Modifier.fillMaxSize()) {
        KnowledgeAssetImage(
            assetPath = "images/themes-${theme.wireValue}-room.webp",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        // 渐变必须画在图片之上：CSS 多重背景里先声明的一层盖住后声明的
        Box(modifier = Modifier.fillMaxSize().background(KnowledgeSpec.coverBase(LoveBrainTheme.colors)))
    }
}

/**
 * 立绘：贴右边缘、占 65% 宽、全高，左缘羽化（原型 `.artimg{inset:0 0 0 35%; mask:linear-gradient(90deg,transparent 0,#000 36%)}`）。
 * [modifier] 由父 `Box` 用 `Modifier.align(...)` 给出对齐——`align` 是 `BoxScope` 的成员，只能在那个作用域里调。
 */
@Composable
private fun CoverPortrait(summary: PersonSummary?, modifier: Modifier = Modifier) {
    if (summary == null) return
    Box(
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth(1f - KnowledgeSpec.COVER_ART_START)
            .clipToBounds()
            .feather { KnowledgeSpec.coverArtMask() }
    ) {
        PersonPortrait(
            avatarIndex = summary.avatarIndex,
            photoFileName = summary.photoPath,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            maxEdgePx = 1080,
            // 原型 `05`（终态）`.artimg img{object-position:center 25%!important}`：取景锚点偏上 25%。
            // 立绘是竖版（约 3:4），落进这块横向槽位要裁掉约四成高度，居中裁会削到头顶与下巴；
            // `BiasAlignment` 的取值范围是 -1..1，25% 换算成 2 × 0.25 − 1 = −0.5
            alignment = BiasAlignment(0f, KnowledgeSpec.COVER_ART_ALIGNMENT_Y * 2f - 1f)
        )
    }
}

/**
 * 左上名字块（原型 `.kb-name-with-ring`）：名字与签名一列，能量环在其右侧 16dp。
 *
 * 宽度按内容、不撑满，最宽到「封面宽 − 100dp」（原型终态 `.kb-name-with-ring{max-width:calc(100% - 100px)!important}`），
 * 给右上角阶段标让位。上限要在封面的坐标系里算，所以量宽的容器排在 `start` 内边距之前。
 */
@Composable
private fun CoverNameBlock(summary: PersonSummary, trait: String?, ratio: Int?, tone: PersonPalette, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier) {
        val maxNameWidth = (maxWidth - KnowledgeSpec.NAMEBLOCK_END_RESERVE).coerceAtLeast(0.dp)
        Row(
            modifier = Modifier
                .padding(start = KnowledgeSpec.NAMEBLOCK_START, top = KnowledgeSpec.NAMEBLOCK_TOP)
                .widthIn(max = maxNameWidth),
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.NAME_RING_GAP),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = summary.name,
                    style = KnowledgeText.CoverName,
                    color = KnowledgeSpec.COVER_INK,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = trait?.takeIf { it.isNotBlank() } ?: "慢慢认识 TA",
                    style = KnowledgeText.CoverTrait,
                    color = KnowledgeSpec.COVER_INK.copy(alpha = KnowledgeSpec.COVER_TRAIT_ALPHA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = KnowledgeSpec.NAMEBLOCK_TRAIT_TOP)
                )
            }
            EnergyRing(ratio = ratio, tone = tone, side = KnowledgeSpec.RING_SIZE)
        }
    }
}

/** 左下两枚图鉴：MBTI 与星座，各占屏宽 18%（50~68dp），纯图 + 金边，点击打开选择器。 */
@Composable
private fun CoverExhibits(summary: PersonSummary, callbacks: DetailCallbacks, modifier: Modifier = Modifier) {
    val side = exhibitSide()
    Row(
        modifier = modifier
            .padding(start = KnowledgeSpec.EXHIBIT_START, bottom = KnowledgeSpec.EXHIBIT_BOTTOM),
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.EXHIBIT_GAP)
    ) {
        Exhibit(
            kind = CatalogKind.MBTI,
            value = summary.mbti,
            side = side,
            tag = KnowledgeTags.MBTI_BADGE,
            onClick = callbacks.onPickMbti
        )
        Exhibit(
            kind = CatalogKind.ZODIAC,
            value = summary.zodiac,
            side = side,
            tag = KnowledgeTags.ZODIAC_BADGE,
            onClick = callbacks.onPickZodiac
        )
    }
}

/** 图鉴边长：原型 `clamp(50px, 18vw, 68px)`，按当前屏宽取。 */
@Composable
private fun exhibitSide(): Dp {
    val width = LocalConfiguration.current.screenWidthDp
    return (width * KnowledgeSpec.EXHIBIT_SIZE_WIDTH_FRACTION).coerceIn(
        KnowledgeSpec.EXHIBIT_SIZE_MIN.value,
        KnowledgeSpec.EXHIBIT_SIZE_MAX.value
    ).dp
}

/** 单枚图鉴：22% 圆角、1dp 金边；未选时画问号占位，但同样可点。 */
@Composable
private fun Exhibit(kind: CatalogKind, value: String?, side: Dp, tag: String, onClick: () -> Unit) {
    val label = if (kind == CatalogKind.MBTI) "MBTI" else "星座"
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        contentDescription = "选择$label",
        modifier = Modifier.size(side).testTag(tag)
    ) {
        val shape = RoundedCornerShape(side * KnowledgeSpec.EXHIBIT_CORNER_FRACTION)
        Box(
            modifier = Modifier
                .size(side)
                .clip(shape)
                .border(KnowledgeSpec.EXHIBIT_BORDER_WIDTH, KnowledgeSpec.EXHIBIT_BORDER, shape),
            contentAlignment = Alignment.Center
        ) {
            val entry = value?.let { KnowledgeCatalog.find(kind, it) }
            if (entry != null) {
                KnowledgeAssetImage(
                    assetPath = entry.assetPath,
                    // 原型 `06`：图鉴原画 `object-fit:fill!important`（非等比，直接拉满方格），MBTI 另取 `object-position:left center`
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds
                )
            } else {
                UnknownExhibitArt(size = side)
            }
        }
    }
}
