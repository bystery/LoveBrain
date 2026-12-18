package com.lovebrain.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.CaptureConfirmSheetMode
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeSheetMode
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.ui.home.HomeSpec as Spec
/**
 * 概览页：封面 → 启动玻璃卡 → 缺项提示 → 双工具条 → 2×2 宫格；只渲染 state 并派发意图。
 *
 * 整页底色是 `wall` 而非 `paper`：封面底部渐变正是融进 `wall`，二者同色才没有那条生硬的水平切线。
 * 玻璃卡半透的 `card` 叠在 `wall` 上才透出墙色。
 */
@Composable
fun HomeOverviewScreen(
    state: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    onStatusBarDarkIconsChange: (Boolean) -> Unit = {}
) {
    val palette = LoveBrainTheme.colors
    val scroll = rememberScrollState()
    val reportStatusIcons by rememberUpdatedState(onStatusBarDarkIconsChange)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Spec.pageBackground(palette))
            .testTag(HomeTags.OVERVIEW)
    ) {
        val contentWidth = minOf(maxWidth, Spec.COVER_MAX_WIDTH)
        val topInset = homeTopInset()
        val coverHeight = maxOf(Spec.COVER_HEIGHT, contentWidth * 0.63f) + topInset
        val scrollDistance = with(LocalDensity.current) { scroll.value.toDp() }
        val fadeStart = coverHeight * 0.77f
        val fade = ((scrollDistance + topInset * 0.5f - fadeStart) / (coverHeight - fadeStart)).coerceIn(0f, 1f)
        val statusColor = lerp(palette.dark, Spec.pageBackground(palette), fade)
        val childOpen = state.page != HomePage.OVERVIEW || state.hasOpenModal
        val statusSurface = if (childOpen) palette.dark.copy(alpha = Spec.VEIL_ALPHA).compositeOver(statusColor) else statusColor
        val darkIcons = statusSurface.luminance() > 0.179f
        LaunchedEffect(darkIcons) { reportStatusIcons(darkIcons) }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = contentWidth)
                .fillMaxSize()
                .verticalScroll(scroll, enabled = !childOpen)
        ) {
            CoverSection(state = state, onIntent = onIntent, height = coverHeight)
            Column(
                modifier = Modifier
                    // 启动卡上压封面，封面羽化的底缘藏在卡后
                    .offset(y = -Spec.LAYER_OVERLAP)
                    .padding(horizontal = Spec.LAYER_HORIZONTAL),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                LaunchCard(state = state, onIntent = onIntent)
                SetupHints(state = state, onIntent = onIntent)
                UtilityBar(state = state, onIntent = onIntent)
                MagazineGrid(state = state, onIntent = onIntent)
                // 上压了 22dp，底部要多还回同量，最后一张卡才不会被内容区裁掉
                Spacer(Modifier.height(Spacing.md + Spec.LAYER_OVERLAP))
            }
        }
        Spacer(
            Modifier.fillMaxWidth().height(topInset * 1.5f)
                .background(Brush.verticalGradient(0f to statusColor.copy(alpha = (1f - fade) * 0.84f), 1f to Color.Transparent))
        )
        AnimatedContent(
            targetState = state.activeSheet,
            transitionSpec = { (LoveBrainMotion.sheetIn togetherWith LoveBrainMotion.sheetOut).using(null) },
            label = "home sheet"
        ) { sheet ->
            when (sheet) {
                HomeSheetMode.None -> Unit
                HomeSheetMode.OverlayPermission -> OverlayPermissionSheet(onIntent = onIntent)
                is HomeSheetMode.CaptureConfirm -> CaptureConfirmSheet(
                    mode = sheet.mode,
                    onIntent = onIntent
                )
            }
        }
    }
}

/**
 * 自绘底部浮层通用骨架：遮罩通顶，纸色圆角大底板 + 顶部把手条 + 关闭钮。
 * 无 Activity token 的 AlertDialog 会崩，且内弹窗禁用 AlertDialog。
 */
@Composable
private fun HomeBottomSheet(
    title: String,
    tag: String,
    onDismiss: () -> Unit,
    body: @Composable () -> Unit,
    actions: @Composable () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            // 与二级页浮层同一层遮罩，透明度统一由 HomeSpec 给出
            .background(palette.dark.copy(alpha = Spec.VEIL_ALPHA))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .testTag(tag)
                .widthIn(max = Spec.SHEET_MAX_WIDTH)
                .fillMaxWidth()
                .clip(shape)
                .background(palette.paper)
                .border(1.dp, LoveBrainGlass.BorderGlass, shape)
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
                    text = title,
                    style = HomeText.PageTitle,
                    color = palette.dark,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    label = stringResource(R.string.home7_page_close),
                    onClick = onDismiss,
                    icon = LbIcons.Close
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            body()
            Spacer(Modifier.height(Spacing.lg))
            actions()
        }
    }
}

@Composable
private fun OverlayPermissionSheet(onIntent: (HomeIntent) -> Unit) {
    HomeBottomSheet(
        title = stringResource(R.string.home7_sheet_overlay_title),
        tag = HomeTags.PERMISSION_SHEET,
        onDismiss = { onIntent(HomeIntent.DismissSheet) },
        body = {
            Text(
                text = stringResource(R.string.home7_sheet_overlay_body),
                style = HomeText.Small,
                color = Spec.subText(LoveBrainTheme.colors),
                modifier = Modifier.padding(end = 37.dp)
            )
        },
        actions = {
            PrimaryButton(
                text = stringResource(R.string.home7_sheet_go_settings),
                onClick = { onIntent(HomeIntent.OpenOverlaySettings) },
                haptic = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    )
}

/**
 * 首页「截屏采集」原地轻量确认弹层：
 * - 未开启态：2–3 句说明平时零监控与按需截取一帧；「暂不开启」/「同意并开启」；
 * - 已开启态：说明关闭后悬浮窗切回图片上传；「保持开启」/「确认关闭」。
 */
@Composable
private fun CaptureConfirmSheet(
    mode: CaptureConfirmSheetMode,
    onIntent: (HomeIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val title = stringResource(
        if (mode == CaptureConfirmSheetMode.ENABLE) R.string.home7_capture_sheet_enable_title
        else R.string.home7_capture_sheet_disable_title
    )
    val body = stringResource(
        if (mode == CaptureConfirmSheetMode.ENABLE) R.string.home7_capture_sheet_enable_body
        else R.string.home7_capture_sheet_disable_body
    )
    HomeBottomSheet(
        title = title,
        tag = HomeTags.CONSENT_PANEL,
        onDismiss = { onIntent(HomeIntent.DismissSheet) },
        body = {
            Text(
                text = body,
                style = HomeText.Small,
                color = Spec.subText(palette),
                modifier = Modifier.padding(end = 24.dp)
            )
        },
        actions = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                if (mode == CaptureConfirmSheetMode.ENABLE) {
                    SecondaryButton(
                        text = stringResource(R.string.home7_capture_sheet_enable_cancel),
                        onClick = { onIntent(HomeIntent.DismissSheet) },
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryButton(
                        text = stringResource(R.string.home7_capture_sheet_enable_confirm),
                        onClick = { onIntent(HomeIntent.ConfirmCaptureAction) },
                        haptic = true,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    SecondaryButton(
                        text = stringResource(R.string.home7_capture_sheet_disable_cancel),
                        onClick = { onIntent(HomeIntent.DismissSheet) },
                        modifier = Modifier.weight(1f)
                    )
                    PrimaryButton(
                        text = stringResource(R.string.home7_capture_sheet_disable_confirm),
                        onClick = { onIntent(HomeIntent.ConfirmCaptureAction) },
                        haptic = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    )
}
