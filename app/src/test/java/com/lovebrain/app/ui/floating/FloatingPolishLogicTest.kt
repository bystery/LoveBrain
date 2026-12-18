package com.lovebrain.app.ui.floating

import androidx.compose.ui.graphics.Color
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingPolishLogicTest {

    private val palette = LoveBrainDesignTokens.palette(ThemeId.ROSE)

    // ── 低透明度可读性：表面、禁用底、文字满不透明 ─────────────────────

    @Test
    fun `panelFieldPalette scales soft, card, and disabledBg while keeping text opaque`() {
        val lowAlpha = 0.10f
        val fieldPalette = panelFieldPalette(palette, lowAlpha)

        assertEquals(lowAlpha, fieldPalette.soft.alpha, 0.005f)
        assertEquals(lowAlpha, fieldPalette.card.alpha, 0.005f)
        assertEquals(palette.disabledBg.alpha * lowAlpha, fieldPalette.disabledBg.alpha, 0.005f)
        assertEquals(1f, fieldPalette.textPrimary.alpha, 0.001f)
        assertEquals(1f, fieldPalette.dark.alpha, 0.001f)
    }

    @Test
    fun `panelSurfaceColor keeps Color Transparent truly transparent`() {
        val result = panelSurfaceColor(Color.Transparent, surfaceAlpha = 0.25f)
        assertEquals(Color.Transparent, result)
        assertEquals(0f, result.alpha, 0.0001f)
    }

    @Test
    fun `disabled action fill scales once with surfaceAlpha and ink stays readable`() {
        val lowAlpha = 0.20f
        val disabledFill = panelActionFillColor(
            palette = palette,
            filled = true,
            outlined = false,
            enabled = false,
            surfaceAlpha = lowAlpha
        )
        val expectedDisabledAlpha = palette.disabledBg.alpha * lowAlpha
        assertEquals(expectedDisabledAlpha, disabledFill.alpha, 0.005f)

        val enabledPrimaryInk = panelActionInkColor(palette, filled = true, outlined = false, enabled = true)
        val enabledOutlinedInk = panelActionInkColor(palette, filled = false, outlined = true, enabled = true)
        val disabledInk = panelActionInkColor(palette, filled = true, outlined = false, enabled = false)
        assertEquals(1f, enabledPrimaryInk.alpha, 0.001f)
        assertEquals(1f, enabledOutlinedInk.alpha, 0.001f)
        assertTrue("禁用态文字与图标仍应保持可辨识不透明度", disabledInk.alpha >= 0.65f)
    }

    @Test
    fun `settingsSegmentColors preserves transparent unselected cell and readable ink`() {
        val unselected = settingsSegmentColors(isSelected = false, palette = palette, surfaceAlpha = 0.15f)
        val selected = settingsSegmentColors(isSelected = true, palette = palette, surfaceAlpha = 0.15f)

        assertEquals(Color.Transparent, unselected.background)
        assertTrue(unselected.text.alpha >= 0.78f)
        assertEquals(0.15f, selected.background.alpha, 0.005f)
        assertEquals(Color.White, selected.text)
    }

    // ── 错误分类展示与重试/配置引导 ─────────────────────────────────

    @Test
    fun `resolvePanelErrorPresentation classifies config, network, rate-limit, content, and generic errors`() {
        val auth = resolvePanelErrorPresentation("API Key 无效或已过期，请检查设置", providerReady = true)
        assertEquals(PanelErrorTone.CONFIG, auth.tone)
        assertTrue(auth.offerProviderSettings)

        val missingProvider = resolvePanelErrorPresentation("请先配置一个可用的模型供应商", providerReady = false)
        assertEquals(PanelErrorTone.CONFIG, missingProvider.tone)
        assertTrue(missingProvider.offerProviderSettings)

        val network = resolvePanelErrorPresentation("网络连接失败，请检查网络后重试", providerReady = true)
        assertEquals(PanelErrorTone.NETWORK, network.tone)
        assertFalse(network.offerProviderSettings)

        val rateLimit = resolvePanelErrorPresentation("请求太频繁了，稍等几秒再试", providerReady = true)
        assertEquals(PanelErrorTone.RATE_LIMIT, rateLimit.tone)
        assertFalse(rateLimit.offerProviderSettings)

        val content = resolvePanelErrorPresentation("内容被安全过滤拦截了，换个说法再试", providerReady = true)
        assertEquals(PanelErrorTone.CONTENT, content.tone)
        assertFalse(content.offerProviderSettings)

        val longGeneric = resolvePanelErrorPresentation(
            "服务返回了一段非常长的诊断错误信息，需要支持点击展开与收起以查看完整说明文字内容。",
            providerReady = false
        )
        assertEquals(PanelErrorTone.GENERIC, longGeneric.tone)
        assertTrue(longGeneric.expandable)
        assertTrue(longGeneric.offerProviderSettings)

        val shortGeneric = resolvePanelErrorPresentation("保存失败", providerReady = true)
        assertEquals(PanelErrorTone.GENERIC, shortGeneric.tone)
        assertFalse(shortGeneric.expandable)
        assertFalse(shortGeneric.offerProviderSettings)
        assertNull(shortGeneric.hint)
    }

    // ── 快速连点防抖门 ───────────────────────────────────────────────

    @Test
    fun `debouncer suppresses rapid repeat generate taps while letting StopGeneration pass immediately`() {
        val debouncer = FloatingPanelDebouncer(cooldownMs = 320L)

        assertTrue(debouncer.tryAcquire(nowMs = 1_000L))
        assertFalse(debouncer.tryAcquire(nowMs = 1_080L))
        assertFalse(debouncer.tryAcquire(nowMs = 1_319L))

        // 停止生成立即放行，并重置冷却计时
        assertTrue(debouncer.tryAcquire(nowMs = 1_200L, isImmediate = true))
        assertFalse(debouncer.tryAcquire(nowMs = 1_350L))
        assertTrue(debouncer.tryAcquire(nowMs = 1_520L))
    }

    // ── 缩放手柄触边单次轻震判定 ─────────────────────────────────────

    @Test
    fun `resize boundary tracker fires once per edge entry and never spams per pixel`() {
        val bounds = PanelResizeBounds(minWidthPx = 260, maxWidthPx = 350, maxHeightCapPx = 500)
        val tracker = PanelResizeBoundaryTracker()

        // 正常区间内不触发
        assertFalse(tracker.update(panelResizeEdge(300, 400, verticalResize = true, bounds = bounds)))
        assertNull(tracker.currentEdge)

        // 首次触达最小宽 -> 触发一次
        assertTrue(tracker.update(panelResizeEdge(260, 400, verticalResize = true, bounds = bounds)))
        assertEquals(PanelResizeEdge.WIDTH_MIN, tracker.currentEdge)

        // 持续贴边拖动 -> 绝不重复触发
        assertFalse(tracker.update(panelResizeEdge(240, 400, verticalResize = true, bounds = bounds)))
        assertFalse(tracker.update(panelResizeEdge(255, 400, verticalResize = true, bounds = bounds)))

        // 拉回区间后切换至最大宽 -> 再触发一次
        assertFalse(tracker.update(panelResizeEdge(300, 400, verticalResize = true, bounds = bounds)))
        assertTrue(tracker.update(panelResizeEdge(350, 400, verticalResize = true, bounds = bounds)))
        assertEquals(PanelResizeEdge.WIDTH_MAX, tracker.currentEdge)

        // 未进入竖向缩放时不误报高度上限
        assertFalse(tracker.update(panelResizeEdge(300, 520, verticalResize = false, bounds = bounds)))
        // 竖向缩放触达高度上限 -> 触发一次
        assertTrue(tracker.update(panelResizeEdge(300, 510, verticalResize = true, bounds = bounds)))
        assertEquals(PanelResizeEdge.HEIGHT_CAP, tracker.currentEdge)

        tracker.reset()
        assertNull(tracker.currentEdge)
        assertTrue(tracker.update(panelResizeEdge(260, 400, verticalResize = false, bounds = bounds)))
    }

    // ── 消息屏底部三键 1:2:1 契约与截屏防连点 ─────────────────────────

    @Test
    fun `message action bar keeps strict 1 to 2 to 1 ratio and disables all actions while capturing`() {
        val idle = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            providerReady = true
        )
        assertEquals(1f, idle.supplementWeight, 0.0001f)
        assertEquals(2f, idle.primaryWeight, 0.0001f)
        assertEquals(1f, idle.screenshotWeight, 0.0001f)
        assertEquals("补充", idle.supplementLabel)
        assertEquals("生成回复", idle.primaryLabel)
        assertEquals(MessageCenterActionRole.GENERATE, idle.primaryRole)
        assertEquals("截屏", idle.screenshotLabel)
        assertTrue(idle.primaryEmphasized)
        assertFalse(idle.actionsLocked)
        assertTrue(idle.supplementEnabled)
        assertTrue(idle.primaryEnabled)
        assertTrue(idle.screenshotEnabled)

        val capturing = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = true,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = true,
            providerReady = true
        )
        assertTrue(capturing.actionsLocked)
        assertFalse(capturing.supplementEnabled)
        assertFalse(capturing.primaryEnabled)
        assertFalse(capturing.screenshotEnabled)
        assertEquals("改补充", capturing.supplementLabel)

        val emptyIdle = resolveMessageActionBarSpec(
            hasMessages = false,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            providerReady = true
        )
        assertEquals("补充", emptyIdle.supplementLabel)
        assertTrue(emptyIdle.supplementEnabled)
        assertFalse(emptyIdle.primaryEnabled)
        assertFalse(emptyIdle.primaryEmphasized)
        assertTrue(emptyIdle.screenshotEnabled)
    }

    @Test
    fun `message action bar preserves stop, confirm note, and screenshot capture when provider is missing`() {
        val generating = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = true,
            capturingScreenshot = false,
            providerReady = true
        )
        assertEquals("停止生成", generating.primaryLabel)
        assertEquals(MessageCenterActionRole.STOP, generating.primaryRole)
        assertTrue(generating.primaryEnabled)
        assertTrue(generating.primaryEmphasized)
        assertFalse(generating.supplementEnabled)
        assertFalse(generating.screenshotEnabled)

        val editingNote = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = true,
            editingAdvisorNote = true,
            generating = false,
            capturingScreenshot = false,
            providerReady = true
        )
        assertEquals("退出补充", editingNote.supplementLabel)
        assertEquals("确认补充", editingNote.primaryLabel)
        assertEquals(MessageCenterActionRole.CONFIRM_NOTE, editingNote.primaryRole)
        assertTrue(editingNote.primaryEnabled)
        assertTrue(editingNote.screenshotEnabled)

        val missingProvider = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            providerReady = false
        )
        assertEquals("生成回复", missingProvider.primaryLabel)
        assertFalse(missingProvider.primaryEnabled)
        assertTrue(missingProvider.screenshotEnabled)
    }

    @Test
    fun `debouncer blocks rapid double screenshot taps until cooldown elapses`() {
        val debouncer = FloatingPanelDebouncer(cooldownMs = 320L)

        assertTrue(debouncer.tryAcquire(nowMs = 2_000L))
        assertFalse(debouncer.tryAcquire(nowMs = 2_050L))
        assertFalse(debouncer.tryAcquire(nowMs = 2_319L))
        assertTrue(debouncer.tryAcquire(nowMs = 2_320L))
    }

    // ── 带图消息气泡载荷解析（纯文本 / 纯截屏 / 图文与摘要） ──────────

    @Test
    fun `resolveMessageBubbleContent handles text, screenshot media, and optional summary cleanly`() {
        val textOnly = resolveMessageBubbleContent(
            CapturedMessage(id = "m1", role = MessageRole.OTHER, text = "  晚上一起吃饭吗  ")
        )
        assertNull(textOnly.mediaKey)
        assertEquals("晚上一起吃饭吗", textOnly.text)
        assertNull(textOnly.summary)

        val screenshotOnly = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m2",
                role = MessageRole.OTHER,
                text = "   ",
                mediaKey = " lb_chat_demo.jpg ",
                mediaSummary = " 对方发来的表情包截图 "
            )
        )
        assertEquals("lb_chat_demo.jpg", screenshotOnly.mediaKey)
        assertEquals("", screenshotOnly.text)
        assertEquals("对方发来的表情包截图", screenshotOnly.summary)

        val blankSummary = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m3",
                role = MessageRole.SELF,
                text = "看看这张",
                mediaKey = "lb_chat_self.jpg",
                mediaSummary = "   "
            )
        )
        assertEquals("lb_chat_self.jpg", blankSummary.mediaKey)
        assertEquals("看看这张", blankSummary.text)
        assertNull(blankSummary.summary)

        val screenshotPlaceholder = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m4",
                role = MessageRole.OTHER,
                text = " [图片] ",
                mediaKey = "lb_chat_shot.jpg",
                mediaSummary = "   "
            )
        )
        assertEquals("lb_chat_shot.jpg", screenshotPlaceholder.mediaKey)
        assertEquals("带图消息的 [图片] 占位文案不应冗余渲染", "", screenshotPlaceholder.text)
        assertNull(screenshotPlaceholder.summary)

        val screenshotWithSummary = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m5",
                role = MessageRole.OTHER,
                text = "[图片]",
                mediaKey = "lb_chat_shot2.jpg",
                mediaSummary = "对方问周末要不要一起看展"
            )
        )
        assertEquals("", screenshotWithSummary.text)
        assertEquals("对方问周末要不要一起看展", screenshotWithSummary.summary)

        val plainTextPlaceholder = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m6",
                role = MessageRole.OTHER,
                text = "[图片]"
            )
        )
        assertNull(plainTextPlaceholder.mediaKey)
        assertEquals("无图纯文本消息保留原文", "[图片]", plainTextPlaceholder.text)

        val multilineSummary = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m7",
                role = MessageRole.OTHER,
                text = "",
                mediaKey = "lb_chat_multi.jpg",
                mediaSummary = "对方：今晚吃啥\r\n我：刚下班好饿\r\n对方：[表情：委屈撇嘴]"
            )
        )
        assertEquals("lb_chat_multi.jpg", multilineSummary.mediaKey)
        assertEquals("", multilineSummary.text)
        assertEquals(
            "多行对方/我描述必须保留换行并归一化 CRLF",
            "对方：今晚吃啥\n我：刚下班好饿\n对方：[表情：委屈撇嘴]",
            multilineSummary.summary
        )
    }

    @Test
    fun `resolveMessageMediaSummaryPreview detects line and character overflow for lightbox hint`() {
        val shortDialogue = "对方：在吗\n我：在呀\n对方：周末一起看展吗"
        val shortPreview = resolveMessageMediaSummaryPreview(shortDialogue)
        assertEquals(shortDialogue, shortPreview.text)
        assertFalse(shortPreview.overflowed)

        val sixLines = (1..6).joinToString("\n") { idx -> if (idx % 2 == 1) "对方：第${idx}句" else "我：第${idx}句" }
        assertFalse(resolveMessageMediaSummaryPreview(sixLines).overflowed)

        val sevenLines = (1..7).joinToString("\n") { idx -> if (idx % 2 == 1) "对方：第${idx}句" else "我：第${idx}句" }
        val lineOverflow = resolveMessageMediaSummaryPreview(sevenLines)
        assertEquals(sevenLines, lineOverflow.text)
        assertTrue("超过 6 行应标记溢出以提示点图看灯箱全文", lineOverflow.overflowed)

        val longSingleLine = "对方：" + "很长的一句话".repeat(30)
        val charOverflow = resolveMessageMediaSummaryPreview(longSingleLine)
        assertEquals(120, charOverflow.text.length)
        assertTrue("超过预览字数上限应标记溢出以提示点图看灯箱全文", charOverflow.overflowed)
    }

    // ── 三段式布局决策：底栏恒完整、内容区让位（纯函数锁定「哪一档画哪块」） ───────

    @Test
    fun `results viewport prefers candidates, then generating, then empty`() {
        // 15 条满载 / 首卡刚闭合：只要有候选就画候选视口，哪怕仍在流式
        assertEquals(ResultsViewport.CANDIDATES, resolveResultsViewport(hasCandidates = true, generating = false))
        assertEquals(ResultsViewport.CANDIDATES, resolveResultsViewport(hasCandidates = true, generating = true))
        // 生成中且 0 候选（ThinkingCard 档）：中段不占位，思考卡在贴底区
        assertEquals(ResultsViewport.GENERATING, resolveResultsViewport(hasCandidates = false, generating = true))
        // 空态：无候选且未生成
        assertEquals(ResultsViewport.EMPTY, resolveResultsViewport(hasCandidates = false, generating = false))
    }

    @Test
    fun `results stage keeps stop action reachable while generating without a round`() {
        // 尚未开始任何轮次：不展示「换一批 / 下一轮」
        assertEquals(ResultsStage.NO_ROUND, resolveResultsStage(hasRound = false, hasCandidates = false, generating = false))
        // 已有轮次（哪怕 0 候选，例如停止生成后）：展示操作栏
        assertEquals(ResultsStage.ACTIVE, resolveResultsStage(hasRound = true, hasCandidates = false, generating = false))
        // 正在生成但还没有轮次与候选：「停止生成」必须有落点，按 ACTIVE 处理
        assertEquals(ResultsStage.ACTIVE, resolveResultsStage(hasRound = false, hasCandidates = false, generating = true))
        // 只有候选（无轮次对象）同样算 ACTIVE
        assertEquals(ResultsStage.ACTIVE, resolveResultsStage(hasRound = false, hasCandidates = true, generating = false))
    }

    @Test
    fun `results footer yields for streaming, progress, stale hint and provider missing`() {
        val base = ResultsViewport.CANDIDATES
        // 15 条满载且无任何动态块：贴底区只有操作行，不需要可让位块
        assertFalse(resultsFooterHasYieldingBlock(base, streaming = false, hasProgress = false, stale = false, providerMissing = false))

        // 流式逐字（StreamingReplyCard + IncrementalProgress）
        assertTrue(resultsFooterHasYieldingBlock(base, streaming = true, hasProgress = true, stale = false, providerMissing = false))
        // ThinkingCard 档
        assertTrue(resultsFooterHasYieldingBlock(ResultsViewport.GENERATING, streaming = false, hasProgress = true, stale = false, providerMissing = false))
        // 严格：ThinkingCard 档即使进度尚未到达、无任何其它块，思考卡本身也必须落在可让位块里
        assertTrue(resultsFooterHasYieldingBlock(ResultsViewport.GENERATING, streaming = false, hasProgress = false, stale = false, providerMissing = false))
        // isStale + ProviderMissing 同时出现：两者都必须落在可让位块里，操作行仍完整
        assertTrue(resultsFooterHasYieldingBlock(base, streaming = false, hasProgress = false, stale = true, providerMissing = true))
        // 仅过期提示 / 仅供应商提示
        assertTrue(resultsFooterHasYieldingBlock(base, streaming = false, hasProgress = false, stale = true, providerMissing = false))
        assertTrue(resultsFooterHasYieldingBlock(base, streaming = false, hasProgress = false, stale = false, providerMissing = true))
    }

    @Test
    fun `results footer cap keeps candidate viewport visible and vanishes when unbounded`() {
        // 有界 220dp 最小高度档：可让位块最多 121dp，候选视口恒保有 99dp
        assertEquals(121f, resultsFooterMaxHeight(availableHeightDp = 220f, boundedHeight = true), 0.001f)
        // 有界 680dp：374dp
        assertEquals(374f, resultsFooterMaxHeight(availableHeightDp = 680f, boundedHeight = true), 0.001f)
        // 无界高度（独立单测）：不设上限
        assertEquals(0f, resultsFooterMaxHeight(availableHeightDp = 0f, boundedHeight = false), 0.0001f)
        assertEquals(0f, resultsFooterMaxHeight(availableHeightDp = 500f, boundedHeight = false), 0.0001f)
        // 有界但可用高度非正：同样不设上限，避免 heightIn(max = 负值) 崩溃
        assertEquals(0f, resultsFooterMaxHeight(availableHeightDp = -1f, boundedHeight = true), 0.0001f)
    }

    @Test
    fun `messages footer yields for advisor note and provider missing`() {
        assertFalse(messagesFooterHasYieldingBlock(noteVisible = false, providerMissingVisible = false))
        assertTrue(messagesFooterHasYieldingBlock(noteVisible = true, providerMissingVisible = false))
        assertTrue(messagesFooterHasYieldingBlock(noteVisible = false, providerMissingVisible = true))
        assertTrue(messagesFooterHasYieldingBlock(noteVisible = true, providerMissingVisible = true))
    }

    @Test
    fun `messages footer cap preserves the message list at the minimum height tier`() {
        // 有界 220dp：可让位块最多 77dp，消息列表恒保有 143dp
        assertEquals(77f, messagesFooterMaxHeight(availableHeightDp = 220f, boundedHeight = true), 0.001f)
        // 无界高度：不设上限
        assertEquals(0f, messagesFooterMaxHeight(availableHeightDp = 0f, boundedHeight = false), 0.0001f)
        assertEquals(0f, messagesFooterMaxHeight(availableHeightDp = 500f, boundedHeight = false), 0.0001f)
    }

    @Test
    fun `settings IME padding is capped so the viewport is never squeezed out at the minimum tier`() {
        // 220dp 最小高度档 + 250dp 键盘：只让出 132dp（220 × 0.6），视口保有 88dp（40%）而不是被压成 0
        assertEquals(132f, settingsImeBottomPadding(imeBottomDp = 250f, availableHeightDp = 220f), 0.001f)
        // 键盘比上限矮：按实际键盘高度让位，与 imePadding() 一致
        assertEquals(80f, settingsImeBottomPadding(imeBottomDp = 80f, availableHeightDp = 220f), 0.001f)
        assertEquals(300f, settingsImeBottomPadding(imeBottomDp = 300f, availableHeightDp = 680f), 0.001f)
        // 无界高度（独立单测）：不封顶，行为与 imePadding() 一致
        assertEquals(250f, settingsImeBottomPadding(imeBottomDp = 250f, availableHeightDp = 0f), 0.001f)
        // 键盘收起 / 负值：零让位
        assertEquals(0f, settingsImeBottomPadding(imeBottomDp = 0f, availableHeightDp = 220f), 0.0001f)
        assertEquals(0f, settingsImeBottomPadding(imeBottomDp = -20f, availableHeightDp = 220f), 0.0001f)
    }
}
