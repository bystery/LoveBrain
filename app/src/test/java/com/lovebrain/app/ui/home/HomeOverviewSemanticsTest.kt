package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.KnowledgeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 指导书任务 A 覆盖①：概览 5 主题渲染 + 助手状态卡切换。文案断言走 getString，不抄字面量。 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，封面之下的宫格与二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeOverviewSemanticsTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int): String = app.getString(id)

    private val stateHolder: MutableState<HomeUiState> = mutableStateOf(HomeUiState())
    private val intents: MutableList<HomeIntent> = mutableListOf()

    private fun mount(initial: HomeUiState = HomeUiState()) {
        stateHolder.value = initial
        rule.setContent {
            val state = stateHolder.value
            LoveBrainTheme(theme = state.themeId) {
                HomeOverviewScreen(state = state, onIntent = { intents += it })
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `overview renders under all five themes`() {
        mount()
        ThemeId.entries.forEach { theme ->
            stateHolder.value = HomeUiState(themeId = theme)
            rule.waitForIdle()
            rule.onNodeWithTag(HomeTags.OVERVIEW).assertIsDisplayed()
            rule.onNodeWithTag(HomeTags.LAUNCH_CARD).assertIsDisplayed()
        }
        assertEquals(5, ThemeId.entries.size)
    }

    @Test
    fun `launch card says start when idle and stop when running`() {
        mount(HomeUiState(assistant = AssistantState.Idle))
        rule.onNodeWithText(text(R.string.home7_launch)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_status_idle)).assertIsDisplayed()

        stateHolder.value = HomeUiState(assistant = AssistantState.Checking)
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.home7_status_checking)).assertIsDisplayed()

        stateHolder.value = HomeUiState(assistant = AssistantState.Running)
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.home7_launch_stop)).assertIsDisplayed()
    }

    @Test
    fun `running without a ready provider reports needs setup and shows the provider hint`() {
        mount(HomeUiState(assistant = AssistantState.Running, providers = ProviderSnapshot()))
        rule.onNodeWithText(text(R.string.home7_status_needs_setup)).assertIsDisplayed()
        rule.onNodeWithTag(HomeTags.HINT_PROVIDER).assertIsDisplayed()
    }

    @Test
    fun `blocked by overlay permission opens the permission sheet which dispatches toggle`() {
        mount(
            HomeUiState(
                assistant = AssistantState.Blocked(AssistantBlocker.OVERLAY_PERMISSION),
                showOverlayPermissionSheet = true
            )
        )
        rule.onNodeWithTag(HomeTags.PERMISSION_SHEET).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_sheet_go_settings)).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.ToggleAssistant), intents.toList())
    }

    @Test
    fun `person pill shows the empty label and opens the switch page`() {
        mount(HomeUiState())
        rule.onNodeWithTag(HomeTags.PERSON_PILL).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_no_person)).assertIsDisplayed()
        rule.onNodeWithTag(HomeTags.PERSON_PILL).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.Open(HomePage.RECENT_PEOPLE)), intents.toList())
    }

    @Test
    fun `recent person card selects the person instead of only navigating`() {
        val person = PersonSummary(id = PersonId("p_1"), name = "林小鹿", bio = "喜欢咖啡")
        mount(HomeUiState(knowledge = KnowledgeSnapshot(people = listOf(person))))
        rule.onNodeWithTag(HomeTags.CARD_RECENT).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.SelectPerson(person.id)), intents.toList())
    }

    @Test
    fun `theme button and grid cards dispatch their pages`() {
        mount()
        rule.onNodeWithContentDescription(text(R.string.home7_change_theme)).performClick()
        rule.onNodeWithTag(HomeTags.CARD_INSPIRATION).performClick()
        rule.onNodeWithTag(HomeTags.CARD_WEEK).performClick()
        rule.onNodeWithTag(HomeTags.CARD_USAGE).performClick()
        rule.waitForIdle()
        val pages = intents.filterIsInstance<HomeIntent.Open>().map { it.page }
        assertEquals(
            listOf(HomePage.THEME, HomePage.INSPIRATION, HomePage.WEEK, HomePage.USAGE),
            pages
        )
        assertTrue(intents.all { it is HomeIntent.Open })
    }
}
