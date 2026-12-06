package com.lovebrain.app.ui.floating

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@Composable
fun FloatingPanelRoot(
    viewModel: FloatingWindowViewModel,
    onInputFocusChange: (inputId: String, focused: Boolean) -> Unit,
    onInputIntent: (inputId: String) -> Unit,
    onClearComposeFocus: (() -> Unit) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    onCollapse: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val focusManager = LocalFocusManager.current
    val copy by rememberUpdatedState(onCopy)
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(focusManager) {
        onClearComposeFocus { focusManager.clearFocus(force = true) }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is FloatingEffect.CopyText -> {
                    notice = null
                    copy(effect.text)
                }
                is FloatingEffect.ShowMessage -> {
                    notice = effect.message
                    delay(2_500)
                    notice = null
                }
            }
        }
    }

    FloatingPanel(
        state = state,
        notice = notice,
        inputEvents = PanelInputEvents(onInputIntent, onInputFocusChange),
        onIntent = viewModel::dispatch,
        onCopy = onCopy,
        onOpenAppPage = onOpenAppPage,
        onCollapse = onCollapse
    )
}

@Composable
internal fun FloatingPanel(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    onCollapse: () -> Unit,
    notice: String? = null
) {
    LoveBrainTheme(theme = state.theme) {
        val palette = LoveBrainTheme.colors
        val opacity = PanelBackdropOpacity.effectiveAlpha(
            opacityPercentRaw = state.settings.backdropOpacityPercent,
            idleDimmed = false,
            readabilityFloor = false
        )
        var dragDistance by remember { mutableFloatStateOf(0f) }
        var dragging by remember { mutableStateOf(false) }
        val rebound = remember { Animatable(0f) }
        LaunchedEffect(dragging, dragDistance) {
            if (dragging) {
                rebound.snapTo(dragDistance)
            } else {
                rebound.snapTo(dragDistance)
                rebound.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                dragDistance = 0f
            }
        }
        val shape = RoundedCornerShape(MotionTokens.RadiusLg)

        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val distance = if (dragging) dragDistance else rebound.value
                        val progress = (distance / 180.dp.toPx()).coerceIn(0f, 1f)
                        translationY = distance
                        scaleX = 1f - 0.035f * progress
                        scaleY = scaleX
                        alpha = 1f - 0.2f * progress
                    }
                    .clip(shape)
                    .background(palette.paper.copy(alpha = opacity))
                    .padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md, top = GrabHeight),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                PanelHeader(state, onIntent, onCollapse)
                state.lastError?.let {
                    PanelNotice(it, isError = true, onDismiss = { onIntent(FloatingIntent.DismissError) })
                }
                notice?.let { PanelNotice(it) }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (state.screen) {
                        PanelScreen.INITIAL -> FloatingInitialScreen(state, inputEvents, onIntent, onCopy, onOpenAppPage)
                        PanelScreen.MESSAGES -> FloatingMessagesScreen(state, inputEvents, onIntent, onOpenAppPage)
                        PanelScreen.RESULTS -> FloatingResultsScreen(state, onIntent, onCopy, onOpenAppPage)
                        PanelScreen.SETTINGS -> FloatingSettingsScreen(state, inputEvents, onIntent, onOpenAppPage)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(GrabHeight)
                    .testTag(FloatingTags.GRAB)
                    .semantics { contentDescription = "向下拖动收起" }
                    .panelCollapseDrag(
                        onDistance = { distance ->
                            dragging = true
                            dragDistance = distance
                        },
                        onFinish = { shouldCollapse ->
                            dragging = false
                            if (shouldCollapse) onCollapse()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.width(34.dp).height(4.dp)
                        .background(if (dragging) palette.accent else palette.line, CircleShape)
                )
            }
        }
    }
}

private val GrabHeight = 24.dp

@Composable
private fun PanelHeader(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCollapse: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val settings = state.screen == PanelScreen.SETTINGS
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (settings) "悬浮窗设置" else state.activePerson?.name ?: "LoveBrain 军师",
                style = LoveBrainText.Subtitle,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!settings) {
                Text(
                    when (state.screen) {
                        PanelScreen.MESSAGES -> "本轮对话"
                        PanelScreen.RESULTS -> "候选回复"
                        else -> state.activePerson?.phase?.wireValue ?: "未关联人物"
                    },
                    style = LoveBrainText.Caption,
                    color = palette.textSecondary
                )
            }
        }
        PanelAction(if (settings) "返回" else "设置", onClick = {
            onIntent(if (settings) FloatingIntent.CloseSettings else FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
        })
        PanelAction("收起", onClick = onCollapse)
    }
}

@Composable
private fun PanelNotice(text: String, isError: Boolean = false, onDismiss: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        Modifier.fillMaxWidth().background(palette.soft, RoundedCornerShape(MotionTokens.RadiusSm))
            .padding(horizontal = Spacing.sm)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            Modifier.weight(1f).padding(vertical = Spacing.xs),
            style = LoveBrainText.Caption,
            color = if (isError) palette.error else palette.textPrimary
        )
        if (onDismiss != null) PanelAction("关闭提示", onClick = onDismiss)
    }
}
