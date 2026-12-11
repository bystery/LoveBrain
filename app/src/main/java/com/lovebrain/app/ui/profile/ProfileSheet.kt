package com.lovebrain.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainElevation
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType

@Composable
internal fun ProfileSheet(
    title: String,
    tag: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    dismissLabel: String = "关闭",
    subtitle: String? = null,
    scrollState: ScrollState = rememberScrollState(),
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val inset = profileTopInset()
    var entered by remember { mutableStateOf(false) }
    val scrimAlpha by animateFloatAsState(
        if (entered) 1f else 0f, tween(LoveBrainMotion.SELECTION_MS), label = "profile scrim"
    )
    val sheetProgress by animateFloatAsState(
        if (entered) 1f else 0f, tween(LoveBrainMotion.COMPONENT_MS), label = "profile drawer"
    )
    LaunchedEffect(Unit) { entered = true }
    BackHandler { if (enabled) onDismiss() }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize().graphicsLayer { alpha = scrimAlpha }
                .background(palette.dusk.copy(alpha = 0.54f)).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (enabled) onDismiss() }
            )
        )
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val sheetHeight = minOf(maxHeight * 0.94f, (maxHeight - inset).coerceAtLeast(0.dp))
            Column(
                Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = sheetHeight)
                    .graphicsLayer { translationY = 25.dp.toPx() * (1f - sheetProgress) }
                    .shadow(LoveBrainElevation.SheetUpward, shape)
                    .clip(shape).background(palette.paper).testTag(tag)
                    .pointerInput(Unit) { detectTapGestures(onTap = {}) }
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)
                        .size(33.dp, 4.dp).background(palette.line, RoundedCornerShape(2.dp))
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 5.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = palette.dark, style = LoveBrainType.Button.copy(fontSize = 22.sp, lineHeight = 28.sp))
                        subtitle?.let {
                            Text(it, color = palette.textSecondary, style = LoveBrainType.Body13.copy(fontSize = 11.sp))
                        }
                    }
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled, role = Role.Button, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (dismissLabel == "关闭") LbIcons.Close else LbIcons.Back,
                            contentDescription = dismissLabel, modifier = Modifier.size(19.dp), tint = palette.action
                        )
                    }
                }
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scrollState)
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    content()
                }
                footer()
            }
        }
    }
}

@Composable
internal fun ProfileSaveActions(
    saving: Boolean,
    canSave: Boolean,
    error: String?,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    error?.let {
        Text(
            it,
            Modifier.padding(horizontal = 16.dp).testTag("profile_save_error"),
            color = LoveBrainTheme.colors.error,
            style = LoveBrainType.Body13.copy(fontSize = 11.sp)
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ProfileSheetAction("取消", !saving, Modifier.weight(0.3f), onClick = onCancel)
        ProfileSheetAction(
            if (saving) "保存中…" else "保存修改", canSave,
            Modifier.weight(0.7f).testTag("profile_save"), primary = true, onClick = onSave
        )
    }
}

@Composable
internal fun ProfileSheetAction(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val background = when {
        !enabled -> palette.disabledBg
        primary -> palette.action
        else -> palette.card
    }
    val ink = when {
        !enabled -> palette.textHint
        primary -> Color.White
        else -> palette.action
    }
    Box(
        modifier.clip(shape).background(background).border(1.dp, if (primary && enabled) background else palette.line, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = ink, style = LoveBrainType.Button, textAlign = TextAlign.Center)
    }
}
