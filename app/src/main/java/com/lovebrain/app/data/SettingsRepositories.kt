package com.lovebrain.app.data

import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.model.CaptureSettings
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

/** 当前选中人物上下文仓库（仅存稳定 PersonId） */
class SettingsPersonContextRepository(
    private val settings: SettingsStorePort
) : PersonContextRepository {
    private val _selectedPerson = MutableStateFlow(settings.selectedPersonId?.let(::PersonId))
    override val selectedPerson: StateFlow<PersonId?> = _selectedPerson.asStateFlow()

    override suspend fun remember(id: PersonId?): CommitResult {
        settings.selectedPersonId = id?.value
        _selectedPerson.value = id
        return CommitResult.Success
    }
}

/** 供应商配置仓库（映射 SecurePrefs 工单与分条密文 API Key，UiState 绝不持有明文 Key） */
class SettingsProviderRepository(
    private val settings: SettingsStorePort,
    private val aiGateway: AiGateway
) : ProviderRepository {

    private val _configurations = MutableStateFlow(readSnapshot())
    override val configurations: Flow<ProviderSnapshot> = _configurations.asStateFlow()

    override suspend fun save(config: ProviderConfig, apiKeyUpdate: String?): CommitResult {
        if (config.name.isBlank()) return CommitResult.Failure("供应商名称不能为空")
        if (config.endpoint.isBlank()) return CommitResult.Failure("接口地址不能为空")
        val modelNames = config.models.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
        if (modelNames.isEmpty()) return CommitResult.Failure("请至少配置一个模型名称")
        val activeModel = config.models.firstOrNull { it.id == config.activeModelId }?.name?.trim()
            ?.takeIf { it in modelNames } ?: modelNames.first()
        val thinking = config.models.firstOrNull { it.name.trim() == activeModel }?.thinking == true
        val timeout = GenerationTimeoutTier.fromSecondsOrDefault(config.timeoutSeconds).seconds

        val updatedTicket = ProviderTicket(
            id = config.id.value,
            name = config.name.trim(),
            baseUrl = config.endpoint.trim(),
            model = activeModel,
            models = modelNames,
            thinkingMode = if (thinking) 1 else 0,
            generateTimeoutSec = timeout
        )
        val current = settings.getWorkerTickets().toMutableList()
        val idx = current.indexOfFirst { it.id == updatedTicket.id }
        if (idx >= 0) current[idx] = updatedTicket else current.add(updatedTicket)
        settings.setWorkerTickets(current)

        if (!apiKeyUpdate.isNullOrBlank()) {
            settings.saveWorkerApiKey(updatedTicket.id, apiKeyUpdate.trim())
        }
        if (settings.activeTicketId.isNullOrBlank()) {
            settings.activeTicketId = updatedTicket.id
        }
        _configurations.value = readSnapshot()
        return CommitResult.Success
    }

    override suspend fun activate(id: ProviderId): CommitResult {
        val tickets = settings.getWorkerTickets()
        if (tickets.none { it.id == id.value }) return CommitResult.Failure("供应商不存在")
        settings.activeTicketId = id.value
        _configurations.value = readSnapshot()
        return CommitResult.Success
    }

    override suspend fun remove(id: ProviderId): CommitResult {
        val next = settings.getWorkerTickets().filterNot { it.id == id.value }
        settings.setWorkerTickets(next)
        settings.deleteWorkerApiKey(id.value)
        if (settings.activeTicketId == id.value) {
            settings.activeTicketId = next.firstOrNull()?.id
        }
        _configurations.value = readSnapshot()
        return CommitResult.Success
    }

    override suspend fun verifyModel(providerId: ProviderId, modelId: ModelId): ConnectionTestResult {
        val ticket = settings.getWorkerTickets().firstOrNull { it.id == providerId.value }
            ?: return ConnectionTestResult(success = false, message = "供应商不存在")
        val apiKey = settings.getWorkerApiKey(ticket.id).orEmpty()
        val modelName = modelId.value.ifBlank { ticket.model }
        val result = aiGateway.testConnectionWithProbe(apiKey, modelName, ticket.baseUrl)
        if (result.success) {
            val resolvedUrl = result.resolvedUrl ?: ticket.baseUrl
            if (resolvedUrl != ticket.baseUrl) {
                val updated = settings.getWorkerTickets().map {
                    if (it.id == ticket.id) it.copy(baseUrl = resolvedUrl) else it
                }
                settings.setWorkerTickets(updated)
            }
            settings.connectionVerified = true
            settings.connectionVerifiedIdentity = "${ticket.id}|$modelName"
            _configurations.value = readSnapshot()
        }
        return result
    }

    private fun readSnapshot(): ProviderSnapshot {
        val tickets = settings.getWorkerTickets()
        val verifiedIdentity = if (settings.connectionVerified) settings.connectionVerifiedIdentity else ""
        val configs = tickets.map { t ->
            val hasKey = !settings.getWorkerApiKey(t.id).isNullOrBlank()
            val modelList = (if (t.models.isNotEmpty()) t.models else listOfNotNull(t.model.takeIf { it.isNotBlank() }))
            val models = modelList.map { mName ->
                ModelConfig(
                    id = ModelId(mName),
                    name = mName,
                    thinking = (t.thinkingMode ?: settings.thinkingMode) == 1,
                    verified = verifiedIdentity == "${t.id}|$mName"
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
        return ProviderSnapshot(providers = configs, activeId = activeId)
    }
}

/** 无障碍消息捕获配置仓库 */
class SettingsCaptureRepository(
    private val store: SettingsStorePort
) : CaptureRepository {
    private val _settings = MutableStateFlow(read())
    override val settings: Flow<CaptureSettings> = _settings.asStateFlow()

    override suspend fun save(settings: CaptureSettings): CommitResult {
        store.captureEnabled = settings.requestedEnabled
        store.accessibilityDisclosureVersion = settings.consentVersion ?: 0
        store.captureAllowedPackages = settings.allowedPackageNames
        _settings.value = read()
        return CommitResult.Success
    }

    private fun read(): CaptureSettings = CaptureSettings(
        consentVersion = store.accessibilityDisclosureVersion.takeIf { it > 0 },
        requestedEnabled = store.captureEnabled,
        allowedPackageNames = store.captureAllowedPackages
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
