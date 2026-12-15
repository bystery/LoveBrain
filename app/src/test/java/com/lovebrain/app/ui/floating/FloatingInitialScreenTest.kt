package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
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
class FloatingInitialScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val intents = mutableListOf<FloatingIntent>()
    private val copiedTexts = mutableListOf<String>()
    private var openAppClicks = 0

    private val sampleResults = listOf(
        ShareResult(
            text = "刚路过那家你提过的甜品店，居然出了桂花味的新品，看着还挺诱人的。",
            path = listOf("轻松开场", "顺势问口味", "自然约下次")
        ),
        ShareResult(
            text = "今天下班偶遇一只超亲人的橘猫，蹲在路边碰瓷了我五分钟。",
            path = listOf("分享日常", "聊宠物话题")
        )
    )

    private fun mount(state: () -> FloatingUiState) {
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme {
                    FloatingInitialScreen(
                        state = state(),
                        inputEvents = PanelInputEvents({}, { _, _ -> }),
                        onIntent = { intents += it },
                        onCopy = { copiedTexts += it },
                        onOpenAppPage = { openAppClicks++ },
                        resizeHandle = {
                            Box(Modifier.size(20.dp, 20.dp).testTag(TEST_RESIZE_HANDLE))
                        }
                    )
                }
            }
        }
    }

    @Test
    fun `panel 1 switches right action icon semantics between idle topics and share tags`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.IDLE
            )
        )
        mount { state }

        // #话题 态：输入框提示聊天消息，右侧按钮是「添加消息」（LbIcons.FloatingPlus）
        rule.onNodeWithContentDescription("粘贴或输入聊天消息…").assertIsDisplayed()
        rule.onNodeWithContentDescription("添加消息").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("生成分享建议").assertDoesNotExist()
        rule.onNodeWithContentDescription("停止生成").assertDoesNotExist()
        rule.onNodeWithContentDescription("当前阶段 ${person.phase.wireValue}").assertIsDisplayed()
        rule.onNodeWithText("有事分享").assertIsDisplayed()
        rule.onNodeWithTag(TEST_RESIZE_HANDLE).assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.AddManualMessage()), intents)
        }

        // 切到 有事分享（TAGS）：输入框提示切换，右侧按钮变为「生成分享建议」（LbIcons.Send）
        intents.clear()
        rule.runOnIdle { state = state.copy(sharePhase = SharePhase.TAGS, shareMaterial = "刚看到一家新开的咖啡馆") }
        rule.onNodeWithContentDescription("输入想分享的事情…").assertIsDisplayed()
        rule.onNodeWithContentDescription("添加消息").assertDoesNotExist()
        rule.onNodeWithContentDescription("生成分享建议").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("停止生成").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.GenerateShare), intents)
        }

        // TAGS 态若正在生成：右侧按钮原地切换为「停止生成」（LbIcons.Stop）
        intents.clear()
        rule.runOnIdle { state = state.copy(generating = true) }
        rule.onNodeWithContentDescription("生成分享建议").assertDoesNotExist()
        rule.onNodeWithContentDescription("停止生成").assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.StopGeneration), intents)
        }
    }

    @Test
    fun `panel 1 shows provider missing in share tags when provider is not ready`() {
        mount {
            FloatingUiState(
                activePerson = person,
                providerReady = false,
                sharePhase = SharePhase.TAGS
            )
        }

        rule.onNodeWithText("尚未配置可用的模型供应商").assertIsDisplayed()
        rule.onNodeWithContentDescription("生成分享建议").assertIsNotEnabled()
        rule.onNodeWithTag(FloatingTags.PROVIDERS).performClick()
        rule.runOnIdle { assertEquals(1, openAppClicks) }
    }

    @Test
    fun `panel 1 wraps short content tightly without bottom blank gap`() {
        mount {
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.IDLE
            )
        }

        val rootBottom = with(rule.density) { 420.dp.toPx() }
        val resizeBottom = rule.onNodeWithTag(TEST_RESIZE_HANDLE).fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(
            "短内容时窗口应紧贴底部 #标签栏收口，不留大片空白：resizeBottom=$resizeBottom",
            resizeBottom < rootBottom * 0.65f
        )
    }

    @Test
    fun `panel 2 hides relation ring and tag bar with no standalone stop button or copy box`() {
        mount {
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.RESULTS,
                shareMaterial = "发现一家不错的店",
                shareResults = sampleResults
            )
        }

        // 隐藏左侧关系圆圈、建议盒与底部 #标签栏
        rule.onNodeWithContentDescription("当前阶段 ${person.phase.wireValue}").assertDoesNotExist()
        rule.onNodeWithTag(FloatingTags.ADVICE).assertDoesNotExist()
        rule.onNodeWithText("有事分享").assertDoesNotExist()
        rule.onNodeWithText("#今天的状态").assertDoesNotExist()

        // 彻底无底部独立「停止生成」大按钮，也无右侧复制方块
        rule.onNodeWithText("停止生成").assertDoesNotExist()
        rule.onNodeWithContentDescription("停止生成").assertDoesNotExist()
        rule.onNodeWithContentDescription("复制第 1 条分享建议").assertDoesNotExist()
        rule.onNodeWithContentDescription("复制第 2 条分享建议").assertDoesNotExist()

        // 顶部可编辑输入框保留，100% 宽度展示文案，底部按钮与 resizeHandle 同行就位
        rule.onNodeWithContentDescription("输入想分享的事情…").assertIsDisplayed()
        rule.onNodeWithText(sampleResults[0].text).assertIsDisplayed()
        rule.onAllNodesWithText("延展路径").assertCountEquals(sampleResults.size)
        rule.onNodeWithText("← 改条件").assertIsDisplayed()
        rule.onNodeWithText("换一批").assertIsDisplayed()
        rule.onNodeWithTag(TEST_RESIZE_HANDLE).assertIsDisplayed()
    }

    @Test
    fun `panel 2 swaps top right send button to stop in place while generating`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.RESULTS,
                shareMaterial = "晚霞真好看",
                generating = false,
                shareResults = sampleResults
            )
        )
        mount { state }

        val sendNode = rule.onNodeWithContentDescription("生成分享建议")
        sendNode.assertIsDisplayed().performClick()
        val sendBounds = sendNode.fetchSemanticsNode().boundsInRoot
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.GenerateShare), intents)
        }

        // 进入生成中：顶部输入框仍可编辑，右侧按钮原地变成停止图标，底部无「停止生成」文字按钮且「换一批」禁用
        intents.clear()
        rule.runOnIdle { state = state.copy(generating = true) }
        rule.onNodeWithText("停止生成").assertDoesNotExist()
        rule.onNodeWithContentDescription("生成分享建议").assertDoesNotExist()
        val stopNode = rule.onNodeWithContentDescription("停止生成")
        stopNode.assertIsDisplayed()
        assertEquals("停止图标应在原发送按钮位置原地切换", sendBounds, stopNode.fetchSemanticsNode().boundsInRoot)
        rule.onNodeWithText("换一批").assertIsNotEnabled()
        rule.onNodeWithText("← 改条件").assertIsEnabled()

        stopNode.performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.StopGeneration), intents)
        }

        // 顶部输入框可编辑并派发 UpdateShareMaterial
        intents.clear()
        rule.onNode(hasSetTextAction()).performTextReplacement("晚霞真好看，拍了一张")
        rule.runOnIdle {
            assertTrue(FloatingIntent.UpdateShareMaterial("晚霞真好看，拍了一张") in intents)
        }
    }

    @Test
    fun `panel 2 shows breathing placeholder while generating with empty results`() {
        mount {
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.RESULTS,
                generating = true,
                shareResults = emptyList()
            )
        }

        rule.onNodeWithTag(InitialShareTags.THINKING).assertIsDisplayed()
        rule.onNodeWithText("正在构思开场白…").assertIsDisplayed()
        rule.onNodeWithContentDescription("停止生成").assertIsDisplayed()
        rule.onNodeWithText("停止生成").assertDoesNotExist()
    }

    @Test
    fun `panel 2 tapping whole result row triggers copy and shows temporary check feedback`() {
        mount {
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.RESULTS,
                shareResults = sampleResults
            )
        }

        val firstRow = rule.onNodeWithTag(InitialShareTags.RESULT_ITEM + 0)
        val listBounds = rule.onNodeWithTag(InitialShareTags.LIST).fetchSemanticsNode().boundsInRoot
        val firstRowBounds = firstRow.fetchSemanticsNode().boundsInRoot
        assertEquals("结果条目应铺满整个列表容器宽度", listBounds.width, firstRowBounds.width, 1f)

        rule.onNodeWithContentDescription("已复制").assertDoesNotExist()
        firstRow.performClick()

        rule.runOnIdle {
            assertEquals(listOf(sampleResults[0].text), copiedTexts)
        }
        rule.onNodeWithContentDescription("已复制").assertIsDisplayed()

        // 1.2s 后行尾小勾自动收回
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(SHARE_COPY_FEEDBACK_MS + 100L)
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithContentDescription("已复制").assertDoesNotExist()
    }

    @Test
    fun `panel 2 bottom actions dispatch back to share tags and regenerate share`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.RESULTS,
                generating = false,
                shareResults = sampleResults
            )
        )
        mount { state }

        rule.onNodeWithTag(InitialShareTags.REGENERATE).assertIsEnabled().performClick()
        rule.onNodeWithTag(InitialShareTags.BACK_TO_TAGS).assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(
                listOf(FloatingIntent.GenerateShare, FloatingIntent.BackToShareTags),
                intents
            )
        }

        // 即使正在生成中，← 改条件仍保持可点击以便随时中断并返回修改条件
        intents.clear()
        rule.runOnIdle { state = state.copy(generating = true) }
        rule.onNodeWithTag(InitialShareTags.BACK_TO_TAGS).assertIsEnabled().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.BackToShareTags), intents)
        }
    }

    @Test
    fun `panel 2 renders selected conditions summary only when tags are selected`() {
        var state by mutableStateOf(
            FloatingUiState(
                activePerson = person,
                providerReady = true,
                sharePhase = SharePhase.RESULTS,
                shareResults = sampleResults
            )
        )
        mount { state }

        // 未选任何条件时完全不占位
        rule.onNodeWithTag(InitialShareTags.SUMMARY).assertDoesNotExist()

        // 选中风格与目的后显示一行轻量摘要
        rule.runOnIdle {
            state = state.copy(
                selectedShareStyles = setOf("自然"),
                selectedShareGoals = setOf("分享日常")
            )
        }
        rule.onNodeWithTag(InitialShareTags.SUMMARY).assertIsDisplayed()
        rule.onNodeWithText("已选：自然 · 分享日常").assertIsDisplayed()
    }

    @Test
    fun `formatShareConditionSummary returns empty string when nothing selected`() {
        assertEquals("", formatShareConditionSummary(emptySet(), emptySet(), emptySet()))
        assertEquals(
            "已选：美食 · 幽默 · 开启聊天",
            formatShareConditionSummary(setOf("美食"), setOf("幽默"), setOf("开启聊天"))
        )
    }

    companion object {
        private const val TEST_RESIZE_HANDLE = "test_resize_handle"
    }
}
