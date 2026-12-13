package com.lovebrain.app.ui.knowledge

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import io.mockk.mockk
import java.time.LocalDate
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 知识库表单的**渲染层**回归：把 [KnowledgeFormUxTest] 里只有源码形状判据的几条规则真正画出来验证。
 *
 * 这里每一件都是 B-KB-1 / W-KB-3 漏出去的那类缺陷——源码里「看起来接上了」，语义树里却不是那回事：
 * 锁定是不是真的让输入框带上了 Disabled、页脚错误是不是不滚动就可见、红字是不是边敲边给。
 *
 * 两棵语义树都要用：抽屉面板自身可点，**合并树**里整个抽屉是一个节点（取它的边界）；
 * 正文里的输入框、按钮、错误行只能在**未合并树**里逐个找到。
 *
 * 关于「读屏点击」的判据：Compose 1.6.8 的 `clickable(enabled = false)` **仍然**发布语义 `OnClick`
 * （`ClickableSemanticsNode.applySemantics$1` 无条件回调），真正拦住无障碍的是节点上的 `Disabled`——
 * 无障碍代理发布 `ACTION_CLICK` 前先查它。所以这里断言的是 Disabled 语义，而不是「语义动作不触发」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class KnowledgeFormRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private val disabled = SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled)
    private val enabled = SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled)

    private val detail = PersonDetail(summary = PersonSummary(id = PersonId("p1"), name = "小鹿", bio = "安静"))

    /** 人格观察表单的 5 个输入框占位符（`LbFieldInput` 把占位符放进 contentDescription，这是设计系统的定位约定）。 */
    private val observationFields = listOf(
        "例如：外冷内热", "例如：慢热但真诚", "简短概括 TA 的特质", "详细描述对方性格与互动感受", "给自己的相处提示"
    )

    /** 以 [tag] 的抽屉为祖先限定正文里的节点（未合并树里抽屉面板是正文各节点的祖先）。 */
    private fun inSheet(tag: String, matcher: SemanticsMatcher): SemanticsMatcher =
        matcher and hasAnyAncestor(hasTestTag(tag))

    /** [tag] 抽屉里一颗带 [text] 文字的按钮：文字节点自身不可点，可点的是含这行字的那颗。 */
    private fun button(tag: String, text: String): SemanticsMatcher =
        inSheet(tag, hasClickAction() and hasAnyDescendant(hasText(text)))

    /** [tag] 抽屉里 contentDescription 恰为 [description] 的节点：`LbFieldInput` 的占位符、`PressScaleBox` 的读屏标签、月历日期格的 ISO 日期都走这里。 */
    private fun field(tag: String, description: String): SemanticsMatcher =
        inSheet(tag, hasContentDescription(description))

    private fun mountContentEditor(saving: MutableState<Boolean>) {
        rule.setContent {
            LoveBrainTheme {
                ContentEditorSheet(
                    kind = ContentEditorKind.OBSERVATION,
                    detail = detail,
                    saving = saving.value,
                    onSave = {},
                    onDismiss = {}
                )
            }
        }
        rule.waitForIdle()
    }

    private fun mountSupplement(saving: MutableState<Boolean>) {
        rule.setContent {
            LoveBrainTheme {
                SupplementSheet(
                    personId = PersonId("p1"),
                    supplementId = "sup_1",
                    existing = null,
                    saving = saving.value,
                    callbacks = SupplementCallbacks(onSave = {}, onDelete = {}, onDismiss = {})
                )
            }
        }
        rule.waitForIdle()
    }

    // ———————————————— 保存锁定：Disabled 语义（B-KB-1） ————————————————

    /**
     * 保存期间：正文里的每一个输入框与操作钮都必须带 `Disabled` 语义。
     *
     * How it breaks red：给任意一个 `LbFieldInput` 去掉 `enabled = !saving` ⇒ 那个输入框不带 Disabled，
     * 「仍可编辑 = 0」变红；去掉 `SecondaryButton` / 删除钮的 `enabled` ⇒ 「仍可点 = 0」变红。
     * 旧实现的锁定层是滚动列的**兄弟**节点，对底下的表单毫无作用——这条用例正是为它而写。
     */
    @Test
    fun `saving marks every input and action in the content editor body as disabled`() {
        mountContentEditor(mutableStateOf(true))

        observationFields.forEach {
            rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, it), useUnmergedTree = true).assert(disabled)
        }
        rule.onNode(button(KnowledgeTags.CONTENT_EDITOR, "+ 添加观察小项"), useUnmergedTree = true).assert(disabled)
        // 反向：抽屉之下不得留下任何仍可编辑的节点，也不得留下任何仍可点的节点——
        // 输入框的 SetText 走 BasicTextField 自己的 enabled，按钮与关闭钮走 clickable 的 enabled
        val sheet = hasTestTag(KnowledgeTags.CONTENT_EDITOR)
        rule.onAllNodes(hasSetTextAction() and enabled and hasAnyAncestor(sheet), useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodes(hasClickAction() and enabled and hasAnyAncestor(sheet), useUnmergedTree = true).assertCountEquals(0)
    }

    /** 对照：非保存态下正文里的输入框全都可编辑、按钮可点，证明上面的 Disabled 不是恒真的。 */
    @Test
    fun `an idle content editor keeps its fields enabled and editable`() {
        mountContentEditor(mutableStateOf(false))

        observationFields.forEach {
            rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, it), useUnmergedTree = true).assert(enabled)
        }
        rule.onNode(button(KnowledgeTags.CONTENT_EDITOR, "+ 添加观察小项"), useUnmergedTree = true).assert(enabled)
        val sheet = hasTestTag(KnowledgeTags.CONTENT_EDITOR)
        rule.onAllNodes(hasSetTextAction() and hasAnyAncestor(sheet), useUnmergedTree = true).assertCountEquals(observationFields.size)
        rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, "例如：外冷内热"), useUnmergedTree = true).performTextReplacement("改")
    }

    /**
     * 禁用是动真格的：ui-test 的文本输入先 `assert(isEnabled())`，对禁用框输入必须当场失败。
     * 这证明硬件键盘 / 无障碍改值的入口在保存期间确实关着，而不是只有外观变灰。
     */
    @Test
    fun `a disabled field rejects text input while saving`() {
        mountContentEditor(mutableStateOf(true))

        val attempt = runCatching {
            rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, "例如：外冷内热"), useUnmergedTree = true).performTextReplacement("改")
        }
        assertTrue("对禁用输入框输入必须失败，实际成功了", attempt.isFailure)
        assertTrue(
            "失败原因应是「节点已禁用」的断言，实际：${attempt.exceptionOrNull()}",
            attempt.exceptionOrNull() is AssertionError
        )
    }

    /**
     * 保存期间抽屉不塌缩：正文保持组合，抽屉高度前后一致。
     * 原缺陷：`if (saving) return` 把表单整张移出组合 ⇒ 滚动区塌成 0 高、抽屉缩一下、失败后光标位置全丢。
     */
    @Test
    fun `the sheet keeps its height while saving because the form stays composed`() {
        val saving = mutableStateOf(false)
        mountContentEditor(saving)
        val before = rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).fetchSemanticsNode().boundsInRoot
        assertTrue("夹具前提：抽屉必须真的撑开了（高于 0）", before.height > 0f)

        rule.runOnIdle { saving.value = true }
        rule.waitForIdle()
        val during = rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).fetchSemanticsNode().boundsInRoot

        assertTrue("保存中抽屉高度变了：before=$before during=$during", abs(before.height - during.height) <= 1f)
        // 正文仍在组合里：输入框还找得到（只是禁用了），没有被整张拿走
        rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, "例如：外冷内热"), useUnmergedTree = true)
            .assertIsDisplayed().assert(disabled)
    }

    /** 解锁后一切恢复：锁定不是单向的，保存失败回来还能接着改。 */
    @Test
    fun `everything unlocks again once saving finishes`() {
        val saving = mutableStateOf(true)
        mountContentEditor(saving)
        observationFields.forEach {
            rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, it), useUnmergedTree = true).assert(disabled)
        }

        rule.runOnIdle { saving.value = false }
        rule.waitForIdle()
        observationFields.forEach {
            rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, it), useUnmergedTree = true).assert(enabled)
        }
        rule.onNode(button(KnowledgeTags.CONTENT_EDITOR, "+ 添加观察小项"), useUnmergedTree = true).assert(enabled)
        rule.onNode(field(KnowledgeTags.CONTENT_EDITOR, "例如：外冷内热"), useUnmergedTree = true).performTextReplacement("改")
    }

    /**
     * 补充互动的内联月历在保存期间同样全锁：翻月、选日、手输日期都带 Disabled。
     *
     * 夹具按真实路径走：先在空闲态展开月历（保存期间「选日期」自己就是禁用的，点不开），再切到保存。
     * How it breaks red：去掉 `InlineDatePickerPanel` 里任一 `enabled` 透传 ⇒ 「仍可点 = 0」或手输框那条变红。
     */
    @Test
    fun `saving disables the inline date picker of the supplement sheet`() {
        val saving = mutableStateOf(false)
        mountSupplement(saving)
        val supplement = KnowledgeTags.SUPPLEMENT_SHEET
        rule.onNode(button(supplement, "选日期"), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        // 夹具前提：月历必须真的展开了——「上个月」在树里（取不到节点即抛）
        rule.onNode(field(supplement, "上个月"), useUnmergedTree = true).fetchSemanticsNode()

        rule.runOnIdle { saving.value = true }
        rule.waitForIdle()

        rule.onNode(field(supplement, "上个月"), useUnmergedTree = true).assert(disabled)
        rule.onNode(field(supplement, "下个月"), useUnmergedTree = true).assert(disabled)
        rule.onNode(field(supplement, "YYYY-MM-DD"), useUnmergedTree = true).assert(disabled)
        // 今天的日期格（contentDescription 是 ISO 日期）也必须禁用
        rule.onNode(field(supplement, LocalDate.now().toString()), useUnmergedTree = true).assert(disabled)
        // 整个抽屉之下不得留下任何仍可点的节点：翻月钮、整月日期格、四颗快捷芯片一并覆盖
        val sheet = hasTestTag(supplement)
        rule.onAllNodes(hasClickAction() and enabled and hasAnyAncestor(sheet), useUnmergedTree = true).assertCountEquals(0)
    }

    // ———————————————— 页脚错误：不滚动即可见（W-KB-3） ————————————————

    /** 人物编辑器保存失败：页脚红字直接在屏内，不需要先滚动。 */
    @Test
    fun `a failed person save shows its error in the footer without scrolling`() {
        rule.setContent {
            LoveBrainTheme {
                CompositionLocalProvider(LocalPrivateMediaStore provides mockk<PrivateMediaStorePort>(relaxed = true)) {
                    PersonEditorSheet(
                        editor = EditorState.New(),
                        save = SaveStatus.Failed("磁盘已满"),
                        showDiscardConfirm = false,
                        saving = false,
                        callbacks = EditorCallbacks(dispatch = {}, onPhotoStaged = {})
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).assertIsDisplayed()
        // 合并树里整张抽屉是一个节点、含所有子孙文字：红字必须按「错误行的后代」在未合并树里精确命中
        rule.onNode(hasText("磁盘已满") and hasAnyAncestor(hasTestTag(KnowledgeTags.EDITOR_ERROR)), useUnmergedTree = true).assertIsDisplayed()
    }

    /**
     * 补充互动手输非法日期：页脚立刻报错，改正后消失。
     * How it breaks red：去掉 `error = error ?: dateError` 的回退 ⇒ 手输时页脚不出红字；
     * 让 `supplementDateInputError` 对合法日期也报错 ⇒ 改正后红字不消失。
     */
    @Test
    fun `an invalid typed date shows a footer error that clears once corrected`() {
        mountSupplement(mutableStateOf(false))
        val supplement = KnowledgeTags.SUPPLEMENT_SHEET
        rule.onNode(button(supplement, "选日期"), useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_ERROR, useUnmergedTree = true).assertDoesNotExist()

        val manual = rule.onNode(field(supplement, "YYYY-MM-DD"), useUnmergedTree = true)
        manual.performTextReplacement("2026-13-40")
        rule.waitForIdle()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_ERROR, useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText(SUPPLEMENT_DATE_ERROR) and hasAnyAncestor(hasTestTag(KnowledgeTags.SUPPLEMENT_ERROR)), useUnmergedTree = true)
            .assertIsDisplayed()

        manual.performTextReplacement("2026-12-06")
        rule.waitForIdle()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_ERROR, useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * 年龄即时校验：输入 130 页脚立刻报错，改成 25 消失——不用等按保存。
     * 意图回流成状态：与 `KnowledgeViewModel` 的 `UpdateDraft` 分支同语义，草稿才会真的改。
     *
     * 覆盖边界：这里验的是**页脚文案**的即时出现与消失。年龄框的红描边是 `LbFieldVisualState.Error` 的
     * 绘制结果，语义树里没有对应属性，只能靠截图像素断言——而边框色是 `animateColorAsState` 过渡、
     * 依赖调色板具体值，在 Robolectric 下无法稳定实跑验证，所以不在这里硬写；
     * `hasError = ageError != null` 的接线由 [KnowledgeFormUxTest] 的源码形状用例钉住。
     * How it breaks red：把 `error = … ?: ageError` 里的 `ageError` 拿掉 ⇒ 输入 130 后页脚不出红字。
     */
    @Test
    fun `an out of range age shows a footer error while typing and clears when fixed`() {
        val editor = mutableStateOf<EditorState>(EditorState.New())
        rule.setContent {
            LoveBrainTheme {
                CompositionLocalProvider(LocalPrivateMediaStore provides mockk<PrivateMediaStorePort>(relaxed = true)) {
                    PersonEditorSheet(
                        editor = editor.value,
                        save = SaveStatus.Idle,
                        showDiscardConfirm = false,
                        saving = false,
                        callbacks = EditorCallbacks(
                            dispatch = { intent ->
                                (intent as? KnowledgeIntent.UpdateDraft)?.let { editor.value = EditorState.New(it.draft, touched = true) }
                            },
                            onPhotoStaged = {}
                        )
                    )
                }
            }
        }
        rule.waitForIdle()

        val editorTag = KnowledgeTags.EDITOR_SHEET
        val age = rule.onNode(field(editorTag, "年龄，例如 24"), useUnmergedTree = true)
        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).assertDoesNotExist()

        age.performScrollTo().performTextReplacement("130")
        rule.waitForIdle()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText(ageInputError("130")!!) and hasAnyAncestor(hasTestTag(KnowledgeTags.EDITOR_ERROR)), useUnmergedTree = true)
            .assertIsDisplayed()

        age.performTextReplacement("25")
        rule.waitForIdle()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).assertDoesNotExist()
    }
}
