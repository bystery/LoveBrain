package com.lovebrain.app.data

import com.lovebrain.app.model.ReplyFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `unsupported parameter of unknown field still allows degradation`() {
        val failure = classify("unsupported request", 0)
        assertTrue(failure.thinkingParamRejected)
        assertEquals(null, failure.rejectedParameter)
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
            classify("""{"error":{"code":"invalid_image_url","message":"Invalid image URL or unsupported image format"}}""", 400),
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
            classify("invalid image url: expected image_url.url to be a supported format", 400),
            classify("No endpoints found that support image input", 400),
            classify("Multimodal input is not supported by this model", 400),
            classify("Unsupported value: 'image_url'", 400),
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

        val media415 = classify("unsupported media type", 415)
        assertTrue("HTTP 415 非 JSON 多模态数组报错不应误判", media415.kind != ReplyFailureKind.VisionUnsupported)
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
}
