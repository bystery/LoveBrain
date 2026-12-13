package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** 需要「意图回流成状态」的用例用它持有编辑器；纯断言意图的用例不碰。 */
    private val editorHolder: MutableState<ProviderEditorState.Editing?> = mutableStateOf(null)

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

    /**
     * 挂一个会把 [HomeIntent.UpdateProviderDraft] 真正应用回状态的编辑器——与 HomeViewModel 的同一分支同语义。
     * Why 需要它：打字后「已配置 / 待配置」取决于回流后的草稿，只收集意图的夹具里草稿永远是空串。
     */
    private fun mountReactive(editor: ProviderEditorState.Editing) {
        editorHolder.value = editor
        rule.setContent {
            LoveBrainTheme {
                HomeProvidersPage(
                    state = HomeUiState(providerEditor = editorHolder.value ?: editor),
                    onIntent = { intent ->
                        intents += intent
                        val current = editorHolder.value
                        if (intent is HomeIntent.UpdateProviderDraft && current != null) {
                            editorHolder.value = current.copy(
                                draft = intent.draft,
                                apiKeyDraft = intent.apiKeyDraft ?: current.apiKeyDraft
                            )
                        }
                    }
                )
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
    fun `a stored key reads as configured even though the draft is empty and nothing is echoed`() {
        // 编辑已有供应商时草稿恒为空串（明文 Key 不进 UI）；状态必须看 credentialRef，不能只看草稿
        val stored = draft().copy(credentialRef = CredentialRef("secure:prov_1"))
        rule.setContent {
            LoveBrainTheme {
                HomeProvidersPage(
                    state = HomeUiState(providerEditor = ProviderEditorState.Editing(providerId, stored, apiKeyDraft = "")),
                    onIntent = { intents += it }
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(text(R.string.home7_form_key_configured)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_form_key_pending)).assertDoesNotExist()
        // 输入框留空 = 保持不变，占位要把这一点说清楚；占位走 contentDescription（LbFieldInput 约定）
        rule.onNodeWithContentDescription(text(R.string.home7_form_key_keep_placeholder)).assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.home7_form_key_placeholder)).assertDoesNotExist()
    }

    @Test
    fun `a provider without any key stays pending`() {
        // 对照：只把 credentialRef 去掉，状态必须回到「待配置」，否则上一条的「已配置」与存没存过 Key 无关
        mount(originalId = providerId)
        rule.onNodeWithText(text(R.string.home7_form_key_pending)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_form_key_configured)).assertDoesNotExist()
        rule.onNodeWithContentDescription(text(R.string.home7_form_key_placeholder)).assertIsDisplayed()
    }

    @Test
    fun `the key group has no checkbox and typing is the only way to fill the key`() {
        mountReactive(ProviderEditorState.Editing(originalId = providerId, draft = draft(), apiKeyDraft = ""))
        rule.onNodeWithText(text(R.string.home7_form_key_pending)).performScrollTo().assertIsDisplayed()
        // Key 是输入出来的不是勾出来的：原型那颗复选框在本页没有合法行为——勾不中、还会往草稿塞空格或清空真 Key
        rule.onNodeWithText("已填写 API Key").assertDoesNotExist()
        assertTrue("只打开表单不得凭空改动 Key 草稿", intents.isEmpty())

        // 往 Key 输入框打字：派发的草稿必须就是输入的文本，不掺占位空格、也不会被清空
        rule.onNodeWithContentDescription(text(R.string.home7_form_key_placeholder)).performScrollTo().performTextInput("sk-typed-by-user")
        rule.waitForIdle()
        val keyDrafts = intents.filterIsInstance<HomeIntent.UpdateProviderDraft>().mapNotNull { it.apiKeyDraft }
        assertTrue("打字必须产生 Key 草稿更新", keyDrafts.isNotEmpty())
        assertEquals("sk-typed-by-user", keyDrafts.last())
        assertTrue("草稿里不得出现纯空白（原型的 \" \" 占位）或空串", keyDrafts.all { it.isNotBlank() })
        // 草稿回流后组头必须翻成「已配置」
        rule.onNodeWithText(text(R.string.home7_form_key_configured)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_form_key_pending)).assertDoesNotExist()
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

    /**
     * 保存进行中：按钮文案说明「此刻在保存」、自身禁用，输入框一并只读。
     *
     * How it breaks red：去掉 `ProviderFormContent` 里的 `enabled = !saving` 透传
     * ⇒ 保存按钮可点、输入框可编辑；去掉文案切换 ⇒ 找不到「保存中…」。
     */
    @Test
    fun `saving state reads as in progress and locks the whole form`() {
        val editor = ProviderEditorState.Editing(originalId = providerId, draft = draft(), apiKeyDraft = "", saving = true)
        rule.setContent {
            LoveBrainTheme { HomeProvidersPage(state = HomeUiState(providerEditor = editor), onIntent = { intents += it }) }
        }
        rule.waitForIdle()

        val save = rule.onNodeWithTag(HomeTags.SAVE_PROVIDER).assertIsDisplayed()
        assertTrue(
            "保存中按钮文案应说明进行时，实际：${save.text()}",
            save.text().contains(text(R.string.home7_form_saving))
        )
        assertTrue("保存中按钮必须禁用", save.fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))

        // `home7_key_field` 挂在 LbFieldInput 外层 Box 上，`Disabled` 语义由内层 BasicTextField 给出；
        // 尾部的 Key 显隐钮保存中同样禁用，按「既禁用又可编辑」把输入框单独钉出来。
        rule.onNodeWithTag(HomeTags.KEY_FIELD).performScrollTo()
        rule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText) and
                hasAnyAncestor(hasTestTag(HomeTags.KEY_FIELD)),
            useUnmergedTree = true
        ).assertCountEquals(1)
        // 禁用的按钮不响应点击：连点保存不得再派发 SaveProvider
        save.performClick()
        rule.waitForIdle()
        assertTrue(intents.none { it is HomeIntent.SaveProvider })
    }

    @Test
    fun `an idle form keeps the save button enabled with the normal label`() {
        mount(originalId = providerId)
        val save = rule.onNodeWithTag(HomeTags.SAVE_PROVIDER).assertIsDisplayed()
        assertTrue(
            "非保存态应显示常规文案，实际：${save.text()}",
            save.text().contains(text(R.string.home7_form_save_changes))
        )
        assertFalse("非保存态按钮不得禁用", save.fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))
    }

    // ═══════════ 加密存储降级必须对用户可见 ═══════════

    /**
     * How it breaks red：删掉 `ProviderFormContent` 里的 `if (state.providers.storageDegraded)`
     * ⇒ 在降级机上填 Key 的用户永远不知道「这个 Key 重启就没」。
     */
    @Test
    fun `the form warns when secure storage is degraded`() {
        val editor = ProviderEditorState.Editing(originalId = providerId, draft = draft(), apiKeyDraft = "")
        rule.setContent {
            LoveBrainTheme {
                HomeProvidersPage(
                    state = HomeUiState(
                        providerEditor = editor,
                        providers = ProviderSnapshot(storageDegraded = true)
                    ),
                    onIntent = { intents += it }
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag(HomeTags.STORAGE_DEGRADED).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(text(R.string.home7_provider_storage_degraded_title)).assertIsDisplayed()
    }

    @Test
    fun `the provider list warns when secure storage is degraded`() {
        rule.setContent {
            LoveBrainTheme {
                HomeProvidersPage(
                    state = HomeUiState(providers = ProviderSnapshot(storageDegraded = true)),
                    onIntent = { intents += it }
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag(HomeTags.STORAGE_DEGRADED).assertIsDisplayed()
    }

    @Test
    fun `no warning is shown while secure storage is healthy`() {
        mount(originalId = providerId)
        rule.onNodeWithTag(HomeTags.STORAGE_DEGRADED).assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.text(): String =
        fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
}
