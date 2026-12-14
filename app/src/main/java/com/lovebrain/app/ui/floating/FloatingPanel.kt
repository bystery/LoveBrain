package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.designsystem.FloatingTokens142
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainCelebration
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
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
        // v1.4.2 面板外壳：24dp 圆角、SurfaceBase × 透明度、Border@50% 描边，左右 16 / 底 12 的内边距。
        // 顶部内边距为 0——那一段由拖动带自己占进布局（见下面 DragBand）。
        val shape = RoundedCornerShape(FloatingTokens142.RadiusXl)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            var panelSize by remember { mutableStateOf(IntSize.Zero) }
            val heightLimit = constraints.maxHeight
            val move by rememberUpdatedState(onMove)
            Column(
                modifier = Modifier.fillMaxSize()
                    .onSizeChanged { panelSize = it }
                    .clip(shape)
                    .background(FloatingTokens142.SurfaceBase.copy(alpha = opacity))
                    .border(1.dp, FloatingTokens142.Border.copy(alpha = 0.5f), shape)
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            ) {
                // 整条都是拖动热区：带子自己占位，高度取触控下限；可见的仍是那 4dp 的细槽。
                // 142 的带子只有 20dp，这里热区取 max(20dp, PanelTouch.MIN)——可视不变，摸得到的那一截加厚。
                Box(
                    Modifier.fillMaxWidth().height(DragBand.height).testTag(FloatingTags.GRAB)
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
                    contentAlignment = Alignment.TopStart
                ) {
                    // 142 的 4dp 槽位上绘制一行统计文字；横向手势归子层，竖向仍归外层拖动带。
                    Box(
                        Modifier.offset(y = DragBand.overhangAbove).fillMaxWidth().height(DragBand.slot)
                            .testTag(STAT_SLOT)
                    ) {
                        FloatingUsageStatBar142(
                            state.usageStat.toUsageStatFields(),
                            Modifier.fillMaxWidth().height(DragBand.slot),
                            onGeometryGestureStart,
                            onGeometryGestureEnd
                        )
                    }
                }
                FloatingPanelHeader142(state, onIntent, onCollapse)
                state.lastError?.let {
                    PanelNotice(it, isError = true, onDismiss = { onIntent(FloatingIntent.DismissError) })
                }
                notice?.let { PanelNotice(it) }
                // 主内容区：吃掉拖动带、页头、提示条之外的全部剩余高度——窗口高固定，
                // 这一块就是每屏各自那块有界区域，屏内自己滚动；内容再多也顶不改窗口尺寸。
                Box(Modifier.weight(1f).fillMaxWidth().padding(top = 3.dp)) {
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

/**
 * 顶部拖动带的三轴（142 `ui/panel/DragHandle.kt` 的 `DragBand`）。
 * - [slot]：可见的细槽；
 * - [overhangAbove]：槽之上那一段空白；
 * - [height]：容器真实占位 = 命中高度。142 是 12 + 4 + 4 = 20dp；这里再与触控下限取大，
 *   可视位置一寸不动，热区加厚到 [PanelTouch.MIN]。
 */
private object DragBand {
    val overhangAbove = 12.dp
    val slot = 4.dp
    val height: Dp = maxOf(20.dp, PanelTouch.MIN)
}

/**
 * 拖动带里那只 4dp 细槽的测试锚点。放在本文件（private）：`FloatingComponents.kt` 的
 * `FloatingTags` 归别的改动包所有，统计条（需求 ①）接入时再迁过去。
 */
private const val STAT_SLOT = "floating_stat_slot"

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
