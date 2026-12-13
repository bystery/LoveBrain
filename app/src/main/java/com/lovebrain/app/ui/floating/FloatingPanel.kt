package com.lovebrain.app.ui.floating

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainCelebration
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.ui.knowledge.PersonPortrait
import com.lovebrain.app.util.UsagePricer
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun FloatingPanelRoot(
    viewModel: FloatingWindowViewModel,
    onInputFocusChange: (inputId: String, focused: Boolean) -> Unit,
    onInputIntent: (inputId: String) -> Unit,
    onClearComposeFocus: (() -> Unit) -> Unit,
    onReleaseInput: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    onCollapse: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onGeometryGestureStart: () -> Unit,
    onGeometryGestureEnd: () -> Unit,
    onResize: (Int, Int) -> Unit,
    onResizeEnd: () -> Unit,
    onTemporarilyHide: () -> Unit,
    onCloseWindow: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val copy by rememberUpdatedState(onCopy)
    val releaseInput by rememberUpdatedState(onReleaseInput)
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeVersion by remember { mutableIntStateOf(0) }
    var archiveCelebration by remember { mutableIntStateOf(0) }

    LaunchedEffect(focusManager) {
        onClearComposeFocus { focusManager.clearFocus(force = true) }
    }
    LaunchedEffect(state.screen, state.sharePhase, state.activePerson?.id) {
        releaseInput()
    }
    LaunchedEffect(noticeVersion) {
        if (notice != null) {
            delay(2_500)
            notice = null
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is FloatingEffect.CopyText -> copy(effect.text)
                FloatingEffect.RoundArchived -> {
                    LoveBrainHaptics.success(view)
                    archiveCelebration++
                }
                is FloatingEffect.ShowMessage -> {
                    notice = effect.message
                    noticeVersion++
                }
            }
        }
    }

    FloatingPanel(
        state = state,
        notice = notice,
        inputEvents = PanelInputEvents(onInputIntent, onInputFocusChange),
        onIntent = { intent ->
            when (intent) {
                is FloatingIntent.UpdatePersistentIntentionDraft -> Unit
                FloatingIntent.ConfirmAdvisorNote, FloatingIntent.ClearAdvisorNote,
                FloatingIntent.GenerateReply, FloatingIntent.RegenerateReply,
                FloatingIntent.GenerateShare, FloatingIntent.NextRound,
                FloatingIntent.DiscardRound, FloatingIntent.ConfirmDiscardRound,
                FloatingIntent.CancelDiscardRound, FloatingIntent.CloseSettings,
                FloatingIntent.BackToMessages,
                is FloatingIntent.AddManualMessage, is FloatingIntent.SwitchScreen,
                is FloatingIntent.SetEditingAdvisorNote, is FloatingIntent.Settings ->
                    releaseInput()
                else -> Unit
            }
            viewModel.dispatch(intent)
        },
        onCopy = onCopy,
        onOpenAppPage = onOpenAppPage,
        onCollapse = onCollapse,
        onMove = onMove,
        onGeometryGestureStart = onGeometryGestureStart,
        onGeometryGestureEnd = onGeometryGestureEnd,
        onResize = onResize,
        onResizeEnd = onResizeEnd,
        onTemporarilyHide = onTemporarilyHide,
        onCloseWindow = onCloseWindow,
        archiveCelebration = archiveCelebration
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
    onMove: (Float, Float) -> Unit,
    onGeometryGestureStart: () -> Unit = {},
    onGeometryGestureEnd: () -> Unit = {},
    onResize: (Int, Int) -> Unit,
    onResizeEnd: () -> Unit,
    onTemporarilyHide: () -> Unit,
    onCloseWindow: () -> Unit,
    notice: String? = null,
    archiveCelebration: Int = 0
) {
    LoveBrainTheme(theme = state.theme) {
        val palette = LoveBrainTheme.colors
        val opacity = PanelBackdropOpacity.effectiveAlpha(
            opacityPercentRaw = state.settings.backdropOpacityPercent,
            idleDimmed = false,
            readabilityFloor = false
        )
        val shape = RoundedCornerShape(MotionTokens.RadiusLg)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            var panelSize by remember { mutableStateOf(IntSize.Zero) }
            val heightLimit = constraints.maxHeight
            val move by rememberUpdatedState(onMove)
            Column(
                modifier = Modifier.fillMaxWidth()
                    .onSizeChanged { panelSize = it }
                    .clip(shape)
                    .background(LoveBrainGlass.floatingSurface(palette, opacity))
                    .border(1.dp, palette.line.copy(alpha = 0.75f), shape)
            ) {
                // 整条都是拖动热区：高度取触控下限，把手本身仍是那 3dp 的细线
                Box(
                    Modifier.fillMaxWidth().height(PanelTouch.MIN).testTag(FloatingTags.GRAB)
                        .semantics { contentDescription = "拖动移动悬浮窗" }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { onGeometryGestureStart() },
                                onDragEnd = { onGeometryGestureEnd() },
                                onDragCancel = { onGeometryGestureEnd() }
                            ) { change, displacement ->
                                change.consume()
                                move(displacement.x, displacement.y)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.width(30.dp).height(3.dp).background(palette.ringTrack, CircleShape))
                }
                PanelHeader(state, onIntent, onCollapse)
                state.lastError?.let {
                    PanelNotice(it, isError = true, onDismiss = { onIntent(FloatingIntent.DismissError) })
                }
                notice?.let { PanelNotice(it) }
                Box(Modifier.weight(1f, fill = false).fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 3.dp)) {
                    when (state.screen) {
                        PanelScreen.INITIAL -> FloatingInitialScreen(state, inputEvents, onIntent, onCopy, onOpenAppPage)
                        PanelScreen.MESSAGES -> FloatingMessagesScreen(state, inputEvents, onIntent, onOpenAppPage)
                        PanelScreen.RESULTS -> FloatingResultsScreen(state, onIntent, onOpenAppPage)
                        PanelScreen.SETTINGS -> FloatingSettingsScreen(
                            state, inputEvents, onIntent, onOpenAppPage, onTemporarilyHide, onCloseWindow
                        )
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    PanelResizeHandle(
                        panelSize, heightLimit, onResize, onResizeEnd,
                        onGeometryGestureStart, onGeometryGestureEnd
                    )
                }
            }
            LoveBrainCelebration(archiveCelebration, palette.accent, Modifier.matchParentSize().clip(shape))
        }
    }
}

@Composable
internal fun PanelResizeHandle(
    panelSize: IntSize,
    heightLimit: Int,
    onResize: (Int, Int) -> Unit,
    onResizeEnd: () -> Unit,
    onGestureStart: () -> Unit = {},
    onGestureEnd: () -> Unit = {}
) {
    val ink = LoveBrainTheme.colors.textHint
    val measuredSize by rememberUpdatedState(panelSize)
    val limit by rememberUpdatedState(heightLimit)
    val resize by rememberUpdatedState(onResize)
    val finish by rememberUpdatedState(onResizeEnd)
    // 触控区与画出来的两道斜线分离：宽度取触控下限，高度只留 20dp——
    // 面板最矮 300dp，这格每多 1dp 都是从内容区扣的；斜线仍是右下角那一小块
    Box(
        Modifier.sizeIn(minWidth = PanelTouch.MIN, minHeight = 20.dp)
            .testTag(FloatingTags.RESIZE)
            .semantics { contentDescription = "拖动调整宽度和最大高度" }
            .pointerInput(Unit) {
                var start = IntSize.Zero
                var startingLimit = 0
                var displacement = Offset.Zero
                var verticalResize = false
                detectDragGestures(
                    onDragStart = {
                        onGestureStart()
                        start = measuredSize
                        startingLimit = limit
                        displacement = Offset.Zero
                        verticalResize = false
                    },
                    onDragEnd = { onGestureEnd(); finish() },
                    onDragCancel = { onGestureEnd(); finish() }
                ) { change, delta ->
                    change.consume()
                    displacement += delta
                    verticalResize = verticalResize || abs(displacement.y) >= viewConfiguration.touchSlop
                    val height = if (verticalResize) (startingLimit + displacement.y).roundToInt() else startingLimit
                    resize((start.width + displacement.x).roundToInt(), height)
                }
            },
        contentAlignment = Alignment.BottomEnd
    ) {
        Canvas(Modifier.size(width = 30.dp, height = 20.dp)) {
            for (length in listOf(6.dp.toPx(), 11.dp.toPx())) {
                val endX = size.width - 6.dp.toPx()
                val endY = size.height - 5.dp.toPx()
                drawLine(ink, Offset(endX - length, endY), Offset(endX, endY - length),
                    strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun PanelHeader(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCollapse: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val settings = state.screen == PanelScreen.SETTINGS
    var switchingPerson by remember(state.screen, state.activePerson?.id) { mutableStateOf(false) }
    val person = state.activePerson
    Row(
        Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 8.dp),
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
        if (settings) {
            Text("悬浮窗设置", Modifier.weight(1f), style = PanelButton, color = palette.accentDeep)
        } else {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(MotionTokens.RadiusSm))
                    .clickable(state.people.isNotEmpty(), role = Role.Button, onClickLabel = "切换当前人物") {
                        switchingPerson = !switchingPerson
                    }
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (person != null) {
                    Box(Modifier.size(28.dp).clip(CircleShape)) {
                        PersonPortrait(person.avatarIndex, person.photoPath, Modifier.matchParentSize(), maxEdgePx = 96)
                    }
                }
                Text(person?.name ?: "选择人物", Modifier.weight(1f, fill = false),
                    color = palette.textPrimary, style = PanelButton, maxLines = 1, overflow = TextOverflow.Ellipsis)
                PanelStatus(state)
            }
        }
        PanelIconButton(LbIcons.ChevronDown, "收起悬浮窗", onCollapse, glyph = 20.dp)
    }
    AnimatedVisibility(switchingPerson, enter = LoveBrainMotion.drawerIn, exit = LoveBrainMotion.drawerOut) {
        FloatingPersonSwitcher(
            state.people, person?.id,
            onSelect = {
                switchingPerson = false
                onIntent(FloatingIntent.SelectPerson(it))
            },
            modifier = Modifier.padding(horizontal = 10.dp),
            enabled = switchingPerson
        )
    }
}

@Composable
private fun PanelStatus(state: FloatingUiState) {
    val palette = LoveBrainTheme.colors
    val usage = state.usage
    val measuredAmount = usage?.measuredAmountYuan
    val amount = if (measuredAmount == null) stringResource(R.string.cost_unknown) else UsagePricer.formatYuan(measuredAmount)
    Column(Modifier.padding(end = 2.dp)) {
        Text(amount, color = palette.accentDeep, style = PanelMicro.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
            maxLines = 1, softWrap = false)
        val status = when {
            state.generating -> "生成中"
            state.archivedRoundCount != null -> "已归档 ${state.archivedRoundCount} 轮"
            else -> null
        }
        if (status != null) {
            Text(status, style = PanelMicro, color = palette.textSecondary, maxLines = 1)
        } else if (usage != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.floating_metric_replies, usage.replyCount),
                    style = PanelMicro, color = palette.textSecondary, maxLines = 1)
                Text(stringResource(R.string.floating_metric_memory, usage.memoryCount),
                    style = PanelMicro, color = palette.textSecondary, maxLines = 1)
            }
        }
    }
}

/**
 * 面板顶部的提示条。[isError] 时装的是异常原文（`e.message`），长度完全不可控；
 * 而这一行不滚动也不在滚动区里，一条长错误能把下面的内容区挤没、把「关闭」顶出屏幕。
 * 所以错误条默认折叠到 [NOTICE_COLLAPSED_LINES] 行并省略，点一下展开/收起。
 */
@Composable
private fun PanelNotice(text: String, isError: Boolean = false, onDismiss: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    var expanded by remember(text) { mutableStateOf(!isError) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp)
            .background(palette.soft, RoundedCornerShape(MotionTokens.RadiusSm))
            .padding(horizontal = 7.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            Modifier.weight(1f)
                .then(if (isError) Modifier.clickable { expanded = !expanded } else Modifier)
                .padding(vertical = 4.dp)
                .testTag(if (isError) FloatingTags.NOTICE_ERROR else FloatingTags.NOTICE),
            style = PanelLabel,
            color = if (isError) palette.error else palette.textPrimary,
            maxLines = if (expanded) NOTICE_EXPANDED_LINES else NOTICE_COLLAPSED_LINES,
            overflow = TextOverflow.Ellipsis
        )
        if (onDismiss != null) PanelIconButton(LbIcons.Close, "关闭提示", onDismiss, size = 25.dp)
    }
}

/**
 * 错误条折叠时最多显示的行数。
 * 展开态同样封顶：错误条不在滚动区里，不限行数时一条长错误点开就把「关闭」顶出面板。
 */
private const val NOTICE_COLLAPSED_LINES = 3
private const val NOTICE_EXPANDED_LINES = 10
