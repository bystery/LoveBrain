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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 悬浮窗 flags 回滚与截屏瞬隐/恢复状态机守卫（无 Robolectric）：
 * 1. WindowManager.updateViewLayout 失败时必须原子回滚 LayoutParams 与 y，防止永久抢占宿主焦点；
 * 2. 截屏瞬隐/恢复必须按严格顺序置零动画与 alpha，杜绝退出残影与恢复双闪；
 * 3. present/fadeOut/hideInstantly/restoreFromScreenshot 必须守住隐藏态 FLAG_NOT_TOUCHABLE，
 *    且失败回滚绝不能把 alpha/windowAnimations 回滚成截屏瞬隐的 0f/0。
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
        var viewVisibility = View.GONE
        every { composeView.visibility } answers { viewVisibility }
        every { composeView.visibility = any() } answers { viewVisibility = firstArg() }
        every { composeView.layoutParams } returns params
        every { composeView.measuredHeight } returns 600
        every { host.attach(composeView, any(), "panel") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(composeView, params, tag = any()) } returns true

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
        var viewVisibility = View.GONE
        every { composeView.visibility } answers { viewVisibility }
        every { composeView.visibility = any() } answers { viewVisibility = firstArg() }
        every { composeView.layoutParams } returns params
        every { host.attach(composeView, any(), "panel") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(composeView, params, tag = any()) } returns false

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
            host.updateLayout(composeView, params, tag = any())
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
            host.updateLayout(composeView, params, tag = any())
            composeView.visibility = View.VISIBLE
        }

        // 截屏期间外部临时隐藏：restoreFromScreenshot(restoreShowing = false) 不得亮回窗口，复位动画与 alpha 且保留 FLAG_NOT_TOUCHABLE
        window.hideForScreenshot()
        assertFalse(window.restoreFromScreenshot(restoreShowing = false))
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        assertTrue(
            "隐藏态 restoreFromScreenshot(restoreShowing = false) 必须保留 FLAG_NOT_TOUCHABLE",
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
        )
        verify { composeView.visibility = View.GONE }
    }

    @Test
    fun `restoreFromScreenshot preserves FLAG_NOT_TOUCHABLE on hidden window across non-restoring paths and failures`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.hideForScreenshot()
        assertTrue(window.isHiddenForScreenshotState)

        // 1. restoreShowing = false 且 wasHiddenForScreenshot = true：必须保留 FLAG_NOT_TOUCHABLE
        clearMocks(host, composeView, answers = false, childMocks = false)
        assertFalse(window.restoreFromScreenshot(restoreShowing = false))
        assertFalse(window.isShowing)
        assertFalse(window.isHiddenForScreenshotState)
        assertEquals(View.GONE, composeView.visibility)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertTrue(
            "restoreShowing=false 不得摘除隐藏窗的 FLAG_NOT_TOUCHABLE",
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
        )
        verify(exactly = 1) { host.updateLayout(composeView, params, tag = any()) }

        // 2. 再次进入截屏瞬隐后调用无参 restoreFromScreenshot（早退分支）：必须保留 FLAG_NOT_TOUCHABLE
        assertTrue(window.present())
        window.hideForScreenshot()
        clearMocks(host, composeView, answers = false, childMocks = false)
        assertFalse(window.restoreFromScreenshot(restoreShowing = false))
        clearMocks(host, composeView, answers = false, childMocks = false)
        assertFalse(window.restoreFromScreenshot())
        assertTrue(
            "隐藏态早退分支不得摘除 FLAG_NOT_TOUCHABLE",
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
        )
        verify(exactly = 1) { host.updateLayout(composeView, params, tag = any()) }

        // 3. restoreFromScreenshot() 时 focus 切回 PASSIVE 失败：必须回落隐藏态、保留 FLAG_NOT_TOUCHABLE 且允许后续重开
        assertTrue(window.present())
        window.onInputIntent("msg_input")
        window.onInputFocusChanged("msg_input", true)
        every { host.updateLayout(composeView, params, tag = any()) } answers {
            thirdArg<String>() != "panel_flags"
        }
        window.hideForScreenshot()
        assertFalse(window.restoreFromScreenshot())
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(View.GONE, composeView.visibility)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(
            "focus.setMode(PASSIVE) 失败早退不得摘除隐藏窗的 FLAG_NOT_TOUCHABLE",
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0
        )

        every { host.updateLayout(composeView, params, tag = any()) } returns true
        assertTrue(window.present())
        assertTrue(window.isShowing)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `present failure never leaves dead unfocusable GONE shell or rolls back to 0 alpha`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.applyFlags(panelFlagsFor(PanelFocusMode.EDITING))
        window.hideForScreenshot()
        assertEquals(0f, params.alpha, 0.0001f)
        assertEquals(0, params.windowAnimations)

        // present() 时 updateLayout 失败：绝不能把 alpha/windowAnimations 回滚成 0f/0，也不能留成无 NOT_TOUCHABLE 的 GONE 壳
        every { host.updateLayout(composeView, params, tag = any()) } returns false
        assertFalse(window.present())
        assertFalse(window.isShowing)
        assertFalse(window.isOnScreen)
        assertEquals(View.GONE, composeView.visibility)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(R.style.PanelWindowAnimation, params.windowAnimations)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)

        // 下一次 present() 必须能干净恢复
        every { host.updateLayout(composeView, params, tag = any()) } returns true
        assertTrue(window.present())
        assertTrue(window.isShowing)
        assertEquals(View.VISIBLE, composeView.visibility)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `restoreFromScreenshot failure clears hidden state, resets alpha to 1f, and allows clean present recovery`() {
        val (host, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())
        window.hideForScreenshot()

        every { host.updateLayout(composeView, params, tag = any()) } answers {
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
        every { host.updateLayout(composeView, params, tag = any()) } returns true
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
        every { host.updateLayout(composeView, params, tag = any()) } returns false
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
        every { host.updateLayout(bubbleView, params, tag = any()) } returns true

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
            host.updateLayout(bubbleView, params, tag = any())
        }

        // 截屏恢复：先 updateLayout 复位 alpha=1f、windowAnimations=0，再置 View.VISIBLE
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.restoreAfterScreenshot()
        assertTrue(bubble.isVisible)
        assertFalse(bubble.isHiddenForScreenshotState)
        assertEquals(0, params.windowAnimations)
        assertEquals(1f, params.alpha, 0.0001f)
        verifyOrder {
            host.updateLayout(bubbleView, params, tag = any())
            bubbleView.visibility = View.VISIBLE
        }

        // 面板已展开时球原本 GONE：hideForScreenshot 不记瞬隐标记，随后 restoreAfterScreenshot 必须直接早退，
        // 既不误亮悬浮球，也不触碰布局/alpha（面板态本就无瞬隐残留，球的复位由后续 makeVisible 负责）
        bubble.hideForPanel()
        assertFalse(bubble.isVisible)
        val xBeforeRestore = params.x
        val yBeforeRestore = params.y
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.hideForScreenshot()
        assertFalse(bubble.isHiddenForScreenshotState)
        assertEquals(0f, params.alpha, 0.0001f)
        verify { bubbleView.visibility = View.GONE }
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.restoreAfterScreenshot()
        assertFalse(bubble.isVisible)
        verify(exactly = 0) { host.updateLayout(bubbleView, params, tag = any()) }
        assertEquals("未瞬隐早退不得重算坐标", xBeforeRestore, params.x)
        assertEquals("未瞬隐早退不得重算坐标", yBeforeRestore, params.y)

        // 球已可见时调用 restoreAfterScreenshot(restoreVisible = false) 同样直接早退，保持可见态，不闪烁隐藏
        bubble.makeVisible()
        assertTrue(bubble.isVisible)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(0, params.windowAnimations)
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.restoreAfterScreenshot(restoreVisible = false)
        assertTrue(bubble.isVisible)
        verify(exactly = 0) { host.updateLayout(bubbleView, params, tag = any()) }
        assertEquals(View.VISIBLE, bubbleView.visibility)
    }

    @Test
    fun `bubble restoreAfterScreenshot never lifts a bubble that was never hidden for screenshot`() {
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
        every { host.updateLayout(bubbleView, params, tag = any()) } returns true

        val bubble = OverlayBubbleWindow(
            host = host,
            onTogglePanel = {},
            isPanelShowing = { false },
            onUserInteraction = {}
        )
        assertEquals(OverlayAttach.ATTACHED, bubble.attach())

        // 球停在屏幕顶部 y=10px（高于 48dp=144px 安全区下限），从未被截屏瞬隐
        params.y = 10
        assertFalse(bubble.isHiddenForScreenshotState)
        clearMocks(host, bubbleView, answers = false, childMocks = false)

        // 默认参数与显式 restoreVisible = true 两条入口都必须早退：不重算坐标、不 updateLayout、不改 alpha
        bubble.restoreAfterScreenshot()
        bubble.restoreAfterScreenshot(restoreVisible = true)
        assertEquals("未瞬隐时 y 不得被 bubbleCorrectedOrigin 抬到 48dp", 10, params.y)
        verify(exactly = 0) { host.updateLayout(bubbleView, params, tag = any()) }
        assertTrue(bubble.isVisible)
    }

    @Test
    fun `bubble restoreAfterScreenshot with restoreVisible false on hidden bubble resets alpha without revealing`() {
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
        every { host.updateLayout(bubbleView, params, tag = any()) } returns true

        val bubble = OverlayBubbleWindow(
            host = host,
            onTogglePanel = {},
            isPanelShowing = { false },
            onUserInteraction = {}
        )
        assertEquals(OverlayAttach.ATTACHED, bubble.attach())
        bubble.hideForScreenshot()
        assertTrue(bubble.isHiddenForScreenshotState)
        assertEquals(0f, params.alpha, 0.0001f)

        // 瞬隐态下 restoreVisible = false（服务 STOPPED / TEMP_HIDDEN 路径）：必须复位 alpha=1f 但不亮球
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        bubble.restoreAfterScreenshot(restoreVisible = false)
        assertFalse(bubble.isHiddenForScreenshotState)
        assertFalse(bubble.isVisible)
        assertEquals(1f, params.alpha, 0.0001f)
        assertEquals(0, params.windowAnimations)
        verify(exactly = 1) { host.updateLayout(bubbleView, params, tag = any()) }
        verify(exactly = 0) { bubbleView.visibility = View.VISIBLE }
    }

    @Test
    fun `bubble refreshDisplaySettings rolls back params and sizeDp when updateLayout fails`() {
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val bubbleView = mockk<ComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams().apply {
            width = 168
            height = 168
            flags = bubbleWindowFlags()
        }
        var sizeDp = 56

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 2400
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.overlayParams(any(), any(), any()) } returns params
        every { host.newComposeView() } returns bubbleView
        every { bubbleView.layoutParams } returns params
        every { host.attach(bubbleView, params, "bubble") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(bubbleView, params, tag = any()) } returns true

        val bubble = OverlayBubbleWindow(
            host = host,
            onTogglePanel = {},
            isPanelShowing = { false },
            onUserInteraction = {},
            bubbleSizeDp = { sizeDp }
        )
        assertEquals(OverlayAttach.ATTACHED, bubble.attach())
        assertEquals(168, params.width)
        assertEquals(168, params.height)

        // 球停在右下角，换大档后按新球径 clamp 会同时改动 x/y；updateLayout 失败必须全部回滚
        params.x = 1080 - 168
        params.y = 2400 - 168
        sizeDp = 64
        val snapX = params.x
        val snapY = params.y
        every { host.updateLayout(bubbleView, params, tag = any()) } returns false

        assertFalse("updateLayout 失败时 refreshDisplaySettings 必须返回 false", bubble.refreshDisplaySettings())
        assertEquals("width 必须回滚", 168, params.width)
        assertEquals("height 必须回滚", 168, params.height)
        assertEquals("x 必须回滚", snapX, params.x)
        assertEquals("y 必须回滚", snapY, params.y)

        // bubbleUi.sizeDp 回滚后，下一次按同一档位换档仍会被视为真实变更并重新提交
        every { host.updateLayout(bubbleView, params, tag = any()) } returns true
        assertTrue(bubble.refreshDisplaySettings())
        assertEquals(192, params.width)
        assertEquals(192, params.height)
        assertEquals(1080 - 192, params.x)
        assertEquals(2400 - 192, params.y)
    }

    @Test
    fun `bubble refreshDisplaySettings applies new size and clamps position when updateLayout succeeds`() {
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val bubbleView = mockk<ComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams().apply {
            width = 168
            height = 168
            flags = bubbleWindowFlags()
        }
        var sizeDp = 56

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 2400
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.overlayParams(any(), any(), any()) } returns params
        every { host.newComposeView() } returns bubbleView
        every { bubbleView.layoutParams } returns params
        every { host.attach(bubbleView, params, "bubble") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(bubbleView, params, tag = any()) } returns true

        val bubble = OverlayBubbleWindow(
            host = host,
            onTogglePanel = {},
            isPanelShowing = { false },
            onUserInteraction = {},
            bubbleSizeDp = { sizeDp }
        )
        assertEquals(OverlayAttach.ATTACHED, bubble.attach())

        // 档位未变：不得触碰布局
        params.x = 900
        params.y = 2300
        clearMocks(host, bubbleView, answers = false, childMocks = false)
        assertTrue(bubble.refreshDisplaySettings())
        verify(exactly = 0) { host.updateLayout(bubbleView, params, tag = any()) }
        assertEquals(168, params.width)

        // 档位变大：窗口宽高同步为新球径，越界位置按新球径 clamp
        sizeDp = 64
        assertTrue(bubble.refreshDisplaySettings())
        assertEquals(192, params.width)
        assertEquals(192, params.height)
        assertEquals(1080 - 192, params.x)
        assertEquals(2400 - 192, params.y)
    }

    @Test
    fun `ensureCreated, present, and resize use fixed maxHeightCapPx height instead of WRAP_CONTENT`() {
        var persistedSize: Pair<Int, Int>? = null
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val composeView = mockk<PanelComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams()

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 2400
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.animatorDisabled() } returns false
        every { host.overlayParams(any(), any(), any()) } answers {
            val (w, h, f) = Triple(firstArg<Int>(), secondArg<Int>(), thirdArg<Int>())
            params.width = w
            params.height = h
            params.flags = f
            params
        }
        every { host.newPanelComposeView(any()) } returns composeView
        var viewVisibility = View.GONE
        every { composeView.visibility } answers { viewVisibility }
        every { composeView.visibility = any() } answers { viewVisibility = firstArg() }
        every { composeView.layoutParams } returns params
        every { host.attach(composeView, params, "panel") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(composeView, params, tag = any()) } returns true

        val window = OverlayPanelWindow(
            host = host,
            bubbleOrigin = { 0 to 200 },
            initialWidth = 900,
            initialHeight = 0,
            persistSize = { w, h -> persistedSize = w to h },
            content = {}
        )

        val expectedDefaultCap = panelDefaultMaxHeightCap(2400) { it * 3 }
        assertEquals(expectedDefaultCap, window.currentMaxHeightCapPx)

        // 1. ensureCreated 必须传入固定像素高度，绝非 WRAP_CONTENT；首帧 GONE 带 FLAG_NOT_TOUCHABLE
        assertEquals(OverlayAttach.ATTACHED, window.ensureCreated())
        assertNotEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(expectedDefaultCap, params.height)
        assertEquals(900, params.width)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)

        // 2. present 必须保持固定高度 = currentMaxHeightCapPx、清掉 FLAG_NOT_TOUCHABLE、只做一次 updateLayout
        assertTrue(window.present())
        assertNotEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(expectedDefaultCap, params.height)
        assertEquals(window.currentMaxHeightCapPx, params.height)
        assertEquals(900, params.width)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
        verify(exactly = 1) { host.updateLayout(composeView, params, tag = any()) }

        // 3. present(restorePosition = true) 必须按固定 (p.width, p.height) 钳制越界位置，不受 measuredHeight=600 影响
        params.x = 500
        params.y = 2000
        assertTrue(window.present(restorePosition = true))
        assertEquals(2400 - expectedDefaultCap, params.y)
        assertEquals(1080 - 900, params.x)

        // 4. resize 必须把 p.width、p.height、currentMaxHeightCapPx 同步为固定像素值，且按固定宽高钳制 x/y
        params.x = 300
        params.y = 1800
        val requestedH = 1500
        val expectedResizedCap = panelClampedMaxHeightCap(requestedH, 2400) { it * 3 }
        window.resize(960, requestedH)
        assertEquals(960, params.width)
        assertNotEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(expectedResizedCap, params.height)
        assertEquals(expectedResizedCap, window.currentMaxHeightCapPx)
        assertEquals(1080 - 960, params.x)
        assertEquals(2400 - expectedResizedCap, params.y)

        window.commitSize()
        assertEquals(960 to expectedResizedCap, persistedSize)
    }

    @Test
    fun `present, applyFlags, resize, and move roll back all LayoutParams and maxHeightCapPx atomically when updateLayout fails`() {
        var persistedSize: Pair<Int, Int>? = null
        var currentScreenH = 2400
        val host = mockk<OverlayWindowHost>(relaxed = true)
        val composeView = mockk<PanelComposeView>(relaxed = true)
        val params = WindowManager.LayoutParams()

        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } answers { currentScreenH }
        every { host.dp(any()) } answers { firstArg<Int>() * 3 }
        every { host.animatorDisabled() } returns false
        every { host.overlayParams(any(), any(), any()) } answers {
            val (w, h, f) = Triple(firstArg<Int>(), secondArg<Int>(), thirdArg<Int>())
            params.width = w
            params.height = h
            params.flags = f
            params
        }
        every { host.newPanelComposeView(any()) } returns composeView
        var viewVisibility = View.GONE
        every { composeView.visibility } answers { viewVisibility }
        every { composeView.visibility = any() } answers { viewVisibility = firstArg() }
        every { composeView.layoutParams } returns params
        every { host.attach(composeView, params, "panel") } returns OverlayAttach.ATTACHED
        every { host.updateLayout(composeView, params, tag = any()) } returns true

        val window = OverlayPanelWindow(
            host = host,
            bubbleOrigin = { 0 to 200 },
            initialWidth = 900,
            initialHeight = 1200,
            persistSize = { w, h -> persistedSize = w to h },
            content = {}
        )
        assertEquals(OverlayAttach.ATTACHED, window.ensureCreated())
        assertTrue(window.present())
        window.hideInstantly()

        // 1. present 失败回滚：屏幕变矮导致 targetCap 实际缩小（1200 -> 760），updateLayout 失败必须全量回滚
        currentScreenH = 1000
        val snapPresentFlags = params.flags
        val snapPresentW = params.width
        val snapPresentH = params.height
        val snapPresentX = params.x
        val snapPresentY = params.y
        val snapPresentAlpha = params.alpha
        val snapPresentAnim = params.windowAnimations
        val snapPresentCap = window.currentMaxHeightCapPx

        every { host.updateLayout(composeView, params, tag = any()) } returns false
        assertFalse(window.present())
        assertFalse(window.isShowing)
        assertEquals(snapPresentFlags, params.flags)
        assertEquals(snapPresentW, params.width)
        assertEquals(snapPresentH, params.height)
        assertEquals(snapPresentX, params.x)
        assertEquals(snapPresentY, params.y)
        assertEquals(snapPresentAlpha, params.alpha, 0.0001f)
        assertEquals(snapPresentAnim, params.windowAnimations)
        assertEquals(snapPresentCap, window.currentMaxHeightCapPx)
        currentScreenH = 2400

        // 2. applyFlags 失败回滚：校验 flags/width/height/x/y/alpha/windowAnimations/maxHeightCapPx 全量原子回滚
        params.y = 20 // 低于 fallbackTopPx(72)，进 EDITING 时会触发 panelEditingTopSafeY 上推
        val snapApplyFlags = params.flags
        val snapApplyW = params.width
        val snapApplyH = params.height
        val snapApplyX = params.x
        val snapApplyY = params.y
        val snapApplyAlpha = params.alpha
        val snapApplyAnim = params.windowAnimations
        val snapApplyCap = window.currentMaxHeightCapPx

        assertFalse(window.applyFlags(panelFlagsFor(PanelFocusMode.EDITING)))
        assertEquals(snapApplyFlags, params.flags)
        assertEquals(snapApplyW, params.width)
        assertEquals(snapApplyH, params.height)
        assertEquals(snapApplyX, params.x)
        assertEquals(snapApplyY, params.y)
        assertEquals(snapApplyAlpha, params.alpha, 0.0001f)
        assertEquals(snapApplyAnim, params.windowAnimations)
        assertEquals(snapApplyCap, window.currentMaxHeightCapPx)

        // 3. resize 失败回滚：校验 width/height/x/y/flags/alpha/windowAnimations/maxHeightCapPx/panelW 全量回滚
        params.x = 100
        params.y = 2000
        val snapResizeFlags = params.flags
        val snapResizeW = params.width
        val snapResizeH = params.height
        val snapResizeX = params.x
        val snapResizeY = params.y
        val snapResizeAlpha = params.alpha
        val snapResizeAnim = params.windowAnimations
        val snapResizeCap = window.currentMaxHeightCapPx

        window.resize(1020, 1800)
        assertEquals(snapResizeFlags, params.flags)
        assertEquals(snapResizeW, params.width)
        assertEquals(snapResizeH, params.height)
        assertEquals(snapResizeX, params.x)
        assertEquals(snapResizeY, params.y)
        assertEquals(snapResizeAlpha, params.alpha, 0.0001f)
        assertEquals(snapResizeAnim, params.windowAnimations)
        assertEquals(snapResizeCap, window.currentMaxHeightCapPx)
        window.commitSize()
        assertEquals(900 to snapResizeCap, persistedSize)

        // 4. move 失败回滚：x/y 恢复原值
        every { host.updateLayout(composeView, params, tag = any()) } returns true
        assertTrue(window.present())
        val snapMoveX = params.x
        val snapMoveY = params.y
        every { host.updateLayout(composeView, params, tag = any()) } returns false
        window.move(200f, 300f)
        assertEquals(snapMoveX, params.x)
        assertEquals(snapMoveY, params.y)
    }

    @Test
    fun `move prefers stable LayoutParams width and height over unsynchronized view dimensions`() {
        val (_, composeView, params, window) = createPanelHarness()
        assertTrue(window.present())

        // 模拟刚 present 完毕、View 尚未走完 layout pass（cv.width == 0, cv.height == 0）
        every { composeView.width } returns 0
        every { composeView.height } returns 0

        // 往右下猛拖：必须按固定 p.width(900) 与 p.height(1200) 钳制，而非 0
        window.move(2000f, 2000f)
        assertEquals(1080 - params.width, params.x)
        assertEquals(2400 - params.height, params.y)
        assertEquals(2400 - window.currentMaxHeightCapPx, params.y)
    }
}
