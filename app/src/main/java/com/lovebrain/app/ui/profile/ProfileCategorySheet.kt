package com.lovebrain.app.ui.profile

import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileChoiceGroup
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.ProfileCategory

@OptIn(ExperimentalAnimationApi::class)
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
        modifier = LocalProfileSheetMotionScope.current?.profileSheetMotion() ?: Modifier,
        footer = {
            ProfileSaveActions(saving, !saving, error, close) { onIntent(ProfileIntent.SaveCategoryDraft) }
        }
    ) {
        if (category == ProfileCategory.FAMILY) {
            Text(
                "仅记录你愿意提供的个人背景，所有项目均可跳过。",
                style = LoveBrainType.Body13.copy(fontSize = 11.sp), color = LoveBrainTheme.colors.textSecondary
            )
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
    val customFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(showCustom) {
        if (showCustom) customFocusRequester.requestFocus()
    }
    val options = (custom + group.options + selected).distinct()
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        ProfileFieldTitle(group.label, if (group.single) "单选" else "多选 · 已选 ${selected.size}")
        Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val (first, second) = options.withIndex().partition { it.index % 2 == 0 }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                first.forEach { (_, option) ->
                    ProfileChoiceOption(category, group, option, option in selected, enabled, onIntent)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ProfileOptionPill(
                    label = "自定义",
                    icon = LbIcons.Plus,
                    enabled = enabled,
                    modifier = Modifier.testTag("profile_custom_${group.id}"),
                    dashed = true
                ) { showCustom = true }
                second.forEach { (_, option) ->
                    ProfileChoiceOption(category, group, option, option in selected, enabled, onIntent)
                }
            }
        }
        if (showCustom) {
            // 「添加」按钮与输入框 IME「完成」键共用同一段逻辑，否则键盘上的完成键按了没有任何反应。
            val addCustom = {
                val clean = input.trim()
                error = customOptionError(clean, options)
                if (error == null) {
                    onIntent(ProfileIntent.AddCustomOption(category, group.id, clean))
                    focusManager.clearFocus()
                    input = ""
                    showCustom = false
                }
            }
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LbFieldInput(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    placeholder = "输入自定义选项",
                    modifier = Modifier.weight(1f).testTag("profile_custom_input_${group.id}"),
                    hasError = error != null,
                    enabled = enabled,
                    focusRequester = customFocusRequester,
                    onImeDone = addCustom,
                    useCardSurface = true
                )
                ProfileSheetAction("添加", enabled, onClick = addCustom)
            }
            error?.let { Text(it, color = LoveBrainTheme.colors.error, style = LoveBrainType.NavLabel) }
        }
    }
}

@Composable
private fun ProfileChoiceOption(
    category: ProfileCategory,
    group: ProfileChoiceGroup,
    option: String,
    selected: Boolean,
    enabled: Boolean,
    onIntent: (ProfileIntent) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    ProfileOptionPill(
        option, enabled, selected = selected, icon = LbIcons.Check.takeIf { selected },
        role = if (group.single) Role.RadioButton else Role.Checkbox
    ) {
        // 切换选中项给 1 次轻触感；取消已选多项不重复震动。
        if (group.single || !selected) {
            profileSelectionHaptic(haptics)
        }
        onIntent(ProfileIntent.ToggleChoice(category, group.id, option))
    }
}

@Composable
internal fun ProfileOptionPill(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    icon: ImageVector? = null,
    role: Role = Role.Button,
    dashed: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val active = selected == true
    val fill = when {
        dashed -> Color.Transparent
        !enabled -> palette.disabledBg
        active -> palette.action
        else -> palette.card
    }
    val ink = when {
        !enabled -> palette.textHint
        active -> Color.White
        else -> palette.action
    }
    val border = if (dashed) {
        Modifier.drawWithCache {
            val line = 1.dp.toPx()
            val dash = 3.dp.toPx()
            val stroke = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)))
            onDrawWithContent {
                drawContent()
                drawRoundRect(
                    palette.action.copy(alpha = 0.5f),
                    topLeft = Offset(line / 2, line / 2),
                    size = Size(size.width - line, size.height - line),
                    cornerRadius = CornerRadius(size.height / 2), style = stroke
                )
            }
        }
    } else {
        Modifier.border(1.dp, if (active && enabled) fill else palette.line, CircleShape)
    }
    val action = if (selected == null) {
        Modifier.profileClickable(enabled = enabled, role = role, onClick = onClick)
    } else {
        Modifier.profileSelectable(selected = selected, enabled = enabled, role = role, onClick = onClick)
    }
    Row(
        modifier.clip(CircleShape).background(fill).then(border).then(action)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(12.dp), tint = ink) }
        Text(
            label,
            color = ink,
            style = LoveBrainType.Button,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ProfileFieldTitle(title: String, hint: String? = null) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = LoveBrainType.Button,
            color = LoveBrainTheme.colors.dark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        hint?.let {
            Text(
                it,
                style = LoveBrainType.NavLabel,
                color = LoveBrainTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun customOptionError(value: String, options: List<String>): String? = when {
    value.isEmpty() -> "请输入自定义选项。"
    value.length > 18 -> "自定义选项最多 18 个字符。"
    options.any { it.equals(value, ignoreCase = true) } -> "这个选项已存在。"
    else -> null
}
