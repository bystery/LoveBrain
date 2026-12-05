package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.PermissionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 指导书任务 A 覆盖②：CAPTURE 页的开关与状态词只认真值 effectiveEnabled。
 * requestedEnabled 为真但缺授权 / 缺范围时，界面不得渲染「已开启」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，封面之下的宫格与二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeCaptureTruthTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int): String = app.getString(id)

    private val intents: MutableList<HomeIntent> = mutableListOf()

    private fun mount(capture: CaptureUiState) {
        rule.setContent {
            LoveBrainTheme { HomeCapturePage(state = HomeUiState(capture = capture), onIntent = { intents += it }) }
        }
        rule.waitForIdle()
    }

    private fun captureState(requested: Boolean, consent: Int?, a11y: Boolean, scope: Set<String>) = CaptureUiState(
        settings = CaptureSettings(consentVersion = consent, requestedEnabled = requested, allowedPackageNames = scope),
        permissions = PermissionSnapshot(overlayGranted = true, accessibilityGranted = a11y)
    )

    @Test
    fun `fully effective capture turns the switch on and says enabled`() {
        mount(captureState(requested = true, consent = 1, a11y = true, scope = setOf("com.tencent.mm")))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).assertIsOn()
        rule.onNodeWithText(text(R.string.home7_capture_enabled), substring = true).assertIsDisplayed()
    }

    @Test
    fun `requested but missing accessibility is off and never says enabled`() {
        mount(captureState(requested = true, consent = 1, a11y = false, scope = setOf("com.tencent.mm")))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).assertIsOff()
        rule.onNodeWithText(text(R.string.home7_capture_state_a11y), substring = true).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_capture_enabled), substring = true).assertDoesNotExist()
    }

    @Test
    fun `requested but empty scope is off and reports the scope state`() {
        mount(captureState(requested = true, consent = 1, a11y = true, scope = emptySet()))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).assertIsOff()
        rule.onNodeWithText(text(R.string.home7_capture_state_scope), substring = true).assertIsDisplayed()
    }

    @Test
    fun `requested without consent is off and reports the consent state`() {
        mount(captureState(requested = true, consent = null, a11y = true, scope = setOf("com.tencent.mm")))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).assertIsOff()
        rule.onNodeWithText(text(R.string.home7_capture_state_consent), substring = true).assertIsDisplayed()
    }

    @Test
    fun `tapping the switch dispatches toggle capture`() {
        mount(captureState(requested = false, consent = null, a11y = false, scope = emptySet()))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.ToggleCapture), intents.toList())
    }
}
