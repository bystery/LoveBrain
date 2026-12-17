package com.lovebrain.app.service

import android.view.View
import android.view.WindowManager
import com.lovebrain.app.R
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

    @Test
    fun `hideForScreenshot and restoreFromScreenshot bypass window animations and preserve normal dismiss animation`() {
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val composeView = mockk<PanelComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams().apply {
            flags = panelFlagsFor(PanelFocusMode.PASSIVE)
            y = 120
        }

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 2400
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.animatorDisabled() } returns false
        every { host.newPanelComposeView(any()) } returns composeView
        every { composeView.layoutParams } returns params
        every { composeView.measuredHeight } returns 600
        every { host.attach(composeView, any(), "panel") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(composeView, params) } returns true

        val window = OverlayPanelWindow(
            host = host,
            bubbleOrigin = { 0 to 200 },
            initialWidth = 900,
            initialHeight = 0,
            persistSize = { _, _ -> },
            content = {}
        )
        assertEquals(OverlayAttach.ATTACHED, window.ensureCreated())
        assertTrue(window.present())
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)

        // 截屏瞬隐：清除窗口动画、窗口层 alpha=0 且 INVISIBLE，保留 isShowing=false / isOnScreen=true
        window.hideForScreenshot()
        assertFalse(window.isShowing)
        assertTrue(window.isOnScreen)
        assertEquals(0, params.windowAnimations)
        assertEquals(0f, params.alpha, 0.0001f)
        io.mockk.verify { composeView.visibility = View.INVISIBLE }

        // 截屏恢复：保持 windowAnimations=0、alpha=1f、PASSIVE、VISIBLE，避免淡入闪烁
        assertTrue(window.restoreFromScreenshot())
        assertTrue(window.isShowing)
        assertEquals(0, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
        io.mockk.verify { composeView.visibility = View.VISIBLE }

        // 若截屏期间外部临时隐藏，restoreFromScreenshot(restoreShowing = false) 不得亮回窗口且复位动画
        window.hideForScreenshot()
        assertFalse(window.restoreFromScreenshot(restoreShowing = false))
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        io.mockk.verify { composeView.visibility = View.GONE }
    }
}
