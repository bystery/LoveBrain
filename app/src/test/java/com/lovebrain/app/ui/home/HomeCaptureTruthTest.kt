package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.AppConfig
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CaptureTab
import com.lovebrain.app.model.PermissionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun mount(
        capture: CaptureUiState,
        diagnostics: CaptureRuntimeDiagnostics = CaptureRuntimeDiagnostics(),
        tab: CaptureTab = CaptureTab.SCOPE
    ) {
        rule.setContent {
            LoveBrainTheme {
                HomeCapturePage(
                    state = HomeUiState(capture = capture.copy(diagnostics = diagnostics), captureTab = tab),
                    onIntent = { intents += it }
                )
            }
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
    fun `consent on an older disclosure version does not count as agreed`() {
        // 披露版本一旦升级，老用户记的旧版本号在服务侧已被全量拦截；开关若仍按「非空即同意」显示开启就是虚报生效
        val stale = AppConfig.CAPTURE_DISCLOSURE_VERSION - 1
        mount(captureState(requested = true, consent = stale, a11y = true, scope = setOf("com.tencent.mm")))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).assertIsOff()
        rule.onNodeWithText(text(R.string.home7_capture_state_consent), substring = true).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_capture_enabled), substring = true).assertDoesNotExist()
    }

    @Test
    fun `consent on the current disclosure version is the boundary that counts as agreed`() {
        // 对照：同一夹具只把版本号换成当前值，开关必须变开——否则上一条的「关」与版本号无关，证明不了任何事
        mount(captureState(requested = true, consent = AppConfig.CAPTURE_DISCLOSURE_VERSION, a11y = true, scope = setOf("com.tencent.mm")))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).assertIsOn()
    }

    @Test
    fun `diagnostics name the floating window as the reason for dropped captures`() {
        // 直接以权限页挂载：本夹具只收集意图、不回流状态，点 Tab 不会真的切页
        mount(
            captureState(requested = true, consent = AppConfig.CAPTURE_DISCLOSURE_VERSION, a11y = true, scope = setOf("com.tencent.mm")),
            diagnostics = CaptureRuntimeDiagnostics(isServiceRunning = true, serviceDownDropCount = 3),
            tab = CaptureTab.PERMISSIONS
        )
        rule.onNodeWithText(text(R.string.home7_capture_diag_service)).assertDoesNotExist()
        rule.onNodeWithTag(HomeTags.DIAGNOSTICS_TOGGLE).performScrollTo().performClick()
        // 丢弃的原因是「悬浮窗助手没启动」，不是无障碍服务没运行；后者与同面板的「服务存活：是」自相矛盾
        rule.onNodeWithText(text(R.string.home7_capture_diag_dropped)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_capture_diag_service)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("服务未运行丢弃").assertDoesNotExist()
        // 读数与标签在同一行：丢了 3 次
        rule.onNodeWithText("3").performScrollTo().assertIsDisplayed()

        // 标签必须真的显示得下。Why 另起断言：assertIsDisplayed 只看节点在视口内，被压成几像素宽的节点也算「已显示」。
        // 之前弹性权重在值那一侧，四个标签被挤到只剩 4~8px，真机上只能看到右边的数值、看不到标签名
        listOf(
            R.string.home7_capture_diag_service, R.string.home7_capture_diag_declared,
            R.string.home7_capture_diag_reject, R.string.home7_capture_diag_dropped
        ).forEach { res ->
            val label = text(res)
            val labelWidth = rule.onNodeWithText(label).fetchSemanticsNode().boundsInRoot.width
            // 汉字按字号见方估算所需宽度（HomeText.Small = 11sp），不依赖具体布局数值
            val needed = with(app.resources.displayMetrics) { 11f * density * label.length }
            assertTrue("标签「$label」显示不下：宽 $labelWidth px，约需 $needed px", labelWidth >= needed)
        }
    }

    @Test
    fun `tapping the switch dispatches toggle capture`() {
        mount(captureState(requested = false, consent = null, a11y = false, scope = emptySet()))
        rule.onNodeWithTag(HomeTags.CAPTURE_SWITCH).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.ToggleCapture), intents.toList())
    }
}
