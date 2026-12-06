package com.lovebrain.app.data

import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * thinking 参数族的请求体契约与降级链决策。
 *
 * 审计问题 2：v1.5 重构后 `thinkingShapeIndex` 恒为 0，直出模式也被强制塞进
 * `"thinking": {"type": "disabled"}`——通用 OpenAI 兼容供应商测连绿灯、一生成就 400。
 */
class ThinkingWireShapeTest {

    private fun config(thinkingMode: Int) = ProviderRequestConfig(
        ticketId = "t", apiKey = "k", baseUrl = "https://x.example.com/v1/chat/completions",
        model = "m", thinkingMode = thinkingMode
    )

    private fun body(thinkingMode: Int, shape: Int = 0, override: Int? = null): JsonObject =
        Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(config(thinkingMode), "s", "u", 0.7, stream = false, override, shape)
        ).jsonObject

    private fun JsonObject.thinkingKeys() = keys.filter { it in setOf("thinking", "reasoning_effort", "enable_thinking") }

    // ═══════════ tMode == 0：绝不注入任何 thinking 族字段 ═══════════

    @Test
    fun `direct mode sends no thinking family field`() {
        val body = body(thinkingMode = 0)
        assertTrue("直出不得向通用 OpenAI 协议注入非标准字段：${body.thinkingKeys()}", body.thinkingKeys().isEmpty())
    }

    @Test
    fun `direct mode sends no thinking family field regardless of shape index`() {
        // 降级索引对直出无意义：任何 shape 都不该让 thinking 字段复活
        (0..5).forEach { shape ->
            assertTrue("shape=$shape", body(thinkingMode = 0, shape = shape).thinkingKeys().isEmpty())
        }
    }

    @Test
    fun `an explicit override to direct mode strips thinking even when the provider has it enabled`() {
        assertTrue(body(thinkingMode = 1, override = 0).thinkingKeys().isEmpty())
    }

    @Test
    fun `an out-of-range thinking mode is clamped before deciding what to send`() {
        // 夹取规则是既有的 coerceIn(0, 1)：负值夹到 0（直出，不发），大于 1 的值夹到 1（思考，按 shape 发）
        assertTrue(body(thinkingMode = -1).thinkingKeys().isEmpty())
        assertEquals(listOf("thinking"), body(thinkingMode = 7).thinkingKeys())
    }

    @Test
    fun `direct mode still carries the standard chat completion fields`() {
        val body = body(thinkingMode = 0)
        // 去掉 thinking 不等于请求体残缺：标准字段一个不少
        assertEquals("m", body["model"].toString().trim('"'))
        assertEquals(setOf("model", "temperature", "response_format", "messages"), body.keys)
    }

    // ═══════════ tMode == 1：按 shape 发一种，逐级降级到 none ═══════════

    @Test
    fun `thinking mode shape 0 sends thinking type enabled`() {
        val body = body(thinkingMode = 1, shape = 0)
        assertEquals("enabled", body["thinking"]!!.jsonObject["type"].toString().trim('"'))
        assertEquals(listOf("thinking"), body.thinkingKeys())
    }

    @Test
    fun `thinking mode shape 1 sends reasoning_effort only`() {
        assertEquals(listOf("reasoning_effort"), body(thinkingMode = 1, shape = 1).thinkingKeys())
    }

    @Test
    fun `thinking mode shape 2 sends enable_thinking only`() {
        assertEquals(listOf("enable_thinking"), body(thinkingMode = 1, shape = 2).thinkingKeys())
    }

    @Test
    fun `thinking mode shape 3 sends no thinking field at all`() {
        // 四种候选的最后一种是「不带参数」：连 none 都被拒才认定不是 thinking 参数的问题
        assertTrue(body(thinkingMode = 1, shape = 3).thinkingKeys().isEmpty())
    }

    @Test
    fun `degradation walks every shape in order and stops after none`() {
        assertEquals(1, OpenAiChatWire.nextThinkingShape(0))
        assertEquals(2, OpenAiChatWire.nextThinkingShape(1))
        assertEquals(3, OpenAiChatWire.nextThinkingShape(2))
        // "none" 之后没有下一种：链到此为止，不得无限重发
        assertNull(OpenAiChatWire.nextThinkingShape(3))
        assertNull(OpenAiChatWire.nextThinkingShape(4))
    }

    // ═══════════ 探测体 ═══════════

    @Test
    fun `the connection probe body never carries a thinking field`() {
        val probe = Json.parseToJsonElement(OpenAiChatWire.minimalProbeBody("m")).jsonObject
        assertTrue(probe.thinkingKeys().isEmpty())
    }

    // ═══════════ 分类：哪些错误才允许换 shape 重试 ═══════════

    @Test
    fun `an explicitly rejected parameter is degradable`() {
        val failure = OpenAiChatWire.classifyApiError("Unknown parameter: 'thinking'", 400)
        assertTrue(failure.thinkingParamRejected)
        assertEquals(ReplyFailureKind.ParamUnsupported, failure.kind)
    }

    @Test
    fun `a non-parameter failure is never degradable`() {
        // 认证、限流、网络错误换 shape 重发毫无意义，只会把用户的 Key 再错发几次
        listOf(
            "invalid api key" to 401,
            "rate limit" to 429,
            "Unable to resolve host" to 0,
            "server is busy" to 503
        ).forEach { (raw, code) ->
            assertFalse("'$raw' 不该触发 thinking 降级", OpenAiChatWire.classifyApiError(raw, code).thinkingParamRejected)
        }
    }

    @Test
    fun `the failure surfaced after the chain is exhausted is the classified provider failure`() {
        // 链用尽后交给调用方的必须还是 typed ProviderFailure——下游按 kind 决定控制流，不读字符串
        val failure: ProviderFailure = OpenAiChatWire.classifyApiError("Invalid value for thinking", 400)
        assertFalse(failure.thinkingParamRejected)
        assertEquals(ReplyFailureKind.ParamUnsupported, failure.kind)
    }

    // ═══════════ 降级门控：只有思考模式才换 shape 重发 ═══════════

    @Test
    fun `direct mode never resends on a 400 even when the body says unsupported`() {
        // 直出请求体里没有任何 thinking 族字段，供应商报的 unsupported 不可能是在说它。
        // 旧实现不检 thinking 模式，把完全相同的载荷连发 4 次。
        listOf(
            "Unknown parameter: 'stream_options'" to 400,
            "unsupported value: response_format" to 400,
            "invalid field: messages[0].content" to 400
        ).forEach { (raw, code) ->
            val failure = OpenAiChatWire.classifyApiError(raw, code)
            assertTrue("夹具本身必须是会被标成参数拒绝的错误：$raw", failure.thinkingParamRejected)
            (0..3).forEach { shape ->
                assertNull("直出模式 shape=$shape 不得换 shape 重发（$raw）",
                    OpenAiChatWire.shouldRetryNextShape(thinking = 0, rejected = true, currentShape = shape))
            }
        }
    }

    @Test
    fun `thinking mode walks the shapes in order and stops after none`() {
        assertEquals(1, OpenAiChatWire.shouldRetryNextShape(thinking = 1, rejected = true, currentShape = 0))
        assertEquals(2, OpenAiChatWire.shouldRetryNextShape(thinking = 1, rejected = true, currentShape = 1))
        assertEquals(3, OpenAiChatWire.shouldRetryNextShape(thinking = 1, rejected = true, currentShape = 2))
        // 连「不带参数」都被拒：没有下一种，不得无限重发
        assertNull(OpenAiChatWire.shouldRetryNextShape(thinking = 1, rejected = true, currentShape = 3))
    }

    @Test
    fun `a failure that is not a thinking rejection never triggers a resend in either mode`() {
        // 认证、限流、网络错误换 shape 重发毫无意义，只会把用户的 Key 再错发几次
        listOf(0, 1).forEach { thinking ->
            assertNull(OpenAiChatWire.shouldRetryNextShape(thinking, rejected = false, currentShape = 0))
        }
    }

    @Test
    fun `both repository retry loops go through the single degradation rule`() {
        // 形状闸：流式与非流式两条循环都必须经 shouldRetryNextShape 判定。
        // 任何一处绕过它去读裸的 thinkingParamRejected，上面三格纯函数判据照样绿，却挡不住盲目重发。
        val file = File("src/main/java/com/lovebrain/app/data/DeepSeekRepository.kt").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/data/DeepSeekRepository.kt")
        assertTrue("尺接错了文件，找不到 $file", file.isFile)
        val code = SourceScan.maskComments(file.readText(Charsets.UTF_8))
        assertEquals("流式与非流式两条降级循环各调用一次唯一判据",
            2, Regex("""OpenAiChatWire\.shouldRetryNextShape\(""").findAll(code).count())
        assertFalse("降级循环里不许再读裸的 thinkingParamRejected 自己判",
            Regex("""takeIf\s*\{\s*it\.thinkingParamRejected\s*\}""").containsMatchIn(code))
    }
}
