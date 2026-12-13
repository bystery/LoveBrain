package com.lovebrain.app.ui.floating

import com.lovebrain.app.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 悬浮窗手势判据（纯函数，JVM 逐值钉）。
 *
 * 横滑：一记手势最多落一个动作——同一个方向、不同距离决定切角色 / 滑出删除；
 * 拖动过程中越过哪一档只认位移，快滑那一档到松手才读速度。
 * 拖拽：交换要有补偿（跟手不瞬移）、边缘滚动要有安全区、被拖那格不许飞出视口。
 */
class FloatingGestureTest {

    // ── 横滑：同方向、不同距离 ──────────────────────────────────────────────

    @Test
    fun `short horizontal swipe switches role and a longer one in the same direction deletes`() {
        // 没过 slop / 不是横向主导：不落
        assertEquals(SwipeAction.None, messageSwipeAction(8f, 0f))
        assertEquals(SwipeAction.None, messageSwipeAction(40f, 38f))
        // 同一个方向、不同距离：40dp 切角色，160dp 删除
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(40.1f, 0f))
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(95.9f, 2f))
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(159.9f, 2f))
        assertEquals(SwipeAction.Delete, messageSwipeAction(160f, 0f))
        assertEquals(SwipeAction.Delete, messageSwipeAction(200f, 10f))
        // 左滑同理（方向只决定切成哪一方，不决定动作）
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(-41f, 0f))
        assertEquals(SwipeAction.Delete, messageSwipeAction(-160f, 0f))
    }

    @Test
    fun `the role switch corridor is wide enough that a careless swipe never deletes`() {
        // 删除线必须是角色线的数倍：面板 260–350dp，短滑切归属多滑一截不能丢消息
        assertTrue(MessageSwipe.DELETE_THRESHOLD_DP >= MessageSwipe.ROLE_THRESHOLD_DP * 3f)
        // 旧的 96dp 删除线落在安心区内，现在只是切归属
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(96f, 0f))
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(120f, 10f))
    }

    @Test
    fun `a fast flick never deletes no matter how far it travels`() {
        // 快滑（≥600dp/s）手指落点不可控：哪怕甩过删除线也只切归属，删除必须是慢而长的刻意动作
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(170f, 0f, 600f))
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(300f, 0f, 5_000f))
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(-300f, 0f, -5_000f))
        // 慢滑过线才删；反向回拉（速度与位移反号）不算快滑，照常按距离判
        assertEquals(SwipeAction.Delete, messageSwipeAction(170f, 0f, 0f))
        assertEquals(SwipeAction.Delete, messageSwipeAction(170f, 0f, 599f))
        assertEquals(SwipeAction.Delete, messageSwipeAction(170f, 0f, -5_000f))
        // 拖动过程中的越线提示同理：快滑档到松手才读速度，进行中过删除线仍要给「将删除」反馈
        assertEquals(SwipeAction.Delete, armedSwipeAction(170f, 0f))
        assertEquals(SwipeAction.SwitchRole, armedSwipeAction(120f, 0f))
    }

    @Test
    fun `flick commits a role switch only when travel and velocity share direction`() {
        // 没过角色线，但同方向快滑（≥16dp 且 ≥600dp/s）落切角色，不落删除（防误删）
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(20f, 0f, 600f))
        // 反向回拉：旧峰值不许说话
        assertEquals(SwipeAction.None, messageSwipeAction(20f, 0f, -600f))
        // 位移不够 / 速度不够都不落
        assertEquals(SwipeAction.None, messageSwipeAction(15f, 0f, 600f))
        assertEquals(SwipeAction.None, messageSwipeAction(20f, 0f, 599f))
        // 快滑永远落不到删除那一档（删除只认长距离）
        assertEquals(SwipeAction.SwitchRole, messageSwipeAction(20f, 0f, 5_000f))
    }

    @Test
    fun `drag feedback reads distance only and direction picks the target role`() {
        assertEquals(SwipeAction.None, armedSwipeAction(20f, 0f))
        assertEquals(SwipeAction.SwitchRole, armedSwipeAction(41f, 0f))
        assertEquals(SwipeAction.Delete, armedSwipeAction(160f, 0f))
        // 速度传 0 时 20dp 不落；松手那一帧给了速度才靠快滑档落
        assertEquals(MessageRole.SELF, swipeRoleTarget(1f))
        assertEquals(MessageRole.OTHER, swipeRoleTarget(-1f))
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
