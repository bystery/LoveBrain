package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.GenerationTimeoutTier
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
import com.lovebrain.app.model.ProviderTab
import java.util.UUID

/** 模型供应商页：列表态挑供应商，编辑态改连接与模型参数。业务状态全在 [HomeUiState]，本页只持有瞬时 UI 状态。 */
@Composable
fun HomeProvidersPage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    when (val editor = state.providerEditor) {
        ProviderEditorState.Closed -> ProviderListContent(state, onIntent)
        is ProviderEditorState.Editing -> ProviderFormContent(state, editor, onIntent)
    }
}

// ───────────────────────── 列表态 ─────────────────────────

/** 就绪 = 有凭据 + 接口地址非空 + 至少一个有名字的模型。 */
private fun ProviderConfig.isReady(): Boolean =
    credentialRef != null && endpoint.isNotBlank() && models.any { it.name.isNotBlank() }

private fun ProviderConfig.currentModelName(): String? =
    models.firstOrNull { it.id == activeModelId }?.name?.takeIf { it.isNotBlank() }

/** 删掉第 [index] 个模型；删的若是当前模型，当前顺延到剩余第一个（调用方保证删后至少剩 1 个）。 */
private fun ProviderConfig.withoutModelAt(index: Int): ProviderConfig {
    val remaining = models.filterIndexed { i, _ -> i != index }
    return copy(
        models = remaining,
        activeModelId = if (remaining.any { it.id == activeModelId }) activeModelId else remaining.first().id
    )
}

@Composable
private fun ProviderListContent(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val current = state.providers.providers.firstOrNull { it.id == state.providers.activeId }
    // CURRENT 只看当前这一家；没设当前时回落到全部，否则用户会被困在一个空 Tab 里
    val visible = if (state.providerTab == ProviderTab.ALL || current == null) state.providers.providers else listOf(current)

    HomeSubPage(
        title = stringResource(R.string.home7_page_providers),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_providers_en),
        footer = {
            PrimaryButton(
                text = stringResource(R.string.provider_add),
                onClick = { onIntent(HomeIntent.EditProvider(null)) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        HeroPanel(
            eyebrow = stringResource(R.string.home7_provider_hero_eyebrow),
            title = current?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home7_provider_hero_title),
            body = current?.currentModelName()?.let { stringResource(R.string.home7_provider_current_model, it) }
                ?: stringResource(R.string.home7_provider_no_model),
            artPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS)
        )
        Spacer(Modifier.height(Spacing.md))
        HomeSegmentTabs(
            options = ProviderTab.entries,
            selected = state.providerTab,
            label = { tab ->
                stringResource(if (tab == ProviderTab.CURRENT) R.string.home7_tab_current else R.string.home7_tab_all)
            },
            onSelect = { onIntent(HomeIntent.SelectProviderTab(it)) }
        )
        Spacer(Modifier.height(Spacing.md))
        if (visible.isEmpty()) {
            ProviderEmptyState()
        } else {
            visible.forEach { provider ->
                ProviderCard(provider = provider, isCurrent = provider.id == state.providers.activeId, onIntent = onIntent)
                Spacer(Modifier.height(Spacing.md))
            }
        }
    }
}

@Composable
private fun ProviderEmptyState() {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .padding(Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ProviderGlyph(Modifier.size(40.dp))
        Spacer(Modifier.height(Spacing.sm))
        Text(stringResource(R.string.home7_provider_empty_title), style = HomeText.CardTitle, color = palette.dark)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(R.string.home7_provider_empty_body),
            style = HomeText.Small,
            color = palette.textSecondary
        )
    }
}

@Composable
private fun ProviderCard(provider: ProviderConfig, isCurrent: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .padding(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProviderGlyph(Modifier.size(34.dp))
            Spacer(Modifier.width(Spacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    provider.name,
                    style = HomeText.Small.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    provider.currentModelName() ?: stringResource(R.string.home7_provider_no_model_short),
                    style = HomeText.Small.copy(fontSize = 11.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(Spacing.sm))
            when {
                isCurrent -> Pill(stringResource(R.string.home7_provider_in_use), TagTone.ACTIVE)
                provider.isReady() -> Pill(stringResource(R.string.home7_provider_configured), TagTone.GOOD)
                else -> Pill(stringResource(R.string.home7_provider_incomplete), TagTone.WARN)
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(
                text = stringResource(R.string.home7_provider_edit),
                onClick = { onIntent(HomeIntent.EditProvider(provider.id)) }
            )
            if (isCurrent) {
                SecondaryButton(
                    text = stringResource(R.string.home7_provider_test),
                    onClick = { onIntent(HomeIntent.VerifyModel(provider.id, provider.activeModelId)) }
                )
            } else {
                PrimaryButton(
                    text = stringResource(R.string.home7_provider_set_current),
                    onClick = { onIntent(HomeIntent.ActivateProvider(provider.id)) },
                    enabled = provider.isReady()
                )
            }
        }
    }
}

/** 供应商自绘图标：圆角方块底 + 三点阵，代替 drawable。 */
@Composable
private fun ProviderGlyph(modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.soft),
        contentAlignment = Alignment.Center
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(3) { Box(Modifier.size(4.dp).clip(CircleShape).background(palette.accent)) }
        }
    }
}

// ───────────────────────── 编辑态 ─────────────────────────

/** [remember] 的 key：换一家供应商编辑时，确认框与明文开关都要复位。 */
private fun editorSessionKey(editor: ProviderEditorState.Editing): List<Any?> = listOf(editor.originalId, editor.draft.id)

@Composable
private fun ProviderFormContent(state: HomeUiState, editor: ProviderEditorState.Editing, onIntent: (HomeIntent) -> Unit) {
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

/** 表单组容器：圆角 13dp 卡 + 组头（左标题 + 右侧小注）。 */
@Composable
private fun FormGroup(title: String, note: String?, content: @Composable () -> Unit) {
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
private fun FieldLabel(text: String) {
    Text(text, style = HomeText.Small, color = LoveBrainTheme.colors.textSecondary)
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
 * 占位串 " " 让 VM 的 `isNotBlank()` 判定为已填，保存时由仓库 `trim()` 落成原密钥。
 */
@Composable
private fun KeyGroup(
    draft: ProviderConfig,
    apiKeyDraft: String,
    keyVisible: Boolean,
    onToggleKeyVisible: () -> Unit,
    onIntent: (HomeIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val keyFilled = apiKeyDraft.isNotBlank()
    FormGroup(
        title = stringResource(R.string.home7_form_group_key),
        note = stringResource(if (keyFilled) R.string.home7_form_key_configured else R.string.home7_form_key_pending)
    ) {
        Spacer(Modifier.height(Spacing.sm))
        LbFieldInput(
            value = apiKeyDraft,
            onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft, it)) },
            placeholder = stringResource(R.string.home7_form_key_placeholder),
            passwordVisible = keyVisible,
            trailingAction = {
                IconButton(
                    label = stringResource(R.string.home7_form_key_toggle),
                    onClick = onToggleKeyVisible,
                    icon = { KeyVisibilityGlyph(visible = keyVisible) }
                )
            }
        )
        Spacer(Modifier.height(Spacing.xs))
        // 标签与复选框合并成整行可点：控件自身不带 onClick，避免出现两个可点目标
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                value = keyFilled,
                role = Role.Checkbox,
                onValueChange = { onIntent(HomeIntent.UpdateProviderDraft(draft, if (it) " " else "")) }
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = keyFilled, onCheckedChange = null)
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.home7_form_key_filled), style = HomeText.Small, color = palette.textSecondary)
        }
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
private fun ModelsGroup(state: HomeUiState, editor: ProviderEditorState.Editing, onIntent: (HomeIntent) -> Unit) {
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

