package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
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
 * 消息列表新增一条后要不要跟到最新（纯函数逐值钉）：
 * 本来就停在最新 → 跟；正在往上翻看历史 → 阅读位置留在原地。
 *
 * 判据里不再有「正在滚动」这一项：`isScrollInProgress` 分不清手指滚动和程序滚动，
 * 自己发的跟随滚动也会让它为 true；那层保护改由 Compose 层的 `programmaticFollow` 承担，
 * 由下面 [FloatingMessagesScrollTest] 的集成用例钉住。
 */
class FollowNewMessagePureTest {

    private val slack = 8f

    @Test
    fun `follows when the last visible message sits at the bottom edge`() {
        assertTrue(shouldFollowNewMessage(lastVisibleOffset = 360, lastVisibleSize = 40, lastVisibleIsFinal = true, viewportEnd = 400, slackPx = slack))
        // 间距与取整的几像素不算「离开底部」
        assertTrue(shouldFollowNewMessage(lastVisibleOffset = 355, lastVisibleSize = 40, lastVisibleIsFinal = true, viewportEnd = 400, slackPx = slack))
    }

    @Test
    fun `does not follow when the reader has scrolled up into history`() {
        assertFalse(shouldFollowNewMessage(lastVisibleOffset = 300, lastVisibleSize = 40, lastVisibleIsFinal = true, viewportEnd = 400, slackPx = slack))
    }

    /**
     * 真实 LazyColumn 翻历史时的形态：视口被填满，最后一个可见项的底边贴着视口底，
     * 但它只是列表中段的一条。只看底边会把它误判成「停在最新」。
     */
    @Test
    fun `does not follow when the viewport is full but the last visible message is not the final one`() {
        assertFalse(
            shouldFollowNewMessage(
                lastVisibleOffset = 360, lastVisibleSize = 40, lastVisibleIsFinal = false, viewportEnd = 400, slackPx = slack
            )
        )
    }

    @Test
    fun `an empty list follows because there is nothing to read away from`() {
        assertTrue(shouldFollowNewMessage(lastVisibleOffset = null, lastVisibleSize = null, lastVisibleIsFinal = false, viewportEnd = 400, slackPx = slack))
    }
}

/**
 * Compose 层：开局与换人物时列表直接落到底部、贴底时来了新消息继续贴底；
 * 上翻看历史时阅读位置不被拽走；连发两条时第二条也跟到底。
 *
 * 阅读位置从列表节点的 [SemanticsProperties.VerticalScrollAxisRange] 读：LazyColumn 的值是
 * `首可见下标 × 500 + 首项滚动偏移`，所以「值不变」=「首可见项与偏移都没动」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class FloatingMessagesScrollTest {
    @get:Rule
    val rule = createComposeRule()

    private val personA = PersonSummary(PersonId("p1"), "安安", "")
    private val personB = PersonSummary(PersonId("p2"), "小鹿", "")
    private val contextA = RoundContext(RoundId("r1"), personA.id)
    private val contextB = RoundContext(RoundId("r2"), personB.id)

    private fun messages(n: Int, prefix: String = "消息") =
        (0 until n).map { CapturedMessage("$prefix-$it", MessageRole.OTHER, "$prefix ${it + 1}") }

    private fun state(person: PersonSummary, context: RoundContext, msgs: List<CapturedMessage>) = FloatingUiState(
        activePerson = person, screen = PanelScreen.MESSAGES, providerReady = true,
        round = RoundState.Editing(context, msgs)
    )

    private fun tagOf(msg: CapturedMessage) = FloatingTags.MESSAGE + msg.id

    /** 列表当前的阅读位置（px 无关的语义值）：首可见下标 × 500 + 首项滚动偏移 */
    private fun readingPosition(): Float =
        rule.onNodeWithTag(FloatingTags.MESSAGE_LIST).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun `a message arriving while at the latest keeps the list pinned to the newest`() {
        val initial = messages(30)
        var state by mutableStateOf(state(personA, contextA, initial))
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme { FloatingMessagesScreen(state, PanelInputEvents({}, { _, _ -> }), {}, {}) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(tagOf(initial.last()), useUnmergedTree = true).assertIsDisplayed()

        val added = CapturedMessage("new-1", MessageRole.OTHER, "新来的一条")
        state = state.copy(round = RoundState.Editing(contextA, initial + added))
        rule.waitForIdle()
        rule.onNodeWithTag(tagOf(added), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a message arriving while reading history leaves the reading position untouched`() {
        val initial = messages(30)
        var state by mutableStateOf(state(personA, contextA, initial))
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme { FloatingMessagesScreen(state, PanelInputEvents({}, { _, _ -> }), {}, {}) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(FloatingTags.MESSAGE_LIST).performScrollToIndex(5)
        val before = readingPosition()
        // 先钉住前提：确实翻进了历史，而不是还在底部
        assertTrue("前提：首可见项应是第 5 条", before >= 5 * 500 && before < 6 * 500)
        rule.onNodeWithTag(tagOf(initial.last()), useUnmergedTree = true).assertDoesNotExist()

        val added = CapturedMessage("new-1", MessageRole.OTHER, "看历史时新来的一条")
        state = state.copy(round = RoundState.Editing(contextA, initial + added))
        rule.waitForIdle()
        assertEquals("翻看历史时来了新消息，阅读位置必须留在原地", before, readingPosition())
        rule.onNodeWithTag(tagOf(added), useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag(tagOf(initial[5]), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `two messages arriving back to back both keep following to the newest`() {
        val initial = messages(30)
        var state by mutableStateOf(state(personA, contextA, initial))
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme { FloatingMessagesScreen(state, PanelInputEvents({}, { _, _ -> }), {}, {}) }
            }
        }
        rule.waitForIdle()

        // 两次 size 变化挤在同一拍里：第二条到达时第一条触发的跟随滚动还没落定。
        // 自己发的 scrollToItem 若把「贴底」读数污染成 false，第二条就停在这里不跟了。
        val first = CapturedMessage("new-1", MessageRole.OTHER, "连发第一条")
        val second = CapturedMessage("new-2", MessageRole.OTHER, "连发第二条")
        rule.runOnIdle {
            state = state.copy(round = RoundState.Editing(contextA, initial + first))
            state = state.copy(round = RoundState.Editing(contextA, initial + first + second))
        }
        rule.waitForIdle()
        rule.onNodeWithTag(tagOf(second), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `switching person lands on the bottom without a scroll animation`() {
        val initial = messages(30)
        var state by mutableStateOf(state(personA, contextA, initial))
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme { FloatingMessagesScreen(state, PanelInputEvents({}, { _, _ -> }), {}, {}) }
            }
        }
        rule.waitForIdle()

        val other = messages(30, "小鹿")
        state = state.copy(activePerson = personB, round = RoundState.Editing(contextB, other))
        rule.waitForIdle()
        // 换人后首帧就该停在底部：新人物最后一条直接可见
        rule.onNodeWithTag(tagOf(other.last()), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `results round displays roundMessages and roundAdvisorNote on messages screen`() {
        val cached = listOf(
            CapturedMessage("r-1", MessageRole.OTHER, "刚加完班准备回家"),
            CapturedMessage("r-2", MessageRole.SELF, "辛苦啦，路上注意安全")
        )
        val candidates = listOf(
            ReplyCandidate(CandidateId("c-1"), GenerationId("g-1"), personA.id, "warm", "温暖", "到家告诉我一声")
        )
        val state = FloatingUiState(
            activePerson = personA,
            screen = PanelScreen.MESSAGES,
            providerReady = true,
            round = RoundState.Results(
                context = contextA,
                capturedMessages = cached,
                candidates = candidates,
                advisorNote = "语气自然轻松一点"
            )
        )
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme { FloatingMessagesScreen(state, PanelInputEvents({}, { _, _ -> }), {}, {}) }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(tagOf(cached.last()), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("补充：语气自然轻松一点").assertIsDisplayed()
    }
}
