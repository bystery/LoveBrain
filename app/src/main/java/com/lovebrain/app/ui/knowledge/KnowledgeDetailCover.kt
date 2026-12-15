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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.sp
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
    // 正常字号维持 177dp 视觉密度；系统大字号下按比例增高，避免左侧姓名/标签与底部图鉴展牌重叠裁切
    val coverHeight = maxOf(
        KnowledgeSpec.COVER_HEIGHT,
        with(density) { (96.sp).toDp() + 74.dp }
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.COVER_TOP, start = KnowledgeSpec.COVER_HORIZONTAL, end = KnowledgeSpec.COVER_HORIZONTAL)
            .heightIn(min = coverHeight)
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
                    .fillMaxHeight()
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
 * 展牌行占掉上块之外的剩余高度并把底边钉在左栏底部：上块再高，展牌也只在分到的高度内缩图，
 * 不会把姓名与标签挤出封面。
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

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Top
    ) {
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
        // 占满上块之外的剩余高度、把展牌钉在左栏底部：这个剩余高度同时是展牌的高度上限。
        // 展牌宽度由调用方给：CatalogSymbol 内部 fillMaxWidth，不限宽时首枚会吃光整行、第二枚宽为 0
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            CatalogSymbol(
                kind = CatalogKind.MBTI,
                value = summary.mbti,
                skin = CoverSymbolSkin,
                artSize = KnowledgeSpec.COVER_SYMBOL_ART,
                onClick = callbacks.onPickMbti,
                modifier = Modifier.weight(1f).testTag(KnowledgeTags.MBTI_BADGE)
            )
            CatalogSymbol(
                kind = CatalogKind.ZODIAC,
                value = summary.zodiac,
                skin = CoverSymbolSkin,
                artSize = KnowledgeSpec.COVER_SYMBOL_ART,
                onClick = callbacks.onPickZodiac,
                modifier = Modifier.weight(1f).testTag(KnowledgeTags.ZODIAC_BADGE)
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
