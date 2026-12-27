package com.lovebrain.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.lovebrain.app.AppConfig
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.model.BubbleUiState
import com.lovebrain.app.util.L
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 悬浮球窗口 flags：不抢焦点 + 外部触摸继续交给底层 App（球永远不 EDITING） */
internal fun bubbleWindowFlags(): Int =
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

/**
 * 窗口宽高与 Compose 画的那颗球**必须是同一颗数**：
 * 不能只对 Compose 使用 scale()，而保持系统窗口原来的 56dp 点击区域。
 * 系统窗口的边长只有这一个算法：档位 dp → 像素，横竖同一条。
 */
internal fun bubbleWindowSizePx(sizeDp: Int, dp: (Int) -> Int): Pair<Int, Int> =
    dp(sizeDp) to dp(sizeDp)

/** 拖拽每一帧：整颗球不许离开屏幕 */
internal fun bubbleInsideScreen(
    x: Int,
    y: Int,
    screenW: Int,
    screenH: Int,
    mainSize: Int
): Pair<Int, Int> =
    x.coerceIn(0, (screenW - mainSize).coerceAtLeast(0)) to
        y.coerceIn(0, (screenH - mainSize).coerceAtLeast(0))

/** 从临时隐藏恢复：位置超屏时校正回安全区（顶避开状态栏、底避开导航条） */
internal fun bubbleCorrectedOrigin(
    x: Int,
    y: Int,
    screenW: Int,
    screenH: Int,
    mainSize: Int,
    dp: (Int) -> Int
): Pair<Int, Int> =
    x.coerceIn(0, (screenW - mainSize).coerceAtLeast(0)) to
        y.coerceIn(dp(48), (screenH - mainSize - dp(32)).coerceAtLeast(dp(48)))

private const val BUBBLE_FLING_DOCK_VELOCITY_DP = 320
private const val BUBBLE_FLING_INERTIA_SEC = 0.14f
private const val BUBBLE_FLING_MAX_OFFSET_DP = 96
private const val BUBBLE_SNAP_MIN_MS = 200L
private const val BUBBLE_SNAP_MAX_MS = 280L
private const val BUBBLE_VELOCITY_WINDOW_MS = 80L
private const val BUBBLE_VELOCITY_MAX_IDLE_GAP_MS = 120L

/**
 * 悬浮球松手惯性贴边目标位：
 * - 水平方向：若横向甩动速率超过阈值（默认 320dp/s），按甩动方向吸附左/右边缘（保留 BUBBLE_EDGE_MARGIN）；
 *   否则按球中心位置吸附较近边缘。
 * - 垂直方向：将纵向速度按阻尼惯性系数（0.14s）叠加到当前 y，单次惯性位移限制在 96dp 内，
 *   再经 [bubbleCorrectedOrigin] 严格 clamp 在安全区内（顶避开状态栏、底避开导航条）。
 */
internal fun bubbleFlingDockTarget(
    x: Int,
    y: Int,
    vxPxPerSec: Float,
    vyPxPerSec: Float,
    screenW: Int,
    screenH: Int,
    mainSize: Int,
    dp: (Int) -> Int
): Pair<Int, Int> {
    val edgeMargin = dp(AppConfig.BUBBLE_EDGE_MARGIN)
    val leftEdge = edgeMargin.coerceIn(0, (screenW - mainSize).coerceAtLeast(0))
    val rightEdge = (screenW - mainSize - edgeMargin).coerceIn(0, (screenW - mainSize).coerceAtLeast(0))
    val cx = x + mainSize / 2
    val flingThresholdPx = dp(BUBBLE_FLING_DOCK_VELOCITY_DP).toFloat()
    val safeVx = if (vxPxPerSec.isFinite()) vxPxPerSec else 0f
    val safeVy = if (vyPxPerSec.isFinite()) vyPxPerSec else 0f
    val targetX = when {
        safeVx > flingThresholdPx -> rightEdge
        safeVx < -flingThresholdPx -> leftEdge
        cx < screenW / 2 -> leftEdge
        else -> rightEdge
    }
    val maxInertiaOffsetPx = dp(BUBBLE_FLING_MAX_OFFSET_DP).toFloat()
    val inertiaDy = (safeVy * BUBBLE_FLING_INERTIA_SEC)
        .coerceIn(-maxInertiaOffsetPx, maxInertiaOffsetPx)
        .roundToInt()
    return bubbleCorrectedOrigin(targetX, y + inertiaDy, screenW, screenH, mainSize, dp)
}

/** 按实际滑行距离在 200ms..280ms 间自适应插值吸附动画时长 */
internal fun bubbleSnapDurationMs(
    startX: Int,
    startY: Int,
    targetX: Int,
    targetY: Int,
    screenW: Int
): Long {
    if (screenW <= 0 || (startX == targetX && startY == targetY)) return BUBBLE_SNAP_MIN_MS
    val dist = hypot((targetX - startX).toDouble(), (targetY - startY).toDouble())
    if (!dist.isFinite() || dist <= 0.0) return BUBBLE_SNAP_MIN_MS
    val refDist = (screenW * 0.45).coerceAtLeast(1.0)
    val fraction = (dist / refDist).coerceIn(0.0, 1.0)
    return (BUBBLE_SNAP_MIN_MS + (BUBBLE_SNAP_MAX_MS - BUBBLE_SNAP_MIN_MS) * fraction).roundToInt().toLong()
}

/**
 * 悬浮球拖拽速度追踪器（纯 JVM 逻辑）：
 * 在最近 ~80ms 滑动窗口内累计位移与首尾时间差，松手时估算 `(vx, vy)`（px/s）。
 */
internal class BubbleVelocityTracker(
    private val windowMs: Long = BUBBLE_VELOCITY_WINDOW_MS,
    private val maxIdleGapMs: Long = BUBBLE_VELOCITY_MAX_IDLE_GAP_MS
) {
    private data class Sample(
        val dx: Float,
        val dy: Float,
        val uptimeMs: Long
    )

    private val samples = ArrayDeque<Sample>()

    fun record(dx: Float, dy: Float, uptimeMs: Long) {
        if (!dx.isFinite() || !dy.isFinite()) return
        val last = samples.lastOrNull()
        if (last != null && uptimeMs < last.uptimeMs) {
            samples.clear()
        }
        samples.addLast(Sample(dx, dy, uptimeMs))
        prune(uptimeMs)
    }

    fun computeVelocityPxPerSec(nowMs: Long): Pair<Float, Float> {
        prune(nowMs)
        if (samples.size < 2) return 0f to 0f
        val first = samples.first()
        val last = samples.last()
        val dtMs = last.uptimeMs - first.uptimeMs
        if (dtMs <= 0L) return 0f to 0f
        if (nowMs - last.uptimeMs > maxIdleGapMs) return 0f to 0f
        var sumDx = 0f
        var sumDy = 0f
        // 首条样本的位移发生在 first.uptimeMs 之前，[first, last] 区间内仅累加第 2 条起的位移
        for (i in 1 until samples.size) {
            sumDx += samples[i].dx
            sumDy += samples[i].dy
        }
        val dtSec = dtMs / 1000f
        return (sumDx / dtSec) to (sumDy / dtSec)
    }

    fun reset() {
        samples.clear()
    }

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - windowMs
        while (samples.size > 1 && samples.first().uptimeMs < cutoff) {
            samples.removeFirst()
        }
    }
}

internal enum class BubbleBoundaryEdge { LEFT, RIGHT, TOP, BOTTOM }

/** 纯函数：计算悬浮球当前是否触及屏幕边界，用于进入边界时单次轻震（绝不逐像素触发）。 */
internal fun bubbleBoundaryEdge(
    x: Int,
    y: Int,
    screenW: Int,
    screenH: Int,
    mainSize: Int
): BubbleBoundaryEdge? {
    val maxX = (screenW - mainSize).coerceAtLeast(0)
    val maxY = (screenH - mainSize).coerceAtLeast(0)
    return when {
        x <= 0 -> BubbleBoundaryEdge.LEFT
        x >= maxX -> BubbleBoundaryEdge.RIGHT
        y <= 0 -> BubbleBoundaryEdge.TOP
        y >= maxY -> BubbleBoundaryEdge.BOTTOM
        else -> null
    }
}

internal class BubbleBoundaryTracker {
    var currentEdge: BubbleBoundaryEdge? = null
        private set

    /** 仅在刚进入或切换到新边界时返回 true，停留在同一边界内连续拖动返回 false。 */
    fun update(nextEdge: BubbleBoundaryEdge?): Boolean {
        val entered = nextEdge != null && nextEdge != currentEdge
        currentEdge = nextEdge
        return entered
    }

    fun reset() {
        currentEdge = null
    }
}

/**
 * 悬浮球那一扇 overlay 窗口。
 *
 * 变化理由只有一条：**球自己**——入场位置、单击开合、拖拽与吸边动画、
 * 闲置降透明、未读角标。
 * 面板怎么挂、焦点抢不抢、通知写什么都不在这里。
 *
 * 这里没有协程：闲置计时的账本只在 Service 那一份里，球只报告"用户动过我"和"到点了"。
 *
 * ═══════════ 气泡（ComposeView 容器：纯主球） ═════════
 * 单击主球 → 直接展示完整悬浮窗；
 * 每次启动小球固定在页面左上方，不记忆位置/状态。
 * 手势在 Compose 内部处理（点击/拖拽判定 + 20dp 阈值），状态由 bubbleUi 持有。
 */
internal class OverlayBubbleWindow(
    private val host: OverlayWindowHost,
    /** 单击主球 = 开 / 收面板；球不知道也不该知道 Panel 现在的状态，交给 Service 判 */
    private val onTogglePanel: () -> Unit,
    private val isPanelShowing: () -> Boolean,
    /** 任何用户交互都要重启闲置计时（延迟与 Job 都在 Service） */
    private val onUserInteraction: () -> Unit,
    /**
     * **档位读数口子**（Service 侧喂，来自 `SecurePrefs.bubbleSizeDp` / VM）。
     * 本类不认识存储类，也不自己再发明第二颗真值：默认参数就是标准档，
     * 接线之前观感与从前逐字相同，接线之后三档全部由这一颗推出。
     */
    private val bubbleSizeDp: () -> Int = { BubbleSizeTier.DEFAULT_DP },
    /** **透明度读数口子**（同一把尺 [PanelBackdropOpacity]，与面板背景共用同一个百分比） */
    private val backdropOpacityPercent: () -> Int = { PanelBackdropOpacity.DEFAULT_PERCENT },
    /** 悬浮球内容渲染口（由 DI/UI 装配注入，零 service -> ui 反向依赖） */
    private val renderBubble: @Composable (
        state: BubbleUiState,
        onBubbleClick: () -> Unit,
        onDragDelta: (Float, Float) -> Unit,
        onDragEnd: () -> Unit
    ) -> Unit = { _, _, _, _ -> }
) {

    /** 悬浮球 UI 状态（Compose 只读渲染，Service 侧更新） */
    private val bubbleUi = mutableStateOf(
        BubbleUiState(
            sizeDp = bubbleSizeDp(),
            backdropOpacityPercent = backdropOpacityPercent()
        )
    )

    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var isBubbleVisible = false
    private var isHiddenForScreenshot = false

    private var dragRemainderX = 0f
    private var dragRemainderY = 0f
    private val velocityTracker = BubbleVelocityTracker()
    private val boundaryTracker = BubbleBoundaryTracker()

    private var bubbleAnim: ValueAnimator? = null   // 持有引用，onDestroy 取消防泄漏

    val isPresent: Boolean get() = bubbleView != null

    /** 气泡当前是否对用户可见（面板展开、临时隐藏或截屏瞬隐期间为 false） */
    val isVisible: Boolean get() = isBubbleVisible

    /** 气泡是否因截屏瞬隐被隐藏（供 Service 恢复阶段判断是否应亮回，避免误亮原本 GONE 的球） */
    internal val isHiddenForScreenshotState: Boolean get() = isHiddenForScreenshot

    /**
     * 当前球径（像素）——**唯一**一处把档位 dp 换成 px 的地方，
     * 窗口宽高、拖拽 clamp、吸边落点、位置校正全读这一颗，与 Compose 用的 dp 同源。
     */
    private fun bubbleSizePx(): Int = host.dp(bubbleUi.value.sizeDp)

    /** 面板贴边定位要读球的位置；球还没建时交出 null，由 panelPositionFor 回落默认起点 */
    fun origin(): Pair<Int, Int>? = bubbleParams?.let { it.x to it.y }

    // ═══════════ 建窗 / 拆窗 ═══════════

    /**
     * 挂上悬浮球。每次启动都固定在页面左上方，不恢复上次位置。
     * @return 挂载结果；ALREADY_ATTACHED = 球已在，本次什么都没做
     */
    fun attach(): OverlayAttach {
        if (bubbleView != null) return OverlayAttach.ALREADY_ATTACHED
        // 档位与浓度在这里读一次，落进 bubbleUi：窗口尺寸与 Compose 画的那颗球从此同一颗数
        bubbleUi.value = bubbleUi.value.copy(
            sizeDp = bubbleSizeDp(),
            backdropOpacityPercent = backdropOpacityPercent()
        )
        val (w, h) = bubbleWindowSizePx(bubbleUi.value.sizeDp, host::dp)

        val initX = host.dp(AppConfig.BUBBLE_EDGE_MARGIN)
        val initY = host.dp(48)   // 避开状态栏

        val params = host.overlayParams(w, h, bubbleWindowFlags()).apply {
            x = initX
            y = initY
            windowAnimations = 0
            alpha = 1f
        }
        bubbleParams = params

        val cv = host.newComposeView().apply {
            setContent {
                renderBubble(
                    bubbleUi.value,
                    { onBubbleTap() },
                    { dx, dy -> onBubbleDrag(dx, dy) },
                    { snapBubbleToEdge() }
                )
            }
        }

        bubbleView = cv
        val result = host.attach(cv, params, "bubble")
        if (result == OverlayAttach.ATTACHED) {
            isBubbleVisible = true
            isHiddenForScreenshot = false
        } else {
            bubbleParams = null
            bubbleView = null
            isBubbleVisible = false
            isHiddenForScreenshot = false
        }
        return result
    }

    fun remove() {
        cancelAnimation()
        bubbleView?.visibility = View.GONE
        bubbleView?.let { host.detach(it) }
        bubbleView = null
        bubbleParams = null
        isBubbleVisible = false
        isHiddenForScreenshot = false
    }

    /** 统一取消吸边动画——先清引用再 cancel，防 listener 操作已失效引用 */
    fun cancelAnimation() {
        velocityTracker.reset()
        boundaryTracker.reset()
        val anim = bubbleAnim ?: return
        bubbleAnim = null
        anim.cancel()
    }

    /**
     * 用户在设置页改了档位或浓度：重读两个口子，同步 Compose 状态，
     * 并把**系统窗口的宽高**改成新的那一颗（点击区必须跟着档位走），位置超屏时校正回安全区。
     *
     * @return false = 球还没挂上（下次 attach 自然按新档位建窗）
     */
    fun refreshDisplaySettings(): Boolean {
        val cv = bubbleView ?: return false
        val p = bubbleParams ?: return false
        val oldSizeDp = bubbleUi.value.sizeDp
        bubbleUi.value = bubbleUi.value.copy(backdropOpacityPercent = backdropOpacityPercent())
        val newSizeDp = bubbleSizeDp()
        if (newSizeDp == oldSizeDp) return true
        // 先取消在飞的吸边动画再改宽高与位置，
        // 否则动画会在换档之后把旧 target 提交回来，球会跳回按旧档位算出来的落点上。
        cancelAnimation()
        bubbleUi.value = bubbleUi.value.copy(sizeDp = newSizeDp)
        val (w, h) = bubbleWindowSizePx(newSizeDp, host::dp)
        // 原子回滚快照：updateLayout 失败时必须把窗口宽高/位置与 Compose 档位一并还原，
        // 否则系统窗口仍是旧尺寸而 bubbleUi 已是新档位，下一帧拖拽 clamp 会按错误的球径计算。
        val previousWidth = p.width
        val previousHeight = p.height
        val previousX = p.x
        val previousY = p.y
        p.width = w
        p.height = h
        val mainSize = bubbleSizePx()
        val (x, y) = bubbleInsideScreen(p.x, p.y, host.screenWidth(), host.screenHeight(), mainSize)
        p.x = x
        p.y = y
        val applied = host.updateLayout(cv, p, tag = "bubble")
        if (!applied) {
            p.width = previousWidth
            p.height = previousHeight
            p.x = previousX
            p.y = previousY
            bubbleUi.value = bubbleUi.value.copy(sizeDp = oldSizeDp)
        }
        return applied
    }

    // ═══════════ 状态对外：角标与可见性（Service 的窗口状态机要用） ═══════════

    /** 打开面板 → 未读角标清零 */
    fun clearBadge() {
        bubbleUi.value = bubbleUi.value.copy(badgeCount = 0)
    }

    /** 面板显示时球让位（GONE，不 remove：恢复时还要用同一个 view 与位置） */
    fun hideForPanel() {
        isHiddenForScreenshot = false
        isBubbleVisible = false
        bubbleView?.visibility = View.GONE
    }

    /** 面板收起后球重新可见（读屏播报由调用方决定时机，这里只负责亮出来） */
    fun makeVisible() {
        isHiddenForScreenshot = false
        isBubbleVisible = true
        bubbleView?.let { bv ->
            (bv.layoutParams as? WindowManager.LayoutParams ?: bubbleParams)?.let { p ->
                if (p.windowAnimations != 0 || p.alpha != 1f) {
                    p.windowAnimations = 0
                    p.alpha = 1f
                    host.updateLayout(bv, p, tag = "bubble")
                }
            }
            bv.visibility = View.VISIBLE
        }
    }

    /** 读屏播报——气泡重新可见后告知面板已关闭（固定文案） */
    fun announcePanelClosed() {
        bubbleView?.announceForAccessibility("助手面板已关闭")
    }

    /** 临时隐藏：只改可见性，保留视图与位置 */
    fun hideForTempHidden() {
        cancelAnimation()
        velocityTracker.reset()
        boundaryTracker.reset()
        dragRemainderX = 0f
        dragRemainderY = 0f
        bubbleUi.value = bubbleUi.value.copy(dragging = false)
        isHiddenForScreenshot = false
        isBubbleVisible = false
        bubbleView?.visibility = View.GONE
    }

    /** 从临时隐藏恢复到球：校正超屏位置并亮出来 */
    fun restoreAfterTempHidden() {
        isHiddenForScreenshot = false
        val bv = bubbleView
        val p = bubbleParams
        if (bv != null && p != null) {
            val (x, y) = bubbleCorrectedOrigin(
                p.x, p.y, host.screenWidth(), host.screenHeight(), bubbleSizePx(), host::dp
            )
            p.x = x
            p.y = y
            p.windowAnimations = 0
            p.alpha = 1f
            bv.visibility = View.VISIBLE
            if (host.updateLayout(bv, p, tag = "bubble")) {
                isBubbleVisible = true
            }
        }
    }

    /**
     * 截屏专用瞬隐：确保 windowAnimations = 0、alpha = 0f、visibility = View.GONE，
     * 绕过系统退出动画防残影；仅当球当前可见时记录截屏隐藏标记，防止面板打开态误亮球。
     */
    fun hideForScreenshot() {
        cancelAnimation()
        velocityTracker.reset()
        boundaryTracker.reset()
        dragRemainderX = 0f
        dragRemainderY = 0f
        bubbleUi.value = bubbleUi.value.copy(dragging = false)
        val wasVisible = isBubbleVisible
        isBubbleVisible = false
        isHiddenForScreenshot = wasVisible
        bubbleView?.let { bv ->
            val p = (bv.layoutParams as? WindowManager.LayoutParams) ?: bubbleParams
            if (p != null) {
                p.windowAnimations = 0
                p.alpha = 0f
                bv.visibility = View.GONE
                host.updateLayout(bv, p, tag = "bubble")
            } else {
                bv.visibility = View.GONE
            }
        }
    }

    /**
     * 截屏专用恢复：仅当球确实因截屏被瞬隐（[isHiddenForScreenshot]）时才执行；
     * 从未被瞬隐（面板打开态球本就 GONE、或球仍可见）时直接返回，绝不重算坐标——
     * 否则 [bubbleCorrectedOrigin] 会把 y 钳到 ≥48dp，导致本就可见/已定位的球被抬高。
     *
     * 恢复时复位零窗口动画与 alpha = 1f，校正位置并先提交 updateLayout；
     * 仅当 `restoreVisible` 为真时恢复可见，否则保持当前可见态（如面板瞬隐恢复后正在淡出时避免闪烁亮球，
     * 球真正亮回由 `fadeOut` 完成回调触发 `makeVisible()` 负责）。
     */
    fun restoreAfterScreenshot(restoreVisible: Boolean = isHiddenForScreenshot) {
        if (!isHiddenForScreenshot) return
        isHiddenForScreenshot = false
        val bv = bubbleView
        val p = (bv?.layoutParams as? WindowManager.LayoutParams) ?: bubbleParams
        if (bv != null && p != null) {
            val (x, y) = bubbleCorrectedOrigin(
                p.x, p.y, host.screenWidth(), host.screenHeight(), bubbleSizePx(), host::dp
            )
            p.x = x
            p.y = y
            p.windowAnimations = 0
            p.alpha = 1f
            if (!host.updateLayout(bv, p, tag = "bubble")) {
                bv.visibility = View.GONE
                isBubbleVisible = false
                return
            }
            if (restoreVisible) {
                bv.visibility = View.VISIBLE
                isBubbleVisible = true
            }
        }
    }

    /**
     * 闲置到点：降透明度减遮挡（悬浮窗展示中不降，保证用户看得见自己在用什么）。
     * 这里只置"该降档"这一位；**画多浓由 `PanelBackdropOpacity.effectiveAlpha` 一处算完**
     * （见 `ui/bubble/FloatingBubble`），所以闲置后既不会比用户设置更不透明，也不会两次相乘掉到 0.468。
     */
    fun onIdleElapsed() {
        if (!isPanelShowing()) {
            bubbleUi.value = bubbleUi.value.copy(idleDimmed = true)
        }
    }

    // ═══════════ 小球点击 → 完整悬浮窗：点击小球直接出现悬浮窗、完整展示 ═══════════

    private fun onBubbleTap() {
        L.w("bubble: onBubbleTap panel=${isPanelShowing()}")
        // 点击唤醒必须复位 idleDimmed，否则松手后球立刻又暗回去
        bubbleUi.value = bubbleUi.value.copy(idleDimmed = false)
        onUserInteraction()
        // 点击小球 → 直接出现悬浮窗（完整展示）
        onTogglePanel()
    }

    // ═══════════ 拖拽与边缘吸附 ═══════════

    private fun onBubbleDrag(dx: Float, dy: Float) {
        // 用户开始新拖动时立即取消旧吸边动画，防旧 target 被提交
        cancelAnimation()
        val cv = bubbleView ?: return
        val p = bubbleParams ?: return
        val screenW = host.screenWidth()
        val screenH = host.screenHeight()
        val mainSize = bubbleSizePx()

        if (cv.visibility != View.VISIBLE) return
        val requestedX = p.x + dragRemainderX + dx
        val requestedY = p.y + dragRemainderY + dy
        val (x, y) = bubbleInsideScreen(
            requestedX.roundToInt(), requestedY.roundToInt(), screenW, screenH, mainSize
        )
        dragRemainderX = requestedX.coerceIn(0f, (screenW - mainSize).coerceAtLeast(0).toFloat()) - x
        dragRemainderY = requestedY.coerceIn(0f, (screenH - mainSize).coerceAtLeast(0).toFloat()) - y
        if (p.x != x || p.y != y) {
            val actualDx = (x - p.x).toFloat()
            val actualDy = (y - p.y).toFloat()
            p.x = x
            p.y = y
            host.updateLayout(cv, p, tag = "bubble")
            velocityTracker.record(actualDx, actualDy, SystemClock.uptimeMillis())
            // 离散触觉：仅在刚触及屏幕边界时触发一次极轻离散反馈，绝不逐像素震动
            val edge = bubbleBoundaryEdge(x, y, screenW, screenH, mainSize)
            if (boundaryTracker.update(edge)) {
                LoveBrainHaptics.threshold(cv)
            }
        } else {
            velocityTracker.record(0f, 0f, SystemClock.uptimeMillis())
        }
        if (!bubbleUi.value.dragging) {
            bubbleUi.value = bubbleUi.value.copy(dragging = true, idleDimmed = false)
        }
        onUserInteraction()
    }

    /** 松手后按甩动惯性与就近规则平滑贴边 */
    private fun snapBubbleToEdge() {
        boundaryTracker.reset()
        if (!bubbleUi.value.dragging || bubbleView?.visibility != View.VISIBLE) {
            velocityTracker.reset()
            return
        }
        val (vx, vy) = velocityTracker.computeVelocityPxPerSec(SystemClock.uptimeMillis())
        velocityTracker.reset()
        bubbleUi.value = bubbleUi.value.copy(dragging = false)
        dragRemainderX = 0f
        dragRemainderY = 0f
        val p = bubbleParams ?: return
        val screenW = host.screenWidth()
        val screenH = host.screenHeight()
        val mainSize = bubbleSizePx()

        val (targetX, targetY) = bubbleFlingDockTarget(
            x = p.x,
            y = p.y,
            vxPxPerSec = vx,
            vyPxPerSec = vy,
            screenW = screenW,
            screenH = screenH,
            mainSize = mainSize,
            dp = host::dp
        )
        // 同步红点偏移方向（朝屏幕中心侧）
        bubbleUi.value = bubbleUi.value.copy(snapLeft = targetX + mainSize / 2 < screenW / 2)
        animateBubbleTo(targetX, targetY) { _, _ ->
            // 离散触觉：仅在自然吸附贴边完成那一刻给一次离散轻震，绝不逐帧触发
            bubbleView?.let { LoveBrainHaptics.threshold(it) }
            onUserInteraction()
        }
    }

    /** 悬浮球平滑位移动画（200..280ms 自适应 FastOutSlowIn，驱动 wm.updateViewLayout） */
    private fun animateBubbleTo(targetX: Int, targetY: Int, onDone: ((Int, Int) -> Unit)? = null) {
        val cv = bubbleView ?: return
        val p = bubbleParams ?: return

        // 先取消旧动画，再读取当前位置作为新动画起点
        cancelAnimation()

        val startX = p.x
        val startY = p.y
        if (startX == targetX && startY == targetY) {
            onDone?.invoke(targetX, targetY)
            return
        }

        val animator = ValueAnimator.ofFloat(0f, 1f)
        var cancelled = false
        animator.duration = if (host.animatorDisabled()) {
            0L
        } else {
            bubbleSnapDurationMs(startX, startY, targetX, targetY, host.screenWidth())
        }
        animator.interpolator = FastOutSlowInInterpolator()
        animator.addUpdateListener {
            val f = it.animatedValue as Float
            p.x = startX + ((targetX - startX) * f).toInt()
            p.y = startY + ((targetY - startY) * f).toInt()
            host.updateLayout(cv, p, tag = "bubble")
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                // 取消导致的 onAnimationEnd 不允许提交旧 target
                if (cancelled) return
                // 实例身份保护：避免旧 animation callback 清掉后来创建的新 animation 引用
                if (bubbleAnim === animation) {
                    bubbleAnim = null
                }
                p.x = targetX
                p.y = targetY
                host.updateLayout(cv, p, tag = "bubble")
                onDone?.invoke(targetX, targetY)
            }
        })
        bubbleAnim = animator
        animator.start()
    }
}
