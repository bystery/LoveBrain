package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(KnowledgeSpec.SHEET_MAX_FRACTION)
                .clip(shape)
                .background(palette.paper)
                // 吞掉落在面板自身的点击，绝不下传到遮罩
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .testTag(KnowledgeTags.ASSET_PICKER)
                .padding(top = KnowledgeSpec.SHEET_PADDING_TOP, start = KnowledgeSpec.SHEET_PADDING_H, end = KnowledgeSpec.SHEET_PADDING_H)
                .navigationBarsPadding()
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

            // 抽屉正文本身可滚动，这里用固定高度 + 自带滚动的网格，两层滚动区不嵌套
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
                        value = entry.value,
                        title = entry.title,
                        assetPath = entry.assetPath,
                        selected = entry.value == selected,
                        label = if (kind == CatalogKind.MBTI) entry.value else entry.title,
                        onPick = onPick
                    )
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

/** 一枚图鉴瓦片（原型 `.assetgrid button`）：圆角 24 的浅底 + 展牌图 + 名称/说明；选中时 2dp 强调外框。 */
@Composable
private fun AssetOption(
    value: String,
    title: String,
    assetPath: String,
    selected: Boolean,
    label: String,
    onPick: (String?) -> Unit
) {
    val palette = LoveBrainTheme.colors
    AssetTile(
        selected = selected,
        tag = "${KnowledgeTags.ASSET_OPTION}$value",
        label = "$title $value",
        onPick = { onPick(value) }
    ) {
        KnowledgeAssetImage(assetPath = assetPath, modifier = Modifier.size(KnowledgeSpec.ASSET_ART))
        Text(
            text = label,
            style = KnowledgeText.AssetCaption,
            color = if (selected) palette.accent else palette.dark,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = KnowledgeSpec.FIELD_GAP)
        )
        Text(
            text = title.take(4),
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
