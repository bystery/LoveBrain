package com.lovebrain.app.model

import kotlinx.serialization.Serializable

enum class ConnectionVerification { UNTESTED, CHECKING, VERIFIED, FAILED }

data class ConnectionTestResult(
    val success: Boolean,
    val resolvedUrl: String? = null,
    val message: String? = null,
    val latencyMillis: Long? = null
)

@Serializable
data class ModelConfig(
    val id: ModelId,
    val name: String,
    val verified: Boolean = false
)

@Serializable
data class ProviderConfig(
    val id: ProviderId,
    val name: String,
    val endpoint: String,
    val credentialRef: CredentialRef?,
    val models: List<ModelConfig>,
    val activeModelId: ModelId,
    val timeoutSeconds: Int = 120
)

data class ProviderSnapshot(
    val providers: List<ProviderConfig> = emptyList(),
    val activeId: ProviderId? = null,
    /**
     * 本机加密存储不可用：API Key 只活在当前进程内存里，进程被回收后就要重填。
     * Why 进快照：工单、主题等非 Key 偏好仍会落盘，只有 Key 不落——不提示的话，
     * 用户看到的是「明明填过 Key，重启后卡片显示未配置完整」。
     */
    val storageDegraded: Boolean = false
)

data class CaptureSettings(
    val consentVersion: Int? = null,
    val requestedEnabled: Boolean = false,
    val allowedPackageNames: Set<String> = emptySet()
)

data class PermissionSnapshot(
    val overlayGranted: Boolean = false,
    val accessibilityGranted: Boolean = false
)

data class CaptureRuntimeDiagnostics(
    val isServiceRunning: Boolean = false,
    val lastRejectReason: String? = null,
    val lastRejectUptimeMs: Long = 0L,
    val serviceDownDropCount: Int = 0,
    val declaredPackageNameCount: Int = -1
)

enum class AssistantBlocker {
    OVERLAY_PERMISSION,
    PROVIDER_CONFIGURATION,
    SERVICE_FAILURE
}

/** 悬浮窗宿主窗口状态（domain 层中性枚举，解耦 ui/viewmodel 与 service） */
enum class AssistantWindowState {
    STOPPED,
    VISIBLE_BUBBLE,
    VISIBLE_PANEL,
    TEMP_HIDDEN
}

sealed interface AssistantState {
    data object Idle : AssistantState
    data object Checking : AssistantState
    data object Running : AssistantState
    data class Blocked(val reason: AssistantBlocker) : AssistantState
}

enum class HomePage {
    OVERVIEW,
    PROVIDERS,
    CAPTURE,
    INSPIRATION,
    WEEK,
    USAGE,
    THEME,
    RECENT_PEOPLE
}

enum class ProviderTab { CURRENT, ALL }
enum class CaptureTab { SCOPE, PERMISSIONS }
enum class InspirationTab { TODAY, SAVED }
enum class WeekTab { SUMMARY, MEMORIES }

/** 用量类别：03_guide 与后台知识更新归入 MEMORY */
@Serializable
enum class UsageKind { REPLY, SHARE, MEMORY, SUPPLEMENT }

@Serializable
enum class UsageSource { SIMULATION, MODEL_RESPONSE, LOCAL_EDIT }

enum class UsageFilter { ALL, REPLY, MEMORY }

/**
 * 费用按百万分之一最小货币单位（amountMicros）存储，null 表示未计费/未知（绝不强转 0）。
 * 人物删除后保留匿名化账本，personId 置为 null 且 personDisplayLabel 标「已删除人物」。
 */
data class UsageEntry(
    val id: String,
    val personId: PersonId?,
    val personDisplayLabel: String = "",
    val providerId: ProviderId?,
    val providerName: String? = null,
    val modelName: String?,
    val kind: UsageKind,
    val source: UsageSource,
    val epochMillis: Long,
    val amountMicros: Long?,
    val currency: String?,
    val firstTokenMillis: Long?
)

data class UsageSummary(
    val replyCount: Int = 0,
    val memoryCount: Int = 0,
    val shareCount: Int = 0,
    val supplementCount: Int = 0,
    val measuredAmountMicros: Long? = null,
    val currency: String? = null,
    val unpricedCount: Int = 0
) {
    /**
     * 已计费金额换算成元；未计费/未知返回 null，由展示侧画占位符。
     * Why 不在 null 时返回 0：null 是「不知道」，画成 ¥0.00 等于向用户谎报「没花钱」。
     */
    val measuredAmountYuan: Double?
        get() = measuredAmountMicros?.div(MICROS_PER_YUAN)

    private companion object {
        const val MICROS_PER_YUAN = 1_000_000.0
    }
}

data class WeeklyDayPoint(
    val dayKey: String,
    val label: String,
    val replyCount: Int,
    val updateCount: Int
)

data class WeeklySummary(
    val replyCount: Int = 0,
    val profileUpdateCount: Int = 0,
    val shareCount: Int = 0,
    val supplementCount: Int = 0,
    val dailyPoints: List<WeeklyDayPoint> = emptyList(),
    val recentActivities: List<ActivityRecord> = emptyList()
)

data class InspirationItem(
    val id: String,
    val quote: String,
    val note: String
)

data class InspirationState(
    val currentId: String? = null,
    val savedIds: Set<String> = emptySet(),
    val items: List<InspirationItem> = emptyList()
)
