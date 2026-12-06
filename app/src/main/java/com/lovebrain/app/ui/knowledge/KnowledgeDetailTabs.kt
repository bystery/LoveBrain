package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight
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

/** Tab 1「人物」：人格观察 / 生活切片 / 共同记忆 / 最近 3 条补充互动。 */
@Composable
fun PersonTab(detail: PersonDetail, tone: PersonPalette, edits: DetailEditCallbacks) {
    val palette = LoveBrainTheme.colors

    DetailCard {
        CardHeader("人格观察", onEdit = edits.onEditObservation)
        val observation = detail.observation
        if (observation == null) {
            EmptyBlock("还没有足够的人物观察。", "添加观察", edits.onEditObservation)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(observation.title, style = KnowledgeText.PageTitle, color = palette.dark, modifier = Modifier.weight(1f))
                if (observation.label.isNotBlank()) {
                    Text(
                        observation.label,
                        style = KnowledgeText.Caption,
                        color = tone.ink,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(tone.light.copy(alpha = 0.6f))
                            .padding(horizontal = Spacing.sm, vertical = 2.dp)
                    )
                }
            }
            ExpandableText(observation.description, limit = 40)
            if (observation.traits.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.sm))
                observation.traits.take(4).forEach { trait ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.xs)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.soft)
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    ) {
                        Column {
                            Text(trait.label, style = KnowledgeText.Caption, color = palette.textSecondary)
                            Text(trait.value, style = KnowledgeText.Body.copy(fontWeight = FontWeight.Medium), color = palette.dark)
                        }
                    }
                }
            }
            if (observation.advice.isNotBlank()) {
                Spacer(Modifier.height(Spacing.sm))
                Text("相处指南", style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.dark)
                ExpandableText(observation.advice, limit = 44)
            }
        }
    }

    DetailCard {
        CardHeader("生活切片", onEdit = edits.onEditLife)
        if (detail.life.isEmpty()) {
            EmptyBlock("把 TA 提过的小事记在这里。", "添加记录", edits.onEditLife)
        } else {
            LifeGrid(detail.life)
        }
    }

    DetailCard {
        CardHeader("共同记忆", onEdit = edits.onEditMemories)
        if (detail.memories.isEmpty()) {
            EmptyBlock("你们的共同故事，从这里开始。", "添加记忆", edits.onEditMemories)
        } else {
            detail.memories.forEach { MemoryRow(it, tone) }
        }
        val preview = sortedSupplements(detail.supplements).take(3)
        if (preview.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.md))
            Text("补充互动", style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.dark)
            Spacer(Modifier.height(Spacing.xs))
            preview.forEach { item ->
                SupplementRow(
                    item,
                    onEdit = { edits.onEditSupplement(item) },
                    onOpen = { edits.onOpenSupplement(item) }
                )
            }
        }
    }
}

/** 生活切片双列网格：`[类别] 内容`。 */
@Composable
private fun LifeGrid(life: List<LifeItem>) {
    val palette = LoveBrainTheme.colors
    life.chunked(2).forEach { rowItems ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            rowItems.forEach { item ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(palette.soft)
                        .padding(Spacing.md)
                ) {
                    Text(item.category, style = KnowledgeText.Caption, color = palette.accent)
                    Spacer(Modifier.height(2.dp))
                    Text(item.content, style = KnowledgeText.Body, color = palette.dark, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            // 奇数条时补一个空位，保持双列对齐
            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** 共同记忆：`MM.DD` + 标题 + 展开正文 + 状态徽标。 */
@Composable
private fun MemoryRow(memory: MemoryItem, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    var expanded by rememberSaveable(memory.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.sm)
            .clip(RoundedCornerShape(13.dp))
            .background(palette.soft)
            .clickable { expanded = !expanded }
            .padding(Spacing.md)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(memory.shortDate, style = KnowledgeText.Caption, color = palette.accent)
                Spacer(Modifier.size(Spacing.sm))
                Text(memory.title, style = KnowledgeText.Body.copy(fontWeight = FontWeight.Medium), color = palette.dark, modifier = Modifier.weight(1f))
                memory.status?.let { status ->
                    StatusBadge(status, tone)
                }
            }
            if (expanded && memory.content.isNotBlank()) {
                Spacer(Modifier.height(Spacing.xs))
                Text(memory.content, style = KnowledgeText.Body, color = palette.textSecondary)
            }
        }
    }
}

@Composable
private fun StatusBadge(status: MemoryStatus, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    val label = when (status) {
        MemoryStatus.PLANNED -> "计划中"
        MemoryStatus.OCCURRED -> "已发生"
        MemoryStatus.CANCELLED -> "已取消"
    }
    val color = when (status) {
        MemoryStatus.PLANNED -> palette.warning
        MemoryStatus.OCCURRED -> palette.success
        MemoryStatus.CANCELLED -> palette.textHint
    }
    Text(
        label,
        style = KnowledgeText.Tiny,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = Spacing.sm, vertical = 2.dp)
    )
}

/** Tab 2「相处」：趋势图 / 近期观察 / 最近状态。 */
@Composable
fun RelateTab(detail: PersonDetail, tone: PersonPalette, edits: DetailEditCallbacks) {
    val palette = LoveBrainTheme.colors

    DetailCard {
        Text(
            detail.insight?.title ?: "等待更多互动",
            style = KnowledgeText.PageTitle,
            color = palette.dark,
            modifier = Modifier.padding(bottom = Spacing.sm)
        )
        TrendChart(trend = detail.trend)
        Spacer(Modifier.height(Spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("近期观察", style = KnowledgeText.SectionTitle, color = palette.dark)
            PressScaleBox(onClick = edits.onEditInsight) { Text("编辑", style = KnowledgeText.Small, color = palette.accent) }
        }
        val insight: RelationshipInsight? = detail.insight
        if (insight == null) {
            Text("暂无近期观察。", style = KnowledgeText.Body, color = palette.textSecondary)
        } else {
            ExpandableText(insight.description, limit = 44)
        }
    }

    DetailCard {
        CardHeader("最近状态", onEdit = edits.onEditRecent)
        val recent: RecentStatus? = detail.recent
        if (recent == null) {
            EmptyBlock("暂无近期状态。", "添加状态", edits.onEditRecent)
        } else {
            Text(recent.title, style = KnowledgeText.PageTitle, color = palette.dark)
            if (recent.highlights.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    recent.highlights.take(4).forEachIndexed { index, highlight ->
                        val dot = listOf(palette.accent, palette.warning, palette.success, tone.tone)[index % 4]
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.soft)
                                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                            Spacer(Modifier.size(Spacing.xs))
                            Text(highlight, style = KnowledgeText.Caption, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.xs))
            ExpandableText(recent.description, limit = 40)
        }
    }
}
