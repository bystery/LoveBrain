package com.lovebrain.app.ui.floating

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.model.BubbleUiState

private const val BUBBLE_SCALE_REST = 1.0f
private const val BUBBLE_SCALE_PRESSED = 0.96f
private const val BUBBLE_SCALE_DRAGGING = 1.04f

@Composable
fun FloatingBubbleView(
    state: BubbleUiState,
    onBubbleClick: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val drag by rememberUpdatedState(onDragDelta)
    val stopDrag by rememberUpdatedState(onDragEnd)
    val latestOnBubbleClick by rememberUpdatedState(onBubbleClick)
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val targetScale = when {
        state.dragging -> BUBBLE_SCALE_DRAGGING
        pressed -> BUBBLE_SCALE_PRESSED
        else -> BUBBLE_SCALE_REST
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bubble-scale"
    )
    val opacity = PanelBackdropOpacity.effectiveAlpha(
        opacityPercentRaw = state.backdropOpacityPercent,
        idleDimmed = state.idleDimmed,
        readabilityFloor = true
    )
    val badgeOffset = (state.sizeDp * 0.06f).dp
    // 悬浮球是独立 Compose root，拿不到主题的全局 NoIndication；clickable 又必须先裁圆，
    // 否则 debug 默认 indication 的方形 ripple 会盖过 90° 圆角炸出整块灰黑方块。
    // 角标 absoluteOffset 越出球界，故 clickable/clip 只包球本体，角标挂外层免被裁切。
    Box(
        Modifier.size(state.sizeDp.dp)
            .alpha(opacity)
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        LoveBrainHaptics.threshold(view)
                        LoveBrainHaptics.threshold(haptics)
                        latestOnBubbleClick()
                    }
                )
                .semantics { contentDescription = "打开 LoveBrain 悬浮面板" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            pressed = false
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = { stopDrag() },
                        onDragCancel = { stopDrag() }
                    ) { change, displacement ->
                        change.consume()
                        drag(displacement.x, displacement.y)
                    }
                }
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_attraction_i09),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().clip(CircleShape)
            )
        }
        AnimatedVisibility(
            visible = state.badgeCount > 0,
            modifier = Modifier
                .align(if (state.snapLeft) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft)
                .absoluteOffset(x = if (state.snapLeft) -badgeOffset else badgeOffset, y = badgeOffset),
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut()
        ) {
            Box(
                Modifier.size((state.sizeDp * 0.34f).dp)
                    .background(Color(0xFFB63F43), CircleShape)
                    .testTag(FloatingTags.BADGE)
                    .semantics { contentDescription = "${state.badgeCount} 条未读消息" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (state.badgeCount > 9) "9+" else state.badgeCount.toString(),
                    style = LoveBrainText.Micro,
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}
