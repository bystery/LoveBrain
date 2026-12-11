package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion

/** 停留达到该时长判定为长按（ms）。 */
const val LONG_PRESS_MILLIS: Long = 500L

/** 长按位移阈值（10dp），高密度屏上保持触发手感一致。 */
private val LONG_PRESS_SLOP = 10.dp

/**
 * 「短按进详情 / 长按出管理」二合一手势：
 * - 按下期间呈现轻快缩放射压反馈；
 * - 停满 [LONG_PRESS_MILLIS] 仍在原位 → 触发一次确认档触觉反馈并打开管理；
 * - 原地抬手且没满时长 → 短按回调；
 * - 若子组件（如显式管理按钮）已消费按压，则自动让路，不重复触发。
 */
@Composable
fun Modifier.longPressCard(
    key: Any?,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongPress: () -> Unit
): Modifier = composed {
    val slopPx = with(LocalDensity.current) { LONG_PRESS_SLOP.toPx() }
    val haptics = LocalHapticFeedback.current
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed),
        label = "longPressCardScale"
    )

    graphicsLayer {
        scaleX = pressScale
        scaleY = pressScale
    }.pointerInput(key, enabled, slopPx) {
        awaitEachGesture {
            if (!enabled) return@awaitEachGesture
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.isConsumed) return@awaitEachGesture
            pressed = true
            try {
                // null ⇒ 手指在原位停满了时长；true ⇒ 原地抬手；false ⇒ 滑走或被别的手势抢走
                val releasedInPlace: Boolean? = withTimeoutOrNull<Boolean?>(LONG_PRESS_MILLIS) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                        if (change.isConsumed) return@withTimeoutOrNull false
                        if (!change.pressed) return@withTimeoutOrNull true
                        val travelled = (change.position - down.position).getDistance()
                        if (travelled > slopPx) return@withTimeoutOrNull false
                    }
                    @Suppress("UNREACHABLE_CODE")
                    true
                }

                if (releasedInPlace == null) {
                    pressed = false
                    LoveBrainHaptics.confirm(haptics)
                    currentOnLongPress()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || !change.pressed) break
                    }
                } else if (releasedInPlace == true) {
                    pressed = false
                    currentOnClick()
                }
            } finally {
                pressed = false
            }
        }
    }
}
