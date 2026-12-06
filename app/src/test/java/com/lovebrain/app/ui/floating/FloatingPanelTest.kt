package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.BubbleUiState
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class FloatingPanelTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val context = RoundContext(RoundId("r1"), person.id)
    private val intents = mutableListOf<FloatingIntent>()
    private var navigations = 0
    private var collapses = 0
    private var inputRequests = 0

    @Test
    fun `bubble badge follows the inward side and disappears after the unread count clears`() {
        var state by mutableStateOf(BubbleUiState(badgeCount = 3))
        rule.setContent { FloatingBubbleView(state, {}, { _, _ -> }, {}) }

        val badge = rule.onNodeWithTag(FloatingTags.BADGE, useUnmergedTree = true)
        badge.assertIsDisplayed()
        val leftDockX = badge.fetchSemanticsNode().boundsInRoot.center.x
        rule.runOnIdle { state = state.copy(snapLeft = false) }
        val rightDockX = badge.fetchSemanticsNode().boundsInRoot.center.x
        assertTrue(leftDockX > rightDockX)
        rule.runOnIdle { state = state.copy(badgeCount = 0) }
        rule.mainClock.advanceTimeBy(1_000)
        badge.assertDoesNotExist()
    }

    @Test
    fun `grab zone collapses the panel but a short drag rebounds`() {
        mount(FloatingUiState())
        val grab = rule.onNodeWithTag(FloatingTags.GRAB)
        val short = with(rule.density) { 55.dp.toPx() }
        val long = with(rule.density) { 95.dp.toPx() }
        grab.performTouchInput { swipe(center, center + Offset(0f, short), durationMillis = 450) }
        rule.runOnIdle { assertEquals(0, collapses) }
        grab.performTouchInput { swipe(center, center + Offset(0f, long), durationMillis = 450) }
        rule.runOnIdle {
            assertEquals(1, collapses)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `message swipe changes role and missing provider action uses host navigation`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        mount(FloatingUiState(activePerson = person, screen = PanelScreen.MESSAGES,
            round = RoundState.Editing(context, listOf(message))))

        rule.onNodeWithText("尚未配置可用的模型供应商").assertIsDisplayed()
        rule.onNodeWithText("生成回复").assertDoesNotExist()
        rule.onNodeWithTag(FloatingTags.PROVIDERS).performClick()
        val row = rule.onNodeWithTag(FloatingTags.MESSAGE + message.id)
        val displacement = with(rule.density) { 45.dp.toPx() }
        row.performTouchInput { swipe(center, center + Offset(displacement, 0f), durationMillis = 220) }
        rule.runOnIdle {
            assertEquals(1, navigations)
            assertEquals(listOf(FloatingIntent.ToggleMessageRole(message.id, MessageRole.SELF)), intents)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `reply menu sends feedback and horizontal mode pages locally through three candidates`() {
        val replyOptions = PromptComposer.REPLY_TONE_LABELS.entries.take(4).mapIndexed { index, (key, tone) ->
            ReplyCandidate(CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone, "回复 ${index + 1}")
        }
        val round = RoundState.Results(context, emptyList(), replyOptions)
        mount(FloatingUiState(screen = PanelScreen.RESULTS, round = round, providerReady = true,
            settings = FloatingSettings(replyCardLayout = ReplyCardLayout.HORIZONTAL)))
        val first = replyOptions.first()

        rule.onNodeWithTag(FloatingTags.TONE + first.id.value, useUnmergedTree = true).assertIsDisplayed()
        assertTrue(replyOptions.all { it.tone.length == 2 })
        rule.onNodeWithTag(FloatingTags.REPLY_PAGE + 0).assertIsSelected()
        rule.onNodeWithTag(FloatingTags.REPLY_PAGE + 2).performClick().assertIsSelected()
        rule.onNodeWithTag(FloatingTags.REPLY_PAGE + 3).assertDoesNotExist()
        rule.onNodeWithTag(FloatingTags.REPLY_PAGE + 0).performClick().assertIsSelected()
        rule.onNodeWithTag(FloatingTags.FEEDBACK + first.id.value).performClick()
        rule.onNodeWithText("不喜欢").assertIsDisplayed()
        rule.onNodeWithText("改写", substring = true).assertDoesNotExist()
        rule.onNodeWithText("喜欢").performClick()
        rule.onNodeWithText("上下").performClick()
        rule.onNodeWithText("换一批").performClick()
        rule.runOnIdle {
            assertEquals(listOf(
                FloatingIntent.ToggleCandidateFeedback(first.id, CandidateFeedback.LIKED),
                FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.VERTICAL),
                FloatingIntent.NextLocalBatch
            ), intents)
        }
    }

    @Test
    fun `all writable settings emit persistence intents alongside the read only round count`() {
        mount(FloatingUiState(
            activePerson = person,
            screen = PanelScreen.SETTINGS,
            archivedRoundCount = 12,
            settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
        ))
        rule.onNodeWithContentDescription("启用持续意图").performClick()
        rule.onNodeWithText("清空意图").performClick()
        rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(35f) }
        rule.onNodeWithText("大").performScrollTo().performClick()
        rule.onNodeWithContentDescription("点击窗外自动收起").performScrollTo().performClick()
        rule.onNodeWithText("左右").performScrollTo().performClick()
        rule.onNodeWithText("12 轮").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("打开主应用的供应商设置").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(listOf(
                FloatingIntent.UpdatePersistentIntention("周末见面", true),
                FloatingIntent.UpdatePersistentIntention("", false),
                FloatingIntent.UpdateBackdropOpacity(65),
                FloatingIntent.UpdateBubbleSize(BubbleSizeTier.LARGE_DP),
                FloatingIntent.UpdateAutoCollapseOutside(true),
                FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL)
            ), intents)
            assertEquals(1, navigations)
            assertEquals(0, inputRequests)
        }
    }

    private fun mount(state: FloatingUiState) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                FloatingPanel(
                    state, PanelInputEvents({ inputRequests++ }, { _, _ -> }),
                    onIntent = { intents += it }, onCopy = {}, onOpenAppPage = { navigations++ }, onCollapse = { collapses++ }
                )
            }
        }
    }
}
