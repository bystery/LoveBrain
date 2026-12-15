package com.lovebrain.app.data

import com.lovebrain.app.AppConfig
import com.lovebrain.app.PanelBackdropOpacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * 面板背景不透明度 [PanelBackdropOpacity] 的纯 JVM 数值与契约测试。
 */
class PanelBackdropOpacityTest {

    @Test
    fun `default is fully opaque and wire key is stable`() {
        assertEquals(100, PanelBackdropOpacity.DEFAULT_PERCENT)
        assertEquals(1f, PanelBackdropOpacity.alphaOf(null), 0f)
        assertEquals(100, PanelBackdropOpacity.snapPercent(null))
        assertEquals("panel_backdrop_opacity_percent", PanelBackdropOpacity.PREF_KEY)
    }

    @Test
    fun `range is bounded 10 to 100 and junk values clamp into valid 5 percent steps`() {
        assertEquals(10, PanelBackdropOpacity.MIN_PERCENT)
        assertEquals(100, PanelBackdropOpacity.MAX_PERCENT)
        assertEquals((10..100 step 5).toList(), PanelBackdropOpacity.steps)

        val junk = listOf(-100, -1, 0, 1, 5, 9, 101, 999, Int.MAX_VALUE, Int.MIN_VALUE)
        assertTrue(junk.all { PanelBackdropOpacity.snapPercent(it) in PanelBackdropOpacity.steps })
        assertEquals(10, PanelBackdropOpacity.snapPercent(0))
        assertEquals(100, PanelBackdropOpacity.snapPercent(999))
        assertEquals(40, PanelBackdropOpacity.snapPercent(42))
        assertEquals(65, PanelBackdropOpacity.snapPercent(63))

        assertTrue(PanelBackdropOpacity.steps.all { (PanelBackdropOpacity.alphaOf(it) * 100).roundToInt() == it })
        assertTrue(PanelBackdropOpacity.steps.all { PanelBackdropOpacity.snapPercent(PanelBackdropOpacity.snapPercent(it)) == it })
    }

    @Test
    fun `transparency mirror is symmetric across 0 to 90 percent display scale`() {
        assertEquals(0, PanelBackdropOpacity.transparencyOf(100))
        assertEquals(40, PanelBackdropOpacity.transparencyOf(60))
        assertEquals(90, PanelBackdropOpacity.transparencyOf(10))
        assertEquals((0..90 step 5).toList(), PanelBackdropOpacity.steps.map(PanelBackdropOpacity::transparencyOf).reversed())

        for (percent in PanelBackdropOpacity.steps) {
            val transparency = PanelBackdropOpacity.transparencyOf(percent)
            assertEquals(100 - percent, transparency)
            assertEquals(percent, PanelBackdropOpacity.fromTransparencyPercent(transparency))
        }
        assertEquals(85, PanelBackdropOpacity.fromTransparencyPercent(17))
        assertEquals(10, PanelBackdropOpacity.fromTransparencyPercent(95))
    }

    @Test
    fun `effectiveAlpha honors panel range, bubble readability floor, and monotonic idle dimming`() {
        val floor = PanelBackdropOpacity.IDLE_ALPHA_FLOOR
        assertEquals(0.10f, PanelBackdropOpacity.effectiveAlpha(10, idleDimmed = false), 0f)
        assertEquals(floor, PanelBackdropOpacity.effectiveAlpha(10, idleDimmed = false, readabilityFloor = true), 0f)
        assertEquals(0.60f, PanelBackdropOpacity.effectiveAlpha(60, idleDimmed = false, readabilityFloor = true), 0f)
        assertEquals(AppConfig.BUBBLE_IDLE_ALPHA, PanelBackdropOpacity.effectiveAlpha(100, idleDimmed = true), 0.0001f)

        val idle60 = PanelBackdropOpacity.effectiveAlpha(60, idleDimmed = true)
        assertTrue(idle60 < 0.60f && idle60 >= floor)

        for (percent in PanelBackdropOpacity.steps) {
            val panelRest = PanelBackdropOpacity.effectiveAlpha(percent, idleDimmed = false)
            val panelIdle = PanelBackdropOpacity.effectiveAlpha(percent, idleDimmed = true)
            assertEquals(PanelBackdropOpacity.alphaOf(percent), panelRest, 0f)
            assertTrue(panelIdle <= panelRest)

            val bubbleRest = PanelBackdropOpacity.effectiveAlpha(percent, idleDimmed = false, readabilityFloor = true)
            val bubbleIdle = PanelBackdropOpacity.effectiveAlpha(percent, idleDimmed = true, readabilityFloor = true)
            assertEquals(maxOf(PanelBackdropOpacity.alphaOf(percent), floor), bubbleRest, 0f)
            assertTrue(bubbleIdle in floor..bubbleRest)
        }
    }
}
