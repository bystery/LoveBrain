package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import kotlin.math.roundToInt

/**
 * 详情页纸色顶栏：48 / 1fr / 48 三栏网格——
 * 左返回、中标题「人物志」、右「更多」，去掉多余全宽硬线，保持干净纸面通顶。
 */
@Composable
internal fun DetailTopBar(onBack: () -> Unit, onManage: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.paper)
            .padding(top = knowledgeTopInset()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = KnowledgeSpec.CONTENT_MAX_WIDTH)
                .fillMaxWidth()
                .height(KnowledgeSpec.TOP_BAR_HEIGHT)
                .padding(horizontal = KnowledgeSpec.TOP_BAR_HORIZONTAL),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(label = "返回知识库", icon = LbIcons.Back, onClick = onBack, side = KnowledgeSpec.TOP_BAR_SIDE, iconSize = KnowledgeSpec.TOP_BAR_ICON)
            Text(
                text = "人物志",
                style = KnowledgeText.TopBarTitle,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center
            )
            IconButton(label = "人物管理", icon = LbIcons.More, onClick = onManage, side = KnowledgeSpec.TOP_BAR_SIDE, iconSize = KnowledgeSpec.TOP_BAR_ICON)
        }
    }
}

/** Tab 轨在滚动内容里的自然顶边（不含滚动偏移）。布局阶段写入、放置阶段读取，刻意不用快照状态：它不该触发重组。 */
private class StickyTop {
    var y: Float = 0f
}

/**
 * 让滚动内容里的一个子节点吸在滚动容器顶部——CSS `position:sticky;top:0` 的逐字等价。
 *
 * 只改放置位置、不改文档流：节点照常占据它在内容里的位置，所以上方的封面与下方的面板都按原样排布，
 * 滚动定位（`performScrollTo`）与语义树不受影响。
 *
 * 自然顶边由 [Modifier.onPlaced] 记进 [anchor]：它与滚动值同属「滚动内容」坐标系，可以直接相减。
 * 放置块里的 y 是相对父容器已排位置的**局部**偏移。父容器自己已经把内容整体上移了 scroll，
 * 所以节点滚过顶部多少（`scroll - anchor.y`），就要向下补回多少才能钉在视口顶：符号是加，不是减——
 * 写成减等于把滚动量算了两遍，轨道会以两倍速飞出屏幕。
 * 平移在放置阶段完成，滚动时只重跑放置，不触发重组。
 *
 * 层级不在这里管：放置块的 zIndex 只作用于自己这一个 placeable，管不到兄弟节点之间的遮挡，
 * 那是调用方挂在[Modifier.zIndex]上的事。
 */
@Composable
private fun rememberStickyTop(): StickyTop = remember { StickyTop() }

private fun Modifier.stickyWithin(scrollState: ScrollState, anchor: StickyTop): Modifier = this
    .onPlaced { anchor.y = it.positionInParent().y }
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val pinnedBy = (scrollState.value - anchor.y).coerceAtLeast(0f)
            // `placeRelative` 只有整数位置的重载（Offset / IntOffset 在 JVM 上同被打包成 long，但此处收的是 IntOffset）
            placeable.placeRelative(x = 0, y = pinnedBy.roundToInt())
        }
    }

/** 一个 Tab：图标 + 文案，使用各页签固定图标映射。 */
internal data class DetailTabChip(val tab: KnowledgeTab, val label: String, val icon: ImageVector)

internal val DETAIL_TABS = listOf(
    DetailTabChip(KnowledgeTab.PERSON, "人物", LbIcons.Person),
    DetailTabChip(KnowledgeTab.RELATE, "相处", LbIcons.Heart),
    DetailTabChip(KnowledgeTab.RECORD, "纪事", LbIcons.Notebook)
)

/**
 * Tab 轨道：纸色实底，三枚等宽胶囊共享底部弹簧滑块。
 * 未选中槽位是柔色底 + 描边；选中药丸以弹簧平滑滑到目标槽位，图标与文字色柔和渐变。
 *
 * 吸顶效果由两部分组成：
 * [stickyWithin] 负责把滚过顶部的轨道平移回来；[Modifier.zIndex] 负责层级——它必须挂在轨道对父容器暴露的
 * 链上才管得到兄弟节点，否则后画的面板会盖住吸住的轨道并抢走它的点击。
 *
 * 根容器自己吃掉落在轨道上的触摸（无涟漪）：胶囊之间、轨道上下都留有空白，
 * 不拦的话这些缝隙会穿透到正在下方滚过的卡片上。
 */
@Composable
internal fun DetailTabRail(
    selected: KnowledgeTab,
    onSelect: (KnowledgeTab) -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState
) {
    val palette = LoveBrainTheme.colors
    val stickyTop = rememberStickyTop()
    val selectedIndex = DETAIL_TABS.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
    val shape = RoundedCornerShape(KnowledgeSpec.TAB_HEIGHT / 2)
    // 仅在吸顶状态跨越 0 边界时触发重组，滚动过程零额外重组
    val scrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
    Column(
        modifier = modifier
            .zIndex(1f)
            .fillMaxWidth()
            .stickyWithin(scrollState, stickyTop)
            .background(palette.paper)
            // Why 吞掉落在轨道自身的点击：不加这一层，点胶囊间的缝隙会下传到下方滚过的卡片
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .testTag(KnowledgeTags.TAB_RAIL)
            .padding(top = KnowledgeSpec.TAB_RAIL_TOP)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = KnowledgeSpec.TAB_RAIL_HORIZONTAL,
                    end = KnowledgeSpec.TAB_RAIL_HORIZONTAL,
                    top = KnowledgeSpec.TAB_RAIL_PADDING_TOP,
                    bottom = KnowledgeSpec.TAB_RAIL_BOTTOM
                )
        ) {
            val gapCount = (DETAIL_TABS.size - 1).coerceAtLeast(0)
            val tabWidth = (maxWidth - KnowledgeSpec.TAB_GAP * gapCount) / DETAIL_TABS.size
            val slotWidth = tabWidth + KnowledgeSpec.TAB_GAP
            val indicatorOffset by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
                label = "detailTabIndicator"
            )
            // 底层未选中槽位
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TAB_GAP)
            ) {
                DETAIL_TABS.forEach { _ ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = KnowledgeSpec.TAB_HEIGHT)
                            .clip(shape)
                            .background(palette.soft)
                            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
                    )
                }
            }
            // 共享选中药丸滑块（与底层槽位精确 1:1 对齐）
            Box(
                modifier = Modifier
                    .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                    .width(tabWidth)
                    .heightIn(min = KnowledgeSpec.TAB_HEIGHT)
                    .clip(shape)
                    .background(palette.accent)
            )
            // 顶层交互与图标文案（Row 默认 IntrinsicSize.Max 会对齐药丸滑块实测高度）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TAB_GAP)
            ) {
                DETAIL_TABS.forEach { chip ->
                    TabPill(
                        chip = chip,
                        selected = chip.tab == selected,
                        onClick = { onSelect(chip.tab) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        if (scrolled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(KnowledgeSpec.CARD_BORDER_WIDTH)
                    .background(palette.line.copy(alpha = 0.7f))
            )
        }
    }
}

@Composable
private fun TabPill(chip: DetailTabChip, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.TAB_HEIGHT / 2)
    // 色彩与药丸滑块同步快切，避免药丸到位后深底深字出现低对比窗口
    val inkColor by animateColorAsState(
        targetValue = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.accent,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 500f),
        label = "tab ink"
    )
    PressScaleBox(
        onClick = onClick,
        role = Role.Tab,
        modifier = modifier
            .heightIn(min = KnowledgeSpec.TAB_HEIGHT)
            .clip(shape)
            .testTag("${KnowledgeTags.TAB_CHIP}${chip.tab.name}")
            .semantics { this.selected = selected }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KnowledgeSpec.TAB_PADDING_H, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            KnowledgeIcon(
                imageVector = chip.icon,
                tint = inkColor,
                modifier = Modifier.size(KnowledgeSpec.TAB_ICON)
            )
            Box(modifier = Modifier.width(KnowledgeSpec.TAB_LABEL_GAP))
            Text(
                text = chip.label,
                style = KnowledgeText.TabLabel,
                color = inkColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
