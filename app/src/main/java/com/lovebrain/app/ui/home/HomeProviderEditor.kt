package com.lovebrain.app.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.ui.home.HomeSpec as Spec

/** [remember] 的 key：换一家供应商编辑时，确认框与明文开关都要复位。 */
private fun editorSessionKey(editor: ProviderEditorState.Editing): List<Any?> = listOf(editor.originalId, editor.draft.id)

@Composable
internal fun ProviderFormContent(state: HomeUiState, editor: ProviderEditorState.Editing, onIntent: (HomeIntent) -> Unit) {
    val draft = editor.draft
    val isNew = editor.originalId == null
    // 保存进行中整张表单只读：落盘的就是用户点保存那一刻看到的那份，保存完成后不会有「刚改的字被吞」
    val saving = editor.saving
    // VM 派发即删、没有确认，所以二次确认由本页局部状态承担
    var confirmDelete by remember(editorSessionKey(editor)) { mutableStateOf(false) }
    var keyVisible by remember(editorSessionKey(editor)) { mutableStateOf(false) }
    // 和 HomeSubPage 共用同一个滚动状态：删除确认在表单最底部，展开后要自动滚进视口
    val scrollState = rememberScrollState()
    LaunchedEffect(confirmDelete) {
        if (confirmDelete) scrollState.animateScrollTo(scrollState.maxValue)
    }

    HomeSubPage(
        title = stringResource(if (isNew) R.string.home7_form_add_title else R.string.home7_form_edit_title),
        backLabel = stringResource(R.string.home7_form_back),
        onBack = { onIntent(HomeIntent.CancelProviderEdit) },
        eyebrow = stringResource(R.string.home7_form_eyebrow),
        scrollState = scrollState,
        footer = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(
                    text = stringResource(R.string.a11y_action_cancel),
                    onClick = { onIntent(HomeIntent.CancelProviderEdit) },
                    enabled = !saving,
                    modifier = Modifier.weight(1f)
                )
                PrimaryButton(
                    // 保存中给出进行时文案：只把按钮变灰不足以说明此刻在干什么
                    text = stringResource(
                        if (saving) R.string.home7_form_saving
                        else if (isNew) R.string.home7_form_save else R.string.home7_form_save_changes
                    ),
                    onClick = { onIntent(HomeIntent.SaveProvider) },
                    enabled = !saving,
                    haptic = true,
                    modifier = Modifier.weight(2f).testTag(HomeTags.SAVE_PROVIDER)
                )
            }
        }
    ) {
        Column(modifier = Modifier.testTag(HomeTags.PROVIDER_FORM)) {
            FormIntro(isNew = isNew, draftName = draft.name)
            if (state.providers.storageDegraded) {
                StorageDegradedBanner(Modifier.padding(bottom = Spec.FORM_GROUP_BOTTOM), tag = HomeTags.STORAGE_DEGRADED)
            }
            // 表单块自带底距，这里不再叠统一间隔
            BasicGroup(draft = draft, enabled = !saving, onIntent = onIntent)
            KeyGroup(
                draft = draft,
                apiKeyDraft = editor.apiKeyDraft,
                keyVisible = keyVisible,
                enabled = !saving,
                onToggleKeyVisible = { keyVisible = !keyVisible },
                onIntent = onIntent
            )
            ModelsGroup(state = state, editor = editor, enabled = !saving, onIntent = onIntent)
            RequestGroup(draft = draft, enabled = !saving, onIntent = onIntent)
            editor.error?.let { message ->
                Text(message, style = HomeText.Small, color = LoveBrainTheme.colors.error)
                Spacer(Modifier.height(Spacing.sm))
            }
            // 仅编辑已有供应商时可删；新建的还没有落库，没有东西可删
            if (!isNew) {
                DangerLink(
                    text = stringResource(R.string.home7_form_delete_provider),
                    onClick = { if (!saving) confirmDelete = true },
                    icon = LbIcons.HomeTrash
                )
                if (confirmDelete) {
                    Spacer(Modifier.height(Spacing.sm))
                    DeleteProviderConfirm(
                        providerName = draft.name,
                        onCancel = { confirmDelete = false },
                        // 先收起确认再派发：VM 派发即删、没有在途态可依赖，防重入只能落在回调里。
                        // 状态同步翻转、确认块随下一次重组移除；移除前同一帧内跟上来的连点读到 false，不再派发。
                        onConfirm = {
                            if (confirmDelete) {
                                confirmDelete = false
                                onIntent(HomeIntent.DeleteProvider(draft.id))
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FormIntro(isNew: Boolean, draftName: String) {
    val palette = LoveBrainTheme.colors
    val title = if (isNew) stringResource(R.string.home7_form_add_title)
    else draftName.takeIf { it.isNotBlank() } ?: stringResource(R.string.home7_form_edit_title)
    Column(modifier = Modifier.padding(bottom = Spec.FORM_GROUP_BOTTOM)) {
        Text(title, style = HomeText.PageTitle, color = palette.dark)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(if (isNew) R.string.home7_form_add_sub else R.string.home7_form_edit_sub),
            style = HomeText.Small,
            color = Spec.subText(palette)
        )
    }
}

@Composable
private fun BasicGroup(draft: ProviderConfig, enabled: Boolean, onIntent: (HomeIntent) -> Unit) {
    FormGroup(
        icon = LbIcons.Plug,
        title = stringResource(R.string.home7_form_group_basic),
        note = stringResource(R.string.home7_form_group_basic_en)
    ) {
        // 字段名紧贴自己的输入框，字段之间留 9dp
        FieldLabel(stringResource(R.string.home7_form_name))
        Spacer(Modifier.height(Spec.FIELD_GAP))
        LbFieldInput(
            value = draft.name,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(name = it))) },
            placeholder = stringResource(R.string.home7_form_name_hint),
            enabled = enabled
        )
        Spacer(Modifier.height(Spec.FIELD_MARGIN))
        FieldLabel(stringResource(R.string.home7_form_endpoint))
        Spacer(Modifier.height(Spec.FIELD_GAP))
        LbFieldInput(
            value = draft.endpoint,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(endpoint = it))) },
            placeholder = stringResource(R.string.home7_form_endpoint_hint),
            enabled = enabled
        )
    }
}

/**
 * 只展示用户本次输入的内容（默认遮罩），绝不回显任何已存明文 Key：`credentialRef` 不进 UI。
 * 组头状态与输入框占位由「已存过 Key，或本次刚输入」唯一推导。
 */
@Composable
private fun KeyGroup(
    draft: ProviderConfig,
    apiKeyDraft: String,
    keyVisible: Boolean,
    enabled: Boolean,
    onToggleKeyVisible: () -> Unit,
    onIntent: (HomeIntent) -> Unit
) {
    val hasStoredKey = draft.credentialRef != null
    val hasKey = hasStoredKey || apiKeyDraft.isNotBlank()
    FormGroup(
        icon = LbIcons.ShieldCheck,
        title = stringResource(R.string.home7_form_group_key),
        note = stringResource(if (hasKey) R.string.home7_form_key_configured else R.string.home7_form_key_pending)
    ) {
        LbFieldInput(
            value = apiKeyDraft,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft, it)) },
            // 已存过 Key 时输入框留空就是「保持不变」，占位必须把这一点说清楚
            placeholder = stringResource(
                if (hasStoredKey) R.string.home7_form_key_keep_placeholder else R.string.home7_form_key_placeholder
            ),
            enabled = enabled,
            passwordVisible = keyVisible,
            modifier = Modifier.testTag(HomeTags.KEY_FIELD),
            trailingAction = {
                IconButton(
                    label = stringResource(if (keyVisible) R.string.home7_form_key_hide else R.string.home7_form_key_show),
                    onClick = onToggleKeyVisible,
                    enabled = enabled,
                    icon = LbIcons.Eye,
                    iconSize = 16.dp,
                    iconCrossedOut = !keyVisible,
                    modifier = Modifier.testTag(HomeTags.KEY_TOGGLE)
                )
            }
        )
    }
}

@Composable
private fun RequestGroup(draft: ProviderConfig, enabled: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    FormGroup(
        icon = LbIcons.HomeClock,
        title = stringResource(R.string.home7_form_group_request),
        note = stringResource(R.string.home7_form_group_request_en)
    ) {
        FieldLabel(stringResource(R.string.home7_form_timeout))
        Spacer(Modifier.height(Spec.FIELD_GAP))
        // 档位只遍历 GenerationTimeoutTier.options，不在 UI 侧硬编码秒数
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .testTag(HomeTags.TIMEOUT_OPTIONS),
            horizontalArrangement = Arrangement.spacedBy(Spec.FIELD_GAP)
        ) {
            GenerationTimeoutTier.options.forEach { tier ->
                val selected = draft.timeoutSeconds == tier.seconds
                val bg by animateColorAsState(
                    targetValue = if (selected) palette.card else Color.Transparent,
                    animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
                    label = "timeoutBg"
                )
                // 语义挂在含文字的整块上（文字自身可点、可选中）；padding 落在内层 Box 上以免命中链被 clickable 截断
                PressScaleBox(
                    onClick = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(timeoutSeconds = tier.seconds))) },
                    enabled = enabled,
                    role = Role.RadioButton,
                    haptic = !selected,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(Spec.BUTTON_RADIUS))
                        .background(bg)
                        .semantics { this[SemanticsProperties.Selected] = selected }
                ) {
                    Box(
                        modifier = Modifier.padding(
                            horizontal = Spec.SMALL_BUTTON_PADDING_H,
                            vertical = Spec.SMALL_BUTTON_PADDING_V + 2.dp
                        ),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            HomeRadio(selected = selected)
                            Spacer(Modifier.width(Spec.FIELD_GAP))
                            Text(
                                stringResource(R.string.home7_form_timeout_option, tier.seconds),
                                style = HomeText.Small,
                                color = Spec.stateText(palette),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 内联删除确认：不借 AlertDialog（项目红线）。 */
@Composable
private fun DeleteProviderConfirm(providerName: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(Spec.FORM_GROUP_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HomeTags.DELETE_CONFIRM)
            .clip(shape)
            .background(palette.error.copy(alpha = 0.08f))
            .border(1.dp, palette.error.copy(alpha = 0.24f), shape)
            .padding(Spec.FORM_GROUP_PADDING)
    ) {
        Text(
            stringResource(R.string.home7_form_delete_title, providerName),
            style = HomeText.PageTitle,
            color = palette.dark
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(stringResource(R.string.home7_form_delete_body), style = HomeText.Small, color = Spec.subText(palette))
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = stringResource(R.string.a11y_action_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            )
            PrimaryButton(
                text = stringResource(R.string.home7_form_delete_confirm),
                onClick = {
                    LoveBrainHaptics.confirm(haptics)
                    onConfirm()
                },
                modifier = Modifier.weight(2f)
            )
        }
    }
}
