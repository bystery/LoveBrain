package com.lovebrain.app.ui.floating

import com.lovebrain.app.model.MessageRole
import kotlin.math.abs

// ─────────────────────────────────────────────────────────────────────────────
// 消息行长按拖动重排：认人靠稳定 id，画位置靠累计位移。
// 纯函数只算「交换 / 补偿 / 边缘速度 / 视口夹持」，UI 把 layoutInfo 的最新读数喂进来。
//
// 消息行水平轻滑手势（切换归属 / 滑出删除）：按角色区分左右方向，越过阈值才触发，
// 未越过则回弹归零；拖拽重排进行中（draggedId != null）由 UI 禁用横滑互不干扰。
// ─────────────────────────────────────────────────────────────────────────────

internal enum class MessageSwipeAction { NONE, TOGGLE_ROLE, DELETE }

internal object MessageSwipe {
    /** 水平轻滑触发阈值（dp） */
    const val THRESHOLD_DP = 56f

    /** 跟手平移的最大视觉位移上限（dp） */
    const val MAX_DRAG_DP = 104f
}

/**
 * 消息气泡水平滑动动作判定（纯函数，UI 与单测共用）。
 *
 * - [MessageRole.OTHER]（对方）：右滑越过阈值 → [MessageSwipeAction.TOGGLE_ROLE]（变为我）；
 *   左滑越过阈值 → [MessageSwipeAction.DELETE]（删除）；
 * - [MessageRole.SELF]（我）：左滑越过阈值 → [MessageSwipeAction.TOGGLE_ROLE]（变为对方）；
 *   右滑越过阈值 → [MessageSwipeAction.DELETE]（删除）；
 * - 阈值无效（`<= 0`）或未达阈值 → [MessageSwipeAction.NONE]。
 */
internal fun resolveMessageSwipeAction(
    role: MessageRole,
    offsetPx: Float,
    thresholdPx: Float
): MessageSwipeAction {
    if (thresholdPx <= 0f || !offsetPx.isFinite() || !thresholdPx.isFinite()) {
        return MessageSwipeAction.NONE
    }
    return when (role) {
        MessageRole.OTHER -> when {
            offsetPx >= thresholdPx -> MessageSwipeAction.TOGGLE_ROLE
            offsetPx <= -thresholdPx -> MessageSwipeAction.DELETE
            else -> MessageSwipeAction.NONE
        }
        MessageRole.SELF -> when {
            offsetPx <= -thresholdPx -> MessageSwipeAction.TOGGLE_ROLE
            offsetPx >= thresholdPx -> MessageSwipeAction.DELETE
            else -> MessageSwipeAction.NONE
        }
    }
}

/**
 * 消息行横滑跟手阻尼与上限：`±maxOffsetPx` 内 1:1 跟手，越界后按 0.45 衰减并夹持在 `±1.25 * maxOffsetPx`。
 */
internal fun dampMessageSwipeOffset(rawOffsetPx: Float, maxOffsetPx: Float): Float {
    if (!rawOffsetPx.isFinite() || maxOffsetPx <= 0f || !maxOffsetPx.isFinite()) return 0f
    val absRaw = abs(rawOffsetPx)
    val damped = if (absRaw <= maxOffsetPx) {
        absRaw
    } else {
        maxOffsetPx + (absRaw - maxOffsetPx) * 0.45f
    }
    val clamped = damped.coerceAtMost(maxOffsetPx * 1.25f)
    return if (rawOffsetPx < 0f) -clamped else clamped
}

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
