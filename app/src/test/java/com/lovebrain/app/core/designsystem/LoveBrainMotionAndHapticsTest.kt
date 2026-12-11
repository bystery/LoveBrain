package com.lovebrain.app.core.designsystem

import android.provider.Settings
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.core.testing.UiProbeApplication
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 阶段2 dev_2：LoveBrainMotion / LoveBrainHaptics 的实时缩放、降级与三档触觉覆盖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class LoveBrainMotionAndHapticsTest {

    private fun context(): android.content.Context =
        ApplicationProvider.getApplicationContext()

    private fun setScale(scale: Float) {
        Settings.Global.putFloat(
            context().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            scale
        )
    }

    @Before
    fun setUp() {
        setScale(LoveBrainMotion.DEFAULT_DURATION_SCALE)
    }

    @Test
    fun `durationScale reads live system animator scale on every call`() {
        setScale(0.5f)
        assertEquals(0.5f, LoveBrainMotion.durationScale(context()), 0f)
        // 不缓存：同一实例上改比例，下一次调用立刻反映。
        setScale(2f)
        assertEquals(2f, LoveBrainMotion.durationScale(context()), 0f)
    }

    @Test
    fun `degradation animation removed when scale is zero negative or non-finite`() {
        for (invalid in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            setScale(invalid)
            assertEquals(0f, LoveBrainMotion.durationScale(context()), 0f)
        }
    }

    @Test
    fun `press modifier disabled returns receiver unchanged`() {
        assertSame(Modifier, Modifier.loveBrainPress(false))
    }

    @Test
    fun `compose haptics fire expected feedback types`() {
        val haptics = mockk<HapticFeedback>(relaxed = true)
        LoveBrainHaptics.threshold(haptics)
        LoveBrainHaptics.confirm(haptics)
        LoveBrainHaptics.success(haptics)

        verify { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        verify(exactly = 2) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    }

    @Test
    fun `view haptics use distinct platform constants exactly once each`() {
        val view = mockk<android.view.View>(relaxed = true)
        LoveBrainHaptics.threshold(view)
        LoveBrainHaptics.confirm(view)
        LoveBrainHaptics.success(view)

        verify(exactly = 3) { view.performHapticFeedback(any()) }
        verify(exactly = 1) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
        verify(exactly = 1) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    @Test
    fun `success haptic degrades to long press below API 30`() {
        assertEquals(
            android.view.HapticFeedbackConstants.LONG_PRESS,
            LoveBrainHaptics.successHapticConstant(26)
        )
        assertEquals(
            android.view.HapticFeedbackConstants.CONFIRM,
            LoveBrainHaptics.successHapticConstant(30)
        )
    }

    @Test
    fun `dead motion tokens removed while live ones remain`() {
        val source = File("src/main/java/com/lovebrain/app/core/designsystem/DesignTokens.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/core/designsystem/DesignTokens.kt")
        val masked = SourceScan.maskComments(source.readText(Charsets.UTF_8))
        listOf(
            "RadiusXl", "PANEL_DEFAULT_OPACITY", "MOTION_COMPONENT_MS",
            "MOTION_PAGE_MS", "MOTION_EXIT_MS", "SCALE_CARD"
        ).forEach { assertFalse("死 token 仍在声明：$it", Regex("\\b$it\\b").containsMatchIn(masked)) }
        listOf(
            "RadiusSm", "RadiusMd", "RadiusLg",
            "MOTION_PRESS_MS", "MOTION_SELECTION_MS", "SCALE_PRESS"
        ).forEach { assertTrue("在用 token 被误删：$it", Regex("\\b$it\\b").containsMatchIn(masked)) }
    }
}
