package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.prompt.PromptComposer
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
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 结果屏单测：覆盖单容器纵向列表、去复制方块整行点击、15 种标签分层配色、
 * 自适应高度与贴底 4:6 操作栏、isStale 提示、未选中默认可用「下一轮」、流式态与横向模式。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class FloatingResultsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val context = RoundContext(RoundId("r1"), person.id)
    private val intents = mutableListOf<FloatingIntent>()

    private fun candidates(n: Int): List<ReplyCandidate> {
        val entries = PromptComposer.REPLY_TONE_LABELS.entries.toList()
        return (0 until n).map { i ->
            val (key, tone) = entries[i % entries.size]
            ReplyCandidate(
                CandidateId("c$i"), GenerationId("g1"), person.id,
                key, tone, "回复 ${i + 1}"
            )
        }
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

    private fun mount(
        state: FloatingUiState,
        resizeHandle: (@androidx.compose.runtime.Composable () -> Unit)? = null
    ) = mount({ state }, resizeHandle)

    private fun mount(
        state: () -> FloatingUiState,
        resizeHandle: (@androidx.compose.runtime.Composable () -> Unit)? = null
    ) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme {
                    FloatingResultsScreen(
                        state = state(),
                        onIntent = { intents += it },
                        onOpenAppPage = {},
                        resizeHandle = resizeHandle
                    )
                }
            }
        }
    }

    @Test
    fun `vertical default renders single container for all fifteen candidates without copy boxes`() {
        val items = candidates(15)
        mount(results(items, layout = ReplyCardLayout.VERTICAL))

        rule.onNodeWithTag(ResultsTags.LIST_CONTAINER).assertIsDisplayed()
        val list = rule.onNodeWithTag(ResultsTags.LIST)
        items.forEachIndexed { index, candidate ->
            list.performScrollToIndex(index)
            rule.onNodeWithTag(ResultsTags.CARD + candidate.id.value, useUnmergedTree = true).assertIsDisplayed()
            rule.onNodeWithTag(FloatingTags.TONE + candidate.id.value, useUnmergedTree = true).assertIsDisplayed()
            rule.onNodeWithTag("floating_copy_" + candidate.id.value).assertDoesNotExist()
            rule.onNodeWithTag("floating_copy_box_" + candidate.id.value).assertDoesNotExist()
        }
        rule.onNodeWithContentDescription("复制回复").assertDoesNotExist()
        assertTrue(intents.isEmpty())
    }

    @Test
    fun `vertical list wraps short content adaptively and anchors action bar at bottom with inline resize handle`() {
        val handleTag = "test_results_resize_handle"
        val items = candidates(15)
        var state by mutableStateOf(results(candidates(1)))
        mount(
            state = { state },
            resizeHandle = { Box(Modifier.size(width = 28.dp, height = 20.dp).testTag(handleTag)) }
        )

        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val container = rule.onNodeWithTag(ResultsTags.LIST_CONTAINER).fetchSemanticsNode().boundsInRoot
        val regen = rule.onNodeWithTag(ResultsTags.REGENERATE).fetchSemanticsNode().boundsInRoot
        val next = rule.onNodeWithTag(ResultsTags.NEXT_ROUND).fetchSemanticsNode().boundsInRoot
        val handle = rule.onNodeWithTag(handleTag).fetchSemanticsNode().boundsInRoot

        // 自适应高度：1 条短回复不应拉出大片空白
        assertTrue(
            "单条候选应按内容自适应高度，不应铺满 420dp：container=$container",
            with(rule.density) { container.height < 120.dp.toPx() }
        )
        // 4:6 权重比例
        assertEquals(1.5f, next.width / regen.width, 0.05f)
        // resizeHandle 同行收纳在「下一轮」右侧，不另起一行
        assertTrue("resizeHandle 应位于下一轮右侧", handle.left >= next.right - 0.5f)
        assertTrue("resizeHandle 与操作栏同行居中", handle.top >= next.top - 1f && handle.bottom <= next.bottom + 1f)
        // 短内容时操作栏紧贴列表收口，不落到固定测试画布底边
        assertTrue(
            "短内容时操作栏应紧贴列表底部：container=$container next=$next",
            next.top >= container.bottom - 0.5f &&
                next.top - container.bottom <= with(rule.density) { 8.dp.toPx() }
        )
        assertTrue(
            "短内容时不应在操作栏下方留下 420dp 画布空白：next=$next root=$root",
            next.bottom < root.bottom * 0.5f
        )

        // 内容超出窗口上限后，列表占满剩余空间并内部滚动，操作栏重新贴住窗口底边
        rule.runOnIdle { state = results(items) }
        val tallContainer = rule.onNodeWithTag(ResultsTags.LIST_CONTAINER).fetchSemanticsNode().boundsInRoot
        val tallNext = rule.onNodeWithTag(ResultsTags.NEXT_ROUND).fetchSemanticsNode().boundsInRoot
        assertTrue("长内容应撑满列表视口：tallContainer=$tallContainer", tallContainer.height > container.height)
        assertTrue(
            "操作栏应贴近窗口底部：next=$tallNext root=$root",
            root.bottom - tallNext.bottom < with(rule.density) { 40.dp.toPx() }
        )
    }

    @Test
    fun `tapping row dispatches TapCandidate, selected row shows bar and check, next round works without selection`() {
        val items = candidates(3)
        var state by mutableStateOf(results(items))
        mount({ state })

        val next = rule.onNodeWithTag(ResultsTags.NEXT_ROUND)
        // 未手动选中任何条目时「下一轮」保持可用（默认记入第 1 条）
        next.assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.NextRound), intents)
            intents.clear()
        }

        // 点击整行派发 TapCandidate
        rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.TapCandidate(items[0].id)), intents)
            intents.clear()
        }

        // 选中后显示高亮竖条与行尾小勾，未选中行不显示
        rule.runOnIdle { state = results(items, selectedId = items[0].id) }
        rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true).assertIsSelected()
        rule.onNodeWithTag(ResultsTags.CARD + items[1].id.value, useUnmergedTree = true).assertIsNotSelected()
        rule.onNodeWithTag(ResultsTags.SELECTED_BAR + items[0].id.value, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.SELECTED_CHECK + items[0].id.value, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.SELECTED_BAR + items[1].id.value, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.SELECTED_CHECK + items[1].id.value, useUnmergedTree = true).assertDoesNotExist()

        // 再次点击已选中行同样派发 TapCandidate（由 VM 取消选中、不重复复制）
        rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.TapCandidate(items[0].id)), intents)
            intents.clear()
        }

        // 提交中禁用「下一轮」
        rule.runOnIdle { state = results(items, selectedId = items[0].id, committingRound = true) }
        next.assertIsNotEnabled()
    }

    @Test
    fun `single-row layout places tone tag on the left and gives full remaining width to body text`() {
        val body = "今天辛苦啦，回家路上顺手买点喜欢吃的犒劳一下自己吧。"
        val item = ReplyCandidate(CandidateId("c0"), GenerationId("g1"), person.id, "recommended", "推荐", body)
        mount(results(listOf(item)))

        val row = rule.onNodeWithTag(ResultsTags.CARD + item.id.value, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val tag = rule.onNodeWithTag(FloatingTags.TONE + item.id.value, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val text = rule.onNodeWithText(body, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        assertTrue("标签应位于行左侧", tag.left >= row.left && tag.right <= text.left + 1f)
        assertTrue("正文应占满标签右侧剩余宽度", text.right <= row.right && text.width > row.width * 0.6f)
        with(rule.density) {
            assertEquals("标签与单行正文纵向居中对齐", row.center.y, tag.center.y, 2f)
        }
        rule.onNodeWithTag("floating_copy_" + item.id.value).assertDoesNotExist()
    }

    @Test
    fun `stale results keep cards visible, show warm hint, and disable next round even without selection`() {
        val items = candidates(3)
        mount(results(items, selectedId = null, stale = true))

        rule.onNodeWithTag(ResultsTags.LIST).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.STALE_HINT).assertIsDisplayed()
        rule.onNodeWithText("消息已更新，请重生成").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.NEXT_ROUND).assertIsNotEnabled()
        rule.onNodeWithTag(ResultsTags.REGENERATE).assertIsEnabled()
    }

    @Test
    fun `horizontal layout removes copy box, supports whole-card TapCandidate, and renders layered tags`() {
        val items = candidates(3)
        mount(results(items, selectedId = items[0].id, layout = ReplyCardLayout.HORIZONTAL))

        val card = rule.onNodeWithTag(ResultsTags.CARD + items[0].id.value, useUnmergedTree = true)
        card.assertIsDisplayed().assertWidthIsEqualTo(158.dp).assertIsSelected().performClick()
        assertTrue(
            "横向卡高度应保持紧凑自适应",
            card.fetchSemanticsNode().boundsInRoot.height < with(rule.density) { 150.dp.toPx() }
        )
        rule.onNodeWithTag("floating_copy_" + items[0].id.value).assertDoesNotExist()
        rule.onNodeWithTag(FloatingTags.TONE + items[0].id.value, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.SELECTED_BAR + items[0].id.value, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.SELECTED_CHECK + items[0].id.value, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.PAGE_INDICATOR).assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.TapCandidate(items[0].id)), intents)
        }
    }

    @Test
    fun `tag color tiering covers all fifteen styles across five themes plus unknown fallback`() {
        val allThemes = listOf(
            ThemeId.ROSE,
            ThemeId.CHAMPAGNE,
            ThemeId.LILAC,
            ThemeId.BLUE,
            ThemeId.GREEN
        )

        // 15 种正式风格全量核对
        assertEquals(15, PromptComposer.REPLY_TONE_LABELS.size)

        val rosePalette = LoveBrainDesignTokens.palette(ThemeId.ROSE)
        val expectedByKey = mapOf(
            "recommended" to ReplyTagColors(rosePalette.action, Color.White),
            "escalation.flirt" to ReplyTagColors(Color(0xFFF8E7EA), Color(0xFF9C4658)),
            "escalation.invite" to ReplyTagColors(Color(0xFFF8E7EA), Color(0xFF9C4658)),
            "tones.bad_boy" to ReplyTagColors(Color(0xFFF7EFE1), Color(0xFF8C5D23)),
            "tones.playful" to ReplyTagColors(Color(0xFFF7EFE1), Color(0xFF8C5D23)),
            "directions.expand" to ReplyTagColors(Color(0xFFF7EFE1), Color(0xFF8C5D23)),
            "directions.pivot" to ReplyTagColors(Color(0xFFF7EFE1), Color(0xFF8C5D23)),
            "tones.warm" to ReplyTagColors(Color(0xFFE8F1E7), Color(0xFF3F6D45)),
            "social_moves.share_self" to ReplyTagColors(Color(0xFFE8F1E7), Color(0xFF3F6D45)),
            "directions.express" to ReplyTagColors(Color(0xFFE8F1E7), Color(0xFF3F6D45)),
            "directions.follow" to ReplyTagColors(Color(0xFFE8F1E7), Color(0xFF3F6D45)),
            "tones.calm" to ReplyTagColors(Color(0xFFE9EFF5), Color(0xFF425C73)),
            "social_moves.courtesy" to ReplyTagColors(Color(0xFFE9EFF5), Color(0xFF425C73)),
            "escalation.boundary" to ReplyTagColors(Color(0xFFE9EFF5), Color(0xFF425C73)),
            "escalation.pull_back" to ReplyTagColors(Color(0xFFE9EFF5), Color(0xFF425C73))
        )

        PromptComposer.REPLY_TONE_LABELS.forEach { (key, tone) ->
            val expected = expectedByKey[key] ?: error("测试表缺少风格键：$key")
            assertEquals("按 key 匹配失败：$key", expected, replyTagColors(key, tone, rosePalette))
            assertEquals("按 tone 匹配失败：$tone", expected, replyTagColors(null, tone, rosePalette))
        }

        // 全部 5 套主 App 主题下「推荐」使用各自主题强调色 + 纯白字，未知标签回退 soft/accentDeep
        allThemes.forEach { themeId ->
            val palette = LoveBrainDesignTokens.palette(themeId)
            assertEquals(
                "主题 $themeId 推荐标签配色",
                ReplyTagColors(palette.action, Color.White),
                replyTagColors("recommended", "推荐", palette)
            )
            assertEquals(
                "主题 $themeId 未知标签回退配色",
                ReplyTagColors(palette.soft, palette.accentDeep),
                replyTagColors("custom.unknown", "自定义", palette)
            )
        }
    }

    @Test
    fun `regenerate and stop generation work with live incremental progress`() {
        val items = candidates(3)
        var state by mutableStateOf(results(items))
        mount({ state })

        rule.onNodeWithTag(ResultsTags.REGENERATE).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.RegenerateReply), intents)
        }

        val streaming = candidates(2)
        rule.runOnIdle { state = results(items, generating = true, streaming = streaming) }
        rule.onNodeWithTag(ResultsTags.PROGRESS).assertIsDisplayed()
        rule.onNodeWithText("已收到 2 / 15 条").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.NEXT_ROUND).assertIsNotEnabled()
        rule.onNodeWithTag(ResultsTags.STOP).performClick()
        rule.runOnIdle {
            assertTrue(FloatingIntent.StopGeneration in intents)
            assertFalse(FloatingIntent.NextRound in intents)
        }
    }

    @Test
    fun `empty state guides switching to top messages tab without feedback or back buttons`() {
        var state by mutableStateOf(
            FloatingUiState(screen = PanelScreen.RESULTS, providerReady = true, activePerson = person)
        )
        mount({ state })
        rule.onNodeWithText("暂无候选回复，可切到顶部「消息」添加对话").assertIsDisplayed()
        rule.onNodeWithText("返回消息").assertDoesNotExist()
        rule.onNodeWithText("放弃本轮").assertDoesNotExist()
        rule.onNodeWithText("喜欢").assertDoesNotExist()
        rule.onNodeWithText("不喜欢").assertDoesNotExist()
        rule.onNodeWithText("改写", substring = true).assertDoesNotExist()

        // RoundState.Results 空列表态同样展示统一空态提示
        rule.runOnIdle { state = results(emptyList(), layout = ReplyCardLayout.VERTICAL) }
        rule.onNodeWithText("暂无候选回复，可切到顶部「消息」添加对话").assertIsDisplayed()
    }

    // ═══════════ 流式态（思考中 / 逐字吐字 / 原位闭合） ═══════════

    @Test
    fun `thinking state shows compact hint without copy placeholder until first token arrives`() {
        mount(results(emptyList(), generating = true, layout = ReplyCardLayout.VERTICAL))

        rule.onNodeWithTag(ResultsTags.THINKING).assertIsDisplayed()
        rule.onNodeWithText("军师正在思考回复…").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.STREAMING + "tones.warm").assertDoesNotExist()
        rule.onNodeWithText("暂无候选回复，可切到顶部「消息」添加对话").assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.STOP).assertIsDisplayed()
    }

    @Test
    fun `streaming card renders layered tone tag without click or copy box and types text out`() {
        val state = results(emptyList(), generating = true).copy(
            streamingCandidate = StreamingCandidate("tones.warm", "走心", "周末吃寿喜烧？")
        )
        mount(state)

        val card = rule.onNodeWithTag(ResultsTags.STREAMING + "tones.warm", useUnmergedTree = true)
        card.assertIsDisplayed()
        assertFalse("流式卡不是候选，不可点", card.fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        rule.onNodeWithText("走心").assertIsDisplayed()
        rule.onNodeWithTag(ResultsTags.CARD + "tones.warm").assertDoesNotExist()
        rule.onNodeWithContentDescription("复制回复").assertDoesNotExist()

        rule.onNodeWithText("周末吃寿喜烧？").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(2_000)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("周末吃寿喜烧？").assertIsDisplayed()
    }

    @Test
    fun `thinking card is replaced in place by streaming card and gives way to real card when closed`() {
        var state by mutableStateOf(results(emptyList(), generating = true))
        mount({ state })

        rule.onNodeWithTag(ResultsTags.THINKING).assertIsDisplayed()
        val thinkingTop = rule.onNodeWithTag(ResultsTags.THINKING).fetchSemanticsNode().boundsInRoot.top

        rule.runOnIdle { state = state.copy(streamingCandidate = StreamingCandidate("recommended", "推荐", "今")) }
        rule.onNodeWithTag(ResultsTags.THINKING).assertDoesNotExist()
        val streaming = rule.onNodeWithTag(ResultsTags.STREAMING + "recommended", useUnmergedTree = true)
        streaming.assertIsDisplayed()
        assertEquals(thinkingTop, streaming.fetchSemanticsNode().boundsInRoot.top, 1f)

        val closed = ReplyCandidate(CandidateId("c0"), GenerationId("g1"), person.id, "recommended", "推荐", "今天下班有点累")
        rule.runOnIdle { state = results(listOf(closed), generating = true) }
        rule.onNodeWithTag(ResultsTags.STREAMING + "recommended", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag(ResultsTags.CARD + "c0", useUnmergedTree = true).assertIsDisplayed()
    }
}
