package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.KnowledgeTab

/**
 * 详情页纸色顶栏（原型 `.topline`，终态见 `05-cover-alignment.css`）：36 / 1fr / 36 三栏网格——
 * 左返回、中标题「人物志」、右「更多」，下方 1dp 分割线。纸色实底通到状态栏，状态栏图标用深色。
 */
@Composable
internal fun DetailTopBar(onBack: () -> Unit, onManage: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.paper)
            .padding(top = knowledgeTopInset())
    ) {
        Row(
            modifier = Modifier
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(KnowledgeSpec.TOP_BAR_LINE_HEIGHT)
                .background(palette.line)
        )
    }
}

/** 一个 Tab：图标 + 文案。图标与文案的映射是原型 `dicon(i)` 的固定搭配。 */
internal data class DetailTabChip(val tab: KnowledgeTab, val label: String, val icon: ImageVector)

internal val DETAIL_TABS = listOf(
    DetailTabChip(KnowledgeTab.PERSON, "人物", LbIcons.Person),
    DetailTabChip(KnowledgeTab.RELATE, "相处", LbIcons.Heart),
    DetailTabChip(KnowledgeTab.RECORD, "纪事", LbIcons.Notebook)
)

/**
 * Tab 轨道（原型 `.tabrail`）：纸色实底、下沿 1dp 分割线，三颗等宽胶囊。
 * 未选中是柔色底 + 描边 + 强调色字；选中是强调色实底 + 白字。原型是 `position:sticky`，
 * 这里放在滚动容器之外、内容之上，效果等价且不需要嵌套滚动。
 */
@Composable
internal fun DetailTabRail(selected: KnowledgeTab, onSelect: (KnowledgeTab) -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.paper)
            .testTag(KnowledgeTags.TAB_RAIL)
            .padding(top = KnowledgeSpec.TAB_RAIL_TOP)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = KnowledgeSpec.TAB_RAIL_HORIZONTAL,
                    end = KnowledgeSpec.TAB_RAIL_HORIZONTAL,
                    top = KnowledgeSpec.TAB_RAIL_PADDING_TOP,
                    bottom = KnowledgeSpec.TAB_RAIL_BOTTOM
                ),
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TAB_GAP)
        ) {
            DETAIL_TABS.forEach { chip ->
                TabPill(chip = chip, selected = chip.tab == selected, onClick = { onSelect(chip.tab) }, modifier = Modifier.weight(1f))
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(KnowledgeSpec.TOP_BAR_LINE_HEIGHT)
                .background(palette.line)
        )
    }
}

@Composable
private fun TabPill(chip: DetailTabChip, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.TAB_HEIGHT / 2)
    PressScaleBox(
        onClick = onClick,
        role = Role.Tab,
        modifier = modifier
            .height(KnowledgeSpec.TAB_HEIGHT)
            .clip(shape)
            .background(if (selected) palette.accent else palette.soft)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .testTag("${KnowledgeTags.TAB_CHIP}${chip.tab.name}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = KnowledgeSpec.TAB_PADDING_H),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.TAB_LABEL_GAP)
        ) {
            KnowledgeIcon(
                imageVector = chip.icon,
                tint = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.accent,
                modifier = Modifier.size(KnowledgeSpec.TAB_ICON)
            )
            Text(
                text = chip.label,
                style = KnowledgeText.TabLabel,
                color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.accent,
                maxLines = 1
            )
        }
    }
}
