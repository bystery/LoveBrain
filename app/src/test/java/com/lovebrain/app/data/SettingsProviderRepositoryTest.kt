package com.lovebrain.app.data

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderTicket
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 供应商仓库的「保存 = 测连 = 生成」三处同一口径、入口校验、损坏防清空与并发串行化契约。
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

    // ═══════════ 入口校验：非法 URL 与非法 API Key 拦截 ═══════════

    @Test
    fun `saving rejects invalid endpoints before touching storage`() = runTest {
        listOf(
            "sk-1234567890abcdef",
            "https://api.example.com/v1 sk-123456",
            "http://api.example.com/v1",
            "http://192.168.1.10:11434/v1",
            "https:///v1"
        ).forEach { badEndpoint ->
            val res = repo.save(config(endpoint = badEndpoint), apiKeyUpdate = "sk-valid-key")
            assertTrue("非法地址必须拦截：$badEndpoint", res is CommitResult.Failure)
        }
        verify(exactly = 0) { settings.setWorkerTickets(any()) }
        verify(exactly = 0) { settings.saveWorkerApiKey(any(), any()) }
    }

    @Test
    fun `saving accepts loopback http and legal https containing sk substring`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null

        val loopback = repo.save(config(endpoint = "http://127.0.0.1:11434/v1"), apiKeyUpdate = "sk-local")
        assertEquals(CommitResult.Success, loopback)

        val skDomain = repo.save(
            config(endpoint = "https://ask-ai.example.com/v1", providerId = "prov_2"),
            apiKeyUpdate = "sk-valid-key_2.0"
        )
        assertEquals(CommitResult.Success, skDomain)
    }

    @Test
    fun `saving rejects api keys containing whitespace, control characters or non-ascii`() = runTest {
        listOf(
            "sk-line1\nsk-line2",
            "sk-line1\rsk-line2",
            "sk-with space",
            "sk-tab\tchar",
            "sk-null\u0000char",
            "sk-中文密钥"
        ).forEach { badKey ->
            val res = repo.save(config(), apiKeyUpdate = badKey)
            assertTrue("畸形 API Key 必须拦截", res is CommitResult.Failure)
        }
        verify(exactly = 0) { settings.setWorkerTickets(any()) }
        verify(exactly = 0) { settings.saveWorkerApiKey(any(), any()) }
    }

    @Test
    fun `saving trims surrounding whitespace on a valid api key`() = runTest {
        every { settings.getWorkerTickets() } returns emptyList()
        every { settings.activeTicketId } returns null

        val res = repo.save(config(), apiKeyUpdate = "  sk-valid_123.abc-def  ")

        assertEquals(CommitResult.Success, res)
        verify { settings.saveWorkerApiKey("prov_new", "sk-valid_123.abc-def") }
    }

    // ═══════════ 损坏工单 JSON：可读不崩溃、写路径拒绝覆盖清空 ═══════════

    @Test
    fun `worker tickets codec distinguishes missing storage from corrupted json`() {
        assertEquals(emptyList<ProviderTicket>(), WorkerTicketsCodec.decodeTicketsOrThrow(null))
        assertEquals(emptyList<ProviderTicket>(), WorkerTicketsCodec.decodeTicketsOrThrow("   "))

        val err = assertThrows(CorruptedListException::class.java) {
            WorkerTicketsCodec.decodeTicketsOrThrow("{corrupted_json")
        }
        assertTrue(err.message!!.contains("损坏"))
    }

    @Test
    fun `corrupted worker_tickets_json never crashes cold start and refuses save overwrite`() = runTest {
        var corruptionNotified = false
        assertNull(
            WorkerTicketsCodec.decodeTicketsOrNull("{corrupted_json") { corruptionNotified = true }
        )
        assertTrue("损坏 JSON 必须触发错误回调而非静默吞掉", corruptionNotified)

        val corruptedPrefs = mockk<SecurePrefs>(relaxed = true)
        every { corruptedPrefs.isEncryptedStorageReady } returns true
        every { corruptedPrefs.activeTicketId } returns "prov_existing"
        every { corruptedPrefs.getWorkerTicketsJson() } returns "{corrupted_json"
        every { corruptedPrefs.getWorkerTicketsOrNull() } answers {
            WorkerTicketsCodec.decodeTicketsOrNull(corruptedPrefs.getWorkerTicketsJson())
        }
        every { corruptedPrefs.getWorkerTickets() } answers {
            corruptedPrefs.getWorkerTicketsOrNull() ?: emptyList()
        }

        // 冷启动读列表不崩溃，降级为安全空视图
        assertNull(corruptedPrefs.getWorkerTicketsOrNull())
        assertEquals(emptyList<ProviderTicket>(), corruptedPrefs.getWorkerTickets())

        val repo = SettingsProviderRepository(corruptedPrefs, gateway)
        // 首读即损坏：没有「上一次」可保留，列表为空但必须带明确的损坏标志，而不是伪装成「从未配置」
        assertEquals(emptyList<ProviderConfig>(), repo.configurations.first().providers)
        assertTrue(repo.configurations.first().configCorrupted)

        // 写路径拒绝覆盖清空已有损坏数据
        val saveRes = repo.save(config(), apiKeyUpdate = "sk-valid-key")
        assertTrue("损坏 JSON 存在时 save 必须显式失败", saveRes is CommitResult.Failure)
        verify(exactly = 0) { corruptedPrefs.setWorkerTickets(any()) }
        verify(exactly = 0) { corruptedPrefs.saveWorkerApiKey(any(), any()) }

        val removeRes = repo.remove(ProviderId("prov_existing"))
        assertTrue("损坏 JSON 存在时 remove 必须显式失败", removeRes is CommitResult.Failure)
        verify(exactly = 0) { corruptedPrefs.setWorkerTickets(any()) }
    }

    @Test
    fun `a healthy snapshot is never flagged as corrupted`() = runTest {
        every { settings.getWorkerTicketsOrNull() } returns emptyList()

        assertFalse(repo.configurations.first().configCorrupted)
    }

    /**
     * How it breaks red：`readSnapshot()` 损坏时 `?: emptyList()`
     * ⇒ 写路径成功落盘后的回读若恰好读不出工单，供应商列表被吞成空发给 UI，
     * 用户看到「配置全没了」，而真实情况是「配置还在但读不出来」。
     *
     * 唯一能到达发布读的场景：同一把锁内，写路径的校验读成功、随后的回读损坏。
     */
    @Test
    fun `snapshot published after a save reads corrupted tickets keeps the last good providers and flags corruption`() = runTest {
        val healthy = listOf(
            ProviderTicket(
                id = "prov_kept", name = "保留的供应商",
                baseUrl = "https://kept.example.com/v1/chat/completions", model = "m1"
            )
        )
        val store = mockk<SettingsStorePort>(relaxed = true)
        every { store.isEncryptedStorageReady } returns true
        every { store.activeTicketId } returns "prov_kept"
        every { store.getWorkerApiKey("prov_kept") } returns "sk-kept"
        every { store.getWorkerTicketsOrNull() } returns healthy
        val repo = SettingsProviderRepository(store, gateway)
        val before = repo.configurations.first()
        assertEquals(listOf("prov_kept"), before.providers.map { it.id.value })
        assertFalse(before.configCorrupted)

        // 校验读成功（第 1 次），回读损坏（第 2 次）
        every { store.getWorkerTicketsOrNull() } returnsMany listOf(healthy, null)
        val res = repo.activate(ProviderId("prov_kept"))

        assertEquals(CommitResult.Success, res)
        val after = repo.configurations.first()
        assertEquals("损坏时保留上一次成功快照的供应商列表", before.providers, after.providers)
        assertEquals(before.activeId, after.activeId)
        assertTrue("必须带明确的损坏标志而非静默保留", after.configCorrupted)
    }

    @Test
    fun `constructor rethrows CancellationException instead of disguising cancellation as corruption`() {
        every { settings.getWorkerTicketsOrNull() } throws CancellationException("cancelled")

        // 构造期回读即取消：必须原样抛出，不得吞成「损坏」让上层误判存储状态
        assertThrows(CancellationException::class.java) {
            SettingsProviderRepository(settings, gateway)
        }
    }

    // ═══════════ Keystore 降级恢复后 fallback 偏好全量迁移 ═══════════

    private class FallbackMigrationHarness(
        encrypted: Map<String, Any> = emptyMap(),
        fallback: Map<String, Any> = emptyMap()
    ) {
        val encrypted = encrypted.toMutableMap()
        val fallbackRemaining = fallback.toMutableMap()
        var cleared = 0

        fun run() {
            migrateFallbackToEncrypted(
                fallbackEntries = fallbackRemaining.toMap(),
                encryptedContains = { it in encrypted },
                copyToEncrypted = { k, v -> encrypted[k] = v },
                clearFallback = { fallbackRemaining.clear(); cleared++ }
            )
        }
    }

    @Test
    fun `migrateFallbackToEncrypted restores tickets, activeTicketId and keys when main prefs are empty`() {
        val ticketsJson = """[{"id":"t1","name":"Recovered","baseUrl":"https://a.example.com/v1/chat/completions","model":"m1"}]"""
        val h = FallbackMigrationHarness(
            fallback = mapOf(
                "provider_key_t1" to "sk-fallback-1",
                "worker_tickets_json" to ticketsJson,
                "active_ticket_id" to "t1",
                "unrelated_key" to "keep_me"
            )
        )

        h.run()

        assertEquals("sk-fallback-1", h.encrypted["provider_key_t1"])
        assertEquals(ticketsJson, h.encrypted["worker_tickets_json"])
        assertEquals("t1", h.encrypted["active_ticket_id"])
        // 过去这个键不在白名单里，被永久丢弃在 fallback 里
        assertEquals("keep_me", h.encrypted["unrelated_key"])
        assertEquals("搬过任何键就必须清空 fallback", emptyMap<String, Any>(), h.fallbackRemaining)
        assertEquals(1, h.cleared)
    }

    @Test
    fun `migrateFallbackToEncrypted does not overwrite existing main tickets or activeTicketId`() {
        val h = FallbackMigrationHarness(
            encrypted = mapOf(
                "worker_tickets_json" to """[{"id":"t_main"}]""",
                "active_ticket_id" to "t_main"
            ),
            fallback = mapOf(
                "provider_key_t1" to "sk-fallback-1",
                "worker_tickets_json" to """[{"id":"t1"}]""",
                "active_ticket_id" to "t1"
            )
        )

        h.run()

        // 降级期间重填的 Key 始终以 fallback 为准；两份整覆盖的敏感键加密侧有则不覆盖
        assertEquals(
            mapOf(
                "provider_key_t1" to "sk-fallback-1",
                "worker_tickets_json" to """[{"id":"t_main"}]""",
                "active_ticket_id" to "t_main"
            ),
            h.encrypted
        )
        assertEquals(emptyMap<String, Any>(), h.fallbackRemaining)
    }

    @Test
    fun `migrateFallbackToEncrypted carries every preference kind the degraded session wrote`() {
        val h = FallbackMigrationHarness(
            fallback = mapOf<String, Any>(
                "v15_theme_id" to "GREEN",
                "v15_legacy_migration_done" to true,
                "capture_enabled" to true,
                "accessibility_disclosure_version" to 3,
                "panel_width" to 720,
                "v15_inspiration_saved_ids" to setOf("insp_1", "insp_2"),
                "provider_key_t9" to "sk-9",
                "worker_tickets_json" to "[]"
            )
        )

        h.run()

        // 迁移完成标记与全部用户偏好过去会被永久丢弃
        assertEquals(
            setOf(
                "v15_theme_id",
                "v15_legacy_migration_done",
                "capture_enabled",
                "accessibility_disclosure_version",
                "panel_width",
                "v15_inspiration_saved_ids",
                "provider_key_t9",
                "worker_tickets_json"
            ),
            h.encrypted.keys
        )
        assertEquals(true, h.encrypted["capture_enabled"])
        assertEquals(setOf("insp_1", "insp_2"), h.encrypted["v15_inspiration_saved_ids"])
        assertEquals(emptyMap<String, Any>(), h.fallbackRemaining)
    }

    @Test
    fun `migrateFallbackToEncrypted leaves encrypted side and fallback untouched when nothing is missing`() {
        val same = mapOf<String, Any>(
            "v15_theme_id" to "GREEN",
            "worker_tickets_json" to "[]",
            "active_ticket_id" to "t1"
        )
        val h = FallbackMigrationHarness(encrypted = same, fallback = same)

        h.run()

        assertEquals(same, h.encrypted)
        assertEquals("没有任何搬运就不得清空 fallback", same, h.fallbackRemaining)
        assertEquals(0, h.cleared)
    }

    @Test
    fun `migrateFallbackToEncrypted never copies an empty api key placeholder`() {
        val h = FallbackMigrationHarness(
            fallback = mapOf<String, Any>(
                "provider_key_blank" to "",
                "v15_theme_id" to "GREEN"
            )
        )

        h.run()

        assertFalse("空串 Key 不是有效凭据，不得搬入加密侧", "provider_key_blank" in h.encrypted)
        assertEquals("GREEN", h.encrypted["v15_theme_id"])
        assertEquals(emptyMap<String, Any>(), h.fallbackRemaining)
    }

    // ═══════════ SettingsCaptureRepository 并发写串行化 ═══════════

    @Test
    fun `SettingsCaptureRepository serializes concurrent saves without interleaving state publication`() = runBlocking {
        var enabled = false
        var disclosure = 0
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val secondEnteredWrite = AtomicBoolean(false)
        val writeCall = java.util.concurrent.atomic.AtomicInteger(0)

        val store = mockk<SettingsStorePort>(relaxed = true)
        every { store.captureEnabled } answers { enabled }
        every { store.captureEnabled = any() } answers {
            if (writeCall.incrementAndGet() == 1) {
                firstEntered.countDown()
                assertTrue(releaseFirst.await(5, TimeUnit.SECONDS))
            } else {
                secondEnteredWrite.set(true)
            }
            enabled = firstArg()
        }
        every { store.accessibilityDisclosureVersion } answers { disclosure }
        every { store.accessibilityDisclosureVersion = any() } answers {
            disclosure = firstArg()
        }

        val captureRepo = SettingsCaptureRepository(store)
        val t1 = async(Dispatchers.IO) {
            captureRepo.save(CaptureSettings(consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION, requestedEnabled = true))
        }
        assertTrue(firstEntered.await(5, TimeUnit.SECONDS))

        val t2 = async(Dispatchers.IO) {
            captureRepo.save(CaptureSettings(consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION, requestedEnabled = false))
        }
        // 第一笔写入持锁期间，第二笔不得穿插进入写临界区
        Thread.sleep(60)
        assertFalse("并发 save 必须由同一把锁串行化", secondEnteredWrite.get())

        releaseFirst.countDown()
        val results = listOf(t1, t2).awaitAll()
        assertEquals(listOf(CommitResult.Success, CommitResult.Success), results)
        assertTrue(secondEnteredWrite.get())
        assertEquals(
            CaptureSettings(consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION, requestedEnabled = false),
            captureRepo.settings.first()
        )
    }
}
