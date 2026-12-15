package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.FloatingUsageStat
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.PendingMessageRemoval
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.model.BubbleUiState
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
import com.lovebrain.app.model.ShareResult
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
    private var movement = Offset.Zero
    private val resizedTo = mutableListOf<Pair<Int, Int>>()
    private var resizeCommits = 0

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
    fun `grab zone moves in both axes and only the collapse button dismisses`() {
        mount(FloatingUiState())
        val grab = rule.onNodeWithTag(FloatingTags.GRAB)
        val distance = with(rule.density) { 95.dp.toPx() }
        grab.performTouchInput { swipe(center, center + Offset(distance / 2, distance), durationMillis = 450) }
        rule.runOnIdle {
            assertTrue(movement.x > 0f)
            assertTrue(movement.y > 0f)
            assertEquals(0, collapses)
        }
        rule.onNodeWithContentDescription("收起悬浮窗").performClick()
        rule.runOnIdle {
            assertEquals(1, collapses)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `v142 header actions keep the forty dp touch floor`() {
        mount(FloatingUiState(activePerson = person))
        val minimumTouchPx = with(rule.density) { 40.dp.toPx() }

        listOf("设置", "收起悬浮窗").forEach { label ->
            val bounds = rule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
            assertTrue("$label 宽度不得小于 40dp", bounds.width >= minimumTouchPx)
            assertTrue("$label 高度不得小于 40dp", bounds.height >= minimumTouchPx)
        }
    }

    @Test
    fun `settings header swaps gear for back and centers the title over the stat bar`() {
        mount(FloatingUiState(activePerson = person, screen = PanelScreen.SETTINGS))

        // 设置页顶栏：⚙️ 换成「返回设置页」，中段是居中的「设置」标题，统计条不在树上
        rule.onNodeWithContentDescription("返回设置页").assertIsDisplayed()
        rule.onNodeWithContentDescription("设置").assertDoesNotExist()
        rule.onNodeWithText("设置").assertIsDisplayed()
        rule.onNodeWithTag(UsageStatTags.BAR).assertDoesNotExist()
        rule.onNodeWithContentDescription("收起悬浮窗").assertIsDisplayed()
    }

    @Test
    fun `panel pager follows external screen changes and swipes emit SwitchScreen`() {
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true))
        mount { state }

        // 外部 screen → MESSAGES：pager 同步过去，同时语义树上出现消息屏的加号按钮
        rule.runOnIdle { state = state.copy(screen = PanelScreen.MESSAGES) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithContentDescription("添加消息").assertIsDisplayed()
        // 手指向右滑（从第 1 页 MESSAGES 翻回第 0 页 INITIAL）：pager 发 SwitchScreen(INITIAL)
        intents.clear()
        val swipeDistance = with(rule.density) { 160.dp.toPx() }
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true)
            .performTouchInput { swipe(center, center + Offset(swipeDistance, 0f), durationMillis = 300) }
        rule.mainClock.advanceTimeBy(600)
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.INITIAL)), intents)
        }
        // 回声：意图回流后 state.screen 已是 INITIAL，再同步一次也不二次派发
        rule.runOnIdle { state = state.copy(screen = PanelScreen.INITIAL) }
        rule.mainClock.advanceTimeBy(600)
        rule.runOnIdle { assertEquals(0, inputRequests) }
    }

    @Test
    fun `pager is absent on settings and present on the initial screen`() {
        var state by mutableStateOf(FloatingUiState(activePerson = person, screen = PanelScreen.SETTINGS))
        mount { state }
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true).assertDoesNotExist()

        rule.runOnIdle { state = state.copy(screen = PanelScreen.INITIAL) }
        rule.waitForIdle()
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true).assertIsDisplayed()
    }

    // ═══════════ Wave 2 · 三态横滑闭环 ═══════════

    /** 按宿主口径把一条 SwitchScreen 意图写回 state（与真实 VM 的 `else` 分支同一行为）。 */
    private fun settle(state: FloatingUiState, intent: FloatingIntent): FloatingUiState =
        when (intent) {
            is FloatingIntent.SwitchScreen -> state.copy(screen = intent.screen)
            else -> state
        }

    @Test
    fun `swiping into an empty results page stays there instead of bouncing back`() {
        // 空轮次、没有候选：第 2 页是一片空的结果屏
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true, screen = PanelScreen.MESSAGES))
        mount { state }
        val distance = with(rule.density) { 160.dp.toPx() }

        // 从消息页左滑进空结果页
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true)
            .performTouchInput { swipe(center, center + Offset(-distance, 0f), durationMillis = 300) }
        rule.mainClock.advanceTimeBy(600)
        rule.runOnIdle { assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.RESULTS)), intents) }
        rule.runOnIdle { state = settle(state, intents.last()) }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("暂无候选回复，左右滑动回到消息页添加消息").assertIsDisplayed()

        // 再往回滑：空结果页 ⇄ 消息页双向都走得通，不弹回、不重复派发
        intents.clear()
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true)
            .performTouchInput { swipe(center, center + Offset(distance, 0f), durationMillis = 300) }
        rule.mainClock.advanceTimeBy(600)
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.MESSAGES)), intents)
            state = settle(state, intents.last())
        }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithContentDescription("添加消息").assertIsDisplayed()
        rule.runOnIdle { assertEquals("回声不得二次派发", 1, intents.size) }
    }

    @Test
    fun `the three pages can be traversed freely in both directions with an empty round`() {
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true, screen = PanelScreen.INITIAL))
        mount { state }
        val distance = with(rule.density) { 160.dp.toPx() }
        val pager = rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true)

        /** 滑一页并按宿主口径把意图写回 state，返回这一下滑出来的屏。 */
        fun swipeOnce(toRight: Boolean): PanelScreen {
            intents.clear()
            val dx = if (toRight) distance else -distance
            pager.performTouchInput { swipe(center, center + Offset(dx, 0f), durationMillis = 300) }
            rule.mainClock.advanceTimeBy(600)
            val screen = (intents.single() as FloatingIntent.SwitchScreen).screen
            rule.runOnIdle { state = settle(state, intents.single()) }
            rule.mainClock.advanceTimeBy(600)
            return screen
        }

        // INITIAL → MESSAGES → RESULTS：一路左滑到底
        assertEquals(PanelScreen.MESSAGES, swipeOnce(toRight = false))
        assertEquals(PanelScreen.RESULTS, swipeOnce(toRight = false))
        rule.onNodeWithText("暂无候选回复，左右滑动回到消息页添加消息").assertIsDisplayed()

        // RESULTS → MESSAGES → INITIAL：一路右滑回起点
        assertEquals(PanelScreen.MESSAGES, swipeOnce(toRight = true))
        assertEquals(PanelScreen.INITIAL, swipeOnce(toRight = true))
        rule.onNodeWithContentDescription("收起悬浮窗").assertIsDisplayed()
        rule.onNodeWithText("有事分享").assertIsDisplayed()
    }

    @Test
    fun `settings opens over any of the three pages and returns to the page it was opened from`() {
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true, screen = PanelScreen.RESULTS))
        mount { state }

        // 结果页上点 ⚙️：pager 让位给设置页
        rule.onNodeWithContentDescription("设置").performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS), intents.last()) }
        rule.runOnIdle { state = settle(state, intents.last()) }
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("返回设置页").assertIsDisplayed()

        // 点返回：pager 回来，仍停在结果页（不是被重置到初始页）
        rule.onNodeWithContentDescription("返回设置页").performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.CloseSettings, intents.last()) }
        rule.runOnIdle { state = state.copy(screen = PanelScreen.RESULTS) }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithTag(PanelPagerTags.ROOT, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("暂无候选回复，左右滑动回到消息页添加消息").assertIsDisplayed()
    }

    @Test
    fun `corner drag updates size during the gesture and commits once on release`() {
        mount(FloatingUiState())
        val handle = rule.onNodeWithTag(FloatingTags.RESIZE)
        val distance = with(rule.density) { 40.dp.toPx() }
        handle.performTouchInput {
            swipe(center, center - Offset(distance, distance), durationMillis = 450)
        }
        rule.runOnIdle {
            assertTrue(resizedTo.size > 1)
            assertTrue(resizedTo.last().first < resizedTo.first().first)
            assertTrue(resizedTo.last().second < resizedTo.first().second)
            assertEquals(1, resizeCommits)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `resize height starts from the fixed window height when content is shorter`() {
        rule.setContent {
            LoveBrainTheme {
                PanelResizeHandle(
                    panelSize = IntSize(300, 200),
                    heightLimit = 500,
                    onResize = { width, height -> resizedTo += width to height },
                    onResizeEnd = { resizeCommits++ }
                )
            }
        }
        val handle = rule.onNodeWithTag(FloatingTags.RESIZE)
        val distance = with(rule.density) { 40.dp.toPx() }
        handle.performTouchInput {
            swipe(center, center + Offset(0f, distance), durationMillis = 450)
        }
        rule.runOnIdle {
            assertTrue(resizedTo.isNotEmpty())
            assertTrue(resizedTo.last().second > 500)
            assertEquals(1, resizeCommits)
        }
    }

    @Test
    fun `avatar tap changes role and missing provider action uses host navigation`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        mount(FloatingUiState(activePerson = person, screen = PanelScreen.MESSAGES,
            round = RoundState.Editing(context, listOf(message))))

        rule.onNodeWithText("尚未配置可用的模型供应商").assertIsDisplayed()
        rule.onNodeWithText("生成回复").assertDoesNotExist()
        rule.onNodeWithTag(FloatingTags.PROVIDERS).performClick()
        rule.onNodeWithTag(MESSAGE_AVATAR_TAG_PREFIX + message.id, useUnmergedTree = true).performClick()
        rule.runOnIdle {
            assertEquals(1, navigations)
            assertEquals(listOf(FloatingIntent.ToggleMessageRole(message.id, MessageRole.SELF)), intents)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `the small delete button removes a message and the undo row can restore it`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        var state by mutableStateOf(FloatingUiState(activePerson = person, screen = PanelScreen.MESSAGES,
            round = RoundState.Editing(context, listOf(message)), providerReady = true))
        mount { state }

        rule.onNodeWithTag(MESSAGE_DELETE_TAG_PREFIX + message.id, useUnmergedTree = true).performClick()
        rule.runOnIdle {
            assertEquals(listOf(FloatingIntent.RemoveMessage(message.id)), intents)
            assertEquals(0, inputRequests)
            // 删除走撤销条恢复（横滑删除已移除，这里只钉「删除动作可撤销」的入口仍在）
            state = state.copy(pendingMessageRemoval = PendingMessageRemoval(message, 0))
        }
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.UndoRemoveMessage, intents.last()) }
    }

    @Test
    fun `the undo row appears after a removal and sends UndoRemoveMessage when tapped`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        var state by mutableStateOf(FloatingUiState(activePerson = person, screen = PanelScreen.MESSAGES,
            round = RoundState.Editing(context, listOf(message)), providerReady = true))
        mount { state }
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).assertDoesNotExist()

        rule.runOnIdle {
            state = state.copy(pendingMessageRemoval = PendingMessageRemoval(message, 0))
        }
        rule.onNodeWithText("已删除一条消息").assertIsDisplayed()
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).performClick()
        rule.runOnIdle { assertEquals(listOf<FloatingIntent>(FloatingIntent.UndoRemoveMessage), intents) }

        rule.runOnIdle { state = state.copy(pendingMessageRemoval = null) }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).assertDoesNotExist()
    }

    @Test
    fun `share tags stay inside the fixed window and their selected state remains actionable`() {
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true))
        mount { state }

        val pane = rule.onNodeWithTag(FloatingTags.ADVICE)
        val relation = rule.onNodeWithContentDescription("当前阶段 待了解")
        val entry = rule.onNodeWithText("有事分享")
        val skeletonBefore = rootBounds()
        val initialPaneHeight = pane.fetchSemanticsNode().boundsInRoot.height
        relation.assertIsDisplayed()
        entry.performClick()

        // 窗口高固定：骨架一寸不动；建议窗仍在滚动柱里按内容长高——变多的是屏内滚动，不是窗口
        rule.runOnIdle { state = state.copy(sharePhase = SharePhase.TAGS) }
        assertEquals(skeletonBefore, rootBounds())
        assertTrue(pane.fetchSemanticsNode().boundsInRoot.height > initialPaneHeight)
        pane.assertIsDisplayed()
        relation.assertIsDisplayed()
        rule.onNodeWithText("生活趣事").performClick()
        rule.onNodeWithContentDescription("生成分享建议").performClick()

        rule.runOnIdle {
            state = state.copy(sharePhase = SharePhase.RESULTS,
                shareResults = listOf(ShareResult("今天发现了一家有趣的店", listOf("轻松开场", "自然接话"))))
        }
        assertEquals(skeletonBefore, rootBounds())
        relation.assertIsDisplayed()
        entry.assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("复制第 1 条分享建议").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf(
                FloatingIntent.OpenShareTags,
                FloatingIntent.ToggleShareType("生活趣事"),
                FloatingIntent.GenerateShare,
                FloatingIntent.OpenShareTags
            ), intents)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `result controls regenerate and next round without nav or discard entries`() {
        val replyOptions = PromptComposer.REPLY_TONE_LABELS.entries.mapIndexed { index, (key, tone) ->
            ReplyCandidate(CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone, "回复 ${index + 1}")
        }
        val round = RoundState.Results(context, emptyList(), replyOptions)
        mount(FloatingUiState(screen = PanelScreen.RESULTS, round = round, providerReady = true,
            settings = FloatingSettings(replyCardLayout = ReplyCardLayout.HORIZONTAL)))
        val first = replyOptions.first()

        rule.onNodeWithTag(FloatingTags.TONE + first.id.value, useUnmergedTree = true).assertIsDisplayed()
        assertTrue(replyOptions.all { it.tone.length == 2 })
        rule.onNodeWithText("喜欢").assertDoesNotExist()
        rule.onNodeWithText("不喜欢").assertDoesNotExist()
        rule.onNodeWithText("改写", substring = true).assertDoesNotExist()
        rule.onNodeWithText("返回消息").assertDoesNotExist()
        rule.onNodeWithText("放弃本轮").assertDoesNotExist()
        rule.onNodeWithText("换一批").performClick()
        rule.runOnIdle {
            assertEquals(listOf(FloatingIntent.RegenerateReply), intents)
        }
    }

    @Test
    fun `vertical layout selects the card on tap and copy still sends CopyCandidate`() {
        val texts = listOf(
            "终于忙完啦。回家吃点热的，好好休息一下吧。",
            "忙了一天了，回家的路上要是看到喜欢的东西，可以给自己买一点。",
            "听起来今天真的很累。你想聊聊，还是更想先安静待一会儿？"
        )
        val candidates = PromptComposer.REPLY_TONE_LABELS.entries.take(texts.size).mapIndexed { index, (key, tone) ->
            ReplyCandidate(CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone, texts[index])
        }
        mount(FloatingUiState(screen = PanelScreen.RESULTS, providerReady = true,
            round = RoundState.Results(context, emptyList(), candidates),
            settings = FloatingSettings(replyCardLayout = ReplyCardLayout.VERTICAL)))

        candidates.forEachIndexed { index, candidate ->
            rule.onNodeWithTag(ResultsTags.LIST).performScrollToIndex(index)
            rule.onNodeWithTag(FloatingTags.TONE + candidate.id.value, useUnmergedTree = true).assertIsDisplayed()
        }
        rule.onNodeWithText("下一轮").assertIsDisplayed()
        // 点卡选中：卡片不再是纯阅读
        rule.onNodeWithText(texts[1]).performTouchInput { click() }
        rule.runOnIdle {
            assertEquals(listOf(FloatingIntent.ToggleSelectCandidate(candidates[1].id)), intents)
        }
        intents.clear()
        rule.onNodeWithTag(ResultsTags.COPY + candidates[1].id.value).performClick()
        rule.runOnIdle {
            assertEquals(listOf(FloatingIntent.CopyCandidate(candidates[1].id)), intents)
        }
    }

    @Test
    fun `all writable settings emit persistence intents alongside the live opacity preview`() {
        mount(FloatingUiState(
            activePerson = person,
            screen = PanelScreen.SETTINGS,
            settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
        ))
        rule.onNodeWithContentDescription("启用持续意图").performScrollTo().performClick()
        rule.onNodeWithText("清空意图").performScrollTo().performClick()
        rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(35f) }
        rule.onNodeWithText("大").performScrollTo().performClick()
        rule.onNodeWithText("左右").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(listOf(
                FloatingIntent.TogglePersistentIntention(true),
                FloatingIntent.ClearPersistentIntention,
                FloatingIntent.UpdateBackdropOpacity(65),
                FloatingIntent.UpdateBubbleSize(BubbleSizeTier.LARGE_DP),
                FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL)
            ), intents)
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `usage bar lives in the single row header and updates actual billed amounts`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                usageStat = FloatingUsageStat("¥1.235", "¥1.235", null, 15, "¥1.235")
            )
        )
        mount { state }

        rule.onNodeWithTag(UsageStatTags.BAR).assertIsDisplayed()
        rule.onNodeWithText("今日 ¥1.235").assertIsDisplayed()
        rule.onNodeWithText("本次 ¥1.235").assertIsDisplayed()
        rule.onNodeWithText("累计 15次").assertIsDisplayed()
        rule.onNodeWithText("已统计 ¥1.235").assertIsDisplayed()
        // Phase 7：主页顶栏的人物胶囊废除（人物切换移到设置页），顶栏只剩 ⚙️ | 统计 | ⌄
        rule.onNodeWithText(person.name).assertDoesNotExist()
        // 页头不再重复显示金额与归档状态，花费只走顶部统计条
        rule.onNodeWithText("¥1.23").assertDoesNotExist()
        rule.onNodeWithText("已归档 12 轮").assertDoesNotExist()

        rule.runOnIdle {
            state = state.copy(usageStat = FloatingUsageStat("¥2.000", "¥2.000", null, 16, "¥2.000"))
        }
        rule.onNodeWithText("今日 ¥2.000").assertIsDisplayed()
        rule.onNodeWithText("已统计 ¥2.000").assertIsDisplayed()
        rule.onNodeWithText("¥2.00").assertDoesNotExist()
    }

    @Test
    fun `an unbilled usage ledger shows a dash and never a fake zero amount`() {
        mount(
            FloatingUiState(
                activePerson = person,
                usageStat = FloatingUsageStat("—", "—", null, 4, "—")
            )
        )

        // 未计费是「不知道花了多少」，不是「没花钱」：142 统计条的今日/本次/已统计均为「—」
        rule.onNodeWithText("今日 —").assertIsDisplayed()
        rule.onNodeWithText("本次 —").assertIsDisplayed()
        rule.onNodeWithText("已统计 —").assertIsDisplayed()
        rule.onNodeWithText("¥0.00").assertDoesNotExist()
        // 累计生成次数是真实读数，未计费也照常显示
        rule.onNodeWithText("累计 4次").assertIsDisplayed()
    }

    @Test
    fun `before the usage ledger has loaded the bar is empty and no counts are invented`() {
        mount(FloatingUiState(activePerson = person, usageStat = null))

        rule.onNodeWithTag(UsageStatTags.BAR).assertIsDisplayed()
        rule.onAllNodesWithTag(UsageStatTags.PAGE_PREFIX, useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithText("¥0.00").assertDoesNotExist()
        // 账本还没到就不能把「未知」谎报成「零」
        rule.onNodeWithText("累计 0次").assertDoesNotExist()
        rule.onNodeWithText("回复 0 次", substring = true).assertDoesNotExist()
        rule.onNodeWithText("记忆 0 次", substring = true).assertDoesNotExist()
    }

    @Test
    fun `grab and resize gestures report their start and end to the host exactly once`() {
        val log = mutableListOf<String>()
        // 这一条要把手势起止回调接出来看，所以不走默认空回调的 mount
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                FloatingPanel(
                    FloatingUiState(), PanelInputEvents({ inputRequests++ }, { _, _ -> }),
                    onIntent = { intents += it },
                    onCopy = {},
                    onOpenAppPage = {},
                    onCollapse = {},
                    onMove = { _, _ -> },
                    onGeometryGestureStart = { log += "start" },
                    onGeometryGestureEnd = { log += "end" },
                    onResize = { _, _ -> },
                    onResizeEnd = {},
                    onTemporarilyHide = {},
                    onCloseWindow = {}
                )
            }
        }

        val distance = with(rule.density) { 40.dp.toPx() }
        rule.onNodeWithTag(FloatingTags.GRAB).performTouchInput {
            swipe(center, center + Offset(0f, distance), durationMillis = 300)
        }
        rule.onNodeWithTag(FloatingTags.RESIZE).performTouchInput {
            swipe(center, center + Offset(distance, 0f), durationMillis = 300)
        }
        rule.runOnIdle {
            assertEquals(
                "拖动条与缩放手柄各自：开始一次、结束一次；宿主据此把拖动排除在窗外点击之外",
                listOf("start", "end", "start", "end"), log
            )
        }
    }

    @Test
    fun `a long error notice stays dismissable and does not push the content out of reach`() {
        val candidates = PromptComposer.REPLY_TONE_LABELS.entries.take(3).mapIndexed { index, (key, tone) ->
            ReplyCandidate(CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone, "回复 ${index + 1}")
        }
        val longError = (1..40).joinToString(" ") { "第${it}段供应商返回的错误详情" }
        mount(FloatingUiState(screen = PanelScreen.RESULTS, activePerson = person, providerReady = true,
            round = RoundState.Results(context, emptyList(), candidates),
            settings = FloatingSettings(replyCardLayout = ReplyCardLayout.VERTICAL), lastError = longError))

        // 错误条本身可点（折叠 ⇄ 展开），「关闭提示」可达且能派发 DismissError，候选列表仍在屏内。
        // 「折叠后只占 3 行高」在 Robolectric 下量不出来（这里中文长串不换行），待真机验证。
        val notice = rule.onNodeWithTag(FloatingTags.NOTICE_ERROR)
        assertTrue("错误条必须可点（展开/收起）",
            notice.fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        rule.onNodeWithTag(ResultsTags.LIST).assertIsDisplayed()
        rule.onNodeWithContentDescription("关闭提示").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.DismissError, intents.last()) }
        // 错误原文必须完整留在语义树里：折叠只影响显示，不丢信息
        rule.onNodeWithText(longError).assertExists()
    }

    private fun mount(state: FloatingUiState) = mount { state }

    /**
     * 面板骨架那一块矩形：顶边取拖动带上沿，底边取缩放手柄下沿，左右取两者较宽者。
     * 根上没有 testTag（[FloatingPanel] 的对外签名不能动），拿根 Column 首尾两个直接子节点当代理；
     * 它与根本身差着根的底部内边距这一常量，所以只用来比「前后一寸不动」，不拿来断言等于窗口。
     */
    private fun rootBounds(): Rect {
        val grab = rule.onNodeWithTag(FloatingTags.GRAB).fetchSemanticsNode().boundsInRoot
        val resize = rule.onNodeWithTag(FloatingTags.RESIZE).fetchSemanticsNode().boundsInRoot
        return Rect(
            left = minOf(grab.left, resize.left),
            top = grab.top,
            right = maxOf(grab.right, resize.right),
            bottom = maxOf(grab.bottom, resize.bottom)
        )
    }

    private fun mount(state: () -> FloatingUiState) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                FloatingPanel(
                    state(), PanelInputEvents({ inputRequests++ }, { _, _ -> }),
                    onIntent = { intents += it },
                    onCopy = {},
                    onOpenAppPage = { navigations++ },
                    onCollapse = { collapses++ },
                    onMove = { x, y -> movement += Offset(x, y) },
                    onResize = { width, height -> resizedTo += width to height },
                    onResizeEnd = { resizeCommits++ },
                    onTemporarilyHide = {},
                    onCloseWindow = {}
                )
            }
        }
    }
}
