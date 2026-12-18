package com.lovebrain.app.feature.home

import com.lovebrain.app.AppConfig
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.ConnectionVerification
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.InspirationTab
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ProviderTab
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.WeekTab
import com.lovebrain.app.model.WeeklySummary

data class CaptureUiState(
    val settings: CaptureSettings = CaptureSettings(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val diagnostics: CaptureRuntimeDiagnostics = CaptureRuntimeDiagnostics(),
    val supportsScreenshotCapture: Boolean = true
) {
    /**
     * 披露同意与服务侧拦截同一把尺。Why 不能只判「非空」：披露版本升级后老用户底层已被全量拦截，
     * 开关却继续显示已开启，等于虚报生效。
     */
    val consentAgreed: Boolean
        get() = (settings.consentVersion ?: 0) >= AppConfig.CAPTURE_DISCLOSURE_VERSION

    val effectiveEnabled: Boolean
        get() = settings.requestedEnabled &&
            consentAgreed &&
            permissions.accessibilityGranted &&
            supportsScreenshotCapture
}

/** 首页截屏采集原地轻量确认弹层模式。 */
enum class CaptureConfirmSheetMode {
    ENABLE,
    DISABLE
}

/** 首页原地底部轻量弹层（悬浮窗权限引导 / 截屏采集启停确认）。 */
sealed interface HomeSheetMode {
    data object None : HomeSheetMode
    data object OverlayPermission : HomeSheetMode
    data class CaptureConfirm(val mode: CaptureConfirmSheetMode) : HomeSheetMode
}

sealed interface ProviderEditorState {
    data object Closed : ProviderEditorState
    data class Editing(
        val originalId: ProviderId?,
        val draft: ProviderConfig,
        val apiKeyDraft: String = "",
        val error: String? = null,
        /** 保存进行中：dispatch 的同步门闩 + 表单输入的禁用依据，防止连点与「保存中继续改字被旧草稿覆盖」。 */
        val saving: Boolean = false
    ) : ProviderEditorState
}

/** 首页及 6 个二级详情页状态（修正 themeId 为强类型 ThemeId，默认 GREEN） */
data class HomeUiState(
    val page: HomePage = HomePage.OVERVIEW,
    val assistant: AssistantState = AssistantState.Idle,
    val personId: PersonId? = null,
    val knowledge: KnowledgeSnapshot = KnowledgeSnapshot(),
    val providers: ProviderSnapshot = ProviderSnapshot(),
    val providerEditor: ProviderEditorState = ProviderEditorState.Closed,
    val providerTab: ProviderTab = ProviderTab.CURRENT,
    /** 正在测连接的模型：表单上有几个模型就能同时测几个，各自独立。 */
    val verifyingModelIds: Set<ModelId> = emptySet(),
    /** 最近一发探测的状态；进行中与否以 [verifyingModelIds] 为准。 */
    val verificationStatus: ConnectionVerification = ConnectionVerification.UNTESTED,
    val capture: CaptureUiState = CaptureUiState(),
    val inspiration: InspirationState = InspirationState(),
    val inspirationTab: InspirationTab = InspirationTab.TODAY,
    val weekTab: WeekTab = WeekTab.SUMMARY,
    val weekly: WeeklySummary = WeeklySummary(),
    val usageFilter: UsageFilter = UsageFilter.ALL,
    val usage: UsageSummary = UsageSummary(),
    val usageEntries: List<UsageEntry> = emptyList(),
    val themeId: ThemeId = ThemeId.DEFAULT,
    val activeSheet: HomeSheetMode = HomeSheetMode.None
) {
    /** 与知识库、我的页同一口径的模态锁：首页的模态只包含原地底部轻量弹层。 */
    val hasOpenModal: Boolean get() = activeSheet != HomeSheetMode.None
}

sealed interface HomeIntent {
    data class Open(val page: HomePage) : HomeIntent
    data object Back : HomeIntent
    data object ToggleAssistant : HomeIntent
    data object RefreshPermissions : HomeIntent
    data object DismissSheet : HomeIntent
    data object OpenOverlaySettings : HomeIntent
    data object RequestAccessibilityPermission : HomeIntent
    data class EditProvider(val id: ProviderId?) : HomeIntent
    data class UpdateProviderDraft(val draft: ProviderConfig, val apiKeyDraft: String? = null) : HomeIntent
    data object SaveProvider : HomeIntent
    data object CancelProviderEdit : HomeIntent
    data class ActivateProvider(val id: ProviderId) : HomeIntent
    data class DeleteProvider(val id: ProviderId) : HomeIntent
    /** 编辑表单内的「连接测试」：测当前草稿，测通后把收敛出的完整端点回写进这份草稿。 */
    data class VerifyDraftModel(val modelId: ModelId) : HomeIntent
    /** 供应商列表卡上的「测试连接」：测已落盘的那份配置，不碰任何草稿。 */
    data class VerifyProviderModel(val providerId: ProviderId, val modelId: ModelId) : HomeIntent
    /** 点击首页右侧「截屏采集」卡片：弹出原地轻量确认弹层（未开启→开启确认；已开启→关闭确认）。 */
    data object OpenCaptureConfirm : HomeIntent
    /** 确认截屏采集弹层主动作（开启态下同步落盘同意与开启并按需跳无障碍设置；关闭态下落盘并停用服务）。 */
    data object ConfirmCaptureAction : HomeIntent
    data class AcceptCaptureConsent(val version: Int) : HomeIntent
    data class SelectPerson(val id: PersonId) : HomeIntent
    /** 切换人物页空态里的「去知识库添加」：没有可选人物，直接把用户送到知识库列表。 */
    data object NavigateToKnowledgeList : HomeIntent
    data class SelectTheme(val themeId: ThemeId) : HomeIntent
    data object NextInspiration : HomeIntent
    /** 收藏夹点选某条：设为当前条目并回到今日页。 */
    data class SelectInspiration(val id: String) : HomeIntent
    data class ToggleInspirationFavorite(val id: String? = null) : HomeIntent
    data class SelectProviderTab(val tab: ProviderTab) : HomeIntent
    data class SelectInspirationTab(val tab: InspirationTab) : HomeIntent
    data class SelectWeekTab(val tab: WeekTab) : HomeIntent
    data class FilterUsage(val filter: UsageFilter) : HomeIntent
}

sealed interface HomeEffect {
    data object RequestOverlayPermission : HomeEffect
    data object RequestAccessibilityPermission : HomeEffect
    data class NavigateToKnowledge(val personId: PersonId) : HomeEffect
    data object NavigateToKnowledgeList : HomeEffect
    data class ShowMessage(val message: String) : HomeEffect
}
