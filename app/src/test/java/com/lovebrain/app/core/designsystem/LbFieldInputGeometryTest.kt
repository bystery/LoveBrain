package com.lovebrain.app.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.testing.UiProbeApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * [LbFieldInput] 的几何不变量，用 NATIVE 图形模式量真实字体度量（Roboto + NotoSansCJK）。
 *
 * 只断言对所有字体都成立的不变量，不写死像素值：
 * 空 / 英文两态行盒等高；拉丁与数字的光标贴字形、不撑到 lineHeight（142 的 `Trim.Both` 行为）；
 * 中文态行高由字体决定，只断言「不缩、不裁、光标 = 行盒、混排不额外加高」；多行框首行贴顶，行数变化只向下生长。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LbFieldInputGeometryTest {
    @get:Rule
    val rule = createComposeRule()

    private val placeholder = "占位文字"

    /** 挂载点自身的标签：量「文本节点相对输入框」的位置时不依赖屏上绝对坐标。 */
    private val fieldTag = "field_under_test"

    private fun mount(maxLines: Int, modifier: Modifier = Modifier) {
        rule.setContent {
            LoveBrainTheme {
                var value by remember { mutableStateOf("") }
                Column(Modifier.fillMaxWidth()) {
                    LbFieldInput(value, { value = it }, placeholder, modifier.testTag(fieldTag), maxLines = maxLines)
                }
            }
        }
        rule.waitForIdle()
    }

    /** 可编辑节点：`LbFieldInput` 的定位约定是 `contentDescription == placeholder`。 */
    private fun editable() = rule.onNodeWithContentDescription(placeholder)
    private fun editableBounds(): Rect = editable().fetchSemanticsNode().boundsInRoot

    /** 可编辑节点顶边相对挂载点顶边的偏移。 */
    private fun topInset(): Float {
        val field = rule.onNodeWithTag(fieldTag).fetchSemanticsNode().boundsInRoot
        return editableBounds().top - field.top
    }

    private fun type(text: String) {
        editable().performTextInput(text)
        rule.waitForIdle()
    }

    /** 把当前文本整体换成 [text]：与 [type] 不同，不保留已有内容。 */
    private fun replaceWith(text: String) {
        editable().performTextReplacement(text)
        rule.waitForIdle()
    }
    private fun layoutOf(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        editable().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    @Test
    fun `single line field keeps one text box from empty to latin`() {
        mount(maxLines = 1)
        val empty = editableBounds()
        assertTrue("空态也必须有可见行高", empty.height > 0f)

        type("Abc")
        val latin = editableBounds()

        assertEquals("空 -> 英文不得改变文本节点高度", empty.height, latin.height, 1f)
        assertEquals("输入时文本节点不得上下移动", empty.top, latin.top, 1f)
    }

    /**
     * 142 契约：单行有字段落的行盒走 Compose 默认 `Trim.Both`，光标（getLineTop..getLineBottom）因此贴着字形。
     * `Trim.None` 会把行盒撑满 lineHeight——那正是「光标比数字高」的根因。
     *
     * 前三条断言「光标 = 行盒」在两种 Trim 下都成立，守的是「单行框没有纵向裁切」；
     * 真正区分两种 Trim 的是最后一条：拉丁 / 数字的字形高低于 lineHeight，`Trim.None` 下光标会撑到 lineHeight 而变红。
     */
    private fun assertCursorHugsGlyphs(text: String) {
        mount(maxLines = 1)
        type(text)
        val layout = layoutOf()
        val cursor = layout.getCursorRect(layout.layoutInput.text.text.length)
        assertEquals("「$text」单行框只许有一行", 1, layout.lineCount)
        assertEquals("「$text」光标顶边必须贴行盒顶", layout.getLineTop(0), cursor.top, 1f)
        assertEquals("「$text」光标底边必须贴行盒底", layout.getLineBottom(0), cursor.bottom, 1f)
        assertEquals("「$text」文本节点必须装得下整行", layout.getLineBottom(0), editableBounds().height, 1f)
        val lineHeightPx = with(rule.density) { layout.layoutInput.style.lineHeight.toPx() }
        assertTrue(
            "「$text」光标高(${cursor.height})必须贴字形，不得撑到 lineHeight($lineHeightPx)",
            cursor.height < lineHeightPx - 1f
        )
    }

    // 每种输入各成一条用例：Compose 测试规则禁止同一用例内二次 setContent，多态不能在一个用例里循环挂载。

    @Test
    fun `cursor hugs the glyphs for latin text`() = assertCursorHugsGlyphs("Abc")

    @Test
    fun `cursor hugs the glyphs for digits`() = assertCursorHugsGlyphs("1234567890")

    /**
     * 中文字体（NotoSansCJK）的原生行高高于 lineHeight，库对这种段落不套行高（字节码 `chooseHeight`：
     * 字体原生高 > lineHeight 时首行即 return），所以中文行盒本就贴字形，`Trim` 对它不起作用——
     * 「低于 lineHeight」的守卫在这里会误红，不能套用。
     *
     * 守的是另一条不变量：含中文的行盒只由中文字体决定。纯中文与中英混排的行盒必须等高、光标恒等于行盒；
     * 任何给拉丁部分单独加行高余量的样式，都会让混排行盒高过纯中文而变红。
     */
    @Test
    fun `cursor hugs the glyphs for cjk and mixed text`() {
        mount(maxLines = 1)
        type("你好")
        val cjkLayout = layoutOf()
        val cjk = cjkLayout.getCursorRect(cjkLayout.layoutInput.text.text.length)
        assertEquals("「你好」单行框只许有一行", 1, cjkLayout.lineCount)
        assertEquals("「你好」光标顶边必须贴行盒顶", cjkLayout.getLineTop(0), cjk.top, 1f)
        assertEquals("「你好」光标底边必须贴行盒底", cjkLayout.getLineBottom(0), cjk.bottom, 1f)

        // 同一节点上追加拉丁字符再量（不能二次 setContent）：中英混排的行盒不得比纯中文高
        type("Abc")
        val mixedLayout = layoutOf()
        val mixed = mixedLayout.getCursorRect(mixedLayout.layoutInput.text.text.length)
        assertEquals("「你好Abc」单行框只许有一行", 1, mixedLayout.lineCount)
        assertEquals("中英混排的行盒不得比纯中文高（拉丁部分不许被额外加行高余量）", cjk.height, mixed.height, 1f)
        assertEquals("「你好Abc」光标顶边必须贴行盒顶", mixedLayout.getLineTop(0), mixed.top, 1f)
        assertEquals("「你好Abc」光标底边必须贴行盒底", mixedLayout.getLineBottom(0), mixed.bottom, 1f)
    }

    @Test
    fun `cjk text is never squeezed below its natural line height`() {
        mount(maxLines = 1)
        type("Abc")
        val latin = editableBounds().height

        // 同一用例内不能二次 setContent：同一个节点上把英文换成中文再量
        replaceWith("你好")
        val cjk = editableBounds()
        // 字体自然行高高于 lineHeight 时行盒只会变高，不会被压回 lineHeight（否则文字上下被裁）。
        assertTrue("中文行盒不得被压得比英文矮", cjk.height >= latin - 1f)
        assertTrue("中文文本节点必须装得下整行", cjk.height >= layoutOf().getLineBottom(0) - 1f)
    }

    @Test
    fun `multi line field grows with its content`() {
        mount(maxLines = 3)
        val empty = editableBounds()
        assertTrue("多行框空态也必须有可见行高", empty.height > 0f)

        type("Abc")
        val oneLine = editableBounds()
        assertEquals("单行内容不得撑高多行框", empty.height, oneLine.height, 1f)

        type("\nSecond line")
        val twoLines = editableBounds()
        assertTrue("第二行必须把文本节点撑高", twoLines.height > oneLine.height)
        assertEquals("长高不得改变宽度", oneLine.width, twoLines.width, 1f)
    }

    /**
     * 多行框有对称上内边距：首行贴内边距顶，行数增加只向下生长，首行一动不动。
     */
    @Test
    fun `multi line field keeps its first line pinned to the top as lines are added`() {
        mount(maxLines = 3)
        type("Abc")
        val oneLine = topInset()

        type("\nSecond line")
        assertEquals("第二行不得让首行上下移动", oneLine, topInset(), 1f)
        // 贴顶意味着文字块上方只剩容器自己的对称上内边距，不再悬在剩余高度正中
        val symmetricPaddingPx = with(rule.density) { 10.dp.toPx() }
        assertTrue(
            "多行框首行应保留对称上内边距且不悬空（偏移=$oneLine, 上内边距=$symmetricPaddingPx）",
            oneLine >= symmetricPaddingPx - 1f && oneLine < symmetricPaddingPx + editableBounds().height
        )
    }

    /**
     * 被调用方撑高的多行框（知识库表单的 62dp / 120dp textarea）：
     * 外层最小/固定高度必须透传到带边框内框，文字与光标保持对称上下内边距、不贴上边框也不悬空。
     */
    @Test
    fun `a multi line field stretched taller keeps its first line at the top`() {
        mount(maxLines = 5, modifier = Modifier.heightIn(min = 62.dp))
        val empty = editableBounds()
        val field = rule.onNodeWithTag(fieldTag).fetchSemanticsNode().boundsInRoot
        assertTrue("夹具前提：挂载点必须比一行文字高，否则量不出悬空", field.height > empty.height + 1f)

        val symmetricPaddingPx = with(rule.density) { 10.dp.toPx() }
        val emptyInset = topInset()
        assertEquals(
            "撑高多行框空态首行应落在对称上内边距处，不得贴顶边也不得居中悬空",
            symmetricPaddingPx,
            emptyInset,
            1.5f
        )

        type("Abc")
        assertEquals("输入不得让首行上下移动", emptyInset, topInset(), 1f)

        type("\nSecond line")
        assertEquals("换行不得让首行上下移动", emptyInset, topInset(), 1f)
    }

    @Test
    fun `single line field stays vertically centered inside its bordered box`() {
        mount(maxLines = 1)
        type("Abc")
        val field = rule.onNodeWithTag(fieldTag).fetchSemanticsNode().boundsInRoot
        val editable = editableBounds()
        val topGap = editable.top - field.top
        val bottomGap = field.bottom - editable.bottom
        assertEquals("外层触控高度保持 48dp", with(rule.density) { 48.dp.toPx() }, field.height, 1f)
        assertTrue("单行文字不得贴顶边（topGap=$topGap）", topGap > with(rule.density) { 8.dp.toPx() })
        assertEquals("单行文字必须在容器内严格垂直居中", topGap, bottomGap, 1.5f)
    }

    @Test
    fun `multi line field propagates tall external height to the bordered inner box with symmetric padding`() {
        mount(maxLines = 5, modifier = Modifier.heightIn(min = 120.dp))
        type("Abc")
        val field = rule.onNodeWithTag(fieldTag).fetchSemanticsNode().boundsInRoot
        val editable = editableBounds()
        val expectedMinPx = with(rule.density) { 120.dp.toPx() }
        val topGap = editable.top - field.top
        val bottomGap = field.bottom - editable.bottom

        assertTrue("外层 120dp 最小高度必须生效（actual=${field.height}）", field.height >= expectedMinPx - 1f)
        assertEquals("多行框文字与光标距上边框应为对称 10dp 内边距", with(rule.density) { 10.dp.toPx() }, topGap, 1.5f)
        // 首行贴顶、行数只向下生长：被外力撑高的多行框里，一行文字之下是整段剩余空白，
        // 不再是「上下各 10dp、框随内容收缩」的旧居中版式
        assertEquals(
            "多行框底部留白应填满剩余空间",
            field.height - topGap - editable.height,
            bottomGap, 1.5f
        )
        assertTrue("多行框底部留白应大于对称内边距（框确实被撑高了）", bottomGap > with(rule.density) { 10.dp.toPx() })
        assertTrue("多行框不应把首行垂直居中悬空（topGap=$topGap, bottomGap=$bottomGap）", abs(topGap - with(rule.density) { 10.dp.toPx() }) <= 1.5f)
    }
}
