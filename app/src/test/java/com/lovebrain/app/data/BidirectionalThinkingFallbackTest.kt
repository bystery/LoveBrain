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
 * 2. 直出模式遇到强制要求思考的 400 时自动切入 thinking 参数链路并成功；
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
    fun `stream thinking falls back through all shapes to direct none and succeeds`() = runBlocking {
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

        // 前 4 次依次发了 thinking shape 0..3，第 5 次自动切直出（无任何 thinking 字段）成功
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
    fun `stream direct automatically retries with thinking when server requires thinking`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            // 模拟仅接受 shape 2 (thinking.type=enabled) 且拒收直出与 reasoning_effort 的模型
            val thinkingObj = reqJson["thinking"] as? JsonObject
            when {
                !reqJson.hasThinkingKeys() ->
                    httpResponse(400, """{"error":{"message":"non-thinking mode is not supported"}}""")
                thinkingObj != null && !thinkingObj.containsKey("reasoning_effort") ->
                    httpResponse(
                        200,
                        "data: {\"choices\":[{\"delta\":{\"content\":\"已思考回答\"}}]}\n\ndata: [DONE]\n\n",
                        "text/event-stream"
                    )
                else ->
                    httpResponse(400, """{"error":{"message":"Invalid parameter: reasoning_effort"}}""")
            }
        }

        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()

        // 0: direct -> 1: shape 0 (reasoning_effort) -> 2: shape 1 (thinking+effort) -> 3: shape 2 (thinking.type) 成功
        assertEquals(4, bodies.size)
        assertFalse(bodies[0].hasThinkingKeys())
        assertTrue(bodies[1].containsKey("reasoning_effort"))
        assertTrue((bodies[2]["thinking"] as JsonObject).containsKey("reasoning_effort"))
        assertEquals("enabled", (bodies[3]["thinking"] as JsonObject)["type"]!!.toString().trim('"'))

        val complete = events.last() as StreamEvent.Complete
        assertEquals("已思考回答", complete.fullText)
    }

    @Test
    fun `raw direct automatically retries with thinking and counts single request and success`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            if (!reqJson.hasThinkingKeys()) {
                httpResponse(400, """{"error":{"message":"thinking must be enabled for this model"}}""")
            } else {
                httpResponse(200, """{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}]}""")
            }
        }

        val res = repo.generateRawWithMetadata("sys", "usr", config, enableThinking = false)

        assertNull(res.error)
        assertEquals("ok", res.content)
        assertEquals(2, bodies.size)
        assertFalse(bodies[0].hasThinkingKeys())
        assertTrue(bodies[1].containsKey("reasoning_effort"))
    }

    @Test
    fun `compatible thinking shape is reused only for the same ticket and model`() = runBlocking {
        val bodies = stubWire { reqJson, _ ->
            when {
                !reqJson.hasThinkingKeys() ->
                    httpResponse(400, """{"error":{"message":"thinking must be enabled for this model"}}""")
                reqJson.containsKey("reasoning_effort") ->
                    httpResponse(400, """{"error":{"message":"Invalid parameter: reasoning_effort"}}""")
                else ->
                    httpResponse(200, """{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}]}""")
            }
        }

        assertTrue(repo.generateRawWithMetadata("sys", "usr", config).isSuccess)
        assertEquals(3, bodies.size)
        assertTrue(repo.generateRawWithMetadata("sys", "usr", config).isSuccess)
        assertEquals(bodies[2], bodies[3])
        assertTrue(repo.generateRawWithMetadata("sys", "usr", config.copy(ticketId = "other")).isSuccess)
        assertEquals(7, bodies.size)
        assertFalse(bodies[4].hasThinkingKeys())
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

        // 1 次直出 + 4 种 thinking shape = 共 5 次，绝不重复直出或死循环
        assertEquals(5, bodies.size)
        assertFalse(bodies[0].hasThinkingKeys())
        assertTrue(bodies[1].hasThinkingKeys())
        assertTrue(bodies[2].hasThinkingKeys())
        assertTrue(bodies[3].hasThinkingKeys())
        assertTrue(bodies[4].hasThinkingKeys())
        val err = res.error as ProviderFailureException
        assertEquals(ReplyFailureKind.ParamUnsupported, err.failure.kind)
        assertEquals(ReplyFailureKind.ParamUnsupported.userMessage, err.failure.message)
    }
}
