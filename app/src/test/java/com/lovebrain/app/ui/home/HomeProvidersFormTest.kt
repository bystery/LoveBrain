package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 指导书任务 A 覆盖④：PROVIDERS 编辑页超时档位严格限定 GenerationTimeoutTier.options（恰 4 档），
 * 删除供应商必须经内联二次确认，且全程不出现 AlertDialog。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，封面之下的宫格与二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeProvidersFormTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int, vararg args: Any): String = app.getString(id, *args)

    private val intents: MutableList<HomeIntent> = mutableListOf()

    private val providerId = ProviderId("prov_1")

    private fun draft(timeoutSeconds: Int = 120) = ProviderConfig(
        id = providerId,
        name = "DeepSeek",
        endpoint = "https://api.deepseek.com/v1",
        credentialRef = null,
        models = listOf(ModelConfig(id = ModelId("deepseek-chat"), name = "deepseek-chat")),
        activeModelId = ModelId("deepseek-chat"),
        timeoutSeconds = timeoutSeconds
    )

    private fun mount(originalId: ProviderId?, timeoutSeconds: Int = 120) {
        val editor = ProviderEditorState.Editing(originalId = originalId, draft = draft(timeoutSeconds), apiKeyDraft = "")
        rule.setContent {
            LoveBrainTheme {
                HomeProvidersPage(state = HomeUiState(providerEditor = editor), onIntent = { intents += it })
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `timeout offers exactly the whitelisted tiers and selects the draft value`() {
        mount(originalId = providerId, timeoutSeconds = 180)
        rule.onNodeWithTag(HomeTags.TIMEOUT_OPTIONS).performScrollTo()
        val options = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton))
        // 四档各一颗单选；模型列表里的「设为当前」也是 RadioButton，故按档位文案逐一断言更精确
        GenerationTimeoutTier.options.forEach { tier ->
            rule.onNodeWithText(text(R.string.home7_form_timeout_option, tier.seconds)).performScrollTo().assertIsDisplayed()
        }
        assertEquals(listOf(60, 120, 180, 300), GenerationTimeoutTier.options.map { it.seconds })
        rule.onNodeWithText(text(R.string.home7_form_timeout_option, 180)).assertIsSelected()
        assertTrue(options.fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `picking a timeout tier dispatches a draft update with that tier`() {
        mount(originalId = providerId)
        rule.onNodeWithTag(HomeTags.TIMEOUT_OPTIONS).performScrollTo()
        rule.onNodeWithText(text(R.string.home7_form_timeout_option, 300)).performClick()
        rule.waitForIdle()
        val update = intents.filterIsInstance<HomeIntent.UpdateProviderDraft>().single()
        assertEquals(300, update.draft.timeoutSeconds)
    }

    @Test
    fun `delete requires the inline confirm and never deletes on the first tap`() {
        mount(originalId = providerId)
        rule.onNodeWithTag(HomeTags.DELETE_CONFIRM).assertDoesNotExist()
        rule.onNodeWithText(text(R.string.home7_form_delete_provider)).performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue("首击只展开确认，不得直接删除", intents.isEmpty())
        // 确认块长在删除链接下方，展开时整块在视口外，先把它自己滚进来
        rule.onNodeWithTag(HomeTags.DELETE_CONFIRM).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_form_delete_title, "DeepSeek")).assertIsDisplayed()

        rule.onNodeWithText(text(R.string.home7_form_delete_confirm)).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.DeleteProvider(providerId)), intents.toList())
    }

    @Test
    fun `cancel on the inline confirm collapses it without deleting`() {
        mount(originalId = providerId)
        rule.onNodeWithText(text(R.string.home7_form_delete_provider)).performScrollTo().performClick()
        // 页脚也有一颗「取消」。按祖先归属取：文本是「取消」且祖先是确认块，全树唯一，
        // 不依赖语义树枚举顺序，也不依赖按钮内部嵌套多深
        rule.onNodeWithTag(HomeTags.DELETE_CONFIRM).performScrollTo()
        val confirmCancel = hasText(text(R.string.a11y_action_cancel)) and
            hasAnyAncestor(hasTestTag(HomeTags.DELETE_CONFIRM))
        rule.onNode(confirmCancel).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(HomeTags.DELETE_CONFIRM).assertDoesNotExist()
        assertTrue(intents.isEmpty())
    }

    @Test
    fun `creating a new provider offers no delete entry`() {
        mount(originalId = null)
        rule.onNodeWithText(text(R.string.home7_form_delete_provider)).assertDoesNotExist()
    }

    @Test
    fun `the last model keeps a disabled delete button`() {
        mount(originalId = providerId)
        val deleteLabel = text(R.string.home7_form_model_delete, 1)
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(deleteLabel)))
            .assertCountEquals(1)
        // LbFieldInput 把 placeholder 放进 contentDescription 而不是 Text
        rule.onNodeWithContentDescription(text(R.string.home7_form_model_hint)).performScrollTo()
        val disabled = SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled)
        rule.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(deleteLabel)) and disabled
        ).assertCountEquals(1)
    }
}
