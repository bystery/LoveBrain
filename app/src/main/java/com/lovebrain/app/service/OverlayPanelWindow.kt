package com.lovebrain.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.lovebrain.app.AppConfig
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import kotlin.math.roundToInt

/**
 * 面板贴边定位：水平方向永远贴屏幕边缘——球在左半屏→贴左边缘，球在右半屏→贴右边缘。
 * 面板显示时球已 GONE，无需避重叠。
 *
 * 垂直方向：与球顶部大致对齐，clamp 在安全区（顶留状态栏、底留导航条）。
 *
 * @param bubbleLeft / bubbleTop 球窗口当前位置；球还没建时传 null，回落到球的默认起点
 * @param bubbleSizeDp **当前档位直径**：球的中心是贴边判断的参照点，它必须跟着档位走，
 *        保证面板计算中心与实际球径一致
 */
internal fun panelPositionFor(
    pw: Int,
    ph: Int,
    screenW: Int,
    screenH: Int,
    bubbleLeft: Int?,
    bubbleTop: Int?,
    bubbleSizeDp: Int,
    dp: (Int) -> Int
): Pair<Int, Int> {
    val mainSize = dp(bubbleSizeDp)
    val bLeft = bubbleLeft ?: dp(AppConfig.BUBBLE_EDGE_MARGIN)
    val bTop = bubbleTop ?: dp(48)
    val bCx = bLeft + mainSize / 2

    val px = if (bCx < screenW / 2) dp(4) else (screenW - pw - dp(4)).coerceAtLeast(dp(4))

    var py = bTop - dp(12)
    if (py + ph > screenH - dp(60)) py = screenH - ph - dp(60)
    if (py < dp(24)) py = dp(24)
    return px to py
}

/** 面板尺寸先 clamp 到屏幕可用区（左右各留 8dp，顶留状态栏 + 底留导航条共 80dp） */
internal fun panelFittedSize(
    panelW: Int,
    panelH: Int,
    screenW: Int,
    screenH: Int,
    dp: (Int) -> Int
): Pair<Int, Int> =
    panelW.coerceIn(1, (screenW - dp(8)).coerceAtLeast(1)) to
        panelH.coerceIn(1, (screenH - dp(80)).coerceAtLeast(1))

/** 未手动缩放前的默认最大高度上限：屏幕高度的 50%（按安全边界钳制） */
internal fun panelDefaultMaxHeightCap(screenH: Int, dp: (Int) -> Int): Int =
    panelClampedMaxHeightCap(
        rawHpx = (screenH.coerceAtLeast(0) * AppConfig.PANEL_DEFAULT_HEIGHT_FRACTION.toDouble()).roundToInt(),
        screenH = screenH,
        dp = dp
    )

/** 自适应窗口最大高度上限的安全边界：不低于 220dp、不高于屏幕 78% 且不侵占顶底 80dp 安全区 */
internal fun panelClampedMaxHeightCap(rawHpx: Int, screenH: Int, dp: (Int) -> Int): Int {
    val minCap = dp(AppConfig.PANEL_MIN_CAP_H)
    val maxFractionCap = (screenH.coerceAtLeast(0) * AppConfig.PANEL_MAX_HEIGHT_FRACTION.toDouble()).roundToInt()
    val safeScreenCap = (screenH - dp(80)).coerceAtLeast(1)
    val safeMax = maxFractionCap.coerceAtMost(safeScreenCap).coerceAtLeast(minCap)
    return rawHpx.coerceIn(minCap, safeMax)
}

/** 用户拖出来的尺寸要落在允许的区间里（太小读不清、太大压死宿主 App） */
internal fun panelClampedSize(newWpx: Int, newHpx: Int, dp: (Int) -> Int): Pair<Int, Int> {
    val minCap = dp(AppConfig.PANEL_MIN_CAP_H)
    val maxCap = dp(AppConfig.PANEL_MAX_H).coerceAtLeast(minCap)
    return newWpx.coerceIn(dp(AppConfig.PANEL_MIN_W), dp(AppConfig.PANEL_MAX_W)) to
        newHpx.coerceIn(minCap, maxCap)
}

/** 拖拽移动后的位置：整块面板不许被推出屏幕 */
internal fun panelMovedOrigin(
    x: Int,
    y: Int,
    dxPx: Float,
    dyPx: Float,
    viewW: Int,
    viewH: Int,
    screenW: Int,
    screenH: Int
): Pair<Int, Int> =
    (x + dxPx.toInt()).coerceIn(0, (screenW - viewW).coerceAtLeast(0)) to
        (y + dyPx.toInt()).coerceIn(0, (screenH - viewH).coerceAtLeast(0))

/** 一次窗外自动收起的判定（纯函数）：拖动/缩放面板自身的那个手势不算「点到窗外」 */
internal object OutsideCollapseGuard {
    /**
     * 松手后的豁免窗口（ms）。抬指与系统补派的 ACTION_OUTSIDE 不保证同序，
     * 这一小段时间内到达的 OUTSIDE 一律视为刚才那个拖动 gesture 的尾巴。
     */
    const val RELEASE_GRACE_MS = 400L

    fun shouldCollapse(
        gestureActive: Boolean,
        gestureEndedAtMs: Long,
        nowMs: Long,
        autoCollapseEnabled: Boolean
    ): Boolean {
        if (!autoCollapseEnabled || gestureActive) return false
        if (gestureEndedAtMs < 0L) return true
        return nowMs - gestureEndedAtMs > RELEASE_GRACE_MS
    }
}

internal enum class PanelMoveEdge { LEFT, RIGHT, TOP, BOTTOM }

/** 纯函数：判定面板拖动是否触及屏幕边界，用于进入边界时给单次离散轻震（绝不逐像素触发）。 */
internal fun panelMoveBoundaryEdge(
    x: Int,
    y: Int,
    viewW: Int,
    viewH: Int,
    screenW: Int,
    screenH: Int
): PanelMoveEdge? {
    if (screenW <= 0 || screenH <= 0 || viewW <= 0 || viewH <= 0) return null
    val maxX = (screenW - viewW).coerceAtLeast(0)
    val maxY = (screenH - viewH).coerceAtLeast(0)
    return when {
        x <= 0 -> PanelMoveEdge.LEFT
        x >= maxX -> PanelMoveEdge.RIGHT
        y <= 0 -> PanelMoveEdge.TOP
        y >= maxY -> PanelMoveEdge.BOTTOM
        else -> null
    }
}

/**
 * 计算进入 EDITING 态时避开刘海/状态栏的安全顶部下界：
 * - 若系统回报的顶部 inset 合法，则取 `max(insetTop, fallback)` 并限制在屏高 1/5 内，
 *   防止异常 inset 把面板压出可用区；若面板已位于安全区内则返回原 y，绝不无故跳动。
 */
internal fun panelEditingTopSafeY(
    currentY: Int,
    insetTopPx: Int,
    fallbackTopPx: Int,
    screenHeightPx: Int
): Int {
    if (screenHeightPx <= 0) return currentY.coerceAtLeast(0)
    val rawSafe = maxOf(insetTopPx, fallbackTopPx).coerceAtLeast(0)
    val maxAllowed = (screenHeightPx / 5).coerceAtLeast(fallbackTopPx)
    val safeTop = rawSafe.coerceAtMost(maxAllowed)
    return currentY.coerceAtLeast(safeTop)
}

internal class PanelMoveBoundaryTracker {
    var currentEdge: PanelMoveEdge? = null
        private set

    fun update(nextEdge: PanelMoveEdge?): Boolean {
        val entered = nextEdge != null && nextEdge != currentEdge
        currentEdge = nextEdge
        return entered
    }

    fun reset() {
        currentEdge = null
    }
}

/**
 * 军师面板那一扇 overlay 窗口。
 *
 * 变化理由只有一条：**这扇窗口本身**——什么时候建、挂什么、贴哪、多宽多高、
 * 淡出与销毁。窗口里画什么由 Service 注入的 content 决定（那是装配），
 * 抢不抢输入焦点归 [PanelInputFocusOwner]，球归 [OverlayBubbleWindow]。
 *
 * 本文件不持有协程，也不直接碰 WindowManager：两者分别经 Service 与 [OverlayWindowHost]。
 */
internal class OverlayPanelWindow(
    private val host: OverlayWindowHost,
    /** Panel 贴边定位跟着球走，所以要知道球现在在哪（球没建时返回 null） */
    private val bubbleOrigin: () -> Pair<Int, Int>?,
    initialWidth: Int,
    initialHeight: Int,
    /** 拖拽松手才写 SecurePrefs，避免每帧拖拽都触发磁盘写入 */
    private val persistSize: (Int, Int) -> Unit,
    private val content: @Composable () -> Unit,
    /**
     * **档位读数口子**：面板贴边定位跟着球的中心走，中心由半径算，所以这里必须拿到同一颗档位。
     * 默认参数就是标准档 ⇒ 接线之前与从前逐字同形。
     */
    private val bubbleSizeDp: () -> Int = { BubbleSizeTier.DEFAULT_DP },
    /** 是否在点击面板外部时自动收起（默认 false，仅释放输入不关面板） */
    private val autoCollapseOutside: () -> Boolean = { false },
    private val onAutoCollapseOutside: () -> Unit = {},
    /** 时钟口子：只给单测替换，生产恒为 uptimeMillis */
    private val uptimeMillis: () -> Long = { android.os.SystemClock.uptimeMillis() }
) : PanelFocusWindow {

    private var composeView: PanelComposeView? = null
    private var panelW = initialWidth
    /** 当前面板固定窗口高度（px，经安全边界钳制），同时作为系统窗口高度与 Compose 卡片绘制高度 */
    private var maxHeightCapPx by mutableIntStateOf(
        if (initialHeight > 0) {
            panelClampedMaxHeightCap(initialHeight, host.screenHeight(), host::dp)
        } else {
            panelDefaultMaxHeightCap(host.screenHeight(), host::dp)
        }
    )

    /** 当前面板固定窗口高度上限（px），供 Compose 侧观测并与系统窗口边界严格重合 */
    val currentMaxHeightCapPx: Int get() = maxHeightCapPx

    private var panelExitAnim: ValueAnimator? = null
    private var isPanelHiding = false
    private var isHiddenForScreenshot = false

    /** 焦点与输入框所有权的唯一持有者；本类只当它的那扇真窗口 */
    private val focus = PanelInputFocusOwner(this)

    /** Overlay 文字工具栏"正在显示"探针：菜单/手柄显示期间 ACTION_OUTSIDE 不得释放输入 */
    @Volatile
    private var textToolbarShowingProbe: (() -> Boolean)? = null

    fun registerTextToolbarShowingProbe(probe: (() -> Boolean)?) {
        textToolbarShowingProbe = probe
    }

    private fun isTextToolbarShowing(): Boolean = textToolbarShowingProbe?.invoke() ?: false

    /** 悬浮窗内图片灯箱"正在显示"探针：灯箱预览期间 ACTION_OUTSIDE 不得释放输入或自动收起面板 */
    @Volatile
    private var lightboxShowingProbe: (() -> Boolean)? = null

    fun registerLightboxShowingProbe(probe: (() -> Boolean)?) {
        lightboxShowingProbe = probe
    }

    private fun isLightboxShowing(): Boolean = lightboxShowingProbe?.invoke() ?: false

    /** 悬浮窗拖动条 / 缩放手柄的手势正在进行中；期间窗外触摸不算「点到外面」 */
    private var geometryGestureActive = false
    private var geometryGestureEndedAtMs = -1L
    private val moveBoundaryTracker = PanelMoveBoundaryTracker()
    private var topSafeInsetPx = 0

    /** 拖动条 / 缩放手柄按下：从这一刻起 OUTSIDE 不得收起面板 */
    fun beginGeometryGesture() {
        geometryGestureActive = true
        moveBoundaryTracker.reset()
    }

    /** 拖动条 / 缩放手柄松手（含取消）：留一小段豁免窗口吸收乱序的 OUTSIDE */
    fun endGeometryGesture() {
        if (!geometryGestureActive) return
        moveBoundaryTracker.reset()
        geometryGestureEndedAtMs = uptimeMillis()
        geometryGestureActive = false
    }

    /** 面板是否处于展示中（窗口状态机由 Service 驱动，这里只记事实） */
    var isShowing = false
        private set

    /** 屏幕上是否还看得见这扇窗（淡出动画或截屏瞬隐期间 isShowing 已 false 但窗口仍在屏上） */
    val isOnScreen: Boolean get() = isShowing || isPanelHiding || isHiddenForScreenshot

    // ═══════════ PanelFocusWindow：焦点状态机对窗口的全部需求 ═══════════

    override fun isPresent(): Boolean = composeView != null

    override fun applyFlags(flags: Int): Boolean {
        val cv = composeView ?: return false
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return false
        val previousFlags = p.flags
        val previousWidth = p.width
        val previousHeight = p.height
        val previousX = p.x
        val previousY = p.y
        val previousAlpha = p.alpha
        val previousAnimations = p.windowAnimations
        val previousCap = maxHeightCapPx
        val enteringEditing =
            (previousFlags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0) &&
                (flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0)
        p.flags = if (isPanelHiding || isHiddenForScreenshot) {
            flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            flags
        }
        if (enteringEditing) {
            p.y = panelEditingTopSafeY(
                currentY = previousY,
                insetTopPx = topSafeInsetPx,
                fallbackTopPx = host.dp(24),
                screenHeightPx = host.screenHeight()
            )
        }
        val applied = host.updateLayout(cv, p)
        // updateLayout 失败时必须连活着的 LayoutParams 全部回滚，防止永久抢焦点或窗口参数残留
        if (!applied) {
            p.flags = previousFlags
            p.width = previousWidth
            p.height = previousHeight
            p.x = previousX
            p.y = previousY
            p.alpha = previousAlpha
            p.windowAnimations = previousAnimations
            maxHeightCapPx = previousCap
        }
        return applied
    }

    override fun hideIme() {
        composeView?.let { host.hideImeFor(it) }
    }

    // ═══════════ 建窗 / 挂载 ═══════════

    /**
     * 幂等建窗：已存在直接返回。
     * 权限被回收或挂载失败时把 view 引用清掉并交出结果，由 Service 停服。
     */
    fun ensureCreated(): OverlayAttach {
        if (composeView != null) return OverlayAttach.ALREADY_ATTACHED

        maxHeightCapPx = panelClampedMaxHeightCap(maxHeightCapPx, host.screenHeight(), host::dp)
        val pw = fittedWidth()
        val ph = fittedHeightCap()
        val (rawX, rawY) = positionFor(pw, ph)
        val (px, py) = panelMovedOrigin(
            rawX, rawY, 0f, 0f, pw, ph, host.screenWidth(), host.screenHeight()
        )

        // 默认 PASSIVE：Panel 可见但不抢焦点，不阻止底层 App 交互。
        // FLAG_NOT_FOCUSABLE: Panel 默认不抢宿主 App 输入焦点
        // FLAG_NOT_TOUCH_MODAL: Panel 外部触摸继续交给底层 App
        // FLAG_WATCH_OUTSIDE_TOUCH: 用户点 Panel 外部时收到 ACTION_OUTSIDE → 收起
        // FLAG_NOT_TOUCHABLE: 首帧仍为 GONE，挂上瞬间不拦截触摸，present() 时再摘除
        // 窗口高度固定为安全边界钳制后的 maxHeightCapPx（绝不使用 WRAP_CONTENT），杜绝流式出字/图片解码时
        // 逐帧触发 ViewRootImpl.relayoutWindow() 重分配 SurfaceFlinger 缓冲导致持续闪烁；
        // RGBA_8888 透明窗口与 Compose 侧按同一 maxHeightCapPx 填满绘制的卡片完全重合，卡片外无透明死区。
        val params = host.overlayParams(
            pw,
            ph,
            panelFlagsFor(PanelFocusMode.PASSIVE) or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        ).apply {
            x = px
            y = py
            // 悬浮窗美化：面板淡入淡出动画（替代 0=生硬弹出）
            windowAnimations = resolveWindowAnimations()
        }

        val cv = host.newPanelComposeView(onTouchCancelled = { releaseInput("touch_cancel") }).apply {
            // 固定窗口宽高严格透传给 Compose，使可见圆角卡片与系统窗口边界完全重合（卡片外无透明死区）。
            panelContent = {
                Box(Modifier.fillMaxSize()) {
                    content()
                }
            }
            visibility = View.GONE

            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    if (!isLightboxShowing() && !isTextToolbarShowing()) {
                        if (focus.mode == PanelFocusMode.EDITING) {
                            releaseInput("outside_touch")
                        }
                        if (OutsideCollapseGuard.shouldCollapse(
                                gestureActive = geometryGestureActive,
                                gestureEndedAtMs = geometryGestureEndedAtMs,
                                nowMs = uptimeMillis(),
                                autoCollapseEnabled = autoCollapseOutside()
                            ) && isShowing
                        ) {
                            onAutoCollapseOutside()
                        }
                    }
                    true
                } else {
                    false
                }
            }

            viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
                if (!hasFocus) releaseInput("window_focus_lost")
            }
            // 仅观测状态栏/挖孔与 IME 顶部安全下界，不消费 insets，不扩大窗口遮挡范围
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val top = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
                ).top
                if (top > 0) topSafeInsetPx = top
                insets
            }
        }

        composeView = cv
        val result = host.attach(cv, params, "panel")
        if (result != OverlayAttach.ATTACHED) {
            composeView = null
        }
        return result
    }

    // ═══════════ 展示 / 收起 ═══════════

    /**
     * 打开这一扇窗：取消退出动画并把**动画**那一条 alpha 复位 → 贴边定位与固定尺寸边界钳制 →
     * 强制 PASSIVE → 单次 updateLayout → VISIBLE → 读屏播报。
     *
     * 打开前必须取消退出动画并复位动画透明度，
     * 否则上次淡出残留 alpha=0 会导致面板"显示"但完全透明看不见。
     *
     * 这里复位的只有动画通道（见 [WINDOW_SHOWN_ALPHA]）：用户设的是**背景层**的不透明度，
     * 长在底色自己的 alpha 里，跟这一行无关，也就不会被这一行抹掉。
     *
     * 不主动 requestFocus——打开 Panel ≠ 开始输入。
     */
    fun present(restorePosition: Boolean = false): Boolean {
        isHiddenForScreenshot = false
        val cv = composeView ?: return false
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return false
        cancelExitAnimation()
        restoreFadeBaseline(cv)

        val previousFlags = p.flags
        val previousWidth = p.width
        val previousHeight = p.height
        val previousX = p.x
        val previousY = p.y
        val previousAlpha = p.alpha
        val previousAnimations = p.windowAnimations
        val previousCap = maxHeightCapPx

        val targetCap = fittedHeightCap()
        val pw = fittedWidth()
        maxHeightCapPx = targetCap
        p.windowAnimations = resolveWindowAnimations()
        p.alpha = WINDOW_SHOWN_ALPHA
        p.flags = panelFlagsFor(PanelFocusMode.PASSIVE)
        focus.setMode(PanelFocusMode.PASSIVE, "show_panel")
        if (focus.mode != PanelFocusMode.PASSIVE) {
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            maxHeightCapPx = previousCap
            cv.visibility = View.GONE
            isShowing = false
            return false
        }
        p.width = pw
        p.height = targetCap
        if (!restorePosition) {
            val (px, py) = positionFor(pw, targetCap)
            p.x = px
            p.y = py
        }
        clampToFixedBounds()
        if (!host.updateLayout(cv, p)) {
            p.flags = previousFlags
            p.width = previousWidth
            p.height = previousHeight
            p.x = previousX
            p.y = previousY
            p.alpha = previousAlpha
            p.windowAnimations = previousAnimations
            maxHeightCapPx = previousCap
            return false
        }
        // 上一次的手势可能被系统打断（来电 / 临时隐藏）而没走到松手：每次打开都从干净的手势态开始，
        // 否则卡在「进行中」的标记会让「点击窗外自动收起」从此失效
        geometryGestureActive = false
        geometryGestureEndedAtMs = -1L
        moveBoundaryTracker.reset()
        isShowing = true

        cv.visibility = View.VISIBLE
        // 读屏播报（固定文案，不拼用户内容）
        cv.post {
            cv.announceForAccessibility("军师面板已打开")
        }
        return true
    }

    /**
     * 缩放淡出收起：180ms（FastOutSlowIn）以中心为轴从 1.0 缩至 0.92、同时从完全显示淡至 0，
     * 结束后才真正隐藏并复位基准态。焦点释放与加 FLAG_NOT_TOUCHABLE 均在动画开始之前完成，
     * 防止 180ms 淡出期间拦截宿主 App 触摸。
     *
     * 这条动画走的只有窗口级 alpha/scale：面板底色的透明程度是用户设的、
     * 存在颜色自己的 alpha 通道里，动画把整扇窗淡下去再复位，改不到那一位。
     *
     * @param revealBubble 动画结束回调——球是否重新可见由 Service 的窗口状态决定，
     *                     这里不猜（TEMP_HIDDEN 时绝不能把球亮回去）。
     * @return false = 正在收起（重入）或窗口不存在
     */
    fun fadeOut(revealBubble: () -> Unit): Boolean {
        // 防重入——退出动画期间重复触发会堆积动画导致卡顿
        if (isPanelHiding) return false
        isHiddenForScreenshot = false
        isShowing = false
        val cv = composeView ?: return false
        isPanelHiding = true

        // 兜底焦点清理：确保收起结束后 panelFocusMode == PASSIVE（第二道保险）
        focus.releaseInput("hide_panel")

        panelExitAnim?.cancel()
        val finish = {
            parkHiddenWindow(cv)
            isHiddenForScreenshot = false
            isPanelHiding = false
            panelExitAnim = null
            revealBubble()
        }
        val lp = cv.layoutParams as? WindowManager.LayoutParams
        val touchPassivated = if (lp != null) {
            lp.windowAnimations = resolveWindowAnimations()
            lp.alpha = WINDOW_SHOWN_ALPHA
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            host.updateLayout(cv, lp)
        } else {
            false
        }
        if (!touchPassivated || focus.mode != PanelFocusMode.PASSIVE || host.animatorDisabled()) {
            finish()
            return true
        }
        panelExitAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = PANEL_EXIT_DURATION_MS
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { anim ->
                val fraction = anim.animatedValue as Float
                val scale = WINDOW_SHOWN_ALPHA + (WINDOW_HIDDEN_SCALE - WINDOW_SHOWN_ALPHA) * fraction
                cv.pivotX = cv.width / 2f
                cv.pivotY = cv.height / 2f
                cv.alpha = WINDOW_SHOWN_ALPHA + (0f - WINDOW_SHOWN_ALPHA) * fraction
                cv.scaleX = scale
                cv.scaleY = scale
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (panelExitAnim !== animation) return
                    finish()
                }
            })
        }
        panelExitAnim?.start()
        return true
    }

    /**
     * 立即隐藏（临时隐藏用）：只改可见性，不留拦截层、不跑淡出。
     * 入口清零截屏隐藏标记并无条件复位窗口层 alpha=1 与标准窗口动画，防止后续恢复隐形。
     */
    fun hideInstantly() {
        // 淡出或截屏瞬隐途中认 isPanelHiding / isHiddenForScreenshot；隐藏前必须先释放输入，防孤儿工具栏菜单残留
        if (!isShowing && !isPanelHiding && !isHiddenForScreenshot) return
        isShowing = false
        isHiddenForScreenshot = false
        focus.releaseInput("hide_instant")
        composeView?.let { cv ->
            cancelExitAnimation()
            parkHiddenWindow(cv)
        }
        isPanelHiding = false
    }

    /**
     * 截屏专用瞬隐：cancelExitAnimation → windowAnimations=0 → alpha=0 → FLAG_NOT_TOUCHABLE
     * → View.INVISIBLE → updateLayout，绕过系统窗口退出动画，1 帧即 0% 透明不可见、
     * 不拦截宿主触摸且不销毁/重建 Compose 布局。
     */
    fun hideForScreenshot() {
        if (!isShowing && !isPanelHiding && !isHiddenForScreenshot) return
        val wasShowing = isShowing
        isShowing = false
        isHiddenForScreenshot = wasShowing
        focus.releaseInput("screenshot")
        composeView?.let { cv ->
            cancelExitAnimation()
            restoreFadeBaseline(cv)
            (cv.layoutParams as? WindowManager.LayoutParams)?.let { p ->
                p.windowAnimations = 0
                p.alpha = 0f
                p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                cv.visibility = View.INVISIBLE
                host.updateLayout(cv, p)
            } ?: run {
                cv.visibility = View.INVISIBLE
            }
        }
        isPanelHiding = false
    }

    /**
     * 截屏专用恢复：windowAnimations=0 → alpha=1f → 清 FLAG_NOT_TOUCHABLE 并恢复 PASSIVE
     * → 固定尺寸安全边界钳制 → updateLayout → View.VISIBLE，无闪烁还原面板；
     * 不在此处重新挂回 `PanelWindowAnimation`，避免恢复或布局更新触发淡入闪烁，
     * 后续正常打开（[present]）或收起（[fadeOut]）时会恢复标准窗口动画。
     */
    fun restoreFromScreenshot(restoreShowing: Boolean = isHiddenForScreenshot): Boolean {
        val wasHiddenForScreenshot = isHiddenForScreenshot
        val cv = composeView ?: return false
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return false
        if (!restoreShowing || !wasHiddenForScreenshot) {
            isHiddenForScreenshot = false
            if (!restoreShowing && wasHiddenForScreenshot) {
                cancelExitAnimation()
                restoreFadeBaseline(cv)
                val prevFlags = p.flags
                val prevWidth = p.width
                val prevHeight = p.height
                val prevX = p.x
                val prevY = p.y
                val prevAlpha = p.alpha
                val prevAnimations = p.windowAnimations
                val prevCap = maxHeightCapPx
                p.windowAnimations = resolveWindowAnimations()
                p.alpha = WINDOW_SHOWN_ALPHA
                val targetCap = fittedHeightCap()
                val pw = fittedWidth()
                maxHeightCapPx = targetCap
                p.width = pw
                p.height = targetCap
                clampToFixedBounds()
                p.flags = prevFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                if (!host.updateLayout(cv, p)) {
                    p.flags = prevFlags
                    p.width = prevWidth
                    p.height = prevHeight
                    p.x = prevX
                    p.y = prevY
                    p.alpha = prevAlpha
                    p.windowAnimations = prevAnimations
                    maxHeightCapPx = prevCap
                }
                cv.visibility = View.GONE
                isShowing = false
            } else if (!isShowing) {
                p.windowAnimations = resolveWindowAnimations()
                p.alpha = WINDOW_SHOWN_ALPHA
                clearNotTouchableFlag(cv, p)
            }
            return false
        }
        val previousFlags = p.flags
        val previousWidth = p.width
        val previousHeight = p.height
        val previousX = p.x
        val previousY = p.y
        val previousAlpha = p.alpha
        val previousAnimations = p.windowAnimations
        val previousCap = maxHeightCapPx

        isHiddenForScreenshot = false
        cancelExitAnimation()
        restoreFadeBaseline(cv)
        focus.setMode(PanelFocusMode.PASSIVE, "screenshot_restore")
        if (focus.mode != PanelFocusMode.PASSIVE) {
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            p.windowAnimations = resolveWindowAnimations()
            p.alpha = WINDOW_SHOWN_ALPHA
            clearNotTouchableFlag(cv, p)
            cv.visibility = View.GONE
            isShowing = false
            return false
        }
        val targetCap = fittedHeightCap()
        val pw = fittedWidth()
        maxHeightCapPx = targetCap
        p.width = pw
        p.height = targetCap
        clampToFixedBounds()
        p.flags = panelFlagsFor(PanelFocusMode.PASSIVE)
        p.windowAnimations = 0
        p.alpha = WINDOW_SHOWN_ALPHA
        if (!host.updateLayout(cv, p)) {
            p.flags = previousFlags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            p.width = previousWidth
            p.height = previousHeight
            p.x = previousX
            p.y = previousY
            p.alpha = WINDOW_SHOWN_ALPHA
            p.windowAnimations = resolveWindowAnimations()
            maxHeightCapPx = previousCap
            host.updateLayout(cv, p)
            cv.visibility = View.GONE
            isShowing = false
            return false
        }
        geometryGestureActive = false
        geometryGestureEndedAtMs = -1L
        moveBoundaryTracker.reset()
        isShowing = true
        cv.visibility = View.VISIBLE
        return true
    }

    /** Service 销毁：取消退出动画（：防动画回调持有已销毁 Service） */
    fun cancelExitAnimation() {
        val animation = panelExitAnim
        panelExitAnim = null
        isPanelHiding = false
        animation?.cancel()
    }

    /**
     * 拆窗：先释放输入（还能拿到 windowToken），再把模式钉回 PASSIVE，
     * 最后 dispose composition 并从 WindowManager 摘掉。
     */
    fun destroy() {
        isShowing = false
        cancelExitAnimation()
        isHiddenForScreenshot = false
        textToolbarShowingProbe = null
        lightboxShowingProbe = null
        focus.releaseInput("service_destroy")
        focus.resetForDestroy()
        composeView?.let { cv ->
            cv.disposeComposition()
            host.detach(cv)
        }
        composeView = null
    }

    /** 隐藏态收尾：复位淡出动画基准、固定窗口尺寸与安全边界，并附加 FLAG_NOT_TOUCHABLE（失败原子回滚） */
    private fun parkHiddenWindow(cv: View) {
        cv.visibility = View.GONE
        restoreFadeBaseline(cv)
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return
        val prevFlags = p.flags
        val prevWidth = p.width
        val prevHeight = p.height
        val prevX = p.x
        val prevY = p.y
        val prevAlpha = p.alpha
        val prevAnimations = p.windowAnimations
        val prevCap = maxHeightCapPx
        p.windowAnimations = resolveWindowAnimations()
        p.alpha = WINDOW_SHOWN_ALPHA
        val targetCap = fittedHeightCap()
        val pw = fittedWidth()
        maxHeightCapPx = targetCap
        p.width = pw
        p.height = targetCap
        clampToFixedBounds()
        p.flags = prevFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (!host.updateLayout(cv, p)) {
            p.flags = prevFlags
            p.width = prevWidth
            p.height = prevHeight
            p.x = prevX
            p.y = prevY
            p.alpha = prevAlpha
            p.windowAnimations = prevAnimations
            maxHeightCapPx = prevCap
        }
    }

    private fun clearNotTouchableFlag(cv: View, lp: WindowManager.LayoutParams): Boolean {
        if (lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0) return true
        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (host.updateLayout(cv, lp)) return true
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return false
    }

    // ═══════════ 几何：重算位置 / 缩放 / 移动 ═══════════

    /**
     * 基于固定窗口尺寸 ([WindowManager.LayoutParams.width], [WindowManager.LayoutParams.height])
     * 做安全边界钳制，返回坐标是否发生变动。
     * 高度优先采用固定窗口高度 `p.height`（未同步时回落到 [maxHeightCapPx]），
     * 绝不依赖异步 `cv.measuredHeight`。
     */
    private fun clampToFixedBounds(): Boolean {
        val cv = composeView ?: return false
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return false
        val effectiveW = p.width.takeIf { it > 0 } ?: fittedWidth()
        val effectiveH = p.height.takeIf { it > 0 } ?: fittedHeightCap()
        val (x, y) = panelMovedOrigin(
            p.x, p.y, 0f, 0f, effectiveW, effectiveH, host.screenWidth(), host.screenHeight()
        )
        if (p.x == x && p.y == y) return false
        p.x = x
        p.y = y
        return true
    }

    /** 拖拽每一帧：固定窗口宽高实时同步为 (fittedWidth, newCap)，失败时全量原子回滚 */
    fun resize(newWpx: Int, newHpx: Int) {
        val cv = composeView ?: return
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return

        val screenW = host.screenWidth()
        val screenH = host.screenHeight()
        val newW = newWpx.coerceIn(host.dp(AppConfig.PANEL_MIN_W), host.dp(AppConfig.PANEL_MAX_W))
        val newCap = panelClampedMaxHeightCap(newHpx, screenH, host::dp)

        val oldWidth = p.width
        val oldHeight = p.height
        val oldX = p.x
        val oldY = p.y
        val oldAlpha = p.alpha
        val oldAnimations = p.windowAnimations
        val oldFlags = p.flags
        val oldPanelW = panelW
        val oldCap = maxHeightCapPx

        releaseInput("resize")
        val width = panelFittedSize(newW, newCap, screenW, screenH, host::dp).first

        p.width = width
        p.height = newCap
        maxHeightCapPx = newCap
        clampToFixedBounds()
        if (!host.updateLayout(cv, p)) {
            p.width = oldWidth
            p.height = oldHeight
            p.x = oldX
            p.y = oldY
            p.alpha = oldAlpha
            p.windowAnimations = oldAnimations
            p.flags = oldFlags
            panelW = oldPanelW
            maxHeightCapPx = oldCap
            return
        }
        panelW = newW
    }

    /** 拖拽松手时把当前尺寸交回 Service 落盘 */
    fun commitSize() {
        persistSize(panelW, maxHeightCapPx)
    }

    fun move(dxPx: Float, dyPx: Float) {
        val cv = composeView ?: return
        val p = cv.layoutParams as? WindowManager.LayoutParams ?: return

        releaseInput("move")
        val screenW = host.screenWidth()
        val screenH = host.screenHeight()
        val effectiveW = p.width.takeIf { it > 0 } ?: cv.width
        val effectiveH = p.height.takeIf { it > 0 } ?: cv.height
        val oldX = p.x
        val oldY = p.y
        val (x, y) = panelMovedOrigin(
            p.x, p.y, dxPx, dyPx, effectiveW, effectiveH, screenW, screenH
        )
        p.x = x
        p.y = y
        if (!host.updateLayout(cv, p)) {
            p.x = oldX
            p.y = oldY
            return
        }
        // 离散触觉：仅在刚触及屏幕边界时触发一次极轻离散反馈，绝不逐像素震动
        val edge = panelMoveBoundaryEdge(x, y, effectiveW, effectiveH, screenW, screenH)
        if (moveBoundaryTracker.update(edge)) {
            LoveBrainHaptics.threshold(cv)
        }
    }

    // ═══════════ 焦点与输入的所有对外入口（转交 PanelInputFocusOwner） ═══════════

    fun onInputIntent(inputId: String) {
        if (isShowing) focus.onInputIntent(inputId)
    }

    fun onInputFocusChanged(inputId: String, focused: Boolean) {
        if (isShowing) focus.onInputFocusChanged(inputId, focused)
    }

    /** 注册 Compose 焦点清理回调，releaseInput 时调用 */
    fun registerClearFocusCallback(callback: () -> Unit) {
        focus.clearComposeFocusCallback = callback
    }

    fun releaseInput(reason: String) = focus.releaseInput(reason)

    // ═══════════ 内部 ═══════════

    private companion object {
        /**
         * 淡入淡出动画的"完全显示"基准。`ComposeView.alpha` 这一条通道**只归动画所有**。
         *
         * 为什么单独把它挑出来写成一枚常量：面板背景的透明程度是用户可设的持久化项
         * （见 [com.lovebrain.app.PanelBackdropOpacity]），
         * 它必须作用在**背景层的颜色 alpha 通道**上，绝不能借用 `View.alpha`。
         * 借了会坏两件事：
         * - 整棵 ComposeView 一起降透明度 = 正文连着一起被洗淡，先读不清的就是用户最要看的那段字；
         * - 这一格在淡出结束、再次打开、立即隐藏时都要被复位回"完全显示"（见下面
         *   [restoreFadeBaseline] 那三处调用），任何存在它上面的用户设置活不过第一次收起面板。
         * 两条通道各管各的：底色自身的 alpha 恒定地跟着用户设定，动画那一层是乘在外面的整窗强度，
         * 复位它抹不掉颜色里那一位。
         */
        const val WINDOW_SHOWN_ALPHA = 1f
        const val WINDOW_HIDDEN_SCALE = 0.92f
        const val PANEL_EXIT_DURATION_MS = 180L
    }

    /**
     * 把**动画**通道（alpha 与 scale）复位回完全显示基准。
     *
     * 三个调用点（[present] / [fadeOut] 收尾 / [hideInstantly]）都必须走这里而不是各写一遍字面量：
     * 上一次淡出残留 alpha=0 或 scale=0.92 会让下回"打开"出现透明或缩放跳变；
     * 而这条通道与用户设的背景透明度无关，复位它只把窗口拉回"完全显示"，抹不到用户设的那一位上。
     */
    private fun resolveWindowAnimations(): Int =
        if (host.animatorDisabled()) 0 else R.style.PanelWindowAnimation

    private fun restoreFadeBaseline(cv: View) {
        cv.alpha = WINDOW_SHOWN_ALPHA
        cv.scaleX = WINDOW_SHOWN_ALPHA
        cv.scaleY = WINDOW_SHOWN_ALPHA
    }

    private fun fittedWidth(): Int =
        panelFittedSize(panelW, maxHeightCapPx, host.screenWidth(), host.screenHeight(), host::dp).first

    private fun fittedHeightCap(): Int =
        panelClampedMaxHeightCap(maxHeightCapPx, host.screenHeight(), host::dp)

    private fun positionFor(pw: Int, ph: Int): Pair<Int, Int> {
        val origin = bubbleOrigin()
        return panelPositionFor(
            pw = pw,
            ph = ph,
            screenW = host.screenWidth(),
            screenH = host.screenHeight(),
            bubbleLeft = origin?.first,
            bubbleTop = origin?.second,
            bubbleSizeDp = bubbleSizeDp(),
            dp = host::dp
        )
    }
}
