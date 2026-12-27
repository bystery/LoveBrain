package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderTab
import com.lovebrain.app.ui.home.HomeSpec as Spec

/** 模型供应商页：列表态挑供应商，编辑态改连接与模型参数。业务状态全在 [HomeUiState]，本页只持有瞬时 UI 状态。 */
@Composable
fun HomeProvidersPage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    when (val editor = state.providerEditor) {
        ProviderEditorState.Closed -> ProviderListContent(state, onIntent)
        is ProviderEditorState.Editing -> ProviderFormContent(state, editor, onIntent)
    }
}

/**
 * 加密存储降级警示：Keystore 不可用时 API Key 只活在进程内存，不提示的话用户只会看到
 * 「明明填过 Key，重开应用后却显示未配置完整」。列表态与编辑态都要给出——填 Key 的那一刻最需要知道。
 * 字色见 [storageDegradedColours]（`error` 原色与 `subText` 在这层红底上都不达 AA）。
 */
@Composable
internal fun StorageDegradedBanner(modifier: Modifier = Modifier, tag: String) {
    val colours = storageDegradedColours(LoveBrainTheme.colors)
    val shape = RoundedCornerShape(Spec.HINT_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(tag)
            .clip(shape)
            .background(colours.background)
            .border(1.dp, colours.border, shape)
            .padding(horizontal = Spec.HINT_HORIZONTAL, vertical = Spec.HINT_VERTICAL + 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            stringResource(R.string.home7_provider_storage_degraded_title),
            style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold),
            color = colours.title
        )
        Text(
            stringResource(R.string.home7_provider_storage_degraded_body),
            style = HomeText.Small,
            color = colours.body
        )
    }
}

// ───────────────────────── 列表态 ─────────────────────────

/** 就绪 = 有凭据 + 接口地址非空 + 至少一个有名字的模型。 */
private fun ProviderConfig.isReady(): Boolean =
    credentialRef != null && endpoint.isNotBlank() && models.any { it.name.isNotBlank() }

private fun ProviderConfig.currentModelName(): String? =
    models.firstOrNull { it.id == activeModelId }?.name?.takeIf { it.isNotBlank() }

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
            // 资源串自带全角加号前缀，而线框图标已经承担了这个语义：显示时去掉字面加号，免得画出两个
            PrimaryButton(
                text = stringResource(R.string.provider_add).removePrefix("＋ "),
                onClick = { onIntent(HomeIntent.EditProvider(null)) },
                modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
                icon = LbIcons.HomePlus
            )
        }
    ) {
        HeroPanel(
            eyebrow = stringResource(R.string.home7_provider_hero_eyebrow),
            title = current?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.home7_provider_hero_title),
            body = current?.currentModelName()?.let { stringResource(R.string.home7_provider_current_model, it) }
                ?: stringResource(R.string.home7_provider_no_model),
            artPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS),
            modifier = Modifier.padding(bottom = Spec.HERO_BOTTOM)
        )
        if (state.providers.storageDegraded) {
            StorageDegradedBanner(
                Modifier.padding(bottom = Spec.HERO_BOTTOM),
                tag = HomeTags.STORAGE_DEGRADED
            )
        }
        HomeSegmentTabs(
            options = ProviderTab.entries,
            selected = state.providerTab,
            label = { tab ->
                stringResource(if (tab == ProviderTab.CURRENT) R.string.home7_tab_current else R.string.home7_tab_all)
            },
            onSelect = { onIntent(HomeIntent.SelectProviderTab(it)) },
            modifier = Modifier.padding(bottom = Spec.SEG_BUTTON_BOTTOM)
        )
        if (visible.isEmpty()) {
            ProviderEmptyState()
        } else {
            // 卡片间距由卡自身底边距承担
            visible.forEach { provider ->
                ProviderCard(
                    provider = provider,
                    isCurrent = provider.id == state.providers.activeId,
                    checking = provider.activeModelId in state.verifyingModelIds,
                    onIntent = onIntent
                )
            }
        }
    }
}

@Composable
private fun ProviderEmptyState() {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 7.dp, bottom = 7.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .padding(horizontal = 12.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconBox(LbIcons.Plug, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(Spec.ROW_BOTTOM))
        Text(stringResource(R.string.home7_provider_empty_title), style = HomeText.CardTitle, color = Spec.stateText(palette))
        Spacer(Modifier.height(3.dp))
        Text(
            stringResource(R.string.home7_provider_empty_body),
            style = HomeText.Small,
            color = Spec.subText(palette)
        )
    }
}

/**
 * 供应商卡：图标底座 + 名称/当前模型 + 状态标签，下接操作行。
 * @param checking 这家当前模型的「测试连接」在途中：按钮禁用并在旁给出状态。
 */
@Composable
private fun ProviderCard(provider: ProviderConfig, isCurrent: Boolean, checking: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spec.CARD_INNER_BOTTOM)
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .padding(Spec.CARD_INNER_PADDING)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spec.PERSON_FACE_GAP)) {
            IconBox(LbIcons.Plug)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    provider.name,
                    style = HomeText.PageTitle.copy(fontSize = 18.sp, lineHeight = 24.sp),
                    color = Spec.stateText(palette),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    provider.currentModelName() ?: stringResource(R.string.home7_provider_no_model_short),
                    style = HomeText.Caption,
                    color = Spec.subText(palette),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            when {
                isCurrent -> Pill(stringResource(R.string.home7_provider_in_use), TagTone.ACTIVE)
                provider.isReady() -> Pill(stringResource(R.string.home7_provider_configured), TagTone.GOOD)
                else -> Pill(stringResource(R.string.home7_provider_incomplete), TagTone.WARN)
            }
        }
        Row(
            modifier = Modifier.padding(top = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SecondaryButton(
                text = stringResource(R.string.home7_provider_edit),
                onClick = { onIntent(HomeIntent.EditProvider(provider.id)) },
                icon = LbIcons.HomeEdit,
                small = true
            )
            if (isCurrent) {
                SecondaryButton(
                    text = stringResource(R.string.home7_provider_test),
                    onClick = { onIntent(HomeIntent.VerifyProviderModel(provider.id, provider.activeModelId)) },
                    enabled = !checking,
                    icon = LbIcons.Refresh,
                    small = true
                )
                // 检测中在按钮旁给出状态，按钮禁用本身不足以说明原因（与表单内测连同一口径）
                if (checking) {
                    Text(
                        stringResource(R.string.home7_status_checking),
                        style = HomeText.Small,
                        color = Spec.subText(palette),
                        modifier = Modifier.testTag(HomeTags.VERIFY_LOADING)
                    )
                }
            } else {
                PrimaryButton(
                    text = stringResource(R.string.home7_provider_set_current),
                    onClick = {
                        LoveBrainHaptics.threshold(haptics)
                        onIntent(HomeIntent.ActivateProvider(provider.id))
                    },
                    enabled = provider.isReady(),
                    small = true
                )
            }
        }
    }
}
