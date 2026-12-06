package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 原型 `list-gestures.js`：停留这么久算长按。 */
const val LONG_PRESS_MILLIS: Long = 500L

/** 原型同款位移阈值（10 CSS px）；按 dp 计，高密度屏上不会因像素多而变得难触发。 */
private val LONG_PRESS_SLOP = 10.dp

/**
 * 「短按进详情 / 长按出管理」二合一手势，严格对齐原型 `bindPersonGestures`：
 *
 * - 按下即起 [LONG_PRESS_MILLIS] 计时；期间位移超过 10dp 立刻取消计时（列表滚动时手指必然移动，
 *   不取消的话滑着滑着就会弹出管理抽屉）；
 * - 计时到点立刻回调 [onLongPress]，并标记本次触摸「已作为长按消费」；
 * - 抬手时若已被长按消费，则**不再**触发 [onClick]——否则弹出抽屉的同一下手会立刻点穿到抽屉背后的卡片；
 * - 位移超阈值、或指针被系统取消，同样不触发 [onClick]：那都不是点击。
 *
 * 不用 `detectTapGestures(onLongTap = …)`：它的长按超时取系统默认值（各厂商不一），钉不住原型写死的 500ms。
 *
 * Why 必须把 [gestureScope] 从外面传进来：`pointerInput` 的块是 suspend lambda 而非 `CoroutineScope` 接收者，
 * 内层 `awaitEachGesture` 的块又是受限挂起作用域（只能调它自己的成员挂起函数）——两层都没有现成的协程作用域。
 * 手势块被取消（卡片离开组合）时，[delay] 抛出的 CancellationException 一路传出 `pointerInput`，
 * 交给 Compose 的手势作用域接住——这里不接、不吞。
 */
@Composable
fun Modifier.longPressCard(
    gestureScope: CoroutineScope,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongPress: () -> Unit
): Modifier {
    val slopPx = with(LocalDensity.current) { LONG_PRESS_SLOP.toPx() }
    return pointerInput(gestureScope, enabled, slopPx) {
        awaitEachGesture {
            if (!enabled) return@awaitEachGesture
            val down = awaitFirstDown(requireUnconsumed = false)

            var held = false
            val timer: Job = gestureScope.launch {
                delay(LONG_PRESS_MILLIS)
                held = true
                onLongPress()
            }

            // null ⇒ 等满 500ms 手指仍未抬起；此时计时协程已把 held 置真
            val releasedCleanly: Boolean? = withTimeoutOrNull(LONG_PRESS_MILLIS) {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        ?: return@withTimeoutOrNull false
                    if (!change.pressed) return@withTimeoutOrNull true
                    if (change.positionChange().getDistance() > slopPx) return@withTimeoutOrNull false
                }
                true
            }

            timer.cancel()
            // 只有「按下后原地抬手」才算点击；长按已消费、滑走、指针丢失都不算
            if (releasedCleanly == true && !held && enabled) onClick()
        }
    }
}
