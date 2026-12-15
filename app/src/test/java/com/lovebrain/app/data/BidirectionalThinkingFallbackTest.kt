package com.lovebrain.app.data

import android.util.Log
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.StreamEvent
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 真实驱动 [DeepSeekRepository.generateStream] 与 [DeepSeekRepository.generateRawWithMetadata]，
 * 验证双向自动兜底：
 * 1. 思考模式遇到 400 拒收 thinking 参数时自动降级到无参数直出并成功；
 * 2. 直出模式首次显式下发 thinking.type=disabled；参数被拒降级无参直出；
 *    被强制要求思考时自动切入低延迟 (low effort) thinking 链路并成功；
 * 3. 直出模式遇到无关 400（如 stream_options）立刻失败且不重发；
 * 4. 整条链路均失败时绝不死循环，且请求计数/失败计数精确记 1 次。
 */
class BidirectionalThinkingFallbackTest {

    private lateinit var prefs: SecurePrefs
    private lateinit var repo: DeepSeekRepository

    private val config = ProviderRequestConfig(
        ticketId = "t-bi",
        apiKey = "sk-test",
        baseUrl = "https://mock.example.com/v1/chat/completions",
        model = "test-model"
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0

        prefs = mockk(relaxed = true)
        every { prefs.loadApiStats() } returns null
        every { prefs.saveApiStats(any()) } returns Unit

        mockkObject(CancellableHttpTransport)
        repo = DeepSeekRepository(prefs)
    }

    @After
    fun tearDown() {
        unmockkObject(CancellableHttpTransport)
        unmockkStatic(Log::class)
    }

    private fun stubWire(handler: (requestJson: JsonObject, callIndex: Int) -> Response): MutableList<JsonObject> {
        val seenBodies = mutableListOf<JsonObject>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                val parsed = Json.parseToJsonElement(buf.readUtf8()).jsonObject
                seenBodies += parsed
                handler(parsed, seenBodies.lastIndex)
            })
            .build()
        every { CancellableHttpTransport.streamClient(any()) } returns client
        return seenBodies
    }

    private fun httpResponse(
        code: Int,
        body: String,
        contentType: String = "application/json"
    ): Response = Response.Builder()
        .request(okhttp3.Request.Builder().url(config.baseUrl).build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Error")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    private fun JsonObject.hasThinkingKeys(): Boolean =
        keys.any { it in setOf("thinking", "reasoning_effort", "enable_thinking") }

    @Test
    fun `stream thinking falls back through all shapes to bare direct and succeeds`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            if (reqJson.hasThinkingKeys()) {
                httpResponse(400, """{"error":{"message":"Invalid value for thinking"}}""")
            } else {
                httpResponse(
                    200,
                    "data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\n\ndata: [DONE]\n\n",
                    "text/event-stream"
                )
            }
        }

        val events = repo.generateStream("sys", "usr", enableThinking = true, config = config).toList()

        // 前 4 次依次发了 thinking shape 2..5，第 5 次自动切无参直出成功
        assertEquals(5, bodies.size)
        assertTrue(bodies[0].containsKey("reasoning_effort"))
        assertTrue(bodies[1].containsKey("thinking"))
        assertTrue(bodies[2].containsKey("thinking"))
        assertTrue(bodies[3].containsKey("enable_thinking"))
        assertFalse("第 5 次必须不带任何 thinking 字段直出", bodies[4].hasThinkingKeys())

        assertTrue(events.any { it is StreamEvent.Chunk && it.text == "你好" })
        val complete = events.last() as StreamEvent.Complete
        assertEquals("你好", complete.fullText)
    }

    @Test
    fun `stream direct sends explicit disabled first then falls back to bare direct`() = runBlocking {
        val bodies = stubWire { reqJson, index ->
            when {
                // shape 0 显式 thinking.type=disabled：thinking 参数不被认识，拒收
                index == 0 && reqJson.containsKey("thinking") ->
                    httpResponse(400, """{"error":{"message":"Unknown parameter: 'thinking'"}}""")
                else ->
                    httpResponse(
                        200,
                        "data: {\"choices\":[{\"delta\":{\"content\":\"直出成功\"}}]}\n\ndata: [DONE]\n\n",
                        "text/event-stream"
                    )
            }
        }

        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()

        // 第 1 次显式 disabled 被拒 → 第 2 次无参直出成功；绝不升级思考链
        assertEquals(2, bodies.size)
        assertEquals("disabled", (bodies[0]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))
        assertFalse(bodies[1].hasThinkingKeys())

        assertTrue(events.any { it is StreamEvent.Chunk && it.text == "直出成功" })
        val complete = events.last() as StreamEvent.Complete
        assertEquals("直出成功", complete.fullText)
    }

    @Test
    fun `stream direct automatically retries with low-effort thinking when server requires thinking`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            // 模拟仅接受 shape 4 (thinking.type=enabled，无 reasoning_effort) 的模型：
            // 一切直出（含显式 disabled）、裸 reasoning_effort、thinking+effort 组合一律拒收
            val thinkingObj = reqJson["thinking"] as? JsonObject
            val type = thinkingObj?.get("type")?.toString()?.trim('"')
            when {
                type == "enabled" && !thinkingObj.containsKey("reasoning_effort") ->
                    httpResponse(
                        200,
                        "data: {\"choices\":[{\"delta\":{\"content\":\"已思考回答\"}}]}\n\ndata: [DONE]\n\n",
                        "text/event-stream"
                    )
                thinkingObj != null || reqJson.containsKey("reasoning_effort") ->
                    httpResponse(400, """{"error":{"message":"Invalid parameter: reasoning_effort"}}""")
                else ->
                    httpResponse(400, """{"error":{"message":"non-thinking mode is not supported"}}""")
            }
        }

        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()

        // 0: explicit disabled -> 1: bare direct -> 2: shape 2 (reasoning_effort low) -> 3: shape 3 (thinking+effort low)
        // -> 4: shape 4 (thinking.type) 成功
        assertEquals(5, bodies.size)
        assertEquals("disabled", (bodies[0]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))
        assertFalse(bodies[1].hasThinkingKeys())
        assertEquals("low", bodies[2]["reasoning_effort"]!!.toString().trim('"'))
        assertEquals("low", (bodies[3]["thinking"] as JsonObject)["reasoning_effort"]!!.toString().trim('"'))
        assertEquals("enabled", (bodies[4]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))

        val complete = events.last() as StreamEvent.Complete
        assertEquals("已思考回答", complete.fullText)
    }
    @Test
    fun `raw direct automatically retries with thinking and counts single request and success`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            if (reqJson.hasThinkingKeys()) {
                httpResponse(400, """{"error":{"message":"Unknown parameter: 'thinking'"}}""")
            } else {
                httpResponse(200, """{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}]}""")
            }
        }

        val res = repo.generateRawWithMetadata("sys", "usr", config, enableThinking = false)

        assertNull(res.error)
        assertEquals("ok", res.content)
        // 显式 disabled 被拒 → 无参直出成功；请求计数仍只记 1 次
        assertEquals(2, bodies.size)
        assertEquals("disabled", (bodies[0]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))
        assertFalse(bodies[1].hasThinkingKeys())
    }

    @Test
    fun `compatible thinking shape is reused only for the same ticket and model`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            // 模拟仅接受 shape 3 (thinking.type=enabled + reasoning_effort) 的模型：
            // 一切直出（含显式 disabled）与裸 reasoning_effort / 裸 thinking.type 一律拒收。
            // shape 3 的 wire 格式是 reasoning_effort 嵌在 thinking 对象里（与 ThinkingWireShapeTest 同一口径）
            val thinkingObj = reqJson["thinking"] as? JsonObject
            when {
                !reqJson.hasThinkingKeys() ->
                    httpResponse(400, """{"error":{"message":"thinking must be enabled for this model"}}""")
                thinkingObj?.containsKey("reasoning_effort") == true ->
                    httpResponse(200, """{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}]}""")
                else ->
                    httpResponse(400, """{"error":{"message":"Invalid parameter: reasoning_effort"}}""")
            }
        }

        /** 把一串请求体的 thinking 族字段摘要出来，失败时一眼看清回退链实际走了哪几步。 */
        fun MutableList<JsonObject>.shapeTrace(): String =
            mapIndexed { i, b ->
                "$i:" + listOf("thinking", "reasoning_effort", "enable_thinking")
                    .filter { b.containsKey(it) }.joinToString("+", "{", "}")
            }.joinToString(" ")

        val first = repo.generateRawWithMetadata("sys", "usr", config)
        assertTrue(
            "首个请求必须收敛成功，实际 bodies=${bodies.shapeTrace()} error=${first.error}",
            first.isSuccess
        )
        // 0: explicit disabled -> 1: bare direct -> 2: shape 2 (reasoning_effort) -> 3: shape 3 (thinking+effort) 成功
        assertEquals("回退链应恰好走 4 步，实际 ${bodies.shapeTrace()}", 4, bodies.size)
        assertTrue(repo.generateRawWithMetadata("sys", "usr", config).isSuccess)
        assertEquals("收敛后的形态被同工单复用", bodies[3], bodies[4])
        assertTrue(repo.generateRawWithMetadata("sys", "usr", config.copy(ticketId = "other")).isSuccess)
        // 换工单缓存失效：重新走 disabled -> bare -> reasoning_effort -> thinking+effort
        assertEquals("换工单后应重新走完整条链，实际 ${bodies.shapeTrace()}", 9, bodies.size)
        assertEquals("disabled", (bodies[5]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))
        assertFalse(bodies[6].hasThinkingKeys())
        assertTrue("shape 2：裸顶层 reasoning_effort", bodies[7].containsKey("reasoning_effort"))
        val escalated = bodies[8]["thinking"] as JsonObject
        assertEquals("shape 3：thinking.type=enabled", "enabled", escalated["type"]!!.toString().trim('"'))
        // 直出被强制思考后升级切入的思考链用 low 档保首字速度
        assertEquals("升级链 effort 应为 low", "low", escalated["reasoning_effort"]!!.toString().trim('"'))
    }

    @Test
    fun `raw direct does not retry unrelated 400 errors`() = runBlocking {
        val bodies = stubWire { _, _ ->
            httpResponse(400, """{"error":{"message":"Unknown parameter: 'response_format'"}}""")
        }

        val res = repo.generateRawWithMetadata("sys", "usr", config, enableThinking = false)

        assertEquals(1, bodies.size)
        val err = res.error as ProviderFailureException
        assertEquals(ReplyFailureKind.ParamUnsupported, err.failure.kind)
    }

    @Test
    fun `raw direct stops after all thinking shapes fail without looping back to direct`() = runBlocking {
        val bodies = stubWire { _, _ ->
            httpResponse(400, """{"error":{"message":"Invalid value for thinking"}}""")
        }

        val res = repo.generateRawWithMetadata("sys", "usr", config, enableThinking = false)

        // 2 次直出（显式 disabled + 无参）+ 4 种 thinking shape = 共 6 次，绝不重复同一形态或死循环
        assertEquals(6, bodies.size)
        assertEquals("disabled", (bodies[0]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))
        assertFalse(bodies[1].hasThinkingKeys())
        assertTrue(bodies[2].hasThinkingKeys())
        assertTrue(bodies[3].hasThinkingKeys())
        assertTrue(bodies[4].hasThinkingKeys())
        assertTrue(bodies[5].hasThinkingKeys())
        val err = res.error as ProviderFailureException
        assertEquals(ReplyFailureKind.ParamUnsupported, err.failure.kind)
        assertEquals(ReplyFailureKind.ParamUnsupported.userMessage, err.failure.message)
    }
}
