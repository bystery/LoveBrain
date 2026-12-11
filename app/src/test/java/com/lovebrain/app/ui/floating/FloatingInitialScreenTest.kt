package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.model.ShareResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** dev_2 初始态专属：钉住的 ➕ 输入行、受窗口约束的单根滚动柱、建议窗自然适高。 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class FloatingInitialScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val intents = mutableListOf<FloatingIntent>()
    private var copies = 0
    private var opened = 0

    private fun mount(state: FloatingUiState) = mount { state }

    private fun mount(state: () -> FloatingUiState) {
        intents.clear()
        copies = 0
        opened = 0
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme(theme = state().theme) {
                    FloatingInitialScreen(
                        state = state(),
                        inputEvents = PanelInputEvents({ }, { _, _ -> }),
                        onIntent = { intents += it },
                        onCopy = { copies++ },
                        onOpenAppPage = { opened++ }
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `the pinned plus row adds a message without scrolling away`() {
        mount(FloatingUiState())

        rule.onNodeWithContentDescription("添加消息").assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.AddManualMessage()), intents)
        }
    }

    @Test
    fun `the share plus row still generates through its own write port`() {
        mount(FloatingUiState(providerReady = true, sharePhase = SharePhase.TAGS))

        rule.onNodeWithContentDescription("生成分享建议").assertIsDisplayed().performClick()
        rule.onNodeWithTag(FloatingTags.ADVICE).assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.GenerateShare), intents)
        }
    }

    @Test
    fun `advice pane grows with content instead of clipping at the old fixed height`() {
        val results = List(6) { index ->
            ShareResult("第 ${index + 1} 条很长的分享建议正文，足够把建议窗撑高到超过原来的固定高度。",
                listOf("轻松开场", "自然接话"))
        }
        mount(FloatingUiState(sharePhase = SharePhase.RESULTS, shareResults = results))

        rule.onNodeWithTag(FloatingTags.ADVICE).assertHeightIsAtLeast(150.dp)
        rule.onNodeWithContentDescription("复制第 1 条分享建议").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, copies) }
    }

    @Test
    fun `share tags and topic chips keep their original intents`() {
        var state by mutableStateOf(FloatingUiState(providerReady = true))
        mount { state }

        rule.onNodeWithText("有事分享").performClick()
        rule.runOnIdle { state = state.copy(sharePhase = SharePhase.TAGS) }
        rule.onNodeWithText("生活趣事").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(
                FloatingIntent.OpenShareTags,
                FloatingIntent.ToggleShareType("生活趣事")
            ), intents)
        }
    }
}
