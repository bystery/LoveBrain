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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.CatalogKind

/**
 * 图鉴选择器：16 型 MBTI 或 12 星座，3 列瓦片 + 「未填写」清空项。
 * 点选即刻回调 [onPick] 并即时落库保存；大屏宽度约束、48dp 关闭热区与进场动效与 [KnowledgeSheet] 对齐。
 */
@Composable
fun AssetPickerSheet(
    kind: CatalogKind,
    selected: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    // 复用 KnowledgeDrawerLayer 提供的退场态：退场中禁返回、禁遮罩与关闭钮，动画尊重减少动态效果设置。
    val drawerActive = LocalKnowledgeDrawerMotion.current?.active != false
    val canDismiss = drawerActive
    BackHandler(enabled = drawerActive) { if (canDismiss) onDismiss() }
    val palette = LoveBrainTheme.colors
    val entries = KnowledgeCatalog.entries(kind)
    val shape = RoundedCornerShape(topStart = KnowledgeSpec.SHEET_RADIUS, topEnd = KnowledgeSpec.SHEET_RADIUS)

    Box(
        modifier = Modifier.fillMaxSize()
            .testTag(KnowledgeTags.SCRIM)
            .then(if (drawerActive) Modifier else Modifier.clearAndSetSemantics { })
    ) {
        Box(
            Modifier.matchParentSize().knowledgeScrimMotion().background(KnowledgeSpec.SCRIM)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (canDismiss) onDismiss() }
                )
        )
        BoxWithConstraints(modifier = Modifier.fillMaxSize().imePadding()) {
            val sheetMaxHeight = minOf(
                maxHeight * KnowledgeSpec.SHEET_MAX_FRACTION,
                (maxHeight - knowledgeTopInset()).coerceAtLeast(0.dp)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = KnowledgeSpec.SHEET_MAX_WIDTH)
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .knowledgePanelMotion()
                    .clip(shape)
                    .background(palette.paper)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .testTag(KnowledgeTags.ASSET_PICKER)
                    .padding(top = KnowledgeSpec.SHEET_PADDING_TOP, start = KnowledgeSpec.SHEET_PADDING_H, end = KnowledgeSpec.SHEET_PADDING_H, bottom = KnowledgeSpec.SHEET_PADDING_BOTTOM)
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
                            text = "点击图标即刻保存",
                            style = KnowledgeText.SheetNote,
                            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                            modifier = Modifier.padding(top = KnowledgeSpec.SHEET_NOTE_TOP)
                        )
                    }
                    PressScaleBox(
                        onClick = onDismiss,
                        enabled = canDismiss,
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

                LazyVerticalGrid(
                    columns = GridCells.Fixed(KnowledgeSpec.ASSET_GRID_COLUMNS),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.ASSET_GRID_GAP),
                    verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.ASSET_GRID_GAP)
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        AssetClearOption(selected = selected == null, onPick = onPick)
                    }
                    items(entries, key = { it.value }) { entry ->
                        AssetOption(
                            entry = entry,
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
        selected = selected,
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
