package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.feature.floating.FloatingIntent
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 窗口几何（v1.4.2 同语义）：窗口是一块**固定矩形**，四屏共用；切屏、内容变多、来一条错误提示，
 * 都只改屏幕里面怎么排，不改窗口本身。以前窗口高跟着每屏内容量走，切屏即跳变——这一族就是那次的守门。
 *
 * 窗口矩形用 [W] × [H] 的盒子模拟（与生产里 `OverlayPanelWindow` 写进 `params.height` 的固定值同一角色）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class FloatingWindowSizeTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val context = RoundContext(RoundId("r1"), person.id)
    private val intents = mutableListOf<FloatingIntent>()
    private val resizes = mutableListOf<Pair<Int, Int>>()

    /** 四屏各自的典型状态；内容量刻意各不相同（INITIAL 最短、MESSAGES / RESULTS 带长列表）。 */
    private fun screens(): List<Pair<PanelScreen, FloatingUiState>> {
        val messages = (1..12).map {
            CapturedMessage("m$it", MessageRole.OTHER, "第 $it 条消息，足够把列表撑得比窗口还高")
        }
        val candidates = PromptComposer.REPLY_TONE_LABELS.entries.mapIndexed { index, (key, tone) ->
            ReplyCandidate(
                CandidateId("candidate-$index"), GenerationId("g1"), person.id, key, tone,
                "回复 ${index + 1}：这是一段足够长的候选正文，用来把结果页的内容撑高。"
            )
        }
        return listOf(
            PanelScreen.INITIAL to FloatingUiState(activePerson = person, providerReady = true),
            PanelScreen.MESSAGES to FloatingUiState(
                activePerson = person, screen = PanelScreen.MESSAGES, providerReady = true,
                round = RoundState.Editing(context, messages)
            ),
            PanelScreen.RESULTS to FloatingUiState(
                activePerson = person, screen = PanelScreen.RESULTS, providerReady = true,
                round = RoundState.Results(context, emptyList(), candidates)
            ),
            PanelScreen.SETTINGS to FloatingUiState(activePerson = person, screen = PanelScreen.SETTINGS)
        )
    }

    /**
     * 面板骨架那一块矩形：顶边取拖动带的上沿，底边取缩放手柄的下沿，左右取两者较宽者。
     *
     * 根上没有 testTag（[FloatingPanel] 的对外签名不能动），所以拿根 Column 首尾两个直接子节点当代理。
     * 它**不是**根本身——拖动带贴着根的顶边，手柄长在根的底部内边距里——两者差着一个常量。
     * 因此这只用来比「切屏前后一寸不动」，不拿来断言「等于窗口」；后者走缩放手柄上报的真实读数。
     */
    private fun skeletonBounds(): Rect {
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
            Box(Modifier.size(W, H)) {
                LoveBrainTheme {
                    FloatingPanel(
                        state(), PanelInputEvents({ }, { _, _ -> }),
                        onIntent = { intents += it },
                        onCopy = {},
                        onOpenAppPage = {},
                        onCollapse = {},
                        onMove = { _, _ -> },
                        onResize = { width, height -> resizes += width to height },
                        onResizeEnd = {},
                        onTemporarilyHide = {},
                        onCloseWindow = {}
                    )
                }
            }
        }
    }

    @Test
    fun `every screen keeps the panel skeleton in the same place`() {
        var state by mutableStateOf(FloatingUiState())
        mount { state }
        rule.waitForIdle()

        // 四屏在同一组合里逐个走一遍，每屏落定后骨架都必须与初始屏严格重合
        val initial = skeletonBounds()
        assertEquals("骨架贴着窗口顶边", 0f, initial.top, 0.5f)
        screens().forEach { (screen, next) ->
            rule.runOnIdle { state = next }
            assertEquals("$screen 屏：面板骨架四边与初始屏完全一致", initial, skeletonBounds())
        }
        rule.runOnIdle { state = FloatingUiState() }
        assertEquals("切回初始屏：回到同一块矩形", initial, skeletonBounds())
    }

    @Test
    fun `the panel reports the fixed window size as its own when resizing`() {
        var state by mutableStateOf(FloatingUiState(activePerson = person, providerReady = true))
        mount { state }
        rule.waitForIdle()
        val windowPx = with(rule.density) { IntSize(W.toPx().toInt(), H.toPx().toInt()) }

        // 纵向拖动缩放手柄：竖向起点就是 heightLimit，即父容器给的窗口高（固定高之后不再随内容变）
        val distance = with(rule.density) { 40.dp.toPx() }
        rule.onNodeWithTag(FloatingTags.RESIZE).performTouchInput {
            swipe(center, center + Offset(0f, distance), durationMillis = 300)
        }
        rule.waitForIdle()
        assertTrue("拖动过程中必须持续上报尺寸", resizes.isNotEmpty())
        val (reportedWidth, reportedHeight) = resizes.last()
        assertEquals("横向起点 = 面板根宽 = 窗口宽", windowPx.width.toFloat(), reportedWidth.toFloat(), 1.5f)
        assertTrue("竖向在窗口高之上：reported=$reportedHeight window=${windowPx.height}", reportedHeight > windowPx.height)
        assertTrue("且不超过手指位移：reported=$reportedHeight window=${windowPx.height}",
            reportedHeight <= windowPx.height + distance)

        // 换一屏内容量差别最大的（消息列表）再拖一次：起点读数与初始屏完全相同
        val messages = screens().first { it.first == PanelScreen.MESSAGES }.second
        rule.runOnIdle { state = messages }
        resizes.clear()
        rule.onNodeWithTag(FloatingTags.RESIZE).performTouchInput {
            swipe(center, center + Offset(0f, distance), durationMillis = 300)
        }
        rule.waitForIdle()
        assertEquals("消息屏的竖向起点与初始屏相同", reportedHeight, resizes.last().second)
    }

    @Test
    fun `a long error notice and a confirm bar never resize the window`() {
        val results = screens().first { it.first == PanelScreen.RESULTS }.second
        var state by mutableStateOf(results)
        mount { state }
        rule.waitForIdle()
        val before = skeletonBounds()

        // 错误条不在滚动区里：以前它一长就把窗口顶高；现在它只在自己的行数上限内占位，骨架不动
        rule.runOnIdle {
            state = results.copy(
                lastError = (1..40).joinToString(" ") { "第${it}段供应商返回的错误详情" },
                confirmDiscardRoundId = context.roundId
            )
        }
        rule.waitForIdle()
        assertEquals("错误条 + 确认条出现后面板骨架四边一寸不动", before, skeletonBounds())
        rule.onNodeWithTag(ResultsTags.CONFIRM_DISCARD).assertIsDisplayed()
        rule.onNodeWithContentDescription("关闭提示").assertIsDisplayed().performClick()
        assertEquals(FloatingIntent.DismissError, intents.last())
    }

    @Test
    fun `the resize handle starts from the height it is given`() {
        val resizedTo = mutableListOf<Pair<Int, Int>>()
        val windowPx = with(rule.density) { H.toPx().toInt() }
        rule.setContent {
            Box(Modifier.size(W, H)) {
                LoveBrainTheme {
                    PanelResizeHandle(
                        panelSize = IntSize(300, windowPx),
                        heightLimit = windowPx,
                        onResize = { width, height -> resizedTo += width to height },
                        onResizeEnd = {}
                    )
                }
            }
        }
        val distance = with(rule.density) { 40.dp.toPx() }
        rule.onNodeWithTag(FloatingTags.RESIZE).performTouchInput {
            swipe(center, center + Offset(0f, distance), durationMillis = 300)
        }
        rule.waitForIdle()
        assertTrue(resizedTo.isNotEmpty())
        val reported = resizedTo.last().second
        assertTrue("必须在给定高度之上：reported=$reported limit=$windowPx", reported > windowPx)
        assertTrue("不得超过手指位移：reported=$reported limit=$windowPx", reported <= windowPx + distance)
    }

    private companion object {
        /** 与生产默认窗口同尺寸（`AppConfig.PANEL_DEFAULT_W/H`）。 */
        val W = 300.dp
        val H = 420.dp
    }
}
