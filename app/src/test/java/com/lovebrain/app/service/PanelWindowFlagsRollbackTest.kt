package com.lovebrain.app.service

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.AppConfig
import com.lovebrain.app.core.testing.UiProbeApplication
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 覆盖从 post-1.4.2 (4c33f9c5) 移植的 OverlayPanelWindow 关键修复：
 * 1. updateLayout 失败时必须回滚 LayoutParams.flags，防止永久抢宿主焦点；
 * 2. OverlayTextToolbar 显示期间 ACTION_OUTSIDE 不得释放输入；
 * 3. hideInstantly 必须先释放输入（防孤儿选词菜单残留）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class PanelWindowFlagsRollbackTest {

    private fun setupPanel(
        persistSize: (Int, Int) -> Unit = { _, _ -> },
        updateResult: () -> Boolean
    ): Triple<OverlayPanelWindow, PanelComposeView, WindowManager.LayoutParams> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        lateinit var cv: PanelComposeView
        val params = WindowManager.LayoutParams(
            300, 420,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            panelFlagsFor(PanelFocusMode.PASSIVE),
            android.graphics.PixelFormat.RGBA_8888
        )
        val host = mockk<OverlayWindowHost>(relaxed = true)
        every { host.dp(any()) } answers { firstArg<Int>() }
        every { host.screenWidth() } returns 1080
        every { host.screenHeight() } returns 1920
        every { host.overlayParams(any(), any(), any()) } answers {
            params.width = firstArg()
            params.height = secondArg()
            params.flags = thirdArg()
            params
        }
        every { host.newPanelComposeView(any()) } answers {
            PanelComposeView(ctx, firstArg()).also { cv = it }
        }
        every { host.attach(any(), any(), any()) } answers {
            cv.layoutParams = secondArg()
            OverlayAttach.ATTACHED
        }
        every { host.updateLayout(any(), any()) } answers { updateResult() }

        val panel = OverlayPanelWindow(
            host = host,
            bubbleOrigin = { null },
            initialWidth = 300,
            initialHeight = 420,
            persistSize = persistSize,
            content = {}
        )
        assertEquals(OverlayAttach.ATTACHED, panel.ensureCreated())
        return Triple(panel, cv, params)
    }

    @Test
    fun `applyFlags rolls back LayoutParams flags when host updateLayout fails`() {
        var allowUpdate = false
        val (panel, _, params) = setupPanel { allowUpdate }
        val passiveFlags = panelFlagsFor(PanelFocusMode.PASSIVE)
        val editingFlags = panelFlagsFor(PanelFocusMode.EDITING)

        assertEquals(passiveFlags, params.flags)
        assertFalse(panel.applyFlags(editingFlags))
        assertEquals(
            "updateLayout 失败时 LayoutParams.flags 必须回滚到 PASSIVE",
            passiveFlags,
            params.flags
        )

        allowUpdate = true
        assertTrue(panel.applyFlags(editingFlags))
        assertEquals(editingFlags, params.flags)
    }

    @Test
    fun `restoration stays hidden if window manager rejects passive flags`() {
        var allowUpdate = true
        val (panel, cv, params) = setupPanel { allowUpdate }
        assertTrue(panel.present())
        panel.onInputFocusChanged("reply_input", focused = true)
        assertEquals(panelFlagsFor(PanelFocusMode.EDITING), params.flags)

        allowUpdate = false
        panel.hideInstantly()
        assertFalse(panel.present(restorePosition = true))
        assertEquals(View.GONE, cv.visibility)
        assertFalse(panel.isShowing)

        allowUpdate = true
        assertTrue(panel.present(restorePosition = true))
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `outside touch keeps editing when text toolbar probe reports showing and releases once hidden`() {
        val (panel, cv, params) = setupPanel { true }
        assertTrue(panel.present())
        var toolbarShowing = true
        panel.registerTextToolbarShowingProbe { toolbarShowing }

        panel.onInputFocusChanged("reply_input", focused = true)
        assertEquals(panelFlagsFor(PanelFocusMode.EDITING), params.flags)

        val outside = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0)
        cv.dispatchTouchEvent(outside)
        assertEquals(
            "工具栏显示期间 ACTION_OUTSIDE 不得释放输入",
            panelFlagsFor(PanelFocusMode.EDITING),
            params.flags
        )

        toolbarShowing = false
        cv.dispatchTouchEvent(outside)
        assertEquals(
            "工具栏收起后 ACTION_OUTSIDE 应释放输入回 PASSIVE",
            panelFlagsFor(PanelFocusMode.PASSIVE),
            params.flags
        )
        outside.recycle()
    }

    @Test
    fun `hideInstantly releases editing focus to prevent orphan popup menu`() {
        val (panel, cv, params) = setupPanel { true }
        assertTrue(panel.present())
        assertTrue(panel.isOnScreen)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(420, panel.currentMaxHeightCapPx)

        var clearCalled = false
        panel.registerClearFocusCallback { clearCalled = true }
        panel.onInputFocusChanged("reply_input", focused = true)
        assertEquals(panelFlagsFor(PanelFocusMode.EDITING), params.flags)

        panel.hideInstantly()
        assertFalse(panel.isOnScreen)
        assertEquals(View.GONE, cv.visibility)
        assertTrue(clearCalled)
        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `touch cancellation releases confirmed input focus`() {
        val (panel, cv, params) = setupPanel { true }
        assertTrue(panel.present())
        panel.onInputFocusChanged("reply_input", focused = true)
        val cancel = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        cv.dispatchTouchEvent(cancel)
        cancel.recycle()

        assertEquals(panelFlagsFor(PanelFocusMode.PASSIVE), params.flags)
    }

    @Test
    fun `temporary hide preserves the panel position and adaptive height cap`() {
        val (panel, _, params) = setupPanel { true }
        assertTrue(panel.present())
        panel.move(110f, 150f)
        val moved = params.x to params.y
        panel.hideInstantly()
        assertTrue(panel.present(restorePosition = true))

        assertEquals(moved, params.x to params.y)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(420, panel.currentMaxHeightCapPx)
    }

    @Test
    fun `resize persists width and maximum height only on commit`() {
        var saved: Pair<Int, Int>? = null
        val (panel, _, params) = setupPanel(persistSize = { w, h -> saved = w to h }) { true }
        assertTrue(panel.present())

        panel.resize(AppConfig.PANEL_MAX_W, AppConfig.PANEL_MAX_H)
        assertEquals(AppConfig.PANEL_MAX_W, params.width)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(AppConfig.PANEL_MAX_H, panel.currentMaxHeightCapPx)
        assertEquals(null, saved)

        panel.commitSize()
        assertEquals(AppConfig.PANEL_MAX_W to AppConfig.PANEL_MAX_H, saved)
    }
}
