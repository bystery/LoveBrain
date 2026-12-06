package com.lovebrain.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing

@Composable
internal fun ProfileSheet(
    title: String,
    tag: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    dismissLabel: String = "关闭",
    scrollState: ScrollState = rememberScrollState(),
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = MotionTokens.RadiusXl, topEnd = MotionTokens.RadiusXl)
    BackHandler { if (enabled) onDismiss() }

    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        Box(
            Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.32f)).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClickLabel = dismissLabel,
                onClick = onDismiss
            )
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.94f)
                .clip(shape).background(palette.paper).testTag(tag)
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(top = Spacing.sm)
                    .size(34.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(palette.line)
            )
            Row(
                Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, Modifier.weight(1f), color = palette.dark, style = LoveBrainText.Title)
                TextButton(onClick = onDismiss, enabled = enabled) { Text(dismissLabel) }
            }
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scrollState)
                    .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                content()
            }
            footer()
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
            Modifier.padding(horizontal = Spacing.lg).testTag("profile_save_error"),
            color = LoveBrainTheme.colors.error,
            style = LoveBrainText.Caption
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        TextButton(onClick = onCancel, enabled = !saving) { Text("取消") }
        Button(onClick = onSave, enabled = canSave, modifier = Modifier.weight(1f).testTag("profile_save")) {
            Text(if (saving) "保存中…" else "保存修改")
        }
    }
}
