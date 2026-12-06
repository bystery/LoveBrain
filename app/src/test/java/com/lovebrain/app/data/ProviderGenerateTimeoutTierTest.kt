package com.lovebrain.app.data

import android.util.Log
import com.lovebrain.app.AppConfig
import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderTicket
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 供应商生成超时有界白名单（60/120/180/300s，默认 120s，连接与写超时不跟档位放开）单测。
 */
class ProviderGenerateTimeoutTierTest {

    private lateinit var prefs: SecurePrefs

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0

        prefs = mockk(relaxed = true)
        every { prefs.activeTicketId } returns "A"
        every { prefs.getWorkerApiKey(any()) } returns "key-A"
        every { prefs.thinkingMode } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private fun ticketWith(timeoutSec: Int?) = ProviderTicket(
        id = "A",
        name = "慢速兼容服务",
        baseUrl = "https://provider-a.example.com/v1/chat",
        model = "model-a-flash",
        thinkingMode = 0,
        generateTimeoutSec = timeoutSec
    )

    private fun configAt(timeoutSec: Int?): ProviderRequestConfig {
        every { prefs.getWorkerTickets() } returns listOf(ticketWith(timeoutSec))
        return ProviderConfigResolver(prefs).resolveFor("A")!!
    }

    @Test
    fun `the whitelist is exactly the four bounded tiers`() {
        assertEquals(listOf(60, 120, 180, 300), GenerationTimeoutTier.options.map { it.seconds })
    }

    @Test
    fun `the default tier is 120 seconds and matches AppConfig`() {
        assertEquals(120, GenerationTimeoutTier.DEFAULT.seconds)
        assertEquals(AppConfig.GENERATE_TIMEOUT_MS, GenerationTimeoutTier.DEFAULT.millis)
        assertEquals(300_000L, GenerationTimeoutTier.SEC_300.millis)
    }

    @Test
    fun `a ticket without tier freezes 120 seconds into request config`() {
        val config = configAt(null)
        assertEquals(AppConfig.GENERATE_TIMEOUT_MS, config.generateTimeoutMs)
        assertEquals(AppConfig.STREAM_READ_TIMEOUT_SEC, config.streamReadTimeoutSec)
    }

    @Test
    fun `legacy ticket json without timeout field decodes to null and resolves to default`() {
        val legacyJson = """[{"id":"A","name":"老数据","baseUrl":"https://provider-a.example.com/v1/chat",""" +
            """"model":"model-a-flash","models":["model-a-flash"],"thinkingMode":0}]"""
        val decoded = Json { ignoreUnknownKeys = true }
            .decodeFromString(ListSerializer(ProviderTicket.serializer()), legacyJson)
        assertEquals(1, decoded.size)
        assertNull(decoded.single().generateTimeoutSec)
        every { prefs.getWorkerTickets() } returns decoded
        assertEquals(AppConfig.GENERATE_TIMEOUT_MS, ProviderConfigResolver(prefs).resolveFor("A")!!.generateTimeoutMs)
    }

    @Test
    fun `invalid out-of-whitelist timeout values fall back to default 120s`() {
        listOf(-1, 0, 15, 999, Int.MAX_VALUE).forEach { raw ->
            assertNull(GenerationTimeoutTier.fromSecondsOrNull(raw))
            assertEquals(120_000L, configAt(raw).generateTimeoutMs)
        }
    }

    @Test
    fun `the 300 second tier builds an okhttp client reading for 300 seconds while connect and write stay fixed`() {
        val config = configAt(300)
        assertEquals(300_000L, config.generateTimeoutMs)
        assertEquals(300L, config.streamReadTimeoutSec)

        val client = CancellableHttpTransport.streamClient(config.streamReadTimeoutSec)
        assertEquals(300_000, client.readTimeoutMillis)
        assertSame(client, CancellableHttpTransport.streamClient(300L))
        assertNotSame(client, CancellableHttpTransport.streamClient(60L))
        assertEquals((AppConfig.CONNECT_TIMEOUT_SEC * 1000).toInt(), client.connectTimeoutMillis)
        assertEquals((AppConfig.WRITE_TIMEOUT_SEC * 1000).toInt(), client.writeTimeoutMillis)
    }

    @Test
    fun `streaming call uses per-ticket streamClient rather than global fixed client`() {
        val file = File("src/main/java/com/lovebrain/app/data/DeepSeekRepository.kt").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/data/DeepSeekRepository.kt")
        assertTrue(file.isFile)
        val code = SourceScan.maskComments(file.readText(Charsets.UTF_8))
        // 锚定的是契约本身：流式客户端按冻结快照（ProviderRequestConfig）的读超时档位取，而非全局固定值。
        // 快照在 streamOnce 的参数名叫 config，streamReadTimeoutSec 只可能来自 ProviderRequestConfig
        assertTrue(code.contains("streamClient(config.streamReadTimeoutSec)"))
        assertFalse(code.contains("private val streamClient"))
    }
}
