package com.lovebrain.app.feature.profile

import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.model.UserProfile

/** 「我的」页面全部弹窗抽屉模式（对齐 Phase 7.8 src/profile/02-domain-model.js） */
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
        val customOptions: Map<String, List<String>> = emptyMap()
    ) : ProfileSheetMode
}

data class ProfileUiState(
    val profile: UserProfile = UserProfile(),
    val sheet: ProfileSheetMode = ProfileSheetMode.Closed,
    val coverExpanded: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null
) {
    val hasOpenModal: Boolean get() = sheet != ProfileSheetMode.Closed
}

sealed interface ProfileIntent {
    data object OpenBaseEditor : ProfileIntent
    data object OpenMbtiPicker : ProfileIntent
    data object OpenZodiacPicker : ProfileIntent
    data class OpenCategoryEditor(val category: ProfileCategory) : ProfileIntent
    data object CloseSheet : ProfileIntent
    data class UpdateBaseDraft(val draft: ProfileDraft) : ProfileIntent
    data object SaveBaseDraft : ProfileIntent
    data object SaveCategoryDraft : ProfileIntent
    data class SelectMbti(val mbti: String?) : ProfileIntent
    data class SelectZodiac(val zodiac: String?) : ProfileIntent
    data class ToggleChoice(val category: ProfileCategory, val groupKey: String, val option: String) : ProfileIntent
    data class AddCustomOption(val category: ProfileCategory, val groupKey: String, val option: String) : ProfileIntent
    data class SetCoverExpanded(val expanded: Boolean) : ProfileIntent
}

sealed interface ProfileEffect {
    data class ShowMessage(val message: String) : ProfileEffect
}
