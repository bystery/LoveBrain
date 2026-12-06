package com.lovebrain.app.domain.port

import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.model.WeeklySummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** 全局主题单一权威源（先持久化再发布；悬浮窗只读跟随） */
interface ThemeRepository {
    val selectedTheme: StateFlow<ThemeId>
    suspend fun select(theme: ThemeId): CommitResult
}

/** 当前选中人物上下文（仅存稳定 ID，不等同特别关注） */
interface PersonContextRepository {
    val selectedPerson: StateFlow<PersonId?>
    suspend fun remember(id: PersonId?): CommitResult
}

/** 「我的」个人资料仓库 */
interface ProfileRepository {
    fun observeProfile(): Flow<UserProfile>
    suspend fun getProfile(): UserProfile
    suspend fun saveProfile(profile: UserProfile): CommitResult
}

/** 模型供应商配置仓库（凭据由安全存储托管，UiState 仅持 CredentialRef） */
interface ProviderRepository {
    val configurations: Flow<ProviderSnapshot>
    suspend fun save(config: ProviderConfig, apiKeyUpdate: String? = null): CommitResult
    suspend fun activate(id: ProviderId): CommitResult
    suspend fun remove(id: ProviderId): CommitResult
    suspend fun verifyModel(providerId: ProviderId, modelId: ModelId): ConnectionTestResult
}

/** 无障碍捕获配置仓库 */
interface CaptureRepository {
    val settings: Flow<CaptureSettings>
    suspend fun save(settings: CaptureSettings): CommitResult
}

/** 首页今日灵感仓库（纯本地静态语录 + 持久化收藏） */
interface InspirationRepository {
    val state: Flow<InspirationState>
    suspend fun next()
    /** 把指定条目设为当前条目（收藏夹点选某条后回今日页查看）。 */
    suspend fun select(id: String)
    suspend fun toggleFavorite(id: String)
}

/** 用量与费用账本只读聚合 + 写入端口（与生成结果共用同一 Room 库） */
interface UsageRepository {
    val usage: Flow<UsageSummary>
    fun entries(filter: UsageFilter): Flow<List<UsageEntry>>
    fun weeklySummary(): Flow<WeeklySummary>
    suspend fun record(entry: UsageEntry): CommitResult
}

/** 悬浮窗服务控制与状态观察端口（彻底消灭 ui/viewmodel <-> service 双向耦合） */
interface AssistantServicePort {
    val windowState: StateFlow<AssistantWindowState>
    val permissions: StateFlow<PermissionSnapshot>
    fun refreshPermissions()
    fun start(): Boolean
    fun stop()
    fun tempHide()
    fun restore()
    fun refreshOverlayDisplaySettings()
}

/** 无障碍捕获运行时诊断与控制端口 */
interface CaptureRuntimePort {
    fun diagnostics(): CaptureRuntimeDiagnostics
    fun discardPendingCapture()
}

/** 无障碍捕获消息总线事件（纯 domain/model 语义） */
data class CapturedBusEvent(
    val text: String,
    val uptimeMillis: Long
)

data class PanelRequestEvent(val mode: Int)

/** 进程内捕获与面板打开事件总线端口 */
interface CaptureMessageBusPort : PanelRequestPort {
    val capturedMessages: SharedFlow<CapturedBusEvent>
    val panelRequest: StateFlow<PanelRequestEvent?>
    fun emitCapturedMessage(text: String, uptimeMillis: Long): Boolean
    fun consumePanelRequest(): PanelRequestEvent?
}
