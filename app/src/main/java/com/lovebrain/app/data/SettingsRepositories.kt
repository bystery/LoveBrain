package com.lovebrain.app.data

import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.ChatStyleRepository
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.InspirationItem
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.util.OpenAiChatEndpointResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 全局主题仓库（先持久化到 SettingsStorePort 再发布 StateFlow，默认 GREEN） */
class SettingsThemeRepository(
    private val settings: SettingsStorePort
) : ThemeRepository {
    private val _selectedTheme = MutableStateFlow(settings.themeId)
    override val selectedTheme: StateFlow<ThemeId> = _selectedTheme.asStateFlow()

    override suspend fun select(theme: ThemeId): CommitResult {
        settings.themeId = theme
        _selectedTheme.value = theme
        return CommitResult.Success
    }
}

/** 聊天风格仓库（先持久化到 SettingsStorePort 再发布 StateFlow，默认 DAILY；仅切换 01_reply Prompt） */
class SettingsChatStyleRepository(
    private val settings: SettingsStorePort
) : ChatStyleRepository {
    private val _chatStyle = MutableStateFlow(settings.chatStyle)
    override val chatStyle: StateFlow<ChatStyle> = _chatStyle.asStateFlow()

    override suspend fun select(style: ChatStyle): CommitResult {
        settings.chatStyle = style
        _chatStyle.value = style
        return CommitResult.Success
    }
}

/** 当前选中人物上下文仓库（仅存稳定 PersonId） */
class SettingsPersonContextRepository(
    private val settings: SettingsStorePort
) : PersonContextRepository {
    private val lock = Any()
    private val _selectedPerson = MutableStateFlow(settings.selectedPersonId?.let(::PersonId))
    override val selectedPerson: StateFlow<PersonId?> = _selectedPerson.asStateFlow()

    override suspend fun remember(id: PersonId?): CommitResult = synchronized(lock) {
        setSelectedPerson(id)
        CommitResult.Success
    }

    internal fun rememberLegacyIfUnset(id: PersonId) = synchronized(lock) {
        if (_selectedPerson.value == null) setSelectedPerson(id)
    }

    private fun setSelectedPerson(id: PersonId?) {
        settings.selectedPersonId = id?.value
        _selectedPerson.value = id
    }
}

/** 供应商配置仓库（映射 SecurePrefs 工单与分条密文 API Key，UiState 绝不持有明文 Key） */
class SettingsProviderRepository(
    private val settings: SettingsStorePort,
    private val aiGateway: AiGateway
) : ProviderRepository {

    private val lock = Any()
    private val _configurations = MutableStateFlow(readSnapshot(previous = null))
    override val configurations: Flow<ProviderSnapshot> = _configurations.asStateFlow()

    override suspend fun save(config: ProviderConfig, apiKeyUpdate: String?): CommitResult {
        if (config.name.isBlank()) return CommitResult.Failure("供应商名称不能为空")
        if (config.endpoint.isBlank()) return CommitResult.Failure("接口地址不能为空")
        val cleanedApiKey = apiKeyUpdate?.trim()
        if (!cleanedApiKey.isNullOrEmpty()) {
            validateApiKey(cleanedApiKey)?.let { return it }
        }
        val modelNames = config.models.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
        if (modelNames.isEmpty()) return CommitResult.Failure("请至少配置一个模型名称")
        val activeModel = config.models.firstOrNull { it.id == config.activeModelId }?.name?.trim()
            ?.takeIf { it in modelNames } ?: modelNames.first()
        val timeout = GenerationTimeoutTier.fromSecondsOrDefault(config.timeoutSeconds).seconds

        // Why 落盘前先收敛再走与生成同一口径的地址准入（含 HttpsTrustGuard）：绝不把畸形或明文外联地址写进存储
        val resolvedEndpoint = OpenAiChatEndpointResolver.resolve(config.endpoint)
        val validatedEndpoint = try {
            ProviderConfigResolver.normalizeBaseUrlForStorage(resolvedEndpoint)
        } catch (e: IllegalArgumentException) {
            return CommitResult.Failure(e.message?.takeIf { it.isNotBlank() } ?: "接口地址格式不正确，请检查后重试")
        }

        val updatedTicket = ProviderTicket(
            id = config.id.value,
            name = config.name.trim(),
            baseUrl = validatedEndpoint,
            model = activeModel,
            models = modelNames,
            generateTimeoutSec = timeout
        )
        return synchronized(lock) {
            val current = readTicketsForMutation().getOrElse { err ->
                return@synchronized CommitResult.Failure(
                    err.message?.takeIf { it.isNotBlank() } ?: "本地供应商配置已损坏，已阻止覆盖保存"
                )
            }.toMutableList()
            val idx = current.indexOfFirst { it.id == updatedTicket.id }
            if (idx >= 0) current[idx] = updatedTicket else current.add(updatedTicket)
            settings.setWorkerTickets(current)

            if (!cleanedApiKey.isNullOrEmpty()) {
                settings.saveWorkerApiKey(updatedTicket.id, cleanedApiKey)
            }
            if (settings.activeTicketId.isNullOrBlank()) {
                settings.activeTicketId = updatedTicket.id
            }
            publishSnapshot()
            CommitResult.Success
        }
    }

    override suspend fun activate(id: ProviderId): CommitResult = synchronized(lock) {
        val tickets = readTicketsForMutation().getOrElse { err ->
            return@synchronized CommitResult.Failure(
                err.message?.takeIf { it.isNotBlank() } ?: "本地供应商配置已损坏，无法切换供应商"
            )
        }
        if (tickets.none { it.id == id.value }) return@synchronized CommitResult.Failure("供应商不存在")
        settings.activeTicketId = id.value
        publishSnapshot()
        CommitResult.Success
    }

    override suspend fun remove(id: ProviderId): CommitResult = synchronized(lock) {
        val current = readTicketsForMutation().getOrElse { err ->
            return@synchronized CommitResult.Failure(
                err.message?.takeIf { it.isNotBlank() } ?: "本地供应商配置已损坏，已阻止覆盖保存"
            )
        }
        val next = current.filterNot { it.id == id.value }
        settings.setWorkerTickets(next)
        settings.deleteWorkerApiKey(id.value)
        if (settings.activeTicketId == id.value) {
            settings.activeTicketId = next.firstOrNull()?.id
        }
        publishSnapshot()
        CommitResult.Success
    }

    /**
     * 只探测、不落盘：草稿还没保存，把探测结果写进工单等于替用户做了保存决定。
     */
    override suspend fun verify(endpoint: String, apiKey: String, modelName: String, providerId: ProviderId): ConnectionTestResult {
        if (endpoint.isBlank()) return ConnectionTestResult(success = false, message = "接口地址不能为空")
        if (modelName.isBlank()) return ConnectionTestResult(success = false, message = "请先填写模型名称")
        // Key 草稿留空 = 保持不变，回读这家供应商已存的那把
        val effectiveKey = apiKey.trim().ifBlank { settings.getWorkerApiKey(providerId.value).orEmpty() }
        // 与 save() 同一条收敛规则：测通的那个地址，就是保存后生成要 POST 的地址
        val resolvedEndpoint = OpenAiChatEndpointResolver.resolve(endpoint)
        return aiGateway.testConnection(effectiveKey, modelName.trim(), resolvedEndpoint)
    }

    private fun validateApiKey(trimmedKey: String): CommitResult.Failure? {
        if (trimmedKey.any { ch -> ch.code !in 0x21..0x7E }) {
            return CommitResult.Failure("API Key 仅支持可见 ASCII 字符，不能包含空格、换行或非 ASCII 字符")
        }
        return null
    }

    private fun readTicketsOrNull(): List<ProviderTicket>? = try {
        settings.getWorkerTicketsOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun readTicketsForMutation(): Result<List<ProviderTicket>> {
        readTicketsOrNull()?.let { return Result.success(it) }
        return Result.failure(CorruptedListException("本地供应商配置数据损坏，已阻止覆盖保存"))
    }

    /** 写路径回读发布：损坏时保留上一次成功快照并打上损坏标志，绝不把空列表当成真实配置发给 UI。 */
    private fun publishSnapshot() {
        _configurations.value = readSnapshot(previous = _configurations.value)
    }

    private fun readSnapshot(previous: ProviderSnapshot?): ProviderSnapshot {
        val tickets = readTicketsOrNull()
            ?: return (previous ?: ProviderSnapshot()).copy(configCorrupted = true)
        val configs = tickets.map { t ->
            val hasKey = !settings.getWorkerApiKey(t.id).isNullOrBlank()
            val modelList = (if (t.models.isNotEmpty()) t.models else listOfNotNull(t.model.takeIf { it.isNotBlank() }))
            val models = modelList.map { mName ->
                ModelConfig(
                    id = ModelId(mName),
                    name = mName
                )
            }
            val activeModelId = ModelId(t.model.ifBlank { modelList.firstOrNull().orEmpty() })
            ProviderConfig(
                id = ProviderId(t.id),
                name = t.name,
                endpoint = t.baseUrl,
                credentialRef = if (hasKey) CredentialRef("secure:${t.id}") else null,
                models = models,
                activeModelId = activeModelId,
                timeoutSeconds = GenerationTimeoutTier.fromSecondsOrDefault(t.generateTimeoutSec).seconds
            )
        }
        val activeId = settings.activeTicketId?.takeIf { id -> configs.any { it.id.value == id } }?.let(::ProviderId)
        return ProviderSnapshot(providers = configs, activeId = activeId, storageDegraded = !settings.isEncryptedStorageReady)
    }
}

/** 无障碍按需截屏采集配置仓库 */
class SettingsCaptureRepository(
    private val store: SettingsStorePort
) : CaptureRepository {
    private val lock = Any()
    private val _settings = MutableStateFlow(read())
    override val settings: Flow<CaptureSettings> = _settings.asStateFlow()

    override suspend fun save(settings: CaptureSettings): CommitResult = synchronized(lock) {
        store.captureEnabled = settings.requestedEnabled
        store.accessibilityDisclosureVersion = settings.consentVersion ?: 0
        _settings.value = read()
        CommitResult.Success
    }

    private fun read(): CaptureSettings = CaptureSettings(
        consentVersion = store.accessibilityDisclosureVersion.takeIf { it > 0 },
        requestedEnabled = store.captureEnabled
    )
}

/** 首页今日灵感本地语录仓库（0 AI 调用，收藏持久化） */
class LocalInspirationRepository(
    private val settings: SettingsStorePort
) : InspirationRepository {

    private val builtInItems: List<InspirationItem> = listOf(
        InspirationItem("insp_1", "先接住对方的情绪，再慢慢聊事情本身。", "好对话往往从被听见开始，而不是从给建议开始。"),
        InspirationItem("insp_2", "真诚的小细节，比精心排练的套话更有记忆点。", "记住她随口提过的一杯咖啡，胜过十句客套早安。"),
        InspirationItem("insp_3", "留一点松弛感，不必每句话都急着证明什么。", "节奏稳下来，关系才会自然往你这边靠。"),
        InspirationItem("insp_4", "分享今天的一件小事，本身就是很轻的靠近。", "没有压力的开场，最容易换来轻松的回应。"),
        InspirationItem("insp_5", "边界清晰的人，温柔才显得有分量。", "尊重彼此的节奏，比高频追问更容易建立安全感。")
    )

    private val _state = MutableStateFlow(readState())
    override val state: Flow<InspirationState> = _state.asStateFlow()

    override suspend fun next() {
        val currentIdx = builtInItems.indexOfFirst { it.id == _state.value.currentId }
        val nextItem = builtInItems[(currentIdx + 1) % builtInItems.size]
        settings.inspirationCurrentId = nextItem.id
        _state.value = readState()
    }

    // 只有内置语录可被选中。Why 不依赖 readState 的回退：那样坏 id 会先被写进持久化再在读取时被吞掉
    override suspend fun select(id: String) {
        require(builtInItems.any { it.id == id }) { "未知的灵感条目 id：$id" }
        settings.inspirationCurrentId = id
        _state.value = readState()
    }

    override suspend fun toggleFavorite(id: String) {
        val cur = settings.inspirationSavedIds.toMutableSet()
        if (!cur.add(id)) cur.remove(id)
        settings.inspirationSavedIds = cur
        _state.value = readState()
    }

    private fun readState(): InspirationState {
        val currentId = settings.inspirationCurrentId
            ?.takeIf { id -> builtInItems.any { it.id == id } }
            ?: builtInItems.first().id
        return InspirationState(
            currentId = currentId,
            savedIds = settings.inspirationSavedIds,
            items = builtInItems
        )
    }
}
