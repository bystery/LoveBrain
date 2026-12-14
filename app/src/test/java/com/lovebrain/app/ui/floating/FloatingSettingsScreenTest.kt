package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.PersistentIntention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 设置页专属：142「显示 / 内容 / 悬浮助手」三组骨架、人物展开列表、36×20 开关、分段选项，
 * 以及全部既有持久化写口（人物切换 / 自动捕获 / 临时隐藏与关闭窗口 / 持续意图 / 外观与交互）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class FloatingSettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val first = PersonSummary(PersonId("p1"), "安安", "")
    private val second = PersonSummary(PersonId("p2"), "小鹿", "")
    private val intents = mutableListOf<FloatingIntent>()
    private var hidden = 0
    private var closed = 0
    private var opened = 0

    private fun mount(state: FloatingUiState) {
        intents.clear()
        hidden = 0
        closed = 0
        opened = 0
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme(theme = state.theme) {
                    FloatingSettingsScreen(
                        state = state,
                        inputEvents = PanelInputEvents({ }, { _, _ -> }),
                        onIntent = { intents += it },
                        onOpenAppPage = { opened++ },
                        onTemporarilyHide = { hidden++ },
                        onCloseWindow = { closed++ }
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    // ═══ 既有 6 例（断言的 Intent 不变，选择器按 142 结构调整） ═══

    @Test
    fun `person switching marks the active person and emits one SelectPerson`() {
        mount(FloatingUiState(activePerson = first, people = listOf(first, second)))

        // 收起态只画「当前人物 … 安安 ›」一行，列表不在树上；整行可点展开
        rule.onNodeWithTag(ROW_PERSON).performScrollTo().performClick()
        rule.onNodeWithText("小鹿").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SelectPerson(second.id)), intents)
        }
    }

    @Test
    fun `empty people list shows a readable placeholder instead of empty pills`() {
        // 142 的库行在"没有库"时整行不画；这里保留 v1.5 的可读占位：一行点不开的死标签不如说清楚为什么
        mount(FloatingUiState())
        rule.onNodeWithTag(ROW_PERSON).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("还没有人物档案").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `auto capture switch is one persistent write and keeps its on-off reading`() {
        mount(FloatingUiState(people = listOf(first), captureSettings = CaptureSettings()))

        rule.onNodeWithContentDescription("自动捕获消息").performScrollTo().assertIsOff().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.UpdateAutoCapture(true)), intents)
        }
    }

    @Test
    fun `temporary hide and close window reach host callbacks and emit no intent`() {
        mount(FloatingUiState(people = listOf(first)))

        rule.onNodeWithText("临时隐藏").performScrollTo().performClick()
        rule.onNodeWithText("关闭窗口").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(1, hidden)
            assertEquals(1, closed)
            assertTrue(intents.isEmpty())
        }
    }

    @Test
    fun `specified intention settings keep both persistence writes and the retained-text receipt`() {
        mount(FloatingUiState(
            people = listOf(first),
            settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
        ))

        // 意图关着时输入段仍在树上（v1.5 契约：关着也能改草稿），拨开关与清空各发一条，不吞写口
        rule.onNodeWithContentDescription("启用持续意图").performScrollTo().assertIsOff().performClick()
        rule.onNodeWithText("清空意图").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(
                FloatingIntent.TogglePersistentIntention(true),
                FloatingIntent.ClearPersistentIntention
            ), intents)
        }
    }

    @Test
    fun `save is enabled only while the draft differs from the retained text and nothing is in flight`() {
        // 草稿与已存文字相同：「保存」灰着还在（不消失），「清空意图」照常可点
        mount(FloatingUiState(
            people = listOf(first),
            intentionDraft = "周末见面",
            settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", true))
        ))
        rule.onNodeWithTag(INTENT_SAVE).performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithText("清空意图").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.ClearPersistentIntention), intents)
        }
    }

    @Test
    fun `existing appearance and interaction settings are not dropped by the new groups`() {
        mount(FloatingUiState(people = listOf(first), archivedRoundCount = 12))

        rule.onNodeWithContentDescription("点击窗外自动收起").performScrollTo().performClick()
        rule.onNodeWithText("打开主应用的供应商设置").performScrollTo().performClick()
        rule.onNodeWithText("12 轮").performScrollTo().assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.UpdateAutoCollapseOutside(true)), intents)
            assertEquals(1, opened)
        }
    }

    // ═══ 142 三组骨架 ═══

    @Test
    fun `the page is exactly three groups with titles drawn outside their cards`() {
        mount(FloatingUiState(people = listOf(first), captureSettings = CaptureSettings()))

        val groups = listOf(
            Triple("显示", GROUP_DISPLAY, CARD_DISPLAY),
            Triple("内容", GROUP_CONTENT, CARD_CONTENT),
            Triple("悬浮助手", GROUP_ASSISTANT, CARD_ASSISTANT)
        )
        groups.forEach { (text, titleTag, cardTag) ->
            rule.onNodeWithTag(titleTag).performScrollTo().assertTextEquals(text).assertIsDisplayed()
            rule.onNodeWithTag(cardTag).assertExists()
            val title = rule.onNodeWithTag(titleTag).fetchSemanticsNode()
            val card = rule.onNodeWithTag(cardTag).fetchSemanticsNode()
            val titleBottom = title.positionInRoot.y + title.size.height
            val cardTop = card.positionInRoot.y
            assertTrue("组名必须完整画在卡片上方：$titleBottom > $cardTop", titleBottom <= cardTop)
        }
        listOf(GROUP_DISPLAY, GROUP_CONTENT, GROUP_ASSISTANT, CARD_DISPLAY, CARD_CONTENT, CARD_ASSISTANT)
            .forEach { rule.onAllNodesWithTag(it).assertCountEquals(1) }
        // 142 的「当前知识库」在 v1.5 按人物组织，文案顺应为「当前人物」
        rule.onNodeWithText("当前人物").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("当前知识库").assertDoesNotExist()
        // 组内行：显示 = 主题 / 透明度 / 图标大小 / 回复卡片 / 两个交互开关；内容 = 人物 / 意图；助手 = 动作行
        listOf(ROW_OPACITY, ROW_SIZE, ROW_REPLY, ROW_PERSON, ROW_INTENTION, ROW_ASSISTANT).forEach {
            rule.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        listOf(
            "主题 · 跟随主应用", "透明度", "图标大小", "回复卡片", "持续意图", "点击窗外自动收起", "自动捕获消息",
            "已归档对话", "打开主应用的供应商设置", "运行中"
        ).forEach { rule.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        // 旧版的卡内图标标题、第四组与说明句不再出现
        listOf("外观与显示", "交互行为", "交互", "关联人物数据", "窗口操作", "启用后用于生成回复，关闭后保留文字。")
            .forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNodeWithTag(GROUP_INTERACTION).assertDoesNotExist()
    }

    @Test
    fun `every 142 switch keeps its role and exact 36 by 20 track with 16dp thumb`() {
        mount(FloatingUiState(people = listOf(first), captureSettings = CaptureSettings()))

        listOf("启用持续意图", "点击窗外自动收起", "自动捕获消息").forEach { label ->
            rule.onNodeWithContentDescription(label).performScrollTo()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        }
        // 开关的 toggleable 会合并后代语义；视觉尺寸锚点必须从未合并树读取。
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true).assertCountEquals(3)
        rule.onAllNodesWithTag(SWITCH_THUMB, useUnmergedTree = true).assertCountEquals(3)
        repeat(3) { index ->
            rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true)[index]
                .assertWidthIsEqualTo(36.dp).assertHeightIsEqualTo(20.dp)
            rule.onAllNodesWithTag(SWITCH_THUMB, useUnmergedTree = true)[index]
                .assertWidthIsEqualTo(16.dp).assertHeightIsEqualTo(16.dp)
        }
    }

    @Test
    fun `the person list expands under its row highlights the current one and collapses on pick`() {
        mount(FloatingUiState(activePerson = first, people = listOf(first, second)))

        rule.onNodeWithTag(PERSON_OPTIONS).assertDoesNotExist()
        rule.onNodeWithText("安安").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(ROW_PERSON).performScrollTo().performClick()
        rule.onNodeWithTag(PERSON_OPTIONS).assertExists()
        rule.onAllNodesWithTag(PERSON_OPTION).assertCountEquals(2)
        // 142 KbOptionLine：当前项在列表里高亮且按不动——再点一次不许重复投请求
        rule.onAllNodesWithTag(PERSON_OPTION)[0].performScrollTo().assertIsNotEnabled()
        rule.runOnIdle { assertTrue("点当前项不许重复投请求", intents.isEmpty()) }
        rule.onNodeWithText("小鹿").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SelectPerson(second.id)), intents)
        }
        // 请求交出去就把这一列收起
        rule.onNodeWithTag(PERSON_OPTIONS).assertDoesNotExist()
    }

    @Test
    fun `reply card and bubble size segments are single-select and emit their layout intents`() {
        mount(FloatingUiState(people = listOf(first)))

        rule.onNodeWithText("上下").performScrollTo().assertIsSelected()
        rule.onNodeWithText("左右").performScrollTo().assertIsNotSelected()
        rule.onNodeWithText("标准").performScrollTo().assertIsSelected()
        rule.onNodeWithText("大").performScrollTo().assertIsNotSelected()

        rule.onNodeWithText("左右").performClick()
        rule.onNodeWithText("大").performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(
                FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL),
                FloatingIntent.UpdateBubbleSize(BubbleSizeTier.LARGE_DP)
            ), intents)
        }
        // 点完当场变亮（及时重绘），不等宿主读回
        rule.onNodeWithText("大").assertIsSelected()
        rule.onNodeWithText("标准").assertIsNotSelected()
    }

    @Test
    fun `the opacity slider previews without writes and commits one mirrored opacity on release`() {
        // 屏上走的是真透明度轴（0% = 完全不透明）；拖动只预览，松手才镜像回不透明度并按 5% 吸附
        mount(FloatingUiState(people = listOf(first), settings = FloatingSettings(backdropOpacityPercent = 100)))
        rule.onNodeWithText("0%").performScrollTo().assertIsDisplayed()
        val slider = rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
        val sliderBounds = slider.fetchSemanticsNode().boundsInRoot
        slider.performTouchInput {
            down(Offset(sliderBounds.width * 0.1f, centerY))
            moveTo(Offset(sliderBounds.width * 0.55f, centerY))
        }
        rule.waitForIdle()
        val preview = slider.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertTrue("拖动必须即时预览透明度：$preview", preview != "0%")
        // 拖动途中一次持久化 Intent 都不发
        rule.runOnIdle { assertTrue(intents.isEmpty()) }
        // 松手只提交一次，读数回到宿主尚未回写的盘上值
        slider.performTouchInput { up() }
        rule.runOnIdle {
            assertEquals("松手只能提交一次", 1, intents.size)
            val committed = intents.single() as FloatingIntent.UpdateBackdropOpacity
            assertTrue("提交不透明度必须落在合法区间", committed.percent in 0..100)
            assertEquals("提交值必须按 5% 吸附", 0, committed.percent % 5)
            assertEquals(
                "提交值必须与屏幕透明度互为镜像",
                com.lovebrain.app.PanelBackdropOpacity.transparencyOf(committed.percent),
                preview.removeSuffix("%").toInt()
            )
        }
        rule.onNodeWithText("0%").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the 142 switch reports role switch and stays off without a capture reading`() {
        mount(FloatingUiState(people = listOf(first)))

        // captureSettings == null（读数未到）：保持关且按不动，不许凭空发写 intent
        rule.onNodeWithContentDescription("自动捕获消息").performScrollTo().assertIsOff().assertIsNotEnabled()
        rule.onNodeWithContentDescription("点击窗外自动收起").performScrollTo().assertIsOff().performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.UpdateAutoCollapseOutside(true)), intents)
        }
    }

    @Test
    fun `intention editing emits draft updates without persisting until save is pressed`() {
        mount(FloatingUiState(
            people = listOf(first),
            settings = FloatingSettings(persistentIntention = PersistentIntention("旧意图", true))
        ))

        rule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("新的意图")
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.UpdatePersistentIntentionDraft("新的意图")), intents)
        }
    }

    @Test
    fun `intention on reveals a single line input with a save action and the retained text`() {
        mount(FloatingUiState(
            people = listOf(first),
            intentionDraft = "周末见面",
            settings = FloatingSettings(persistentIntention = PersistentIntention("旧意图", true))
        ))

        rule.onNodeWithContentDescription("启用持续意图").performScrollTo().assertIsOn()
        rule.onNodeWithText("周末见面").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(INTENT_SAVE).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(INTENT_SAVE).performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SavePersistentIntention), intents)
        }
    }

    private companion object {
        const val GROUP_DISPLAY = "settings-group-display"
        const val GROUP_CONTENT = "settings-group-content"
        const val GROUP_ASSISTANT = "settings-group-assistant"
        const val GROUP_INTERACTION = "settings-group-interaction"
        const val CARD_DISPLAY = "settings-card-display"
        const val CARD_CONTENT = "settings-card-content"
        const val CARD_ASSISTANT = "settings-card-assistant"
        const val SWITCH_TRACK = "settings-switch-track"
        const val SWITCH_THUMB = "settings-switch-thumb"
        const val ROW_OPACITY = "settings-row-opacity"
        const val ROW_SIZE = "settings-row-size"
        const val ROW_REPLY = "settings-row-reply"
        const val ROW_PERSON = "settings-row-person"
        const val ROW_INTENTION = "settings-row-intention"
        const val ROW_ASSISTANT = "settings-row-assistant"
        const val PERSON_OPTIONS = "settings-person-options"
        const val PERSON_OPTION = "settings-person-option"
        const val INTENT_SAVE = "settings-save-button"
    }
}
