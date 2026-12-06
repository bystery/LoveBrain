package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.HomePage

/** 助手四态 → 卡面文案与灯色，集中一处，页面别处不再各判一遍。 */
private class LaunchFace(val title: String, val status: String, val lamp: Color)

@Composable
private fun launchFace(state: HomeUiState): LaunchFace {
    val palette = LoveBrainTheme.colors
    val launch = stringResource(R.string.home7_launch)
    val running = stringResource(R.string.home7_launch_stop)
    val needsSetup = stringResource(R.string.home7_status_needs_setup)
    return when (val assistant = state.assistant) {
        AssistantState.Idle -> LaunchFace(launch, stringResource(R.string.home7_status_idle), palette.textHint)
        AssistantState.Checking -> LaunchFace(stringResource(R.string.home7_launch_cancel), stringResource(R.string.home7_status_checking), palette.warning)
        AssistantState.Running ->
            if (ResolveContext.model(state.providers) == null) LaunchFace(running, needsSetup, palette.warning)
            else LaunchFace(running, stringResource(R.string.home7_status_running), palette.success)
        is AssistantState.Blocked -> when (assistant.reason) {
            AssistantBlocker.OVERLAY_PERMISSION -> LaunchFace(launch, stringResource(R.string.home7_hint_overlay), palette.error)
            AssistantBlocker.SERVICE_FAILURE -> LaunchFace(launch, stringResource(R.string.home7_status_idle), palette.error)
            AssistantBlocker.PROVIDER_CONFIGURATION -> LaunchFace(launch, needsSetup, palette.warning)
        }
    }
}

@Composable
internal fun LaunchCard(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val face = launchFace(state)
    PressScaleBoxScope(
        onClick = { onIntent(HomeIntent.ToggleAssistant) },
        role = Role.Button,
        modifier = Modifier
            .testTag(HomeTags.LAUNCH_CARD)
            .fillMaxWidth()
            .heightIn(min = 90.dp)
            .clip(RoundedCornerShape(37.dp))
            .background(palette.soft)
            .border(1.5.dp, palette.card, RoundedCornerShape(37.dp))
            .semantics { stateDescription = face.status }
    ) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 18.dp)
                .size(80.dp, 83.dp)
                .alpha(0.86f)
        )
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 9.dp)
                .size(105.dp, 73.dp)
                .alpha(0.61f)
        )
        Column(
            modifier = Modifier.padding(horizontal = 110.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(face.title, style = HomeText.LaunchTitle, color = palette.dark, maxLines = 1)
                if (state.assistant == AssistantState.Idle) {
                    Spacer(Modifier.width(7.dp))
                    ArrowBadge()
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusLamp(color = face.lamp)
                Spacer(Modifier.width(5.dp))
                Text(face.status, style = HomeText.Caption.copy(fontWeight = FontWeight.Medium), color = palette.textSecondary)
            }
        }
    }
}

/** Idle 态标题右侧的圆形箭头。 */
@Composable
private fun ArrowBadge() {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(palette.accent, palette.dark))),
        contentAlignment = Alignment.Center
    ) {
        RightArrowGlyph()
    }
}

@Composable
private fun RightArrowGlyph() {
    Canvas(modifier = Modifier.size(14.dp)) {
        val midY = size.height / 2f
        val tipX = size.width - 3.5f
        drawLine(Color.White, Offset(3.5f, midY), Offset(tipX, midY), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(tipX, midY), Offset(tipX - 4f, midY - 4f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(tipX, midY), Offset(tipX - 4f, midY + 4f), strokeWidth = 1.8f, cap = StrokeCap.Round)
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

@Composable
private fun HintBar(text: String, action: String, tag: String, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(palette.warning.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = HomeText.Small, color = palette.warning, modifier = Modifier.weight(1f))
        PressScaleBox(
            onClick = onClick,
            role = Role.Button,
            modifier = Modifier
                .testTag(tag)
                .heightIn(min = 34.dp)
                .padding(horizontal = 4.dp)
        ) {
            Text(action, style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold), color = palette.warning)
        }
    }
}

// ───────────────────────── 双工具条 ─────────────────────────

/** 工具条一格的文案三元组：标题 / 状态词 / 灯色。 */
private class UtilityFace(val title: String, val status: String, val lamp: Color)

@Composable
private fun providerFace(state: HomeUiState): UtilityFace {
    val palette = LoveBrainTheme.colors
    val model = ResolveContext.model(state.providers)
    val provider = state.providers.providers.firstOrNull { it.id == state.providers.activeId }
    return if (model == null) {
        UtilityFace(stringResource(R.string.home7_provider_add_config), stringResource(R.string.home7_provider_pending), palette.warning)
    } else {
        UtilityFace("${provider?.name.orEmpty()} · ${model.modelName}", stringResource(R.string.home7_provider_ready), palette.success)
    }
}

@Composable
private fun captureFace(state: HomeUiState): UtilityFace {
    val palette = LoveBrainTheme.colors
    // 真值只认 effectiveEnabled：requestedEnabled 为真但缺授权/范围时，捕获实际并未生效
    return if (state.capture.effectiveEnabled) {
        UtilityFace(stringResource(R.string.home7_capture_on), stringResource(R.string.home7_capture_enabled), palette.success)
    } else {
        UtilityFace(stringResource(R.string.home7_capture_pick), stringResource(R.string.home7_capture_disabled), palette.textHint)
    }
}

@Composable
internal fun UtilityBar(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(20.dp))
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UtilityButton(
            face = providerFace(state),
            icon = { ProviderGlyph() },
            tag = HomeTags.UTIL_PROVIDERS,
            modifier = Modifier.weight(1f),
            onClick = { onIntent(HomeIntent.Open(HomePage.PROVIDERS)) }
        )
        Box(
            modifier = Modifier
                .height(40.dp)
                .width(1.dp)
                .background(palette.line)
        )
        UtilityButton(
            face = captureFace(state),
            icon = { CaptureGlyph() },
            tag = HomeTags.UTIL_CAPTURE,
            modifier = Modifier.weight(1f),
            onClick = { onIntent(HomeIntent.Open(HomePage.CAPTURE)) }
        )
    }
}

@Composable
private fun UtilityButton(
    face: UtilityFace,
    icon: @Composable () -> Unit,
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
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(25.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.width(9.dp))
            Column {
                Text(face.title, style = HomeText.UtilityTitle, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusLamp(color = face.lamp, modifier = Modifier.size(6.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(face.status, style = HomeText.Caption, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 供应商图标：圆角方块叠两道横线（模型列表）。 */
@Composable
private fun ProviderGlyph() {
    // Canvas 的绘制 lambda 不是 composable，颜色必须在进入前取好
    val accent = LoveBrainTheme.colors.accent
    Canvas(modifier = Modifier.size(25.dp)) {
        drawRoundRect(
            color = accent,
            topLeft = Offset(3f, 3f),
            size = Size(size.width - 6f, size.height - 6f),
            cornerRadius = CornerRadius(6f, 6f),
            style = Stroke(width = 1.6f)
        )
        drawLine(accent, Offset(8f, 10f), Offset(size.width - 8f, 10f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        drawLine(accent, Offset(8f, 15f), Offset(size.width - 8f, 15f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
}

/** 捕获图标：圆点加一段弧（捕捉信号）。 */
@Composable
private fun CaptureGlyph() {
    val accent = LoveBrainTheme.colors.accent
    Canvas(modifier = Modifier.size(25.dp)) {
        val center = Offset(size.width / 2f, size.height * 0.62f)
        drawCircle(accent, radius = 3.2f, center = center)
        drawArc(
            color = accent,
            startAngle = 205f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(center.x - 8.5f, center.y - 8.5f),
            size = Size(17f, 17f),
            style = Stroke(width = 1.6f, cap = StrokeCap.Round)
        )
    }
}
