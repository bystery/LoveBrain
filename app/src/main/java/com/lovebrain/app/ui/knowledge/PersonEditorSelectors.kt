package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.domain.prompt.AssetRegistry

/**
 * 头像轨道（原型 `08-avatar-rail` 终态）：一屏 4 列 × 2 行、列优先的瓦片网格，74dp 高、9 圆角；
 * 12 张立绘 + 末尾一格「上传照片」共 13 格，横向溢出滚动。
 *
 * 必须是横向滚动的 `Row`：语义测试断言「上传照片」在滚动容器里且初始不可见。
 * 选中格用 2dp 强调描边、未选用 1dp 细线，内边距随之 2 / 3，单元外尺寸不变。
 */
@Composable
internal fun AvatarRail(
    selected: Int,
    photoSet: Boolean,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onUpload: () -> Unit
) {
    // 列宽 = (轨道宽 − 3 个列间距) / 4，与原型 `grid-auto-columns:calc((100% - 21px)/4)` 一致
    val trackWidth = LocalConfiguration.current.screenWidthDp - (KnowledgeSpec.SHEET_PADDING_H * 2).value
    val tileWidth = (trackWidth - KnowledgeSpec.AVATAR_TILE_GAP.value * (KnowledgeSpec.AVATAR_RAIL_COLUMNS - 1)) / KnowledgeSpec.AVATAR_RAIL_COLUMNS
    val columnHeight = KnowledgeSpec.AVATAR_TILE_HEIGHT * KnowledgeSpec.AVATAR_RAIL_ROWS + KnowledgeSpec.AVATAR_TILE_GAP
    val columnModifier = Modifier.width(tileWidth.dp).height(columnHeight)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(bottom = KnowledgeSpec.AVATAR_RAIL_PAD_BOTTOM),
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.AVATAR_TILE_GAP)
    ) {
        AssetRegistry.ROLE_AVATAR_PATHS.indices.toList().chunked(KnowledgeSpec.AVATAR_RAIL_ROWS).forEach { column ->
            Column(
                modifier = columnModifier,
                verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.AVATAR_TILE_GAP)
            ) {
                column.forEach { index ->
                    AvatarTile(
                        selected = index == selected && !photoSet,
                        enabled = enabled,
                        label = "默认头像 ${index + 1}",
                        onClick = { onSelect(index) }
                    ) {
                        RoleAvatar(
                            avatarIndex = index,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(KnowledgeSpec.AVATAR_PORTRAIT_RADIUS))
                        )
                    }
                }
            }
        }
        // 上传格在末尾那一列的顶行：初始不可见，右滑才露出来
        Column(modifier = columnModifier, verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.AVATAR_TILE_GAP)) {
            AvatarTile(selected = photoSet, enabled = enabled, label = "上传照片", onClick = onUpload) {
                // 原型这里是 19px 的字符「＋」；App 一律用矢量图标，不用字符冒充图标
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.SWATCH_NAME_TOP, Alignment.CenterVertically)
                ) {
                    KnowledgeIcon(
                        imageVector = LbIcons.Plus,
                        tint = LoveBrainTheme.colors.accent,
                        modifier = Modifier.size(KnowledgeSpec.AVATAR_UPLOAD_ICON)
                    )
                    Text(
                        text = if (photoSet) "已选" else "照片",
                        style = KnowledgeSpec.AVATAR_UPLOAD_TEXT,
                        color = KnowledgeInk.ink(LoveBrainTheme.colors, KnowledgeInk.MUTED)
                    )
                }
            }
        }
    }
}

/** 一格头像瓦片（原型 `.avatar-choice`）：描边 + 内边距随选中态在 1/3 与 2/2 间切换，外尺寸不变。 */
@Composable
private fun AvatarTile(
    selected: Boolean,
    enabled: Boolean,
    label: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.AVATAR_TILE_RADIUS)
    val edge = if (selected) KnowledgeSpec.AVATAR_CHOSEN_BORDER else KnowledgeSpec.AVATAR_TILE_BORDER
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.RadioButton,
        contentDescription = label,
        modifier = Modifier
            .fillMaxWidth()
            .height(KnowledgeSpec.AVATAR_TILE_HEIGHT)
            .clip(shape)
            .background(palette.card)
            .border(edge, if (selected) palette.accent else palette.line, shape)
            .padding(edge + if (selected) 0.dp else 2.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

/** 6 套人物配色（原型 `.swatches`）：每枚是 29dp 渐变圆点 + 名称；选中时外圈变强调色并打勾。 */
@Composable
internal fun PaletteSwatches(selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.SWATCH_GAP)
    ) {
        LoveBrainDesignTokens.personPalettes.forEach { item: PersonPalette ->
            val isSelected = item.index == selected
            PressScaleBox(
                onClick = { onSelect(item.index) },
                enabled = enabled,
                role = Role.RadioButton,
                contentDescription = item.name,
                modifier = Modifier.weight(1f)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(KnowledgeSpec.SWATCH_DOT)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(item.bg2, item.tone)))
                            .border(
                                KnowledgeSpec.SWATCH_CHOSEN_OUTLINE.takeIf { isSelected } ?: KnowledgeSpec.SWATCH_DOT_OUTLINE,
                                if (isSelected) palette.accent else palette.line,
                                CircleShape
                            )
                            .padding(KnowledgeSpec.SWATCH_DOT_RING),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            KnowledgeIcon(
                                imageVector = LbIcons.Check,
                                tint = item.ink,
                                modifier = Modifier.size(KnowledgeSpec.SWATCH_CHECK_SIZE)
                            )
                        }
                    }
                    Text(
                        text = item.name,
                        style = KnowledgeSpec.SWATCH_NAME,
                        color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                        maxLines = 1,
                        modifier = Modifier.padding(top = KnowledgeSpec.SWATCH_NAME_TOP)
                    )
                }
            }
        }
    }
}

/**
 * MBTI / 星座的真实选择：一排可横滑的胶囊，含「未填写」清空项。
 * 原型用原生 `<select>`；这里用胶囊行而不是 Material 下拉菜单，16 型 MBTI 一屏可见、无需二次展开。
 */
@Composable
internal fun CatalogPicker(
    title: String,
    entries: List<CatalogEntry>,
    selected: String?,
    enabled: Boolean,
    onSelect: (String?) -> Unit
) {
    PersonEditorFieldLabel(text = title)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.FIELD_GAP)
    ) {
        PickerChip(text = "未填写", selected = selected == null, enabled = enabled, onClick = { onSelect(null) })
        entries.forEach { entry ->
            PickerChip(
                text = if (title == "MBTI") entry.value else entry.title,
                selected = entry.value == selected,
                enabled = enabled,
                onClick = { onSelect(entry.value) },
                modifier = Modifier.semantics { contentDescription = "${title} ${entry.title}" }
            )
        }
    }
}

/** 图鉴选择胶囊（与纪事 Tab 的日期胶囊同形：28 高、全圆角、选中实心）。 */
@Composable
private fun PickerChip(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.CHAT_DAY_CHIP_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.RadioButton,
        modifier = modifier
            .height(KnowledgeSpec.CHAT_DAY_CHIP_HEIGHT)
            .clip(shape)
            .background(if (selected) palette.accent else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = KnowledgeSpec.CHAT_DAY_CHIP_PADDING_H)
    ) {
        Text(
            text = text,
            style = KnowledgeText.ChatDayChip,
            color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
            maxLines = 1
        )
    }
}
