package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.ReplyGenerationProgress
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 阶段2 dev_2：结果屏独有单测。只覆盖 FloatingResultsScreen 的行为，
 * 悬浮窗整体/手势仍由 FloatingPanelTest 负责。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class FloatingResultsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val context = RoundContext(RoundId("r1"), person.id)
    private val intents = mutableListOf<FloatingIntent>()

    private fun candidates(n: Int): List<ReplyCandidate> = (0 until n).map { i ->
        ReplyCandidate(
            CandidateId("c$i"), GenerationId("g1"), person.id,
            "tone$i", "语气${i % 4}", "回复 ${i + 1}"
        )
    }

    private fun results(
        items: List<ReplyCandidate>,
        selectedId: CandidateId? = null,
        layout: ReplyCardLayout = ReplyCardLayout.VERTICAL,
        generating: Boolean = false,
        streaming: List<ReplyCandidate> = emptyList(),
        committingRound: Boolean = false,
        stale: Boolean = false,
        confirmDiscardRoundId: RoundId? = null
    ) = FloatingUiState(
        screen = PanelScreen.RESULTS,
        round = RoundState.Results(
            context = context,
            capturedMessages = if (stale) {
                listOf(
                    CapturedMessage("m1", MessageRole.OTHER, "旧消息"),
                    CapturedMessage("m2", MessageRole.OTHER, "新消息")
                )
            } else {
                emptyList()
            },
            candidates = streaming.ifEmpty { items },
            selectedId = selectedId,
            generatedMessageIds = if (stale) setOf("m1") else emptySet()
        ),
        generating = generating,
        providerReady = true,
        replyProgress = if (generating) ReplyGenerationProgress(receivedCount = streaming.size) else null,
        committingRound = committingRound,
        confirmDiscardRoundId = confirmDiscardRoundId,
        settings = FloatingSettings(replyCardLayout = layout)
    )

    private fun mount(state: FloatingUiState) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme {
                    FloatingResultsScreen(state, { intents += it }, {})
                }
            }
        }
    }

    @Test
    fun `vertical default renders all fifteen candidates and scrolls to the last one`() {
        val items = candidates(15)
        mount(results(items, layout = ReplyCardLayout.VERTICAL))

        val list = rule.onNodeWithTag(ResultsTags.LIST)
        items.forEachIndexed { index, candidate ->
            list.performScrollToIndex(index)
            rule.onNodeWithTag(FloatingTags.TONE + candidate.id.value, useUnmergedTree = true).assertIsDisplayed()
        }
        assertTrue(intents.isEmpty())
    }

    @Test
    fun `next round follows selection and the view model commit state`() {
        val items = candidates(3)
        var state by mutableStateOf(results(items))
        mount { state }

        val next = rule.onNodeWithTag(ResultsTags.NEXT_ROUND)
        next.assertIsNotEnabled()

        rule.onNodeWithText("回复 1").performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.ToggleSelectCandidate(items[0].id)), intents)
        }

        rule.runOnIdle { state = results(items, selectedId = items[0].id) }
        next.assertIsEnabled()
        next.performClick()
        rule.runOnIdle { state = results(items, selectedId = items[0].id, committingRound = true) }
        next.assertIsNotEnabled()
        rule.runOnIdle {
            assertEquals(1, intents.count { it == FloatingIntent.NextRound })
        }
    }

    @Test
    fun `stale results keep cards visible but disable next round until regenerated`() {
        val items = candidates(3)
        mount(results(items, selectedId = items[0].id, stale = true))

        rule.onNodeWithTag(ResultsTags.LIST).assertIsDisplayed()
        rule.onNodeWithText("已捕获新消息，请重生成后进入下一轮").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.NEXT_ROUND).assertIsNotEnabled()
        rule.onNodeWithTag(ResultsTags.REGENERATE).assertIsEnabled()
    }

    @Test
    fun `copy sends CopyCandidate with morphing check and no feedback menu`() {
        val items = candidates(1)
        mount(results(items))

        rule.onNodeWithText("喜欢").assertDoesNotExist()
        rule.onNodeWithText("不喜欢").assertDoesNotExist()
        rule.onNodeWithText("改写", substring = true).assertDoesNotExist()

        val copy = rule.onNodeWithTag(ResultsTags.COPY + items[0].id.value)
        copy.assertExists()
        copy.performClick()
        rule.onNodeWithContentDescription("已复制").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.CopyCandidate(items[0].id)), intents)
        }
    }

    @Test
    fun `regenerate is a real batch change and stop ends generation with live progress`() {
        val items = candidates(3)
        var state by mutableStateOf(results(items))
        mount { state }

        rule.onNodeWithTag(ResultsTags.REGENERATE).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.RegenerateReply), intents)
        }

        val streaming = candidates(2)
        rule.runOnIdle { state = results(items, generating = true, streaming = streaming) }
        rule.onNodeWithTag(ResultsTags.PROGRESS).assertIsDisplayed()
        rule.onNodeWithText("已收到 2 / 15 条").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.STOP).performClick()
        rule.runOnIdle {
            assertTrue(FloatingIntent.StopGeneration in intents)
            assertFalse(FloatingIntent.NextRound in intents)
        }
    }

    @Test
    fun `back to messages and discard round emit their own intents`() {
        val items = candidates(2)
        mount(results(items, selectedId = items[0].id))

        rule.onNodeWithTag(ResultsTags.BACK_TO_MESSAGES).performClick()
        rule.onNodeWithTag(ResultsTags.DISCARD).performClick()
        rule.runOnIdle {
            assertEquals(
                listOf<FloatingIntent>(
                    FloatingIntent.BackToMessages,
                    FloatingIntent.DiscardRound
                ),
                intents
            )
        }
    }

    @Test
    fun `discard asks for confirmation and the confirm row states how many candidates are lost`() {
        val items = candidates(3)
        var state by mutableStateOf(results(items))
        mount { state }

        // 平时没有确认条；点「放弃本轮」只派发 DiscardRound，由 VM 决定要不要进入确认态
        rule.onNodeWithTag(ResultsTags.CONFIRM_DISCARD).assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.DISCARD).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.DiscardRound), intents)
            state = state.copy(confirmDiscardRoundId = context.roundId)
        }

        // 确认态：整行换成确认条，条数写在明面上；「放弃本轮」原按钮让位，不会再被误点
        rule.onNodeWithText("将丢弃 3 条候选").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.DISCARD).assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.BACK_TO_MESSAGES).assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.CONFIRM_DISCARD).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.KEEP_ROUND).assertIsDisplayed()

        rule.onNodeWithTag(ResultsTags.KEEP_ROUND).performClick()
        rule.runOnIdle {
            assertEquals(FloatingIntent.CancelDiscardRound, intents.last())
            state = state.copy(confirmDiscardRoundId = null)
        }
        rule.onNodeWithText("将丢弃 3 条候选").assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.DISCARD).assertIsDisplayed()
    }

    @Test
    fun `the confirm row disappears on its own once the round it was raised for is gone`() {
        val items = candidates(2)
        var state by mutableStateOf(results(items, confirmDiscardRoundId = context.roundId))
        mount { state }
        rule.onNodeWithText("将丢弃 2 条候选").assertIsDisplayed()

        // 换了一批候选（新一轮次 id）：旧确认条不得挂在新结果上
        val regenerated = RoundState.Results(
            context = RoundContext(RoundId("r2"), person.id), capturedMessages = emptyList(),
            candidates = candidates(2), generatedMessageIds = emptySet()
        )
        rule.runOnIdle { state = state.copy(round = regenerated) }
        rule.onNodeWithText("将丢弃 2 条候选").assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.DISCARD).assertIsDisplayed()
    }

    private fun mount(state: () -> FloatingUiState) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme {
                    FloatingResultsScreen(state(), { intents += it }, {})
                }
            }
        }
    }
}
