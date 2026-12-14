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

    // ═══════════ enableThinking == false：首选显式 disabled，拒收后降级为不带任何参数 ═══════════

    @Test
    fun `direct mode first attempt explicitly disables thinking`() {
        val body = body(enableThinking = false, shape = OpenAiChatWire.DIRECT_SHAPE_INDEX)
        val thinking = body["thinking"]!!.jsonObject
        assertEquals("disabled", thinking["type"]!!.jsonPrimitive.content)
        assertFalse(thinking.containsKey("reasoning_effort"))
    }

    @Test
    fun `direct mode fallback shape emits zero thinking family fields`() {
        (1..5).forEach { shape ->
            assertTrue("shape=$shape", body(enableThinking = false, shape = shape).thinkingKeys().isEmpty())
        }
    }

    @Test
    fun `direct mode still carries the standard chat completion fields`() {
        val body = body(enableThinking = false, shape = 1)
        assertEquals("m", body["model"]!!.jsonPrimitive.content)
        assertEquals(setOf("model", "temperature", "response_format", "messages"), body.keys)
    }

    // ═══════════ enableThinking == true：按思考链 shape 2..5 依次降级到直出兜底 ═══════════

    @Test
    fun `enabled thinking shape 2 sends reasoning_effort high`() {
        val body = body(enableThinking = true, shape = 2)
        assertEquals(listOf("reasoning_effort"), body.thinkingKeys())
        assertEquals("high", body["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test
    fun `enabled thinking shape 3 sends thinking type enabled with reasoning_effort high`() {
        val body = body(enableThinking = true, shape = 3)
        assertEquals(listOf("thinking"), body.thinkingKeys())
        val thinking = body["thinking"]!!.jsonObject
        assertEquals("enabled", thinking["type"]!!.jsonPrimitive.content)
        assertEquals("high", thinking["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test
    fun `enabled thinking shape 4 sends thinking type enabled only`() {
        val body = body(enableThinking = true, shape = 4)
        assertEquals(listOf("thinking"), body.thinkingKeys())
        val thinking = body["thinking"]!!.jsonObject
        assertEquals("enabled", thinking["type"]!!.jsonPrimitive.content)
        assertFalse(thinking.containsKey("reasoning_effort"))
    }

    @Test
    fun `enabled thinking shape 5 sends enable_thinking true`() {
        val body = body(enableThinking = true, shape = 5)
        assertEquals(listOf("enable_thinking"), body.thinkingKeys())
        assertTrue(body["enable_thinking"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `enabled thinking shape 1 sends no thinking field at all`() {
        assertTrue(body(enableThinking = true, shape = 1).thinkingKeys().isEmpty())
    }

    @Test
    fun `escalated thinking retries run on low latency reasoning effort`() {
        val body = Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = config(),
                systemPrompt = "s",
                userPrompt = "u",
                temperature = 0.7,
                stream = false,
                enableThinking = true,
                thinkingShapeIndex = 2,
                escalatedFromDirect = true
            )
        ).jsonObject
        assertEquals("low", body["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test
    fun `degradation walks all shapes in order and stops after enable_thinking`() {
        assertEquals(1, OpenAiChatWire.nextThinkingShape(0))
        assertEquals(2, OpenAiChatWire.nextThinkingShape(1))
        assertEquals(3, OpenAiChatWire.nextThinkingShape(2))
        assertEquals(4, OpenAiChatWire.nextThinkingShape(3))
        assertEquals(5, OpenAiChatWire.nextThinkingShape(4))
        assertNull(OpenAiChatWire.nextThinkingShape(5))
        assertNull(OpenAiChatWire.nextThinkingShape(6))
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

    // ═══════════ 双向自动切换：显式 disabled 降无参直出、直出受拒升级思考链 ═══════════

    @Test
    fun `direct mode never resends on a 400 about an unrelated field`() {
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
    fun `direct explicit disabled falls back to bare direct when the field is rejected`() {
        val rejected = OpenAiChatWire.classifyApiError("Unknown parameter: 'thinking'", 400)
        val attempt = OpenAiChatWire.initialThinkingAttempt(enableThinking = false)
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 0), attempt)

        val next = OpenAiChatWire.shouldRetryNextShape(false, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 1), next)
        assertFalse("参数被拒不等于被强制要求思考，不得升级思考链", next.escalatedFromDirect)
    }

    @Test
    fun `enabled thinking walks all shapes in order to bare direct then stops`() {
        val rejected = OpenAiChatWire.classifyApiError("Unknown parameter: 'thinking'", 400)
        val requiredOnDirect = OpenAiChatWire.classifyApiError("thinking must be enabled", 400)

        var attempt = OpenAiChatWire.initialThinkingAttempt(enableThinking = true)
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 2), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 3), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 4), attempt)

        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 5), attempt)

        // shape 5 之后自动切到无参直出 (false, 1)
        attempt = OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 1), attempt)

        // 直出仍败时即使对方再喊需要思考也不许回头死循环
        assertNull(OpenAiChatWire.shouldRetryNextShape(true, attempt, rejected))
        assertNull(OpenAiChatWire.shouldRetryNextShape(true, attempt, requiredOnDirect))
    }

    @Test
    fun `direct mode falls back to bare direct then escalates into low-effort thinking when required`() {
        val thinkingParamRejected = OpenAiChatWire.classifyApiError("Unknown parameter: 'thinking'", 400)
        val directRejected = OpenAiChatWire.classifyApiError("thinking must be enabled", 400)
        val shapeRejected = OpenAiChatWire.classifyApiError("Invalid parameter: reasoning_effort", 400)

        var attempt = OpenAiChatWire.initialThinkingAttempt(enableThinking = false)
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 0), attempt)

        // 显式 disabled 被强制思考拒收 → 先降无参直出
        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, directRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = false, shapeIndex = 1), attempt)

        // 无参直出仍被强制思考拒收 → 升级思考链 shape 2，effort=low
        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, directRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 2, escalatedFromDirect = true), attempt)

        // 思考链内部继续 3 -> 4 -> 5（保持升级标记）
        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 3, escalatedFromDirect = true), attempt)
        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 4, escalatedFromDirect = true), attempt)
        attempt = OpenAiChatWire.shouldRetryNextShape(false, attempt, shapeRejected)!!
        assertEquals(OpenAiChatWire.ThinkingAttempt(enableThinking = true, shapeIndex = 5, escalatedFromDirect = true), attempt)

        // 2..5 试完后不得再退回已经失败过的直出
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
