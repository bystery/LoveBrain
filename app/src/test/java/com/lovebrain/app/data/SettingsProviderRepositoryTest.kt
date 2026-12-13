package com.lovebrain.app.data

import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.domain.port.SettingsStorePort
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 供应商仓库的「保存 = 测连 = 生成」三处同一口径契约。
 *
 * 审计问题 1 的两个断链现场：
 * 1. 直接保存的 `/v1` 短地址原样落盘，生成 POST 到 `/v1` 直接 404；
 * 2. 表单内「检测连接」读库不读草稿——新建未保存 100%「供应商不存在」，且把内部 model id 当模型名发出去。
 */
class SettingsProviderRepositoryTest {

    private val settings: SettingsStorePort = mockk(relaxed = true)
    private val gateway: AiGateway = mockk<AiGateway>()
    private val repo = SettingsProviderRepository(settings, gateway)

    private fun config(
        endpoint: String = "https://api.example.com/v1",
        modelName: String = "gpt-4o-mini",
        modelId: String = "model_7f3a-uuid-internal",
        providerId: String = "prov_new"
    ) = ProviderConfig(
        id = ProviderId(providerId),
        name = "我的中转",
        endpoint = endpoint,
        credentialRef = null,
        models = listOf(ModelConfig(id = ModelId(modelId), name = modelName)),
        activeModelId = ModelId(modelId)
    )

    // ═══════════ save：落盘前收敛成完整端点 ═══════════

    @Test
    fun `saving a v1 short address persists the full chat completions endpoint`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null

        val res = repo.save(config(endpoint = "https://api.deepseek.com/v1"), apiKeyUpdate = "sk-x")

        assertEquals(CommitResult.Success, res)
        val persisted = slot<List<ProviderTicket>>()
        verify { settings.setWorkerTickets(capture(persisted)) }
        // 过去这里原样存 "https://api.deepseek.com/v1"，正式生成 POST 过去必 404
        assertEquals("https://api.deepseek.com/v1/chat/completions", persisted.captured.single().baseUrl)
    }

    @Test
    fun `saving a root address persists the v1 chat completions endpoint`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null

        repo.save(config(endpoint = "https://api.example.com"), apiKeyUpdate = "sk-x")

        val persisted = slot<List<ProviderTicket>>()
        verify { settings.setWorkerTickets(capture(persisted)) }
        assertEquals("https://api.example.com/v1/chat/completions", persisted.captured.single().baseUrl)
    }

    @Test
    fun `saving an already complete endpoint leaves it untouched`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null

        repo.save(config(endpoint = "https://gateway.example.com/custom/v1/chat/completions"), apiKeyUpdate = "sk-x")

        val persisted = slot<List<ProviderTicket>>()
        verify { settings.setWorkerTickets(capture(persisted)) }
        assertEquals("https://gateway.example.com/custom/v1/chat/completions", persisted.captured.single().baseUrl)
    }

    @Test
    fun `saving keeps the real model name and never the internal model id`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null

        repo.save(config(modelName = "moonshot-v1-8k", modelId = "model_7f3a-uuid-internal"), apiKeyUpdate = "sk-x")

        val persisted = slot<List<ProviderTicket>>()
        verify { settings.setWorkerTickets(capture(persisted)) }
        assertEquals("moonshot-v1-8k", persisted.captured.single().model)
    }

    // ═══════════ verify：测草稿，不读库 ═══════════

    @Test
    fun `verifying a never-saved draft probes the draft endpoint instead of failing with provider not found`() = runTest {
        // 工单表是空的：旧实现读库查不到，直接返回「供应商不存在」
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.getWorkerApiKey("prov_new") } returns null
        coEvery { gateway.testConnection(any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.openai.com/v1/chat/completions")

        val res = repo.verify(
            endpoint = "https://api.openai.com/v1",
            apiKey = "sk-draft",
            modelName = "gpt-4o-mini",
            providerId = ProviderId("prov_new")
        )

        assertTrue(res.success)
        // 发给服务端的是真实模型名，不是 model_xxx 内部 id；地址已收敛成完整端点
        coVerify { gateway.testConnection("sk-draft", "gpt-4o-mini", "https://api.openai.com/v1/chat/completions") }
    }

    @Test
    fun `verifying with a blank key falls back to the stored key of the same provider`() = runTest {
        every { settings.getWorkerApiKey("prov_saved") } returns "sk-stored"
        coEvery { gateway.testConnection(any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://x.example.com/v1/chat/completions")

        repo.verify(
            endpoint = "https://x.example.com/v1",
            apiKey = "   ",
            modelName = "gpt-4o-mini",
            providerId = ProviderId("prov_saved")
        )

        coVerify { gateway.testConnection("sk-stored", "gpt-4o-mini", "https://x.example.com/v1/chat/completions") }
    }

    @Test
    fun `verifying an edited draft probes the edited values not the stored ones`() = runTest {
        val stored = ProviderTicket(
            id = "prov_saved", name = "旧名字", baseUrl = "https://old.example.com/v1/chat/completions", model = "old-model"
        )
        every { settings.getWorkerTickets() } returns listOf(stored)
        every { settings.getWorkerApiKey("prov_saved") } returns "sk-old"
        coEvery { gateway.testConnection(any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://new.example.com/v1/chat/completions")

        // 用户刚把地址、模型名、Key 都改了但还没保存
        repo.verify(
            endpoint = "https://new.example.com/v1",
            apiKey = "sk-new",
            modelName = "new-model",
            providerId = ProviderId("prov_saved")
        )

        coVerify { gateway.testConnection("sk-new", "new-model", "https://new.example.com/v1/chat/completions") }
    }

    @Test
    fun `verifying never writes anything to storage`() = runTest {
        // 测连只是探测：草稿还没保存，把结果落盘等于替用户做了保存决定
        every { settings.getWorkerTickets() } returns emptyList()
        coEvery { gateway.testConnection(any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.openai.com/v1/chat/completions")

        repo.verify(
            endpoint = "https://api.openai.com/v1",
            apiKey = "sk-draft",
            modelName = "gpt-4o-mini",
            providerId = ProviderId("prov_new")
        )

        verify(exactly = 0) { settings.setWorkerTickets(any()) }
        verify(exactly = 0) { settings.saveWorkerApiKey(any(), any()) }
    }

    @Test
    fun `verifying rejects a blank model name before touching the network`() = runTest {
        val res = repo.verify(
            endpoint = "https://api.openai.com/v1",
            apiKey = "sk-draft",
            modelName = "   ",
            providerId = ProviderId("prov_new")
        )

        assertEquals(false, res.success)
        coVerify(exactly = 0) { gateway.testConnection(any(), any(), any()) }
    }

    // ═══════════ 三处同一口径 ═══════════

    @Test
    fun `the endpoint that gets verified is exactly the one that gets persisted`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null
        coEvery { gateway.testConnection(any(), any(), any()) } returns
            ConnectionTestResult(success = true, resolvedUrl = "https://api.deepseek.com/v1/chat/completions")

        val draft = config(endpoint = "https://api.deepseek.com/v1")
        val verified = repo.verify(draft.endpoint, "sk-x", "gpt-4o-mini", draft.id)
        repo.save(draft, apiKeyUpdate = "sk-x")

        val persisted = slot<List<ProviderTicket>>()
        verify { settings.setWorkerTickets(capture(persisted)) }
        // 测通的那个地址必须就是保存后生成要 POST 的地址——两者不同就是「测通了但用不了」
        assertEquals(verified.resolvedUrl, persisted.captured.single().baseUrl)
    }

    // ═══════════ 加密存储降级必须对用户可见 ═══════════

    /**
     * How it breaks red：`readSnapshot()` 不再读 `isEncryptedStorageReady`
     * ⇒ Keystore 不可用时快照仍报健康，供应商页永远不给警示，
     * 用户看到的只剩「明明填过 Key，重开后却显示未配置完整」。
     */
    @Test
    fun `snapshot reports degraded storage when the keystore is unavailable`() = runTest {
        every { settings.isEncryptedStorageReady } returns false

        val repo = SettingsProviderRepository(settings, gateway)
        assertEquals(true, repo.configurations.first().storageDegraded)
    }

    @Test
    fun `snapshot reports healthy storage by default`() = runTest {
        every { settings.isEncryptedStorageReady } returns true

        val repo = SettingsProviderRepository(settings, gateway)
        assertEquals(false, repo.configurations.first().storageDegraded)
    }

    /** 每次落盘后回读的快照也要带上这个标记：降级是进程级状态，不随某一次保存而变。 */
    @Test
    fun `snapshot refreshed after a save keeps carrying the degraded flag`() = runTest {
        every { settings.isEncryptedStorageReady } returns false
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null
        val repo = SettingsProviderRepository(settings, gateway)

        repo.save(config(), apiKeyUpdate = "sk-x")

        assertEquals(true, repo.configurations.first().storageDegraded)
    }
}
