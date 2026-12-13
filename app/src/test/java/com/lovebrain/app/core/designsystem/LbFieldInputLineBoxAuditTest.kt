package com.lovebrain.app.core.designsystem

import com.lovebrain.app.core.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * [LbFieldInput] 的行盒不变量：占位与真实文字共用同一行盒样式、由同一个父统一摆放
 * （单行框居中、多行框贴顶），单行框走 Compose 单行分支。任何一条回退都会让光标或首行相对输入框上下跳。
 */
class LbFieldInputLineBoxAuditTest {

    private fun masked(name: String): String {
        val file = File("src/main/java/com/lovebrain/app/core/designsystem/$name")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/core/designsystem/$name")
        return SourceScan.maskComments(file.readText(Charsets.UTF_8))
    }

    /** [LbFieldInput] 函数体（从 `fun LbFieldInput(` 到文件末尾），注释已掩成空格。 */
    private fun field(): String = masked("LbFieldInput.kt").substringAfter("fun LbFieldInput(")

    /** 从 `name(` 的左括号按括号配对取实参片段，返回右括号之后的下标。 */
    private fun callArg(src: String, name: String): String {
        val open = src.indexOf("$name(").let { if (it < 0) error("源码里找不到 $name(") else it + name.length }
        return src.substring(open + 1, SourceScan.closeIndexOf(src, open) - 1)
    }

    @Test
    fun `input line box is center aligned and untrimmed`() {
        val tokens = masked("DesignTokens.kt").replace(" ", "")
        val block = tokens.substringAfter("valInputLineHeight=LineHeightStyle(").substringBefore(")")
        assertTrue("行高余量必须上下均分", block.contains("alignment=LineHeightStyle.Alignment.Center"))
        assertTrue("首末行不得裁剪，否则有字单行比空段落矮", block.contains("trim=LineHeightStyle.Trim.None"))
    }

    @Test
    fun `single line fields take the compose single line branch`() {
        // singleLine 恒 false 会让 maxLines=1 的框走纵向滚动布局，并把 IME 标成 MULTI_LINE。
        assertTrue(Regex("""singleLine\s*=\s*isRow""").containsMatchIn(field()))
        assertFalse(Regex("""singleLine\s*=\s*false""").containsMatchIn(field()))
    }

    @Test
    fun `placeholder and editable text share one line box style`() {
        val field = field()
        val merged = Regex(
            """val\s+fieldTextStyle\s*=\s*textStyle\.merge\(TextStyle\(lineHeightStyle\s*=\s*LoveBrainText\.InputLineHeight\)\)"""
        )
        assertTrue("必须先定义共用的行盒样式", merged.containsMatchIn(field))
        val placeholder = callArg(field, "Text")
        assertTrue("占位必须用共用行盒", placeholder.contains("style = fieldTextStyle"))
        assertTrue(
            "可编辑文本必须用同一个行盒，只换颜色",
            callArg(field, "BasicTextField").contains("textStyle = fieldTextStyle.copy(color = visual.textColor)")
        )
    }

    @Test
    fun `placeholder and editable text are stacked in one box instead of centered separately`() {
        val field = field()
        val boxOpen = field.indexOf("contentAlignment = textAlignment")
        assertTrue("占位与可编辑节点必须由同一个父统一摆放", boxOpen > 0)
        // 父 Box 之后的整段里，子节点不得再各自 align(CenterStart)，否则又是两套独立居中。
        val stacked = field.substring(boxOpen)
        assertFalse(
            "叠放后子节点不得再各自居中",
            Regex("""\.align\(Alignment\.CenterStart\)""").containsMatchIn(stacked)
        )
        assertEquals("占位只许画一次", 1, Regex("""text\s*=\s*placeholder""").findAll(stacked).count())
    }

    @Test
    fun `the shared text alignment is centered for single line fields and top aligned for multi line fields`() {
        val field = field()
        // 对齐只许有一个来源：align 与 contentAlignment 都读同一个值，两处各写一份就会再次分叉。
        assertEquals(
            "单行框整行居中、多行框贴顶",
            1,
            Regex(
                    """val\s+textAlignment\s*=\s*if\s*\(isRow\)\s*Alignment\.CenterStart\s*else\s*Alignment\.TopStart"""
                )
                    .findAll(field)
                    .count()
        )
        assertTrue("行盒在容器里的位置必须读同一个对齐", Regex("""\.align\(textAlignment\)""").containsMatchIn(field))
        assertTrue("行盒内部的对齐必须读同一个对齐", Regex("""contentAlignment\s*=\s*textAlignment""").containsMatchIn(field))
    }

    @Test
    fun `placeholder never exposes a second text node`() {
        // 定位约定：placeholder 只经可编辑节点的 contentDescription 暴露，不再是一个 Text 语义节点。
        assertTrue(callArg(field(), "Text").contains("clearAndSetSemantics"))
        assertTrue(callArg(field(), "BasicTextField").contains("semantics { contentDescription = placeholder }"))
    }

    @Test
    fun `multi line fields keep a single min height source`() {
        // 触控最小高度由最外层 Box 提供；可编辑节点上再叠一份 heightIn 会把文字顶到框顶。
        assertFalse(
            Regex("""Modifier\.heightIn\(min\s*=\s*AppDimens\.TOUCH_TARGET_MIN_DP\.dp\)""").containsMatchIn(callArg(field(), "BasicTextField"))
        )
    }
}
