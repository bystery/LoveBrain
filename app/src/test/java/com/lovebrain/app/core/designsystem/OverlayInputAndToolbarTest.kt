package com.lovebrain.app.core.designsystem

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.TextToolbarStatus
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 覆盖从 post-1.4.2 (4c33f9c5) 移植的 OverlayTextToolbar 与 LbFieldInput 核心状态不变量，
 * 以及 Phase 7.8 五套主题 Token 映射。
 */
class OverlayInputAndToolbarTest {

    @Test
    fun `overlay text toolbar increments showGeneration and tracks isShowing cleanly`() {
        val toolbar = OverlayTextToolbar()
        assertFalse(toolbar.isShowing)
        assertEquals(TextToolbarStatus.Hidden, toolbar.status)
        assertEquals(0, toolbar.showGeneration)

        toolbar.showMenu(
            rect = Rect(10f, 20f, 100f, 50f),
            onCopy = {},
            onPaste = {},
            onCut = null,
            onSelectAll = {}
        )
        assertTrue(toolbar.isShowing)
        assertEquals(TextToolbarStatus.Shown, toolbar.status)
        assertEquals(1, toolbar.showGeneration)

        // 同 rect+labels 再次 showMenu 仍递增 showGeneration（供 Host 豁免长按重选区）
        toolbar.showMenu(
            rect = Rect(10f, 20f, 100f, 50f),
            onCopy = {},
            onPaste = {},
            onCut = null,
            onSelectAll = {}
        )
        assertEquals(2, toolbar.showGeneration)

        toolbar.hide()
        assertFalse(toolbar.isShowing)
        assertEquals(TextToolbarStatus.Hidden, toolbar.status)
    }

    @Test
    fun `lbFieldVisualState enforces priority Disabled over Error over Focused over Filled over Resting`() {
        assertEquals(LbFieldVisualState.Disabled, lbFieldVisualState(false, true, true, true))
        assertEquals(LbFieldVisualState.Error, lbFieldVisualState(true, true, true, true))
        assertEquals(LbFieldVisualState.Focused, lbFieldVisualState(true, false, true, true))
        assertEquals(LbFieldVisualState.Filled, lbFieldVisualState(true, false, false, true))
        assertEquals(LbFieldVisualState.Resting, lbFieldVisualState(true, false, false, false))
    }

    @Test
    fun `default theme is GREEN and all five themes resolve distinct accent colors`() {
        assertEquals(ThemeId.GREEN, ThemeId.DEFAULT)
        assertEquals(ThemeId.GREEN, ThemeId.fromWire(null))
        assertEquals(ThemeId.ROSE, ThemeId.fromWire("rose"))
        val accents = ThemeId.entries.map { LoveBrainDesignTokens.palette(it).accent }.toSet()
        assertEquals(5, accents.size)
        assertEquals(6, LoveBrainDesignTokens.personPalettes.size)
    }
}
