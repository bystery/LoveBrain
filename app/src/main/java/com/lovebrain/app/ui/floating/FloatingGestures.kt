package com.lovebrain.app.ui.floating

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.lovebrain.app.model.MessageRole
import kotlin.math.abs

internal fun collapsesPanel(distanceDp: Float, velocityDpPerSecond: Float): Boolean =
    distanceDp > 78f || velocityDpPerSecond > 560f

internal fun swipeMessageRole(dxDp: Float, dyDp: Float): MessageRole? {
    if (abs(dxDp) <= 28f || abs(dxDp) <= abs(dyDp) * 1.15f) return null
    return if (dxDp > 0) MessageRole.SELF else MessageRole.OTHER
}

@Composable
internal fun Modifier.panelCollapseDrag(
    onDistance: (Float) -> Unit,
    onFinish: (Boolean) -> Unit
): Modifier {
    val update = rememberUpdatedState(onDistance)
    val finish = rememberUpdatedState(onFinish)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                ?: return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            tracker.addPosition(start.uptimeMillis, start.position)
            var change = start
            do {
                update.value((change.position.y - down.position.y).coerceAtLeast(0f))
                val next = awaitPointerEvent().changes.firstOrNull { it.id == change.id }
                if (next == null || next.isConsumed) {
                    finish.value(false)
                    return@awaitEachGesture
                }
                change = next
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
            } while (change.pressed)
            val distance = (change.position.y - down.position.y).toDp().value
            val velocity = tracker.calculateVelocity().y.toDp().value
            finish.value(collapsesPanel(distance, velocity))
        }
    }
}

@Composable
internal fun Modifier.swipeMessage(
    key: String,
    onRole: (MessageRole) -> Unit
): Modifier {
    val dispatch = rememberUpdatedState(onRole)
    return pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                val delta = change.position - down.position
                if (abs(delta.x) > abs(delta.y) * 1.15f) change.consume()
            } ?: return@awaitEachGesture
            var change = start
            do {
                val next = awaitPointerEvent().changes.firstOrNull { it.id == change.id }
                if (next == null || next.isConsumed) return@awaitEachGesture
                change = next
                change.consume()
            } while (change.pressed)
            val delta = change.position - down.position
            swipeMessageRole(delta.x.toDp().value, delta.y.toDp().value)?.let(dispatch.value)
        }
    }
}
