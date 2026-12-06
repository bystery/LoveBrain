package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ProviderConfig

/** [remember] 的 key：换一家供应商编辑时，确认框与明文开关都要复位。 */
private fun editorSessionKey(editor: ProviderEditorState.Editing): List<Any?> = listOf(editor.originalId, editor.draft.id)

@Composable
internal fun ProviderFormContent(state: HomeUiState, editor: ProviderEditorState.Editing, onIntent: (HomeIntent) -> Unit) {
    val draft = editor.draft
    val isNew = editor.originalId == null
    // VM 派发即删、没有确认，所以二次确认由本页局部状态承担
    var confirmDelete by remember(editorSessionKey(editor)) { mutableStateOf(false) }
    var keyVisible by remember(editorSessionKey(editor)) { mutableStateOf(false) }

    HomeSubPage(
        title = stringResource(if (isNew) R.string.home7_form_add_title else R.string.home7_form_edit_title),
        backLabel = stringResource(R.string.home7_form_back),
        onBack = { onIntent(HomeIntent.CancelProviderEdit) },
        eyebrow = stringResource(R.string.home7_form_eyebrow),
        footer = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(
                    text = stringResource(R.string.a11y_action_cancel),
                    onClick = { onIntent(HomeIntent.CancelProviderEdit) },
                    modifier = Modifier.weight(1f)
                )
                PrimaryButton(
                    text = stringResource(if (isNew) R.string.home7_form_save else R.string.home7_form_save_changes),
                    onClick = { onIntent(HomeIntent.SaveProvider) },
                    modifier = Modifier.weight(2f)
                )
            }
        }
    ) {
        Column(modifier = Modifier.testTag(HomeTags.PROVIDER_FORM)) {
            FormIntro(isNew = isNew, draftName = draft.name)
            Spacer(Modifier.height(Spacing.sm))
            BasicGroup(draft = draft, onIntent = onIntent)
            Spacer(Modifier.height(Spacing.sm))
            KeyGroup(
                draft = draft,
                apiKeyDraft = editor.apiKeyDraft,
                keyVisible = keyVisible,
                onToggleKeyVisible = { keyVisible = !keyVisible },
                onIntent = onIntent
            )
            Spacer(Modifier.height(Spacing.sm))
            ModelsGroup(state = state, editor = editor, onIntent = onIntent)
            Spacer(Modifier.height(Spacing.sm))
            RequestGroup(draft = draft, onIntent = onIntent)
            editor.error?.let { message ->
                Spacer(Modifier.height(Spacing.sm))
                Text(message, style = HomeText.Small, color = LoveBrainTheme.colors.error)
            }
            // 仅编辑已有供应商时可删；新建的还没有落库，没有东西可删
            if (!isNew) {
                Spacer(Modifier.height(Spacing.sm))
                DangerLink(
                    text = stringResource(R.string.home7_form_delete_provider),
                    onClick = { confirmDelete = true }
                )
                if (confirmDelete) {
                    Spacer(Modifier.height(Spacing.sm))
                    DeleteProviderConfirm(
                        providerName = draft.name,
                        onCancel = { confirmDelete = false },
                        onConfirm = { onIntent(HomeIntent.DeleteProvider(draft.id)) }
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
    Column {
        Text(title, style = HomeText.PageTitle, color = palette.dark)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(if (isNew) R.string.home7_form_add_sub else R.string.home7_form_edit_sub),
            style = HomeText.Small,
            color = palette.textSecondary
        )
    }
}

@Composable
private fun BasicGroup(draft: ProviderConfig, onIntent: (HomeIntent) -> Unit) {
    FormGroup(
        title = stringResource(R.string.home7_form_group_basic),
        note = stringResource(R.string.home7_form_group_basic_en)
    ) {
        Spacer(Modifier.height(Spacing.sm))
        FieldLabel(stringResource(R.string.home7_form_name))
        LbFieldInput(
            value = draft.name,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(name = it))) },
            placeholder = stringResource(R.string.home7_form_name_hint)
        )
        Spacer(Modifier.height(Spacing.sm))
        FieldLabel(stringResource(R.string.home7_form_endpoint))
        LbFieldInput(
            value = draft.endpoint,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(endpoint = it))) },
            placeholder = stringResource(R.string.home7_form_endpoint_hint)
        )
    }
}

/**
 * 只展示用户本次输入的内容（默认遮罩），绝不回显任何已存明文 Key：`credentialRef` 不进 UI。
 * 组头状态与输入框占位由「已存过 Key，或本次刚输入」唯一推导。
 * Why 没有原型里那颗「已填写 API Key」复选框：Key 是输入出来的不是勾出来的，原型那颗在静态页里
 * 没有行为；搬过来后勾选永远点不中，还会往输入框塞一个看不见的空格、或把刚输入的真 Key 清空。
 */
@Composable
private fun KeyGroup(
    draft: ProviderConfig,
    apiKeyDraft: String,
    keyVisible: Boolean,
    onToggleKeyVisible: () -> Unit,
    onIntent: (HomeIntent) -> Unit
) {
    val hasStoredKey = draft.credentialRef != null
    val hasKey = hasStoredKey || apiKeyDraft.isNotBlank()
    FormGroup(
        title = stringResource(R.string.home7_form_group_key),
        note = stringResource(if (hasKey) R.string.home7_form_key_configured else R.string.home7_form_key_pending)
    ) {
        Spacer(Modifier.height(Spacing.sm))
        LbFieldInput(
            value = apiKeyDraft,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft, it)) },
            // 已存过 Key 时输入框留空就是「保持不变」，占位必须把这一点说清楚
            placeholder = stringResource(
                if (hasStoredKey) R.string.home7_form_key_keep_placeholder else R.string.home7_form_key_placeholder
            ),
            passwordVisible = keyVisible,
            trailingAction = {
                IconButton(
                    label = stringResource(R.string.home7_form_key_toggle),
                    onClick = onToggleKeyVisible,
                    icon = { KeyVisibilityGlyph(visible = keyVisible) }
                )
            }
        )
    }
}

/** Key 显隐钮：明文时画一只“眼”，遮罩时加一道斜线。颜色在组合内取好再进 DrawScope（那里不是 @Composable）。 */
@Composable
private fun KeyVisibilityGlyph(visible: Boolean, modifier: Modifier = Modifier) {
    val color = LoveBrainTheme.colors.dark
    Canvas(modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        drawOval(color, topLeft = Offset(1f, h * 0.28f), size = Size(w - 2f, h * 0.44f), style = Stroke(1.6f))
        drawCircle(color, radius = 2.2f, center = Offset(w / 2f, h / 2f))
        // 隐藏态才画斜线：与“禁止可见”的通行记号一致
        if (!visible) {
            drawLine(color, Offset(2f, h - 2f), Offset(w - 2f, 2f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun RequestGroup(draft: ProviderConfig, onIntent: (HomeIntent) -> Unit) {
    FormGroup(
        title = stringResource(R.string.home7_form_group_request),
        note = stringResource(R.string.home7_form_group_request_en)
    ) {
        Spacer(Modifier.height(Spacing.sm))
        FieldLabel(stringResource(R.string.home7_form_timeout))
        Spacer(Modifier.height(Spacing.xs))
        // 档位只遍历 GenerationTimeoutTier.options，不在 UI 侧硬编码秒数
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.TIMEOUT_OPTIONS),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            GenerationTimeoutTier.options.forEach { tier ->
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .selectable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            selected = draft.timeoutSeconds == tier.seconds,
                            role = Role.RadioButton,
                            onClick = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(timeoutSeconds = tier.seconds))) }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = draft.timeoutSeconds == tier.seconds, onClick = null)
                    Text(
                        stringResource(R.string.home7_form_timeout_option, tier.seconds),
                        style = HomeText.Small,
                        color = LoveBrainTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** 内联删除确认：不借 AlertDialog（项目红线）。 */
@Composable
private fun DeleteProviderConfirm(providerName: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HomeTags.DELETE_CONFIRM)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.error.copy(alpha = 0.08f))
            .border(1.dp, palette.error.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            .padding(Spacing.md)
    ) {
        Text(
            stringResource(R.string.home7_form_delete_title, providerName),
            style = HomeText.PageTitle,
            color = palette.dark
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(stringResource(R.string.home7_form_delete_body), style = HomeText.Small, color = palette.textSecondary)
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = stringResource(R.string.a11y_action_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            )
            PrimaryButton(
                text = stringResource(R.string.home7_form_delete_confirm),
                onClick = onConfirm,
                modifier = Modifier.weight(2f)
            )
        }
    }
}
