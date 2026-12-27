package com.lovebrain.app.ui.floating

import androidx.compose.ui.graphics.Color
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MediaParseStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ReplyFailureKind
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

    // ── 强类型 ReplyFailureKind 穷举映射：分类与 CTA 只看 kind，不做文本匹配 ───────

    @Test
    fun `typed kind maps VisionUnsupported InvalidAddress and ParamUnsupported to config tone with settings CTA`() {
        val vision = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.VisionUnsupported.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.VisionUnsupported
        )
        assertEquals(PanelErrorTone.CONFIG, vision.tone)
        assertEquals("当前模型不支持看图", vision.title)
        assertTrue("文案必须明确引导更换支持视觉的模型", vision.hint.orEmpty().contains("视觉"))
        assertTrue("不支持看图必须带去主应用的配置跳转按钮", vision.offerProviderSettings)
        assertFalse("配置跳转与重试不并排", vision.offerRetry)

        val invalidAddress = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.InvalidAddress.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.InvalidAddress
        )
        assertEquals(PanelErrorTone.CONFIG, invalidAddress.tone)
        assertEquals("接口地址不可用", invalidAddress.title)
        assertTrue("接口地址不可用必须带配置跳转", invalidAddress.offerProviderSettings)
        assertFalse(invalidAddress.offerRetry)

        val paramUnsupported = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.ParamUnsupported.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.ParamUnsupported
        )
        assertEquals(PanelErrorTone.CONFIG, paramUnsupported.tone)
        assertEquals("模型不支持当前参数", paramUnsupported.title)
        assertTrue("参数不支持必须带配置跳转", paramUnsupported.offerProviderSettings)
        assertFalse(paramUnsupported.offerRetry)
    }

    @Test
    fun `typed kind keeps balance errors on balance guidance and never offers config CTA`() {
        val balance = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.InsufficientBalance.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.InsufficientBalance
        )
        assertEquals(PanelErrorTone.CONFIG, balance.tone)
        assertEquals("账户余额不足", balance.title)
        assertTrue("余额不足要说充值，而不是「检查 Key 或地址」", balance.hint.orEmpty().contains("充值"))
        assertFalse("余额是供应商账户问题，去主应用改配置解决不了", balance.offerProviderSettings)
        assertFalse(balance.offerRetry)
    }

    @Test
    fun `typed kind maps Auth and ProviderMissing to config tone with settings CTA`() {
        val auth = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.Auth.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.Auth
        )
        assertEquals(PanelErrorTone.CONFIG, auth.tone)
        assertTrue(auth.offerProviderSettings)
        assertTrue(auth.hint.orEmpty().contains("API Key"))
        assertFalse(auth.offerRetry)

        val missing = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.ProviderMissing.userMessage,
            providerReady = false,
            kind = ReplyFailureKind.ProviderMissing
        )
        assertEquals(PanelErrorTone.CONFIG, missing.tone)
        assertTrue(missing.offerProviderSettings)
        assertFalse(missing.offerRetry)
    }

    @Test
    fun `typed kind maps Network Timeout and RateLimited to retry guidance without settings CTA`() {
        val network = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.Network.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.Network
        )
        assertEquals(PanelErrorTone.NETWORK, network.tone)
        assertTrue(network.offerRetry)
        assertFalse(network.offerProviderSettings)

        val timeout = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.Timeout.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.Timeout
        )
        assertEquals(PanelErrorTone.NETWORK, timeout.tone)
        assertTrue(timeout.offerRetry)
        assertFalse(timeout.offerProviderSettings)

        val rateLimit = resolvePanelErrorPresentation(
            rawMessage = ReplyFailureKind.RateLimited.userMessage,
            providerReady = true,
            kind = ReplyFailureKind.RateLimited
        )
        assertEquals(PanelErrorTone.RATE_LIMIT, rateLimit.tone)
        assertFalse("限流靠等待而非重试按钮，沿用既有口径", rateLimit.offerRetry)
        assertFalse(rateLimit.offerProviderSettings)
    }

    @Test
    fun `typed kind is authoritative even when message text carries misleading keywords`() {
        // 根因回归守卫：旧实现按文本匹配，「API Key」会把余额不足吞成 Key 问题、「模型不支持」会把看图问题吞成泛配置错。
        val balanceWithKeyLookingText = resolvePanelErrorPresentation(
            rawMessage = "API Key 校验返回余额不足",
            providerReady = true,
            kind = ReplyFailureKind.InsufficientBalance
        )
        assertEquals("账户余额不足", balanceWithKeyLookingText.title)
        assertFalse(balanceWithKeyLookingText.offerProviderSettings)

        val visionWithVendorWording = resolvePanelErrorPresentation(
            rawMessage = "模型不支持当前请求，请检查供应商配置",
            providerReady = true,
            kind = ReplyFailureKind.VisionUnsupported
        )
        assertEquals("当前模型不支持看图", visionWithVendorWording.title)
        assertTrue(visionWithVendorWording.offerProviderSettings)
    }

    @Test
    fun `every ReplyFailureKind resolves to a presentation with exactly one primary CTA`() {
        // 穷举完整性：新增 kind 而忘记映射时，这里会因 when 不穷举而编译失败。
        val kinds = listOf(
            ReplyFailureKind.ProviderMissing,
            ReplyFailureKind.InvalidAddress,
            ReplyFailureKind.Auth,
            ReplyFailureKind.Network,
            ReplyFailureKind.Timeout,
            ReplyFailureKind.RateLimited,
            ReplyFailureKind.InsufficientBalance,
            ReplyFailureKind.ContentFiltered,
            ReplyFailureKind.ContextTooLong,
            ReplyFailureKind.ServerBusy,
            ReplyFailureKind.PromptRead,
            ReplyFailureKind.Parse,
            ReplyFailureKind.Storage,
            ReplyFailureKind.ParamUnsupported,
            ReplyFailureKind.VisionUnsupported,
            ReplyFailureKind.ProviderChanged,
            ReplyFailureKind.Unknown("raw")
        )
        kinds.forEach { kind ->
            val presentation = resolvePanelErrorPresentation(kind.userMessage, providerReady = true, kind = kind)
            assertTrue("kind=$kind 必须有标题", presentation.title.isNotBlank())
            assertFalse("kind=$kind 配置跳转与重试不得同时出现", presentation.offerProviderSettings && presentation.offerRetry)
        }
    }

    @Test
    fun `untyped fallback no longer swallows vision param and address errors into generic`() {
        // 修正前的兜底匹配不到「参数模式」/「接口地址」之外的这三条真实文案，统一掉进 GENERIC。
        val vision = resolvePanelErrorPresentation("当前模型不支持图片理解，请在供应商设置切换支持视觉的多模态模型", providerReady = true)
        assertEquals(PanelErrorTone.CONFIG, vision.tone)
        assertTrue(vision.offerProviderSettings)

        val address = resolvePanelErrorPresentation("接口地址不可用，请检查设置里的地址", providerReady = true)
        assertEquals(PanelErrorTone.CONFIG, address.tone)
        assertTrue(address.offerProviderSettings)

        val param = resolvePanelErrorPresentation("模型不支持当前参数模式，已尝试思考/直出自动切换均失败", providerReady = true)
        assertEquals(PanelErrorTone.CONFIG, param.tone)
        assertTrue(param.offerProviderSettings)
    }

    @Test
    fun `untyped fallback stops treating parse-worded local notices as content errors`() {
        // 旧兜底 contains("解析") 过宽：本地提示里带「解析」二字就被误归 CONTENT，现在归 GENERIC。
        val parseWorded = resolvePanelErrorPresentation("图片解析任务已取消", providerReady = true)
        assertEquals(PanelErrorTone.GENERIC, parseWorded.tone)
        assertFalse(parseWorded.offerProviderSettings)
        assertTrue(parseWorded.offerRetry)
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

    // ── 消息屏底部三键 1:2:1 契约（恒为截屏 + 顶部常驻上传）、解析中禁用与防连点 ──

    @Test
    fun `message action bar always keeps 1-2-1 layout with enabled screenshot and top upload, and locks all actions while picking or capturing`() {
        val defaultMode = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = true
        )
        assertEquals(1f, defaultMode.supplementWeight, 0.0001f)
        assertEquals(2f, defaultMode.primaryWeight, 0.0001f)
        assertEquals(1f, defaultMode.rightWeight, 0.0001f)
        assertEquals("补充", defaultMode.supplementLabel)
        assertEquals("生成回复", defaultMode.primaryLabel)
        assertEquals(MessageCenterActionRole.GENERATE, defaultMode.primaryRole)
        assertTrue(defaultMode.primaryEmphasized)
        assertFalse(defaultMode.actionsLocked)
        assertTrue("未开启无障碍时右下角截屏键仍可点（走系统单次授权）", defaultMode.rightEnabled)
        assertTrue("顶部 + 旁相册上传入口默认可用", defaultMode.topUploadEnabled)
        assertTrue(defaultMode.supplementEnabled)
        assertTrue(defaultMode.primaryEnabled)

        val picking = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = true,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            pickingImage = true,
            hasParsingMedia = false,
            providerReady = true
        )
        assertTrue(picking.actionsLocked)
        assertFalse(picking.supplementEnabled)
        assertFalse(picking.primaryEnabled)
        assertFalse(picking.rightEnabled)
        assertFalse(picking.topUploadEnabled)
        assertEquals("改补充", picking.supplementLabel)

        val capturing = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = true,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = true
        )
        assertTrue(capturing.actionsLocked)
        assertFalse(capturing.supplementEnabled)
        assertFalse(capturing.primaryEnabled)
        assertFalse(capturing.rightEnabled)
        assertFalse(capturing.topUploadEnabled)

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
        assertTrue(emptyIdle.rightEnabled)
    }

    @Test
    fun `message action bar editing supplement while capturing stays fully locked without escaping the editing state`() {
        // 根因回归守卫：编辑「补充」期间发起截屏（MediaProjection 授权会切走再切回），
        // 三键与顶部上传必须全部锁死防连点，但不得借锁定之机把用户踢出编辑态。
        val editingCapturing = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = true,
            editingAdvisorNote = true,
            generating = false,
            capturingScreenshot = true,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = true
        )
        assertTrue("截屏进行中必须整行锁死", editingCapturing.actionsLocked)
        assertFalse(editingCapturing.supplementEnabled)
        assertFalse(editingCapturing.primaryEnabled)
        assertFalse(editingCapturing.rightEnabled)
        assertFalse("编辑补充态下顶部上传入口同样要锁", editingCapturing.topUploadEnabled)
        assertEquals("锁态不得改变编辑态标签", "退出补充", editingCapturing.supplementLabel)
        assertEquals("锁态不得改变编辑态主按钮角色", MessageCenterActionRole.CONFIRM_NOTE, editingCapturing.primaryRole)
        assertEquals("确认补充", editingCapturing.primaryLabel)
        assertTrue("锁态下主按钮仍保持强调（仅禁用，不降级视觉）", editingCapturing.primaryEmphasized)

        // 锁定解除后编辑态应完整恢复可用
        val editingReleased = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = true,
            editingAdvisorNote = true,
            generating = false,
            capturingScreenshot = false,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = true
        )
        assertFalse(editingReleased.actionsLocked)
        assertTrue(editingReleased.primaryEnabled)
        assertTrue(editingReleased.rightEnabled)
        assertTrue(editingReleased.topUploadEnabled)
    }

    @Test
    fun `messages screen source keeps top upload outside the editing AnimatedContent and gated by actionBarSpec`() {
        // 源码文本守卫：相册上传入口必须位于 AnimatedContent(targetState = state.editingAdvisorNote) 之外，
        // 否则切到「补充」编辑态时按钮会随内容切换一起消失；且其可用性必须由 actionBarSpec 守卫控制。
        val sourceFile = listOf(
            java.io.File("src/main/java/com/lovebrain/app/ui/floating/FloatingMessagesScreen.kt"),
            java.io.File("app/src/main/java/com/lovebrain/app/ui/floating/FloatingMessagesScreen.kt")
        ).firstOrNull { it.isFile }
        assertTrue("未找到 FloatingMessagesScreen.kt 源码文件", sourceFile != null)
        // 归一化行尾，避免 Windows CRLF 检出下按 "\n" 定位失效
        val source = sourceFile!!.readText().replace("\r\n", "\n")

        val headerStart = source.indexOf("// ── 头部：固定段")
        assertTrue("找不到消息屏头部段落", headerStart >= 0)
        val headerEnd = source.indexOf("// 撤销条放在列表外", headerStart)
        assertTrue("找不到消息屏头部段落结束锚点", headerEnd > headerStart)
        val header = source.substring(headerStart, headerEnd)

        val animatedContentStart = header.indexOf("AnimatedContent(")
        assertTrue("头部必须包含 AnimatedContent", animatedContentStart >= 0)
        val animatedContentTarget = header.indexOf("targetState = state.editingAdvisorNote", animatedContentStart)
        assertTrue(
            "头部必须以 state.editingAdvisorNote 为 AnimatedContent 的切换目标",
            animatedContentTarget > animatedContentStart
        )
        // AnimatedContent 的 lambda 闭合后紧跟同一级的顶部上传入口：以 label 行为锚定位其结束
        val animatedContentLabel = header.indexOf("label = \"message_header_mode\"", animatedContentTarget)
        assertTrue("找不到 AnimatedContent 的 label 锚点", animatedContentLabel > animatedContentTarget)

        val topUploadTag = header.indexOf("MESSAGE_TOP_UPLOAD_TAG")
        assertTrue("头部必须包含顶部上传入口", topUploadTag >= 0)
        assertTrue(
            "MESSAGE_TOP_UPLOAD_TAG 必须位于 AnimatedContent(targetState = state.editingAdvisorNote) 的 lambda 之后，确保编辑「补充」态顶部上传按钮不会消失",
            topUploadTag > animatedContentLabel
        )
        // 结构守卫：顶部上传入口的 PanelIconButton( 与 AnimatedContent( 必须同缩进，即同为头部 Row 的直接子项而非嵌套在 lambda 内
        val topUploadCall = header.indexOf("PanelIconButton(", animatedContentLabel)
        assertTrue("顶部上传入口必须通过 PanelIconButton 渲染", topUploadCall > animatedContentLabel)
        val animatedContentIndent = header.substring(0, animatedContentStart).substringAfterLast('\n')
        val topUploadCallIndent = header.substring(0, topUploadCall).substringAfterLast('\n')
        assertTrue(
            "PanelIconButton 必须与 AnimatedContent 同为头部 Row 的直接子项（缩进须一致）：AnimatedContent='$animatedContentIndent' PanelIconButton='$topUploadCallIndent'",
            topUploadCallIndent == animatedContentIndent
        )

        val topUploadBlock = header.substring(topUploadCall)
        assertTrue(
            "顶部上传入口可用性必须受 actionBarSpec 守卫（enabled = actionBarSpec.topUploadEnabled）",
            topUploadBlock.contains("enabled = actionBarSpec.topUploadEnabled")
        )
        assertTrue(
            "顶部上传入口点击必须二次校验 actionBarSpec.topUploadEnabled",
            topUploadBlock.contains("if (actionBarSpec.topUploadEnabled)")
        )
        assertFalse(
            "顶部上传入口不得再依赖已删除的 showTopUploadButton 字段",
            source.contains("showTopUploadButton")
        )
        assertFalse("严禁残留已删除的 MessageRightActionRole", source.contains("MessageRightActionRole"))
        assertFalse("严禁残留已删除的 MESSAGE_UPLOAD_TAG", source.contains("MESSAGE_UPLOAD_TAG"))
    }

    @Test
    fun `message action bar disables generate with parsing hint while media is parsing and preserves stop and confirm note`() {
        val parsingMedia = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            pickingImage = false,
            hasParsingMedia = true,
            providerReady = true
        )
        assertEquals("解析中…", parsingMedia.primaryLabel)
        assertEquals(MessageCenterActionRole.GENERATE, parsingMedia.primaryRole)
        assertFalse("图片解析中必须禁用生成回复以防发空文本", parsingMedia.primaryEnabled)
        assertFalse("图片解析中不强调生成回复按钮", parsingMedia.primaryEmphasized)
        assertTrue(parsingMedia.supplementEnabled)
        assertTrue(parsingMedia.rightEnabled)

        val generating = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = true,
            capturingScreenshot = false,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = true
        )
        assertEquals("停止生成", generating.primaryLabel)
        assertEquals(MessageCenterActionRole.STOP, generating.primaryRole)
        assertTrue(generating.primaryEnabled)
        assertTrue(generating.primaryEmphasized)
        assertFalse(generating.supplementEnabled)
        assertFalse(generating.rightEnabled)
        assertFalse(generating.topUploadEnabled)

        val editingNote = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = true,
            editingAdvisorNote = true,
            generating = false,
            capturingScreenshot = false,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = true
        )
        assertEquals("退出补充", editingNote.supplementLabel)
        assertEquals("确认补充", editingNote.primaryLabel)
        assertEquals(MessageCenterActionRole.CONFIRM_NOTE, editingNote.primaryRole)
        assertTrue(editingNote.primaryEnabled)
        assertTrue(editingNote.rightEnabled)
        assertTrue("编辑补充时顶部上传入口也必须保持可用", editingNote.topUploadEnabled)

        val missingProvider = resolveMessageActionBarSpec(
            hasMessages = true,
            hasNote = false,
            editingAdvisorNote = false,
            generating = false,
            capturingScreenshot = false,
            pickingImage = false,
            hasParsingMedia = false,
            providerReady = false
        )
        assertEquals("生成回复", missingProvider.primaryLabel)
        assertFalse(missingProvider.primaryEnabled)
        assertTrue(missingProvider.rightEnabled)
    }

    @Test
    fun `debouncer blocks rapid double screenshot taps until cooldown elapses`() {
        val debouncer = FloatingPanelDebouncer(cooldownMs = 320L)

        assertTrue(debouncer.tryAcquire(nowMs = 2_000L))
        assertFalse(debouncer.tryAcquire(nowMs = 2_050L))
        assertFalse(debouncer.tryAcquire(nowMs = 2_319L))
        assertTrue(debouncer.tryAcquire(nowMs = 2_320L))
    }

    // ── 带图消息气泡载荷解析与自动看图解析状态（PARSING / READY / FAILED） ──

    @Test
    fun `resolveMessageBubbleContent handles text, media, summary, and parse metadata cleanly`() {
        val textOnly = resolveMessageBubbleContent(
            CapturedMessage(id = "m1", role = MessageRole.OTHER, text = "  晚上一起吃饭吗  ")
        )
        assertNull(textOnly.mediaKey)
        assertEquals("晚上一起吃饭吗", textOnly.text)
        assertNull(textOnly.summary)
        assertEquals(MediaParseStatus.NONE, textOnly.parseStatus)
        assertNull(textOnly.parseError)

        val imageOnly = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m2",
                role = MessageRole.OTHER,
                text = "   ",
                mediaKey = " lb_chat_demo.jpg ",
                mediaSummary = " 对方发来的表情包截图 ",
                mediaParseStatus = MediaParseStatus.READY
            )
        )
        assertEquals("lb_chat_demo.jpg", imageOnly.mediaKey)
        assertEquals("", imageOnly.text)
        assertEquals("对方发来的表情包截图", imageOnly.summary)
        assertEquals(MediaParseStatus.READY, imageOnly.parseStatus)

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

        val placeholder = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m4",
                role = MessageRole.OTHER,
                text = " [图片] ",
                mediaKey = "lb_chat_shot.jpg",
                mediaSummary = "   "
            )
        )
        assertEquals("lb_chat_shot.jpg", placeholder.mediaKey)
        assertEquals("带图消息的 [图片] 占位文案不应冗余渲染", "", placeholder.text)
        assertNull(placeholder.summary)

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

        val failedMedia = resolveMessageBubbleContent(
            CapturedMessage(
                id = "m8",
                role = MessageRole.OTHER,
                text = "[图片]",
                mediaKey = "lb_chat_fail.jpg",
                mediaParseStatus = MediaParseStatus.FAILED,
                mediaParseError = "  模型不支持看图  "
            )
        )
        assertEquals(MediaParseStatus.FAILED, failedMedia.parseStatus)
        assertEquals("模型不支持看图", failedMedia.parseError)
    }

    @Test
    fun `resolveMessageMediaParseUi classifies parsing, ready, failed, and none states`() {
        val parsing = resolveMessageMediaParseUi(
            content = resolveMessageBubbleContent(
                CapturedMessage(
                    id = "p1",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "k1.jpg",
                    mediaParseStatus = MediaParseStatus.PARSING
                )
            ),
            actionsEnabled = true
        )
        assertEquals(MessageMediaParseUiMode.PARSING, parsing.mode)
        assertFalse(parsing.canRetry)
        assertFalse(parsing.canDelete)

        val readyWithSummary = resolveMessageMediaParseUi(
            content = resolveMessageBubbleContent(
                CapturedMessage(
                    id = "p2",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "k2.jpg",
                    mediaSummary = "对方：刚到家",
                    mediaParseStatus = MediaParseStatus.READY
                )
            ),
            actionsEnabled = true
        )
        assertEquals(MessageMediaParseUiMode.READY, readyWithSummary.mode)
        assertEquals("对方：刚到家", readyWithSummary.summary)
        assertEquals(3, MESSAGE_MEDIA_SUMMARY_COLLAPSED_MAX_LINES)

        val legacySummary = resolveMessageMediaParseUi(
            content = resolveMessageBubbleContent(
                CapturedMessage(
                    id = "p3",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "k3.jpg",
                    mediaSummary = "旧版已解析好的截图摘要",
                    mediaParseStatus = MediaParseStatus.NONE
                )
            ),
            actionsEnabled = true
        )
        assertEquals("老数据已有 mediaSummary 时仍应渲染可展开编辑态", MessageMediaParseUiMode.READY, legacySummary.mode)

        val failedEnabled = resolveMessageMediaParseUi(
            content = resolveMessageBubbleContent(
                CapturedMessage(
                    id = "p4",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "k4.jpg",
                    mediaParseStatus = MediaParseStatus.FAILED,
                    mediaParseError = "当前模型不支持图片输入"
                )
            ),
            actionsEnabled = true
        )
        assertEquals(MessageMediaParseUiMode.FAILED, failedEnabled.mode)
        assertEquals("当前模型不支持图片输入", failedEnabled.errorText)
        assertTrue(failedEnabled.canRetry)
        assertTrue(failedEnabled.canDelete)

        val failedDisabled = resolveMessageMediaParseUi(
            content = resolveMessageBubbleContent(
                CapturedMessage(
                    id = "p5",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "k5.jpg",
                    mediaParseStatus = MediaParseStatus.FAILED,
                    mediaParseError = null
                )
            ),
            actionsEnabled = false
        )
        assertEquals(MessageMediaParseUiMode.FAILED, failedDisabled.mode)
        assertTrue("空错误文案时应提供明确默认原因", !failedDisabled.errorText.isNullOrBlank())
        assertFalse(failedDisabled.canRetry)
        assertFalse(failedDisabled.canDelete)

        val noneMedia = resolveMessageMediaParseUi(
            content = resolveMessageBubbleContent(
                CapturedMessage(
                    id = "p6",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "k6.jpg",
                    mediaParseStatus = MediaParseStatus.NONE
                )
            ),
            actionsEnabled = true
        )
        assertEquals(MessageMediaParseUiMode.NONE, noneMedia.mode)
    }

    // ── 动态 tag 稳定分色与旧策略词表清理守卫 ────────────────────────

    @Test
    fun `replyTagColors highlights recommended and stably hashes dynamic tags into four soft slots`() {
        val recByKey = replyTagColors(key = "recommended", tone = "任意", palette = palette)
        val recByTone = replyTagColors(key = "idea_1", tone = "推荐", palette = palette)
        assertEquals(palette.action, recByKey.container)
        assertEquals(Color.White, recByKey.content)
        assertEquals(palette.action, recByTone.container)
        assertEquals(Color.White, recByTone.content)

        val softSlots = setOf(
            ReplyTagColors(Color(0xFFF8E7EA), Color(0xFF9C4658)),
            ReplyTagColors(Color(0xFFF7EFE1), Color(0xFF8C5D23)),
            ReplyTagColors(Color(0xFFE8F1E7), Color(0xFF3F6D45)),
            ReplyTagColors(Color(0xFFE9EFF5), Color(0xFF425C73))
        )
        val dynamicTags = listOf("反问", "顺毛", "幽默", "直球", "共情", "撒娇", "降温", "推拉", "约周末", "接梗")
        val firstPass = dynamicTags.associateWith { tag -> replyTagColors(key = "idea_1", tone = tag, palette = palette) }
        val secondPass = dynamicTags.associateWith { tag -> replyTagColors(key = "idea_9", tone = tag, palette = palette) }
        assertEquals("动态 tag 分色必须稳定可复现且不受分支键序号影响", firstPass, secondPass)
        assertTrue("所有动态 tag 配色必须落在 4 组柔和低饱和色板内", softSlots.containsAll(firstPass.values))
        assertEquals("动态 tag 样本应稳定覆盖全部 4 组柔和色板槽位", 4, firstPass.values.toSet().size)

        val blankFallback = replyTagColors(key = null, tone = "   ", palette = palette)
        assertEquals(palette.soft, blankFallback.container)
        assertEquals(palette.accentDeep, blankFallback.content)
    }

    @Test
    fun `results screen drops hardcoded legacy strategy keys and streaming placeholder keeps fixed min width`() {
        val sourceFile = listOf(
            java.io.File("src/main/java/com/lovebrain/app/ui/floating/FloatingResultsScreen.kt"),
            java.io.File("app/src/main/java/com/lovebrain/app/ui/floating/FloatingResultsScreen.kt")
        ).firstOrNull { it.isFile }
        assertTrue("未找到 FloatingResultsScreen.kt 源码文件", sourceFile != null)
        val source = sourceFile!!.readText()
        val forbiddenLegacySymbols = listOf(
            "WarmRoseKeys",
            "WarmAmberKeys",
            "SoftGreenKeys",
            "CoolSlateKeys",
            "WarmRoseTones",
            "WarmAmberTones",
            "SoftGreenTones",
            "CoolSlateTones",
            "tones.bad_boy",
            "tones.playful",
            "tones.warm",
            "tones.calm",
            "social_moves.courtesy",
            "social_moves.share_self",
            "escalation.flirt",
            "escalation.invite",
            "escalation.boundary",
            "escalation.pull_back",
            "directions.follow",
            "directions.expand",
            "directions.express",
            "directions.pivot"
        )
        forbiddenLegacySymbols.forEach { symbol ->
            assertFalse("严禁残留旧 15 策略硬编码词表：$symbol", source.contains(symbol))
        }
        assertTrue("流式占位胶囊应保持固定最小宽 42.dp", ReplyCardDimens.StreamingPlaceholderTagMinWidth.value >= 42f)
    }

    @Test
    fun `sanitizeParallelOptions strips sequential numbering and flow arrows into parallel choices`() {
        assertEquals(
            listOf("问晚饭吃啥", "分享刚看到的晚霞", "吐槽今天加班"),
            sanitizeParallelOptions(listOf("第一步破冰：问晚饭吃啥", "② 分享刚看到的晚霞", "3. 吐槽今天加班"))
        )
        assertEquals(
            listOf("聊周末露营", "顺势约喝咖啡", "聊最近的电影"),
            sanitizeParallelOptions(listOf("聊周末露营 → 顺势约喝咖啡 -> 聊最近的电影", "   "))
        )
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
