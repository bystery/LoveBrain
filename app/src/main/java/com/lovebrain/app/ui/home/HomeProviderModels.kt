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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainMotion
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

/** 表单组容器：13dp 圆角玻璃渐变 + 组头（线框图标 + 标题 + 右侧英文小注）。 */
@Composable
internal fun FormGroup(icon: ImageVector, title: String, note: String?, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.FORM_GROUP_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spec.FORM_GROUP_BOTTOM)
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.65f), palette.card.copy(alpha = 0.33f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .padding(Spec.FORM_GROUP_PADDING)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = Spec.FIELD_MARGIN),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HomeIcon(icon, tint = palette.action, modifier = Modifier.size(15.dp))
                Text(title, style = Spec.FORM_HEADING, color = Spec.stateText(palette))
            }
            note?.let { Text(it, style = HomeText.PageEyebrow.copy(fontSize = 9.sp, lineHeight = 12.sp), color = Spec.cardSubText(palette), maxLines = 1) }
        }
        content()
    }
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, style = HomeText.Small, color = Spec.subText(LoveBrainTheme.colors))
}

@Composable
internal fun ModelsGroup(
    state: HomeUiState,
    editor: ProviderEditorState.Editing,
    enabled: Boolean,
    onIntent: (HomeIntent) -> Unit
) {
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
                    checking = model.id in state.verifyingModelIds,
                    enabled = enabled,
                    onIntent = onIntent
                )
            }
        }
        SecondaryButton(
            text = stringResource(R.string.home7_form_add_model),
            onClick = { onIntent(HomeIntent.UpdateProviderDraft(draft.copy(models = draft.models + ModelConfig(id = ModelId("model_${UUID.randomUUID()}"), name = "")))) },
            enabled = enabled,
            icon = LbIcons.HomePlus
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
    enabled: Boolean,
    onIntent: (HomeIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val isActive = model.id == draft.activeModelId
    val submit: (ProviderConfig) -> Unit = { onIntent(HomeIntent.UpdateProviderDraft(it)) }
    val unitShape = RoundedCornerShape(Spec.MODEL_UNIT_RADIUS)
    val unitBorderColor by animateColorAsState(
        targetValue = if (isActive) palette.accent.copy(alpha = 0.55f) else palette.line.copy(alpha = 0.37f),
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "modelUnitBorder"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spec.MODEL_UNIT_TOP)
            .clip(unitShape)
            .background(palette.card.copy(alpha = 0.30f))
            .border(1.dp, unitBorderColor, unitShape)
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
                enabled = enabled && draft.models.size > 1,
                icon = LbIcons.HomeTrash
            )
        }
        Spacer(Modifier.height(Spec.FIELD_MARGIN))
        FieldLabel(stringResource(R.string.home7_form_model_name))
        Spacer(Modifier.height(Spec.FIELD_GAP))
        LbFieldInput(
            value = model.name,
            onValueChange = { submit(draft.copy(models = draft.models.mapIndexed { i, m -> if (i == index) m.copy(name = it) else m })) },
            placeholder = stringResource(R.string.home7_form_model_hint),
            enabled = enabled
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(top = Spec.MODEL_OPTS_TOP, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(Spec.MODEL_OPTS_GAP)
        ) {
            // 语义挂在整段文字上（文字自身可点、可选中）；padding 落在内层 Box 上以免命中链被 clickable 截断
            PressScaleBox(
                onClick = { submit(draft.copy(activeModelId = model.id)) },
                enabled = enabled,
                role = Role.RadioButton,
                haptic = !isActive,
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(Spec.BUTTON_RADIUS))
                    .semantics { this[SemanticsProperties.Selected] = isActive }
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HomeRadio(selected = isActive)
                        Spacer(Modifier.width(Spec.FIELD_GAP))
                        Text(stringResource(R.string.home7_form_model_set_active), style = HomeText.Small, color = Spec.stateText(palette))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = stringResource(if (model.verified) R.string.home7_form_connection_retest else R.string.home7_form_connection_test),
                onClick = { onIntent(HomeIntent.VerifyDraftModel(model.id)) },
                enabled = !checking && enabled,
                small = true
            )
            // 检测中在同一行给出状态，按钮禁用本身不足以说明原因
            if (checking) {
                Spacer(Modifier.width(Spec.FIELD_MARGIN))
                Text(
                    stringResource(R.string.home7_status_checking),
                    style = HomeText.Small,
                    color = Spec.subText(palette),
                    modifier = Modifier.testTag(HomeTags.VERIFY_LOADING)
                )
            }
        }
    }
}
