package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.SupplementItem

/** 详情页内容编辑的入口：每张卡右上角的「编辑」。 */
class DetailEditCallbacks(
    val onEditObservation: () -> Unit,
    val onEditLife: () -> Unit,
    val onEditMemories: () -> Unit,
    val onEditRecent: () -> Unit,
    val onEditInsight: () -> Unit,
    val onEditSupplement: (SupplementItem) -> Unit,
    val onOpenSupplement: (SupplementItem) -> Unit
)

/**
 * Tab「人物」：人格观察 → 生活切片 → 共同记忆。
 * 三张卡统一空态与编辑入口；共同记忆卡里另挂「补充互动」预览（最多 3 条），点一条跳到纪事并定位到它。
 */
@Composable
fun PersonTab(detail: PersonDetail, tone: PersonPalette, edits: DetailEditCallbacks) {
    val palette = LoveBrainTheme.colors

    DetailCard(
        background = KnowledgeSpec.personaHero(palette, tone),
        outline = tone.bg
    ) {
        CardHeader(title = "人格观察", icon = KnowledgeIcons.Spark, onEdit = edits.onEditObservation)
        val observation = detail.observation
        if (observation == null) {
            EmptyBlock("还没有足够的人物观察。", KnowledgeIcons.Spark, "添加观察", edits.onEditObservation)
        } else {
            PersonaBody(
                title = observation.title,
                label = observation.label,
                description = observation.description,
                traits = observation.traits.map { it.label to it.value },
                advice = observation.advice
            )
        }
    }

    DetailCard {
        CardHeader(title = "生活切片", icon = LbIcons.Life, onEdit = edits.onEditLife)
        if (detail.life.isEmpty()) {
            EmptyBlock("把 TA 提过的小事记在这里。", LbIcons.Life, "添加切片", edits.onEditLife)
        } else {
            LifeGrid(detail.life)
        }
    }

    DetailCard {
        CardHeader(title = "共同记忆", icon = LbIcons.Clock, onEdit = edits.onEditMemories)
        if (detail.memories.isEmpty()) {
            EmptyBlock("你们的共同故事，从这里开始。", LbIcons.Clock, "添加记忆", edits.onEditMemories)
        } else {
            MemoryList(detail.memories)
        }
        val preview = sortedSupplements(detail.supplements).take(3)
        if (preview.isNotEmpty()) {
            GuideTitleRow(title = "补充互动", icon = LbIcons.Notebook, modifier = Modifier.padding(top = KnowledgeSpec.SUPP_SECTION_TOP))
            Column(
                modifier = Modifier.padding(top = KnowledgeSpec.SUPP_ITEMS_TOP),
                verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.SUPP_ITEM_GAP)
            ) {
                preview.forEach { item ->
                    SupplementRow(
                        item = item,
                        onEdit = { edits.onEditSupplement(item) },
                        onOpen = { edits.onOpenSupplement(item) }
                    )
                }
            }
        }
    }
}

/** 人格观察卡的正文：衬线标题 + 行内标签、摘要、小项（1 条全宽/多条双列）、相处指南。 */
@Composable
private fun PersonaBody(title: String, label: String, description: String, traits: List<Pair<String, String>>, advice: String) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.PERSONA_TITLE_TOP, bottom = KnowledgeSpec.PERSONA_TITLE_BOTTOM),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(title, style = KnowledgeText.PersonaTitle, color = palette.dark, modifier = Modifier.weight(1f, fill = false))
        if (label.isNotBlank()) {
            val labelShape = RoundedCornerShape(KnowledgeSpec.PERSONA_INLINE_RADIUS)
            Text(
                text = label,
                style = KnowledgeText.PersonaInline,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = KnowledgeSpec.PERSONA_INLINE_START)
                    .clip(labelShape)
                    .background(palette.soft)
                    .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, labelShape)
                    .padding(horizontal = KnowledgeSpec.PERSONA_INLINE_PADDING_H, vertical = KnowledgeSpec.PERSONA_INLINE_PADDING_V)
            )
        }
    }
    ExpandableText(text = description, limit = 40)
    if (traits.isNotEmpty()) {
        TraitGrid(traits)
    }
    if (advice.isNotBlank()) {
        Guide(advice)
    }
}

/** 人格小项：1 条时全宽展示，多条时双列网格。 */
@Composable
private fun TraitGrid(traits: List<Pair<String, String>>) {
    val visible = traits.take(4)
    if (visible.size == 1) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = KnowledgeSpec.INFO_GRID_MARGIN)) {
            TraitPill(
                index = 0,
                label = visible[0].first,
                value = visible[0].second,
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }
    Column(
        modifier = Modifier.padding(vertical = KnowledgeSpec.INFO_GRID_MARGIN),
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.INFO_GRID_GAP)
    ) {
        visible.withIndex().chunked(2).forEach { rowItems ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.INFO_GRID_GAP)) {
                rowItems.forEach { (index, trait) ->
                    TraitPill(
                        index = index,
                        label = trait.first,
                        value = trait.second,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TraitPill(index: Int, label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val pillShape = RoundedCornerShape(KnowledgeSpec.INFO_PILL_RADIUS)
    Row(
        modifier = modifier
            .clip(pillShape)
            .background(palette.paper)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, pillShape)
            .padding(KnowledgeSpec.INFO_PILL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.INFO_PILL_GAP)
    ) {
        Box(
            modifier = Modifier
                .size(KnowledgeSpec.TRAIT_GLYPH)
                .clip(RoundedCornerShape(KnowledgeSpec.TRAIT_GLYPH_RADIUS))
                .background(KnowledgeSpec.traitGlyphPlate(palette)),
            contentAlignment = Alignment.Center
        ) {
            KnowledgeIcon(
                imageVector = traitIcon(index),
                tint = palette.accent,
                modifier = Modifier.size(KnowledgeSpec.TRAIT_GLYPH_ICON)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = KnowledgeText.TraitLabel, color = KnowledgeInk.ink(palette, KnowledgeInk.SUB), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = KnowledgeText.TraitValue, color = palette.dark)
        }
    }
}

/** 「相处指南」柔色框。 */
@Composable
private fun Guide(advice: String) {
    TileBox(modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.GUIDE_TOP), radius = KnowledgeSpec.GUIDE_RADIUS) {
        Column(modifier = Modifier.padding(KnowledgeSpec.GUIDE_PADDING)) {
            GuideTitleRow(title = "相处指南", icon = KnowledgeIcons.Spark)
            ExpandableText(text = advice, limit = 44, modifier = Modifier.padding(top = KnowledgeSpec.GUIDE_TITLE_BOTTOM))
        }
    }
}
