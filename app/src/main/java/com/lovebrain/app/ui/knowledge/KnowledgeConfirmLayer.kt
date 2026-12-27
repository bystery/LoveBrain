package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 居中确认层：自绘 Compose 确认弹窗（禁 AlertDialog），支持大屏宽度约束与轻快进场动效。
 * [enabled] 跟随宿主抽屉的 active 态：抽屉退场动画期间必须传 false，否则返回键会写进正在退场的状态。
 */
@Composable
internal fun ConfirmLayer(
    title: String,
    body: String,
    cancelText: String,
    confirmText: String,
    danger: Boolean,
    confirmTag: String,
    enabled: Boolean = true,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    BackHandler(enabled = enabled, onBack = onCancel)
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(KnowledgeSpec.CONFIRM_RADIUS)
    var entered by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS),
        label = "confirm alpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.94f,
        animationSpec = LoveBrainMotion.bounce(),
        label = "confirm scale"
    )
    LaunchedEffect(Unit) { entered = true }
    val handleConfirm = {
        LoveBrainHaptics.confirm(haptics)
        onConfirm()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(KnowledgeSpec.SCRIM)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = KnowledgeSpec.CONFIRM_WIDTH, max = 340.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(shape)
                .background(palette.paper)
                // 弹窗浮在遮罩上的层次靠 1dp 主题色细描边承接，不再画硬件阴影
                .border(1.dp, palette.line.copy(alpha = 0.7f), shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .testTag(confirmTag)
                .padding(horizontal = KnowledgeSpec.CONFIRM_PADDING_H, vertical = KnowledgeSpec.CONFIRM_PADDING_V),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = KnowledgeText.ConfirmTitle, color = palette.dark, textAlign = TextAlign.Center)
            Text(
                text = body,
                style = KnowledgeText.ConfirmBody,
                color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = KnowledgeSpec.CONFIRM_TITLE_BOTTOM, bottom = KnowledgeSpec.CONFIRM_BODY_BOTTOM)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.CONFIRM_ACTIONS_GAP)
            ) {
                SecondaryButton(text = cancelText, onClick = onCancel, modifier = Modifier.weight(1f))
                if (danger) {
                    DangerButton(text = confirmText, onClick = handleConfirm, modifier = Modifier.weight(1f))
                } else {
                    PrimaryButton(text = confirmText, onClick = handleConfirm, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
