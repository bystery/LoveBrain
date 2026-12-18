package com.lovebrain.app.data

import android.util.Log
import com.lovebrain.app.AppConfig
import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.util.L
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * OpenAI 兼容协议多模态图片请求体构造、[DeepSeekRepository] 流式/非流式图片贯通、
 * 视觉不支持零 thinking 降级重试与日志脱敏（不落 base64）纯 JVM 单测。
 */
class OpenAiMultimodalWireTest {

    private lateinit var prefs: SecurePrefs
    private lateinit var repo: DeepSeekRepository

    private val config = ProviderRequestConfig(
        ticketId = "t-vision",
        apiKey = "sk-vision-test",
        baseUrl = "https://mock.example.com/v1/chat/completions",
        model = "vision-model"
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

    private fun stubStreamWire(
        handler: (requestJson: JsonObject, callIndex: Int) -> Response
    ): MutableList<JsonObject> {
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
        .request(Request.Builder().url(config.baseUrl).build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Error")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    private fun readRequestJson(request: Request): JsonObject {
        val buf = Buffer()
        request.body?.writeTo(buf)
        return Json.parseToJsonElement(buf.readUtf8()).jsonObject
    }

    // ═══════════ OpenAiChatWire.buildRequestBody 多模态数组契约 ═══════════

    @Test
    fun `empty imageAttachments preserves user content as plain string`() {
        val body = Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = config,
                systemPrompt = "你是恋爱军师",
                userPrompt = "对方刚才说了什么意思？",
                temperature = 0.7,
                stream = true,
                enableThinking = false,
                imageAttachments = emptyList()
            )
        ).jsonObject

        val messages = body["messages"]!!.jsonArray
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertTrue(messages[0].jsonObject["content"] is JsonPrimitive)
        assertEquals("user", messages[1].jsonObject["role"]!!.jsonPrimitive.content)
        val userContent = messages[1].jsonObject["content"]
        assertTrue("无图片时 content 必须保持 String", userContent is JsonPrimitive)
        assertEquals("对方刚才说了什么意思？", userContent!!.jsonPrimitive.content)
    }

    @Test
    fun `non-empty imageAttachments emits standard OpenAI multimodal content array`() {
        val img1 = InlineImageAttachment(mimeType = "image/jpeg", base64Data = "BASE64_IMG_1")
        val img2 = InlineImageAttachment(mimeType = "image/png", base64Data = "BASE64_IMG_2")

        val body = Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = config,
                systemPrompt = "sys",
                userPrompt = "[图片#1]\n[图片#2]\n帮我看看怎么回",
                temperature = 0.7,
                stream = true,
                enableThinking = false,
                imageAttachments = listOf(img1, img2)
            )
        ).jsonObject

        val messages = body["messages"]!!.jsonArray
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("sys", messages[0].jsonObject["content"]!!.jsonPrimitive.content)

        val userMsg = messages[1].jsonObject
        assertEquals("user", userMsg["role"]!!.jsonPrimitive.content)
        val parts = userMsg["content"] as JsonArray
        assertEquals(3, parts.size)

        val textPart = parts[0].jsonObject
        assertEquals("text", textPart["type"]!!.jsonPrimitive.content)
        assertEquals("[图片#1]\n[图片#2]\n帮我看看怎么回", textPart["text"]!!.jsonPrimitive.content)

        val imagePart1 = parts[1].jsonObject
        assertEquals("image_url", imagePart1["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/jpeg;base64,BASE64_IMG_1",
            imagePart1["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )

        val imagePart2 = parts[2].jsonObject
        assertEquals("image_url", imagePart2["type"]!!.jsonPrimitive.content)
        assertEquals(
            "data:image/png;base64,BASE64_IMG_2",
            imagePart2["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun `blank mimeType or blank base64Data fails fast with IllegalArgumentException`() {
        val blankMime = InlineImageAttachment(mimeType = "   ", base64Data = "QUJD")
        try {
            OpenAiChatWire.buildRequestBody(
                config = config,
                systemPrompt = "sys",
                userPrompt = "usr",
                temperature = 0.7,
                stream = false,
                imageAttachments = listOf(blankMime)
            )
            fail("空白 mimeType 应直接抛出 IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val blankData = InlineImageAttachment(mimeType = "image/jpeg", base64Data = "")
        try {
            OpenAiChatWire.buildRequestBody(
                config = config,
                systemPrompt = "sys",
                userPrompt = "usr",
                temperature = 0.7,
                stream = false,
                imageAttachments = listOf(blankData)
            )
            fail("空白 base64Data 应直接抛出 IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // ═══════════ DeepSeekRepository 流式与非流式 imageAttachments 贯通 ═══════════

    @Test
    fun `generateStream sends multimodal payload with images and never logs base64`() = runBlocking {
        val logged = mutableListOf<String>()
        mockkObject(L)
        every { L.w(any()) } answers { logged.add(firstArg<String>()) }

        val secretPayload = "U0VDUkVUX0lNQUdFX0JBU0U2NF9QQVlMT0FE"
        val attachment = InlineImageAttachment(mimeType = "image/jpeg", base64Data = secretPayload)
        val seenBodies = stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"这张表情包在撒娇\"}}]}\n\ndata: [DONE]\n\n",
                "text/event-stream"
            )
        }

        try {
            val events = repo.generateStream(
                systemPrompt = "sys",
                userPrompt = "帮我分析这张图",
                enableThinking = false,
                config = config,
                imageAttachments = listOf(attachment)
            ).toList()

            assertEquals(1, seenBodies.size)
            val userParts = seenBodies[0]["messages"]!!.jsonArray[1].jsonObject["content"] as JsonArray
            assertEquals(2, userParts.size)
            assertEquals("text", userParts[0].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals(
                "data:image/jpeg;base64,$secretPayload",
                userParts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
            )

            assertTrue(events.any { it is StreamEvent.Chunk && it.text == "这张表情包在撒娇" })
            assertTrue(events.last() is StreamEvent.Complete)
            assertTrue(
                "流式日志应记录图片张量统计",
                logged.any { it.contains("images=1") && it.contains("base64Chars=${secretPayload.length}") }
            )
            assertTrue(
                "日志严禁落盘 base64 内容或原文",
                logged.none { it.contains(secretPayload) || it.contains("data:image/") }
            )
        } finally {
            unmockkObject(L)
        }
    }

    @Test
    fun `generateStream surfaces VisionUnsupported immediately without thinking retry or base64 log leak`() = runBlocking {
        val logged = mutableListOf<String>()
        mockkObject(L)
        every { L.w(any()) } answers { logged.add(firstArg<String>()) }

        val secretPayload = "U0VDUkVUX1ZJU0lPTl9FUlJPUl9QQVlMT0FE"
        val attachment = InlineImageAttachment(mimeType = "image/jpeg", base64Data = secretPayload)
        val seenBodies = stubStreamWire { _, _ ->
            httpResponse(
                400,
                """{"error":{"message":"Invalid parameter: image_url is not supported by this model"}}"""
            )
        }

        try {
            val events = repo.generateStream(
                systemPrompt = "sys",
                userPrompt = "看图回复",
                enableThinking = false,
                config = config,
                imageAttachments = listOf(attachment)
            ).toList()

            assertEquals("视觉不支持绝不得触发 thinking 降级重发", 1, seenBodies.size)
            val errorEvent = events.single() as StreamEvent.Error
            assertEquals(ReplyFailureKind.VisionUnsupported, errorEvent.failure.kind)
            assertEquals(ReplyFailureKind.VisionUnsupported.userMessage, errorEvent.failure.message)
            assertFalse(errorEvent.failure.thinkingParamRejected)
            assertFalse(errorEvent.failure.directModeRejected)
            assertTrue(
                "日志严禁落盘 base64 内容",
                logged.none { it.contains(secretPayload) || it.contains("data:image/") }
            )
        } finally {
            unmockkObject(L)
        }
    }

    @Test
    fun `generateRawWithMetadata forwards images and stops immediately on VisionUnsupported`() = runBlocking {
        val secretPayload = "U0VDUkVUX1JBV19NVUxUSU1PREFM"
        val attachment = InlineImageAttachment(mimeType = "image/png", base64Data = secretPayload)
        val capturedRequests = mutableListOf<Request>()
        val client = OkHttpClient()

        coEvery { CancellableHttpTransport.execute(any(), any()) } coAnswers {
            val req = secondArg<Request>()
            capturedRequests += req
            """{"error":{"message":"This model does not support image inputs"}}"""
        }
        every { CancellableHttpTransport.streamClient(any()) } returns client

        val res = repo.generateRawWithMetadata(
            systemPrompt = "sys",
            userPrompt = "分析图片",
            config = config,
            enableThinking = false,
            imageAttachments = listOf(attachment)
        )

        assertEquals("非流式遇 VisionUnsupported 绝不重试", 1, capturedRequests.size)
        val sentJson = readRequestJson(capturedRequests.single())
        val parts = sentJson["messages"]!!.jsonArray[1].jsonObject["content"] as JsonArray
        assertEquals(2, parts.size)
        assertEquals(
            "data:image/png;base64,$secretPayload",
            parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )

        assertFalse(res.isSuccess)
        val err = res.error as ProviderFailureException
        assertEquals(ReplyFailureKind.VisionUnsupported, err.failure.kind)
        assertEquals(ReplyFailureKind.VisionUnsupported.userMessage, err.failure.message)
    }

    @Test
    fun `generateRawWithMetadata succeeds with multimodal payload on vision model`() = runBlocking {
        val attachment = InlineImageAttachment(mimeType = "image/jpeg", base64Data = "QUJDREVGRw==")
        val capturedRequests = mutableListOf<Request>()
        val client = OkHttpClient()

        coEvery { CancellableHttpTransport.execute(any(), any()) } coAnswers {
            val req = secondArg<Request>()
            capturedRequests += req
            """{"choices":[{"message":{"content":"{\"image_summaries\":[\"聊天截图\"]}"},"finish_reason":"stop"}]}"""
        }
        every { CancellableHttpTransport.streamClient(any()) } returns client

        val res = repo.generateRawWithMetadata(
            systemPrompt = "sys",
            userPrompt = "usr",
            config = config,
            enableThinking = false,
            imageAttachments = listOf(attachment)
        )

        assertEquals(1, capturedRequests.size)
        assertTrue(res.isSuccess)
        assertNull(res.error)
        val sentJson = readRequestJson(capturedRequests.single())
        val parts = sentJson["messages"]!!.jsonArray[1].jsonObject["content"] as JsonArray
        assertEquals(
            "data:image/jpeg;base64,QUJDREVGRw==",
            parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        )
    }

    // ═══════════ 流式 finish_reason、流内 error 帧与截断 EOF 契约 ═══════════

    private fun captureSavedStats(): () -> JsonObject? {
        var latestStats: JsonObject? = null
        every { prefs.saveApiStats(any()) } answers {
            latestStats = Json.parseToJsonElement(firstArg<String>()).jsonObject
        }
        return { latestStats }
    }

    @Test
    fun `generateStream maps finish_reason length to ContextTooLong without recording success`() = runBlocking {
        val latestStats = captureSavedStats()
        val seenBodies = stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"candidates\\\":[{\\\"text\\\":\\\"半截\"},\"finish_reason\":null}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}\n\n" +
                    "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":20,\"completion_tokens\":100}}\n\n" +
                    "data: [DONE]\n\n",
                "text/event-stream"
            )
        }

        val events = repo.generateStream(
            systemPrompt = "sys",
            userPrompt = "usr",
            enableThinking = false,
            config = config
        ).toList()

        assertEquals("finish_reason=length 不得触发 thinking 重试", 1, seenBodies.size)
        assertTrue(events.any { it is StreamEvent.Chunk })
        assertTrue("不得发射 Complete", events.none { it is StreamEvent.Complete })
        val err = events.last() as StreamEvent.Error
        assertEquals(ReplyFailureKind.ContextTooLong, err.failure.kind)
        assertEquals("生成内容过长被截断，请减少截图数量或重试", err.failure.message)
        assertEquals("{\"candidates\":[{\"text\":\"半截", err.partialText)
        assertEquals("截断绝不得记为 successCount", 0, latestStats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals("截断必须记为 failCount", 1, latestStats()?.get("failCount")?.jsonPrimitive?.int)
    }

    @Test
    fun `generateStream maps finish_reason content_filter to ContentFiltered without recording success`() = runBlocking {
        val latestStats = captureSavedStats()
        val seenBodies = stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"敏感片段\"},\"finish_reason\":null}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"content_filter\"}]}\n\n" +
                    "data: [DONE]\n\n",
                "text/event-stream"
            )
        }

        val events = repo.generateStream(
            systemPrompt = "sys",
            userPrompt = "usr",
            enableThinking = false,
            config = config
        ).toList()

        assertEquals("finish_reason=content_filter 不得触发 thinking 重试", 1, seenBodies.size)
        assertTrue(events.none { it is StreamEvent.Complete })
        val err = events.last() as StreamEvent.Error
        assertEquals(ReplyFailureKind.ContentFiltered, err.failure.kind)
        assertEquals(ReplyFailureKind.ContentFiltered.userMessage, err.failure.message)
        assertEquals("敏感片段", err.partialText)
        assertEquals(0, latestStats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(1, latestStats()?.get("failCount")?.jsonPrimitive?.int)
    }

    // ═══════════ 任务级 temperature 透传契约 ═══════════

    @Test
    fun `generateStream forwards explicit temperature and defaults to TEMPERATURE_MAIN when omitted`() = runBlocking {
        val seenBodies = stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\ndata: [DONE]\n\n",
                "text/event-stream"
            )
        }

        repo.generateStream(
            systemPrompt = "sys",
            userPrompt = "usr",
            enableThinking = false,
            config = config,
            imageAttachments = emptyList(),
            temperature = AppConfig.TEMPERATURE_VISION
        ).toList()
        assertEquals(AppConfig.TEMPERATURE_VISION, seenBodies[0]["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-6)

        repo.generateStream(
            systemPrompt = "sys",
            userPrompt = "usr",
            enableThinking = false,
            config = config
        ).toList()
        assertEquals(AppConfig.TEMPERATURE_MAIN, seenBodies[1]["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-6)
    }

    @Test
    fun `generateRawWithMetadata forwards explicit temperature and defaults to TEMPERATURE_RAW when omitted`() = runBlocking {
        val capturedRequests = mutableListOf<Request>()
        coEvery { CancellableHttpTransport.execute(any(), any()) } coAnswers {
            capturedRequests += secondArg<Request>()
            """{"choices":[{"message":{"content":"【画面还原】\n对方：你好"},"finish_reason":"stop"}]}"""
        }
        every { CancellableHttpTransport.streamClient(any()) } returns OkHttpClient()

        repo.generateRawWithMetadata(
            systemPrompt = "sys",
            userPrompt = "usr",
            config = config,
            enableThinking = false,
            imageAttachments = emptyList(),
            temperature = AppConfig.TEMPERATURE_GUIDE
        )
        assertEquals(
            AppConfig.TEMPERATURE_GUIDE,
            readRequestJson(capturedRequests[0])["temperature"]!!.jsonPrimitive.content.toDouble(),
            1e-6
        )

        repo.generateRawWithMetadata(
            systemPrompt = "sys",
            userPrompt = "usr",
            config = config,
            enableThinking = false,
            imageAttachments = emptyList()
        )
        assertEquals(
            AppConfig.TEMPERATURE_RAW,
            readRequestJson(capturedRequests[1])["temperature"]!!.jsonPrimitive.content.toDouble(),
            1e-6
        )
    }

    @Test
    fun `minimalProbeBody keeps temperature 0_0 strictly for connection probing`() {
        val probe = Json.parseToJsonElement(OpenAiChatWire.minimalProbeBody("probe-model")).jsonObject
        assertEquals(0.0, probe["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-6)
    }

    @Test
    fun `generateStream surfaces HTTP 200 inline SSE error frame without recording success`() = runBlocking {
        val latestStats = captureSavedStats()
        val seenBodies = stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"部分输出\"},\"finish_reason\":null}]}\n\n" +
                    "data: {\"error\":{\"code\":429,\"message\":\"Rate limit exceeded\"}}\n\n" +
                    "data: [DONE]\n\n",
                "text/event-stream"
            )
        }

        val events = repo.generateStream(
            systemPrompt = "sys",
            userPrompt = "usr",
            enableThinking = false,
            config = config
        ).toList()

        assertEquals("流内限流错误不得触发 thinking 重试", 1, seenBodies.size)
        assertTrue(events.none { it is StreamEvent.Complete })
        val err = events.last() as StreamEvent.Error
        assertEquals(ReplyFailureKind.RateLimited, err.failure.kind)
        assertEquals("部分输出", err.partialText)
        assertEquals(0, latestStats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(1, latestStats()?.get("failCount")?.jsonPrimitive?.int)
    }

    @Test
    fun `generateStream treats truncated EOF without DONE or finish_reason stop as Network error`() = runBlocking {
        val stats = captureSavedStats()
        stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"candidates\\\":[{\\\"text\\\":\\\"半截\"},\"finish_reason\":null}]}}\n\n",
                "text/event-stream"
            )
        }
        val truncatedEvents = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()
        assertTrue(truncatedEvents.none { it is StreamEvent.Complete })
        val truncatedErr = truncatedEvents.last() as StreamEvent.Error
        assertEquals(ReplyFailureKind.Network, truncatedErr.failure.kind)
        assertEquals(0, stats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(1, stats()?.get("failCount")?.jsonPrimitive?.int)
    }

    @Test
    fun `generateStream tracks last non-null finish_reason so trailing null does not mask stop`() = runBlocking {
        val stats = captureSavedStats()
        stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"a\\\":\"},\"finish_reason\":\"stop\"}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{},\"finish_reason\":null}]}\n\n",
                "text/event-stream"
            )
        }
        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()
        assertTrue(events.none { it is StreamEvent.Error })
        val complete = events.last() as StreamEvent.Complete
        assertEquals("{\"a\":", complete.fullText)
        assertEquals(1, stats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(0, stats()?.get("failCount")?.jsonPrimitive?.int)
    }

    @Test
    fun `generateStream accepts clean EOF without DONE when finish_reason is stop`() = runBlocking {
        val stats = captureSavedStats()
        stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"纯文本回复\"},\"finish_reason\":null}]}\n\n" +
                    "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n",
                "text/event-stream"
            )
        }
        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()
        val complete = events.last() as StreamEvent.Complete
        assertEquals("纯文本回复", complete.fullText)
        assertEquals(1, stats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(0, stats()?.get("failCount")?.jsonPrimitive?.int)
    }

    @Test
    fun `generateStream accepts clean EOF without DONE when payload is complete JSON`() = runBlocking {
        val stats = captureSavedStats()
        stubStreamWire { _, _ ->
            httpResponse(
                200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"candidates\\\":[{\\\"text\\\":\\\"完整\\\"}]}\"},\"finish_reason\":null}]}\n\n",
                "text/event-stream"
            )
        }
        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()
        val complete = events.last() as StreamEvent.Complete
        assertEquals("{\"candidates\":[{\"text\":\"完整\"}]}", complete.fullText)
        assertEquals(1, stats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(0, stats()?.get("failCount")?.jsonPrimitive?.int)
    }

    @Test
    fun `generateStream rejects HTTP 200 non-SSE JSON error body without recording success`() = runBlocking {
        val latestStats = captureSavedStats()
        stubStreamWire { _, _ ->
            httpResponse(
                200,
                """{"error":{"code":503,"message":"server is busy"}}""",
                "application/json"
            )
        }

        val events = repo.generateStream("sys", "usr", enableThinking = false, config = config).toList()
        assertTrue(events.none { it is StreamEvent.Complete })
        val err = events.single() as StreamEvent.Error
        assertEquals(ReplyFailureKind.ServerBusy, err.failure.kind)
        assertEquals(0, latestStats()?.get("successCount")?.jsonPrimitive?.int)
        assertEquals(1, latestStats()?.get("failCount")?.jsonPrimitive?.int)
    }
}
