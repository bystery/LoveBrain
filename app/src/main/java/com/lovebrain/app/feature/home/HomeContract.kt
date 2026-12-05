package com.lovebrain.app.feature.home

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
import com.lovebrain.app.model.CaptureTab
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.WeekTab
import com.lovebrain.app.model.WeeklySummary

data class CaptureUiState(
    val settings: CaptureSettings = CaptureSettings(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val diagnostics: CaptureRuntimeDiagnostics = CaptureRuntimeDiagnostics()
) {
    val effectiveEnabled: Boolean
        get() = settings.requestedEnabled &&
            settings.consentVersion != null &&
            permissions.accessibilityGranted &&
            settings.allowedPackageNames.isNotEmpty()
}

sealed interface ProviderEditorState {
    data object Closed : ProviderEditorState
    data class Editing(
        val originalId: ProviderId?,
        val draft: ProviderConfig,
        val apiKeyDraft: String = "",
        val error: String? = null
    ) : ProviderEditorState
}

/** 首页及 7 个二级详情页状态（修正 themeId 为强类型 ThemeId，默认 GREEN） */
data class HomeUiState(
    val page: HomePage = HomePage.OVERVIEW,
    val assistant: AssistantState = AssistantState.Idle,
    val personId: PersonId? = null,
    val knowledge: KnowledgeSnapshot = KnowledgeSnapshot(),
    val providers: ProviderSnapshot = ProviderSnapshot(),
    val providerEditor: ProviderEditorState = ProviderEditorState.Closed,
    val providerTab: ProviderTab = ProviderTab.CURRENT,
    val verifyingModelId: ModelId? = null,
    val verificationStatus: ConnectionVerification = ConnectionVerification.UNTESTED,
    val capture: CaptureUiState = CaptureUiState(),
    val captureTab: CaptureTab = CaptureTab.SCOPE,
    val captureSearch: String = "",
    val inspiration: InspirationState = InspirationState(),
    val inspirationTab: InspirationTab = InspirationTab.TODAY,
    val weekTab: WeekTab = WeekTab.SUMMARY,
    val weekly: WeeklySummary = WeeklySummary(),
    val usageFilter: UsageFilter = UsageFilter.ALL,
    val usage: UsageSummary = UsageSummary(),
    val usageEntries: List<UsageEntry> = emptyList(),
    val themeId: ThemeId = ThemeId.DEFAULT,
    val showOverlayPermissionSheet: Boolean = false
)

sealed interface HomeIntent {
    data class Open(val page: HomePage) : HomeIntent
    data object Back : HomeIntent
    data object ToggleAssistant : HomeIntent
    data object RefreshPermissions : HomeIntent
    data object DismissPermissionSheet : HomeIntent
    data object RequestAccessibilityPermission : HomeIntent
    data class EditProvider(val id: ProviderId?) : HomeIntent
    data class UpdateProviderDraft(val draft: ProviderConfig, val apiKeyDraft: String? = null) : HomeIntent
    data object SaveProvider : HomeIntent
    data object CancelProviderEdit : HomeIntent
    data class ActivateProvider(val id: ProviderId) : HomeIntent
    data class DeleteProvider(val id: ProviderId) : HomeIntent
    data class VerifyModel(val providerId: ProviderId, val modelId: ModelId) : HomeIntent
    data object ToggleCapture : HomeIntent
    data class AcceptCaptureConsent(val version: Int) : HomeIntent
    data class SetCaptureScope(val packageName: String, val allowed: Boolean) : HomeIntent
    data class UpdateCaptureSearch(val query: String) : HomeIntent
    data class SelectPerson(val id: PersonId) : HomeIntent
    data class SelectTheme(val themeId: ThemeId) : HomeIntent
    data object NextInspiration : HomeIntent
    data class ToggleInspirationFavorite(val id: String? = null) : HomeIntent
    data class SelectProviderTab(val tab: ProviderTab) : HomeIntent
    data class SelectCaptureTab(val tab: CaptureTab) : HomeIntent
    data class SelectInspirationTab(val tab: InspirationTab) : HomeIntent
    data class SelectWeekTab(val tab: WeekTab) : HomeIntent
    data class FilterUsage(val filter: UsageFilter) : HomeIntent
}

sealed interface HomeEffect {
    data object RequestOverlayPermission : HomeEffect
    data object RequestAccessibilityPermission : HomeEffect
    data class NavigateToKnowledge(val personId: PersonId) : HomeEffect
    data class ShowMessage(val message: String) : HomeEffect
}
