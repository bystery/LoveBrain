package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.PersonSummary

/** 人物卡片的尺寸档：置顶大卡横向铺满，网格小卡两列。 */
enum class PersonCardSize(val isHero: Boolean) { HERO(true), GRID(false) }

/**
 * 统一人物卡片（对齐原型 `card()` / `viewCard()`）：立绘或照片 + 阶段胶囊 + 姓名 + 简介 + 标签 + 五维雷达。
 *
 * @param pinned 仅置顶大卡显示「置顶」角标。
 * @param preview 编辑器实时预览：不挂手势、不显示雷达（新人物尚无分数，画「待分析」会误导）。
 */
@Composable
fun PersonCard(
    summary: PersonSummary,
    size: PersonCardSize,
    modifier: Modifier = Modifier,
    pinned: Boolean = false,
    preview: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val tone: PersonPalette = LoveBrainDesignTokens.personPalette(summary.paletteIndex)
    val shape = RoundedCornerShape(18.dp)
    val coverRatio = if (size.isHero) 2.1f else 1.25f

    Column(
        modifier = modifier
            .testTag(if (size.isHero) KnowledgeTags.HERO_CARD else KnowledgeTags.PERSON_CARD)
            .clip(shape)
            .background(tone.bg)
            .padding(Spacing.md)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(coverRatio)
                .clip(RoundedCornerShape(13.dp))
                .background(tone.bg2)
        ) {
            PersonPortrait(
                avatarIndex = summary.avatarIndex,
                photoFileName = summary.photoPath,
                modifier = Modifier.fillMaxWidth().aspectRatio(coverRatio)
            )
            PhasePill(text = summary.phase.wireValue, modifier = Modifier.align(Alignment.TopStart).padding(Spacing.sm))
            if (pinned) {
                PinnedBadge(modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.sm))
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary.name.ifBlank { "新人物" },
                    style = if (size.isHero) KnowledgeText.HeroName else KnowledgeText.CardTitle,
                    color = tone.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (summary.bio.isNotBlank()) {
                    Text(text = summary.bio, style = KnowledgeText.Caption, color = tone.ink.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!preview) {
                RadarChart(
                    scores = summary.scores,
                    tint = tone.light,
                    showLabels = size.isHero,
                    labelColor = Color.White,
                    modifier = Modifier.size(if (size.isHero) 96.dp else 64.dp)
                )
            }
        }
        if (summary.tags.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                summary.tags.take(3).forEach { tag ->
                    Tag(text = tag, foreground = tone.ink, background = tone.light)
                }
            }
        }
    }
}

/** 关系阶段胶囊（原型 `.phase`）。 */
@Composable
private fun PhasePill(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = KnowledgeText.Caption,
        color = Color.White,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
    )
}

/** 「置顶」角标（原型 `.pinned`）。 */
@Composable
private fun PinnedBadge(modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Text(
        text = "置顶",
        style = KnowledgeText.Tiny,
        color = palette.dark,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(palette.card.copy(alpha = 0.92f))
            .padding(horizontal = Spacing.sm, vertical = 2.dp)
    )
}

@Composable
private fun Tag(text: String, foreground: Color, background: Color) {
    Text(
        text = text,
        style = KnowledgeText.Tiny,
        color = foreground,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(background.copy(alpha = 0.7f))
            .padding(horizontal = Spacing.sm, vertical = 2.dp)
    )
}
