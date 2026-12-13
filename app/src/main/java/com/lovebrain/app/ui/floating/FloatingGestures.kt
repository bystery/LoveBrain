package com.lovebrain.app.ui.floating

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

// ─────────────────────────────────────────────────────────────────────────────
// 横滑：一记手势最多落一个动作。
//
// 与旧「abs(dx) 过线一律删、方向只决定删哪一侧」不同：这里**同一个方向、不同距离**
// 决定不同动作——短距离切角色、长距离滑出删除；方向只决定切成哪一方。
// 判据全收在纯函数里，便于 JVM 逐值钉死（指针读数换算成 dp 后才进门）。
// ─────────────────────────────────────────────────────────────────────────────

internal enum class SwipeAction { None, SwitchRole, Delete }

internal object MessageSwipe {
    /** 起手势的最小横移（dp）：小于它连方向都没有，不许落动作 */
    const val SLOP_DP = 8f

    /** 横向主导判据：|dx| 必须明显大于 |dy|，纵向浏览才不会被当成横滑 */
    const val AXIS_RATIO = 1.15f

    /** 越过这条线 = 切角色（短距离） */
    const val ROLE_THRESHOLD_DP = 40f

    /**
     * 越过这条线 = 滑出删除（同方向、更长距离）。
     * 与切角色线之间必须留出足够宽的「安心区」：面板宽 260–350dp，想短滑切归属时多滑一截
     * 就丢一条消息是不可接受的，所以删除线定在角色线的 4 倍。
     */
    const val DELETE_THRESHOLD_DP = 160f

    /** 快滑档：同方向、够短距离、末段速度够快也落切角色，不落删除（防误删） */
    const val FLICK_MIN_SPEED_DP_PER_SEC = 600f
    const val FLICK_MIN_TRAVEL_DP = 16f

    /** 删除那一记滑出视口的时长（ms）；与回弹同档，不是第二套节奏 */
    const val EXIT_MS = 160

}

/**
 * 一记横滑最终落哪个动作（纯函数）：同方向、不同距离。
 *
 * - |dx| 没过 slop、或不是横向主导 ⇒ [SwipeAction.None]（纵向滚动照常放行）；
 * - |dx| ≥ 删除线 ⇒ 删除；但**快滑永远落不到删除**——甩出去的那一下手指落点不可控，
 *   删除必须是「慢而长」的刻意动作；
 * - |dx| ≥ 角色线 ⇒ 切角色；
 * - 都没过，但同方向快滑（≥16dp 且 ≥600dp/s）⇒ 切角色；反向回拉一律不算。
 */
internal fun messageSwipeAction(
    dxDp: Float,
    dyDp: Float,
    velocityXDpPerSec: Float = 0f
): SwipeAction {
    if (abs(dxDp) <= MessageSwipe.SLOP_DP) return SwipeAction.None
    if (abs(dxDp) <= abs(dyDp) * MessageSwipe.AXIS_RATIO) return SwipeAction.None
    val distance = abs(dxDp)
    val sameDirection = velocityXDpPerSec != 0f && (dxDp > 0f) == (velocityXDpPerSec > 0f)
    val flick = sameDirection && abs(velocityXDpPerSec) >= MessageSwipe.FLICK_MIN_SPEED_DP_PER_SEC
    if (distance >= MessageSwipe.DELETE_THRESHOLD_DP && !flick) return SwipeAction.Delete
    if (distance >= MessageSwipe.ROLE_THRESHOLD_DP) return SwipeAction.SwitchRole
    return if (sameDirection &&
        distance >= MessageSwipe.FLICK_MIN_TRAVEL_DP &&
        abs(velocityXDpPerSec) >= MessageSwipe.FLICK_MIN_SPEED_DP_PER_SEC
    ) SwipeAction.SwitchRole else SwipeAction.None
}

/** 横滑方向决定切成哪一方：右 → 我方，左 → 对方。 */
internal fun swipeRoleTarget(dxDp: Float): MessageRole =
    if (dxDp > 0f) MessageRole.SELF else MessageRole.OTHER

/** 拖动过程中"已经越过哪一档"：只认位移，速度到松手才有读数。 */
internal fun armedSwipeAction(dxDp: Float, dyDp: Float): SwipeAction =
    messageSwipeAction(dxDp, dyDp)

internal class SwipeRevealState {
    var value by mutableFloatStateOf(0f)
}

@Composable
internal fun rememberSwipeRevealState(key: Any): SwipeRevealState =
    remember(key) { SwipeRevealState() }

/**
 * 跟手横滑。位移直接写进 [state]，调用方在 `graphicsLayer { translationX = state.value }` 里读它。
 *
 * [onThreshold] 在每次首次越过角色/删除线时各触发一次（阈值震动与揭示反馈共用这一颗）；
 * [onSettled] 在松手且退场/回弹完成后落业务动作，交回动作与最终横移距离。
 */
@Composable
internal fun Modifier.swipeMessage(
    state: SwipeRevealState,
    key: String,
    enabled: Boolean,
    onThreshold: () -> Unit,
    onSettled: (SwipeAction, Float) -> Unit
): Modifier {
    val threshold = rememberUpdatedState(onThreshold)
    val settled = rememberUpdatedState(onSettled)
    if (!enabled) return this
    return pointerInput(key) {
        try {
            coroutineScope {
                var settleJob: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        val delta = change.position - down.position
                        if (abs(delta.x) > abs(delta.y) * MessageSwipe.AXIS_RATIO) change.consume()
                    } ?: return@awaitEachGesture
                    settleJob?.cancel()

                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var change = start
                    val fired = mutableSetOf<SwipeAction>()
                    while (true) {
                        change.consume()
                        val delta = change.position - down.position
                        state.value = delta.x
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val armed = armedSwipeAction(delta.x.toDp().value, delta.y.toDp().value)
                        if (armed != SwipeAction.None && fired.add(armed)) threshold.value()
                        if (!change.pressed) break
                        val next = awaitPointerEvent().changes.firstOrNull { it.id == change.id }
                        if (next == null || next.isConsumed) break
                        change = next
                    }

                    val delta = change.position - down.position
                    val dxDp = delta.x.toDp().value
                    val action = if (change.pressed) SwipeAction.None else
                        messageSwipeAction(dxDp, delta.y.toDp().value, tracker.calculateVelocity().x.toDp().value)
                    val exit = if (delta.x < 0f) -size.width.toFloat() else size.width.toFloat()
                    settleJob = launch {
                        val offset = Animatable(state.value)
                        if (action == SwipeAction.Delete) {
                            offset.animateTo(exit, tween(MessageSwipe.EXIT_MS)) { state.value = value }
                            settled.value(action, dxDp)
                        } else {
                            if (action == SwipeAction.SwitchRole) settled.value(action, dxDp)
                            offset.animateTo(0f, LoveBrainMotion.bounce()) { state.value = value }
                        }
                        state.value = 0f
                    }
                }
            }
        } finally {
            state.value = 0f
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 长按拖动重排：认人靠稳定 id，画位置靠累计位移。
// 纯函数只算「交换 / 补偿 / 边缘速度 / 视口夹持」，UI 把 layoutInfo 的最新读数喂进来。
// ─────────────────────────────────────────────────────────────────────────────

internal object MessageDrag {
    /** 手指离视口上下边缘多近才开始自动滚动 */
    const val EDGE_ZONE_DP = 80f
    const val EDGE_MIN_SPEED_PX = 6f
    const val EDGE_MAX_SPEED_PX = 24f

    /** 边缘自动滚动那一颗任务唯一的节拍（ms） */
    const val FRAME_MS = 16L

    /** 自动滚动后，被拖那格至少还要留在视口里的像素数（dp） */
    const val KEEP_VISIBLE_DP = 16f
}

internal data class DragSlot(
    val index: Int,
    val offsetPx: Int,
    val sizePx: Int,
    val key: String? = null
)

internal data class DragSwap(val newIndex: Int, val offsetCompensationPx: Float)

/**
 * 被拖行带着累计位移后的视觉中心越过硬相邻行中心 ⇒ 交换，并给出要从累计位移里扣掉的补偿。
 * 补偿是「跟手」与「瞬移」的分界：交换让行在布局里挪了一格，累计位移不跟着扣就跳。
 */
internal fun dragSwapStep(
    dragged: DragSlot,
    offsetPx: Float,
    above: DragSlot?,
    below: DragSlot?
): DragSwap? {
    val visualCenter = dragged.offsetPx + offsetPx + dragged.sizePx / 2f
    if (below != null && visualCenter > below.offsetPx + below.sizePx / 2f) {
        val newLayoutOffset = below.offsetPx + below.sizePx - dragged.sizePx
        return DragSwap(below.index, (dragged.offsetPx - newLayoutOffset).toFloat())
    }
    if (above != null && visualCenter < above.offsetPx + above.sizePx / 2f) {
        return DragSwap(above.index, (dragged.offsetPx - above.offsetPx).toFloat())
    }
    return null
}

/** 上一次交换在布局里落地了没有：< 0 = 没有待落地的交换；否则行还站在发出那格 = 没追上。 */
internal fun dragSwapIsSettled(draggedLayoutIndex: Int, pendingSwapFromIndex: Int): Boolean =
    pendingSwapFromIndex < 0 || draggedLayoutIndex != pendingSwapFromIndex

/** 离边缘越近越快：把"还剩多远"换成速度，夹在两根端点之间。中间是 0（立刻停）。 */
private fun edgeDepthSpeed(distancePx: Float, edgeZonePx: Float): Float =
    (MessageDrag.EDGE_MAX_SPEED_PX * (1f - distancePx / edgeZonePx))
        .coerceAtLeast(MessageDrag.EDGE_MIN_SPEED_PX)

/**
 * 边缘自动滚动速度（px/帧，带符号）：上边缘负、下边缘正、中间 0。
 * 视口还没量到（start == end）恒 0；短视口的边缘区压到 1/3，保证中央有安全区。
 */
internal fun edgeAutoScrollSpeedPx(
    fingerY: Float,
    viewportStartPx: Int,
    viewportEndPx: Int,
    edgeZonePx: Float
): Float {
    if (edgeZonePx <= 0f || viewportEndPx <= viewportStartPx) return 0f
    val effectiveZone = minOf(edgeZonePx, (viewportEndPx - viewportStartPx) / 3f)
    val toBottom = viewportEndPx - fingerY
    val toTop = fingerY - viewportStartPx
    return when {
        toBottom <= 0f -> MessageDrag.EDGE_MAX_SPEED_PX
        toBottom < effectiveZone -> edgeDepthSpeed(toBottom, effectiveZone)
        toTop <= 0f -> -MessageDrag.EDGE_MAX_SPEED_PX
        toTop < effectiveZone -> -edgeDepthSpeed(toTop, effectiveZone)
        else -> 0f
    }
}

/**
 * 自动滚动量的视口预算：滚完这一帧，被拖那格至少还剩 [keepVisiblePx] 在视口里。
 * 滚不动的那一截在这一颗里就被截掉，补偿永远等于真滚掉的量，画位不漂。
 */
internal fun budgetedAutoScrollPx(
    requestedPx: Float,
    dragged: DragSlot,
    viewportStartPx: Int,
    viewportEndPx: Int,
    keepVisiblePx: Int
): Int {
    val requested = requestedPx.toInt()
    if (requested == 0 || viewportEndPx <= viewportStartPx) return 0
    return if (requested > 0) {
        requested.coerceAtMost(
            (dragged.offsetPx + dragged.sizePx - keepVisiblePx - viewportStartPx).coerceAtLeast(0)
        )
    } else {
        requested.coerceAtLeast(
            (dragged.offsetPx + keepVisiblePx - viewportEndPx).coerceAtMost(0)
        )
    }
}

/**
 * 拖拽位移的视口夹持：被拖那格"画出来的中心"必须留在视口里。
 * 夹的是中心（不是整条），于是首格与末格都还进得去——整条夹死会把首格拖不进去。
 */
internal fun clampDragOffsetInsideViewport(
    offsetPx: Float,
    itemLayoutOffsetPx: Int,
    itemSizePx: Int,
    viewportStartPx: Int,
    viewportEndPx: Int
): Float {
    if (itemSizePx <= 0 || viewportEndPx <= viewportStartPx) return offsetPx
    val half = itemSizePx / 2f
    val min = viewportStartPx - half - itemLayoutOffsetPx
    val max = viewportEndPx - half - itemLayoutOffsetPx
    return offsetPx.coerceIn(min, max)
}
