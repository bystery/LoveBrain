package com.lovebrain.app.ui.floating

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainElevation
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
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
                    .shadow(LoveBrainElevation.FloatingPanel, shape, clip = false)
                    .clip(shape)
                    .background(LoveBrainGlass.floatingSurface(palette, opacity))
                    .border(1.dp, palette.line.copy(alpha = 0.75f), shape)
                    .padding(bottom = 10.dp)
            ) {
                Box(Modifier.fillMaxWidth().height(GrabHeight), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.width(30.dp).height(3.dp)
                            .background(if (dragging) palette.accent else palette.ringTrack, CircleShape)
                    )
                }
                PanelHeader(state, onIntent, onCollapse)
                state.lastError?.let {
                    PanelNotice(it, isError = true, onDismiss = { onIntent(FloatingIntent.DismissError) })
                }
                notice?.let { PanelNotice(it) }
                Box(Modifier.weight(1f).fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 3.dp)) {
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
                    )
            )
        }
    }
}

private val GrabHeight = 12.dp

@Composable
private fun PanelHeader(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCollapse: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val settings = state.screen == PanelScreen.SETTINGS
    Row(
        Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PanelIconButton(
            if (settings) LbIcons.FloatingBack else LbIcons.Gear,
            if (settings) "返回" else "设置",
            onClick = {
                onIntent(if (settings) FloatingIntent.CloseSettings else FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
            }
        )
        Box(Modifier.weight(1f).height(26.dp), contentAlignment = Alignment.Center) {
            if (settings) Text("悬浮窗设置", style = PanelButton, color = palette.accentDeep)
            else PanelMetrics(state)
        }
        PanelIconButton(LbIcons.ChevronDown, "向下收起", onCollapse, glyph = 20.dp)
    }
}

@Composable
private fun PanelMetrics(state: FloatingUiState) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Black, 0.91f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
            .horizontalScroll(scroll).padding(end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 未加载或未计费一律「—」：null 是未知，绝不能画成 ¥0.00
        val usage = state.usage
        val amount = usage?.measuredAmountYuan
        MetricChip(
            if (amount == null) stringResource(R.string.cost_unknown)
            else AMOUNT_FORMAT.format(amount)
        )
        if (usage != null) {
            MetricChip(stringResource(R.string.floating_metric_replies, usage.replyCount))
            MetricChip(stringResource(R.string.floating_metric_memory, usage.memoryCount))
        }
        val rounds = state.archivedRoundCount
        when {
            rounds != null -> MetricChip("已归档 ${rounds} 轮")
            state.activePerson != null -> MetricChip("归档轮数读取中")
            else -> MetricChip("未关联人物")
        }
        if (rounds != null) {
            MetricChip("已归档 ${state.archivedCandidateCount} 条候选")
        }
    }
}

// U+00A5（货币符号）是标点而非文案，资源表没有带占位符的金额格式串；写码位转义，免得被编码链路改写
private const val AMOUNT_FORMAT = "\u00A5%.2f"

@Composable
private fun MetricChip(label: String) {
    val palette = LoveBrainTheme.colors
    Text(
        label,
        Modifier.background(palette.soft, CircleShape).padding(horizontal = 7.dp, vertical = 3.dp),
        style = PanelMicro.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS, fontWeight = FontWeight.Medium),
        color = palette.accentDeep,
        maxLines = 1,
        softWrap = false
    )
}

@Composable
private fun PanelNotice(text: String, isError: Boolean = false, onDismiss: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp)
            .background(palette.soft, RoundedCornerShape(MotionTokens.RadiusSm))
            .padding(horizontal = 7.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            Modifier.weight(1f).padding(vertical = 4.dp),
            style = PanelLabel,
            color = if (isError) palette.error else palette.textPrimary
        )
        if (onDismiss != null) PanelIconButton(LbIcons.Close, "关闭提示", onDismiss, size = 25.dp)
    }
}
