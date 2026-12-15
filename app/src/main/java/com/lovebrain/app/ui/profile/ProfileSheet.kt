package com.lovebrain.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType

/**
 * 在外层 [androidx.compose.animation.AnimatedContent] 的 [AnimatedVisibilityScope] 内为抽屉根节点挂接进出场动效：
 * 遮罩淡入淡出与抽屉轻滑淡入淡出各自独立，避免双重缩放裁切或嵌套 [androidx.compose.animation.AnimatedVisibility]。
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun AnimatedVisibilityScope.profileSheetMotion(): Modifier {
    val animationsEnabled = LoveBrainMotion.durationScale(LocalContext.current) > 0f
    if (!animationsEnabled) return Modifier
    return Modifier
        .animateEnterExit(
            enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)),
            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing))
        )
        .animateEnterExit(
            enter = fadeIn(tween(LoveBrainMotion.COMPONENT_MS, easing = LoveBrainMotion.StandardEasing)) +
                slideInVertically(tween(LoveBrainMotion.COMPONENT_MS, easing = LoveBrainMotion.StandardEasing)) { it / 8 },
            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) +
                slideOutVertically(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) { it / 8 }
        )
}

@Composable
internal fun ProfileSheet(
    title: String,
    tag: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String = "关闭",
    subtitle: String? = null,
    scrollState: ScrollState = rememberScrollState(),
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val inset = profileTopInset()
    BackHandler { if (enabled) onDismiss() }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize()
                .background(palette.dusk.copy(alpha = 0.54f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (enabled) onDismiss() }
                )
        )
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val sheetHeight = minOf(maxHeight * 0.94f, (maxHeight - inset).coerceAtLeast(0.dp))
            Column(
                Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = sheetHeight)
                    .clip(shape).background(palette.paper).border(1.dp, palette.line.copy(alpha = 0.7f), shape).testTag(tag)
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
                        Text(
                            title,
                            color = palette.dark,
                            style = LoveBrainType.Button.copy(fontSize = 22.sp, lineHeight = 28.sp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        subtitle?.let {
                            Text(
                                it,
                                color = palette.textSecondary,
                                style = LoveBrainType.Body13.copy(fontSize = 11.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    ProfilePressButton(
                        onClick = onDismiss,
                        enabled = enabled,
                        role = Role.Button,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (dismissLabel == "关闭") LbIcons.Close else LbIcons.Back,
                                contentDescription = dismissLabel,
                                modifier = Modifier.size(19.dp),
                                tint = if (enabled) palette.action else palette.textHint
                            )
                        }
                    }
                }
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scrollState, enabled = enabled)
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    content()
                }
                Column(
                    Modifier.fillMaxWidth()
                        .background(palette.card)
                        .drawBehind {
                            drawLine(
                                color = palette.line.copy(alpha = 0.7f),
                                start = Offset.Zero,
                                end = Offset(size.width, 0f),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                        .padding(top = 8.dp)
                ) {
                    footer()
                }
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
    val palette = LoveBrainTheme.colors
    error?.let {
        val errorShape = RoundedCornerShape(9.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
                .clip(errorShape)
                .background(palette.error.copy(alpha = 0.08f))
                .border(1.dp, palette.error.copy(alpha = 0.24f), errorShape)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("profile_save_error"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                LbIcons.Info,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = palette.error
            )
            Text(
                it,
                color = palette.error,
                style = LoveBrainType.Body13.copy(fontSize = 12.sp)
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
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
    ProfilePressButton(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(1.dp, if (primary && enabled) background else palette.line, shape)
            .heightIn(min = 48.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                color = ink,
                style = LoveBrainType.Button,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
