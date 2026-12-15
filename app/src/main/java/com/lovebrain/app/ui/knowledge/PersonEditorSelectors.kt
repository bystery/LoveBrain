package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.ui.media.rememberPrivateAvatar

/**
 * 头像轨道：上传格前置在最左端（选中自定义照片时直接渲染缩略图），随后是 12 张默认立绘，
 * 一屏 4 列 × 2 行横向溢出滚动，按实际容器宽度计算列宽以适配大屏。
 */
@Composable
internal fun AvatarRail(
    selected: Int,
    photoPath: String?,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onUpload: () -> Unit
) {
    val photoSet = !photoPath.isNullOrBlank()
    val items: List<Int?> = buildList {
        add(null) // 上传格前置在第一格
        addAll(AssetRegistry.ROLE_AVATAR_PATHS.indices)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val gap = KnowledgeSpec.AVATAR_TILE_GAP
        val tileWidth = ((maxWidth - gap * (KnowledgeSpec.AVATAR_RAIL_COLUMNS - 1)) / KnowledgeSpec.AVATAR_RAIL_COLUMNS)
            .coerceAtLeast(56.dp)
        val columnHeight = KnowledgeSpec.AVATAR_TILE_HEIGHT * KnowledgeSpec.AVATAR_RAIL_ROWS + gap
        val columnModifier = Modifier.width(tileWidth).height(columnHeight)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = KnowledgeSpec.AVATAR_RAIL_PAD_BOTTOM),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            items.chunked(KnowledgeSpec.AVATAR_RAIL_ROWS).forEach { column ->
                Column(
                    modifier = columnModifier,
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    column.forEach { avatarIndex ->
                        if (avatarIndex == null) {
                            UploadAvatarTile(
                                photoPath = photoPath,
                                photoSet = photoSet,
                                enabled = enabled,
                                onUpload = onUpload
                            )
                        } else {
                            AvatarTile(
                                selected = avatarIndex == selected && !photoSet,
                                enabled = enabled,
                                label = "默认头像 ${avatarIndex + 1}",
                                onClick = { onSelect(avatarIndex) }
                            ) {
                                RoleAvatar(
                                    avatarIndex = avatarIndex,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(KnowledgeSpec.AVATAR_PORTRAIT_RADIUS))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 上传照片瓦片：未传时显示「+ 照片」，已上传时直接展示照片缩略图并带「更换」标识。 */
@Composable
private fun UploadAvatarTile(
    photoPath: String?,
    photoSet: Boolean,
    enabled: Boolean,
    onUpload: () -> Unit
) {
    val thumbnail = if (photoSet) rememberPrivateAvatar(photoPath, maxEdge = 256) else null
    AvatarTile(selected = photoSet, enabled = enabled, label = "上传照片", onClick = onUpload) {
        if (thumbnail != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(KnowledgeSpec.AVATAR_PORTRAIT_RADIUS))
            ) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "更换",
                        color = Color.White,
                        fontSize = 9.sp
                    )
                }
            }
        } else {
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
                    text = if (photoSet) "已选" else "上传照片",
                    style = KnowledgeSpec.AVATAR_UPLOAD_TEXT,
                    color = KnowledgeInk.ink(LoveBrainTheme.colors, KnowledgeInk.MUTED),
                    maxLines = 1
                )
            }
        }
    }
}

/** 一格头像瓦片：描边 + 内边距随选中态在 1/3 与 2/2 间切换，外尺寸不变。 */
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
        selected = selected,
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

/** 6 套人物配色：每枚是 29dp 渐变圆点 + 名称；选中时外圈变强调色并打勾。 */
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
                haptic = !isSelected,
                role = Role.RadioButton,
                selected = isSelected,
                contentDescription = item.name,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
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

/** 图鉴选择胶囊（舒适触控高度）。 */
@Composable
private fun PickerChip(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(18.dp)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        haptic = !selected,
        role = Role.RadioButton,
        selected = selected,
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) palette.accent else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = KnowledgeSpec.CHAT_DAY_CHIP_PADDING_H, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = KnowledgeText.ChatDayChip,
            color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
