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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonSummary

/**
 * 人物详情封面：
 * 主题房间图打底，左半压一层深色渐变；立绘占右侧区域、左缘羽化融进深色、保持右侧干净无遮挡装饰；
 * 左侧仅呈现：姓名、年龄·城市·职业、AI 标签与精简 MBTI/星座胶囊；右上阶段标。
 *
 * 能量环与五维雷达已移至「相处」Tab 顶部。
 */
@Composable
internal fun DetailCover(detail: PersonDetail?, callbacks: DetailCallbacks) {
    val palette = LoveBrainTheme.colors
    val summary = detail?.summary
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.COVER_TOP, start = KnowledgeSpec.COVER_HORIZONTAL, end = KnowledgeSpec.COVER_HORIZONTAL)
            .heightIn(min = KnowledgeSpec.COVER_HEIGHT)
            .height(KnowledgeSpec.COVER_HEIGHT)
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
 * 封面左侧信息块：姓名 → 年龄·城市·职业 → AI 标签 → 精简 MBTI/星座胶囊。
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
        verticalArrangement = Arrangement.SpaceBetween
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactCatalogCapsule(
                kind = CatalogKind.MBTI,
                value = summary.mbti,
                tag = KnowledgeTags.MBTI_BADGE,
                onClick = callbacks.onPickMbti
            )
            CompactCatalogCapsule(
                kind = CatalogKind.ZODIAC,
                value = summary.zodiac,
                tag = KnowledgeTags.ZODIAC_BADGE,
                onClick = callbacks.onPickZodiac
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

/** 精简 MBTI / 星座胶囊：去大问号占位，点击即选即存，保证 48dp 最小触控高度。 */
@Composable
private fun CompactCatalogCapsule(
    kind: CatalogKind,
    value: String?,
    tag: String,
    onClick: () -> Unit
) {
    val label = if (kind == CatalogKind.MBTI) "MBTI" else "星座"
    val entry = value?.let { KnowledgeCatalog.find(kind, it) }
    val pillShape = RoundedCornerShape(14.dp)
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        contentDescription = "选择$label",
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(Color.Black.copy(alpha = 0.24f))
                .border(1.dp, Color.White.copy(alpha = 0.28f), pillShape)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (entry != null) {
                KnowledgeAssetImage(
                    assetPath = entry.assetPath,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
                Text(
                    text = entry.value,
                    color = KnowledgeSpec.COVER_INK,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                KnowledgeIcon(
                    imageVector = LbIcons.Plus,
                    tint = KnowledgeSpec.COVER_INK.copy(alpha = 0.85f),
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = label,
                    color = KnowledgeSpec.COVER_INK.copy(alpha = 0.88f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
