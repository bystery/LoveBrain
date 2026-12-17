package com.lovebrain.app.service

import android.view.View
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import com.lovebrain.app.R
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 悬浮窗 flags 回滚与截屏瞬隐/恢复状态机守卫（无 Robolectric）：
 * 1. WindowManager.updateViewLayout 失败时必须回滚 LayoutParams.flags 与 y，防止永久抢占宿主焦点；
 * 2. 截屏瞬隐/恢复必须按严格顺序置零动画与 alpha，杜绝退出残影与恢复双闪；
 * 3. r2_08 P0-3：present/fadeOut/hideInstantly 入口必须清零 isHiddenForScreenshot 并复位 alpha=1f，
 *    杜绝截屏期间叠加 tempHide/fadeOut 或 updateLayout 失败导致永久 alpha=0 隐形。
 */
class OverlayPanelWindowFlagsRollbackTest {

    private data class PanelHarness(
        val host: OverlayWindowHost,
        val composeView: PanelComposeView,
        val params: WindowManager.LayoutParams,
        val window: OverlayPanelWindow
    )

    private fun createPanelHarness(): PanelHarness {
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
        return PanelHarness(host, composeView, params, window)
    }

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
    fun `hideForScreenshot and restoreFromScreenshot bypass animations in strict order and reset alpha on restore failure`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)

        // 截屏瞬隐：windowAnimations=0、alpha=0f、FLAG_NOT_TOUCHABLE、INVISIBLE 严格先于 updateLayout
        clearMocks(host, composeView, answers = false, childMocks = false)
        window.hideForScreenshot()
        assertFalse(window.isShowing)
        assertTrue(window.isOnScreen)
        assertEquals(0, params.windowAnimations)
        assertEquals(0f, params.alpha, 0.0001f)
        assertTrue(
            "截屏瞬隐必须附加 FLAG_NOT_TOUCHABLE",
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
        )
        verifyOrder {
            composeView.visibility = View.INVISIBLE
            host.updateLayout(composeView, params)
        }

        // 截屏恢复：windowAnimations=0、alpha=1f、清 FLAG_NOT_TOUCHABLE 并恢复 PASSIVE、updateLayout 严格先于 VISIBLE
        clearMocks(host, composeView, answers = false, childMocks = false)
        assertTrue(window.restoreFromScreenshot())
        assertTrue(window.isShowing)
        assertTrue(window.isOnScreen)
        assertEquals(0, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
        verifyOrder {
            host.updateLayout(composeView, params)
            composeView.visibility = View.VISIBLE
        }

        // 截屏期间外部临时隐藏：restoreFromScreenshot(restoreShowing = false) 不得亮回窗口且复位动画与 alpha
        window.hideForScreenshot()
        assertFalse(window.restoreFromScreenshot(restoreShowing = false))
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0)
        verify { composeView.visibility = View.GONE }
    }

    @Test
    fun `restoreFromScreenshot failure clears hidden state, resets alpha to 1f, and allows clean present recovery`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.hideForScreenshot()

        every { host.updateLayout(composeView, params) } answers {
            val isRestoreAttempt = params.windowAnimations == 0 &&
                params.alpha == 1f &&
                (params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0)
            !isRestoreAttempt
        }

        assertFalse(window.restoreFromScreenshot())
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        verify { composeView.visibility = View.GONE }

        // 失败回落后再次 present() 必须正常恢复可见、alpha=1f 与 PanelWindowAnimation
        every { host.updateLayout(composeView, params) } returns true
        assertTrue(window.present())
        assertTrue(window.isShowing)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `fadeOut during screenshot clears isHiddenForScreenshot and resets window alpha to 1f`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.hideForScreenshot()
        assertEquals(0f, params.alpha, 0.0001f)

        // 禁用系统动画让 finish 同步落地，直接核验 fadeOut 入口与收尾的状态清理
        every { host.animatorDisabled() } returns true
        var bubbleRevealed = false
        assertTrue(window.fadeOut { bubbleRevealed = true })

        assertTrue("fadeOut 完成后必须回调 revealBubble", bubbleRevealed)
        assertFalse(window.isShowing)
        assertFalse("fadeOut 入口必须清零 isHiddenForScreenshot", window.isOnScreen)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(0, params.windowAnimations)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        verify { composeView.visibility = View.GONE }

        // 截屏收尾晚到调用 restoreFromScreenshot 不得误恢复已收起的面板
        every { host.animatorDisabled() } returns false
        assertFalse(window.restoreFromScreenshot())
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)

        // 后续再次 present() 必须正常可见、alpha=1f 且恢复 PanelWindowAnimation
        assertTrue(window.present())
        assertTrue(window.isShowing)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `hideInstantly during screenshot clears hidden state and unconditionally resets alpha to 1f`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.hideForScreenshot()
        assertEquals(0f, params.alpha, 0.0001f)

        window.hideInstantly()
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        verify { composeView.visibility = View.GONE }

        assertFalse(window.restoreFromScreenshot())
        assertFalse(window.isShowing)
        assertEquals(1f, params.alpha, 0.0001f)

        // 即使 hideForScreenshot 时 updateLayout 失败，hideInstantly 仍必须复位 alpha=1f 并清零状态
        assertTrue(window.present())
        every { host.updateLayout(composeView, params) } returns false
        window.hideForScreenshot()
        assertEquals(0f, params.alpha, 0.0001f)
        window.hideInstantly()
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
    }

    @Test
    fun `present during screenshot clears stale screenshot state and restores PanelWindowAnimation`() {
        val (_, _, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.hideForScreenshot()
        assertEquals(0f, params.alpha, 0.0001f)
        assertEquals(0, params.windowAnimations)

        assertTrue(window.present())
        assertTrue(window.isShowing)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)

        // 迟到的 restoreFromScreenshot 不得误改已重新展示的面板
        assertFalse(window.restoreFromScreenshot())
        assertTrue(window.isShowing)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
    }

    @Test
    fun `bubble hideForScreenshot uses GONE with zero alpha and restoreAfterScreenshot resets alpha to 1f safely`() {
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val bubbleView = mockk<ComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams().apply {
            width = 168
            height = 168
            flags = bubbleWindowFlags()
        }

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 2400
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.overlayParams(any(), any(), any()) } returns params
        every { host.newComposeView() } returns bubbleView
        every { bubbleView.layoutParams } returns params
        every { host.attach(bubbleView, params, "bubble") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(bubbleView, params) } returns true

        val bubble = OverlayBubbleWindow(
            host = host,
            onTogglePanel = {},
            isPanelShowing = { false },
            onUserInteraction = {}
        )
        assertEquals(OverlayAttach.ATTACHED, bubble.attach())
        assertTrue(bubble.isVisible)
        assertFalse(bubble.isHiddenForScreenshotState)

        // 截屏瞬隐：windowAnimations=0、alpha=0f、View.GONE 严格先于 updateLayout
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.hideForScreenshot()
        assertFalse(bubble.isVisible)
        assertTrue(bubble.isHiddenForScreenshotState)
        assertEquals(0, params.windowAnimations)
        assertEquals(0f, params.alpha, 0.0001f)
        verifyOrder {
            bubbleView.visibility = View.GONE
            host.updateLayout(bubbleView, params)
        }

        // 截屏恢复：先 updateLayout 复位 alpha=1f、windowAnimations=0，再置 View.VISIBLE
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.restoreAfterScreenshot()
        assertTrue(bubble.isVisible)
        assertFalse(bubble.isHiddenForScreenshotState)
        assertEquals(0, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        verifyOrder {
            host.updateLayout(bubbleView, params)
            bubbleView.visibility = View.VISIBLE
        }

        // 面板已展开时球原本 GONE：截屏瞬隐后再 restoreAfterScreenshot 不得误亮悬浮球，但必须复位 alpha=1f
        bubble.hideForPanel()
        assertFalse(bubble.isVisible)
        bubble.hideForScreenshot()
        assertFalse(bubble.isHiddenForScreenshotState)
        assertEquals(0f, params.alpha, 0.0001f)
        bubble.restoreAfterScreenshot()
        assertFalse(bubble.isVisible)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(0, params.windowAnimations)
        verify { bubbleView.visibility = View.GONE }
    }
}
