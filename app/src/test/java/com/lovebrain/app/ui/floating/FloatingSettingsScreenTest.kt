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
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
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
 * 设置页专属：「显示 / 内容」两组骨架（精简后）、人物头像胶囊与展开列表、36×20 开关、
 * 分段选项、自绘透明度滑杆（拖动实时提交）与全部既有持久化写口（人物切换 / 持续意图 / 外观）。
 * 已删除的「主题·跟随主应用 / 点击窗外自动收起 / 自动捕获消息 / 悬浮助手」整组有专门的反例守门。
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

    private fun mount(state: FloatingUiState) {
        intents.clear()
        rule.setContent {
            Box(Modifier.size(300.dp, 420.dp)) {
                LoveBrainTheme(theme = state.theme) {
                    FloatingSettingsScreen(
                        state = state,
                        inputEvents = PanelInputEvents({ }, { _, _ -> }),
                        onIntent = { intents += it },
                        onOpenAppPage = {},
                        onTemporarilyHide = {},
                        onCloseWindow = {}
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    // ═══ 人物切换 ═══

    @Test
    fun `person pill expands an avatar list and switching emits one SelectPerson`() {
        mount(FloatingUiState(activePerson = first, people = listOf(first, second)))

        // 收起态：头像胶囊画着当前人物名；列表不在树上；整行可点展开
        rule.onNodeWithText("安安").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(PERSON_OPTIONS).assertDoesNotExist()
        rule.onNodeWithTag(ROW_PERSON).performScrollTo().performClick()
        rule.onNodeWithTag(PERSON_OPTIONS).assertExists()
        rule.onAllNodesWithTag(PERSON_OPTION).assertCountEquals(2)
        // 当前项在列表里高亮且按不动——再点一次不许重复投请求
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
    fun `empty people list shows a readable placeholder instead of an empty pill`() {
        mount(FloatingUiState())
        rule.onNodeWithTag(ROW_PERSON).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("还没有人物档案").performScrollTo().assertIsDisplayed()
    }

    // ═══ 开关与意图 ═══

    @Test
    fun `specified intention settings keep both persistence writes and the retained-text receipt`() {
        mount(FloatingUiState(
            people = listOf(first),
            settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
        ))

        // 意图关着时输入段仍在树上（契约：关着也能改草稿），拨开关与清空各发一条，不吞写口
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

    // ═══ 分组骨架 ═══

    @Test
    fun `the page is exactly two groups with titles drawn outside their cards`() {
        mount(FloatingUiState(people = listOf(first)))

        val groups = listOf(
            "显示" to GROUP_DISPLAY to CARD_DISPLAY,
            "内容" to GROUP_CONTENT to CARD_CONTENT
        )
        groups.forEach { (title, cardTag) ->
            val (text, titleTag) = title
            rule.onNodeWithTag(titleTag).performScrollTo().assertTextEquals(text).assertIsDisplayed()
            rule.onNodeWithTag(cardTag).assertExists()
            val titleNode = rule.onNodeWithTag(titleTag).fetchSemanticsNode()
            val card = rule.onNodeWithTag(cardTag).fetchSemanticsNode()
            val titleBottom = titleNode.positionInRoot.y + titleNode.size.height
            val cardTop = card.positionInRoot.y
            assertTrue("组名必须完整画在卡片上方：$titleBottom > $cardTop", titleBottom <= cardTop)
        }
        listOf(GROUP_DISPLAY, GROUP_CONTENT, CARD_DISPLAY, CARD_CONTENT)
            .forEach { rule.onAllNodesWithTag(it).assertCountEquals(1) }
        // 142 的「当前知识库」在 v1.5 按人物组织，文案顺应为「当前人物」
        rule.onNodeWithText("当前人物").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("当前知识库").assertDoesNotExist()
        // 组内行：显示 = 透明度 / 图标大小 / 回复卡片；内容 = 人物 / 意图
        listOf(ROW_OPACITY, ROW_SIZE, ROW_REPLY, ROW_PERSON, ROW_INTENTION).forEach {
            rule.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        listOf("透明度", "图标大小", "回复卡片", "持续意图").forEach {
            rule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `pruned entries and the whole assistant group never come back`() {
        mount(FloatingUiState(people = listOf(first), archivedRoundCount = 12))

        // 精简项：主题只读行、窗外收起、自动捕获、整个「悬浮助手」组都不许再出现
        listOf(
            "主题 · 跟随主应用", "点击窗外自动收起", "自动捕获消息",
            "悬浮助手", "已归档对话", "打开主应用的供应商设置", "临时隐藏", "关闭窗口", "运行中", "12 轮"
        ).forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        listOf(
            GROUP_ASSISTANT, CARD_ASSISTANT, ROW_ASSISTANT
        ).forEach { tag -> rule.onAllNodesWithTag(tag).assertCountEquals(0) }
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true).assertCountEquals(1)
    }

    // ═══ 开关几何 ═══

    @Test
    fun `the only switch keeps its role and exact 36 by 20 track with 16dp thumb`() {
        mount(FloatingUiState(people = listOf(first)))

        rule.onNodeWithContentDescription("启用持续意图").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        // 开关的 toggleable 会合并后代语义；视觉尺寸锚点必须从未合并树读取。
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag(SWITCH_THUMB, useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true)[0]
            .assertWidthIsEqualTo(36.dp).assertHeightIsEqualTo(20.dp)
        rule.onAllNodesWithTag(SWITCH_THUMB, useUnmergedTree = true)[0]
            .assertWidthIsEqualTo(16.dp).assertHeightIsEqualTo(16.dp)
    }

    // ═══ 分段 ═══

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

    // ═══ 透明度滑杆 ═══

    @Test
    fun `the opacity slider commits live while dragging and snaps to the five percent grid`() {
        // 屏上走真透明度轴（0% = 完全不透明）；拖动跨格即实时提交，松手不发额外 Intent
        mount(FloatingUiState(people = listOf(first), settings = FloatingSettings(backdropOpacityPercent = 100)))
        rule.onNodeWithText("0%").performScrollTo().assertIsDisplayed()
        val slider = rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
        val sliderBounds = slider.fetchSemanticsNode().boundsInRoot
        slider.performTouchInput {
            down(Offset(sliderBounds.width * 0.1f, centerY))
            moveTo(Offset(sliderBounds.width * 0.55f, centerY))
        }
        rule.waitForIdle()
        // 拖动途中读数已实时变化，且宿主已收到实时提交（所见即所得）
        rule.runOnIdle {
            assertTrue("拖动必须实时提交透明度", intents.isNotEmpty())
            intents.forEach {
                assertEquals("每次提交都按 5% 吸附", 0, (it as FloatingIntent.UpdateBackdropOpacity).percent % 5)
            }
        }
        val commitsBeforeRelease = intents.size
        slider.performTouchInput { up() }
        rule.runOnIdle {
            // 松手不发新的 Intent（最后一格拖动途中已交过）；宿主尚未回写前读数按盘上值回落
            assertEquals("松手不发新 Intent", commitsBeforeRelease, intents.size)
            val committed = intents.last() as FloatingIntent.UpdateBackdropOpacity
            assertTrue(
                "提交不透明度必须落在合法区间",
                committed.percent in PanelBackdropOpacity.MIN_PERCENT..PanelBackdropOpacity.MAX_PERCENT
            )
        }
    }

    @Test
    fun `the slider keeps committing once while repeated events land in the same step`() {
        mount(FloatingUiState(people = listOf(first), settings = FloatingSettings(backdropOpacityPercent = 100)))
        val slider = rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
        val sliderBounds = slider.fetchSemanticsNode().boundsInRoot
        // 10% 起手 + 0.1% 内抖动：整段都落在同一个 5% 提交格（对当前 20–100 与合回后 0–90 两档区间都成立）
        slider.performTouchInput {
            down(Offset(sliderBounds.width * 0.10f, centerY))
            moveTo(Offset(sliderBounds.width * 0.101f, centerY))
            moveTo(Offset(sliderBounds.width * 0.102f, centerY))
            up()
        }
        rule.runOnIdle {
            val steps = intents.map { (it as FloatingIntent.UpdateBackdropOpacity).percent }.distinct()
            assertEquals("同一格不许重复提交", 1, steps.size)
        }
    }

    private companion object {
        const val GROUP_DISPLAY = "settings-group-display"
        const val GROUP_CONTENT = "settings-group-content"
        const val GROUP_ASSISTANT = "settings-group-assistant"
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
