package com.lovebrain.app.ui.profile

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileWallpaperCropTest {
    @Test
    fun `all bundled portrait formats fill the expanded cover`() {
        val formats = listOf(IntSize(1254, 1254), IntSize(1086, 1448), IntSize(1122, 1402), IntSize(1199, 1312))
        formats.forEach { image ->
            val crop = profileWallpaperCrop(image, width = 390f, seamY = 740f)

            assertEquals(IntSize(390, 740), crop.destinationSize)
            assertEquals(image.height, crop.sourceSize.height)
            assertEquals(IntOffset((image.width - crop.sourceSize.width) / 2, 0), crop.sourceOffset)
        }
    }

    @Test
    fun `wide custom photo fills the resting cover with a centered crop`() {
        val crop = profileWallpaperCrop(IntSize(1600, 900), width = 390f, seamY = 373f)

        assertEquals(IntSize(390, 373), crop.destinationSize)
        assertEquals(IntSize(941, 900), crop.sourceSize)
        assertEquals(IntOffset(329, 0), crop.sourceOffset)
    }

    @Test
    fun `tall custom photo maintains full width during reveal and upward scroll`() {
        val image = IntSize(900, 2000)
        val expanded = profileWallpaperCrop(image, width = 390f, seamY = 740f)
        val scrolled = profileWallpaperCrop(image, width = 390f, seamY = -40f)

        assertEquals(IntSize(390, 867), expanded.destinationSize)
        assertEquals(image, expanded.sourceSize)
        assertEquals(IntOffset.Zero, expanded.sourceOffset)
        assertEquals(expanded, scrolled)
    }
}
