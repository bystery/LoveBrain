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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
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
            // `.dk.dwide{width:100%;margin-top:9px}`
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
            // `.dcard{margin-bottom:9px}`：卡距由卡自带
            visible.forEach { provider ->
                ProviderCard(provider = provider, isCurrent = provider.id == state.providers.activeId, onIntent = onIntent)
            }
        }
    }
}

@Composable
private fun ProviderEmptyState() {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Column(
        // `.dempty{padding:24px 12px;text-align:center;margin:7px 0}`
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

/** 供应商卡（原型 `.dcard`）：图标底座 + 名称/当前模型 + 状态标签，下接操作行。 */
@Composable
private fun ProviderCard(provider: ProviderConfig, isCurrent: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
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
        // `.dperson{gap:11px}`；`.copy strong{font:550 18px var(--serif)}`、`small{margin-top:4px}`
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
        // `.dactions{gap:7px;margin-top:11px}`；`.dsmallbtn{font-size:10px;min-height:30px}`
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
                    icon = LbIcons.Refresh,
                    small = true
                )
            } else {
                PrimaryButton(
                    text = stringResource(R.string.home7_provider_set_current),
                    onClick = { onIntent(HomeIntent.ActivateProvider(provider.id)) },
                    enabled = provider.isReady(),
                    small = true
                )
            }
        }
    }
}
