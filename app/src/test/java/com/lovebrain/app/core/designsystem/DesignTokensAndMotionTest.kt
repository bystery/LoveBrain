package com.lovebrain.app.core.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class DesignTokensAndMotionTest {

    private fun linearChannel(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linearChannel(color.red) +
            0.7152 * linearChannel(color.green) +
            0.0722 * linearChannel(color.blue)

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `chatOutgoing tokens meet WCAG AA contrast and soft-green hue across all five themes`() {
        val themes = ThemeId.entries
        assertEquals(5, themes.size)

        for (theme in themes) {
            val palette = LoveBrainDesignTokens.palette(theme)
            val bg = palette.chatOutgoingBg
            val border = palette.chatOutgoingBorder
            val ink = palette.chatOutgoingInk

            assertTrue(
                "$theme chatOutgoingBg must be soft green (G > R and G > B), actual=$bg",
                bg.green > bg.red && bg.green > bg.blue
            )
            assertTrue(
                "$theme chatOutgoingBorder must keep green hue (G > R and G > B), actual=$border",
                border.green > border.red && border.green > border.blue
            )

            val ratio = contrastRatio(ink, bg)
            assertTrue(
                "$theme chatOutgoingInk on chatOutgoingBg must satisfy WCAG >= 4.5, actual=$ratio",
                ratio >= 4.5
            )

            val paperContrast = contrastRatio(bg, palette.paper)
            assertTrue(
                "$theme chatOutgoingBg must separate clearly from paper, actual contrast=$paperContrast",
                paperContrast > 1.1 && bg != palette.paper
            )
        }
    }

    @Test
    fun `chatOutgoing tokens blend lightly with each theme`() {
        val green = LoveBrainDesignTokens.palette(ThemeId.GREEN)
        for (theme in ThemeId.entries) {
            if (theme == ThemeId.GREEN) continue
            val palette = LoveBrainDesignTokens.palette(theme)
            assertNotEquals("$theme chatOutgoingBg should blend with theme", green.chatOutgoingBg, palette.chatOutgoingBg)
            assertNotEquals("$theme chatOutgoingBorder should blend with theme", green.chatOutgoingBorder, palette.chatOutgoingBorder)
            assertNotEquals("$theme chatOutgoingInk should blend with theme", green.chatOutgoingInk, palette.chatOutgoingInk)
        }
    }

    @Test
    fun `textSecondary and navBarLabel meet contrast targets across all five themes`() {
        for (theme in ThemeId.entries) {
            val palette = LoveBrainDesignTokens.palette(theme)
            val textSecondary = palette.dark.copy(alpha = 0.83f)
            val surfaces = listOf(
                "paper" to palette.paper,
                "card" to palette.card,
                "soft" to palette.soft
            )
            for ((surfaceName, surface) in surfaces) {
                val ratio = contrastRatio(textSecondary.compositeOver(surface), surface)
                assertTrue(
                    "$theme textSecondary(0.83f) on $surfaceName must meet WCAG AA >= 4.5, actual=$ratio",
                    ratio >= 4.5
                )
            }

            val navRatio = contrastRatio(palette.navBarLabel, palette.navBarSurface)
            val oldNavRatio = contrastRatio(lerp(palette.dark, palette.paper, 0.32f), palette.navBarSurface)
            assertTrue(
                "$theme navBarLabel(0.22f) on navBarSurface must improve over 0.32f, actual=$navRatio old=$oldNavRatio",
                navRatio > oldNavRatio
            )
            val minNavRatio = if (theme == ThemeId.GREEN) 4.3 else 4.5
            assertTrue(
                "$theme navBarLabel(0.22f) on navBarSurface must meet >= $minNavRatio, actual=$navRatio",
                navRatio >= minNavRatio
            )
        }
    }

    @Test
    fun `motion specs expose unified press scale, standard easing, and calibrated durations`() {
        assertEquals(0.96f, LoveBrainMotion.SCALE_PRESS, 0.0001f)
        assertSame(FastOutSlowInEasing, LoveBrainMotion.StandardEasing)
        assertNotEquals(LoveBrainMotion.drawerIn, LoveBrainMotion.sheetIn)
        assertNotEquals(LoveBrainMotion.drawerOut, LoveBrainMotion.sheetOut)

        val coreDurations = listOf(
            "SELECTION_MS" to LoveBrainMotion.SELECTION_MS,
            "TRANSITION_MS" to LoveBrainMotion.TRANSITION_MS,
            "COMPONENT_MS" to LoveBrainMotion.COMPONENT_MS,
            "EXIT_MS" to LoveBrainMotion.EXIT_MS
        )
        for ((name, durationMs) in coreDurations) {
            assertTrue("$name=$durationMs must be within 180..300ms", durationMs in 180..300)
        }
        assertTrue("PRESS_MS=${LoveBrainMotion.PRESS_MS} must be within 80..180ms", LoveBrainMotion.PRESS_MS in 80..180)
    }

    @Test
    fun `press spring specs differentiate press down and release`() {
        val downSpec = LoveBrainMotion.press<Float>(pressed = true)
        val releaseSpec = LoveBrainMotion.press<Float>(pressed = false)
        val snappy = LoveBrainMotion.snappySpring<Float>()
        val release = LoveBrainMotion.pressReleaseSpring<Float>()

        assertEquals(snappy, downSpec)
        assertEquals(release, releaseSpec)
        assertNotEquals(downSpec, releaseSpec)
    }
}
