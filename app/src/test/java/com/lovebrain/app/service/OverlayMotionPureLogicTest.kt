package com.lovebrain.app.service

import com.lovebrain.app.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OverlayMotionPureLogicTest {

    private val density1x: (Int) -> Int = { it }
    private val screenW = 1080
    private val screenH = 2400
    private val mainSize = 168

    private val leftEdge = density1x(AppConfig.BUBBLE_EDGE_MARGIN)
    private val rightEdge = screenW - mainSize - density1x(AppConfig.BUBBLE_EDGE_MARGIN)
    private val minY = density1x(48)
    private val maxY = screenH - mainSize - density1x(32)

    // ———————————————— bubbleFlingDockTarget ————————————————

    @Test
    fun `high rightward fling docks to right edge even from left half`() {
        val (targetX, targetY) = bubbleFlingDockTarget(
            x = 100,
            y = 900,
            vxPxPerSec = 1400f,
            vyPxPerSec = 0f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(rightEdge, targetX)
        assertEquals(900, targetY)
    }

    @Test
    fun `high leftward fling docks to left edge even from right half`() {
        val (targetX, targetY) = bubbleFlingDockTarget(
            x = 760,
            y = 900,
            vxPxPerSec = -1400f,
            vyPxPerSec = 0f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(leftEdge, targetX)
        assertEquals(900, targetY)
    }

    @Test
    fun `low velocity docks to nearest edge by bubble center with exact threshold fallback`() {
        val threshold = density1x(320).toFloat()
        // 位于左半屏、横向速率未超阈值 → 吸左边
        val (leftSlowX, _) = bubbleFlingDockTarget(
            x = 200,
            y = 900,
            vxPxPerSec = 200f,
            vyPxPerSec = 0f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(leftEdge, leftSlowX)

        // 位于右半屏、横向速率未超阈值 → 吸右边
        val (rightSlowX, _) = bubbleFlingDockTarget(
            x = 680,
            y = 900,
            vxPxPerSec = -200f,
            vyPxPerSec = 0f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(rightEdge, rightSlowX)

        // 恰好等于阈值 ±320dp/s 时按中心就近吸附（左半屏吸左边、右半屏吸右边）
        assertEquals(
            leftEdge,
            bubbleFlingDockTarget(200, 900, threshold, 0f, screenW, screenH, mainSize, density1x).first
        )
        assertEquals(
            rightEdge,
            bubbleFlingDockTarget(680, 900, -threshold, 0f, screenW, screenH, mainSize, density1x).first
        )

        // 非有限速度（NaN/Infinity）按低速就近吸附且不抛异常
        assertEquals(
            leftEdge,
            bubbleFlingDockTarget(200, 900, Float.NaN, Float.POSITIVE_INFINITY, screenW, screenH, mainSize, density1x).first
        )
    }

    @Test
    fun `vertical inertia shifts y proportionally and clamps strictly within safe bounds`() {
        val maxOffset = density1x(96)

        // 向下惯性在安全区内正常叠加
        val (_, downInBoundsY) = bubbleFlingDockTarget(
            x = 200,
            y = 900,
            vxPxPerSec = 0f,
            vyPxPerSec = 500f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(970, downInBoundsY)

        // 向上惯性在安全区内正常叠加
        val (_, upInBoundsY) = bubbleFlingDockTarget(
            x = 200,
            y = 900,
            vxPxPerSec = 0f,
            vyPxPerSec = -500f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(830, upInBoundsY)

        // 超高速下甩：单次惯性位移上限为 96dp，且不得越过底部安全区
        val (_, cappedDownY) = bubbleFlingDockTarget(
            x = 200,
            y = 900,
            vxPxPerSec = 0f,
            vyPxPerSec = 10_000f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(900 + maxOffset, cappedDownY)

        val (_, bottomClampedY) = bubbleFlingDockTarget(
            x = 200,
            y = maxY - 20,
            vxPxPerSec = 0f,
            vyPxPerSec = 5_000f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(maxY, bottomClampedY)

        // 超高速上甩：不得越过顶部状态栏安全区（48dp）
        val (_, topClampedY) = bubbleFlingDockTarget(
            x = 200,
            y = 80,
            vxPxPerSec = 0f,
            vyPxPerSec = -5_000f,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = density1x
        )
        assertEquals(minY, topClampedY)
    }

    // ———————————————— bubbleSnapDurationMs ————————————————

    @Test
    fun `bubbleSnapDurationMs stays within 200 to 280 ms and increases monotonically with distance`() {
        val zeroDist = bubbleSnapDurationMs(400, 900, 400, 900, screenW)
        val tinyDist = bubbleSnapDurationMs(400, 900, 401, 900, screenW)
        val midDist = bubbleSnapDurationMs(200, 900, 420, 900, screenW)
        val halfScreen = bubbleSnapDurationMs(0, 900, 540, 900, screenW)
        val fullScreen = bubbleSnapDurationMs(0, 0, screenW, screenH, screenW)
        val narrowScreen = bubbleSnapDurationMs(0, 0, 100, 100, screenW = 0)

        assertEquals(200L, zeroDist)
        assertEquals(200L, narrowScreen)
        for (duration in listOf(zeroDist, tinyDist, midDist, halfScreen, fullScreen, narrowScreen)) {
            assertTrue("时长应落在 200..280ms，实际=$duration", duration in 200L..280L)
        }
        assertTrue("近距离时长不大于中距离 ($tinyDist <= $midDist)", tinyDist <= midDist)
        assertTrue("中距离时长不大于长距离 ($midDist <= $halfScreen)", midDist <= halfScreen)
        assertTrue("长距离时长不大于跨屏距离 ($halfScreen <= $fullScreen)", halfScreen <= fullScreen)
        assertEquals(280L, fullScreen)
    }

    // ———————————————— BubbleVelocityTracker ————————————————

    @Test
    fun `velocity tracker computes recent 80ms velocity and drops stale samples`() {
        val tracker = BubbleVelocityTracker()

        // 样本不足或仅单点时返回 0
        assertEquals(0f to 0f, tracker.computeVelocityPxPerSec(nowMs = 1_000L))
        tracker.record(dx = 10f, dy = 0f, uptimeMs = 1_000L)
        assertEquals(0f to 0f, tracker.computeVelocityPxPerSec(nowMs = 1_000L))

        // 80ms 窗口内持续向右下方滑动（80ms 内 dx=80, dy=-40 → vx=1000, vy=-500 px/s）
        tracker.record(dx = 20f, dy = -10f, uptimeMs = 1_020L)
        tracker.record(dx = 20f, dy = -10f, uptimeMs = 1_040L)
        tracker.record(dx = 20f, dy = -10f, uptimeMs = 1_060L)
        tracker.record(dx = 20f, dy = -10f, uptimeMs = 1_080L)
        val (vx, vy) = tracker.computeVelocityPxPerSec(nowMs = 1_085L)
        assertTrue("预期 vx≈1000，实际=$vx", abs(vx - 1000f) < 1f)
        assertTrue("预期 vy≈-500，实际=$vy", abs(vy - (-500f)) < 1f)

        // 停顿超过 idle 阈值后松手，旧样本被裁剪，速度回落为 0
        assertEquals(0f to 0f, tracker.computeVelocityPxPerSec(nowMs = 1_300L))

        // reset 清空历史样本
        tracker.record(dx = 10f, dy = 0f, uptimeMs = 2_000L)
        tracker.record(dx = 20f, dy = 0f, uptimeMs = 2_020L)
        tracker.reset()
        assertEquals(0f to 0f, tracker.computeVelocityPxPerSec(nowMs = 2_025L))
    }
}
