package com.lovebrain.app.feature.profile

import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.model.UserProfile

/** 「我的」页底部深层「开发者诊断」只读快照（绝不包含截屏正文或敏感内容）。 */
data class ProfileDiagnosticsSnapshot(
    val diagnostics: CaptureRuntimeDiagnostics = CaptureRuntimeDiagnostics(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val supportsScreenshotCapture: Boolean = true,
    val sdkInt: Int = 0
)

/** 「我的」页面全部弹窗抽屉模式 */
sealed interface ProfileSheetMode {
    data object Closed : ProfileSheetMode
    data class BaseEditor(
        val draft: ProfileDraft,
        val touched: Boolean = false,
        val tags: Map<String, List<String>> = emptyMap(),
        val customTags: Map<String, List<String>> = emptyMap()
    ) : ProfileSheetMode
    data object MbtiPicker : ProfileSheetMode
    data object ZodiacPicker : ProfileSheetMode
    data class CategoryEditor(
        val category: ProfileCategory,
        val choices: Map<String, List<String>> = emptyMap(),
        val customOptions: Map<String, List<String>> = emptyMap(),
        val touched: Boolean = false
    ) : ProfileSheetMode

    /** 关闭它会不会丢掉用户还没保存的修改。只有编辑器会，选择器（选了即落库）不会。 */
    val hasUnsavedEdits: Boolean
        get() = when (this) {
            is BaseEditor -> touched
            is CategoryEditor -> touched
            else -> false
        }
}

data class ProfileUiState(
    val profile: UserProfile = UserProfile(),
    val sheet: ProfileSheetMode = ProfileSheetMode.Closed,
    val coverExpanded: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val ageInvalid: Boolean = false,
    /** 有未保存修改却要关抽屉：先叠一层「放弃修改？」确认，用户点了放弃才真关。 */
    val confirmDiscard: Boolean = false,
    /** 底部开发者诊断折叠区只读快照（默认收起，不影响主体视觉）。 */
    val diagnostics: ProfileDiagnosticsSnapshot = ProfileDiagnosticsSnapshot()
) {
    val hasOpenModal: Boolean get() = sheet != ProfileSheetMode.Closed
}

sealed interface ProfileIntent {
    data object OpenBaseEditor : ProfileIntent
    data object OpenMbtiPicker : ProfileIntent
    data object OpenZodiacPicker : ProfileIntent
    data class OpenCategoryEditor(val category: ProfileCategory) : ProfileIntent
    /** 关闭抽屉。抽屉里有未保存修改时不直接关，改为请求确认（[DiscardEdits] / [KeepEditing]）。 */
    data object CloseSheet : ProfileIntent
    /** 确认放弃未保存的修改并关闭抽屉。 */
    data object DiscardEdits : ProfileIntent
    /** 取消放弃，留在抽屉里继续编辑。 */
    data object KeepEditing : ProfileIntent
    data class UpdateBaseDraft(val draft: ProfileDraft) : ProfileIntent
    data object SaveBaseDraft : ProfileIntent
    data object SaveCategoryDraft : ProfileIntent
    data class SelectMbti(val mbti: String?) : ProfileIntent
    data class SelectZodiac(val zodiac: String?) : ProfileIntent
    data class ToggleChoice(val category: ProfileCategory, val groupKey: String, val option: String) : ProfileIntent
    data class AddCustomOption(val category: ProfileCategory, val groupKey: String, val option: String) : ProfileIntent
    data class SetCoverExpanded(val expanded: Boolean) : ProfileIntent
    /** 刷新「我的」页底部开发者诊断只读快照。 */
    data object RefreshDiagnostics : ProfileIntent
}

sealed interface ProfileEffect {
    data class ShowMessage(val message: String) : ProfileEffect
}
