package com.lovebrain.app.domain.usecase

import android.util.Log
import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.VisionParseOutcome
import com.lovebrain.app.model.VisionParseRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.Base64

/** 06_vision_parse 独立图片解析用例单测：成功去围栏、独立模型覆写、视觉不支持与读图/网络异常 fail-fast。 */
class ParseVisionUseCaseTest {

    private val gateway: AiGateway = mockk()
    private val mediaStore: PrivateMediaStorePort = mockk()
    private val usageRepository: UsageRepository = mockk()
    private val composer = PromptComposer(PromptSourcePort { path ->
        if (path.endsWith("06_vision_parse.md")) "VISION_SYSTEM_PROMPT" else "PROMPT:$path"
    })

    private val textConfig = ProviderRequestConfig(
        ticketId = "t_text",
        apiKey = "k_text",
        baseUrl = "https://text.example.com/v1/chat/completions",
        model = "text-model",
        generateTimeoutMs = 60_000L,
        providerName = "TextProvider"
    )
    private val visionConfig = ProviderRequestConfig(
        ticketId = "t_vision",
        apiKey = "k_vision",
        baseUrl = "https://vision.example.com/v1/chat/completions",
        model = "vision-pro",
        generateTimeoutMs = 90_000L,
        providerName = "VisionProvider"
    )

    private val defaultModel = SelectedModel(
        providerId = ProviderId("t_text"),
        modelId = ModelId("m_text"),
        modelName = "text-model",
        credentialRef = CredentialRef("secure:t_text"),
        endpoint = textConfig.baseUrl
    )
    private val overrideModel = SelectedModel(
        providerId = ProviderId("t_vision"),
        modelId = ModelId("m_vision"),
        modelName = "vision-pro",
        credentialRef = CredentialRef("secure:t_vision"),
        endpoint = visionConfig.baseUrl
    )

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
        0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte()
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0
        coEvery { usageRepository.record(any()) } returns CommitResult.Success
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private fun buildUseCase(dispatcher: CoroutineDispatcher = Dispatchers.Unconfined) =
        ParseVisionUseCase(gateway, composer, mediaStore, FixedClock(startMs = 10_000L), usageRepository, dispatcher)

    @Test
    fun `parses image with default model strips markdown fence preserves multiline and records MEMORY usage`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val useCase = buildUseCase(dispatcher)
        val mediaKey = "lb_chat_demo.png"
        coEvery { mediaStore.readChatMediaBytes(mediaKey) } returns pngBytes
        every { gateway.configForTicket("t_text") } returns textConfig

        val capturedAttachments = mutableListOf<InlineImageAttachment>()
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), textConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } coAnswers {
            capturedAttachments += arg<List<InlineImageAttachment>>(4)
            RawGenerationResult(
                content = "```text\n对方：今晚有空吗\n我：刚下班 怎么啦\n```",
                finishReason = "stop",
                usage = StreamUsage(promptTokens = 200, completionTokens = 30, costYuan = 0.0025)
            )
        }

        val outcome = useCase(VisionParseRequest(mediaKey = mediaKey, selectedModel = defaultModel, personId = PersonId("p1")))

        assertTrue("应解析成功，实到 $outcome", outcome is VisionParseOutcome.Completed)
        val completed = outcome as VisionParseOutcome.Completed
        assertEquals("对方：今晚有空吗\n我：刚下班 怎么啦", completed.text)
        assertEquals(UsageKind.MEMORY, completed.usage.kind)
        assertEquals(PersonId("p1"), completed.usage.personId)
        assertEquals(ProviderId("t_text"), completed.usage.providerId)
        assertEquals(2_500L, completed.usage.amountMicros)

        assertEquals(1, capturedAttachments.size)
        assertEquals("image/png", capturedAttachments.single().mimeType)
        assertEquals(Base64.getEncoder().encodeToString(pngBytes), capturedAttachments.single().base64Data)
        coVerify(exactly = 1) {
            gateway.generateRawWithMetadata(
                systemPrompt = "VISION_SYSTEM_PROMPT",
                userPrompt = any(),
                config = textConfig,
                enableThinking = false,
                imageAttachments = any(),
                temperature = AppConfig.TEMPERATURE_VISION
            )
        }
        coVerify(exactly = 1) { usageRepository.record(completed.usage) }
    }

    @Test
    fun `supports overrideModel for future independent vision model`() = runTest {
        val useCase = buildUseCase()
        val mediaKey = "lb_chat_override.jpg"
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        coEvery { mediaStore.readChatMediaBytes(mediaKey) } returns jpegBytes
        every { gateway.configForTicket("t_vision") } returns visionConfig
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), visionConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } returns RawGenerationResult(
            content = "对方：早安",
            finishReason = "stop",
            usage = StreamUsage(costYuan = 0.004)
        )

        val outcome = useCase(
            request = VisionParseRequest(mediaKey = mediaKey, selectedModel = defaultModel),
            overrideModel = overrideModel
        )

        assertTrue(outcome is VisionParseOutcome.Completed)
        val completed = outcome as VisionParseOutcome.Completed
        assertEquals("对方：早安", completed.text)
        assertEquals(ProviderId("t_vision"), completed.usage.providerId)
        assertEquals("vision-pro", completed.usage.modelName)
        assertEquals("VisionProvider", completed.usage.providerName)
    }

    @Test
    fun `returns clear VisionUnsupported failure when active model rejects image input`() = runTest {
        val useCase = buildUseCase()
        val mediaKey = "lb_chat_unsupported.jpg"
        coEvery { mediaStore.readChatMediaBytes(mediaKey) } returns pngBytes
        every { gateway.configForTicket("t_text") } returns textConfig
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), textConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } returns RawGenerationResult(
            content = "",
            finishReason = null,
            error = ProviderFailureException(ProviderFailure(ReplyFailureKind.VisionUnsupported)),
            usage = null
        )

        val outcome = useCase(VisionParseRequest(mediaKey = mediaKey, selectedModel = defaultModel))

        assertTrue(outcome is VisionParseOutcome.Failure)
        val failure = outcome as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.VisionUnsupported, failure.kind)
        assertEquals(ReplyFailureKind.VisionUnsupported.userMessage, failure.message)
        coVerify(exactly = 0) { usageRepository.record(any()) }
    }

    @Test
    fun `records billed usage even when provider returns VisionUnsupported`() = runTest {
        val useCase = buildUseCase()
        val mediaKey = "lb_chat_billed_fail.jpg"
        val recorded = mutableListOf<UsageEntry>()
        coEvery { usageRepository.record(capture(recorded)) } returns CommitResult.Success
        coEvery { mediaStore.readChatMediaBytes(mediaKey) } returns pngBytes
        every { gateway.configForTicket("t_text") } returns textConfig
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), textConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } returns RawGenerationResult(
            content = "",
            finishReason = null,
            error = ProviderFailureException(ProviderFailure(ReplyFailureKind.VisionUnsupported)),
            usage = StreamUsage(costYuan = 0.002)
        )

        val outcome = useCase(VisionParseRequest(mediaKey = mediaKey, selectedModel = defaultModel))

        assertTrue(outcome is VisionParseOutcome.Failure)
        assertEquals(ReplyFailureKind.VisionUnsupported, (outcome as VisionParseOutcome.Failure).kind)
        assertEquals(1, recorded.size)
        assertEquals(2_000L, recorded.single().amountMicros)
        assertEquals(UsageKind.MEMORY, recorded.single().kind)
    }

    @Test
    fun `fails fast with Storage error when media read fails or image is empty or invalid`() = runTest {
        val useCase = buildUseCase()
        every { gateway.configForTicket("t_text") } returns textConfig

        // 1) 读图返回 null
        coEvery { mediaStore.readChatMediaBytes("lb_chat_missing.jpg") } returns null
        val missing = useCase(VisionParseRequest("lb_chat_missing.jpg", defaultModel)) as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.Storage, missing.kind)
        assertTrue(missing.message.isNotBlank())

        // 2) 图片字节为空
        coEvery { mediaStore.readChatMediaBytes("lb_chat_empty.jpg") } returns ByteArray(0)
        val empty = useCase(VisionParseRequest("lb_chat_empty.jpg", defaultModel)) as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.Storage, empty.kind)

        // 3) 超过大小上限
        coEvery { mediaStore.readChatMediaBytes("lb_chat_huge.jpg") } returns ByteArray((PrivateMediaFormat.CHAT_IMAGE_LIMIT + 1).toInt())
        val huge = useCase(VisionParseRequest("lb_chat_huge.jpg", defaultModel)) as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.Storage, huge.kind)

        // 4) 非法 key
        val invalidKey = useCase(VisionParseRequest("../escape.jpg", defaultModel)) as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.Storage, invalidKey.kind)

        coVerify(exactly = 0) { gateway.generateRawWithMetadata(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `fails fast on blank output and network exception while rethrowing CancellationException`() = runTest {
        val useCase = buildUseCase()
        val mediaKey = "lb_chat_edge.jpg"
        coEvery { mediaStore.readChatMediaBytes(mediaKey) } returns pngBytes
        every { gateway.configForTicket("t_text") } returns textConfig

        // 空内容（剥离围栏后为空）必须 fail-fast
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), textConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } returns RawGenerationResult(
            content = "```text\n   \n```",
            finishReason = "stop",
            usage = StreamUsage(costYuan = 0.001)
        )
        val blankOutcome = useCase(VisionParseRequest(mediaKey, defaultModel)) as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.Parse, blankOutcome.kind)
        assertTrue(blankOutcome.message.isNotBlank())

        // 网络异常映射为 Network
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), textConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } throws IOException("socket closed")
        val netOutcome = useCase(VisionParseRequest(mediaKey, defaultModel)) as VisionParseOutcome.Failure
        assertEquals(ReplyFailureKind.Network, netOutcome.kind)

        // 协程取消必须穿透
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), textConfig, false, any(), AppConfig.TEMPERATURE_VISION)
        } throws CancellationException("cancelled")
        var cancelled = false
        try {
            useCase(VisionParseRequest(mediaKey, defaultModel))
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException 必须原样重抛", cancelled)
    }
}
