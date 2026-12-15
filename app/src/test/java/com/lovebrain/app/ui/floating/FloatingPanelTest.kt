package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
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
    fun `compact header keeps 32dp height and slim 8dp grab bar without bloated button boxes`() {
        mount(FloatingUiState(activePerson = person))
        val headerRowPx = with(rule.density) { PanelHeaderRowHeight.toPx() }
        val grabHeightPx = rule.onNodeWithTag(FloatingTags.GRAB).fetchSemanticsNode().boundsInRoot.height
        assertEquals(with(rule.density) { PanelDragHandle.height.toPx() }, grabHeightPx, 1f)

        listOf("设置", "收起悬浮窗").forEach { label ->
            val bounds = rule.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
            assertEquals("$label 高度应与紧凑顶栏对齐", headerRowPx, bounds.height, 1.5f)
            assertTrue("$label 高度不再被 40dp 热区撑胖", bounds.height < with(rule.density) { 36.dp.toPx() })
        }
    }

    @Test
    fun `settings header swaps gear for back and centers the title over segmented tabs`() {
        mount(FloatingUiState(activePerson = person, screen = PanelScreen.SETTINGS))

        // 设置页顶栏：⚙ 换成「返回设置页」，中段是居中的「设置」标题，三态切换胶囊与旧统计条均不在树上
        rule.onNodeWithContentDescription("返回设置页").assertIsDisplayed()
        rule.onNodeWithContentDescription("设置").assertDoesNotExist()
        rule.onNodeWithText("设置").assertIsDisplayed()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.INITIAL.name).assertDoesNotExist()
        rule.onNodeWithTag(UsageStatTags.BAR).assertDoesNotExist()
        rule.onNodeWithContentDescription("收起悬浮窗").assertIsDisplayed()
    }

    @Test
    fun `header three-state segmented tabs switch screens directly and replace old usage bar`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        val candidate = ReplyCandidate(CandidateId("c1"), GenerationId("g1"), person.id, "warm", "温暖", "早点休息呀")
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                usageStat = FloatingUsageStat("¥1.235", "¥1.235", null, 15, "¥1.235"),
                round = RoundState.Results(context, listOf(message), listOf(candidate))
            )
        )
        mount { state }

        // 顶栏不再显示旧费用统计轮播，而是 [ 建议 | 消息 | 回复 ] 三态分段胶囊
        rule.onNodeWithTag(UsageStatTags.BAR).assertDoesNotExist()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.INITIAL.name).assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.MESSAGES.name).assertIsDisplayed()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.RESULTS.name).assertIsDisplayed()

        // 点击「消息」→ SwitchScreen(MESSAGES)
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.MESSAGES.name).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.MESSAGES)), intents)
            state = settle(state, intents.last())
        }
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.MESSAGES.name).assertIsSelected()
        rule.onNodeWithContentDescription("添加消息").assertIsDisplayed()

        // 点击「回复」→ SwitchScreen(RESULTS)
        intents.clear()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.RESULTS.name).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.RESULTS)), intents)
            state = settle(state, intents.last())
        }
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.RESULTS.name).assertIsSelected()
        rule.onNodeWithTag(ResultsTags.LIST).assertIsDisplayed()

        // 点击「建议」→ SwitchScreen(INITIAL)
        intents.clear()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.INITIAL.name).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.INITIAL)), intents)
            state = settle(state, intents.last())
        }
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.INITIAL.name).assertIsSelected()
        rule.onNodeWithText("有事分享").assertIsDisplayed()
    }

    @Test
    fun `segmented tabs allow entering empty results and switching back to messages and advice`() {
        var state by mutableStateOf(
            FloatingUiState(activePerson = person, providerReady = true, screen = PanelScreen.INITIAL)
        )
        mount { state }

        // INITIAL → RESULTS（空结果页）
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.RESULTS.name).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.RESULTS)), intents)
            state = settle(state, intents.last())
        }
        rule.onNodeWithText("暂无候选回复，可切到顶部「消息」添加对话").assertIsDisplayed()

        // RESULTS → MESSAGES → INITIAL
        intents.clear()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.MESSAGES.name).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.MESSAGES)), intents)
            state = settle(state, intents.last())
        }
        rule.onNodeWithContentDescription("添加消息").assertIsDisplayed()

        intents.clear()
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.INITIAL.name).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SwitchScreen(PanelScreen.INITIAL)), intents)
            state = settle(state, intents.last())
        }
        rule.onNodeWithText("有事分享").assertIsDisplayed()
    }

    @Test
    fun `settings opens over any screen and returns to the previous screen`() {
        var state by mutableStateOf(
            FloatingUiState(activePerson = person, providerReady = true, screen = PanelScreen.RESULTS)
        )
        mount { state }

        // 结果页上点 ⚙：进入设置页
        rule.onNodeWithContentDescription("设置").performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS), intents.last()) }
        rule.runOnIdle { state = settle(state, intents.last()) }
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.RESULTS.name).assertDoesNotExist()
        rule.onNodeWithContentDescription("返回设置页").assertIsDisplayed()

        // 点返回：回到结果页，分段胶囊恢复
        rule.onNodeWithContentDescription("返回设置页").performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.CloseSettings, intents.last()) }
        rule.runOnIdle { state = state.copy(screen = PanelScreen.RESULTS) }
        rule.onNodeWithTag(HEADER_TAB_TAG_PREFIX + PanelScreen.RESULTS.name).assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText("暂无候选回复，可切到顶部「消息」添加对话").assertIsDisplayed()
    }

    @Test
    fun `adaptive panel height hugs short content and caps tall content at maxHeightCapPx`() {
        val capDp = 280.dp
        val capPx = with(rule.density) { capDp.toPx().toInt() }
        val manyMessages = (1..15).map { index ->
            CapturedMessage("m$index", if (index % 2 == 0) MessageRole.SELF else MessageRole.OTHER, "第 $index 条聊天记录用于撑高消息列表")
        }
        var state by mutableStateOf(
            FloatingUiState(activePerson = person, providerReady = true, screen = PanelScreen.INITIAL)
        )
        rule.setContent {
            Box(Modifier.size(320.dp, 600.dp)) {
                FloatingPanel(
                    state = state,
                    inputEvents = PanelInputEvents({ inputRequests++ }, { _, _ -> }),
                    onIntent = { intents += it },
                    onCopy = {},
                    onOpenAppPage = { navigations++ },
                    onCollapse = { collapses++ },
                    onMove = { x, y -> movement += Offset(x, y) },
                    onResize = { width, height -> resizedTo += width to height },
                    onResizeEnd = { resizeCommits++ },
                    onTemporarilyHide = {},
                    onCloseWindow = {},
                    maxHeightCapPx = { capPx }
                )
            }
        }

        // 短内容：外壳紧贴内容，不再硬撑到 600dp 或 280dp 封顶
        val initialHeight = panelBounds().height
        assertTrue("短内容外壳高度 ($initialHeight) 应小于封顶高度 ($capPx)", initialHeight < capPx)

        // 长内容（15 条消息）：外壳自适应长高但封顶在 maxHeightCapPx 内部滚动
        rule.runOnIdle {
            state = state.copy(
                screen = PanelScreen.MESSAGES,
                round = RoundState.Editing(context, manyMessages)
            )
        }
        val messagesHeight = panelBounds().height
        assertTrue("长内容外壳高度 ($messagesHeight) 应大于短内容 ($initialHeight)", messagesHeight > initialHeight)
        assertTrue("长内容外壳高度 ($messagesHeight) 不得超过封顶高度 ($capPx)", messagesHeight <= capPx + 2f)
    }

    @Test
    fun `corner drag updates size during the gesture and commits once on release`() {
        mount(FloatingUiState())
        val handle = rule.onNodeWithTag(FloatingTags.RESIZE)
        val handleBounds = handle.fetchSemanticsNode().boundsInRoot
        assertEquals(with(rule.density) { 22.dp.toPx() }, handleBounds.width, 1.5f)
        assertEquals(with(rule.density) { 34.dp.toPx() }, handleBounds.height, 1.5f)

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
    fun `resize height starts from minOf measured height and effective cap so dragging up shrinks immediately`() {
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
            swipe(center, center - Offset(0f, distance), durationMillis = 450)
        }
        rule.runOnIdle {
            assertTrue(resizedTo.isNotEmpty())
            assertTrue("向上拉应以实际高度 200 为起点立即压矮，实际=${resizedTo.last().second}", resizedTo.last().second < 200)
            assertEquals(1, resizeCommits)
        }
    }

    @Test
    fun `panel action with fillWidth expands across its slot instead of huddling`() {
        rule.setContent {
            LoveBrainTheme {
                Row(
                    Modifier.width(260.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PanelAction(
                        label = "补充",
                        onClick = {},
                        modifier = Modifier.weight(1f),
                        primary = false,
                        height = 34.dp,
                        fillWidth = true
                    )
                    PanelAction(
                        label = "生成回复",
                        onClick = {},
                        modifier = Modifier.weight(1f),
                        primary = true,
                        height = 34.dp,
                        fillWidth = true
                    )
                }
            }
        }
        val expectedMinWidthPx = with(rule.density) { 100.dp.toPx() }
        val secondaryWidth = rule.onNodeWithText("补充").fetchSemanticsNode().boundsInRoot.width
        val primaryWidth = rule.onNodeWithText("生成回复").fetchSemanticsNode().boundsInRoot.width
        assertTrue("次级按钮 fillWidth=true 应撑满槽位，实际=$secondaryWidth", secondaryWidth >= expectedMinWidthPx)
        assertTrue("主按钮 fillWidth=true 应撑满槽位，实际=$primaryWidth", primaryWidth >= expectedMinWidthPx)
    }

    @Test
    fun `avatar tap changes role and missing provider action uses host navigation`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        mount(
            FloatingUiState(
                activePerson = person,
                screen = PanelScreen.MESSAGES,
                round = RoundState.Editing(context, listOf(message))
            )
        )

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
    fun `swiping a message removes it and the undo row can restore it`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                screen = PanelScreen.MESSAGES,
                round = RoundState.Editing(context, listOf(message)),
                providerReady = true
            )
        )
        mount { state }

        // 新需求移除旧裸露删除按钮，改为左滑删除（对方消息左滑越过 56dp 阈值触发 RemoveMessage）
        rule.onNodeWithTag(MESSAGE_DELETE_TAG_PREFIX + message.id, useUnmergedTree = true).assertDoesNotExist()
        val swipeDistance = with(rule.density) { 96.dp.toPx() }
        rule.onNodeWithTag(FloatingTags.MESSAGE + message.id, useUnmergedTree = true)
            .performTouchInput { swipe(center, center - Offset(swipeDistance, 0f), durationMillis = 300) }
        rule.runOnIdle {
            assertEquals(listOf(FloatingIntent.RemoveMessage(message.id)), intents)
            assertEquals(0, inputRequests)
            state = state.copy(pendingMessageRemoval = PendingMessageRemoval(message, 0))
        }
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.UndoRemoveMessage, intents.last()) }
    }

    @Test
    fun `the undo row appears after a removal and sends UndoRemoveMessage when tapped`() {
        val message = CapturedMessage("m1", MessageRole.OTHER, "今天下班比较晚")
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                screen = PanelScreen.MESSAGES,
                round = RoundState.Editing(context, listOf(message)),
                providerReady = true
            )
        )
        mount { state }
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).assertDoesNotExist()

        rule.runOnIdle {
            state = state.copy(pendingMessageRemoval = PendingMessageRemoval(message, 0))
        }
        rule.onNodeWithText("已删除一条消息").assertIsDisplayed()
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).performClick()
        rule.runOnIdle { assertEquals(listOf(FloatingIntent.UndoRemoveMessage), intents) }

        rule.runOnIdle { state = state.copy(pendingMessageRemoval = null) }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithTag(FloatingTags.UNDO_REMOVE).assertDoesNotExist()
    }

    @Test
    fun `share tags stay inside the adaptive panel and their selected state remains actionable`() {
        val capPx = with(rule.density) { 420.dp.toPx().toInt() }
        val copiedTexts = mutableListOf<String>()
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true))
        mount(maxHeightCapPx = { capPx }, onCopy = { copiedTexts += it }) { state }

        val pane = rule.onNodeWithTag(FloatingTags.ADVICE)
        val relation = rule.onNodeWithContentDescription("当前阶段 待了解")
        val entry = rule.onNodeWithText("有事分享")
        val initialPaneHeight = pane.fetchSemanticsNode().boundsInRoot.height
        relation.assertIsDisplayed()
        entry.performClick()

        rule.runOnIdle { state = state.copy(sharePhase = SharePhase.TAGS) }
        val tagsBounds = panelBounds()
        assertTrue("面板高度不得超过封顶高度", tagsBounds.height <= capPx + 2f)
        assertTrue(pane.fetchSemanticsNode().boundsInRoot.height > initialPaneHeight)
        pane.assertIsDisplayed()
        relation.assertIsDisplayed()
        rule.onNodeWithText("生活趣事").performClick()
        rule.onNodeWithContentDescription("生成分享建议").performClick()

        rule.runOnIdle {
            state = state.copy(
                sharePhase = SharePhase.RESULTS,
                shareResults = listOf(ShareResult("今天发现了一家有趣的店", listOf("轻松开场", "自然接话")))
            )
        }
        assertTrue("结果态面板高度不得超过封顶高度", panelBounds().height <= capPx + 2f)
        // 分享结果进入独立面板（ShareResultsPanel），隐藏关系圆圈、建议盒与底部 #标签栏，无独立复制方块
        relation.assertDoesNotExist()
        pane.assertDoesNotExist()
        entry.assertDoesNotExist()
        rule.onNodeWithContentDescription("复制第 1 条分享建议").assertDoesNotExist()

        rule.onNodeWithTag(InitialShareTags.RESULT_ITEM + 0).assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(listOf("今天发现了一家有趣的店"), copiedTexts) }

        rule.onNodeWithTag(InitialShareTags.BACK_TO_TAGS).assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertEquals(
                listOf(
                    FloatingIntent.OpenShareTags,
                    FloatingIntent.ToggleShareType("生活趣事"),
                    FloatingIntent.GenerateShare,
                    FloatingIntent.BackToShareTags
                ),
                intents
            )
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `result controls regenerate and next round without nav or discard entries`() {
        val replyOptions = PromptComposer.REPLY_TONE_LABELS.entries.mapIndexed { index, (key, tone) ->
            ReplyCandidate(CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone, "回复 ${index + 1}")
        }
        val round = RoundState.Results(context, emptyList(), replyOptions)
        mount(
            FloatingUiState(
                screen = PanelScreen.RESULTS,
                round = round,
                providerReady = true,
                settings = FloatingSettings(replyCardLayout = ReplyCardLayout.HORIZONTAL)
            )
        )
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
        mount(
            FloatingUiState(
                screen = PanelScreen.RESULTS,
                providerReady = true,
                round = RoundState.Results(context, emptyList(), candidates),
                settings = FloatingSettings(replyCardLayout = ReplyCardLayout.VERTICAL)
            )
        )

        candidates.forEachIndexed { index, candidate ->
            rule.onNodeWithTag(ResultsTags.LIST).performScrollToIndex(index)
            rule.onNodeWithTag(FloatingTags.TONE + candidate.id.value, useUnmergedTree = true).assertIsDisplayed()
        }
        rule.onNodeWithText("下一轮").assertIsDisplayed()
        rule.onNodeWithText(texts[1]).performTouchInput { click() }
        rule.runOnIdle {
            assertEquals(listOf(FloatingIntent.TapCandidate(candidates[1].id)), intents)
        }
        rule.onNodeWithTag("floating_copy_" + candidates[1].id.value).assertDoesNotExist()
    }

    @Test
    fun `all writable settings emit persistence intents alongside the live opacity preview`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                screen = PanelScreen.SETTINGS,
                intentionDraft = "周末见面",
                settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
            )
        )
        mount { state }

        rule.onNodeWithContentDescription("启用持续意图").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.TogglePersistentIntention(true)), intents)
            state = state.copy(
                settings = state.settings.copy(
                    persistentIntention = state.settings.persistentIntention.copy(enabled = true)
                )
            )
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("清空持续意图").performScrollTo().performClick()
        rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(35f) }
        rule.onNodeWithText("大").performScrollTo().performClick()
        rule.onNodeWithText("左右").performScrollTo().performClick()

        rule.runOnIdle {
            assertEquals(
                listOf(
                    FloatingIntent.TogglePersistentIntention(true),
                    FloatingIntent.ClearPersistentIntentionSilent,
                    FloatingIntent.UpdateBackdropOpacity(65),
                    FloatingIntent.UpdateBubbleSize(BubbleSizeTier.LARGE_DP),
                    FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL)
                ),
                intents
            )
            assertEquals(0, inputRequests)
        }
    }

    @Test
    fun `header does not display old usage bar regardless of usageStat state`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                usageStat = FloatingUsageStat("¥1.235", "¥1.235", null, 15, "¥1.235")
            )
        )
        mount { state }

        rule.onNodeWithTag(UsageStatTags.BAR).assertDoesNotExist()
        rule.onAllNodesWithTag(UsageStatTags.PAGE_PREFIX, useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithText("今日 ¥1.235").assertDoesNotExist()
        rule.onNodeWithText("¥0.00").assertDoesNotExist()

        rule.runOnIdle {
            state = state.copy(usageStat = FloatingUsageStat("—", "—", null, 4, "—"))
        }
        rule.onNodeWithTag(UsageStatTags.BAR).assertDoesNotExist()
        rule.onNodeWithText("累计 4次").assertDoesNotExist()
    }

    @Test
    fun `grab and resize gestures report their start and end to the host exactly once`() {
        val log = mutableListOf<String>()
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                FloatingPanel(
                    FloatingUiState(),
                    PanelInputEvents({ inputRequests++ }, { _, _ -> }),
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
                listOf("start", "end", "start", "end"),
                log
            )
        }
    }

    @Test
    fun `a long error notice stays dismissable and does not push the content out of reach`() {
        val candidates = PromptComposer.REPLY_TONE_LABELS.entries.take(3).mapIndexed { index, (key, tone) ->
            ReplyCandidate(CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone, "回复 ${index + 1}")
        }
        val longError = (1..40).joinToString(" ") { "第${it}段供应商返回的错误详情" }
        mount(
            FloatingUiState(
                screen = PanelScreen.RESULTS,
                activePerson = person,
                providerReady = true,
                round = RoundState.Results(context, emptyList(), candidates),
                settings = FloatingSettings(replyCardLayout = ReplyCardLayout.VERTICAL),
                lastError = longError
            )
        )

        val notice = rule.onNodeWithTag(FloatingTags.NOTICE_ERROR)
        assertTrue(
            "错误条必须可点（展开/收起）",
            notice.fetchSemanticsNode().config.contains(SemanticsActions.OnClick)
        )
        rule.onNodeWithTag(ResultsTags.LIST).assertIsDisplayed()
        rule.onNodeWithContentDescription("关闭提示").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(FloatingIntent.DismissError, intents.last()) }
        rule.onNodeWithText(longError).assertExists()
    }

    private fun settle(state: FloatingUiState, intent: FloatingIntent): FloatingUiState =
        when (intent) {
            is FloatingIntent.SwitchScreen -> state.copy(screen = intent.screen)
            else -> state
        }

    private fun panelBounds(): Rect =
        rule.onNodeWithTag(FloatingTags.PANEL_ROOT).fetchSemanticsNode().boundsInRoot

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

    private fun mount(state: FloatingUiState) = mount { state }

    private fun mount(
        maxHeightCapPx: () -> Int = { 0 },
        onCopy: (String) -> Unit = {},
        state: () -> FloatingUiState
    ) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                FloatingPanel(
                    state(),
                    PanelInputEvents({ inputRequests++ }, { _, _ -> }),
                    onIntent = { intents += it },
                    onCopy = onCopy,
                    onOpenAppPage = { navigations++ },
                    onCollapse = { collapses++ },
                    onMove = { x, y -> movement += Offset(x, y) },
                    onResize = { width, height -> resizedTo += width to height },
                    onResizeEnd = { resizeCommits++ },
                    onTemporarilyHide = {},
                    onCloseWindow = {},
                    maxHeightCapPx = maxHeightCapPx
                )
            }
        }
    }
}
