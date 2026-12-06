package com.lovebrain.app.ui.floating

import com.lovebrain.app.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingGestureTest {
    @Test
    fun `collapse requires strictly more than 78 dp or 560 dp per second downward`() {
        assertFalse(collapsesPanel(78f, 560f))
        assertFalse(collapsesPanel(-130f, -700f))
        assertTrue(collapsesPanel(78.1f, 0f))
        assertTrue(collapsesPanel(20f, 560.1f))
    }

    @Test
    fun `message swipe applies its direction only past 28 dp on a horizontal trajectory`() {
        assertNull(swipeMessageRole(28f, 0f))
        assertNull(swipeMessageRole(-28f, 0f))
        assertNull(swipeMessageRole(40f, 38f))
        assertEquals(MessageRole.SELF, swipeMessageRole(28.1f, 0f))
        assertEquals(MessageRole.OTHER, swipeMessageRole(-29f, 10f))
    }
}
