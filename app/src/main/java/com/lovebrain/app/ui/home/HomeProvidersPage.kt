package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.feature.home.ProviderEditorState
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderTab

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
