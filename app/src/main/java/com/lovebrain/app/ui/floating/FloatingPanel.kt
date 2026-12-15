package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.runtime.snapshotFlow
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
        archiveCelebration = archiveCelebration
    )
}

/**
 * 非 SETTINGS 态的三页横滑骨架：0=INITIAL、1=MESSAGES、2=RESULTS。
 * SETTINGS 不进 pager（顶栏变标题、无左右滑语义），由外面的分支单独承载。
 */
private val PANEL_PAGER_SCREENS = listOf(PanelScreen.INITIAL, PanelScreen.MESSAGES, PanelScreen.RESULTS)

/** pager 页号 ↔ [PanelScreen] 的唯一映射口；SETTINGS 落不进三页里，按 0 保底（调用侧已先分流）。 */
internal fun panelScreenToPagerPage(screen: PanelScreen): Int =
    PANEL_PAGER_SCREENS.indexOf(screen).coerceAtLeast(0)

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
        // Phase 7 面板外壳：24dp 圆角、paper × 透明度、line@50% 描边。
        // 内边距收紧：左右 10 / 底 8（旧版 16 / 12）；顶部内边距为 0——那段由 10dp 极细拖动手柄占进布局。
        val shape = RoundedCornerShape(PANEL_RADIUS_XL)
        // 全窗统一透明体系（方案 A）：浓度读数从根部经 CompositionLocal 供进全树，
        // 按钮 / 输入框 / 卡片 / 提示条 / 渐隐带的大面积底全部读这一颗跟外框一起淡。
        // 庆祝层叠在面板内容之上、铺满同一块圆角：matchParentSize 是 BoxScope 的成员扩展，
        // 必须有 Box 作接收者，所以用它包住主体与庆祝层。
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalPanelSurfaceAlpha provides opacity) {
                PanelBody(
                    state, opacity, shape, inputEvents, onIntent, onCopy, onOpenAppPage, onCollapse,
                    onMove, onGeometryGestureStart, onGeometryGestureEnd, onResize, onResizeEnd,
                    onTemporarilyHide, onCloseWindow, notice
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        var panelSize by remember { mutableStateOf(IntSize.Zero) }
        val heightLimit = constraints.maxHeight
        val move by rememberUpdatedState(onMove)
        Column(
            modifier = Modifier.fillMaxSize()
                .onSizeChanged { panelSize = it }
                .clip(shape)
                .background(palette.paper.copy(alpha = opacity))
                .border(1.dp, palette.line.copy(alpha = 0.5f), shape)
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
        ) {
            // Phase 7 顶部 10dp 极细拖动手柄（`panel-grab-zone`）：整条都是热区，竖向拖动移动悬浮窗；
            // 可见的只有中央那 3dp 圆头细槽。手势按轴分家：这里只认竖向拖窗，横向归下面的统计条。
            Box(
                Modifier.fillMaxWidth().height(PanelDragHandle.height).testTag(FloatingTags.GRAB)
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
                    Modifier.padding(top = PanelDragHandle.slotTop)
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
            // Phase 7 单行 36dp 紧凑顶栏：⚙️ | 横滑花费统计 | ⌄。
            // 统计条是手柄的兄弟层：它的横向换组手势长在它自己那颗粒子上（文件头「手势归属」），
            // 竖向事件不进 pager 也不进手柄——与 142 `DragHandle.content` 同构的手势分家。
            FloatingPanelHeader142(state, onIntent, onCollapse)
            state.lastError?.let {
                PanelNotice(it, isError = true, onDismiss = { onIntent(FloatingIntent.DismissError) })
            }
            notice?.let { PanelNotice(it) }
            // 主内容区：吃掉拖动手柄、顶栏、提示条之外的全部剩余高度——窗口高固定，
            // 这一块就是每屏各自那块有界区域，屏内自己滚动；内容再多也顶不改窗口尺寸。
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 3.dp)) {
                if (state.screen == PanelScreen.SETTINGS) {
                    FloatingSettingsScreen(
                        state, inputEvents, onIntent, onOpenAppPage, onTemporarilyHide, onCloseWindow
                    )
                } else {
                    FloatingPanelPager(state, inputEvents, onIntent, onCopy, onOpenAppPage)
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                PanelResizeHandle(
                    panelSize, heightLimit, onResize, onResizeEnd,
                    onGeometryGestureStart, onGeometryGestureEnd
                )
            }
        }
    }
}

/**
 * Phase 7 三态左右滑动骨架：0=INITIAL / 1=MESSAGES / 2=RESULTS。
 * - 外部 `state.screen` 变化 → `animateScrollToPage` 同步过去；
 * - 用户滑到新页（`targetPage` 变化）→ 发既有的 [FloatingIntent.SwitchScreen]，由 ViewModel 归位；
 * - 回声由 `rememberUpdatedState` 的最新 screen 挡住：自己发出去的意图回到 state 后，
 *   `screen == currentScreen` 成立，不再二次派发。
 *
 * offscreen 页按 pager 默认即组合即销毁：屏内的滚动位置不跨页保留——骨架阶段不额外保活，
 * Wave 2 接 ViewModel 时若需要「滑过去内容原样还在」，再由状态层持有各屏滚动锚点。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FloatingPanelPager(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = panelScreenToPagerPage(state.screen),
        pageCount = { PANEL_PAGER_SCREENS.size }
    )
    val currentScreen by rememberUpdatedState(state.screen)
    LaunchedEffect(state.screen) {
        val target = panelScreenToPagerPage(state.screen)
        if (pagerState.targetPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.targetPage }.collect { target ->
            val screen = PANEL_PAGER_SCREENS[target]
            if (screen != currentScreen) {
                onIntent(FloatingIntent.SwitchScreen(screen))
            }
        }
    }
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.testTag(PanelPagerTags.ROOT)
    ) { page ->
        Box(Modifier.fillMaxSize()) {
            when (PANEL_PAGER_SCREENS[page]) {
                PanelScreen.INITIAL ->
                    FloatingInitialScreen(state, inputEvents, onIntent, onCopy, onOpenAppPage)
                PanelScreen.MESSAGES ->
                    FloatingMessagesScreen(state, inputEvents, onIntent, onOpenAppPage)
                PanelScreen.RESULTS ->
                    FloatingResultsScreen(state, onIntent, onOpenAppPage)
                PanelScreen.SETTINGS -> Unit
            }
        }
    }
}

/** 三态横滑骨架的测试锚点。 */
internal object PanelPagerTags {
    const val ROOT = "panel_pager_root"
}

/**
 * Phase 7 顶部拖动手柄（`panel-grab-zone`）：10dp 高的极细热区，整条可拖动移动悬浮窗。
 * 可见的只有中央 30×3dp 的圆头细槽（[slotTop] 留出上方空白，与参考稿 `.panel-grab-zone i` 同构）。
 * ⚠ 待真机验证：10dp 热区单手拖动的手感（单测的 `performTouchInput` 不等价于真机触摸分发）。
 */
internal object PanelDragHandle {
    val height: Dp = 10.dp
    val slotTop: Dp = 3.dp
    val slotWidth: Dp = 30.dp
    val slotHeight: Dp = 3.dp
}

/** 面板外壳圆角：Phase 7 `radius-lg`（与 142 `RadiusXl` 同值；142 token 已被主题色替换一并摘除）。 */
private val PANEL_RADIUS_XL = 24.dp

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
 * 底色跟随 [LocalPanelSurfaceAlpha]：外框多透，提示条就多透，不留一块实心补丁。
 */
@Composable
private fun PanelNotice(text: String, isError: Boolean = false, onDismiss: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    var expanded by remember(text) { mutableStateOf(!isError) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp)
            .background(palette.soft.copy(alpha = alpha), RoundedCornerShape(MotionTokens.RadiusSm))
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
