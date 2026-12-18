package com.lovebrain.app.domain.port

import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.InspirationState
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
import kotlinx.coroutines.flow.StateFlow

/** 全局主题单一权威源（先持久化再发布；悬浮窗只读跟随） */
interface ThemeRepository {
    val selectedTheme: StateFlow<ThemeId>
    suspend fun select(theme: ThemeId): CommitResult
}

/** 聊天风格单一权威源（仅切换 01_reply Prompt；先持久化再发布，与主题同一模式） */
interface ChatStyleRepository {
    val chatStyle: StateFlow<ChatStyle>
    suspend fun select(style: ChatStyle): CommitResult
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

/**
 * 模型供应商配置仓库（凭据由安全存储托管，UiState 仅持 CredentialRef）。
 * [save] 与 [verify] 都以「用户此刻看到的那份草稿」为准：地址在这里收敛成完整的
 * chat/completions 端点，模型标识一律用真实模型名，不用仓库内部的模型 id。
 */
interface ProviderRepository {
    val configurations: Flow<ProviderSnapshot>
    suspend fun save(config: ProviderConfig, apiKeyUpdate: String? = null): CommitResult
    suspend fun activate(id: ProviderId): CommitResult
    suspend fun remove(id: ProviderId): CommitResult

    /**
     * 用表单草稿探测连接——不读已落盘的工单，新建未保存、或改了地址/Key/模型名还没保存时测的就是草稿本身。
     *
     * @param endpoint 草稿里的接口地址，收敛规则与 [save] 同一条
     * @param apiKey 草稿里本次输入的 Key；空白表示「保持不变」，回读这家供应商已存的 Key
     * @param modelName 真实模型名（发给服务端的就是它），不是仓库内部的模型 id
     * @return 成功时 [ConnectionTestResult.resolvedUrl] 恒为收敛后的完整端点，调用方回写进草稿
     */
    suspend fun verify(endpoint: String, apiKey: String, modelName: String, providerId: ProviderId): ConnectionTestResult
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

/** 悬浮窗服务控制与状态观察端口（彻底消灭 ui/viewmodel <-> service 双向耦合；启动悬浮窗仅依赖悬浮窗权限，不依赖无障碍服务） */
interface AssistantServicePort {
    val windowState: StateFlow<AssistantWindowState>
    val permissions: StateFlow<PermissionSnapshot>
    fun refreshPermissions()
    fun start(): Boolean
    fun stop()
    fun tempHide()
    fun restore()
    fun refreshOverlayDisplaySettings()
    /** 若旧版无障碍采集服务仍在运行则尝试关闭；未运行时返回 false。 */
    fun disableCaptureServiceIfRunning(): Boolean = false
}

/** 无障碍捕获运行时诊断与控制端口 */
interface CaptureRuntimePort {
    fun diagnostics(): CaptureRuntimeDiagnostics
    fun supportsScreenshotCapture(): Boolean = true
    fun sdkInt(): Int = 34
}

/** 按需截屏采集结果（纯 Kotlin，零 Android 依赖） */
sealed interface ScreenshotCaptureResult {
    data class Success(val mediaKey: String) : ScreenshotCaptureResult
    data class Failure(
        val reason: String,
        val userMessage: String,
        val cooldownRemainingMs: Long = 0L
    ) : ScreenshotCaptureResult
}

/** 按需截屏采集端口 */
interface ScreenshotCapturePort {
    suspend fun captureScreen(): ScreenshotCaptureResult
}
