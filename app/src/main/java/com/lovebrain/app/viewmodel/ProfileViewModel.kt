package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileDiagnosticsSnapshot
import com.lovebrain.app.feature.profile.ProfileEffect
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.feature.profile.ProfileUiState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ProfileViewModel(
    private val repository: ProfileRepository,
    private val captureRuntime: CaptureRuntimePort? = null,
    private val assistantService: AssistantServicePort? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<ProfileEffect>(extraBufferCapacity = 8)
    val effects = _effects.asSharedFlow()

    private val writes = Mutex()

    init {
        viewModelScope.launch {
            repository.observeProfile().collect { profile ->
                _uiState.update { it.withProfile(profile) }
            }
        }
        if (captureRuntime != null) {
            viewModelScope.launch {
                if (assistantService != null) {
                    assistantService.permissions.collect {
                        syncDiagnosticsSnapshot()
                    }
                } else {
                    syncDiagnosticsSnapshot()
                }
            }
        }
    }

    fun dispatch(intent: ProfileIntent) {
        if (intent == ProfileIntent.RefreshDiagnostics) {
            refreshDiagnosticsNow()
            return
        }
        if (_uiState.value.saving) return
        when (intent) {
            ProfileIntent.RefreshDiagnostics -> Unit
            ProfileIntent.OpenBaseEditor -> openBaseEditor()
            ProfileIntent.OpenMbtiPicker -> openSheet(ProfileSheetMode.MbtiPicker)
            ProfileIntent.OpenZodiacPicker -> openSheet(ProfileSheetMode.ZodiacPicker)
            is ProfileIntent.OpenCategoryEditor -> openCategory(intent.category)
            ProfileIntent.CloseSheet -> requestClose()
            ProfileIntent.DiscardEdits -> {
                // 用户明确放弃：未保存的草稿随抽屉一起丢，确认层一并收起
                _uiState.update { it.copy(sheet = ProfileSheetMode.Closed, confirmDiscard = false, error = null, ageInvalid = false) }
            }
            ProfileIntent.KeepEditing -> _uiState.update { it.copy(confirmDiscard = false) }
            is ProfileIntent.UpdateBaseDraft -> updateEditor { it.copy(draft = intent.draft) }
            ProfileIntent.SaveBaseDraft -> saveBaseDraft()
            ProfileIntent.SaveCategoryDraft -> saveCategoryDraft()
            is ProfileIntent.SelectMbti -> saveSheet { it.copy(mbti = intent.mbti) }
            is ProfileIntent.SelectZodiac -> saveSheet { it.copy(zodiac = intent.zodiac) }
            is ProfileIntent.ToggleChoice -> updateChoice(intent.category, intent.groupKey, intent.option, custom = false)
            is ProfileIntent.AddCustomOption -> updateChoice(intent.category, intent.groupKey, intent.option, custom = true)
            // 封面对预设头像与自定义照片一视同仁：立绘与照片都铺得满整幅封面，没有「只有照片才配展开」的道理
            is ProfileIntent.SetCoverExpanded -> _uiState.update {
                it.copy(coverExpanded = intent.expanded)
            }
        }
    }

    private fun refreshDiagnosticsNow() {
        if (captureRuntime == null) return
        assistantService?.refreshPermissions()
        syncDiagnosticsSnapshot()
    }

    private fun syncDiagnosticsSnapshot() {
        if (captureRuntime == null) return
        val snapshot = ProfileDiagnosticsSnapshot(
            diagnostics = captureRuntime.diagnostics(),
            permissions = assistantService?.permissions?.value ?: _uiState.value.diagnostics.permissions,
            supportsScreenshotCapture = captureRuntime.supportsScreenshotCapture(),
            sdkInt = captureRuntime.sdkInt()
        )
        _uiState.update { it.copy(diagnostics = snapshot) }
    }

    private fun ProfileUiState.withProfile(next: UserProfile): ProfileUiState = copy(
        profile = next,
        // 头像标识（照片或预设序号）变了，展开着的封面就该收回，让人看见新头像
        coverExpanded = coverExpanded && profile.avatarIndex == next.avatarIndex && profile.photoPath == next.photoPath
    )

    private fun openSheet(sheet: ProfileSheetMode) {
        _uiState.update { it.copy(sheet = sheet, error = null, ageInvalid = false, confirmDiscard = false) }
    }

    /**
     * 关闭抽屉的统一入口：编辑器里有未保存的修改时先请求确认，其余情况直接关。
     * `touched` 过去只写不读——误触遮罩 / 返回键 / 关闭钮会把改了一半的资料静默丢光，
     * 而同一 App 的知识库人物编辑、补充互动、内容编辑全都带脏检查确认。
     */
    private fun requestClose() {
        val sheet = _uiState.value.sheet
        if (sheet.hasUnsavedEdits) {
            _uiState.update { it.copy(confirmDiscard = true) }
        } else {
            _uiState.update { it.copy(sheet = ProfileSheetMode.Closed, error = null, ageInvalid = false) }
        }
    }

    private fun openBaseEditor() {
        val profile = _uiState.value.profile
        val draft = ProfileDraft(
            profile.name, profile.ageText, profile.city, profile.job, profile.mbti, profile.zodiac,
            profile.intro, profile.photoPath, profile.avatarIndex
        )
        val customTags = profile.customFor(tagCategory)
        openSheet(ProfileSheetMode.BaseEditor(draft, tags = profile.choices[tagCategory].orEmpty(), customTags = customTags))
    }

    private fun openCategory(category: ProfileCategory) {
        val profile = _uiState.value.profile
        val key = category.wireKey
        openSheet(ProfileSheetMode.CategoryEditor(category, profile.choices[key].orEmpty(), profile.customFor(key)))
    }

    private fun saveCategoryDraft() {
        val editor = _uiState.value.sheet as? ProfileSheetMode.CategoryEditor ?: return
        saveSheet { it.withCategory(editor.category.wireKey, editor.choices, editor.customOptions) }
    }

    private fun updateEditor(transform: (ProfileSheetMode.BaseEditor) -> ProfileSheetMode.BaseEditor) {
        _uiState.update { state ->
            val editor = state.sheet as? ProfileSheetMode.BaseEditor ?: return@update state
            state.copy(sheet = transform(editor).copy(touched = true), error = null, ageInvalid = false)
        }
    }

    private fun saveBaseDraft() {
        val editor = _uiState.value.sheet as? ProfileSheetMode.BaseEditor ?: return
        val draft = editor.draft
        val age = draft.ageText.trim()
        // toIntOrNull 走 JVM parseInt，会放过全角数字「２５」、正号「+5」与前导零「007」「００７」并原样拼进 prompt；
        // 这里只认无前导零的 ASCII 数字，再用 toIntOrNull 避免超长串抛出 NumberFormatException。
        val ageValid = age.isEmpty() || (
            age.all { it in '0'..'9' } &&
                !age.startsWith('0') &&
                age.toIntOrNull()?.let { it in 1..120 } == true
            )
        if (!ageValid) {
            _uiState.update { it.copy(error = "请输入 1–120 之间的年龄，或留空。", ageInvalid = true) }
            return
        }
        saveSheet { profile ->
            profile.withCategory(tagCategory, editor.tags, editor.customTags).copy(
                name = draft.name.trim(),
                ageText = age,
                city = draft.city.trim(),
                job = draft.job.trim(),
                mbti = draft.mbti,
                zodiac = draft.zodiac,
                intro = draft.intro.trim(),
                photoPath = draft.photoPath,
                avatarIndex = draft.avatarIndex
            )
        }
    }

    private fun saveSheet(transform: (UserProfile) -> UserProfile) {
        _uiState.update { it.copy(saving = true, error = null, ageInvalid = false) }
        viewModelScope.launch {
            try {
                writes.withLock {
                    val next = transform(repository.getProfile())
                    when (val result = repository.saveProfile(next)) {
                        CommitResult.Success -> _uiState.update {
                            it.withProfile(next).copy(saving = false, sheet = ProfileSheetMode.Closed, confirmDiscard = false)
                        }
                        is CommitResult.Failure -> {
                            _uiState.update { it.copy(saving = false, error = result.message) }
                            _effects.emit(ProfileEffect.ShowMessage(result.message))
                        }
                    }
                }
            } catch (e: CancellationException) {
                // 协程被取消（VM 清理）也要放开 saving 门闩；页面已不在，不必再发提示
                _uiState.update { it.copy(saving = false) }
                throw e
            } catch (e: Exception) {
                // viewModelScope 没有异常处理器，仓库抛出的异常会直接击穿到进程崩溃；
                // 而 dispatch 入口的 saving 门闩若不复位，「我的」页此后所有点击都会被静默吞掉。
                _uiState.update { it.copy(saving = false, error = "保存失败：${e.message ?: "未知错误"}") }
                _effects.emit(ProfileEffect.ShowMessage("保存失败：${e.message ?: "未知错误"}"))
            }
        }
    }

    private fun updateChoice(category: ProfileCategory, groupKey: String, raw: String, custom: Boolean) {
        val group = ProfileCatalog.groups(category).firstOrNull { it.id == groupKey }
        if (group == null) {
            showError("找不到此选项分组。")
            return
        }
        val value = raw.trim()
        if (value.isBlank()) {
            showError("请输入自定义选项。")
            return
        }
        val editor = _uiState.value.sheet
        val (choices, customs) = when (editor) {
            is ProfileSheetMode.BaseEditor -> {
                if (category != ProfileCategory.TAGS) return
                editor.tags to editor.customTags
            }
            is ProfileSheetMode.CategoryEditor -> {
                if (category != editor.category) return
                editor.choices to editor.customOptions
            }
            else -> return
        }
        val options = customs[groupKey].orEmpty()
        val next = changeChoices(choices[groupKey].orEmpty(), group.options + options, value, custom, group.single)
            ?: return
        val revisedChoices = if (next.isEmpty()) choices - groupKey else choices + (groupKey to next)
        val revisedCustoms = if (custom) customs + (groupKey to (options + value)) else customs
        when (editor) {
            is ProfileSheetMode.BaseEditor -> updateEditor { it.copy(tags = revisedChoices, customTags = revisedCustoms) }
            is ProfileSheetMode.CategoryEditor -> _uiState.update {
                it.copy(
                    sheet = editor.copy(choices = revisedChoices, customOptions = revisedCustoms, touched = true),
                    error = null,
                    ageInvalid = false
                )
            }
            else -> error("当前抽屉不支持选择标签")
        }
    }

    private fun changeChoices(
        selected: List<String>,
        options: List<String>,
        value: String,
        custom: Boolean,
        single: Boolean
    ): List<String>? = when {
        custom && options.any { it.equals(value, ignoreCase = true) } -> {
            showError("这个选项已存在。")
            null
        }
        !custom && value !in options && value !in selected -> {
            showError("找不到此选项。")
            null
        }
        !custom && value in selected -> selected - value
        single -> listOf(value)
        else -> selected + value
    }

    private fun showError(message: String) {
        _effects.tryEmit(ProfileEffect.ShowMessage(message))
    }

    private fun UserProfile.customFor(key: String) =
        customOptions.filterKeys { it.startsWith("$key:") }.mapKeys { it.key.substringAfter(':') }

    private fun UserProfile.withCategory(
        key: String,
        selected: Map<String, List<String>>,
        customs: Map<String, List<String>>
    ) = copy(
        choices = if (selected.isEmpty()) choices - key else choices + (key to selected),
        customOptions = customOptions.filterKeys { !it.startsWith("$key:") } + customs.mapKeys { "$key:${it.key}" }
    )

    private companion object {
        val tagCategory = ProfileCategory.TAGS.wireKey
    }
}
