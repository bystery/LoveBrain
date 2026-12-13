package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.core.testing.SourceScan
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 知识库表单的隐蔽痛点回归：按源码形状钉住「错误画在哪」「输入何时给反馈」这类
 * 渲染层规则。这里不挂 Robolectric——判据都是结构性的，读源码就能断定，
 * 也就不会被动画时钟与语义树合并方式搅浑。
 */
class KnowledgeFormUxTest {

    private fun source(relative: String): String {
        val file = File("src/main/java/com/lovebrain/app/$relative").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/$relative")
        assertTrue("找不到源码：$relative", file.isFile)
        return SourceScan.maskComments(file.readText(Charsets.UTF_8))
    }

    /** [call]（如 `KnowledgeSheet(`）的实参片段：从左括号按配对取到右括号之前。 */
    private fun argsOf(masked: String, call: String): String {
        val open = masked.indexOf(call)
        assertTrue("找不到调用：$call", open >= 0)
        val paren = open + call.length - 1
        return masked.substring(paren + 1, SourceScan.closeIndexOf(masked, paren) - 1)
    }

    private fun hasNamedArg(args: String, name: String): Boolean = Regex("""(^|[,\s])$name\s=""").containsMatchIn(args)

    // ———————————————— F1：表单错误必须落在页脚 ————————————————

    /**
     * 正文是 `verticalScroll` 列表：错误排在正文末尾时，长表单下用户按了保存看不到任何反馈。
     * 判据取形状而非文案：三个表单都必须把错误经 `error =` 交给 [KnowledgeSheet]（页脚不滚动）。
     */
    @Test
    fun `every knowledge form hands its error to the sheet footer instead of the scrolling body`() {
        listOf(
            "ui/knowledge/PersonEditorSheet.kt",
            "ui/knowledge/SupplementSheet.kt",
            "ui/knowledge/ContentEditorSheet.kt"
        ).forEach { path ->
            val args = argsOf(source(path), "KnowledgeSheet(")
            assertTrue("$path 必须把错误交给页脚：error =", hasNamedArg(args, "error"))
            assertTrue("$path 必须给页脚错误一个测试锚点：errorTag =", hasNamedArg(args, "errorTag"))
        }
    }

    /** 页脚错误必须画在 `footer()` 之前：先看到「为什么没保存成」，再看到保存钮。 */
    @Test
    fun `sheet footer draws the error above the save button`() {
        val sheet = source("ui/knowledge/KnowledgeSheet.kt")
        val errorAt = sheet.indexOf("if (error != null) SheetError(")
        assertTrue("页脚必须渲染错误", errorAt >= 0)
        val footerAt = sheet.indexOf("footer()", errorAt)
        assertTrue("找不到 footer() 调用", footerAt > errorAt)
    }

    /** 正文里不得再留一份错误：两处都画会出现两条一样的红字。 */
    @Test
    fun `form bodies no longer render their own error copy`() {
        listOf(
            "ui/knowledge/PersonEditorSheet.kt" to "saveError",
            "ui/knowledge/SupplementSheet.kt" to "error?.let",
            "ui/knowledge/ContentEditorSheet.kt" to "error?.let"
        ).forEach { (path, marker) ->
            assertFalse("$path 正文里仍残留错误渲染：$marker", source(path).contains(marker))
        }
    }

    // ———————————————— F2：年龄即时校验 ————————————————

    @Test
    fun `age input error mirrors the save use case rule`() {
        assertNull("留空是合法的", ageInputError(""))
        assertNull(ageInputError("1"))
        assertNull(ageInputError("120"))
        assertEquals("请输入 1–120 之间的年龄，或留空。", ageInputError("0"))
        assertEquals("请输入 1–120 之间的年龄，或留空。", ageInputError("121"))
        assertEquals("请输入 1–120 之间的年龄，或留空。", ageInputError("999"))
    }

    /** 年龄框必须把错误显式传给输入框（红描边），而不是等按保存才由用例拒绝。 */
    @Test
    fun `age field reports an invalid value through hasError`() {
        val editor = source("ui/knowledge/PersonEditorSheet.kt")
        assertTrue("年龄错误必须由 ageInputError 从草稿算出", editor.contains("val ageError = ageInputError(draft.ageText)"))
        val ageArgs = argsOf(editor.substring(editor.indexOf("PersonEditorFieldLabel(text = \"年龄\")")), "LbFieldInput(")
        assertTrue("年龄输入框必须带 hasError", hasNamedArg(ageArgs, "hasError"))
        assertTrue("hasError 必须取自 ageError", ageArgs.contains("ageError != null"))
    }

    /**
     * 规则只能有一份：输入框的范围与文案必须和 `SavePersonUseCase` 的落库前校验逐字一致，
     * 否则会出现「界面说合法、保存却拒绝」或反过来。
     */
    @Test
    fun `age rule in the editor stays identical to the save use case`() {
        val useCase = source("domain/usecase/UseCases.kt")
        assertTrue(useCase.contains("in 1..120"))
        assertTrue(useCase.contains(ageInputError("0")!!))
        val editor = source("ui/knowledge/PersonEditorSheet.kt")
        assertTrue("输入框校验必须是同一区间", editor.contains("in 1..120"))
    }
}
