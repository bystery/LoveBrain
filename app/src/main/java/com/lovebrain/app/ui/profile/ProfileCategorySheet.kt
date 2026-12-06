package com.lovebrain.app.ui.profile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileChoiceGroup
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.ProfileCategory

@Composable
internal fun ProfileCategorySheet(
    editor: ProfileSheetMode.CategoryEditor,
    saving: Boolean,
    error: String?,
    onIntent: (ProfileIntent) -> Unit
) {
    val category = editor.category
    val close = { onIntent(ProfileIntent.CloseSheet) }
    ProfileSheet(
        title = category.title,
        tag = "profile_category_sheet",
        enabled = !saving,
        onDismiss = close,
        footer = {
            ProfileSaveActions(saving, !saving, error, close) { onIntent(ProfileIntent.SaveCategoryDraft) }
        }
    ) {
        if (category == ProfileCategory.FAMILY) {
            Text("仅记录你愿意提供的个人背景，所有项目均可跳过。", style = LoveBrainText.Caption)
        }
        ProfileCatalog.groups(category).forEach { group ->
            val selected = editor.choices[group.id].orEmpty()
            val custom = editor.customOptions[group.id].orEmpty()
            ProfileChoiceGroupEditor(group, selected, custom, !saving, category, onIntent)
        }
    }
}

@Composable
internal fun ProfileChoiceGroupEditor(
    group: ProfileChoiceGroup,
    selected: List<String>,
    custom: List<String>,
    enabled: Boolean,
    category: ProfileCategory,
    onIntent: (ProfileIntent) -> Unit
) {
    var showCustom by rememberSaveable(category, group.id) { mutableStateOf(false) }
    var input by rememberSaveable(category, group.id) { mutableStateOf("") }
    var error by rememberSaveable(category, group.id) { mutableStateOf<String?>(null) }
    val options = (custom + group.options + selected).distinct()
    Column {
        ProfileFieldTitle(group.label, if (group.single) "单选" else "多选")
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            val (first, second) = options.withIndex().partition { it.index % 2 == 0 }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                first.forEach { (_, option) -> ProfileChoiceChip(category, group.id, option, selected, enabled, onIntent) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FilterChip(
                    selected = false,
                    onClick = { showCustom = true },
                    label = { Text("＋ 自定义") },
                    enabled = enabled,
                    modifier = Modifier.testTag("profile_custom_${group.id}")
                )
                second.forEach { (_, option) -> ProfileChoiceChip(category, group.id, option, selected, enabled, onIntent) }
            }
        }
        if (showCustom) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LbFieldInput(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    placeholder = "输入自定义选项",
                    modifier = Modifier.weight(1f).testTag("profile_custom_input_${group.id}"),
                    hasError = error != null,
                    enabled = enabled
                )
                TextButton(enabled = enabled, onClick = {
                    val clean = input.trim()
                    error = customOptionError(clean, options)
                    if (error == null) {
                        onIntent(ProfileIntent.AddCustomOption(category, group.id, clean))
                        input = ""
                        showCustom = false
                    }
                }) { Text("添加") }
            }
            error?.let { Text(it, color = LoveBrainTheme.colors.error, style = LoveBrainText.Caption) }
        }
    }
}

@Composable
private fun ProfileChoiceChip(
    category: ProfileCategory,
    groupId: String,
    option: String,
    selected: List<String>,
    enabled: Boolean,
    onIntent: (ProfileIntent) -> Unit
) {
    FilterChip(
        selected = option in selected,
        onClick = { onIntent(ProfileIntent.ToggleChoice(category, groupId, option)) },
        label = { Text(option) },
        enabled = enabled
    )
}

@Composable
internal fun ProfileFieldTitle(title: String, hint: String? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = LoveBrainText.Subtitle, color = LoveBrainTheme.colors.dark)
        hint?.let { Text(it, style = LoveBrainText.Caption, color = LoveBrainTheme.colors.textSecondary) }
    }
}

private fun customOptionError(value: String, options: List<String>): String? = when {
    value.isEmpty() -> "请输入自定义选项。"
    value.length > 18 -> "自定义选项最多 18 个字符。"
    options.any { it.equals(value, ignoreCase = true) } -> "这个选项已存在。"
    else -> null
}
