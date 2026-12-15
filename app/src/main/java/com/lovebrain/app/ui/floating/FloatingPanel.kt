package com.lovebrain.app.ui.floating

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainCelebration
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.feature.floating.FloatingEffect
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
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
    onCloseWindow: () -> Unit,
    maxHeightCapPx: () -> Int = { 0 }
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
                FloatingIntent.CloseSettings,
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
        archiveCelebration = archiveCelebration,
        maxHeightCapPx = maxHeightCapPx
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
    archiveCelebration: Int = 0,
    maxHeightCapPx: () -> Int = { 0 }
) {
    LoveBrainTheme(theme = state.theme) {
        val palette = LoveBrainTheme.colors
        val density = LocalDensity.current
        val capPx = maxHeightCapPx().coerceAtLeast(0)
        val capDp = with(density) { capPx.toDp() }
        val opacity = PanelBackdropOpacity.effectiveAlpha(
            opacityPercentRaw = state.settings.backdropOpacityPercent,
            idleDimmed = false,
            readabilityFloor = false
        )
        val shape = RoundedCornerShape(PANEL_RADIUS_XL)
        // 自适应高度外壳：严禁对根容器使用 fillMaxSize()；内容少时紧贴内容，内容多时封顶在 maxHeightCapPx 内部滚动。
        // matchParentSize 仅覆盖已测量的外壳区域用于庆祝层，不撑开根容器。
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (capDp > 0.dp) Modifier.heightIn(max = capDp) else Modifier)
                .testTag(FloatingTags.PANEL_ROOT)
        ) {
            CompositionLocalProvider(LocalPanelSurfaceAlpha provides opacity) {
                PanelBody(
                    state = state,
                    opacity = opacity,
                    shape = shape,
                    effectiveCapPx = capPx,
                    inputEvents = inputEvents,
                    onIntent = onIntent,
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
                    notice = notice
                )
            }
            LoveBrainCelebration(archiveCelebration, palette.accent, Modifier.matchParentSize().clip(shape))
        }
    }
}

@Composable
private fun PanelBody(
    state: FloatingUiState,
    opacity: Float,
    shape: RoundedCornerShape,
    effectiveCapPx: Int,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    onCollapse: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onGeometryGestureStart: () -> Unit,
    onGeometryGestureEnd: () -> Unit,
    onResize: (Int, Int) -> Unit,
    onResizeEnd: () -> Unit,
    onTemporarilyHide: () -> Unit,
    onCloseWindow: () -> Unit,
    notice: String?
) {
    val palette = LoveBrainTheme.colors
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    val move by rememberUpdatedState(onMove)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { panelSize = it }
            .clip(shape)
            .background(palette.paper.copy(alpha = opacity))
            .border(1.dp, palette.line.copy(alpha = 0.5f), shape)
            .padding(start = 10.dp, end = 10.dp, bottom = 6.dp)
    ) {
        // 顶部极细贴顶拖动手柄（8dp）：整条热区可竖向拖动移动悬浮窗，中央 28×2.5dp 细槽。
        Box(
            Modifier
                .fillMaxWidth()
                .height(PanelDragHandle.height)
                .testTag(FloatingTags.GRAB)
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
            contentAlignment = Alignment.TopCenter
        ) {
            Canvas(
                Modifier
                    .padding(top = PanelDragHandle.slotTop)
                    .size(width = PanelDragHandle.slotWidth, height = PanelDragHandle.slotHeight)
            ) {
                drawLine(
                    palette.textHint.copy(alpha = 0.55f),
                    Offset(0f, size.height / 2f),
                    Offset(size.width, size.height / 2f),
                    strokeWidth = PanelDragHandle.slotHeight.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        FloatingPanelHeader142(state, onIntent, onCollapse)
        state.lastError?.let {
            PanelNotice(it, isError = true, onDismiss = { onIntent(FloatingIntent.DismissError) })
        }
        notice?.let { PanelNotice(it) }
        // 自适应主内容容器：weight(1f, fill = false) 在上限内紧贴内容高度，超出封顶时由子屏内部滚动；
        // 内层配合 clipToBounds + animateContentSize + Crossfade，切屏平滑交叉淡入淡出且高度柔和过渡。
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(top = 2.dp)
                .clipToBounds()
        ) {
            val resizeHandleSlot: @Composable () -> Unit = {
                PanelResizeHandle(
                    panelSize = panelSize,
                    heightLimit = effectiveCapPx,
                    onResize = onResize,
                    onResizeEnd = onResizeEnd,
                    onGestureStart = onGeometryGestureStart,
                    onGestureEnd = onGeometryGestureEnd
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = tween(
                            durationMillis = LoveBrainMotion.SELECTION_MS,
                            easing = LoveBrainMotion.StandardEasing
                        ),
                        label = "floatingScreenContentSize"
                    )
            ) {
                Crossfade(
                    targetState = state.screen,
                    animationSpec = tween(
                        durationMillis = LoveBrainMotion.SELECTION_MS,
                        easing = LoveBrainMotion.StandardEasing
                    ),
                    label = "floatingScreenCrossfade"
                ) { screen ->
                    when (screen) {
                        PanelScreen.SETTINGS ->
                            FloatingSettingsScreen(
                                state, inputEvents, onIntent, onOpenAppPage, onTemporarilyHide, onCloseWindow,
                                resizeHandle = resizeHandleSlot
                            )
                        PanelScreen.INITIAL ->
                            FloatingInitialScreen(
                                state, inputEvents, onIntent, onCopy, onOpenAppPage,
                                resizeHandle = resizeHandleSlot
                            )
                        PanelScreen.MESSAGES ->
                            FloatingMessagesScreen(
                                state, inputEvents, onIntent, onOpenAppPage,
                                resizeHandle = resizeHandleSlot
                            )
                        PanelScreen.RESULTS ->
                            FloatingResultsScreen(
                                state, onIntent, onOpenAppPage,
                                resizeHandle = resizeHandleSlot
                            )
                    }
                }
            }
        }
    }
}

/**
 * 顶部贴边极细拖动手柄（`panel-grab-zone`）：8dp 高热区，中央 28×2.5dp 圆头细槽。
 * ⚠ 待真机验证：8dp 热区单手拖动的手感（单测的 `performTouchInput` 不等价于真机触摸分发）。
 */
internal object PanelDragHandle {
    val height: Dp = 8.dp
    val slotTop: Dp = 2.dp
    val slotWidth: Dp = 28.dp
    val slotHeight: Dp = 2.5.dp
}

/** 面板外壳圆角。 */
private val PANEL_RADIUS_XL = 24.dp

/**
 * 紧凑右下角 `//` 缩放手柄（22×34dp），由各子屏底栏最右侧直接收纳。
 * 拖拽高度起点取 `minOf(measuredSize.height, effectiveCap)`：即使当前内容较短，
 * 向上拉也能立刻以实际高度为基准压矮面板、触发内部滚动。
 */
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
    Box(
        Modifier
            .size(width = 22.dp, height = 34.dp)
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
                        startingLimit = when {
                            start.height > 0 && limit > 0 -> minOf(start.height, limit)
                            else -> maxOf(start.height, limit)
                        }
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
        Canvas(Modifier.size(width = 18.dp, height = 16.dp)) {
            val endX = size.width - 4.dp.toPx()
            val endY = size.height - 5.dp.toPx()
            for (length in listOf(5.dp.toPx(), 9.dp.toPx())) {
                drawLine(
                    ink,
                    Offset(endX - length, endY),
                    Offset(endX, endY - length),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * 面板顶部的提示条。[isError] 时装的是异常原文（`e.message`），长度完全不可控；
 * 错误条默认折叠到 [NOTICE_COLLAPSED_LINES] 行并省略，点一下展开/收起。
 * 底色跟随 [LocalPanelSurfaceAlpha]：外框多透，提示条就多透，不留一块实心补丁。
 */
@Composable
private fun PanelNotice(text: String, isError: Boolean = false, onDismiss: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    var expanded by remember(text) { mutableStateOf(!isError) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .background(palette.soft.copy(alpha = alpha), RoundedCornerShape(MotionTokens.RadiusSm))
            .padding(horizontal = 7.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            Modifier
                .weight(1f)
                .then(if (isError) Modifier.clickable { expanded = !expanded } else Modifier)
                .padding(vertical = 4.dp)
                .testTag(if (isError) FloatingTags.NOTICE_ERROR else FloatingTags.NOTICE),
            style = PanelLabel,
            color = if (isError) palette.error else palette.textPrimary,
            maxLines = if (expanded) NOTICE_EXPANDED_LINES else NOTICE_COLLAPSED_LINES,
            overflow = TextOverflow.Ellipsis
        )
        if (onDismiss != null) {
            PanelIconButton(LbIcons.Close, "关闭提示", onDismiss, size = 25.dp, radius = 8.dp, glyph = 14.dp)
        }
    }
}

private const val NOTICE_COLLAPSED_LINES = 3
private const val NOTICE_EXPANDED_LINES = 10
