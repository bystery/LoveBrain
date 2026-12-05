package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.model.UsageSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 指导书任务 A 覆盖③：USAGE 页未计费时显示「—」（绝不显示 ¥0.00），
 * 已删除人物（personId = null）的账单照常展示其显示名（决策 1A）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，封面之下的宫格与二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeUsageTruthTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int): String = app.getString(id)

    private val intents: MutableList<HomeIntent> = mutableListOf()

    private fun mount(state: HomeUiState) {
        rule.setContent {
            LoveBrainTheme { HomeUsagePage(state = state, onIntent = { intents += it }) }
        }
        rule.waitForIdle()
    }

    private fun entry(
        id: String,
        personId: com.lovebrain.app.model.PersonId?,
        label: String,
        amountMicros: Long?
    ) = UsageEntry(
        id = id,
        personId = personId,
        personDisplayLabel = label,
        providerId = null,
        modelName = "deepseek-chat",
        kind = UsageKind.REPLY,
        source = UsageSource.MODEL_RESPONSE,
        epochMillis = 1_765_000_000_000L,
        amountMicros = amountMicros,
        currency = if (amountMicros != null) "CNY" else null,
        firstTokenMillis = null
    )

    @Test
    fun `unmeasured total shows the dash and never zero`() {
        mount(HomeUiState(usage = UsageSummary(measuredAmountMicros = null, unpricedCount = 2)))
        val amount = rule.onNodeWithTag(HomeTags.USAGE_AMOUNT)
        amount.assertDisplayedText(text(R.string.cost_unknown))
    }

    @Test
    fun `measured total is formatted from micros`() {
        mount(HomeUiState(usage = UsageSummary(measuredAmountMicros = 12_800_000L)))
        rule.onNodeWithTag(HomeTags.USAGE_AMOUNT).assertDisplayedText("¥12.80")
    }

    @Test
    fun `deleted person bill is still listed with its anonymized label`() {
        val deleted = entry("u_1", personId = null, label = "已删除人物", amountMicros = null)
        mount(HomeUiState(usageEntries = listOf(deleted), usageFilter = UsageFilter.ALL))
        rule.onNodeWithTag(HomeTags.USAGE_LIST).assertIsDisplayed()
        rule.onNodeWithText("已删除人物", substring = true).assertIsDisplayed()
        // 条目金额未计费同样显示「—」，不得被画成 0；总额也是「—」，故断言至少两处且无 ¥0.00
        rule.onAllNodesWithText(text(R.string.cost_unknown)).assertCountEquals(2)
        rule.onNodeWithText("¥0.00").assertDoesNotExist()
    }

    @Test
    fun `entry amount comes from micros and unknown stays a dash`() {
        val priced = entry("u_1", personId = null, label = "林小鹿", amountMicros = 9_240_000L)
        val unpriced = entry("u_2", personId = null, label = "林小鹿", amountMicros = null)
        mount(HomeUiState(usageEntries = listOf(priced, unpriced), usageFilter = UsageFilter.ALL))
        rule.onNodeWithText("¥9.24").assertIsDisplayed()
        rule.onNodeWithText("¥0.00").assertDoesNotExist()
    }

    @Test
    fun `filter tabs dispatch usage filter`() {
        mount(HomeUiState())
        // 「记忆更新」有两处同文节点：前面是两格拆分卡的标题，筛选 Tab 在后，取最后一颗
        val memoryTabs = rule.onAllNodesWithText(text(R.string.home7_usage_tab_memory))
        memoryTabs[memoryTabs.fetchSemanticsNodes().size - 1].performClick()
        val replyTabs = rule.onAllNodesWithText(text(R.string.home7_usage_tab_reply))
        replyTabs[replyTabs.fetchSemanticsNodes().size - 1].performClick()
        rule.waitForIdle()
        assertEquals(
            listOf<HomeIntent>(HomeIntent.FilterUsage(UsageFilter.MEMORY), HomeIntent.FilterUsage(UsageFilter.REPLY)),
            intents.toList()
        )
    }

    /** 断言某节点自身文本恰为 [expected]（避免与其它含「—」的节点混淆）。 */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDisplayedText(expected: String) {
        assertIsDisplayed()
        val actual = fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            .joinToString("") { it.text }
        assertEquals(expected, actual)
    }
}
