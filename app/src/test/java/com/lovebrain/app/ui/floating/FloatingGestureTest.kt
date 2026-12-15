package com.lovebrain.app.ui.floating

import com.lovebrain.app.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 悬浮窗手势判据（纯函数，JVM 逐值钉）：
 * - 消息行水平轻滑方向矩阵（对方左删右变我、我左变对方右删、未达阈值返回 NONE）与阻尼上限；
 * - 长按拖拽重排一族：交换要有补偿（跟手不瞬移）、边缘滚动要有安全区、被拖那格不许飞出视口。
 */
class FloatingGestureTest {

    // ── 消息行水平轻滑（切归属 / 删除） ────────────────────────────────────

    @Test
    fun `other message swipes right to toggle role and left to delete`() {
        val threshold = 56f
        assertEquals(MessageSwipeAction.TOGGLE_ROLE, resolveMessageSwipeAction(MessageRole.OTHER, threshold, threshold))
        assertEquals(MessageSwipeAction.TOGGLE_ROLE, resolveMessageSwipeAction(MessageRole.OTHER, 92f, threshold))
        assertEquals(MessageSwipeAction.DELETE, resolveMessageSwipeAction(MessageRole.OTHER, -threshold, threshold))
        assertEquals(MessageSwipeAction.DELETE, resolveMessageSwipeAction(MessageRole.OTHER, -88f, threshold))
    }

    @Test
    fun `self message swipes left to toggle role and right to delete`() {
        val threshold = 56f
        assertEquals(MessageSwipeAction.TOGGLE_ROLE, resolveMessageSwipeAction(MessageRole.SELF, -threshold, threshold))
        assertEquals(MessageSwipeAction.TOGGLE_ROLE, resolveMessageSwipeAction(MessageRole.SELF, -84f, threshold))
        assertEquals(MessageSwipeAction.DELETE, resolveMessageSwipeAction(MessageRole.SELF, threshold, threshold))
        assertEquals(MessageSwipeAction.DELETE, resolveMessageSwipeAction(MessageRole.SELF, 90f, threshold))
    }

    @Test
    fun `message swipe below threshold or with non-positive threshold returns NONE`() {
        val threshold = 56f
        for (role in MessageRole.entries) {
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, 0f, threshold))
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, 30f, threshold))
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, -30f, threshold))
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, 55.9f, threshold))
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, -55.9f, threshold))
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, 80f, 0f))
            assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(role, -80f, -10f))
        }
        assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(MessageRole.OTHER, Float.NaN, threshold))
        assertEquals(MessageSwipeAction.NONE, resolveMessageSwipeAction(MessageRole.SELF, 80f, Float.NaN))
    }

    @Test
    fun `dampMessageSwipeOffset stays linear inside cap and resists smoothly past cap`() {
        assertEquals(48f, dampMessageSwipeOffset(48f, 104f), 0.001f)
        assertEquals(-48f, dampMessageSwipeOffset(-48f, 104f), 0.001f)
        assertEquals(104f, dampMessageSwipeOffset(104f, 104f), 0.001f)
        // 越上限后按 0.45 阻尼（阻尼段 124 → 113，尚未触顶）
        assertEquals(104f + 20f * 0.45f, dampMessageSwipeOffset(124f, 104f), 0.001f)
        // 深拽触顶：夹持在 1.25 * maxOffsetPx
        assertEquals(104f * 1.25f, dampMessageSwipeOffset(204f, 104f), 0.001f)
        assertEquals(-104f * 1.25f, dampMessageSwipeOffset(-1000f, 104f), 0.001f)
        assertEquals(0f, dampMessageSwipeOffset(Float.NaN, 104f), 0.001f)
        assertEquals(0f, dampMessageSwipeOffset(50f, 0f), 0.001f)
    }

    // ── 拖拽重排 ────────────────────────────────────────────────────────────

    @Test
    fun `no swap until the dragged centre crosses the neighbour centre`() {
        val dragged = DragSlot(index = 1, offsetPx = 0, sizePx = 40)
        val below = DragSlot(index = 2, offsetPx = 44, sizePx = 40)
        assertNull(dragSwapStep(dragged, 30f, above = null, below = below))
        // 压在中心线上也不交换（反复压线交换就是抖动）
        assertNull(dragSwapStep(dragged, 44f, above = null, below = below))
    }

    @Test
    fun `swapping keeps the dragged row exactly under the finger`() {
        val dragged = DragSlot(index = 1, offsetPx = 0, sizePx = 40)
        val below = DragSlot(index = 2, offsetPx = 44, sizePx = 40)
        val offsetPx = 45f
        val swap = dragSwapStep(dragged, offsetPx, above = null, below = below)
            ?: error("视觉中心 65 已越过相邻中心 64，必须交换")
        assertEquals(2, swap.newIndex)
        val newLayoutOffset = dragged.offsetPx - swap.offsetCompensationPx
        assertEquals(44f, newLayoutOffset, 0.001f)
        // 不变式：交换前后画在手指下的位置逐字相等，不瞬移
        assertEquals(
            dragged.offsetPx + offsetPx,
            newLayoutOffset + (offsetPx + swap.offsetCompensationPx),
            0.001f
        )
    }

    @Test
    fun `swapping up and unequal neighbour heights also compensate correctly`() {
        val dragged = DragSlot(index = 1, offsetPx = 44, sizePx = 40)
        val above = DragSlot(index = 0, offsetPx = 0, sizePx = 40)
        val up = dragSwapStep(dragged, -50f, above = above, below = null)
            ?: error("视觉中心 14 已越过上方中心 20，必须交换")
        assertEquals(0, up.newIndex)
        assertEquals(0f, dragged.offsetPx - up.offsetCompensationPx, 0.001f)

        val tallBelow = DragSlot(index = 2, offsetPx = 34, sizePx = 50)
        val short = DragSlot(index = 1, offsetPx = 0, sizePx = 30)
        val swap = dragSwapStep(short, 50f, above = null, below = tallBelow)
            ?: error("视觉中心 65 已越过下方中心 59，必须交换")
        assertEquals(54f, short.offsetPx - swap.offsetCompensationPx, 0.001f)
    }

    @Test
    fun `first and last rows have nobody to swap with`() {
        val first = DragSlot(index = 0, offsetPx = 0, sizePx = 40)
        assertNull(dragSwapStep(first, -60f, above = null, below = null))
        val last = DragSlot(index = 3, offsetPx = 132, sizePx = 40)
        assertNull(dragSwapStep(last, 60f, above = null, below = null))
    }

    @Test
    fun `a pending swap is settled only after the layout leaves the origin slot`() {
        assertTrue(dragSwapIsSettled(0, -1))
        assertFalse(dragSwapIsSettled(0, 0))
        assertTrue(dragSwapIsSettled(1, 0))
    }

    // ── 边缘自动滚动 / 视口约束 ────────────────────────────────────────────

    @Test
    fun `edge scroll is signed, zero in the middle and clamped for short viewports`() {
        assertEquals(0f, edgeAutoScrollSpeedPx(200f, 0, 400, 80f), 0.001f)
        assertTrue(edgeAutoScrollSpeedPx(390f, 0, 400, 80f) > 0f)
        assertTrue(edgeAutoScrollSpeedPx(10f, 0, 400, 80f) < 0f)
        // 视口没量到不许凭空给速度
        assertEquals(0f, edgeAutoScrollSpeedPx(10f, 0, 0, 80f), 0.001f)
        // 短视口边缘区压到 1/3，中央（如 200dp 视口的 90dp）是安全区
        assertEquals(0f, edgeAutoScrollSpeedPx(90f, 0, 200, 80f), 0.001f)
    }

    @Test
    fun `auto scroll budget keeps the dragged row inside the viewport`() {
        val dragged = DragSlot(index = 0, offsetPx = 0, sizePx = 40)
        // 请求滚 40px，但只允许留 16px 可见 ⇒ 最多滚 40 - 16 = 24px
        assertEquals(24, budgetedAutoScrollPx(40f, dragged, 0, 400, 16))
        assertEquals(0, budgetedAutoScrollPx(0f, dragged, 0, 400, 16))
    }

    @Test
    fun `viewport clamp keeps the centre inside so the first and last slots stay reachable`() {
        val dragged = DragSlot(index = 0, offsetPx = 0, sizePx = 40)
        val clamped = clampDragOffsetInsideViewport(-100f, dragged.offsetPx, dragged.sizePx, 0, 400)
        // 下限 = 视口上沿 - 半高 - 布局偏移 = -20
        assertEquals(-20f, clamped, 0.001f)
        // 视口没量到时原样交回，不凭空造位置
        assertEquals(-100f, clampDragOffsetInsideViewport(-100f, 0, 40, 0, 0), 0.001f)
    }
}
