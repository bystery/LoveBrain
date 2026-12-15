package com.lovebrain.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayBoundaryHapticsAndImeTest {

    @Test
    fun `bubble boundary tracker triggers haptic once per screen edge entry`() {
        val screenW = 1080
        val screenH = 2400
        val size = 168

        val tracker = BubbleBoundaryTracker()
        // 屏幕中间不触发
        assertFalse(tracker.update(bubbleBoundaryEdge(400, 900, screenW, screenH, size)))
        assertNull(tracker.currentEdge)

        // 首次撞左边界 -> 触发一次
        assertTrue(tracker.update(bubbleBoundaryEdge(0, 900, screenW, screenH, size)))
        assertEquals(BubbleBoundaryEdge.LEFT, tracker.currentEdge)
        // 贴着左边界继续上下拖 -> 不重复触发
        assertFalse(tracker.update(bubbleBoundaryEdge(0, 920, screenW, screenH, size)))

        // 离开左边界后撞顶边界 -> 触发一次
        assertFalse(tracker.update(bubbleBoundaryEdge(200, 100, screenW, screenH, size)))
        assertTrue(tracker.update(bubbleBoundaryEdge(200, 0, screenW, screenH, size)))
        assertEquals(BubbleBoundaryEdge.TOP, tracker.currentEdge)

        // 右/下边界同样识别
        assertEquals(BubbleBoundaryEdge.RIGHT, bubbleBoundaryEdge(screenW - size, 500, screenW, screenH, size))
        assertEquals(BubbleBoundaryEdge.BOTTOM, bubbleBoundaryEdge(300, screenH - size, screenW, screenH, size))

        tracker.reset()
        assertNull(tracker.currentEdge)
    }

    @Test
    fun `panel move boundary tracker triggers once per edge entry`() {
        val tracker = PanelMoveBoundaryTracker()
        assertFalse(tracker.update(panelMoveBoundaryEdge(100, 200, 300, 400, 1080, 2400)))

        assertTrue(tracker.update(panelMoveBoundaryEdge(0, 200, 300, 400, 1080, 2400)))
        assertEquals(PanelMoveEdge.LEFT, tracker.currentEdge)
        assertFalse(tracker.update(panelMoveBoundaryEdge(0, 240, 300, 400, 1080, 2400)))

        assertFalse(tracker.update(panelMoveBoundaryEdge(200, 200, 300, 400, 1080, 2400)))
        assertTrue(tracker.update(panelMoveBoundaryEdge(780, 200, 300, 400, 1080, 2400)))
        assertEquals(PanelMoveEdge.RIGHT, tracker.currentEdge)

        assertEquals(PanelMoveEdge.TOP, panelMoveBoundaryEdge(200, 0, 300, 400, 1080, 2400))
        assertEquals(PanelMoveEdge.BOTTOM, panelMoveBoundaryEdge(200, 2000, 300, 400, 1080, 2400))
        assertNull(panelMoveBoundaryEdge(100, 100, 0, 400, 1080, 2400))
    }

    @Test
    fun `panelEditingTopSafeY nudges panel below status bar without jumping when already safe`() {
        // 面板原位于安全区内 -> 保持原位不跳动
        assertEquals(180, panelEditingTopSafeY(currentY = 180, insetTopPx = 96, fallbackTopPx = 48, screenHeightPx = 2400))
        // 面板紧贴状态栏 -> 轻推至安全 inset 下缘
        assertEquals(96, panelEditingTopSafeY(currentY = 32, insetTopPx = 96, fallbackTopPx = 48, screenHeightPx = 2400))
        // 系统未回报 inset 时回落到 fallback 安全顶距
        assertEquals(48, panelEditingTopSafeY(currentY = 10, insetTopPx = 0, fallbackTopPx = 48, screenHeightPx = 2400))
        // 异常超大 inset 被钳制在屏高 1/5 内，不把面板压出可用区
        assertEquals(480, panelEditingTopSafeY(currentY = 10, insetTopPx = 900, fallbackTopPx = 48, screenHeightPx = 2400))
    }
}
