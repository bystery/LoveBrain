package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GenerationId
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

/**
 * 悬浮面板是在别的 App 上方单手快速操作：关键操作的触控目标不得小于 [PanelTouch.MIN]。
 *
 * 只量 bounds 不够——热区得真的能点。每颗按钮除了断言尺寸，还在「离顶边 2dp」处点一下：
 * 可视小块被热区垂直居中包住，这个落点落在可视块之外的热区里。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class PanelTouchTargetTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val context = RoundContext(RoundId("r1"), person.id)
    private val intents = mutableListOf<FloatingIntent>()
    private var collapses = 0

    private val min: Dp = PanelTouch.MIN

    private fun candidates(n: Int): List<ReplyCandidate> = (0 until n).map { i ->
        ReplyCandidate(CandidateId("c$i"), GenerationId("g1"), person.id, "k$i", "语气", "回复 ${i + 1}")
    }

    private fun results(layout: ReplyCardLayout, n: Int = 2) = FloatingUiState(
        screen = PanelScreen.RESULTS,
        activePerson = person,
        round = RoundState.Results(context, emptyList(), candidates(n)),
        providerReady = true,
        settings = FloatingSettings(replyCardLayout = layout)
    )

    private fun mount(state: () -> FloatingUiState) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme {
                    FloatingPanel(
                        state(), PanelInputEvents({}, { _, _ -> }),
                        onIntent = { intents += it }, onCopy = {}, onOpenAppPage = {},
                        onCollapse = { collapses++ },
                        onMove = { _, _ -> }, onResize = { _, _ -> }, onResizeEnd = {},
                        onTemporarilyHide = {}, onCloseWindow = {}
                    )
                }
            }
        }
    }

    @Test
    fun `the layout toggle and bubble size pills reach the touch floor`() {
        mount { results(ReplyCardLayout.VERTICAL) }
        rule.onNodeWithText("上下").assertHeightIsAtLeast(min)
        rule.onNodeWithText("左右").assertHeightIsAtLeast(min)
        // 紧挨着的两颗热区各自独立，不互相重叠
        val vertical = rule.onNodeWithText("上下").fetchSemanticsNode().boundsInRoot
        val horizontal = rule.onNodeWithText("左右").fetchSemanticsNode().boundsInRoot
        assertTrue("两颗热区不得重叠", vertical.right <= horizontal.left + 0.5f)

        // 点未选中的那一颗才会派发（点已选中的是空操作）
        tapNearTopEdge(rule.onNodeWithText("左右"))
        rule.runOnIdle { assertEquals(FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL), intents.last()) }
    }

    @Test
    fun `bubble size pills on the settings screen reach the touch floor`() {
        mount { FloatingUiState(activePerson = person, screen = PanelScreen.SETTINGS) }
        listOf("小", "标准", "大").forEach { label ->
            rule.onNodeWithText(label).performScrollTo().assertHeightIsAtLeast(min)
        }
        val small = rule.onNodeWithText("小").fetchSemanticsNode().boundsInRoot
        val standard = rule.onNodeWithText("标准").fetchSemanticsNode().boundsInRoot
        assertTrue("三颗热区不得重叠", small.right <= standard.left + 0.5f)
    }

    @Test
    fun `topic pills on the initial screen reach the touch floor`() {
        mount { FloatingUiState(activePerson = person, providerReady = true) }
        rule.onNodeWithText("有事分享").assertHeightIsAtLeast(min)
        rule.onNodeWithText("#今天的状态").assertHeightIsAtLeast(min)
        tapNearTopEdge(rule.onNodeWithText("有事分享"))
        rule.runOnIdle { assertEquals(FloatingIntent.OpenShareTags, intents.last()) }
    }

    @Test
    fun `the grab bar and resize handle reach the touch floor in every dimension`() {
        mount { FloatingUiState(activePerson = person) }

        // 拖动条：整条都是热区，高度不再是 18dp
        rule.onNodeWithTag(FloatingTags.GRAB).assertHeightIsAtLeast(min)
        // 缩放手柄：热区 40dp 见方，画出来的斜线仍在右下角
        rule.onNodeWithTag(FloatingTags.RESIZE).assertHeightIsAtLeast(min).assertWidthIsAtLeast(min)
    }

    /** 在节点水平居中、离顶边 2dp 处点一下 */
    private fun tapNearTopEdge(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
        node.performTouchInput { click(Offset(center.x, 2.dp.toPx())) }
    }

    @Test
    fun `back to messages and discard reach the touch floor and their padding ring is tappable`() {
        mount { results(ReplyCardLayout.VERTICAL) }

        rule.onNodeWithTag(ResultsTags.BACK_TO_MESSAGES).assertHeightIsAtLeast(min)
        rule.onNodeWithTag(ResultsTags.DISCARD).assertHeightIsAtLeast(min)

        tapNearTopEdge(rule.onNodeWithTag(ResultsTags.BACK_TO_MESSAGES))
        rule.runOnIdle { assertEquals(listOf<FloatingIntent>(FloatingIntent.BackToMessages), intents) }

        tapNearTopEdge(rule.onNodeWithTag(ResultsTags.DISCARD))
        rule.runOnIdle { assertEquals(FloatingIntent.DiscardRound, intents.last()) }
    }

    @Test
    fun `horizontal pager arrows reach the touch floor in both dimensions`() {
        mount { results(ReplyCardLayout.HORIZONTAL, n = 3) }

        rule.onNodeWithContentDescription("上一条候选").assertHeightIsAtLeast(min).assertWidthIsAtLeast(min)
        rule.onNodeWithContentDescription("下一条候选").assertHeightIsAtLeast(min).assertWidthIsAtLeast(min)

        // 「下一条」的热区左上角：离左边、上边各 2dp，可视的 25dp 方块之外
        rule.onNodeWithContentDescription("下一条候选").performTouchInput {
            click(Offset(2.dp.toPx(), 2.dp.toPx()))
        }
        rule.waitForIdle()
        rule.onNodeWithText("2 / 3").assertExists()
    }

    @Test
    fun `settings save and clear intention reach the touch floor and the ring is tappable`() {
        mount {
            FloatingUiState(
                activePerson = person,
                screen = PanelScreen.SETTINGS,
                intentionDraft = "周末见面",
                settings = FloatingSettings(persistentIntention = PersistentIntention("旧意图", false))
            )
        }

        rule.onNodeWithText("清空意图").performScrollTo().assertHeightIsAtLeast(min)
        rule.onNodeWithText("保存").performScrollTo().assertHeightIsAtLeast(min)

        tapNearTopEdge(rule.onNodeWithText("保存"))
        rule.runOnIdle { assertEquals(FloatingIntent.SavePersistentIntention, intents.last()) }
    }

    @Test
    fun `header icon buttons reach the touch floor and still fire from the ring`() {
        mount {
            FloatingUiState(
                activePerson = person,
                screen = PanelScreen.MESSAGES,
                round = RoundState.Editing(context, emptyList())
            )
        }

        val collapse = rule.onNodeWithContentDescription("收起悬浮窗")
        collapse.assertHeightIsAtLeast(min).assertWidthIsAtLeast(min)
        rule.onNodeWithContentDescription("添加消息").assertHeightIsAtLeast(min).assertWidthIsAtLeast(min)

        // 离左边、上边各 2dp：可视的 30dp 方块之外
        rule.onNodeWithContentDescription("收起悬浮窗").performTouchInput {
            click(Offset(2.dp.toPx(), 2.dp.toPx()))
        }
        rule.runOnIdle { assertEquals("热区左上角那一圈也要能收起面板", 1, collapses) }
    }
}
