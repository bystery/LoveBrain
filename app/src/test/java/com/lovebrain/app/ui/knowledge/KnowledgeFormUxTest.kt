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

    // ———————————————— F3：日期即时校验 ————————————————

    @Test
    fun `date input error fires only for a non-empty unparseable value`() {
        assertNull("合法日期", supplementDateInputError("2026-12-06"))
        assertNull("两侧空白不影响", supplementDateInputError("  2026-12-06 "))
        assertNull("空串是清空重敲的中间态，此刻不报", supplementDateInputError(""))
        assertNull("纯空白同理", supplementDateInputError("   "))
        assertEquals(SUPPLEMENT_DATE_ERROR, supplementDateInputError("2026-13-40"))
        assertEquals(SUPPLEMENT_DATE_ERROR, supplementDateInputError("昨天"))
        assertEquals(SUPPLEMENT_DATE_ERROR, supplementDateInputError("2026-12"))
    }

    /**
     * 保存与输入共用同一条文案：否则用户会在输入时看到一句、按保存后又换成另一句。
     * 判据取形状——保存分支必须引用常量，而不是再抄一遍字面量。
     */
    @Test
    fun `save path reuses the same date error text as the typing path`() {
        val sheet = source("ui/knowledge/SupplementSheet.kt")
        assertTrue("保存分支必须引用 SUPPLEMENT_DATE_ERROR", sheet.contains("cleanedDate.isEmpty() -> error = SUPPLEMENT_DATE_ERROR"))
        assertEquals(
            "日期文案字面量只能出现一次（常量定义处）",
            1, Regex("\"请选择有效的发生日期（YYYY-MM-DD）。\"").findAll(sheet).count()
        )
    }

    /** 手输框必须带 hasError，且由派生的 dateError 驱动——不再靠按保存才暴露。 */
    @Test
    fun `manual date field reports an invalid value through hasError`() {
        val sheet = source("ui/knowledge/SupplementSheet.kt")
        assertTrue("dateError 必须由 supplementDateInputError 从当前输入算出",
            sheet.contains("val dateError = supplementDateInputError(date)"))
        val call = sheet.substring(sheet.indexOf("InlineDatePickerPanel("))
        assertTrue("调用点必须把错误传给面板", hasNamedArg(argsOf(call, "InlineDatePickerPanel("), "hasError"))
        val panel = sheet.substring(sheet.indexOf("private fun InlineDatePickerPanel("))
        val field = argsOf(panel, "LbFieldInput(")
        assertTrue("手输框必须带 hasError", hasNamedArg(field, "hasError"))
        assertTrue("页脚错误必须回退到 dateError", sheet.contains("error = error ?: dateError"))
    }

    // ———————————————— F4：保存期间表单不得被移出组合 ————————————————

    /**
     * 内容编辑器原先用 `if (saving) return` 禁用表单：滚动区塌成 0 高、抽屉缩一下，
     * 保存失败后输入框重新组合、光标位置全丢。现在必须改成把表单锁住而不是拿走。
     */
    @Test
    fun `content editor locks the form while saving instead of removing it`() {
        val editor = source("ui/knowledge/ContentEditorSheet.kt")
        assertFalse("不得再用 return 把表单移出组合来禁用", editor.contains("if (saving) return@KnowledgeSheet"))
        assertTrue("必须把 saving 交给 contentLocked", hasNamedArg(argsOf(editor, "KnowledgeSheet("), "contentLocked"))
    }

    /** 锁定层必须真的拦住触摸并藏起读屏语义，否则「锁住」只是句空话。 */
    @Test
    fun `sheet content lock swallows pointers and hides semantics`() {
        val sheet = source("ui/knowledge/KnowledgeSheet.kt")
        val lockAt = sheet.indexOf("if (contentLocked) {")
        assertTrue("正文必须保留组合：锁定层只在 contentLocked 为真时叠加", lockAt >= 0)
        val lock = sheet.substring(lockAt, (lockAt + 600).coerceAtMost(sheet.length))
        assertTrue("锁定层要铺满正文", lock.contains("matchParentSize()"))
        assertTrue("锁定层要对读屏隐藏底下的表单", lock.contains("clearAndSetSemantics"))
        assertTrue("锁定层要吞掉指针事件", lock.contains("PointerEventPass.Initial"))
        // 锁定层叠在正文之上、页脚之前：正文 content() 仍在它之前被组合，没有被跳过
        val contentAt = sheet.indexOf("content()")
        assertTrue("正文必须先于锁定层组合", contentAt in 0 until lockAt)
    }

    /** 其余表单不传 contentLocked 时默认不锁：它们的禁用仍由各自的 `enabled = !saving` 负责。 */
    @Test
    fun `content lock is opt-in and off by default`() {
        val sheet = source("ui/knowledge/KnowledgeSheet.kt")
        val params = argsOf(sheet, "fun KnowledgeSheet(")
        assertTrue("contentLocked 必须是可选参数且默认关闭", params.contains("contentLocked: Boolean = false"))
        listOf(
            "ui/knowledge/PersonEditorSheet.kt",
            "ui/knowledge/SupplementSheet.kt",
            "ui/knowledge/PersonManageSheet.kt",
            "ui/knowledge/TransferSheet.kt"
        ).forEach { path ->
            val call = argsOf(source(path), "KnowledgeSheet(")
            assertFalse("$path 未接入锁定层，不得传 contentLocked", hasNamedArg(call, "contentLocked"))
        }
    }

    // ———————————————— F5：导入导出进行中要有可见反馈 ————————————————

    @Test
    fun `transfer row shows a busy label only while its own stage is running`() {
        // 自己进行中：换成进行中文案
        assertEquals("正在导出…", transferRowTitle("导出全部人物", TransferStage.EXPORTING, TransferStage.EXPORTING))
        assertEquals("正在读取备份…", transferRowTitle("导入知识库", TransferStage.READING, TransferStage.READING))
        // 被另一行连带禁用：保留原标题，用户才知道灰掉的是哪一项
        assertEquals("导入知识库", transferRowTitle("导入知识库", TransferStage.EXPORTING, TransferStage.READING))
        assertEquals("导出全部人物", transferRowTitle("导出全部人物", TransferStage.READING, TransferStage.EXPORTING))
        // 空闲：原标题
        assertEquals("导出这位人物", transferRowTitle("导出这位人物", null, TransferStage.EXPORTING))
    }

    @Test
    fun `transfer stage maps the busy flags and rejects a broken state machine`() {
        assertNull(transferStage(exporting = false, importing = false, applying = false))
        assertEquals(TransferStage.EXPORTING, transferStage(exporting = true, importing = false, applying = false))
        assertEquals(TransferStage.READING, transferStage(exporting = false, importing = true, applying = false))
        assertEquals(TransferStage.IMPORTING, transferStage(exporting = false, importing = false, applying = true))
        val broken = runCatching { transferStage(exporting = true, importing = true, applying = false) }
        assertTrue("两个阶段同时为真必须当场失败", broken.isFailure)
        assertTrue(broken.exceptionOrNull() is IllegalArgumentException)
    }

    /** 三步都必须真的接上文案：导入行、导出行、确认导入钮各自引用自己的阶段。 */
    @Test
    fun `every transfer step routes its title through the busy label`() {
        val sheet = source("ui/knowledge/TransferSheet.kt")
        assertTrue("导入行必须接上读取中文案",
            sheet.contains("transferRowTitle(\"导入知识库\", stage, TransferStage.READING)"))
        assertTrue("导出行必须接上导出中文案",
            sheet.contains("transferRowTitle(if (onlyPersonId != null) \"导出这位人物\" else \"导出全部人物\", stage, TransferStage.EXPORTING)"))
        assertTrue("确认导入钮必须接上导入中文案",
            sheet.contains("transferRowTitle(\"导入 \${current.envelope.records.size} 位人物\", stage, TransferStage.IMPORTING)"))
        // 阶段必须由带互斥校验的 transferStage 从三个布尔算出，而不是在组合里手写 when 绕过校验
        assertTrue(sheet.contains("transferStage(exporting = exporting, importing = importing, applying = applying)"))
    }

    // ———————————————— F6：人物卡标签单行省略 ————————————————

    /**
     * 标签最长 20 字，远宽于网格卡 104dp 的名字块。不限行数时长标签会软换行成多行块，
     * 第二枚长标签随即被 34dp 的标签区拦腰裁掉（半行字）。
     * 标签必须单行 + 省略号；宽度由 FlowRow 传入的名字块约束兜住，不需要额外写死最大宽。
     */
    @Test
    fun `poster tags stay on one line and ellipsize instead of wrapping under the clip`() {
        val card = source("ui/knowledge/PersonCard.kt")
        val tag = argsOf(card, "private fun PosterTag(")
        val text = argsOf(card.substring(card.indexOf("private fun PosterTag(")), "Text(")
        assertTrue("标签文字必须单行", hasNamedArg(text, "maxLines") && text.contains("maxLines = 1"))
        assertTrue("超宽标签必须省略而不是硬裁", hasNamedArg(text, "overflow") && text.contains("TextOverflow.Ellipsis"))
        assertFalse("不得写死标签最大宽：三档卡的名字块宽度不同，由 FlowRow 约束兜住", tag.contains("widthIn("))
    }

    /** 标签区仍保持「最多两行、放不下裁掉」的原型口径：修的是单枚标签的换行，不是放开高度上限。 */
    @Test
    fun `tag area keeps its two line cap and clip`() {
        val card = source("ui/knowledge/PersonCard.kt")
        val flow = argsOf(card, "FlowRow(")
        assertTrue(flow.contains("heightIn(max = KnowledgeSpec.TAGS_MAX_HEIGHT)"))
        assertTrue(flow.contains("clipToBounds()"))
        assertTrue("仍是原型里的最多三枚", card.contains("summary.tags.take(3)"))
    }
}
