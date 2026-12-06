package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import java.util.UUID

/** 删掉第 [index] 个模型；删的若是当前模型，当前顺延到剩余第一个（调用方保证删后至少剩 1 个）。 */
private fun ProviderConfig.withoutModelAt(index: Int): ProviderConfig {
    val remaining = models.filterIndexed { i, _ -> i != index }
    return copy(
        models = remaining,
        activeModelId = if (remaining.any { it.id == activeModelId }) activeModelId else remaining.first().id
    )
}

/** 表单组容器：圆角 13dp 卡 + 组头（左标题 + 右侧小注）。 */
@Composable
internal fun FormGroup(title: String, note: String?, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(13.dp))
            .padding(13.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = HomeText.UtilityTitle, color = palette.dark)
            note?.let { Text(it, style = HomeText.Caption, color = palette.textSecondary) }
        }
        content()
    }
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, style = HomeText.Small, color = LoveBrainTheme.colors.textSecondary)
}

@Composable
internal fun ModelsGroup(state: HomeUiState, editor: ProviderEditorState.Editing, onIntent: (HomeIntent) -> Unit) {
    val draft = editor.draft
    FormGroup(
        title = stringResource(R.string.home7_form_group_models),
        note = stringResource(R.string.home7_form_models_count, draft.models.size)
    ) {
        Spacer(Modifier.height(Spacing.sm))
        // 按模型 id 跟踪组合：删中间项后，后面各项的输入框光标与按压态不串台
        draft.models.forEachIndexed { index, model ->
            key(model.id) {
                ModelUnit(
                    index = index,
                    model = model,
                    draft = draft,
                    checking = state.verifyingModelId == model.id,
                    onIntent = onIntent
                )
            }
        }
        SecondaryButton(
            text = stringResource(R.string.home7_form_add_model),
            onClick = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(models = draft.models + ModelConfig(id = ModelId("model_${UUID.randomUUID()}"), name = "")))) }
        )
    }
}

/** 单个模型单元：改名不换 id（id 是仓库侧的身份，改了就成了另一个模型）。 */
@Composable
private fun ModelUnit(
    index: Int,
    model: ModelConfig,
    draft: ProviderConfig,
    checking: Boolean,
    onIntent: (HomeIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val isActive = model.id == draft.activeModelId
    val submit: (ProviderConfig) -> Unit = { onIntent(HomeIntent.UpdateProviderDraft(it)) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 7.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(palette.paper)
            .padding(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.home7_form_model_eyebrow, index + 1),
                style = HomeText.Eyebrow,
                color = palette.textSecondary,
                modifier = Modifier.weight(1f)
            )
            if (isActive) {
                Pill(stringResource(R.string.home7_form_model_current), TagTone.ACTIVE)
                Spacer(Modifier.width(Spacing.xs))
            }
            // 供应商至少保留一个模型：只剩 1 个时删除钮仍在但禁用
            IconButton(
                label = stringResource(R.string.home7_form_model_delete, index + 1),
                onClick = { submit(draft.withoutModelAt(index)) },
                enabled = draft.models.size > 1,
                icon = { CloseGlyph() }
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        FieldLabel(stringResource(R.string.home7_form_model_name))
        LbFieldInput(
            value = model.name,
            onValueChange = { submit(draft.copy(models = draft.models.mapIndexed { i, m -> if (i == index) m.copy(name = it) else m })) },
            placeholder = stringResource(R.string.home7_form_model_hint)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    selected = isActive,
                    role = Role.RadioButton,
                    onClick = { submit(draft.copy(activeModelId = model.id)) }
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = isActive, onClick = null)
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.home7_form_model_set_active), style = HomeText.Small, color = palette.textPrimary)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    value = model.thinking,
                    role = Role.Checkbox,
                    onValueChange = { submit(draft.copy(models = draft.models.mapIndexed { i, m -> if (i == index) m.copy(thinking = it) else m })) }
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = model.thinking, onCheckedChange = null)
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.home7_form_model_thinking), style = HomeText.Small, color = palette.textPrimary)
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = stringResource(if (model.verified) R.string.home7_form_connection_retest else R.string.home7_form_connection_test),
                onClick = { onIntent(HomeIntent.VerifyModel(draft.id, model.id)) },
                enabled = !checking
            )
            // 检测中在同一行给出状态，按钮禁用本身不足以说明原因
            if (checking) {
                Spacer(Modifier.width(Spacing.sm))
                Text(stringResource(R.string.home7_status_checking), style = HomeText.Small, color = palette.textSecondary)
            }
        }
    }
}
