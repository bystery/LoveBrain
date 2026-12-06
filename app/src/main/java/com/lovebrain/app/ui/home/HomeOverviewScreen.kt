package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState

/** 概览页：封面 → 启动玻璃卡 → 缺项提示 → 双工具条 → 2×2 宫格；只渲染 state 并派发意图。 */
@Composable
fun HomeOverviewScreen(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTags.OVERVIEW)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.paper)
                .verticalScroll(rememberScrollState())
        ) {
            CoverSection(state = state, onIntent = onIntent)
            Column(
                modifier = Modifier.padding(horizontal = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Spacer(Modifier.height(6.dp))
                LaunchCard(state = state, onIntent = onIntent)
                SetupHints(state = state, onIntent = onIntent)
                UtilityBar(state = state, onIntent = onIntent)
                MagazineGrid(state = state, onIntent = onIntent)
                Spacer(Modifier.height(Spacing.md))
            }
        }
        if (state.showOverlayPermissionSheet) {
            OverlayPermissionSheet(onIntent = onIntent)
        }
    }
}

/** 自绘底部浮层：无 Activity token 的 AlertDialog 会崩，且红线明令内弹窗禁用 AlertDialog。 */
@Composable
private fun OverlayPermissionSheet(onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.dark.copy(alpha = 0.4f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onIntent(HomeIntent.DismissPermissionSheet) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .testTag(HomeTags.PERMISSION_SHEET)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(palette.paper)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(start = 16.dp, end = 16.dp, bottom = 21.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.line)
                    .align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(Spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.home7_sheet_overlay_title),
                    style = HomeText.PageTitle,
                    color = palette.dark,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    label = stringResource(R.string.home7_page_close),
                    onClick = { onIntent(HomeIntent.DismissPermissionSheet) },
                    icon = { CloseGlyph() }
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = stringResource(R.string.home7_sheet_overlay_body),
                style = HomeText.Body,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(Spacing.lg))
            PrimaryButton(
                text = stringResource(R.string.home7_sheet_go_settings),
                onClick = { onIntent(HomeIntent.ToggleAssistant) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
