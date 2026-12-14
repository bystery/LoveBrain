package com.lovebrain.app.data

import android.util.Log
import com.lovebrain.app.model.CostScope
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.util.UsagePricer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Provider 配置快照、请求构造隔离、计费绑定与缺失配置 fail-closed 契约测试。
 */
class DeepSeekRepositoryProviderSnapshotTest {

    private lateinit var prefs: SecurePrefs
    private lateinit var repo: DeepSeekRepository

    private val ticketA = ProviderTicket(
        id = "A",
        name = "Provider-A",
        baseUrl = "https://provider-a.example.com/v1/chat",
        model = "model-a-flash"
    )
    private val ticketB = ProviderTicket(
        id = "B",
        name = "Provider-B",
        baseUrl = "https://deepseek.com/v1/chat",
        model = "model-b-pro"
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0

        prefs = mockk(relaxed = true)
        every { prefs.activeTicketId } returns "A"
        every { prefs.getWorkerTickets() } returns listOf(ticketA, ticketB)
        every { prefs.getWorkerApiKey("A") } returns "key-A"
        every { prefs.getWorkerApiKey("B") } returns "key-B"
        every { prefs.loadApiStats() } returns null
        every { prefs.saveApiStats(any()) } returns Unit

        repo = DeepSeekRepository(prefs)
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    // ═══════════ snapshot 切工单后不变 ═══════════

    @Test
    fun snapshot_config_is_frozen_after_ticket_switch() {
        val config = repo.snapshotProviderConfig()
        assertNotNull("snapshot 不应为 null", config)

        every { prefs.activeTicketId } returns "B"

        assertEquals("A", config!!.ticketId)
        assertEquals("key-A", config.apiKey)
        assertEquals("https://provider-a.example.com/v1/chat", config.baseUrl)
        assertEquals("model-a-flash", config.model)
    }

    // ═══════════ 请求构造不读实时 active ticket ═══════════

    @Test
    fun buildRequest_uses_snapshot_not_active_ticket() {
        val configA = repo.snapshotProviderConfig()!!
        assertEquals("A", configA.ticketId)

        every { prefs.activeTicketId } returns "B"

        val body = OpenAiChatWire.buildRequestBody(
            config = configA,
            systemPrompt = "sys",
            userPrompt = "usr",
            temperature = 0.7,
            stream = false
        )
        val bodyJson = Json.parseToJsonElement(body).jsonObject
        assertEquals("model-a-flash", bodyJson["model"]!!.jsonPrimitive.content)

        val request = OpenAiChatWire.buildRequest(configA, body)
        assertEquals("provider-a.example.com", request.url.host)
        assertEquals("Bearer key-A", request.header("Authorization"))
    }

    @Test
    fun buildRequestBody_emits_thinking_only_when_enableThinking_is_true() {
        val configA = repo.snapshotProviderConfig()!!

        // 直出首选（shape 0）：显式下发 thinking.type=disabled，阻止推理模型默认深思考
        val disabledJson = Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = configA,
                systemPrompt = "sys",
                userPrompt = "usr",
                temperature = 0.7,
                stream = false,
                enableThinking = false
            )
        ).jsonObject
        assertEquals("disabled", disabledJson["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertFalse(disabledJson.containsKey("reasoning_effort"))
        assertFalse(disabledJson.containsKey("enable_thinking"))

        // 直出兜底（shape 1，thinking 参数被拒后）：不带任何 thinking 族字段
        val bareJson = Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = configA,
                systemPrompt = "sys",
                userPrompt = "usr",
                temperature = 0.7,
                stream = false,
                enableThinking = false,
                thinkingShapeIndex = 1
            )
        ).jsonObject
        assertFalse(bareJson.containsKey("thinking"))
        assertFalse(bareJson.containsKey("reasoning_effort"))
        assertFalse(bareJson.containsKey("enable_thinking"))

        val enabledJson = Json.parseToJsonElement(
            OpenAiChatWire.buildRequestBody(
                config = configA,
                systemPrompt = "sys",
                userPrompt = "usr",
                temperature = 0.7,
                stream = false,
                enableThinking = true,
                thinkingShapeIndex = 2
            )
        ).jsonObject
        assertEquals("high", enabledJson["reasoning_effort"]!!.jsonPrimitive.content)
    }

    // ═══════════ retry 不切 Provider ═══════════

    @Test
    fun retry_chain_uses_same_provider_snapshot() {
        val configA = repo.snapshotProviderConfig()!!
        assertEquals("A", configA.ticketId)

        every { prefs.activeTicketId } returns "B"

        val body1 = OpenAiChatWire.buildRequestBody(
            config = configA,
            systemPrompt = "s",
            userPrompt = "u",
            temperature = 0.7,
            stream = true,
            enableThinking = true,
            thinkingShapeIndex = 0
        )
        val req1 = OpenAiChatWire.buildRequest(configA, body1)

        val body2 = OpenAiChatWire.buildRequestBody(
            config = configA,
            systemPrompt = "s",
            userPrompt = "u",
            temperature = 0.7,
            stream = true,
            enableThinking = true,
            thinkingShapeIndex = 1
        )
        val req2 = OpenAiChatWire.buildRequest(configA, body2)

        assertEquals(req1.url.host, req2.url.host)
        assertEquals("provider-a.example.com", req1.url.host)

        assertEquals(req1.header("Authorization"), req2.header("Authorization"))
        assertEquals("Bearer key-A", req1.header("Authorization"))

        val body1Json = Json.parseToJsonElement(body1).jsonObject
        val body2Json = Json.parseToJsonElement(body2).jsonObject
        assertEquals("model-a-flash", body1Json["model"]!!.jsonPrimitive.content)
        assertEquals("model-a-flash", body2Json["model"]!!.jsonPrimitive.content)
    }

    // ═══════════ usage 按原 config 计价 ═══════════

    @Test
    fun usage_billing_uses_request_config_not_active_ticket() {
        val configB = ProviderRequestConfig(
            ticketId = "B",
            apiKey = "key-B",
            baseUrl = "https://deepseek.com/v1/chat",
            model = "model-b-pro"
        )

        every { prefs.activeTicketId } returns "A"

        val hasCacheFields = true
        assertTrue(
            "configB (deepseek.com) 应该计费",
            UsagePricer.shouldBill(configB.baseUrl, hasCacheFields)
        )
        assertFalse(
            "configA (provider-a.example.com) 不应该计费",
            UsagePricer.shouldBill("https://provider-a.example.com/v1/chat", hasCacheFields)
        )

        assertEquals(UsagePricer.PriceTier.PRO, UsagePricer.priceTier(configB.model))
        assertEquals(UsagePricer.PriceTier.FLASH, UsagePricer.priceTier("model-a-flash"))
    }

    @Test
    fun costScope_enum_distinguishes_foreground_and_background() {
        assertFalse(CostScope.FOREGROUND == CostScope.BACKGROUND)
        assertEquals(2, CostScope.entries.size)
    }

    // ═══════════ snapshot 与 configForTicket 缺失配置 fail-closed ═══════════

    @Test
    fun snapshot_returns_null_when_no_active_ticket() {
        every { prefs.activeTicketId } returns null
        assertNull(repo.snapshotProviderConfig())
    }

    @Test
    fun snapshot_returns_null_when_blank_ticketId() {
        every { prefs.activeTicketId } returns ""
        assertNull(repo.snapshotProviderConfig())
        assertNull(repo.configForTicket(""))
    }

    @Test
    fun snapshot_returns_null_when_ticket_not_found() {
        every { prefs.activeTicketId } returns "NONEXISTENT"
        assertNull(repo.snapshotProviderConfig())
        assertNull(repo.configForTicket("NONEXISTENT"))
    }

    @Test
    fun snapshot_returns_null_when_apiKey_missing() {
        every { prefs.getWorkerApiKey("A") } returns null
        assertNull(repo.snapshotProviderConfig())
        assertNull(repo.configForTicket("A"))
    }

    @Test
    fun snapshot_returns_null_when_baseUrl_blank() {
        val ticketNoUrl = ticketA.copy(baseUrl = "")
        every { prefs.getWorkerTickets() } returns listOf(ticketNoUrl, ticketB)
        assertNull(repo.snapshotProviderConfig())
        assertNull(repo.configForTicket("A"))
    }

    @Test
    fun snapshot_returns_null_when_model_blank() {
        val ticketNoModel = ticketA.copy(model = "")
        every { prefs.getWorkerTickets() } returns listOf(ticketNoModel, ticketB)
        assertNull(repo.snapshotProviderConfig())
        assertNull(repo.configForTicket("A"))
    }

    @Test
    fun ticket_and_apikey_come_from_same_ticketId() {
        val config = repo.snapshotProviderConfig()!!
        assertEquals("A", config.ticketId)
        assertEquals("key-A", config.apiKey)

        every { prefs.activeTicketId } returns "B"
        val configB = repo.snapshotProviderConfig()!!
        assertEquals("B", configB.ticketId)
        assertEquals("key-B", configB.apiKey)
    }

    @Test
    fun buildRequest_url_is_already_normalized() {
        val config = repo.snapshotProviderConfig()!!
        OpenAiChatWire.buildRequest(config, "{}")
        assertEquals("https://provider-a.example.com/v1/chat", config.baseUrl)
    }

    @Test
    fun buildRequestBody_model_from_config() {
        val config = ProviderRequestConfig(
            ticketId = "X",
            apiKey = "key-X",
            baseUrl = "https://x.example.com/v1/chat",
            model = "custom-model-flash"
        )
        val body = OpenAiChatWire.buildRequestBody(
            config = config,
            systemPrompt = "s",
            userPrompt = "u",
            temperature = 0.5,
            stream = false
        )
        val bodyJson = Json.parseToJsonElement(body).jsonObject
        assertEquals("custom-model-flash", bodyJson["model"]!!.jsonPrimitive.content)
    }
}
