package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus

/** 生活切片的类别 → 图标：日常猫、兴趣音符、饮食咖啡、近期日历，其余一律叶子。 */
internal fun lifeIcon(category: String): ImageVector = when (category) {
    "日常" -> LbIcons.Cat
    "兴趣" -> LbIcons.Music
    "饮食" -> LbIcons.Coffee
    "近期" -> LbIcons.Calendar
    else -> LbIcons.Leaf
}

/** 人格小项的图标循环：沟通 / 守时 / 用心 / 靠谱。 */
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

/** 「相处指南」式的小节标题：14dp 强调色图标 + 12sp 粗体标题。 */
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

/** 生活切片：1 条时全宽展示，多条时两列等高网格（使用 heightIn 适配大字号，避免固定高度截断）。 */
@Composable
internal fun LifeGrid(life: List<LifeItem>) {
    if (life.size == 1) {
        LifeTile(
            item = life.first(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp)
        )
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.LIFE_GRID_GAP)
    ) {
        life.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.LIFE_GRID_GAP)
            ) {
                rowItems.forEach { item ->
                    LifeTile(
                        item = item,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = KnowledgeSpec.LIFE_TILE_HEIGHT)
                    )
                }
                if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LifeTile(item: LifeItem, modifier: Modifier) {
    val palette = LoveBrainTheme.colors
    TileBox(modifier = modifier, radius = KnowledgeSpec.LIFE_TILE_RADIUS) {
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

/** 共同记忆列表：连续贯穿全高的时间线竖线 + 日期节点圆点。 */
@Composable
internal fun MemoryList(memories: List<MemoryItem>) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val lineX = 4.dp.toPx()
                val startY = 16.dp.toPx()
                val endY = (size.height - 10.dp.toPx()).coerceAtLeast(startY)
                drawLine(
                    color = palette.line,
                    start = Offset(lineX, startY),
                    end = Offset(lineX, endY),
                    strokeWidth = 1.5.dp.toPx()
                )
            },
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.MEMORY_LIST_GAP)
    ) {
        memories.forEach { MemoryRow(it) }
    }
}

/**
 * 一条共同记忆：左侧节点圆点 + 日期列（对齐全高时间线竖线），右侧点开可展开正文。
 */
@Composable
private fun MemoryRow(memory: MemoryItem) {
    val palette = LoveBrainTheme.colors
    var expanded by rememberSaveable(memory.id) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS),
        label = "memory chevron"
    )
    val cardShape = RoundedCornerShape(KnowledgeSpec.MEMORY_CARD_RADIUS)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.MEMORY_GAP)
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = KnowledgeSpec.MEMORY_DATE_WIDTH + KnowledgeSpec.MEMORY_LEAD + 4.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .padding(start = 1.dp, top = KnowledgeSpec.MEMORY_DATE_TOP + 4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.accent)
            )
            Text(
                text = memory.shortDate,
                style = KnowledgeText.MemoryDate,
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = KnowledgeSpec.MEMORY_LEAD + 4.dp, top = KnowledgeSpec.MEMORY_DATE_TOP, end = 2.dp)
            )
        }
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
            Column(modifier = Modifier.animateContentSize(tween(LoveBrainMotion.COMPONENT_MS))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = memory.title,
                        style = KnowledgeText.MemoryTitle,
                        color = palette.dark,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    memory.status?.let { MemoryStatusPill(it) }
                    KnowledgeIcon(
                        imageVector = LbIcons.ChevronRight,
                        tint = palette.accent,
                        modifier = Modifier
                            .padding(start = KnowledgeSpec.MEMORY_SUMMARY_GAP)
                            .size(KnowledgeSpec.MEMORY_CHEVRON)
                            .rotate(chevronRotation)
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

/** 记忆状态：「计划中 / 已发生 / 已取消」沿用工程既有的语义色；计划中文字温和加深以保障对比度。 */
@Composable
private fun MemoryStatusPill(status: MemoryStatus) {
    val palette = LoveBrainTheme.colors
    val label: String
    val color: Color
    when (status) {
        MemoryStatus.PLANNED -> { label = "计划中"; color = lerp(palette.warning, palette.dark, 0.35f) }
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
