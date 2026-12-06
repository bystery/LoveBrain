package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus

/** 原型里生活切片的类别 → 图标：日常猫、兴趣音符、饮食咖啡、近期日历，其余一律叶子。 */
internal fun lifeIcon(category: String): ImageVector = when (category) {
    "日常" -> LbIcons.Cat
    "兴趣" -> LbIcons.Music
    "饮食" -> LbIcons.Coffee
    "近期" -> LbIcons.Calendar
    else -> LbIcons.Leaf
}

/** 原型里人格小项的图标循环：沟通 / 守时 / 用心 / 靠谱。 */
internal fun traitIcon(index: Int): ImageVector = when (index % 4) {
    0 -> KnowledgeIcons.Chat
    1 -> LbIcons.Clock
    2 -> LbIcons.Heart
    else -> LbIcons.Shield
}

/** 柔色容器：卡内的小块（磁贴、指南框、状态标签、补充条目）共用 `color-mix(card 48%, soft)`。 */
@Composable
internal fun TileBox(modifier: Modifier, radius: Dp, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
    ) {
        content()
    }
}

/** 「相处指南」式的小节标题（原型 `.guidetitle`）：14dp 强调色图标 + 12sp 粗体标题。 */
@Composable
internal fun GuideTitleRow(title: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.GUIDE_TITLE_GAP)
    ) {
        KnowledgeIcon(imageVector = icon, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.GUIDE_ICON))
        Text(title, style = KnowledgeText.GuideTitle, color = palette.accent)
    }
}

/** 生活切片：两列等高磁贴（原型 `.lifegrid` / `.lifetile`），112dp 高，类别图标随文字走。 */
@Composable
internal fun LifeGrid(life: List<LifeItem>) {
    val palette = LoveBrainTheme.colors
    life.chunked(2).forEach { rowItems ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = KnowledgeSpec.LIFE_GRID_GAP),
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.LIFE_GRID_GAP)
        ) {
            rowItems.forEach { item ->
                TileBox(modifier = Modifier.weight(1f).height(KnowledgeSpec.LIFE_TILE_HEIGHT), radius = KnowledgeSpec.LIFE_TILE_RADIUS) {
                    Column(modifier = Modifier.padding(KnowledgeSpec.LIFE_TILE_PADDING)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.LIFE_KEY_GAP)
                        ) {
                            KnowledgeIcon(imageVector = lifeIcon(item.category), tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.LIFE_KEY_ICON))
                            Text(item.category, style = KnowledgeText.LifeKey, color = KnowledgeInk.ink(palette, KnowledgeInk.SUB), maxLines = 1)
                        }
                        Text(
                            text = item.content,
                            style = KnowledgeText.LifeValue,
                            color = palette.dark,
                            modifier = Modifier.padding(top = KnowledgeSpec.LIFE_KEY_BOTTOM),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            // 奇数条时补一个空位，保持双列对齐
            if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
        }
    }
}

/** 共同记忆列表（原型 `.memoryList`）。 */
@Composable
internal fun MemoryList(memories: List<MemoryItem>) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.MEMORY_LIST_GAP)
    ) {
        memories.forEach { MemoryRow(it) }
    }
}

/**
 * 一条共同记忆（原型 `.memoryItem` + `.memoryCard`）：左侧 1dp 竖线 + 日期列，右侧是点开才展开正文的卡。
 * 箭头随展开转 90°——原型没有过渡动画，这里也直接切。
 */
@Composable
private fun MemoryRow(memory: MemoryItem) {
    val palette = LoveBrainTheme.colors
    var expanded by rememberSaveable(memory.id) { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(KnowledgeSpec.MEMORY_CARD_RADIUS)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.MEMORY_GAP)) {
        val lead = KnowledgeSpec.MEMORY_DATE_WIDTH + KnowledgeSpec.MEMORY_LEAD
        Text(
            text = memory.shortDate,
            style = KnowledgeText.MemoryDate,
            color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
            modifier = Modifier
                .width(lead)
                // 原型 `border-left:1px solid var(--line); padding-left:9px`：竖线画在日期列的左缘
                .drawBehind {
                    drawLine(palette.line, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
                }
                .padding(start = KnowledgeSpec.MEMORY_LEAD, top = KnowledgeSpec.MEMORY_DATE_TOP)
        )
        PressScaleBox(
            onClick = { expanded = !expanded },
            role = Role.Button,
            modifier = Modifier
                .weight(1f)
                .clip(cardShape)
                .background(palette.card)
                .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, cardShape)
                .padding(horizontal = KnowledgeSpec.MEMORY_CARD_PADDING_H, vertical = KnowledgeSpec.MEMORY_CARD_PADDING_V)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = memory.title,
                        style = KnowledgeText.MemoryTitle,
                        color = palette.dark,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    memory.status?.let { MemoryStatusPill(it) }
                    KnowledgeIcon(
                        imageVector = LbIcons.ChevronRight,
                        tint = palette.accent,
                        modifier = Modifier
                            .padding(start = KnowledgeSpec.MEMORY_SUMMARY_GAP)
                            .size(KnowledgeSpec.MEMORY_CHEVRON)
                            .rotate(if (expanded) 90f else 0f)
                    )
                }
                if (expanded && memory.content.isNotBlank()) {
                    Text(
                        text = memory.content,
                        style = KnowledgeText.MemoryBody,
                        color = KnowledgeInk.ink(palette, KnowledgeInk.BODY),
                        modifier = Modifier.padding(top = KnowledgeSpec.MEMORY_BODY_TOP)
                    )
                }
            }
        }
    }
}

/** 记忆状态：原型没有这枚标签；数据模型里有「计划中 / 已发生 / 已取消」，沿用工程既有的语义色。 */
@Composable
private fun MemoryStatusPill(status: MemoryStatus) {
    val palette = LoveBrainTheme.colors
    val label: String
    val color: Color
    when (status) {
        MemoryStatus.PLANNED -> { label = "计划中"; color = palette.warning }
        MemoryStatus.OCCURRED -> { label = "已发生"; color = palette.success }
        MemoryStatus.CANCELLED -> { label = "已取消"; color = palette.textHint }
    }
    Text(
        text = label,
        style = KnowledgeText.ChatTime,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .padding(start = KnowledgeSpec.MEMORY_SUMMARY_GAP)
            .clip(RoundedCornerShape(KnowledgeSpec.STATE_CHIP_RADIUS))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = KnowledgeSpec.STATE_CHIP_PADDING_H, vertical = 2.dp)
    )
}
