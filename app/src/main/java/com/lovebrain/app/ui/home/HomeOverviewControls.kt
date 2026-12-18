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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainCelebration
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.ui.home.HomeSpec as Spec
/** 助手四态 → 卡面文案与灯色，集中一处，页面别处不再各判一遍。 */
private class LaunchFace(val title: String, val status: String, val lamp: Color)

@Composable
private fun launchFace(state: HomeUiState): LaunchFace {
    val running = stringResource(R.string.home7_launch_stop)
    val needsSetup = stringResource(R.string.home7_status_needs_setup)
    return when (val assistant = state.assistant) {
        AssistantState.Idle -> LaunchFace(stringResource(R.string.home7_launch), stringResource(R.string.home7_status_idle), Spec.Lamp.GRAY)
        AssistantState.Checking -> LaunchFace(stringResource(R.string.home7_launch_cancel), stringResource(R.string.home7_status_checking), Spec.Lamp.AMBER)
        AssistantState.Running ->
            if (ResolveContext.model(state.providers) == null) LaunchFace(running, needsSetup, Spec.Lamp.AMBER)
            else LaunchFace(running, stringResource(R.string.home7_status_running), Spec.Lamp.GREEN)
        is AssistantState.Blocked -> when (assistant.reason) {
            AssistantBlocker.OVERLAY_PERMISSION -> LaunchFace(stringResource(R.string.home7_launch), stringResource(R.string.home7_hint_overlay), Spec.Lamp.GRAY)
            AssistantBlocker.SERVICE_FAILURE -> LaunchFace(stringResource(R.string.home7_launch), stringResource(R.string.home7_status_idle), Spec.Lamp.GRAY)
            AssistantBlocker.PROVIDER_CONFIGURATION -> LaunchFace(stringResource(R.string.home7_launch), needsSetup, Spec.Lamp.AMBER)
        }
    }
}

/**
 * 启动情感助手大胶囊卡：37dp 圆角玻璃底 + 1.5dp 白边 + 2dp 柔光环，
 * 左棋子饰物、右花枝，中央衬线标题 + 渐变圆形右箭头（Idle 态）+ 状态灯与状态词。
 */
@Composable
internal fun LaunchCard(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val face = launchFace(state)
    val idle = state.assistant == AssistantState.Idle
    val shape = RoundedCornerShape(Spec.LAUNCH_RADIUS)
    var celebration by remember { mutableIntStateOf(0) }
    val needsProvider = ResolveContext.model(state.providers) == null
    PressScaleBoxScope(
        onClick = {
            // 启动/停止助手属关键确认，走 PressScaleBoxScope 单次 confirm 轻震（不叠双震）；
            // 庆祝粒子仅在 Idle 启动时触发，取消或停止时不放庆祝动效。
            if (state.assistant == AssistantState.Idle) celebration++
            onIntent(HomeIntent.ToggleAssistant)
        },
        role = Role.Button,
        haptic = true,
        modifier = Modifier
            .testTag(HomeTags.LAUNCH_CARD)
            .fillMaxWidth()
            .heightIn(min = Spec.LAUNCH_MIN_HEIGHT)
            .clip(shape)
            .background(Spec.glassFill(palette))
            .border(Spec.LAUNCH_BORDER, Spec.LAUNCH_BORDER_COLOR, shape)
            // 内高光画在边框之内、内容之下，仅提亮上沿
            .drawBehind {
                drawLine(
                    color = LoveBrainGlass.InnerHighlight,
                    start = Offset(Spec.LAUNCH_RADIUS.toPx(), Spec.LAUNCH_BORDER.toPx()),
                    end = Offset(size.width - Spec.LAUNCH_RADIUS.toPx(), Spec.LAUNCH_BORDER.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .semantics { stateDescription = face.status }
    ) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = Spec.LAUNCH_ORNAMENT_LEFT)
                .size(Spec.LAUNCH_ORNAMENT_SIZE)
                // 径向羽化让饰物边缘融进卡面
                .feather {
                    Brush.radialGradient(
                        0.27f to Color.Black,
                        0.75f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = size.maxDimension * 0.5f
                    )
                }
                .alpha(Spec.LAUNCH_ORNAMENT_ALPHA)
        )
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(Spec.LAUNCH_SPRIG_WIDTH, Spec.LAUNCH_SPRIG_HEIGHT)
                .feather {
                    Brush.radialGradient(
                        0.42f to Color.Black,
                        0.74f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = size.maxDimension * 0.5f
                    )
                }
                .alpha(Spec.LAUNCH_SPRIG_ALPHA)
        )
        LoveBrainCelebration(celebration, palette.accent, Modifier.matchParentSize().clip(shape))
        // 文案块水平居中于整卡，饰物作为独立图层压在其下
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spec.LAUNCH_PADDING_VERTICAL),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(face.title, style = HomeText.LaunchTitle, color = palette.dark, maxLines = 1)
                if (idle) {
                    Spacer(Modifier.width(Spec.LAUNCH_TITLE_GAP))
                    ArrowBadge()
                }
            }
            Spacer(Modifier.height(Spec.LAUNCH_STATUS_TOP))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusLamp(color = face.lamp, size = Spec.LAUNCH_LAMP)
                Spacer(Modifier.width(Spec.LAUNCH_STATUS_GAP))
                Text(
                    text = face.status,
                    style = HomeText.State,
                    color = Spec.stateText(palette),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // 没有供应商时给一条就地可点的引导；主卡点击行为不变，避免抢走「检查权限/启动」的语义
            if (needsProvider) {
                Spacer(Modifier.height(4.dp))
                PressScaleBox(
                    onClick = { onIntent(HomeIntent.Open(HomePage.PROVIDERS)) },
                    role = Role.Button,
                    modifier = Modifier
                        .testTag(HomeTags.LAUNCH_GUIDE)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home7_go_configure),
                        style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold),
                        // 与缺项提示条同一支暖色字：warning 原色在卡面上只有约 3.1:1
                        color = hintColours(palette).ink
                    )
                }
            }
        }
    }
}

/** Idle 态标题右侧的圆形箭头：accent→dark 渐变，层次靠浅色描边（全仓已去硬件阴影）。 */
@Composable
private fun ArrowBadge() {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .size(Spec.LAUNCH_ARROW_SIZE)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(palette.accent, palette.dark)))
            .border(1.dp, Color.White.copy(alpha = 0.60f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        HomeIcon(LbIcons.ChevronRight, tint = Spec.ON_ACTION, modifier = Modifier.size(Spec.LAUNCH_ARROW_ICON))
    }
}

// ───────────────────────── 缺项提示条 ─────────────────────────

@Composable
internal fun SetupHints(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    if (!state.capture.permissions.overlayGranted) {
        HintBar(
            text = stringResource(R.string.home7_hint_overlay),
            action = stringResource(R.string.home7_go_authorize),
            tag = HomeTags.HINT_OVERLAY
        ) { onIntent(HomeIntent.ToggleAssistant) }
    }
    if (ResolveContext.model(state.providers) == null) {
        HintBar(
            text = stringResource(R.string.home7_hint_provider),
            action = stringResource(R.string.home7_go_configure),
            tag = HomeTags.HINT_PROVIDER
        ) { onIntent(HomeIntent.Open(HomePage.PROVIDERS)) }
    }
}

/**
 * 缺项提示条：暖色底 + 1dp 边框，右端是文字动作。字色见 [hintColours]。
 * 底色是半透明的 `warning@14%`，没有自己的不透明承托，实际透出整页底色 [Spec.pageBackground]（`wall`）。
 */
@Composable
private fun HintBar(text: String, action: String, tag: String, onClick: () -> Unit) {
    val colours = hintColours(LoveBrainTheme.colors)
    val shape = RoundedCornerShape(Spec.HINT_RADIUS)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colours.background)
            .border(1.dp, colours.border, shape)
            .padding(horizontal = Spec.HINT_HORIZONTAL, vertical = Spec.HINT_VERTICAL),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = HomeText.Small, color = colours.ink, modifier = Modifier.weight(1f))
        PressScaleBox(
            onClick = onClick,
            role = Role.Button,
            modifier = Modifier
                .testTag(tag)
                .heightIn(min = 34.dp)
                .padding(horizontal = 4.dp)
        ) {
            Text(action, style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold), color = colours.ink)
        }
    }
}

// ───────────────────────── 双工具条 ─────────────────────────

/** 状态灯语义色枚举（纯 JVM 可测）。 */
internal enum class HomeLampTone { GREEN, AMBER, GRAY }

/** 工具条一格的展示快照（标题 / 状态词 / 灯色，纯 JVM 可测）。 */
internal data class UtilityFace(val title: String, val status: String, val lamp: HomeLampTone)

/** 截屏采集卡片展示态：真值只认 effectiveEnabled，杜绝缺无障碍或未同意时的假开启。 */
internal fun captureUtilityFace(captureEnabled: Boolean): UtilityFace =
    if (captureEnabled) {
        UtilityFace("截屏采集", "已开启", HomeLampTone.GREEN)
    } else {
        UtilityFace("截屏采集", "未开启", HomeLampTone.GRAY)
    }

@Composable
private fun providerFace(state: HomeUiState): UtilityFace {
    val model = ResolveContext.model(state.providers)
    val provider = state.providers.providers.firstOrNull { it.id == state.providers.activeId }
    return if (model == null) {
        UtilityFace(stringResource(R.string.home7_provider_add_config), stringResource(R.string.home7_provider_pending), HomeLampTone.AMBER)
    } else {
        UtilityFace("${provider?.name.orEmpty()} · ${model.modelName}", stringResource(R.string.home7_provider_ready), HomeLampTone.GREEN)
    }
}

@Composable
private fun captureFace(state: HomeUiState): UtilityFace {
    val raw = captureUtilityFace(state.capture.effectiveEnabled)
    return raw.copy(
        title = stringResource(R.string.home7_capture_pick),
        status = stringResource(
            if (state.capture.effectiveEnabled) R.string.home7_capture_enabled else R.string.home7_capture_disabled
        )
    )
}

private fun HomeLampTone.toColor(): Color = when (this) {
    HomeLampTone.GREEN -> Spec.Lamp.GREEN
    HomeLampTone.AMBER -> Spec.Lamp.AMBER
    HomeLampTone.GRAY -> Spec.Lamp.GRAY
}

/** 双工具条：20dp 圆角玻璃条，内含线框图标 + 标题 + 状态灯/状态词，中间细分割线。 */
@Composable
internal fun UtilityBar(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.UTILITY_RADIUS)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Spec.glassFill(palette))
            .border(1.dp, Spec.GLASS_EDGE, shape)
            // 内高光画在内容之下、边框之内，仅提亮上沿
            .drawBehind {
                drawLine(
                    color = LoveBrainGlass.InnerHighlight.copy(alpha = Spec.UTILITY_HIGHLIGHT_ALPHA),
                    start = Offset(Spec.UTILITY_RADIUS.toPx(), 1.dp.toPx()),
                    end = Offset(size.width - Spec.UTILITY_RADIUS.toPx(), 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .padding(Spec.UTILITY_PADDING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UtilityButton(
            face = providerFace(state),
            icon = LbIcons.Plug,
            tag = HomeTags.UTIL_PROVIDERS,
            modifier = Modifier.weight(1f),
            onClick = { onIntent(HomeIntent.Open(HomePage.PROVIDERS)) }
        )
        Box(
            modifier = Modifier
                .height(Spec.UTILITY_DIVIDER_HEIGHT)
                .width(1.dp)
                .background(palette.accent.copy(alpha = 0.34f))
        )
        UtilityButton(
            face = captureFace(state),
            icon = LbIcons.Capture,
            tag = HomeTags.UTIL_CAPTURE,
            modifier = Modifier.weight(1f),
            onClick = { onIntent(HomeIntent.OpenCaptureConfirm) }
        )
    }
}

@Composable
private fun UtilityButton(
    face: UtilityFace,
    icon: ImageVector,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .testTag(tag)
            .heightIn(min = Spec.UTILITY_BUTTON_HEIGHT)
            .padding(horizontal = Spec.UTILITY_BUTTON_PADDING_H, vertical = Spec.UTILITY_BUTTON_PADDING_V)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeIcon(icon, tint = palette.action, modifier = Modifier.size(Spec.UTILITY_ICON))
            Spacer(Modifier.width(Spec.UTILITY_GAP))
            Column {
                Text(face.title, style = Spec.UTILITY_TITLE, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusLamp(color = face.lamp.toColor(), size = Spec.UTILITY_LAMP)
                    Spacer(Modifier.width(Spec.UTILITY_STATE_GAP))
                    Text(face.status, style = HomeText.State, color = Spec.stateText(palette), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
