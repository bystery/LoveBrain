package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingUsageStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// ══════════════════════════════════════════════════════════════════════════════════════
//  第一层：纯 JVM（不依赖 Robolectric）——决策层纯函数
// ══════════════════════════════════════════════════════════════════════════════════════

/**
 * 顶部花费统计条的**决策层**（142 `UsageStatBarPlanTest` 的移植）。全部是纯函数，
 * 坏实现在这儿撞得最干净：一行放得下却轮播 / 靠裁掉半个数字塞进一行 / 定时器与手指抢同一颗页号。
 */
class UsageStatPlanTest {

    private fun field(name: String, value: String, highlight: Boolean = false) = UsageStatField(name, value, highlight)

    private fun fiveFields() = listOf(
        field("今日", "¥0.123", highlight = true),
        field("本次", "¥0.045"),
        field("首字", "1.2s"),
        field("累计", "37次"),
        field("已统计", "¥4.560")
    )

    /** 一格占多宽的假尺：完全确定性，不依赖字体 */
    private fun fakeWidth(items: List<UsageStatField>, perFieldDp: Float = 60f, gapDp: Float = 12f): Dp {
        val n = if (items.isEmpty()) 0f else perFieldDp * items.size + gapDp * (items.size - 1)
        return Dp(n)
    }

    private fun widthsOf(perFieldPx: Int): (UsageStatField) -> Int? = { perFieldPx }

    // ═══ 1. 分组只用现有字段 ═══

    @Test
    fun `five fields split into whole groups by fallback without inventing a dimension`() {
        val groups = groupUsageStatFields(fiveFields())
        assertEquals(listOf(3, 2), groups.map { it.size })
        assertEquals(fiveFields(), groups.flatten())
    }

    @Test
    fun `empty and short rows are not split`() {
        assertTrue(groupUsageStatFields(emptyList()).isEmpty())
        val three = listOf(field("今日", "—"), field("本次", "—"), field("首字", "0.8s"))
        assertEquals(listOf(three), groupUsageStatFields(three))
    }

    @Test
    fun `width based grouping keeps one group when everything fits`() {
        // 5 格 × 60px + 4 × 12px = 348px；容量 = 视口 − 两侧渐隐 8×2 ⇒ 需 ≥ 364px
        val groups = groupUsageStatFieldsByWidth(fiveFields(), widthsOf(60), viewportPx = 500, gapPx = 12, fadeWidthPx = 8)
        assertEquals(listOf(fiveFields()), groups)
    }

    @Test
    fun `width based grouping starts a new group only when the next field would not fit`() {
        // 容量 = 400 − 16 = 384；整行 348 放得下 ⇒ 一组
        assertEquals(1, groupUsageStatFieldsByWidth(fiveFields(), widthsOf(60), 400, 12, 8).size)
        // 容量 = 300 − 16 = 284；4 格 = 276 放得下，第 5 格 +72 = 348 放不下 ⇒ 4 + 1
        val groups = groupUsageStatFieldsByWidth(fiveFields(), widthsOf(60), 300, 12, 8)
        assertEquals(listOf(4, 1), groups.map { it.size })
        assertEquals(fiveFields(), groups.flatten())
    }

    @Test
    fun `a field wider than the viewport still gets its own group instead of being dropped`() {
        // 单格 900px > 容量 284px：它独占一组，不被丢弃、不被拆开
        val groups = groupUsageStatFieldsByWidth(fiveFields(), widthsOf(900), 300, 12, 8)
        assertEquals(5, groups.size)
        assertEquals(fiveFields(), groups.flatten())
    }

    @Test
    fun `an unmeasured field falls back to the three-per-group cut`() {
        val partiallyMeasured: (UsageStatField) -> Int? = { if (it.label == "首字") null else 60 }
        val groups = groupUsageStatFieldsByWidth(fiveFields(), partiallyMeasured, 500, 12, 8)
        assertEquals(listOf(3, 2), groups.map { it.size })
    }

    // ═══ 2. 一行放得下就不轮播 ═══

    @Test
    fun `the layout does not rotate when every group fits on one line`() {
        val layout = planUsageStatLayout(listOf(fiveFields()), { fakeWidth(it) }, availableWidth = 500.dp)
        assertFalse(layout.rotates)
        assertEquals(1, layout.pageCount)
        assertTrue(layout.pages.single().fitsViewport)
        assertFalse(layout.pages.single().fadeLeading)
        assertFalse(layout.pages.single().fadeTrailing)
    }

    @Test
    fun `unmeasured widths never rotate and never fade on the first frame`() {
        val layout = planUsageStatLayout(listOf(fiveFields()), { null }, availableWidth = 120.dp)
        assertFalse(layout.rotates)
        assertTrue(layout.pages.all { it.width == null && it.fitsViewport && !it.fadeLeading && !it.fadeTrailing })
    }

    @Test
    fun `an empty field list yields no pages`() {
        val layout = planUsageStatLayout(emptyList(), { null }, availableWidth = 300.dp)
        assertTrue(layout.pages.isEmpty())
        assertEquals(0, layout.pageCount)
        assertFalse(layout.rotates)
    }

    @Test
    fun `groups that do not fit rotate whole pages`() {
        val groups = listOf(fiveFields().take(3), fiveFields().drop(3))
        // 每组 204 / 132dp；总 348 > 300 ⇒ 轮播；每页单独 ≤ 300 ⇒ 整组换
        val layout = planUsageStatLayout(groups, { fakeWidth(it) }, availableWidth = 300.dp)
        assertTrue(layout.rotates)
        assertEquals(2, layout.pageCount)
        assertEquals(listOf(3, 2), layout.pages.map { it.fields.size })
    }

    @Test
    fun `a group wider than the line is split into one field per page rather than cropped`() {
        // 一组 348dp > 200dp：拆成一格一页，仍然整页换
        val layout = planUsageStatLayout(listOf(fiveFields()), { fakeWidth(it) }, availableWidth = 200.dp)
        assertTrue(layout.rotates)
        assertEquals(5, layout.pageCount)
        assertTrue(layout.pages.all { it.fields.size == 1 })
    }

    @Test
    fun `fade is only drawn in the whitespace a page leaves on that side`() {
        val groups = listOf(fiveFields().take(3), fiveFields().drop(3))
        // 页宽 204 / 132dp，视口 300dp：留白 (300−204)/2 = 48dp ≥ 8dp ⇒ 两侧都画
        val roomy = planUsageStatLayout(groups, { fakeWidth(it) }, availableWidth = 300.dp)
        assertFalse(roomy.pages[0].fadeLeading)
        assertTrue(roomy.pages[0].fadeTrailing)
        assertTrue(roomy.pages[1].fadeLeading)
        assertFalse(roomy.pages[1].fadeTrailing)
        // 视口 212dp：第一页 204dp，留白 4dp < 8dp ⇒ 第一页那一侧不画
        val tight = planUsageStatLayout(groups, { fakeWidth(it) }, availableWidth = 212.dp)
        assertFalse(tight.pages[0].fadeTrailing)
    }

    // ═══ 3. 几何：没有半个数字 ═══

    @Test
    fun `a fitting row is centered against the viewport`() {
        // 不轮播：各页一起平移 (视口 − 总宽) / 2 = (500 − 310) / 2 = 95
        val t = usageStatPageTranslationsPx(
            widthsPx = listOf(200, 100), gapPx = 10, viewportPx = 500, page = 0, dragPx = 0f, rotates = false
        )
        assertEquals(listOf(95f, 95f), t)
    }

    @Test
    fun `translations are all zero while widths are still unknown`() {
        val t = usageStatPageTranslationsPx(
            widthsPx = listOf(0, 0), gapPx = 10, viewportPx = 500, page = 0, dragPx = 0f, rotates = false
        )
        assertEquals(listOf(0f, 0f), t)
        assertTrue(usageStatPageTranslationsPx(emptyList(), 10, 500, 0, 0f, rotates = true).isEmpty())
    }

    @Test
    fun `at rest exactly the current page is inside the viewport and every other page is fully outside`() {
        val widths = listOf(200, 100, 150)
        for (page in widths.indices) {
            val starts = usageStatNaturalStartsPx(widths, 10)
            val t = usageStatPageTranslationsPx(widths, 10, 500, page, 0f, rotates = true)
            widths.indices.forEach { i ->
                val left = starts[i] + t[i]
                val right = left + widths[i]
                if (i == page) {
                    assertTrue("page $page must be inside", left >= 0f && right <= 500f)
                } else {
                    assertTrue("page $i must be outside (left=$left right=$right)", right <= 0f || left >= 500f)
                }
            }
        }
    }

    @Test
    fun `an oversized page is left aligned and pannable instead of centered`() {
        assertEquals(600, usageStatItemPanRangePx(pageWidthPx = 900, viewportPx = 300))
        assertEquals(0, usageStatItemPanRangePx(100, 300))
        assertEquals(0, usageStatItemPanRangePx(900, 0))
        // 超宽页居中会把标签头几位裁掉 ⇒ 行首对齐，随 panPx 平移
        val t = usageStatPageTranslationsPx(
            widthsPx = listOf(900), gapPx = 10, viewportPx = 300, page = 0, dragPx = 0f,
            rotates = false, panPx = -200f, oversizedPage = true
        )
        assertEquals(listOf(-200f), t)
        // pan 被夹在 [−range, 0]
        assertEquals(-600f, usageStatPanAfterDrag(-500f, -500f, 600), 0.001f)
        assertEquals(0f, usageStatPanAfterDrag(-100f, 500f, 600), 0.001f)
    }

    @Test
    fun `fade sides follow the unviewed content when panning an oversized page`() {
        // 超宽页从头看：左侧没有未看内容，右侧有
        assertEquals(false to true, usageStatFadeSides(false, false, panPx = 0f, panRangePx = 600))
        // 看到中段：两侧都有
        assertEquals(true to true, usageStatFadeSides(false, false, panPx = -300f, panRangePx = 600))
        // 看到行尾：右侧没有了
        assertEquals(true to false, usageStatFadeSides(false, false, panPx = -600f, panRangePx = 600))
        // 不超宽：原样透传分组方案
        assertEquals(true to false, usageStatFadeSides(true, false, panPx = 0f, panRangePx = 0))
    }

    // ═══ 4. 换组：定时器与手势不抢 ═══

    @Test
    fun `the timer never advances while a finger is down or when there is only one page`() {
        assertEquals(0, usageStatPageAfterTick(0, 3, dragging = true))
        assertEquals(1, usageStatPageAfterTick(0, 3, dragging = false))
        assertEquals(0, usageStatPageAfterTick(0, 1, dragging = false))
        assertEquals(0, usageStatPageAfterTick(2, 3, dragging = false))
    }

    @Test
    fun `a swipe turns the page only past the threshold or fling velocity`() {
        // 视口 300 ⇒ 位移阈值 max(300×0.34, 24) = 102
        assertEquals(0, usageStatPageAfterDrag(0, 3, dragPx = -50f, velocityPx = 0f, viewportPx = 300))
        assertEquals(1, usageStatPageAfterDrag(0, 3, dragPx = -120f, velocityPx = 0f, viewportPx = 300))
        assertEquals(0, usageStatPageAfterDrag(1, 3, dragPx = 120f, velocityPx = 0f, viewportPx = 300))
        // 位移不够但甩速过线
        assertEquals(1, usageStatPageAfterDrag(0, 3, dragPx = -20f, velocityPx = -1200f, viewportPx = 300))
        // 零位移零速度 = 按下不动，不跳
        assertEquals(0, usageStatPageAfterDrag(0, 3, dragPx = 0f, velocityPx = 0f, viewportPx = 300))
        // 两端不越过
        assertEquals(0, usageStatPageAfterDrag(0, 3, dragPx = 500f, velocityPx = 0f, viewportPx = 300))
        assertEquals(2, usageStatPageAfterDrag(2, 3, dragPx = -500f, velocityPx = 0f, viewportPx = 300))
        // 极窄视口也有 24px 的最低阈值
        assertEquals(1, usageStatPageAfterDrag(0, 2, dragPx = -30f, velocityPx = 0f, viewportPx = 40))
    }

    @Test
    fun `a structure change corrects the page number to the nearest page that still exists`() {
        // 越界退回「还剩的那一组」（最后一组），不是第一组
        assertEquals(1, usageStatPageAfterStructureChange(4, 2))
        // 在界内不动：数值后台更新不许把用户正在看的那组推走
        assertEquals(1, usageStatPageAfterStructureChange(1, 2))
        assertEquals(0, usageStatPageAfterStructureChange(0, 5))
        assertEquals(0, usageStatPageAfterStructureChange(3, 0))
    }

    // ═══ 5. UI 模型 → 五格 ═══

    @Test
    fun `a loaded ledger becomes five fields in the 142 order with today highlighted`() {
        val fields = FloatingUsageStat(
            todayCost = "¥0.123", lastCost = "¥0.045", firstTokenSeconds = "1.2s",
            generateCount = 37, totalCost = "¥4.560"
        ).toUsageStatFields()
        assertEquals(listOf("今日", "本次", "首字", "累计", "已统计"), fields.map { it.label })
        assertEquals(listOf("¥0.123", "¥0.045", "1.2s", "37次", "¥4.560"), fields.map { it.value })
        assertEquals(listOf(true, false, false, false, false), fields.map { it.highlight })
    }

    @Test
    fun `no first-token reading means no first-token cell and an unloaded ledger means no cells`() {
        val fields = FloatingUsageStat("—", "—", firstTokenSeconds = null, generateCount = 0, totalCost = "—")
            .toUsageStatFields()
        assertEquals(listOf("今日", "本次", "累计", "已统计"), fields.map { it.label })
        assertTrue((null as FloatingUsageStat?).toUsageStatFields().isEmpty())
    }
}

// ══════════════════════════════════════════════════════════════════════════════════════
//  第二层：Robolectric 几何证人（NATIVE 图形模式，量真实字体度量）
// ══════════════════════════════════════════════════════════════════════════════════════

/**
 * 顶部统计条的**几何证人**（142 `UsageStatBarSemanticsTest` 的移植）。
 * 一律读几何、不读「字符串等不等」：`maxLines = 1` 下语义树照样报完整串，文本断言没有牙。
 * 只断言对所有字体都成立的不变量，不写死像素值。
 * 142 原文是 mdpi / 600dp；这里沿用悬浮窗测试的 xhdpi，宽度按 dp 给、几何按相对关系读。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UsageStatBarGeometryTest {

    @get:Rule
    val rule = createComposeRule()

    private val wideFields = listOf(
        UsageStatField("今日", "¥12345.678", highlight = true),
        UsageStatField("本次", "¥9876.543"),
        UsageStatField("首字", "12.3s"),
        UsageStatField("累计", "1234次"),
        UsageStatField("已统计", "¥12345.678")
    )

    @Before
    fun freezeTheClock() {
        // 时间不自己走：要能说出「过了整整一个间隔」与「只走了几帧」的差别
        rule.mainClock.autoAdvance = false
    }

    /** 走几帧：让量到的自然宽回灌进换组方案并收敛（远不到 4s） */
    private fun settle(frames: Int = 12) {
        repeat(frames) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        rule.runOnIdle { }
    }

    private fun pages(): List<SemanticsNode> {
        rule.waitForIdle()
        val pagePrefix = SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag) and
            SemanticsMatcher("usage page tag prefix") {
                it.config[SemanticsProperties.TestTag].startsWith(UsageStatTags.PAGE_PREFIX)
            }
        return rule.onAllNodes(pagePrefix, useUnmergedTree = true).fetchSemanticsNodes()
    }

    /** 真正画进视口的格子：语义 size 是未裁切尺寸，必须再看与条矩形的交集。 */
    private fun SemanticsNode.hasVisibleCell(viewport: Rect): Boolean =
        children.any { child ->
            val left = maxOf(child.boundsInRoot.left, viewport.left)
            val top = maxOf(child.boundsInRoot.top, viewport.top)
            val right = minOf(child.boundsInRoot.right, viewport.right)
            val bottom = minOf(child.boundsInRoot.bottom, viewport.bottom)
            right > left && bottom > top
        }

    private fun shownPageIndexes(): List<Int> {
        val viewport = rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        return pages().withIndex().filter { it.value.hasVisibleCell(viewport) }.map { it.index }
    }

    private fun stripSignature(): String =
        rule.onNodeWithTag(UsageStatTags.STRIP, useUnmergedTree = true).fetchSemanticsNode()
            .children.joinToString { "${it.size.width}x${it.size.height}@${it.positionInRoot}" }

    private fun advance(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    @Test
    fun `the bar occupies exactly one line even when anchored on a 4dp slot`() {
        rule.setContent {
            Box(Modifier.width(300.dp).height(4.dp)) {
                FloatingUsageStatBar142(wideFields, Modifier.fillMaxWidth().height(4.dp))
            }
        }
        settle()
        val bar = rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true).fetchSemanticsNode()
        // 外层只占 4dp；文字按自然行高向下溢出绘制，布局槽位不能跟着变高。
        assertEquals("条槽仍必须是 4dp", with(rule.density) { 4.dp.toPx() }, bar.size.height.toFloat(), 0f)
        val cells = pages().flatMap { it.children }.filter { it.size.height > 0 }
        assertTrue("一行文字必须溢出 4dp 槽位", cells.isNotEmpty() && cells.all { it.size.height > bar.size.height })
        assertEquals("每一格都是同一行高", 1, cells.map { it.size.height }.distinct().size)
    }

    @Test
    fun `at rest exactly one whole page is inside a narrow viewport and no other page leaks a cell`() {
        rule.setContent {
            Box(Modifier.width(260.dp)) { FloatingUsageStatBar142(wideFields, Modifier.fillMaxWidth()) }
        }
        settle()
        assertEquals(listOf(0), shownPageIndexes())
    }

    @Test
    fun `a wide viewport shows every cell on one line without rotating across three intervals`() {
        rule.setContent {
            Box(Modifier.requiredWidth(900.dp)) { FloatingUsageStatBar142(wideFields, Modifier.fillMaxWidth()) }
        }
        settle()
        val shown = pages().filter { page ->
            val viewport = rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            page.hasVisibleCell(viewport)
        }
        assertEquals(1, shown.size)
        assertEquals(5, shown.single().children.count { it.size.width > 0 })
        rule.onNodeWithTag(UsageStatTags.FADE_LEADING, useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag(UsageStatTags.FADE_TRAILING, useUnmergedTree = true).assertDoesNotExist()
        val before = stripSignature()
        repeat(3) { advance(USAGE_STAT_GROUP_INTERVAL_MS) }
        assertEquals("放得下就不轮播", before, stripSignature())
    }

    @Test
    fun `the timer advances a whole page and never while a finger is down`() {
        rule.setContent {
            Box(Modifier.width(260.dp)) { FloatingUsageStatBar142(wideFields, Modifier.fillMaxWidth()) }
        }
        settle()
        val start = shownPageIndexes()
        advance(USAGE_STAT_GROUP_INTERVAL_MS + 16)
        assertTrue("到点换一整组：$start → ${shownPageIndexes()}", shownPageIndexes() != start)

        // 手指按住不动：时间走两个间隔也不许跳组
        rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true).performTouchInput { down(center) }
        val held = shownPageIndexes()
        advance(USAGE_STAT_GROUP_INTERVAL_MS * 2)
        assertEquals("手指按住时定时器不许跳", held, shownPageIndexes())
        rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true).performTouchInput { up() }
    }

    @Test
    fun `a fling turns exactly one page and the timer restarts from a full interval afterwards`() {
        rule.setContent {
            Box(Modifier.width(260.dp)) { FloatingUsageStatBar142(wideFields, Modifier.fillMaxWidth()) }
        }
        settle()
        val start = shownPageIndexes().single()
        rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true).performTouchInput { swipeLeft() }
        advance(USAGE_STAT_CROSSFADE_MS.toLong())
        val after = shownPageIndexes().single()
        assertTrue("一记甩动恰好换一组：$start → $after", after != start)
        // 松手后半个间隔内不许再跳（定时器必须重新计满）
        advance(USAGE_STAT_GROUP_INTERVAL_MS / 2)
        assertEquals(listOf(after), shownPageIndexes())
        advance(USAGE_STAT_GROUP_INTERVAL_MS / 2 + 16)
        assertTrue("满一整段后换组", shownPageIndexes().single() != after)
    }

    @Test
    fun `an unloaded ledger renders an empty bar`() {
        rule.setContent {
            Box(Modifier.width(260.dp)) {
                FloatingUsageStatBar142((null as FloatingUsageStat?).toUsageStatFields(), Modifier.fillMaxWidth().height(4.dp))
            }
        }
        settle()
        rule.onNodeWithTag(UsageStatTags.BAR, useUnmergedTree = true).assertIsDisplayed()
        assertTrue(pages().isEmpty())
    }
}
