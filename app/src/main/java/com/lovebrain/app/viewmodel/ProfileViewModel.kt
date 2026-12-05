package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.feature.profile.ProfileEffect
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.feature.profile.ProfileUiState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ProfileDraft
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 「我的」个人资料 ViewModel（纯本地存储，0 AI 调用，作为 Prompt `<self_profile>` 输入源）。
 */
class ProfileViewModel(
    private val repository: ProfileRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<ProfileEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<ProfileEffect> = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.observeProfile().collect { profile ->
                _uiState.update { it.copy(profile = profile) }
            }
        }
    }

    fun dispatch(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.OpenBaseEditor -> {
                val p = _uiState.value.profile
                val draft = ProfileDraft(
                    name = p.name,
                    ageText = p.ageText,
                    city = p.city,
                    job = p.job,
                    mbti = p.mbti,
                    zodiac = p.zodiac,
                    intro = p.intro,
                    photoPath = p.photoPath,
                    avatarIndex = p.avatarIndex
                )
                _uiState.update { it.copy(sheet = ProfileSheetMode.BaseEditor(draft), error = null) }
            }
            ProfileIntent.OpenMbtiPicker -> _uiState.update { it.copy(sheet = ProfileSheetMode.MbtiPicker) }
            ProfileIntent.OpenZodiacPicker -> _uiState.update { it.copy(sheet = ProfileSheetMode.ZodiacPicker) }
            is ProfileIntent.OpenCategoryEditor -> _uiState.update {
                it.copy(sheet = ProfileSheetMode.CategoryEditor(intent.category))
            }
            ProfileIntent.CloseSheet -> _uiState.update { it.copy(sheet = ProfileSheetMode.Closed, error = null) }
            is ProfileIntent.UpdateBaseDraft -> _uiState.update { state ->
                val ed = state.sheet as? ProfileSheetMode.BaseEditor ?: return@update state
                state.copy(sheet = ed.copy(draft = intent.draft, touched = true), error = null)
            }
            ProfileIntent.SaveBaseDraft -> saveBaseDraft()
            is ProfileIntent.SelectMbti -> saveUpdatedProfile { it.copy(mbti = intent.mbti) }
            is ProfileIntent.SelectZodiac -> saveUpdatedProfile { it.copy(zodiac = intent.zodiac) }
            is ProfileIntent.ToggleChoice -> toggleChoice(intent.category.wireKey, intent.groupKey, intent.option)
            is ProfileIntent.AddCustomOption -> addCustomOption(intent.category.wireKey, intent.groupKey, intent.option)
            is ProfileIntent.SetCoverExpanded -> _uiState.update { it.copy(coverExpanded = intent.expanded) }
        }
    }

    private fun saveBaseDraft() {
        val editor = _uiState.value.sheet as? ProfileSheetMode.BaseEditor ?: return
        val d = editor.draft
        val cleanAge = d.ageText.trim()
        if (cleanAge.isNotEmpty() && cleanAge.toIntOrNull()?.let { it in 1..120 } != true) {
            _uiState.update { it.copy(error = "请输入 1–120 之间的年龄，或留空。") }
            return
        }
        val next = _uiState.value.profile.copy(
            name = d.name.trim(),
            ageText = cleanAge,
            city = d.city.trim(),
            job = d.job.trim(),
            mbti = d.mbti,
            zodiac = d.zodiac,
            intro = d.intro.trim(),
            photoPath = d.photoPath,
            avatarIndex = d.avatarIndex
        )
        _uiState.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            when (val res = repository.saveProfile(next)) {
                CommitResult.Success -> _uiState.update {
                    it.copy(saving = false, sheet = ProfileSheetMode.Closed)
                }
                is CommitResult.Failure -> _uiState.update {
                    it.copy(saving = false, error = res.message)
                }
            }
        }
    }

    private fun saveUpdatedProfile(transform: (com.lovebrain.app.model.UserProfile) -> com.lovebrain.app.model.UserProfile) {
        val next = transform(_uiState.value.profile)
        viewModelScope.launch {
            when (val res = repository.saveProfile(next)) {
                CommitResult.Success -> _uiState.update { it.copy(sheet = ProfileSheetMode.Closed) }
                is CommitResult.Failure -> _effects.tryEmit(ProfileEffect.ShowMessage(res.message))
            }
        }
    }

    private fun toggleChoice(categoryKey: String, groupKey: String, option: String) {
        val cur = _uiState.value.profile
        val catMap = cur.choices[categoryKey].orEmpty().toMutableMap()
        val list = catMap[groupKey].orEmpty().toMutableList()
        if (option in list) list.remove(option) else list.add(option)
        catMap[groupKey] = list
        val nextChoices = cur.choices.toMutableMap().apply { put(categoryKey, catMap) }
        viewModelScope.launch {
            val res = repository.saveProfile(cur.copy(choices = nextChoices))
            if (res is CommitResult.Failure) _effects.tryEmit(ProfileEffect.ShowMessage(res.message))
        }
    }

    private fun addCustomOption(categoryKey: String, groupKey: String, rawOption: String) {
        val clean = rawOption.trim()
        if (clean.isEmpty()) return
        val cur = _uiState.value.profile
        val customKey = "$categoryKey:$groupKey"
        val nextCustomList = (cur.customOptions[customKey].orEmpty() + clean).distinct()
        val nextCustom = cur.customOptions.toMutableMap().apply { put(customKey, nextCustomList) }

        val catMap = cur.choices[categoryKey].orEmpty().toMutableMap()
        val selected = (catMap[groupKey].orEmpty() + clean).distinct()
        catMap[groupKey] = selected
        val nextChoices = cur.choices.toMutableMap().apply { put(categoryKey, catMap) }

        viewModelScope.launch {
            val res = repository.saveProfile(cur.copy(customOptions = nextCustom, choices = nextChoices))
            if (res is CommitResult.Failure) _effects.tryEmit(ProfileEffect.ShowMessage(res.message))
        }
    }
}
