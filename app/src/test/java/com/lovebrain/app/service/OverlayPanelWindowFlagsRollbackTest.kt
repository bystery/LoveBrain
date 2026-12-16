package com.lovebrain.app.service

import android.view.WindowManager
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 悬浮窗 flags 回滚守卫（无 Robolectric）：
 * 当 WindowManager.updateViewLayout 失败时，必须回滚 LayoutParams.flags 与 y，
 * 防止 FLAG_NOT_FOCUSABLE 丢失导致悬浮窗永久抢占宿主输入法焦点。
 */
class OverlayPanelWindowFlagsRollbackTest {

    @Test
    fun `applyFlags rolls back params flags and y when updateLayout fails`() {
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val composeView = mockk<PanelComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams().apply {
            flags = panelFlagsFor(PanelFocusMode.PASSIVE)
            y = 120
        }

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 2400
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.newPanelComposeView(any()) } returns composeView
        every { composeView.layoutParams } returns params
        every { host.attach(composeView, any(), "panel") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(composeView, params) } returns false

        val window = OverlayPanelWindow(
            host = host,
            bubbleOrigin = { 0 to 200 },
            initialWidth = 900,
            initialHeight = 0,
            persistSize = { _, _ -> },
            content = {}
        )
        assertEquals(OverlayAttach.ATTACHED, window.ensureCreated())

        val previousFlags = params.flags
        val previousY = params.y
        val editingFlags = panelFlagsFor(PanelFocusMode.EDITING)

        val applied = window.applyFlags(editingFlags)

        assertFalse("updateLayout 失败时 applyFlags 必须返回 false", applied)
        assertEquals("flags 必须回滚为 PASSIVE", previousFlags, params.flags)
        assertTrue(
            "回滚后必须仍带 FLAG_NOT_FOCUSABLE，防止永久抢宿主焦点",
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0
        )
        assertEquals("y 坐标必须同步回滚", previousY, params.y)
    }
}
