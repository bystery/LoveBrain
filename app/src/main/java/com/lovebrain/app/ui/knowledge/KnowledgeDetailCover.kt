package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonSummary

/**
 * 人物详情封面：
 * 主题房间图打底，左半压一层深色渐变；立绘占右侧区域、左缘羽化融进深色、保持右侧干净无遮挡装饰；
 * 左侧仅呈现：姓名、年龄·城市·职业、AI 标签与 MBTI/星座展牌；右上阶段标。
 *
 * 能量环与五维雷达已移至「相处」Tab 顶部。
 */
@Composable
internal fun DetailCover(detail: PersonDetail?, callbacks: DetailCallbacks) {
    val palette = LoveBrainTheme.colors
    val summary = detail?.summary
    val density = LocalDensity.current
    // 封面高度必须是精确值（禁止只给下限的 heightIn）：它躺在 verticalScroll 列里，高度上限是无穷——
    // 右侧立绘一解码完成就会按位图固有高度把整张封面撑到 500dp 上下，房间底图只画得到顶部一小条，展牌被顶到下方白底上。
    // 正常字号维持 177dp 视觉密度；系统大字号下随左栏文字增高，内容不裁切。
    val coverHeight = KnowledgeSpec.coverHeight(density)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.COVER_TOP, start = KnowledgeSpec.COVER_HORIZONTAL, end = KnowledgeSpec.COVER_HORIZONTAL)
            .height(coverHeight)
            .clip(RoundedCornerShape(KnowledgeSpec.COVER_RADIUS))
            .testTag(KnowledgeTags.COVER)
    ) {
        val leftMaxWidth = (maxWidth * 0.64f).coerceAtMost((maxWidth - 104.dp).coerceAtLeast(160.dp))
        CoverBackdrop()
        CoverPortrait(summary, modifier = Modifier.align(Alignment.CenterEnd))
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KnowledgeSpec.coverSideShade(palette))
                .background(KnowledgeSpec.coverBottomShade())
        )
        PhaseBadge(
            text = summary?.phase?.wireValue ?: "待了解",
            ink = palette.accent,
            plate = KnowledgeSpec.COVER_PHASE_BACKGROUND,
            style = KnowledgeSpec.COVER_PHASE,
            spec = KnowledgeSpec.COVER_PHASE_BADGE,
            modifier = Modifier.align(Alignment.TopEnd).padding(KnowledgeSpec.COVER_PHASE_OFFSET)
        )
        if (detail != null) {
            CoverLeftIdentity(
                detail = detail,
                callbacks = callbacks,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .widthIn(max = leftMaxWidth)
                    .padding(start = KnowledgeSpec.NAMEBLOCK_START, top = 14.dp, bottom = 6.dp)
            )
        }
    }
}

/** 房间图打底，上面盖一层自左向右渐隐的主题深色遮罩。 */
@Composable
private fun CoverBackdrop() {
    val theme = LoveBrainTheme.themeId
    Box(modifier = Modifier.fillMaxSize()) {
        KnowledgeAssetImage(
            assetPath = "images/themes-${theme.wireValue}-room.webp",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(modifier = Modifier.fillMaxSize().background(KnowledgeSpec.coverBase(LoveBrainTheme.colors)))
    }
}

/**
 * 右侧干净立绘：贴右边缘、左缘羽化。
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
            alignment = BiasAlignment(0f, KnowledgeSpec.COVER_ART_ALIGNMENT_Y * 2f - 1f)
        )
    }
}

/**
 * 封面左侧信息块：姓名 → 年龄·城市·职业 → AI 标签 → MBTI/星座展牌。
 *
 * 展牌行与《我的》页 [com.lovebrain.app.ui.profile.ProfileIdentity] 同款摆放：紧跟标签下方，两枚固定宽并排，
 * 不吃剩余高度、不按剩余宽度拉伸——封面高度是精确值，展牌沉底只会掉进封面下方的白底里。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoverLeftIdentity(
    detail: PersonDetail,
    callbacks: DetailCallbacks,
    modifier: Modifier = Modifier
) {
    val summary = detail.summary
    val metaLine = listOfNotNull(
        detail.ageText.trim().takeIf { it.isNotEmpty() }?.let { "${it}岁" },
        detail.city.trim().takeIf { it.isNotEmpty() },
        detail.job.trim().takeIf { it.isNotEmpty() }
    ).joinToString(" · ").ifBlank { summary.bio.trim() }

    // 按内容自适应高度：不 fillMaxHeight，否则等于给展牌「剩余高度」可沉
    Column(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = summary.name,
                style = KnowledgeText.CoverName,
                color = KnowledgeSpec.COVER_INK,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    style = KnowledgeText.CoverTrait,
                    color = KnowledgeSpec.COVER_INK.copy(alpha = KnowledgeSpec.COVER_TRAIT_ALPHA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (summary.tags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    summary.tags.take(3).forEach { tag ->
                        CoverAiTag(text = tag)
                    }
                }
            }
        }
        // 与《我的》页同款：紧跟标签下方、两枚固定宽并排。宽度必须由这里给——CatalogSymbol 内部 fillMaxWidth，
        // 不限宽时首枚会吃光整行、第二枚宽为 0；也不能再按剩余宽度 weight 平分。
        Row(
            modifier = Modifier.padding(top = KnowledgeSpec.COVER_SYMBOLS_TOP),
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.COVER_SYMBOL_GAP)
        ) {
            CatalogSymbol(
                kind = CatalogKind.MBTI,
                value = summary.mbti,
                skin = CoverSymbolSkin,
                artSize = KnowledgeSpec.COVER_SYMBOL_ART,
                onClick = callbacks.onPickMbti,
                modifier = Modifier.width(KnowledgeSpec.COVER_SYMBOL_WIDTH).testTag(KnowledgeTags.MBTI_BADGE)
            )
            CatalogSymbol(
                kind = CatalogKind.ZODIAC,
                value = summary.zodiac,
                skin = CoverSymbolSkin,
                artSize = KnowledgeSpec.COVER_SYMBOL_ART,
                onClick = callbacks.onPickZodiac,
                modifier = Modifier.width(KnowledgeSpec.COVER_SYMBOL_WIDTH).testTag(KnowledgeTags.ZODIAC_BADGE)
            )
        }
    }
}

@Composable
private fun CoverAiTag(text: String) {
    val shape = RoundedCornerShape(KnowledgeSpec.TAG_RADIUS)
    Text(
        text = text,
        style = KnowledgeSpec.TAG,
        color = KnowledgeSpec.TAG_INK,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(shape)
            .background(KnowledgeSpec.TAG_BACKGROUND)
            .border(KnowledgeSpec.TAG_BORDER_WIDTH, KnowledgeSpec.TAG_BORDER, shape)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

/**
 * 详情封面展牌皮肤：与《我的》页同一套结构、字阶与图的金边圆角，暖白字直接压在主题房间图上，
 * 无底板无描边（`.cover-art .kb-in-cover .symbol{background:none!important;border:0!important;color:#fff}`）。
 */
private val CoverSymbolSkin = CatalogSymbolSkin(
    ink = KnowledgeSpec.COVER_INK,
    subInk = KnowledgeSpec.COVER_INK.copy(alpha = 0.73f),
    plate = null,
    plateBorder = null
)
