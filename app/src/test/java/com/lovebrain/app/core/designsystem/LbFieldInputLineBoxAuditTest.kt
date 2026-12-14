package com.lovebrain.app.core.designsystem

import com.lovebrain.app.core.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * [LbFieldInput] 的行盒不变量：占位与真实文字共用同一个样式对象、由同一个父统一摆放
 * （单行框居中、多行框贴顶），单行框走 Compose 单行分支，行盒走 Compose 默认 `Trim.Both`。
 * 任何一条回退都会让光标或首行相对输入框上下跳，或让光标高过数字。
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
    fun `input line box stays on the compose default trim`() {
        // 光标高 ≡ 行盒高（AndroidParagraph.getCursorRect = Rect(x, lineTop, x, lineBottom)）。
        // Trim.None 会把单行有字段落撑到整条 lineHeight，光标因此比数字高；142 从未设过 LineHeightStyle。
        // 注释里提到这两个词是说明契约，不算违规，所以扫的是掩掉注释的整份源码。
        val source = masked("LbFieldInput.kt")
        assertFalse(
            "行盒样式不得被改写：全文件不许出现 lineHeightStyle / LineHeightStyle / Trim.None",
            Regex("""lineHeightStyle|LineHeightStyle|Trim\.None""").containsMatchIn(source)
        )
        assertFalse("设计令牌里不得再出现输入框专用行盒", masked("DesignTokens.kt").contains("InputLineHeight"))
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
        val shared = Regex("""val\s+fieldTextStyle\s*=\s*textStyle\b""")
        assertTrue("必须先定义共用的行盒样式", shared.containsMatchIn(field))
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
    fun `multi line fields keep a single min height source and pad symmetrically inside the bordered box`() {
        // 触控最小高度由最外层 Box 提供并向下传播给内框；可编辑节点上再叠一份 heightIn 会把文字顶到框顶。
        val field = field()
        assertFalse(
            Regex("""Modifier\.heightIn\(min\s*=\s*AppDimens\.TOUCH_TARGET_MIN_DP\.dp\)""").containsMatchIn(callArg(field, "BasicTextField"))
        )
        assertTrue(
            "外层高度/最小高度约束必须透传到带边框内框",
            Regex("""propagateMinConstraints\s*=\s*true""").containsMatchIn(field)
        )
        assertTrue(
            "多行模式内框必须补充对称上下内边距，避免文字与光标紧贴上边框",
            Regex("""vertical\s*=\s*if\s*\(isRow\)\s*0\.dp\s*else\s*10\.dp""").containsMatchIn(field)
        )
    }
}
