package com.lovebrain.app.ui.floating

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.AppConfig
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
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.feature.floating.roundMessages
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.ui.media.PrivateChatLightbox
import com.lovebrain.app.ui.media.normalizeLightboxSummary
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class PanelResizeEdge {
    WIDTH_MIN,
    WIDTH_MAX,
    HEIGHT_CAP
}

internal data class PanelResizeBounds(
    val minWidthPx: Int,
    val maxWidthPx: Int,
    val maxHeightCapPx: Int
)

/** 纯函数：计算本次缩放是否触及宽/高边界，用于在进入边界那一刻触发单次离散轻震。 */
internal fun panelResizeEdge(
    rawWidthPx: Int,
    rawHeightPx: Int,
    verticalResize: Boolean,
    bounds: PanelResizeBounds
): PanelResizeEdge? {
    if (bounds.minWidthPx <= 0 || bounds.maxWidthPx < bounds.minWidthPx) return null
    return when {
        rawWidthPx <= bounds.minWidthPx -> PanelResizeEdge.WIDTH_MIN
        rawWidthPx >= bounds.maxWidthPx -> PanelResizeEdge.WIDTH_MAX
        verticalResize && bounds.maxHeightCapPx > 0 && rawHeightPx >= bounds.maxHeightCapPx ->
            PanelResizeEdge.HEIGHT_CAP
        else -> null
    }
}

internal class PanelResizeBoundaryTracker(
    private val onEdgeChanged: ((PanelResizeEdge?) -> Unit)? = null
) {
    var currentEdge: PanelResizeEdge? = null
        private set

    fun update(nextEdge: PanelResizeEdge?): Boolean {
        val entered = nextEdge != null && nextEdge != currentEdge
        val changed = nextEdge != currentEdge
        currentEdge = nextEdge
        if (changed) onEdgeChanged?.invoke(nextEdge)
        return entered
    }

    fun reset() {
        val changed = currentEdge != null
        currentEdge = null
        if (changed) onEdgeChanged?.invoke(null)
    }
}

internal data class FloatingMediaPreview(
    val mediaKey: String,
    val summary: String?
)

/** 按 [previewMediaKey] 从当前轮消息中反查灯箱预览所需的完整对话摘要，避免悬浮窗点击截屏丢失多行描述。 */
internal fun resolveActiveFloatingMediaPreview(
    previewMediaKey: String?,
    messages: List<CapturedMessage>
): FloatingMediaPreview? {
    val key = previewMediaKey?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val message = messages.lastOrNull { it.mediaKey?.trim() == key } ?: return null
    return FloatingMediaPreview(
        mediaKey = key,
        summary = normalizeLightboxSummary(message.mediaSummary)
    )
}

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
    maxHeightCapPx: () -> Int = { 0 },
    onCaptureScreenshot: () -> Unit = {},
    onUploadImage: () -> Unit = {},
    onPreviewMediaChange: ((String?) -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsState()
    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val copy by rememberUpdatedState(onCopy)
    val releaseInput by rememberUpdatedState(onReleaseInput)
    val captureScreenshot by rememberUpdatedState(onCaptureScreenshot)
    val uploadImage by rememberUpdatedState(onUploadImage)
    val latestOnPreviewMediaChange by rememberUpdatedState(onPreviewMediaChange)
    val debouncer = remember { FloatingPanelDebouncer() }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeVersion by remember { mutableIntStateOf(0) }
    var archiveCelebration by remember { mutableIntStateOf(0) }
    var previewMediaKey by remember(state.activePerson?.id) { mutableStateOf<String?>(null) }
    val activePreview = remember(previewMediaKey, state.round.roundMessages) {
        resolveActiveFloatingMediaPreview(previewMediaKey, state.round.roundMessages)
    }
    LaunchedEffect(previewMediaKey, activePreview) {
        if (previewMediaKey != null && activePreview == null) {
            previewMediaKey = null
        }
    }
    LaunchedEffect(activePreview?.mediaKey) {
        latestOnPreviewMediaChange?.invoke(activePreview?.mediaKey)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnPreviewMediaChange?.invoke(null) }
    }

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
    LaunchedEffect(state.pendingCaptureNotice) {
        val pending = state.pendingCaptureNotice ?: return@LaunchedEffect
        notice = pending
        noticeVersion++
        viewModel.dispatch(FloatingIntent.ConsumeCaptureNotice)
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is FloatingEffect.CopyText -> {
                    LoveBrainHaptics.success(view)
                    copy(effect.text)
                }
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
            val nowMs = SystemClock.uptimeMillis()
            val shouldDispatch = when (intent) {
                is FloatingIntent.UpdatePersistentIntentionDraft -> true
                FloatingIntent.StopGeneration -> {
                    debouncer.tryAcquire(nowMs, isImmediate = true)
                    true
                }
                FloatingIntent.GenerateReply, FloatingIntent.RegenerateReply,
                FloatingIntent.GenerateShare, FloatingIntent.NextRound ->
                    debouncer.tryAcquire(nowMs)
                FloatingIntent.ConfirmAdvisorNote, FloatingIntent.ClearAdvisorNote,
                FloatingIntent.CloseSettings,
                is FloatingIntent.AddManualMessage, is FloatingIntent.SwitchScreen,
                is FloatingIntent.SetEditingAdvisorNote, is FloatingIntent.Settings -> true
                else -> true
            }
            if (!shouldDispatch) return@FloatingPanel
            when (intent) {
                is FloatingIntent.UpdatePersistentIntentionDraft,
                FloatingIntent.AutoSavePersistentIntention -> Unit
                FloatingIntent.ConfirmAdvisorNote, FloatingIntent.ClearAdvisorNote,
                FloatingIntent.GenerateReply, FloatingIntent.RegenerateReply,
                FloatingIntent.GenerateShare, FloatingIntent.StopGeneration,
                FloatingIntent.NextRound, FloatingIntent.CloseSettings,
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
        maxHeightCapPx = maxHeightCapPx,
        onCaptureScreenshot = {
            if (debouncer.tryAcquire(SystemClock.uptimeMillis())) {
                previewMediaKey = null
                releaseInput()
                captureScreenshot()
            }
        },
        onUploadImage = {
            if (debouncer.tryAcquire(SystemClock.uptimeMillis())) {
                previewMediaKey = null
                releaseInput()
                uploadImage()
            }
        },
        previewMediaKey = activePreview?.mediaKey,
        onPreviewMediaDismiss = { previewMediaKey = null },
        onPreviewMediaChange = { key -> previewMediaKey = key },
        onReleaseInput = releaseInput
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
    maxHeightCapPx: () -> Int = { 0 },
    onCaptureScreenshot: () -> Unit = {},
    onUploadImage: () -> Unit = {},
    previewMediaKey: String? = null,
    onPreviewMediaDismiss: () -> Unit = {},
    onPreviewMediaChange: ((String?) -> Unit)? = null,
    onReleaseInput: () -> Unit = {}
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
        val lightboxOpen = previewMediaKey != null
        if (onPreviewMediaChange != null) {
            val latestPreviewChange by rememberUpdatedState(onPreviewMediaChange)
            DisposableEffect(previewMediaKey) {
                latestPreviewChange(previewMediaKey)
                onDispose { latestPreviewChange(null) }
            }
        }
        val panelShape = if (lightboxOpen) RoundedCornerShape(0.dp) else shape
        // 固定高度外壳（真实悬浮窗系统窗口高度恒为 maxHeightCapPx）：无论普通态还是灯箱态均锁死在 capDp 内，
        // 使可见圆角卡片与系统窗口边界 100% 重合（零底部透明死区遮挡微信）；仅在未注入高度上限（capDp == 0.dp）时按内容自适应。
        // 悬浮窗内图片灯箱以非聚焦内联模式（usePopup = false）挂载于顶层 Box，严禁使用 Popup(focusable = true) 抢焦点。
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (capDp > 0.dp) Modifier.height(capDp) else Modifier)
                .then(if (lightboxOpen) Modifier.clipToBounds() else Modifier)
                .testTag(FloatingTags.PANEL_ROOT)
        ) {
            val bodyModifier = if (capDp > 0.dp) Modifier.matchParentSize() else Modifier.fillMaxWidth()
            Box(modifier = bodyModifier) {
                CompositionLocalProvider(LocalPanelSurfaceAlpha provides opacity) {
                    PanelBody(
                        state = state,
                        opacity = opacity,
                        shape = shape,
                        effectiveCapPx = capPx,
                        inputEvents = inputEvents,
                        onIntent = onIntent,
                        onReleaseInput = onReleaseInput,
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
                        notice = notice,
                        onCaptureScreenshot = onCaptureScreenshot,
                        onUploadImage = onUploadImage,
                        onPreviewMediaChange = onPreviewMediaChange
                    )
                }
                LoveBrainCelebration(archiveCelebration, palette.accent, Modifier.matchParentSize().clip(panelShape))
            }
            previewMediaKey?.let { activeKey ->
                val activePreview = remember(activeKey, state.round.roundMessages) {
                    resolveActiveFloatingMediaPreview(activeKey, state.round.roundMessages)
                }
                PrivateChatLightbox(
                    mediaKey = activeKey,
                    summary = activePreview?.summary,
                    onDismiss = onPreviewMediaDismiss,
                    usePopup = false,
                    modifier = Modifier.matchParentSize()
                )
            }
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
    notice: String?,
    onCaptureScreenshot: () -> Unit,
    onUploadImage: () -> Unit = {},
    onPreviewMediaChange: ((String?) -> Unit)?
) {
    val palette = LoveBrainTheme.colors
    val fixedHeight = effectiveCapPx > 0
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    val move by rememberUpdatedState(onMove)
    Column(
        modifier = (if (fixedHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
            .onSizeChanged { panelSize = it }
            .clip(shape)
            .background(panelSurfaceColor(palette.paper, opacity))
            .border(1.dp, panelBorderColor(palette.line, opacity), shape)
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
                    panelBorderColor(palette.textHint, 0.65f),
                    Offset(0f, size.height / 2f),
                    Offset(size.width, size.height / 2f),
                    strokeWidth = PanelDragHandle.slotHeight.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        FloatingPanelHeader142(state, onIntent, onCollapse)
        state.lastError?.let { errorText ->
            val retryIntent = resolveErrorRetryIntent(state)
            PanelErrorNotice(
                text = errorText,
                kind = state.lastErrorKind,
                providerReady = state.providerReady,
                onRetry = retryIntent?.let { intent -> { onIntent(intent) } },
                onOpenAppPage = onOpenAppPage,
                onDismiss = { onIntent(FloatingIntent.DismissError) }
            )
        }
        notice?.let { PanelNotice(it) }
        // 主内容容器：固定高度模式下占满精确剩余高度并透传给 Crossfade 内的各子屏，避免 animateContentSize
        // 在流式出字或图片解码时逐帧改高、硬裁切底栏并触发系统窗口 relayout；无高度上限单测保留紧贴内容。
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (fixedHeight) Modifier.weight(1f) else Modifier.weight(1f, fill = false))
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
            Crossfade(
                targetState = state.screen,
                modifier = if (fixedHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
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
                            state = state,
                            inputEvents = inputEvents,
                            onIntent = onIntent,
                            onOpenAppPage = onOpenAppPage,
                            onReleaseInput = onReleaseInput,
                            onPreviewMediaChange = onPreviewMediaChange,
                            onCaptureScreenshot = onCaptureScreenshot,
                            onUploadImage = onUploadImage,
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
 * 计算缩放手柄拖拽起点的像素高度：
 * 固定高度模式（`effectiveCapPx > 0`）下系统窗口与面板卡片高度恒为 `effectiveCapPx`，直接以它为起点；
 * 无高度上限模式（`effectiveCapPx <= 0`）回落到实测 `panelHeightPx`。
 */
internal fun resolvePanelResizeStartHeight(panelHeightPx: Int, effectiveCapPx: Int): Int {
    val safeCap = effectiveCapPx.coerceAtLeast(0)
    return if (safeCap > 0) safeCap else panelHeightPx.coerceAtLeast(0)
}

/**
 * 紧凑右下角 `//` 缩放手柄（22×34dp），由各子屏底栏最右侧直接收纳。
 * 固定高度模式下拖拽高度起点稳定取 `effectiveCapPx`，避免受旧测量高度滞后影响；无上限单测回落 `panelSize.height`。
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
    val palette = LoveBrainTheme.colors
    val density = LocalDensity.current
    val view = LocalView.current
    val measuredSize by rememberUpdatedState(panelSize)
    val limit by rememberUpdatedState(heightLimit)
    val resize by rememberUpdatedState(onResize)
    val finish by rememberUpdatedState(onResizeEnd)
    var atBoundary by remember { mutableStateOf(false) }
    val boundaryTracker = remember { PanelResizeBoundaryTracker { atBoundary = it != null } }
    val ink by animateColorAsState(
        targetValue = if (atBoundary) palette.accentDeep else panelBorderColor(palette.textHint, 0.85f),
        animationSpec = tween(LoveBrainMotion.PRESS_MS, easing = LoveBrainMotion.StandardEasing),
        label = "resizeHandleInk"
    )
    Box(
        Modifier
            .size(width = 22.dp, height = 34.dp)
            .testTag(FloatingTags.RESIZE)
            .semantics { contentDescription = "拖动调整宽度和最大高度" }
            .pointerInput(density) {
                var start = IntSize.Zero
                var startingLimit = 0
                var displacement = Offset.Zero
                var verticalResize = false
                val bounds = PanelResizeBounds(
                    minWidthPx = AppConfig.PANEL_MIN_W.dp.roundToPx(),
                    maxWidthPx = AppConfig.PANEL_MAX_W.dp.roundToPx(),
                    maxHeightCapPx = 0
                )
                detectDragGestures(
                    onDragStart = {
                        onGestureStart()
                        start = measuredSize
                        startingLimit = resolvePanelResizeStartHeight(start.height, limit)
                        displacement = Offset.Zero
                        verticalResize = false
                        boundaryTracker.reset()
                    },
                    onDragEnd = {
                        boundaryTracker.reset()
                        onGestureEnd()
                        finish()
                    },
                    onDragCancel = {
                        boundaryTracker.reset()
                        onGestureEnd()
                        finish()
                    }
                ) { change, delta ->
                    change.consume()
                    displacement += delta
                    verticalResize = verticalResize || abs(displacement.y) >= viewConfiguration.touchSlop
                    val rawW = (start.width + displacement.x).roundToInt()
                    val rawH = if (verticalResize) (startingLimit + displacement.y).roundToInt() else startingLimit
                    val edge = panelResizeEdge(
                        rawWidthPx = rawW,
                        rawHeightPx = rawH,
                        verticalResize = verticalResize,
                        bounds = bounds.copy(maxHeightCapPx = limit)
                    )
                    // 离散触觉：仅在刚触及宽/高边界那一刻给单次轻震，绝不每像素触发
                    if (boundaryTracker.update(edge)) {
                        LoveBrainHaptics.threshold(view)
                    }
                    resize(rawW, rawH)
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

internal fun resolveErrorRetryIntent(state: FloatingUiState): FloatingIntent? {
    if (state.generating || state.committingRound || !state.providerReady) return null
    return when (state.screen) {
        PanelScreen.RESULTS -> {
            val results = state.round as? RoundState.Results
            when {
                results != null && results.candidates.isNotEmpty() -> FloatingIntent.RegenerateReply
                state.round.roundMessages.isNotEmpty() -> FloatingIntent.GenerateReply
                state.sharePhase == SharePhase.RESULTS -> FloatingIntent.GenerateShare
                else -> null
            }
        }
        PanelScreen.INITIAL ->
            if (state.sharePhase == SharePhase.RESULTS || state.sharePhase == SharePhase.TAGS) {
                FloatingIntent.GenerateShare
            } else {
                null
            }
        PanelScreen.MESSAGES -> if (state.round.roundMessages.isNotEmpty()) FloatingIntent.GenerateReply else null
        PanelScreen.SETTINGS -> null
    }
}

/**
 * 面板顶部的普通提示条：底色与描边随 [LocalPanelSurfaceAlpha] 同步淡出，正文保持满不透明。
 */
@Composable
private fun PanelNotice(text: String) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(MotionTokens.RadiusSm)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .background(panelSurfaceColor(palette.soft, alpha), shape)
            .border(1.dp, panelBorderColor(palette.line, alpha), shape)
            .padding(horizontal = 7.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            Modifier
                .weight(1f)
                .padding(vertical = 4.dp)
                .testTag(FloatingTags.NOTICE),
            style = PanelLabel,
            color = palette.textPrimary
        )
    }
}

/**
 * 错误提示条：按强类型 [ReplyFailureKind] 区分配置 / 网络 / 限流 / 内容类异常，
 * 给出清晰标题、展开详情与「去主应用检查配置」或「重试」其中之一（配置类优先引导去改配置，不并排重试）。
 */
@Composable
private fun PanelErrorNotice(
    text: String,
    kind: ReplyFailureKind?,
    providerReady: Boolean,
    onRetry: (() -> Unit)?,
    onOpenAppPage: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val presentation = remember(text, kind, providerReady) {
        resolvePanelErrorPresentation(text, providerReady, kind)
    }
    var expanded by remember(text) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressScale by panelPressScale(interaction)
    val shape = RoundedCornerShape(MotionTokens.RadiusSm)
    val borderColor = when (presentation.tone) {
        PanelErrorTone.CONFIG -> palette.warning
        else -> palette.error
    }
    val showSettingsCta = presentation.offerProviderSettings
    val showRetryCta = !showSettingsCta && presentation.offerRetry && onRetry != null
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .background(panelSurfaceColor(palette.soft, alpha), shape)
            .border(1.dp, panelBorderColor(borderColor.copy(alpha = 0.55f), alpha), shape)
            .padding(horizontal = 7.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = LbIcons.Info,
                contentDescription = null,
                modifier = Modifier.padding(top = 2.dp).size(14.dp),
                tint = borderColor
            )
            Column(
                Modifier
                    .weight(1f)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = if (expanded) "收起错误详情" else "展开错误详情",
                        onClick = { expanded = !expanded }
                    ),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = presentation.title,
                    style = PanelMicro.copy(fontWeight = FontWeight.SemiBold),
                    color = borderColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = text,
                    Modifier.testTag(FloatingTags.NOTICE_ERROR),
                    style = PanelLabel,
                    color = palette.textPrimary,
                    maxLines = if (expanded) NOTICE_EXPANDED_LINES else NOTICE_COLLAPSED_LINES,
                    overflow = TextOverflow.Ellipsis
                )
                if (!expanded && presentation.hint != null) {
                    Text(
                        text = presentation.hint,
                        style = PanelMicro,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            PanelIconButton(
                LbIcons.Close,
                "关闭提示",
                onDismiss,
                modifier = Modifier.testTag(FloatingTags.NOTICE_ERROR_DISMISS),
                size = 24.dp,
                radius = 8.dp,
                glyph = 13.dp
            )
        }
        if (showSettingsCta || showRetryCta) {
            Row(
                Modifier.fillMaxWidth().padding(top = 3.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showSettingsCta) {
                    PanelAction(
                        label = "去主应用检查配置",
                        onClick = onOpenAppPage,
                        primary = true,
                        height = 24.dp,
                        horizontalPadding = 8.dp
                    )
                } else if (showRetryCta) {
                    PanelAction(
                        label = "重试",
                        onClick = { onRetry?.invoke() },
                        modifier = Modifier.testTag(FloatingTags.NOTICE_RETRY),
                        primary = true,
                        height = 24.dp,
                        horizontalPadding = 10.dp
                    )
                }
            }
        }
    }
}

private const val NOTICE_COLLAPSED_LINES = 2
private const val NOTICE_EXPANDED_LINES = 10
