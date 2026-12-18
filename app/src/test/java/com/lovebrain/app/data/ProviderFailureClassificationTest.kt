package com.lovebrain.app.data

import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.normalizeFinishReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 错误分类合同。
 *
 * 点名"错误类型仍可从字符串前缀/异常 message 反推"。
 * 现在分类只发生在 [OpenAiChatWire.classifyApiError] 这一处，产出 typed 结果；
 * 本用例锚定的正是**类型与控制流**，而不是文案前缀——
 * 前缀式判定（CONFIG_ERROR: / PARAM_UNSUPPORTED:）连同 isConfigError/stripConfigPrefix 已删除。
 */
class ProviderFailureClassificationTest {

    private fun classify(raw: String, code: Int = 0) = OpenAiChatWire.classifyApiError(raw, code)

    // ═══ 配置类：降级链必须中断，用户得先去设置页 ═══

    @Test
    fun `auth failures are a config problem`() {
        listOf(
            classify("Invalid API Key provided", 401),
            classify("authentication credentials failed", 0),
            classify("", 403)
        ).forEach {
            assertEquals(ReplyFailureKind.Auth, it.kind)
            assertTrue("${it.message}", it.isConfigProblem)
            assertFalse("配置错不该重试", it.kind.retryable)
        }
    }

    @Test
    fun `missing configuration is a config problem`() {
        val failure = classify("model was not found", 0)
        // 未归到已知家族的英文原文不进 UI：走 Unknown 固定话术
        assertTrue(failure.kind is ReplyFailureKind.Unknown)
        assertEquals("生成失败，请重试", failure.message)
    }

    // ═══ 参数族：可换 thinking wire shape 重试，但不是配置问题 ═══

    @Test
    fun `unsupported thinking parameter allows shape degradation without a prefix`() {
        val failure = classify("Unknown parameter: 'thinking'", 400)
        assertEquals(ReplyFailureKind.ParamUnsupported, failure.kind)
        assertTrue(failure.thinkingParamRejected)
        assertEquals("thinking", failure.rejectedParameter)
        assertFalse("参数不支持不该把用户支到设置页", failure.isConfigProblem)
    }

    @Test
    fun `400 mentioning thinking family stays degradable toward direct or thinking fallback`() {
        val failure = classify("Invalid value for thinking", code = 400)
        assertEquals(ReplyFailureKind.ParamUnsupported, failure.kind)
        assertTrue("400 提及 thinking 族时应继续尝试候选 shape 直至直出", failure.thinkingParamRejected)
        assertTrue("直出下收到该 400 也应允许切入思考", failure.directModeRejected)
        assertEquals(ReplyFailureKind.ParamUnsupported.userMessage, failure.message)
    }

    @Test
    fun `unrelated 400 errors like unsupported model or temperature never trigger thinking retry`() {
        listOf(
            "Unsupported model: gpt-5-ultra" to 400,
            "Model does not support temperature parameter" to 400,
            "does not support temperature" to 422,
            "Unsupported request format" to 0,
            "Thinking is not supported" to 500
        ).forEach { (raw, code) ->
            val failure = classify(raw, code)
            assertFalse(
                "非 thinking 400/422 绝不得误判 thinkingParamRejected：$raw ($code)",
                failure.thinkingParamRejected
            )
            assertFalse(
                "非 thinking 400/422 绝不得误判 directModeRejected：$raw ($code)",
                failure.directModeRejected
            )
            listOf(false, true).forEach { enabled ->
                val attempt = OpenAiChatWire.initialThinkingAttempt(enabled)
                assertFalse(
                    "不得触发 thinking 重试：$raw ($code)",
                    OpenAiChatWire.isThinkingShapeRejection(attempt, failure)
                )
                assertNull(
                    "shouldRetryNextShape 必须返回 null：$raw ($code)",
                    OpenAiChatWire.shouldRetryNextShape(enabled, attempt, failure)
                )
            }
        }
    }

    @Test
    fun `direct mode rejections requiring thinking mark directModeRejected while thinking-not-supported does not`() {
        listOf(
            classify("thinking must be enabled for this model", 400),
            classify("non-thinking mode is not supported", 400),
            classify("enable_thinking cannot be disabled", 400),
            classify("This model requires reasoning", 422),
            classify("不支持直出模式，请开启深度思考", 400)
        ).forEach {
            assertEquals(ReplyFailureKind.ParamUnsupported, it.kind)
            assertTrue(it.thinkingParamRejected)
            assertTrue("应允许从直出自动切思考：${it.rejectedParameter}", it.directModeRejected)
        }

        val onlyRejectsThinking = classify("Thinking mode is not supported for gpt-4o-mini", 400)
        assertTrue(onlyRejectsThinking.thinkingParamRejected)
        assertFalse("明确不支持思考时，不应从直出切思考", onlyRejectsThinking.directModeRejected)

        val extraInput422 = classify("Extra inputs are not permitted: enable_thinking", 422)
        assertTrue(extraInput422.thinkingParamRejected)
        assertFalse(extraInput422.directModeRejected)
        assertEquals("enable_thinking", extraInput422.rejectedParameter)
    }

    // ═══ 视觉/多模态不支持：绝不归为 ParamUnsupported，也绝不触发 thinking 降级重试 ═══

    @Test
    fun `mainstream provider vision rejections map to VisionUnsupported without thinking retry`() {
        val providerErrors = listOf(
            // OpenAI
            classify("Unsupported content type: 'image_url'", 400),
            classify("This model does not support image inputs.", 400),
            classify("Invalid type for 'messages[1].content[1]': expected one of a supported image format", 400),
            // DeepSeek
            classify("deepseek-chat does not support image_url in messages", 400),
            classify("""{"error":{"message":"messages[1].content: invalid type: sequence, expected a string"}}""", 400),
            classify("unknown variant `image_url`, expected `text`", 400),
            // Qwen / DashScope / 智谱 GLM / 豆包 Ark / Moonshot / Kimi / MiniMax / 硅基流动 / OpenRouter / Gemini
            classify("Invalid parameter: image_url is only supported by vision models", 400),
            classify("当前模型不支持图片理解，请切换支持视觉的模型", 400),
            classify("该模型不支持多模态输入", 400),
            classify("模型不支持输入图片", 400),
            classify("不支持图片输入", 400),
            classify("该模型仅支持纯文本对话", 400),
            classify("""{"error":{"code":"1210","message":"Invalid parameter: messages[1].content must be a string"}}""", 400),
            classify("messages.1.content: Input should be a valid string", 400),
            classify("No endpoints found that support image input", 400),
            // OpenRouter 纯文本模型传图返回 404
            classify("""{"error":{"message":"No endpoints found that support image input","code":404}}""", 404),
            classify("No endpoints found that support image input", 404),
            classify("Multimodal input is not supported by this model", 400),
            classify("Unsupported value: 'image_url'", 400),
            // 400/422 明确指向视觉字段的 schema/参数拒收：必须归 VisionUnsupported，绝不落入 ParamUnsupported
            classify("Unknown parameter: 'image_url'", 400),
            classify("Unrecognized request argument: image_url", 400),
            classify("Extra inputs are not permitted: image_url", 422),
            classify("Unknown parameter: 'input_image'", 400),
            classify("Extra inputs are not permitted: messages[1].content[1]", 400),
            // 供应商错误码：只认「模型/接口不支持视觉」族
            classify("""{"error":{"code":"image_url_not_supported","message":""}}""", 400),
            classify("""{"error":{"code":"vision_not_supported","message":""}}""", 400),
            // 无 HTTP code（流式/桥接异常文本）
            classify("model does not support vision", 0)
        )

        providerErrors.forEach { failure ->
            assertEquals("应分类为 VisionUnsupported：${failure.message}", ReplyFailureKind.VisionUnsupported, failure.kind)
            assertEquals(ReplyFailureKind.VisionUnsupported.userMessage, failure.message)
            assertFalse("视觉不支持绝不归为 ParamUnsupported", failure.kind == ReplyFailureKind.ParamUnsupported)
            assertFalse("视觉不支持绝不触发 thinking 参数重试", failure.thinkingParamRejected)
            assertFalse("视觉不支持绝不触发直出切思考重试", failure.directModeRejected)
            assertNull("视觉不支持不归因 thinking 参数", failure.rejectedParameter)
            listOf(false, true).forEach { enabled ->
                val attempt = OpenAiChatWire.initialThinkingAttempt(enabled)
                assertFalse(
                    "isThinkingShapeRejection 必须拒绝视觉错误",
                    OpenAiChatWire.isThinkingShapeRejection(attempt, failure)
                )
                assertEquals(
                    "shouldRetryNextShape 对 VisionUnsupported 必须返回 null",
                    null,
                    OpenAiChatWire.shouldRetryNextShape(enabled, attempt, failure)
                )
            }
        }
    }

    @Test
    fun `even hand-crafted VisionUnsupported failure never triggers thinking retry`() {
        val synthetic = com.lovebrain.app.model.ProviderFailure(
            kind = ReplyFailureKind.VisionUnsupported,
            thinkingParamRejected = true,
            directModeRejected = true
        )
        listOf(false, true).forEach { enabled ->
            val attempt = OpenAiChatWire.initialThinkingAttempt(enabled)
            assertFalse(OpenAiChatWire.isThinkingShapeRejection(attempt, synthetic))
            assertEquals(null, OpenAiChatWire.shouldRetryNextShape(enabled, attempt, synthetic))
        }
    }

    @Test
    fun `vision classification does not misclassify auth rate-limit or non-vision errors`() {
        val auth403 = classify("You do not have permission to use vision models", 403)
        assertEquals(ReplyFailureKind.Auth, auth403.kind)

        val auth401 = classify("Invalid API key for vision endpoint", 401)
        assertEquals(ReplyFailureKind.Auth, auth401.kind)

        val rate429 = classify("Rate limit exceeded for image_url requests", 429)
        assertEquals(ReplyFailureKind.RateLimited, rate429.kind)

        val balance402 = classify("Insufficient balance for multimodal model", 402)
        assertEquals(ReplyFailureKind.InsufficientBalance, balance402.kind)

        val imageGen = classify("This model does not support image generation", 400)
        assertTrue("生图接口不支持不应误判为视觉理解不支持", imageGen.kind != ReplyFailureKind.VisionUnsupported)

        val notFound404 = classify("No endpoints found for model foo/bar", 404)
        assertTrue("普通 404 模型不存在不应误判为视觉不支持", notFound404.kind != ReplyFailureKind.VisionUnsupported)

        val media415 = classify("unsupported media type", 415)
        assertTrue("HTTP 415 非 JSON 多模态数组报错不应误判", media415.kind != ReplyFailureKind.VisionUnsupported)
    }

    // ═══ 图片资源故障：真多模态模型遇到坏图也会回这些，绝不能误报成「模型不支持视觉」 ═══

    @Test
    fun `image asset faults are not mistaken for a non-vision model`() {
        val assetFaults = listOf(
            // 错误码族：invalid_image_* / unsupported_image_* 是图片本身的问题
            classify("""{"error":{"code":"invalid_image_url","message":"Invalid image URL or unsupported image format"}}""", 400),
            classify("""{"error":{"code":"invalid_image_format","message":""}}""", 400),
            classify("""{"error":{"code":"invalid_image_data","message":""}}""", 400),
            classify("""{"error":{"code":"unsupported_image_type","message":""}}""", 400),
            // 格式 / 数据损坏 / 解码失败
            classify("invalid image url: expected image_url.url to be a supported format", 400),
            classify("Invalid image data", 400),
            classify("Could not process image data", 400),
            classify("The image format is not supported. Supported formats: png, jpeg, webp, gif", 400),
            classify("Unsupported image format", 400),
            classify("unsupported image type: image/heic", 400),
            classify("image_url.url: the image could not be decoded", 400),
            classify("Unable to process the image", 400),
            classify("Image parsing failed", 400),
            // 体积过大
            classify("The image you provided is too large. Max size is 20MB", 400),
            classify("image exceeds maximum allowed size", 400),
            classify("Image is too large to process", 400),
            // 下载失败
            classify("Failed to download image from url: 403 Forbidden", 400),
            classify("Image download timed out", 400),
            classify("Could not fetch image url", 400),
            // 中文厂商
            classify("下载图片失败", 400),
            classify("图片格式不支持，请上传 jpg/png", 400),
            classify("图片过大，请压缩后重试", 400),
            classify("图片损坏，无法解析", 400)
        )
        assetFaults.forEach { failure ->
            assertFalse(
                "坏图不是模型不支持视觉，不得把用户支去换模型：${failure.message}",
                failure.kind == ReplyFailureKind.VisionUnsupported
            )
            // 被拒的是图片本身：既不是 thinking 参数问题，也不该把英文原文甩给用户
            assertFalse("图片资源故障不得归为 ParamUnsupported", failure.kind == ReplyFailureKind.ParamUnsupported)
            assertEquals("图片资源故障应使用专用中文提示", "图片无法被模型读取，请换一张或重新上传", failure.message)
            assertFalse("图片资源故障不得触发 thinking 参数重试", failure.thinkingParamRejected)
            assertFalse("图片资源故障不得触发直出切思考重试", failure.directModeRejected)
            assertNull("图片资源故障不归因任何参数", failure.rejectedParameter)
            assertTrue("坏图可重试（换一张截图即可）", failure.kind.retryable)
        }
    }

    @Test
    fun `an image asset fault never triggers a thinking shape resend`() {
        // 报文带 "unsupported"/"invalid" 字样：没有早退路径时会被当成 thinking 参数拒收而整包重发坏图
        listOf(
            "Unsupported image format" to 400,
            "unsupported_image_type" to 400,
            "invalid image data" to 0,
            "图片格式不支持" to 422
        ).forEach { (raw, code) ->
            val failure = classify(raw, code)
            listOf(false, true).forEach { enabled ->
                val attempt = OpenAiChatWire.initialThinkingAttempt(enabled)
                assertFalse(
                    "坏图不得触发 thinking 重发：$raw",
                    OpenAiChatWire.isThinkingShapeRejection(attempt, failure)
                )
                assertEquals(null, OpenAiChatWire.shouldRetryNextShape(enabled, attempt, failure))
            }
        }
        // 纯文本模型把 content 数组当非法类型——这才是真的不支持视觉，与上面的坏图区分开
        assertEquals(
            ReplyFailureKind.VisionUnsupported,
            classify("""{"error":{"message":"messages[1].content: invalid type: sequence, expected a string"}}""", 400).kind
        )
    }

    // ═══ HTTP 413：请求体过大，归 ContextTooLong 且绝不触发 thinking 重发 ═══

    @Test
    fun `http 413 maps to ContextTooLong and never resends the oversized payload`() {
        val bodies = listOf(
            """{"error":{"message":"Payload Too Large","type":"request_too_large"}}""",
            "request entity too large",
            // 报文带 "unsupported" 字样：必须先于 ParamUnsupported 短路
            "unsupported image size, request body too large",
            ""
        )
        bodies.forEach { body ->
            val failure = classify(body, 413)
            assertEquals("413 归 ContextTooLong：$body", ReplyFailureKind.ContextTooLong, failure.kind)
            assertTrue("413 不是配置问题", !failure.isConfigProblem)
            assertTrue("413 应可重试", failure.kind.retryable)
            assertFalse("413 绝不触发 thinking 参数重试", failure.thinkingParamRejected)
            assertFalse("413 绝不触发直出切思考重试", failure.directModeRejected)
            assertEquals(null, failure.rejectedParameter)
            // 专用话术：点明是图片体积，且不把英文原文甩给用户
            assertTrue("话术应指向图片体积：${failure.message}", failure.message.contains("图片"))
            assertFalse(
                "不得把英文原文甩给用户：${failure.message}",
                Regex("[a-z]{8,}").containsMatchIn(failure.message.lowercase())
            )
            listOf(false, true).forEach { enabled ->
                val attempt = OpenAiChatWire.initialThinkingAttempt(enabled)
                assertEquals(null, OpenAiChatWire.shouldRetryNextShape(enabled, attempt, failure))
            }
        }
        // 同一句话术配 400 仍是坏图（不是 413），不得误归 ContextTooLong
        assertTrue(classify("unsupported image size, request body too large", 400).kind != ReplyFailureKind.ContextTooLong)
    }

    // ═══ SSE 帧前缀：标准 `data: {...}` 与无空格 `data:{...}` 都要能读 ═══

    @Test
    fun `sse data payload accepts both spaced and unspaced data prefixes`() {
        val frame = """{"choices":[{"delta":{"content":"你好"}}]}"""
        listOf("data: $frame", "data:$frame", "data:   $frame", "data:$frame   ").forEach { line ->
            assertEquals("帧前缀空格可省略：$line", frame, OpenAiChatWire.sseDataPayload(line))
        }
        assertEquals("[DONE]", OpenAiChatWire.sseDataPayload("data: [DONE]"))
        assertEquals("[DONE]", OpenAiChatWire.sseDataPayload("data:[DONE]"))
        // 非 data 行、空行、仅前缀无载荷：都返回 null 由调用方跳过
        listOf("", "   ", ": keep-alive", "event: message", "id: 3", "datax: {}", " Data: {}").forEach { line ->
            assertNull("应跳过：'$line'", OpenAiChatWire.sseDataPayload(line))
        }
        // 无空格前缀不得误吞其它字段名
        assertEquals("{}", OpenAiChatWire.sseDataPayload("data: {}"))
    }

    // ═══ 运行期错误：可重试，绝不能误判成配置问题 ═══

    @Test
    fun `runtime failures stay retryable and are not config problems`() {
        val cases = listOf(
            classify("Insufficient Balance", 402) to ReplyFailureKind.InsufficientBalance,
            classify("Your account is rate limited", 429) to ReplyFailureKind.RateLimited,
            classify("内容命中 sensitive 词", 0) to ReplyFailureKind.ContentFiltered,
            classify("context_length_exceeded", 0) to ReplyFailureKind.ContextTooLong,
            classify("server is busy", 503) to ReplyFailureKind.ServerBusy,
            classify("read timed out", 0) to ReplyFailureKind.Timeout,
            classify("Unable to resolve host api.deepseek.com", 0) to ReplyFailureKind.Network
        )
        cases.forEach { (failure, expected) ->
            assertEquals(expected, failure.kind)
            assertFalse("${expected} 不该被当成配置错", failure.isConfigProblem)
            assertTrue("${expected} 应当可重试", failure.kind.retryable)
        }
    }

    @Test
    fun `every classified kind carries user-facing copy`() {
        val samples = listOf(
            classify("Invalid API Key", 401),
            classify("Insufficient Balance", 402),
            classify("rate limit", 429),
            classify("content_filter", 0),
            classify("context_length", 0),
            classify("overloaded", 503),
            classify("timeout", 0),
            classify("failed to connect", 0),
            classify("bad gateway", 502),
            classify("internal error", 500),
            classify("This model does not support image inputs", 400),
            classify("当前模型不支持图片理解", 400)
        )
        samples.forEach { failure ->
            assertTrue("文案不能为空：${failure.kind}", failure.message.isNotBlank())
            assertFalse("不得把英文原文甩给用户：${failure.message}",
                Regex("[a-z]{8,}").containsMatchIn(failure.message.lowercase()))
        }
    }

    @Test
    fun `gateway and 5xx copy distinguish the two sources`() {
        assertEquals("网关错误，稍后再试", classify("", 502).message)
        assertEquals("服务暂时开小差，稍后再试", classify("", 500).message)
        assertEquals("服务繁忙，稍后再试", classify("server is busy", 0).message)
    }

    // ═══ 异常侧：按类型分类，不解析 message 文本 ═══

    @Test
    fun `socket timeout maps to Timeout not by message`() {
        val failure = com.lovebrain.app.model.ProviderFailure.fromThrowable(
            java.net.SocketTimeoutException("timeout of 30000ms exceeded")
        )
        assertEquals(ReplyFailureKind.Timeout, failure.kind)
        // 已归类的错误换成固定话术，不把英文原文甩给用户
        assertEquals(ReplyFailureKind.Timeout.userMessage, failure.message)
    }

    @Test
    fun `io exception maps to Network`() {
        val failure = com.lovebrain.app.model.ProviderFailure.fromThrowable(
            java.io.IOException("unexpected end of stream")
        )
        assertEquals(ReplyFailureKind.Network, failure.kind)
    }

    @Test
    fun `own business exceptions keep their finished copy`() {
        val failure = com.lovebrain.app.model.ProviderFailure.fromThrowable(
            IllegalStateException("锦囊返回格式异常")
        )
        assertTrue(failure.kind is ReplyFailureKind.Unknown)
        assertEquals("锦囊返回格式异常", failure.message)
    }

    @Test
    fun `provider failure exception survives the throwable bridge unchanged`() {
        val original = classify("Insufficient Balance", 402)
        val failure = com.lovebrain.app.model.ProviderFailure.fromThrowable(
            com.lovebrain.app.model.ProviderFailureException(original)
        )
        assertEquals(original, failure)
    }

    // ═══ SSE 帧解析：finish_reason 透传与 HTTP 200 流内嵌 error 载荷 ═══

    @Test
    fun `parseChunk propagates finish_reason excluding JsonNull and preserves usage tail`() {
        val nullFinish = OpenAiChatWire.parseChunk(
            """{"choices":[{"delta":{"content":"你好"},"finish_reason":null}]}"""
        )
        assertEquals("你好", nullFinish.content)
        assertNull("JsonNull finish_reason 必须排除为 null", nullFinish.finishReason)
        assertNull(nullFinish.usageRoot)
        assertNull(nullFinish.errorRoot)

        val stopFrame = OpenAiChatWire.parseChunk(
            """{"choices":[{"delta":{},"finish_reason":"stop"}]}"""
        )
        assertNull(stopFrame.content)
        assertEquals("stop", stopFrame.finishReason)
        assertNull(stopFrame.errorRoot)

        val lengthFrame = OpenAiChatWire.parseChunk(
            """{"choices":[{"delta":{},"finish_reason":"length"}]}"""
        )
        assertEquals("length", lengthFrame.finishReason)

        val filterFrame = OpenAiChatWire.parseChunk(
            """{"choices":[{"delta":{},"finish_reason":"content_filter"}]}"""
        )
        assertEquals("content_filter", filterFrame.finishReason)

        val usageOnly = OpenAiChatWire.parseChunk(
            """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":34}}"""
        )
        assertNull(usageOnly.content)
        assertNull(usageOnly.finishReason)
        assertNotNull("usage 尾帧必须保留整颗 usageRoot", usageOnly.usageRoot)
        assertNull(usageOnly.errorRoot)
    }

    @Test
    fun `parseChunk detects HTTP 200 inline error frames and classifies them`() {
        val rateLimitFrame = OpenAiChatWire.parseChunk(
            """{"error":{"code":429,"message":"Rate limit exceeded"}}"""
        )
        assertNotNull("流内嵌 error 对象必须被识别", rateLimitFrame.errorRoot)
        assertNull(rateLimitFrame.content)
        assertNull(rateLimitFrame.finishReason)
        assertEquals(
            ReplyFailureKind.RateLimited,
            OpenAiChatWire.classifyStreamError(rateLimitFrame.errorRoot!!).kind
        )

        val contentFilterFrame = OpenAiChatWire.parseChunk(
            """{"error":{"code":"content_filter","message":"blocked by content_filter"}}"""
        )
        assertNotNull(contentFilterFrame.errorRoot)
        assertEquals(
            ReplyFailureKind.ContentFiltered,
            OpenAiChatWire.classifyStreamError(contentFilterFrame.errorRoot!!).kind
        )

        val authFrame = OpenAiChatWire.parseChunk(
            """{"error":{"code":401,"message":"Invalid API key"}}"""
        )
        assertEquals(
            ReplyFailureKind.Auth,
            OpenAiChatWire.classifyStreamError(authFrame.errorRoot!!).kind
        )

        val stringErrorFrame = OpenAiChatWire.parseChunk(
            """{"error":"server is busy"}"""
        )
        assertNotNull("字符串型流内嵌 error 必须被识别", stringErrorFrame.errorRoot)
        assertEquals(
            ReplyFailureKind.ServerBusy,
            OpenAiChatWire.classifyStreamError(stringErrorFrame.errorRoot!!).kind
        )

        // error:null 或空 error 对象不得误报，仍按正常增量帧解析
        val benignNullError = OpenAiChatWire.parseChunk(
            """{"error":null,"choices":[{"delta":{"content":"正常"},"finish_reason":null}]}"""
        )
        assertNull(benignNullError.errorRoot)
        assertEquals("正常", benignNullError.content)

        val benignEmptyError = OpenAiChatWire.parseChunk(
            """{"error":{},"choices":[{"delta":{"content":"继续"},"finish_reason":"stop"}]}"""
        )
        assertNull(benignEmptyError.errorRoot)
        assertEquals("继续", benignEmptyError.content)
        assertEquals("stop", benignEmptyError.finishReason)
    }

    @Test
    fun `classifyApiError maps finish_reason length and content_filter payloads`() {
        assertEquals(
            ReplyFailureKind.ContentFiltered,
            classify("""{"choices":[{"delta":{},"finish_reason":"content_filter"}]}""", 0).kind
        )
        assertEquals(
            ReplyFailureKind.ContextTooLong,
            classify("""{"choices":[{"delta":{},"finish_reason":"length"}]}""", 0).kind
        )
    }
}
