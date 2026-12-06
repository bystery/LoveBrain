package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** 原型 `list-gestures.js`：停留这么久算长按。 */
const val LONG_PRESS_MILLIS: Long = 500L

/** 原型同款位移阈值（10 CSS px）；按 dp 计，高密度屏上不会因像素多而变得难触发。 */
private val LONG_PRESS_SLOP = 10.dp

/**
 * 「短按进详情 / 长按出管理」二合一手势，严格对齐原型 `bindPersonGestures`：
 *
 * - 按下后手指**离开按下点**的累计位移超过 10dp 即作废——列表滚动时手指必然移动；
 * - 停满 [LONG_PRESS_MILLIS] 仍在原位 → [onLongPress]；
 * - 原地抬手且没满时长 → [onClick]。
 *
 * 不用 `detectTapGestures(onLongTap = …)`：它的长按超时取系统默认值（各厂商不一），钉不住原型写死的 500ms。
 *
 * Why 只靠 `withTimeoutOrNull` 一个计时源：早先另起一个 `delay(500)` 协程与它赛跑，两者谁先到没有保证——
 * 超时先返回会掐掉还没执行的 `onLongPress()`，按满 500ms 既不弹管理也不进详情。
 * 现在超时本身就是「长按成立」的信号，没有第二个计时器可以竞态。
 *
 * Why 比较累计位移而不是单帧位移：高刷新率屏上慢滑列表时每帧只移动几个像素，远小于 10dp 的阈值；
 * 只看单帧的话滑满 500ms 会弹出管理抽屉，不到 500ms 抬手又会误触发点击。
 *
 * Why 不用 `pointerInput` 外面的协程作用域：`pointerInput` 的块是 suspend lambda，手势块被取消
 * （卡片离开组合）时这里的挂起函数抛出的 `CancellationException` 由 Compose 的手势作用域接住，不会泄漏。
 *
 * @param key 让手势随它重启的身份（如人物 id）。卡片被列表复用到别的人物时，回调必须跟着换人，
 *            否则「置顶大卡显示 B、点开却是 A」。
 */
@Composable
fun Modifier.longPressCard(
    key: Any?,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongPress: () -> Unit
): Modifier {
    val slopPx = with(LocalDensity.current) { LONG_PRESS_SLOP.toPx() }
    // 回调取最新值：手势块只在 key 变化时重启，期间重组换掉的回调要能被读到
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    return pointerInput(key, enabled, slopPx) {
        awaitEachGesture {
            if (!enabled) return@awaitEachGesture
            val down = awaitFirstDown(requireUnconsumed = false)

            // null ⇒ 手指在原位停满了时长；true ⇒ 原地抬手；false ⇒ 滑走或被别的手势抢走
            val releasedInPlace: Boolean? = withTimeoutOrNull<Boolean?>(LONG_PRESS_MILLIS) {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                    if (change.isConsumed) return@withTimeoutOrNull false
                    if (!change.pressed) return@withTimeoutOrNull true
                    val travelled = (change.position - down.position).getDistance()
                    if (travelled > slopPx) return@withTimeoutOrNull false
                }
                @Suppress("UNREACHABLE_CODE")
                true
            }

            if (releasedInPlace == null) {
                currentOnLongPress()
                // 等这只手指抬起：长按已经消费了这次触摸，抬手不得再触发点击，也不得下传到刚弹出的抽屉
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || !change.pressed) break
                }
            } else if (releasedInPlace == true) {
                currentOnClick()
            }
        }
    }
}
