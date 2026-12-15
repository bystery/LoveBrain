package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.center
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.ReplyGenerationProgress
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.StreamingCandidate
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
 * 结果屏独有单测（Phase 7 紧凑单行卡）：只覆盖 FloatingResultsScreen 的行为，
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
        stale: Boolean = false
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
    fun `vertical list fills the remaining fixed panel height`() {
        mount(results(candidates(1)))

        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag(ResultsTags.LIST).fetchSemanticsNode().boundsInRoot
        val actionsTop = rule.onNodeWithTag(ResultsTags.NEXT_ROUND).fetchSemanticsNode().boundsInRoot.top
        assertEquals(root.top, list.top, 0.01f)
        with(rule.density) { assertEquals(5.dp.toPx(), actionsTop - list.bottom, 0.5f) }
        assertTrue(
            "固定窗口高下列表必须铺满剩余空间：list=$list root=$root",
            with(rule.density) { list.height > 300.dp.toPx() }
        )
    }

    @Test
    fun `tapping a card selects it and next round follows the selection`() {
        val items = candidates(3)
        var state by mutableStateOf(results(items))
        mount { state }

        val next = rule.onNodeWithTag(ResultsTags.NEXT_ROUND)
        next.assertIsNotEnabled()

        // 点卡片本体 = 轻量选中
        rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true)
            .performClick()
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
    fun `selected card carries selected semantics for the panel to read`() {
        val items = candidates(2)
        mount(results(items, selectedId = items[0].id))

        val selected = rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true)
        val unselected = rule.onNodeWithTag(ResultsTags.CARD + items[1].id.value, useUnmergedTree = true)
        // selectable(selected = false) 同样会挂 Selected 属性，只是值为 false：断言的是值，不是属性在不在
        selected.assertIsSelected()
        unselected.assertIsNotSelected()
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
            // 复制只写剪贴板，不再重复派发选中（选中走点卡）
            assertEquals(listOf<FloatingIntent>(FloatingIntent.CopyCandidate(items[0].id)), intents)
        }
    }

    @Test
    fun `the card is a single row with tag and copy vertically centered`() {
        val items = candidates(1)
        mount(results(items))

        val card = rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val tag = rule.onNodeWithTag(FloatingTags.TONE + items[0].id.value, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val copy = rule.onNodeWithTag(ResultsTags.COPY + items[0].id.value).fetchSemanticsNode().boundsInRoot

        // 三段式：标签在左、复制在右、两者纵向居中于卡内——谁也不许掉到第二行
        assertTrue("标签必须贴卡片左缘（8dp 内边距）", tag.left >= card.left)
        assertTrue("标签在左段", tag.center.x < card.center.x)
        assertTrue("复制在右段", copy.center.x > card.center.x)
        with(rule.density) {
            assertEquals("标签纵向居中", card.center.y, tag.center.y, 1.5f)
            assertEquals("复制钮纵向居中", card.center.y, copy.center.y, 1.5f)
        }
        rule.onNodeWithTag(ResultsTags.COPY_BOX + items[0].id.value, useUnmergedTree = true)
            .assertWidthIsEqualTo(28.dp).assertHeightIsEqualTo(28.dp)
    }

    @Test
    fun `the horizontal lane deals compact fixed width cards with a page indicator`() {
        val items = candidates(3)
        mount(results(items, layout = ReplyCardLayout.HORIZONTAL))

        val card = rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true)
        card.assertIsDisplayed().assertWidthIsEqualTo(158.dp)
        // 紧凑卡不再有 150dp 固定高：高度按单行内容自适应，但不会低于 38dp 的卡面地板
        assertTrue(
            "横向档卡高必须明显低于旧三行巨卡的 150dp",
            card.fetchSemanticsNode().boundsInRoot.height < with(rule.density) { 150.dp.toPx() }
        )
        rule.onNodeWithTag(ResultsTags.PAGE_INDICATOR).assertIsDisplayed()
        rule.onNodeWithContentDescription("上一条候选").assertDoesNotExist()
        rule.onNodeWithContentDescription("下一条候选").assertDoesNotExist()
    }

    @Test
    fun `the copy tick reverts on its own after about a second`() {
        mount(results(candidates(1)))
        val id = "c0"

        rule.onNodeWithTag(ResultsTags.COPY + id).performClick()
        rule.onNodeWithContentDescription("已复制").assertIsDisplayed()

        // 对勾自己收回、不需要用户点掉；超过 COPY_TICK_MS 后状态名回到「复制回复」
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(COPY_TICK_MS + 1)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithContentDescription("复制回复").assertIsDisplayed()
        rule.onNodeWithContentDescription("已复制").assertDoesNotExist()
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
    fun `back to messages and discard round are gone from the results page`() {
        val items = candidates(2)
        mount(results(items, selectedId = items[0].id, stale = true))

        rule.onNodeWithText("返回消息").assertDoesNotExist()
        rule.onNodeWithText("放弃本轮").assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.NEXT_ROUND).assertHasClickAction()
    }

    @Test
    fun `empty state hints at swiping back to messages instead of a back button`() {
        mount(
            FloatingUiState(screen = PanelScreen.RESULTS, providerReady = true, activePerson = person)
        )
        rule.onNodeWithText("暂无候选回复，左右滑动回到消息页添加消息").assertIsDisplayed()
        rule.onNodeWithText("返回消息").assertDoesNotExist()
    }

    // ═══════════ Wave 2 · 真流式逐字直出 ═══════════

    @Test
    fun `thinking state shows the compact themed hint and nothing else until the first token`() {
        mount(results(emptyList(), generating = true, layout = ReplyCardLayout.VERTICAL))

        rule.onNodeWithTag(ResultsTags.THINKING).assertIsDisplayed()
        rule.onNodeWithText("军师正在思考回复…").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.STREAMING + "tones.warm").assertDoesNotExist()
        // 「暂无候选回复」空态文案与思考卡互斥：生成中不念空态
        rule.onNodeWithText("暂无候选回复").assertDoesNotExist()
        // 停止按钮随思考卡一起在场：首字迟迟不来时用户随时能停
        rule.onNodeWithTag(ResultsTags.STOP).assertIsDisplayed()
    }

    @Test
    fun `streaming candidate renders as a single row card with the tone tag and types the text out`() {
        val state = results(emptyList(), generating = true).copy(
            streamingCandidate = StreamingCandidate("tones.warm", "走心", "周末吃寿喜烧？")
        )
        mount(state)

        val card = rule.onNodeWithTag(ResultsTags.STREAMING + "tones.warm", useUnmergedTree = true)
        card.assertIsDisplayed()
        assertFalse("流式卡不是候选，不可点", card.fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        // 语气标签与正式卡同一枚胶囊
        rule.onNodeWithText("走心").assertIsDisplayed()
        // 它不是候选：没有正式卡的 testTag，也没有复制钮
        rule.onNodeWithTag(ResultsTags.CARD + "tones.warm").assertDoesNotExist()

        // 打字机逐字吐出：首帧只有前几个字，整句要等时钟推进才凑齐
        rule.onNodeWithText("周末吃寿喜烧？").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(2_000)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("周末吃寿喜烧？").assertIsDisplayed()
    }

    @Test
    fun `thinking card is replaced in place by the streaming card once the first token lands`() {
        var state by mutableStateOf(results(emptyList(), generating = true))
        mount { state }

        rule.onNodeWithTag(ResultsTags.THINKING).assertIsDisplayed()
        val thinkingTop = rule.onNodeWithTag(ResultsTags.THINKING).fetchSemanticsNode().boundsInRoot.top

        rule.runOnIdle { state = state.copy(streamingCandidate = StreamingCandidate("recommended", "推荐", "今")) }
        rule.onNodeWithTag(ResultsTags.THINKING).assertDoesNotExist()
        val streaming = rule.onNodeWithTag(ResultsTags.STREAMING + "recommended", useUnmergedTree = true)
        streaming.assertIsDisplayed()
        // 原位替换：两张卡顶边落在同一处，版面不跳
        assertEquals(thinkingTop, streaming.fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test
    fun `the streaming card gives way to the real card when the candidate closes`() {
        val closed = ReplyCandidate(CandidateId("c0"), GenerationId("g1"), person.id, "recommended", "推荐", "今天下班有点累")
        var state by mutableStateOf(
            results(emptyList(), generating = true).copy(streamingCandidate = StreamingCandidate("recommended", "推荐", "今天下"))
        )
        mount { state }

        rule.onNodeWithTag(ResultsTags.STREAMING + "recommended", useUnmergedTree = true).assertIsDisplayed()

        rule.runOnIdle { state = results(listOf(closed), generating = true) }
        rule.onNodeWithTag(ResultsTags.STREAMING + "recommended", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.CARD + "c0", useUnmergedTree = true).assertIsDisplayed()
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
