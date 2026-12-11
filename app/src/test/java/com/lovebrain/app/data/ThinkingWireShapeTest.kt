package com.lovebrain.app.data

import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 任务级 `enableThinking` 请求体契约与 5 级 wire shape 降级链决策测试。
 */
class ThinkingWireShapeTest {

    private fun config() = ProviderRequestConfig(
        ticketId = "t",
        apiKey = "k",
        baseUrl = "https://x.example.com/v1/chat/completions",
        model = "m"
    )

    private fun body(enableThinking: Boolean, shape: Int = 0): JsonObject =
        Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = config(),
                systemPrompt = "s",
                userPrompt = "u",
                temperature = 0.7,
                stream = false,
                enableThinking = enableThinking,
                thinkingShapeIndex = shape
            )
        ).jsonObject

    private fun JsonObject.thinkingKeys() =
        keys.filter { it in setOf("thinking", "reasoning_effort", "enable_thinking") }

    // ═══════════ enableThinking == false：绝不注入任何 thinking 族字段 ═══════════

    @Test
    fun `disabled thinking emits zero thinking family fields`() {
        val body = body(enableThinking = false)
        assertTrue("关闭思考时不得向通用 OpenAI 协议注入非标准字段：${body.thinkingKeys()}", body.thinkingKeys().isEmpty())
    }

    @Test
    fun `disabled thinking emits zero thinking fields regardless of shape index`() {
        (0..5).forEach { shape ->
            assertTrue("shape=$shape", body(enableThinking = false, shape = shape).thinkingKeys().isEmpty())
        }
    }

    @Test
    fun `disabled thinking still carries the standard chat completion fields`() {
        val body = body(enableThinking = false)
        assertEquals("m", body["model"]!!.jsonPrimitive.content)
        assertEquals(setOf("model", "temperature", "response_format", "messages"), body.keys)
    }

    // ═══════════ enableThinking == true：按 5 级 shape 依次降级到 none ═══════════

    @Test
    fun `enabled thinking shape 0 sends reasoning_effort high`() {
        val body = body(enableThinking = true, shape = 0)
        assertEquals(listOf("reasoning_effort"), body.thinkingKeys())
        assertEquals("high", body["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test
    fun `enabled thinking shape 1 sends thinking type enabled with reasoning_effort high`() {
        val body = body(enableThinking = true, shape = 1)
        assertEquals(listOf("thinking"), body.thinkingKeys())
        val thinking = body["thinking"]!!.jsonObject
        assertEquals("enabled", thinking["type"]!!.jsonPrimitive.content)
        assertEquals("high", thinking["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test
    fun `enabled thinking shape 2 sends thinking type enabled only`() {
        val body = body(enableThinking = true, shape = 2)
        assertEquals(listOf("thinking"), body.thinkingKeys())
        val thinking = body["thinking"]!!.jsonObject
        assertEquals("enabled", thinking["type"]!!.jsonPrimitive.content)
        assertFalse(thinking.containsKey("reasoning_effort"))
    }

    @Test
    fun `enabled thinking shape 3 sends enable_thinking true`() {
        val body = body(enableThinking = true, shape = 3)
        assertEquals(listOf("enable_thinking"), body.thinkingKeys())
        assertTrue(body["enable_thinking"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `enabled thinking shape 4 sends no thinking field at all`() {
        assertTrue(body(enableThinking = true, shape = 4).thinkingKeys().isEmpty())
    }

    @Test
    fun `degradation walks all 5 shapes in order and stops after none`() {
        assertEquals(1, OpenAiChatWire.nextThinkingShape(0))
        assertEquals(2, OpenAiChatWire.nextThinkingShape(1))
        assertEquals(3, OpenAiChatWire.nextThinkingShape(2))
        assertEquals(4, OpenAiChatWire.nextThinkingShape(3))
        assertNull(OpenAiChatWire.nextThinkingShape(4))
        assertNull(OpenAiChatWire.nextThinkingShape(5))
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
    fun `the failure surfaced when param or thinking 400 hits is classified ParamUnsupported and degradable`() {
        val failure: ProviderFailure = OpenAiChatWire.classifyApiError("Invalid value for thinking", 400)
        assertTrue(failure.thinkingParamRejected)
        assertTrue(failure.directModeRejected)
        assertEquals(ReplyFailureKind.ParamUnsupported, failure.kind)
    }

    // ═══════════ 双向自动切换：思考退化直出、直出受拒切思考 ═══════════

    @Test
    fun `disabled thinking never resends on a 400 even when unrelated field says unsupported`() {
        listOf(
            "Unknown parameter: 'stream_options'" to 400,
            "unsupported value: response_format" to 400,
            "invalid field: messages[0].content" to 400
        ).forEach { (raw, code) ->
            val failure = OpenAiChatWire.classifyApiError(raw, code)
            assertTrue("夹具本身必须是会被标成参数拒绝的错误：$raw", failure.thinkingParamRejected)
            assertFalse("无关字段不得触发切入思考：$raw", failure.directModeRejected)
            assertNull(
                "直出遇无关 400 不得重试（$raw）",
                OpenAiChatWire.shouldRetryNextShape(
                    initialThinking = false,
                    current = OpenAiChatWire.initialThinkingAttempt(false),
                    failure = failure
                )
            )
        }
    }

    @Test
    fun `enabled thinking walks all shapes in order to direct none then stops`() {
        val rejected = OpenAiChatWire.classifyApiError("Unknown parameter: 'thinking'", 400)
        val requiredOnDirect = OpenAiChatWire.classifyApiError("thinking must be enabled", 400)

        var attempt = OpenAiChatWire.initialThinkingAttempt(enableThinking = true)
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 0), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 1), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 2), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 3), attempt)

        // shape 3 之后自动切到无参数直出 (false, 4)
        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 4), attempt)

        // 直出仍败时即使对方再喊需要思考也不许回头死循环
        assertNull(OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected))
        assertNull(OpenAiChatWire.shouldRetryNextShape(true, attempt, requiredOnDirect))
    }

    @Test
    fun `disabled thinking escalates into thinking shapes 0 to 3 when direct is rejected then stops`() {
        val directRejected = OpenAiChatWire.classifyApiError("thinking must be enabled", 400)
        val shapeRejected = OpenAiChatWire.classifyApiError("Unknown parameter: 'reasoning_effort'", 400)

        var attempt = OpenAiChatWire.initialThinkingAttempt(enableThinking = false)
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 4), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, directRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 0), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 1), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 2), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 3), attempt)

        // 0..3 试完后不得再退回已经失败过的直出 4
        assertNull(OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected))
    }

    @Test
    fun `a failure that is not a thinking rejection never triggers a resend in either mode`() {
        val nonRejected = ProviderFailure(ReplyFailureKind.RateLimited)
        assertFalse(nonRejected.thinkingParamRejected)
        assertFalse(nonRejected.directModeRejected)
        listOf(false, true).forEach { enabled ->
            assertNull(
                OpenAiChatWire.shouldRetryNextShape(
                    initialThinking = enabled,
                    current = OpenAiChatWire.initialThinkingAttempt(enabled),
                    failure = nonRejected
                )
            )
        }
    }

    @Test
    fun `both repository retry loops go through the single degradation rule`() {
        val file = File("src/main/java/com/lovebrain/app/data/DeepSeekRepository.kt").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/data/DeepSeekRepository.kt")
        assertTrue("找不到 $file", file.isFile)
        val code = SourceScan.maskComments(file.readText(Charsets.UTF_8))
        assertEquals(
            "流式与非流式两条降级循环各调用一次同一缓存会话",
            2,
            Regex("""shape(?:::|\.)advance\b""").findAll(code).count()
        )
        val cache = file.resolveSibling("ThinkingShapeCache.kt")
        val cacheCode = SourceScan.maskComments(cache.readText(Charsets.UTF_8))
        assertTrue(cacheCode.contains("OpenAiChatWire.shouldRetryNextShape("))
        assertTrue(cacheCode.contains("OpenAiChatWire.isThinkingShapeRejection("))
        assertFalse(
            "降级循环里不许再读裸的 thinkingParamRejected 自己判",
            Regex("""takeIf\s*\{\s*it\.thinkingParamRejected\s*\}""").containsMatchIn(code)
        )
    }
}
