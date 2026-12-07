package com.lovebrain.app.data

import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ReplyFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 边界产物的错误映射回归锚（直测 [OpenAiChatWire.classifyApiError]）：
 *
 * 1) 400 + thinking 族的兜底文案：如实提示不支持参数，而非失真描述为“已自动降级”；
 * 2) 分类结果不得把内部标记当文案外泄（控制流在 kind 上，message 只面向用户）。
 */
class DeepSeekRepositoryErrorMappingTest {

    @Test
    fun thinking_400_fallback_allows_bidirectional_retry() {
        // raw 含 thinking 族关键词的 400：双向分别可继续降级直出或切入思考
        val failure = OpenAiChatWire.classifyApiError("Invalid value for thinking", code = 400)
        assertEquals(ReplyFailureKind.ParamUnsupported, failure.kind)
        org.junit.Assert.assertTrue(failure.thinkingParamRejected)
        org.junit.Assert.assertTrue(failure.directModeRejected)
        assertEquals(ReplyFailureKind.ParamUnsupported.userMessage, failure.message)
    }

    @Test
    fun `classification result never carries an internal marker in the user copy`() {
        val samples = listOf(
            OpenAiChatWire.classifyApiError("Unknown parameter: 'thinking'", 400),
            OpenAiChatWire.classifyApiError("unsupported media type", 415),
            OpenAiChatWire.classifyApiError("invalid api key", 401),
            OpenAiChatWire.classifyApiError("insufficient_balance", 402),
            OpenAiChatWire.classifyApiError("", 0)
        )
        samples.forEach { failure ->
            listOf("PARAM_UNSUPPORTED", "CONFIG_ERROR").forEach { marker ->
                assertFalse(
                    "${failure.kind} 的展示文案里不该残留内部标记 $marker：${failure.message}",
                    failure.message.contains(marker)
                )
            }
        }
    }

    @Test
    fun `unknown provider failure keeps a fixed copy on the reply path`() {
        val failure = ProviderFailure(ReplyFailureKind.Unknown("raw english boom"))
        // 未归类的英文原文留在 kind 里供诊断，UI 拿到的是固定话术
        assertEquals("生成失败，请重试", failure.message)
        assertEquals("raw english boom", (failure.kind as ReplyFailureKind.Unknown).rawMessage)
    }
}
