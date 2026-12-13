package com.lovebrain.app.service

import android.content.Context
import android.view.MotionEvent
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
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
 * 残留 #8：拖动条 / 缩放手柄拖面板时，面板自身在手指下面移动，
 * 抬指与系统补派的 ACTION_OUTSIDE 不保证同序——那一记 OUTSIDE 不是「点到窗外」。
 *
 * 两层各钉一遍：纯函数逐值钉判据；真实 PanelComposeView 派发 OUTSIDE 钉窗口侧行为。
 */
class OutsideCollapseGuardPureTest {

    @Test
    fun `a plain outside tap still collapses when the setting is on`() {
        assertTrue(OutsideCollapseGuard.shouldCollapse(gestureActive = false, gestureEndedAtMs = -1L, nowMs = 0L, autoCollapseEnabled = true))
    }

    @Test
    fun `an outside event during a geometry gesture never collapses`() {
        assertFalse(
            OutsideCollapseGuard.shouldCollapse(
                gestureActive = true, gestureEndedAtMs = -1L, nowMs = 5_000L, autoCollapseEnabled = true
            )
        )
    }

    @Test
    fun `the grace window after release absorbs a late outside event then reopens`() {
        val ended = 10_000L
        assertFalse(OutsideCollapseGuard.shouldCollapse(false, ended, ended, autoCollapseEnabled = true))
        assertFalse(
            OutsideCollapseGuard.shouldCollapse(false, ended, ended + OutsideCollapseGuard.RELEASE_GRACE_MS, autoCollapseEnabled = true)
        )
        assertTrue(
            OutsideCollapseGuard.shouldCollapse(
                false, ended, ended + OutsideCollapseGuard.RELEASE_GRACE_MS + 1, autoCollapseEnabled = true
            )
        )
    }

    @Test
    fun `the setting being off wins over everything`() {
        assertFalse(OutsideCollapseGuard.shouldCollapse(false, -1L, 0L, autoCollapseEnabled = false))
        assertFalse(OutsideCollapseGuard.shouldCollapse(true, 5L, 99_999L, autoCollapseEnabled = false))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class PanelOutsideCollapseGuardTest {

    /** autoCollapseOutside 打开、时钟可控、收起次数可读 */
    private class Harness {
        var nowMs = 0L
        var collapses = 0
        lateinit var panel: OverlayPanelWindow
            private set
        lateinit var view: PanelComposeView
            private set

        fun build() {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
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
                PanelComposeView(ctx, firstArg()).also { view = it }
            }
            every { host.attach(any(), any(), any()) } answers {
                view.layoutParams = secondArg()
                OverlayAttach.ATTACHED
            }
            every { host.updateLayout(any(), any()) } returns true

            panel = OverlayPanelWindow(
                host = host,
                bubbleOrigin = { null },
                initialWidth = 300,
                initialHeight = 420,
                persistSize = { _, _ -> },
                content = {},
                autoCollapseOutside = { true },
                onAutoCollapseOutside = { collapses++ },
                uptimeMillis = { nowMs }
            )
            assertEquals(OverlayAttach.ATTACHED, panel.ensureCreated())
            assertTrue(panel.present())
        }

        fun outside() {
            val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_OUTSIDE, 0f, 0f, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun harness(block: Harness.() -> Unit) = Harness().also { it.build() }.block()

    @Test
    fun `dragging the grab bar across the panel edge does not collapse`() = harness {
        panel.beginGeometryGesture()
        outside()
        assertEquals("拖动手势进行中：面板在手指下面移动，OUTSIDE 不算点到窗外", 0, collapses)

        panel.endGeometryGesture()
        outside()
        assertEquals("刚松手的豁免窗内：吸收乱序的 OUTSIDE", 0, collapses)
    }

    @Test
    fun `a genuine outside tap after the grace window still collapses`() = harness {
        panel.beginGeometryGesture()
        panel.endGeometryGesture()
        nowMs = OutsideCollapseGuard.RELEASE_GRACE_MS + 1
        outside()
        assertEquals("豁免窗过后：真正的窗外点击照常收起", 1, collapses)
    }

    @Test
    fun `each outside tap collapses exactly once when no gesture is involved`() = harness {
        outside()
        outside()
        assertEquals("没有手势时每记 OUTSIDE 各收起一次", 2, collapses)
    }

    @Test
    fun `ending a gesture that never began does not open a grace window`() = harness {
        panel.endGeometryGesture()
        outside()
        assertEquals("没开始过的手势不该凭空开出豁免窗", 1, collapses)
    }

    @Test
    fun `a gesture interrupted by hiding the panel does not stick across the next present`() = harness {
        panel.beginGeometryGesture()
        panel.hideInstantly()
        nowMs = 60_000L
        assertTrue(panel.present(restorePosition = true))
        outside()
        assertEquals(
            "手势被系统打断后面板重开：卡住的「进行中」标记必须已清，窗外点击照常收起",
            1, collapses
        )
    }
}
