package com.lovebrain.app.ui.home

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ActivityKind
import com.lovebrain.app.model.ActivityRecord
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.WeekTab
import com.lovebrain.app.model.WeeklyDayPoint
import com.lovebrain.app.model.WeeklySummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** N17/N18 的结构与口径守卫：靠 testTag 定位，不依赖具体文案。 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeStage3UiTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `people empty action dispatches navigate to knowledge list`() {
        val intents = mutableListOf<HomeIntent>()
        rule.setContent { LoveBrainTheme { HomePeoplePage(state = HomeUiState(), onIntent = { intents += it }) } }
        rule.waitForIdle()

        rule.onNodeWithTag(HomeTags.PEOPLE_EMPTY_ACTION).assertIsDisplayed().performClick()
        assertEquals(listOf<HomeIntent>(HomeIntent.NavigateToKnowledgeList), intents.toList())
    }

    @Test
    fun `usage split counts reply plus share and memory plus supplement`() {
        rule.setContent {
            LoveBrainTheme {
                HomeUsagePage(
                    state = HomeUiState(
                        usage = UsageSummary(replyCount = 2, shareCount = 3, memoryCount = 4, supplementCount = 5)
                    ),
                    onIntent = {}
                )
            }
        }
        rule.waitForIdle()

        val reply = rule.onNodeWithTag(HomeTags.USAGE_SPLIT_REPLY)
        reply.assertIsDisplayed()
        assertEquals("5", reply.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text })

        val memory = rule.onNodeWithTag(HomeTags.USAGE_SPLIT_MEMORY)
        memory.assertIsDisplayed()
        assertEquals("9", memory.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text })
    }

    @Test
    fun `week timeline shows a date for each activity`() {
        val activity = ActivityRecord(
            id = "a1",
            personId = null,
            personName = "小鹿",
            kind = ActivityKind.MEMORY,
            title = "更新了画像",
            createdAtMillis = 1_765_000_000_000L
        )
        rule.setContent {
            LoveBrainTheme {
                HomeWeekPage(
                    state = HomeUiState(
                        weekTab = WeekTab.MEMORIES,
                        weekly = WeeklySummary(recentActivities = listOf(activity))
                    ),
                    onIntent = {}
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(HomeTags.WEEK_TIMELINE_DATE).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `week rhythm chart exposes value ticks`() {
        val points = listOf(
            WeeklyDayPoint("2026-12-08", "一", 1, 0),
            WeeklyDayPoint("2026-12-09", "二", 3, 0)
        )
        rule.setContent {
            LoveBrainTheme {
                HomeWeekPage(
                    state = HomeUiState(
                        weekTab = WeekTab.SUMMARY,
                        weekly = WeeklySummary(dailyPoints = points)
                    ),
                    onIntent = {}
                )
            }
        }
        rule.waitForIdle()

        assertEquals(1, rule.onAllNodesWithTag(HomeTags.WEEK_CHART_TICKS).fetchSemanticsNodes().size)
        val ticks = rule.onNodeWithTag(HomeTags.WEEK_CHART_TICKS).fetchSemanticsNode()
        assertEquals("刻度应有 max→0 四档", 4, ticks.children.size)
    }

    @Test
    fun `provider form exposes key toggle and verify loading anchors`() {
        val modelId = ModelId("m1")
        val draft = ProviderConfig(
            id = ProviderId("p1"),
            name = "中转",
            endpoint = "https://example.com/v1/chat/completions",
            credentialRef = null,
            models = listOf(ModelConfig(modelId, "gpt-4o-mini")),
            activeModelId = modelId
        )
        val editing = ProviderEditorState.Editing(originalId = ProviderId("p1"), draft = draft)
        val state = HomeUiState(providerEditor = editing, verifyingModelIds = setOf(modelId))
        rule.setContent { LoveBrainTheme { ProviderFormContent(state, editing, {}) } }
        rule.waitForIdle()

        rule.onNodeWithTag(HomeTags.KEY_FIELD).assertExists()
        rule.onNodeWithTag(HomeTags.KEY_TOGGLE).performClick()
        rule.onNodeWithTag(HomeTags.VERIFY_LOADING).performScrollTo().assertIsDisplayed()
    }
}
