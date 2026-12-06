package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.CatalogKind

/**
 * 图鉴选择器（原型 `.assetgrid` 的 `03` + `04` 终态）：16 型 MBTI（按四大分组）或 12 星座（按黄道序），
 * 3 列、圆角 24 的浅底瓦片 + 64dp 展牌图；「未填写」清空项独占一行。
 *
 * 选值语义是**即时生效**的：点一张即回调 [onPick] 并由调用方决定去留——它只在编辑抽屉内使用，
 * 选中值直接回写草稿，所以不存在「选了没地方落地」的空回调。
 *
 * 不套通用 [KnowledgeSheet]：它叠在编辑抽屉之上，是一个独立的底部面板；遮罩自己接住触摸，不穿透到下层抽屉。
 * `LazyVerticalGrid` 自带滚动，不嵌套在可滚动正文里（嵌套滚动会抢手势）。
 */
@Composable
fun AssetPickerSheet(
    kind: CatalogKind,
    selected: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val palette = LoveBrainTheme.colors
    val entries = KnowledgeCatalog.entries(kind)
    val shape = RoundedCornerShape(topStart = KnowledgeSpec.SHEET_RADIUS, topEnd = KnowledgeSpec.SHEET_RADIUS)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KnowledgeSpec.SCRIM)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
    ) {
        // 与 [KnowledgeSheet] 同一套高度规则：面板高度是上限（原型 `max-height:96%`），并扣掉状态栏安全区
        BoxWithConstraints(modifier = Modifier.fillMaxSize().imePadding()) {
            val sheetMaxHeight = minOf(
                maxHeight * KnowledgeSpec.SHEET_MAX_FRACTION,
                (maxHeight - knowledgeTopInset()).coerceAtLeast(0.dp)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .clip(shape)
                    .background(palette.paper)
                    // 吞掉落在面板自身的点击，绝不下传到遮罩
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .testTag(KnowledgeTags.ASSET_PICKER)
                    .padding(top = KnowledgeSpec.SHEET_PADDING_TOP, start = KnowledgeSpec.SHEET_PADDING_H, end = KnowledgeSpec.SHEET_PADDING_H)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = KnowledgeSpec.GRIP_WIDTH, height = KnowledgeSpec.GRIP_HEIGHT)
                        .clip(RoundedCornerShape(KnowledgeSpec.GRIP_RADIUS))
                        .background(palette.line)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = KnowledgeSpec.GRIP_BOTTOM, bottom = KnowledgeSpec.SHEET_HEAD_BOTTOM),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (kind == CatalogKind.MBTI) "选择人格" else "选择星座",
                            style = KnowledgeText.SheetTitle,
                            color = palette.dark
                        )
                        Text(
                            text = "点击图标即刻应用",
                            style = KnowledgeText.SheetNote,
                            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                            modifier = Modifier.padding(top = KnowledgeSpec.SHEET_NOTE_TOP)
                        )
                    }
                    PressScaleBox(
                        onClick = onDismiss,
                        role = Role.Button,
                        contentDescription = "关闭图鉴",
                        modifier = Modifier.size(KnowledgeSpec.SHEET_CLOSE_SIZE)
                    ) {
                        KnowledgeIcon(
                            imageVector = LbIcons.Close,
                            tint = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                            modifier = Modifier.size(KnowledgeSpec.SHEET_CLOSE_ICON)
                        )
                    }
                }

                // 网格吃掉头部以下的全部高度、自己滚动，不与外层嵌套滚动。图鉴的 16 / 12 项必然超一屏，
                // 所以它撑到高度上限是有意为之；短抽屉按内容收的规则见 [KnowledgeSheet]
                LazyVerticalGrid(
                    columns = GridCells.Fixed(KnowledgeSpec.ASSET_GRID_COLUMNS),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.ASSET_GRID_GAP),
                    verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.ASSET_GRID_GAP)
                ) {
                    // 「未填写」清空项独占一行（原型 `.assetgrid .clearasset{grid-column:1/-1}`）；不带 tag：契约里只有具体图鉴才有 `kb_asset_option_<value>`
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        AssetClearOption(selected = selected == null, onPick = onPick)
                    }
                    items(entries, key = { it.value }) { entry ->
                        AssetOption(
                            entry = entry,
                            // 原型副文取「该类型的中文名」：MBTI 是 title；星座的 title 与主文同为星座名，改取元素
                            subtitle = if (kind == CatalogKind.MBTI) entry.title else entry.note,
                            selected = entry.value == selected,
                            onPick = onPick
                        )
                    }
                }
            }
        }
    }
}

/** 「未填写」清空项：独占一行的一枚瓦片。 */
@Composable
private fun AssetClearOption(selected: Boolean, onPick: (String?) -> Unit) {
    val palette = LoveBrainTheme.colors
    AssetTile(
        selected = selected,
        tag = null,
        label = "未填写",
        onPick = { onPick(null) }
    ) {
        Box(
            modifier = Modifier.size(KnowledgeSpec.ASSET_ART),
            contentAlignment = Alignment.Center
        ) {
            KnowledgeIcon(
                imageVector = LbIcons.Close,
                tint = if (selected) palette.accent else KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                modifier = Modifier.size(KnowledgeSpec.CARD_TITLE_ICON)
            )
        }
        Text(
            text = "未填写",
            style = KnowledgeText.AssetCaption,
            color = if (selected) palette.accent else palette.dark,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = KnowledgeSpec.FIELD_GAP)
        )
    }
}

/**
 * 一枚图鉴瓦片（原型 `.assetgrid button`）：圆角 24 的浅底 + 展牌图 + 名称/说明；选中时 2dp 强调外框。
 *
 * 文字对应原型 `<b>${v}</b><small>${…[0]}</small>`：主文是落盘值，副文是该类型的另一项说明——
 * MBTI 的中文名在 [CatalogEntry.title]（「建筑师」）；星座的主文已是星座名，副文取 [CatalogEntry.note]
 * 里的元素（「火象星座」），否则两行会重复显示同一个星座名。
 * 原画按 `object-fit:contain` 完整放进方格（原型 `04` 的 `!important` 覆写），不裁边。
 */
@Composable
private fun AssetOption(
    entry: CatalogEntry,
    subtitle: String,
    selected: Boolean,
    onPick: (String?) -> Unit
) {
    val palette = LoveBrainTheme.colors
    AssetTile(
        selected = selected,
        tag = "${KnowledgeTags.ASSET_OPTION}${entry.value}",
        label = "${entry.value} $subtitle",
        onPick = { onPick(entry.value) }
    ) {
        KnowledgeAssetImage(
            assetPath = entry.assetPath,
            modifier = Modifier.size(KnowledgeSpec.ASSET_ART),
            contentScale = ContentScale.Fit
        )
        Text(
            text = entry.value,
            style = KnowledgeText.AssetCaption,
            color = if (selected) palette.accent else palette.dark,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = KnowledgeSpec.FIELD_GAP)
        )
        Text(
            text = subtitle,
            style = KnowledgeText.AssetCaption,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 图鉴瓦片的公共外壳。[tag] 落在可点节点上（语义测试按 `kb_asset_option_<value>` 找具体一枚）；
 * [label] 进 contentDescription 供读屏与语义测试定位。
 */
@Composable
private fun AssetTile(
    selected: Boolean,
    tag: String?,
    label: String,
    onPick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.ASSET_OPTION_RADIUS)
    val tagged = if (tag == null) Modifier else Modifier.testTag(tag)
    PressScaleBox(
        onClick = onPick,
        role = Role.RadioButton,
        contentDescription = label,
        modifier = tagged
            .heightIn(min = KnowledgeSpec.ASSET_OPTION_MIN_HEIGHT)
            .clip(shape)
            .background(palette.card.copy(alpha = KnowledgeSpec.ASSET_OPTION_ALPHA))
            .border(
                if (selected) KnowledgeSpec.ASSET_SELECTED_BORDER else KnowledgeSpec.CARD_BORDER_WIDTH,
                if (selected) palette.accent else palette.line,
                shape
            )
            .padding(KnowledgeSpec.ASSET_OPTION_PADDING)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            content()
        }
    }
}
