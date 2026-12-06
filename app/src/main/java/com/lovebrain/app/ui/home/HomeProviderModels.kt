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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.ui.home.HomeSpec as Spec
import java.util.UUID

/** 删掉第 [index] 个模型；删的若是当前模型，当前顺延到剩余第一个（调用方保证删后至少剩 1 个）。 */
private fun ProviderConfig.withoutModelAt(index: Int): ProviderConfig {
    val remaining = models.filterIndexed { i, _ -> i != index }
    return copy(
        models = remaining,
        activeModelId = if (remaining.any { it.id == activeModelId }) activeModelId else remaining.first().id
    )
}

/** 表单组容器（原型 `.cfg-group`）：13dp 圆角玻璃渐变 + 组头（线框图标 + 标题 + 右侧英文小注）。 */
@Composable
internal fun FormGroup(icon: ImageVector, title: String, note: String?, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.FORM_GROUP_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // `.cfg-group{margin:0 0 9px}`
            .padding(bottom = Spec.FORM_GROUP_BOTTOM)
            .clip(shape)
            // `.cfg-group{background:linear-gradient(145deg,#fffaf3a6,#fff6ec55)}`
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.65f), palette.card.copy(alpha = 0.33f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .padding(Spec.FORM_GROUP_PADDING)
    ) {
        Row(
            // `.cfg-heading{gap:8px;margin-bottom:9px}`
            modifier = Modifier.fillMaxWidth().padding(bottom = Spec.FIELD_MARGIN),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HomeIcon(icon, tint = palette.action, modifier = Modifier.size(15.dp))
                Text(title, style = Spec.FORM_HEADING, color = Spec.stateText(palette))
            }
            // `.cfg-heading small{font:9px Georgia;letter-spacing:1.4px}`
            note?.let { Text(it, style = HomeText.PageEyebrow.copy(fontSize = 9.sp, lineHeight = 12.sp), color = Spec.cardSubText(palette), maxLines = 1) }
        }
        content()
    }
}

@Composable
internal fun FieldLabel(text: String) {
    // `.df{font-size:11px}`：字段名紧贴自己的输入框
    Text(text, style = HomeText.Small, color = Spec.subText(LoveBrainTheme.colors))
}

@Composable
internal fun ModelsGroup(state: HomeUiState, editor: ProviderEditorState.Editing, onIntent: (HomeIntent) -> Unit) {
    val draft = editor.draft
    FormGroup(
        icon = LbIcons.OpenBook,
        title = stringResource(R.string.home7_form_group_models),
        note = stringResource(R.string.home7_form_models_count, draft.models.size)
    ) {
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
        // 原型在模型组内直接续排，组与单元之间不再叠统一间隔
        SecondaryButton(
            text = stringResource(R.string.home7_form_add_model),
            onClick = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(models = draft.models + ModelConfig(id = ModelId("model_${UUID.randomUUID()}"), name = "")))) },
            icon = LbIcons.HomePlus
        )
    }
}

/** 单个模型单元（原型 `.modelunit`）：改名不换 id（id 是仓库侧的身份，改了就成了另一个模型）。 */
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
    val unitShape = RoundedCornerShape(Spec.MODEL_UNIT_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // `.modelunit{margin:9px 0}`
            .padding(vertical = Spec.MODEL_UNIT_TOP)
            .clip(unitShape)
            // `.modelunit{background:#fffaf34c;border:1px solid #e4c5c15e}`
            .background(palette.card.copy(alpha = 0.30f))
            .border(1.dp, palette.line.copy(alpha = 0.37f), unitShape)
            .padding(Spec.MODEL_UNIT_PADDING)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.home7_form_model_eyebrow, index + 1),
                style = HomeText.PageEyebrow,
                color = Spec.cardSubText(palette),
                modifier = Modifier.weight(1f)
            )
            if (isActive) {
                Pill(stringResource(R.string.home7_form_model_current), TagTone.ACTIVE)
                Spacer(Modifier.width(Spec.FIELD_MARGIN))
            }
            // 供应商至少保留一个模型：只剩 1 个时删除钮仍在但禁用
            IconButton(
                label = stringResource(R.string.home7_form_model_delete, index + 1),
                onClick = { submit(draft.withoutModelAt(index)) },
                enabled = draft.models.size > 1,
                icon = LbIcons.HomeTrash
            )
        }
        Spacer(Modifier.height(Spec.FIELD_MARGIN))
        FieldLabel(stringResource(R.string.home7_form_model_name))
        Spacer(Modifier.height(Spec.FIELD_GAP))
        LbFieldInput(
            value = model.name,
            onValueChange = { submit(draft.copy(models = draft.models.mapIndexed { i, m -> if (i == index) m.copy(name = it) else m })) },
            placeholder = stringResource(R.string.home7_form_model_hint)
        )
        // `.modelopts{gap:12px;margin:5px 0 2px;flex-wrap:wrap}`
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Spec.MODEL_OPTS_TOP, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(Spec.MODEL_OPTS_GAP)
        ) {
            // 语义挂在整段文字上（文字自身可点、可选中）；单选钮只画状态，不另起一个可点节点
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(Spec.BUTTON_RADIUS))
                    .selectable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        selected = isActive,
                        role = Role.RadioButton,
                        onClick = { submit(draft.copy(activeModelId = model.id)) }
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HomeRadio(selected = isActive)
                Spacer(Modifier.width(Spec.FIELD_GAP))
                Text(stringResource(R.string.home7_form_model_set_active), style = HomeText.Small, color = Spec.stateText(palette))
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(Spec.BUTTON_RADIUS))
                    .toggleable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        value = model.thinking,
                        role = Role.Checkbox,
                        onValueChange = { submit(draft.copy(models = draft.models.mapIndexed { i, m -> if (i == index) m.copy(thinking = it) else m })) }
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HomeCheckBox(checked = model.thinking)
                Spacer(Modifier.width(Spec.FIELD_GAP))
                Text(stringResource(R.string.home7_form_model_thinking), style = HomeText.Small, color = Spec.stateText(palette))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = stringResource(if (model.verified) R.string.home7_form_connection_retest else R.string.home7_form_connection_test),
                onClick = { onIntent(HomeIntent.VerifyModel(draft.id, model.id)) },
                enabled = !checking,
                small = true
            )
            // 检测中在同一行给出状态，按钮禁用本身不足以说明原因
            if (checking) {
                Spacer(Modifier.width(Spec.FIELD_MARGIN))
                Text(stringResource(R.string.home7_status_checking), style = HomeText.Small, color = Spec.subText(palette))
            }
        }
    }
}
