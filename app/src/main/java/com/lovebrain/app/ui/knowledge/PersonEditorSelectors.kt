package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.domain.prompt.AssetRegistry

@Composable
internal fun AvatarRail(
    selected: Int,
    photoSet: Boolean,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onUpload: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AssetRegistry.ROLE_AVATAR_PATHS.indices.forEach { index ->
            val isSelected = index == selected && !photoSet
            PressScaleBox(
                onClick = { onSelect(index) },
                enabled = enabled,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(palette.soft)
                    .semantics { contentDescription = "默认头像 ${index + 1}" }
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.line, CircleShape)
            ) {
                RoleAvatar(avatarIndex = index, modifier = Modifier.size(48.dp).clip(CircleShape))
            }
        }
        PressScaleBox(
            onClick = onUpload,
            enabled = enabled,
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(palette.soft)
                .border(1.dp, if (photoSet) palette.accent else palette.line, CircleShape)
                .semantics { contentDescription = "上传照片" }
        ) {
            Text(
                if (photoSet) "已选" else "＋照片",
                style = KnowledgeText.Tiny,
                color = if (photoSet) palette.accent else palette.textSecondary
            )
        }
    }
}

/** 6 套人物配色点选。 */
@Composable
internal fun PaletteSwatches(selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        LoveBrainDesignTokens.personPalettes.forEach { item: PersonPalette ->
            val isSelected = item.index == selected
            PressScaleBox(
                onClick = { onSelect(item.index) },
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(item.bg2)
                    .border(if (isSelected) 2.dp else 1.dp, if (isSelected) item.tone else LoveBrainTheme.colors.line, RoundedCornerShape(10.dp))
                    .semantics { contentDescription = item.name }
            ) {
                Text(item.name, style = KnowledgeText.Tiny, color = item.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * MBTI / 星座的真实选择：一排可横滑的芯片，含「未填写」清空项。
 * 原型用原生 `<select>`；这里用芯片行而不是 Material 下拉菜单，16 型 MBTI 一屏可见、无需二次展开。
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
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Chip(text = "未填写", selected = selected == null, onClick = { onSelect(null) }, enabled = enabled)
        entries.forEach { entry ->
            Chip(
                text = if (title == "MBTI") entry.value else entry.title,
                selected = entry.value == selected,
                onClick = { onSelect(entry.value) },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = "${title} ${entry.title}" }
            )
        }
    }
}

/** 脏检查确认浮层（原型 `confirmUI`）：盖住整个内容区，吞掉点击不下传；不用 AlertDialog。 */
@Composable
fun DiscardConfirmLayer(onKeepEditing: () -> Unit, onConfirmDiscard: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .testTag(KnowledgeTags.DISCARD_CONFIRM),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(Spacing.xl)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.paper)
                .padding(Spacing.lg)
        ) {
            Text("放弃本次修改？", style = KnowledgeText.PageTitle, color = palette.dark)
            Spacer(Modifier.height(Spacing.xs))
            Text("尚未保存的内容将丢失。", style = KnowledgeText.Body, color = palette.textSecondary)
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton(text = "继续编辑", onClick = onKeepEditing, modifier = Modifier.weight(1f))
                DangerButton(text = "放弃修改", onClick = onConfirmDiscard, modifier = Modifier.weight(1f))
            }
        }
    }
}
