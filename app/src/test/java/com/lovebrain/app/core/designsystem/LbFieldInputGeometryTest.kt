package com.lovebrain.app.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import com.lovebrain.app.core.testing.UiProbeApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [LbFieldInput] 的几何不变量，用 NATIVE 图形模式量真实字体度量（Roboto + NotoSansCJK）。
 *
 * 只断言对所有字体都成立的不变量，不写死像素值：
 * 空 / 英文两态行盒等高，光标恒贴合整行行盒；中文态行高由字体决定，只断言「不缩、不裁、光标仍在行内」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LbFieldInputGeometryTest {
    @get:Rule
    val rule = createComposeRule()

    private val placeholder = "占位文字"

    private fun mount(maxLines: Int) {
        rule.setContent {
            LoveBrainTheme {
                var value by remember { mutableStateOf("") }
                Column(Modifier.fillMaxWidth()) {
                    LbFieldInput(value, { value = it }, placeholder, maxLines = maxLines)
                }
            }
        }
        rule.waitForIdle()
    }

    /** 可编辑节点：`LbFieldInput` 的定位约定是 `contentDescription == placeholder`。 */
    private fun editable() = rule.onNodeWithContentDescription(placeholder)
    private fun editableBounds() = editable().fetchSemanticsNode().boundsInRoot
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
     * 光标矩形按定义是 getLineTop..getLineBottom；这条守住的是「单行框没有纵向裁切」，
     * 一旦回退成纵向滚动布局，节点比段落矮，光标就会被裁进行盒。
     */
    private fun assertCursorSpansLineBox(text: String) {
        mount(maxLines = 1)
        type(text)
        val layout = layoutOf()
        val cursor = layout.getCursorRect(layout.layoutInput.text.text.length)
        assertEquals("「$text」单行框只许有一行", 1, layout.lineCount)
        assertEquals("「$text」光标顶边必须贴行盒顶", layout.getLineTop(0), cursor.top, 1f)
        assertEquals("「$text」光标底边必须贴行盒底", layout.getLineBottom(0), cursor.bottom, 1f)
        assertEquals("「$text」文本节点必须装得下整行", layout.getLineBottom(0), editableBounds().height, 1f)
    }

    // 每种输入各成一条用例：Compose 测试规则禁止同一用例内二次 setContent，多态不能在一个用例里循环挂载。

    @Test
    fun `cursor spans the whole line box for latin text`() = assertCursorSpansLineBox("Abc")

    @Test
    fun `cursor spans the whole line box for cjk text`() = assertCursorSpansLineBox("你好")

    @Test
    fun `cursor spans the whole line box for mixed text`() = assertCursorSpansLineBox("你好Abc")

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
}
