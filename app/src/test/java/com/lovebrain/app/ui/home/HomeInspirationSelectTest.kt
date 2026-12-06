package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.InspirationItem
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.InspirationTab
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 收藏夹点选（原型 choose-quote）：点第几条，哪一条就成为当前条目并回到今日页。
 * Why 值得一条专门的测试：修复前点任意一条都只是切回今日页，显示的却是一条无关的旧条目。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeInspirationSelectTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private val intents: MutableList<HomeIntent> = mutableListOf()

    private val items = listOf(
        InspirationItem("insp_a", "第一句引语", "第一条说明"),
        InspirationItem("insp_b", "第二句引语", "第二条说明"),
        InspirationItem("insp_c", "第三句引语", "第三条说明")
    )

    private fun savedTabState() = HomeUiState(
        page = HomePage.INSPIRATION,
        inspirationTab = InspirationTab.SAVED,
        // 当前条目刻意不是第一条：点第 1 行时派发的必须是第 1 行的 id，而不是「当前条目」
        inspiration = InspirationState(currentId = "insp_b", savedIds = setOf("insp_a", "insp_b", "insp_c"), items = items)
    )

    private fun mount(state: HomeUiState) {
        rule.setContent { LoveBrainTheme { HomeInspirationPage(state = state, onIntent = { intents += it }) } }
        rule.waitForIdle()
    }

    @Test
    fun `tapping the second saved quote dispatches that exact quote`() {
        mount(savedTabState())
        rule.onNodeWithText("第二句引语").performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.SelectInspiration("insp_b")), intents.toList())
    }

    @Test
    fun `every saved row dispatches its own id and never a tab switch`() {
        mount(savedTabState())
        rule.onNodeWithText("第一句引语").performClick()
        rule.onNodeWithText("第三句引语").performClick()
        rule.waitForIdle()
        assertEquals(
            listOf(HomeIntent.SelectInspiration("insp_a"), HomeIntent.SelectInspiration("insp_c")),
            intents.toList()
        )
    }

    @Test
    fun `saved quotes that are no longer in the catalog are not rendered`() {
        val stale = savedTabState().copy(
            inspiration = InspirationState(currentId = "insp_b", savedIds = setOf("insp_a", "gone"), items = items)
        )
        mount(stale)
        rule.onNodeWithText("第一句引语").assertIsDisplayed()
        rule.onNodeWithText("第二句引语").assertDoesNotExist()
        rule.onNodeWithText(app.getString(R.string.home7_inspiration_mine_count, 1)).assertIsDisplayed()
    }
}
