package com.lovebrain.app.service

import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.service.FloatingService.WindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class FloatingServiceStopEntryConsistencyTest {

    @Before
    fun parkTheStateMachine() {
        FloatingService.setWindowState(WindowState.STOPPED)
        FloatingService.resetStopActionCount()
    }

    @Test
    fun `the assistant reading comes from the real window state and hidden is not off`() {
        assertFalse(FloatingService.isAssistantOn(WindowState.STOPPED))
        assertTrue(FloatingService.isAssistantOn(WindowState.VISIBLE_BUBBLE))
        assertTrue(FloatingService.isAssistantOn(WindowState.VISIBLE_PANEL))
        assertTrue(FloatingService.isAssistantOn(WindowState.TEMP_HIDDEN))
        assertEquals(4, WindowState.entries.size)
    }

    @Test
    fun `a real stop ticks the ledger once and a hide ticks it never`() {
        FloatingService.setWindowState(WindowState.VISIBLE_BUBBLE)
        assertEquals(0, FloatingService.stopActionCount)
        FloatingService.setWindowState(WindowState.TEMP_HIDDEN)
        assertEquals(0, FloatingService.stopActionCount)
        FloatingService.setWindowState(WindowState.STOPPED)
        assertEquals(1, FloatingService.stopActionCount)
        FloatingService.setWindowState(WindowState.STOPPED)
        assertEquals(1, FloatingService.stopActionCount)
    }

    @Test
    fun `the destroy teardown stays the single ordered cleanup path`() {
        val src = masked("src/main/java/com/lovebrain/app/service/FloatingService.kt")
        val at = src.indexOf("override fun onDestroy()")
        val end = src.indexOf("private fun showBubble()", at)
        val destroy = src.substring(at, end)
        val order = listOf(
            "bubble.cancelAnimation()",
            "panel.cancelExitAnimation()",
            "bubble.remove()",
            "panel.destroy()",
            "scope.cancel()",
            "stopForeground(STOP_FOREGROUND_REMOVE)"
        )
        var cursor = 0
        order.forEach { step ->
            val idx = destroy.indexOf(step)
            assertTrue("Missing teardown step: $step", idx >= 0)
            assertTrue("Out of order teardown step: $step", idx >= cursor)
            cursor = idx
        }
        assertEquals(1, Regex(Regex.escape("setWindowState(WindowState.STOPPED)")).findAll(src).count())
    }

    @Test
    fun `temp hidden stays a hide and never reaches the stop action`() {
        val src = masked("src/main/java/com/lovebrain/app/service/FloatingService.kt")
        val at = src.indexOf("private fun tempHide()")
        val region = src.substring(at, src.indexOf("private fun restoreFromTempHidden()", at))
        listOf("stopSelf(", "stopForeground(", "bubble.remove(", "panel.destroy(", "WindowState.STOPPED)")
            .forEach { needle -> assertFalse(region.contains(needle)) }
        assertTrue(region.contains("setWindowState(WindowState.TEMP_HIDDEN)"))
        assertTrue("tempHide must inspect panel.isOnScreen (4c33f9c5 fix)", region.contains("panel.isOnScreen"))
    }

    @Test
    fun `service port stop delegates cleanly to stopSelf without side cleanup`() {
        val src = masked("src/main/java/com/lovebrain/app/service/AndroidServiceAdapters.kt")
        assertTrue(src.contains("running.stopSelf()"))
        assertFalse(src.contains("stopForeground"))
        assertFalse(src.contains("removeView"))
    }

    private fun masked(path: String): String {
        val f = File(path).takeIf { it.isFile } ?: File("app/$path")
        assertTrue("Missing file: $f", f.isFile)
        return SourceScan.maskComments(f.readText(Charsets.UTF_8))
    }
}
