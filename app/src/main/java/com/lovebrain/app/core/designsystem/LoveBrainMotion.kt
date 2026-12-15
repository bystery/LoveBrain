package com.lovebrain.app.core.designsystem

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Compose 通过宿主的动画时钟应用系统比例。原生窗口与一次性特效共用同一平台设置。 */
object LoveBrainMotion {
    val StandardEasing: Easing = FastOutSlowInEasing

    const val PRESS_MS = 120
    const val SELECTION_MS = 200
    const val TRANSITION_MS = 220
    const val COMPONENT_MS = 240
    const val EXIT_MS = 180
    const val SCALE_PRESS = 0.96f
    const val DEFAULT_DURATION_SCALE = 1f

    fun durationScale(context: android.content.Context): Float {
        val raw = android.provider.Settings.Global.getFloat(
            context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            DEFAULT_DURATION_SCALE
        )
        return if (raw > 0f && raw.isFinite()) raw else 0f
    }

    fun <T> snappySpring(): FiniteAnimationSpec<T> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    fun <T> pressReleaseSpring(): FiniteAnimationSpec<T> =
        spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)

    fun <T> press(pressed: Boolean): FiniteAnimationSpec<T> =
        if (pressed) snappySpring() else pressReleaseSpring()

    fun <T> bounce(): FiniteAnimationSpec<T> =
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)

    val drawerIn: EnterTransition
        get() = fadeIn(tween(COMPONENT_MS, easing = StandardEasing)) +
            slideInVertically(tween(COMPONENT_MS, easing = StandardEasing)) { -it / 4 }

    val drawerOut: ExitTransition
        get() = fadeOut(tween(EXIT_MS, easing = StandardEasing)) +
            slideOutVertically(tween(EXIT_MS, easing = StandardEasing)) { -it / 4 }

    /** 底部升起圆角面板入场：自下而上微滑入（1/8 高度）+ 淡入，遵守 COMPONENT_MS 且可随时中断。 */
    val sheetIn: EnterTransition
        get() = fadeIn(tween(COMPONENT_MS, easing = StandardEasing)) +
            slideInVertically(tween(COMPONENT_MS, easing = StandardEasing)) { it / 8 }

    /** 底部升起圆角面板退场：自上而下微滑出（1/8 高度）+ 淡出，与入场方向对称。 */
    val sheetOut: ExitTransition
        get() = fadeOut(tween(EXIT_MS, easing = StandardEasing)) +
            slideOutVertically(tween(EXIT_MS, easing = StandardEasing)) { it / 8 }
}

/**
 * 统一按压微缩反馈：按下缩至 [LoveBrainMotion.SCALE_PRESS] 并以物理弹簧回弹，不叠波纹。
 *
 * - 手指移出边界、滑动超过 `touchSlop`（不误触滚动）、手势取消或 `enabled` 切为 `false` 时，
 *   可靠恢复 `scale = 1f`；
 * - 不消费指针事件，点击、滚动、焦点与无障碍语义完全由调用方组件承载；
 * - 支持键盘焦点与无障碍激活反馈（监听 Enter / NumPadEnter / Spacebar 与焦点切入）。
 */
fun Modifier.loveBrainPress(enabled: Boolean = true): Modifier =
    composed {
        var pointerDown by remember { mutableStateOf(false) }
        var pulseActive by remember { mutableStateOf(false) }
        val interactionSource = remember { MutableInteractionSource() }
        val focused by interactionSource.collectIsFocusedAsState()
        val scope = rememberCoroutineScope()
        var pulseJob by remember { mutableStateOf<Job?>(null) }
        val pressed = enabled && (pointerDown || pulseActive)
        val pressScale by animateFloatAsState(
            targetValue = if (pressed) LoveBrainMotion.SCALE_PRESS else 1f,
            animationSpec = LoveBrainMotion.press(pressed),
            label = "press"
        )
        LaunchedEffect(enabled, focused) {
            if (!enabled) {
                pointerDown = false
                pulseActive = false
            } else if (focused) {
                pulseActive = true
                delay(LoveBrainMotion.PRESS_MS.toLong())
                pulseActive = false
            } else {
                pulseActive = false
            }
        }
        val touchSlop = LocalViewConfiguration.current.touchSlop
        val gestureModifier = if (!enabled) {
            Modifier
        } else {
            Modifier
                .pointerInput(touchSlop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        pointerDown = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) break
                                val pos = change.position
                                val inBounds = pos.x >= 0f && pos.x <= width && pos.y >= 0f && pos.y <= height
                                if (change.isConsumed ||
                                    (pos - down.position).getDistance() > touchSlop ||
                                    !inBounds
                                ) {
                                    break
                                }
                            }
                        } finally {
                            pointerDown = false
                        }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar) {
                        if (event.type == KeyEventType.KeyDown) {
                            pulseJob?.cancel()
                            pulseActive = true
                            pulseJob = scope.launch {
                                delay(LoveBrainMotion.PRESS_MS.toLong())
                                pulseActive = false
                            }
                        } else if (event.type == KeyEventType.KeyUp) {
                            pulseJob?.cancel()
                            pulseActive = false
                        }
                    }
                    false
                }
        }
        this
            .then(gestureModifier)
            .hoverable(interactionSource, enabled = enabled)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
    }

fun Modifier.loveBrainHover(tint: Color, enabled: Boolean = true): Modifier =
    if (!enabled) this
    else composed {
        val source = remember { MutableInteractionSource() }
        val hovered by source.collectIsHoveredAsState()
        val highlight by animateFloatAsState(
            if (hovered) 0.12f else 0f,
            tween(LoveBrainMotion.PRESS_MS, easing = LoveBrainMotion.StandardEasing),
            label = "hover"
        )
        hoverable(source).drawWithContent {
            drawContent()
            if (highlight > 0f) drawRect(tint.copy(alpha = highlight))
        }
    }

fun Modifier.loveBrainTabIndicator(selectedIndex: Int, tabCount: Int, color: Color): Modifier = composed {
    require(selectedIndex in 0 until tabCount)
    val position by animateFloatAsState(
        selectedIndex.toFloat(),
        tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "tab indicator"
    )
    drawWithContent {
        drawContent()
        val tabWidth = size.width / tabCount
        val index = if (layoutDirection == LayoutDirection.Ltr) position else tabCount - 1 - position
        val inset = 6.dp.toPx()
        val thickness = 2.dp.toPx()
        drawRoundRect(
            color, Offset(index * tabWidth + inset, size.height - thickness),
            Size((tabWidth - 2 * inset).coerceAtLeast(0f), thickness), CornerRadius(thickness)
        )
    }
}

@Composable
fun LoveBrainCopyMark(copied: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val morph by animateFloatAsState(
        if (copied) 1f else 0f,
        tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "copy mark"
    )
    val scale by animateFloatAsState(
        if (copied) 1.08f else 1f, LoveBrainMotion.bounce(), label = "copy bounce"
    )
    Canvas(modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }) {
        val stroke = 1.5.dp.toPx()
        val corners = CornerRadius(size.minDimension * 0.12f)
        val ink = tint.copy(alpha = tint.alpha * (1f - morph))
        drawRoundRect(
            ink.copy(alpha = ink.alpha * 0.65f), Offset(size.width * 0.12f, size.height * 0.12f),
            Size(size.width * 0.53f, size.height * 0.64f), corners, style = Stroke(stroke)
        )
        drawRoundRect(
            ink, Offset(size.width * 0.30f, size.height * 0.29f),
            Size(size.width * 0.53f, size.height * 0.63f), corners, style = Stroke(stroke)
        )
        val left = Offset(size.width * 0.18f, size.height * 0.51f)
        val bend = Offset(size.width * 0.40f, size.height * 0.74f)
        val tip = Offset(size.width * 0.83f, size.height * 0.25f)
        val progress = (morph * 2f).coerceAtMost(1f)
        if (morph > 0f) drawLine(tint, left, left + (bend - left) * progress, stroke, StrokeCap.Round)
        if (morph > 0.5f) drawLine(tint, bend, bend + (tip - bend) * (morph * 2f - 1f), stroke, StrokeCap.Round)
    }
}

@Composable
fun LoveBrainCelebration(trigger: Int, color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val progress = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        if (trigger != 0 && LoveBrainMotion.durationScale(context) > 0f) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(460, easing = LoveBrainMotion.StandardEasing))
        } else {
            progress.snapTo(1f)
        }
    }
    Canvas(modifier) {
        val elapsed = progress.value
        if (elapsed < 1f) {
            val opacity = (1f - elapsed) * (1f - elapsed)
            val radius = size.minDimension * (0.13f + elapsed * 0.47f)
            drawCircle(color.copy(alpha = opacity * 0.48f), radius, style = Stroke(3.dp.toPx()))
            drawCircle(color.copy(alpha = opacity * 0.18f), radius, style = Stroke(8.dp.toPx()))
            repeat(8) { particle ->
                val angle = particle * PI / 4.0
                val offset = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
                drawCircle(color.copy(alpha = opacity), (1.5f + particle % 2).dp.toPx(), center + offset)
            }
        }
    }
}
