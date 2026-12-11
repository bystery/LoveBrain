package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.CaptureSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** dev_2 设置页专属：人物切换 / 自动捕获 / 临时隐藏与关闭窗口 / 既有持久化写口。 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class FloatingSettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val first = PersonSummary(PersonId("p1"), "安安", "")
    private val second = PersonSummary(PersonId("p2"), "小鹿", "")
    private val intents = mutableListOf<FloatingIntent>()
    private var hidden = 0
    private var closed = 0
    private var opened = 0

    private fun mount(state: FloatingUiState) {
        intents.clear()
        hidden = 0
        closed = 0
        opened = 0
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme(theme = state.theme) {
                    FloatingSettingsScreen(
                        state = state,
                        inputEvents = PanelInputEvents({ }, { _, _ -> }),
                        onIntent = { intents += it },
                        onOpenAppPage = { opened++ },
                        onTemporarilyHide = { hidden++ },
                        onCloseWindow = { closed++ }
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `person switching marks the active person and emits one SelectPerson`() {
        mount(FloatingUiState(activePerson = first, people = listOf(first, second)))

        rule.onNodeWithText("安安").assertIsSelected()
        rule.onNodeWithText("小鹿").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SelectPerson(second.id)), intents)
        }
    }

    @Test
    fun `empty people list shows a readable placeholder instead of empty pills`() {
        mount(FloatingUiState())

        rule.onNodeWithText("还没有人物档案").assertIsDisplayed()
    }

    @Test
    fun `auto capture switch is one persistent write and keeps its on-off reading`() {
        mount(FloatingUiState(people = listOf(first), captureSettings = CaptureSettings()))

        rule.onNodeWithContentDescription("自动捕获消息").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.UpdateAutoCapture(true)), intents)
        }
    }

    @Test
    fun `temporary hide and close window reach host callbacks and emit no intent`() {
        mount(FloatingUiState(people = listOf(first)))

        rule.onNodeWithText("临时隐藏").performScrollTo().performClick()
        rule.onNodeWithText("关闭窗口").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(1, hidden)
            assertEquals(1, closed)
            assertTrue(intents.isEmpty())
        }
    }

    @Test
    fun `specified intention settings keep both persistence writes and the retained-text receipt`() {
        mount(FloatingUiState(
            people = listOf(first),
            settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
        ))

        rule.onNodeWithText("启用后用于生成回复，关闭后保留文字。").assertIsDisplayed()
        rule.onNodeWithContentDescription("启用持续意图").performClick()
        rule.onNodeWithText("清空意图").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(
                FloatingIntent.TogglePersistentIntention(true),
                FloatingIntent.ClearPersistentIntention
            ), intents)
        }
    }

    @Test
    fun `existing appearance and interaction settings are not dropped by the new groups`() {
        mount(FloatingUiState(people = listOf(first), archivedRoundCount = 12))

        rule.onNodeWithContentDescription("点击窗外自动收起").performScrollTo().performClick()
        rule.onNodeWithText("打开主应用的供应商设置").performScrollTo().performClick()
        rule.onNodeWithText("12 轮").performScrollTo().assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.UpdateAutoCollapseOutside(true)), intents)
            assertEquals(1, opened)
        }
    }
}
