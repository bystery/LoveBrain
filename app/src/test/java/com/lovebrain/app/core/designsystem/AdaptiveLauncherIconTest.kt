package com.lovebrain.app.core.designsystem

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.testing.UiProbeApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveLauncherIconTest {
    @Test
    fun `both launcher variants load adaptive foreground and opaque edge to edge background layers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(R.mipmap.ic_launcher, context.applicationInfo.icon)
        listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round).forEach { resource ->
            val icon = context.getDrawable(resource) as AdaptiveIconDrawable
            assertNotNull(icon.foreground)
            assertNotNull(icon.monochrome)
            val rendered = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            val background = icon.background
            background.setBounds(0, 0, rendered.width, rendered.height)
            background.draw(Canvas(rendered))
            for (x in listOf(0, rendered.width - 1)) {
                for (y in listOf(0, rendered.height - 1)) {
                    val pixel = rendered.getPixel(x, y)
                    assertEquals(255, Color.alpha(pixel))
                    assertNotEquals(Color.WHITE, pixel)
                }
            }
        }
    }
}
