package com.lovebrain.app.core.designsystem

import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * LoveBrain 三档触觉反馈（阶段2 dev_2）：阈值 / 确认 / 完成。
 *
 * 两条出口：
 * - Compose 路径（[threshold]/[confirm]/[success] 接收 [HapticFeedback]）：设计系统内部统一用这条，
 *   与 `LocalHapticFeedback` 直接对接；
 * - View 路径（接收 `android.view.View`）：给持有 View 的下游（窗口/服务侧）用。
 *
 * 每档只在**一次离散事件**上震一下，绝不逐帧/逐像素触发。
 * core 架构门禁禁止 `import android.*`，View 路径用全限定名就地引用，不引入上层依赖。
 */
object LoveBrainHaptics {

    // ── Compose 路径 ──────────────────────────────────────────────
    /** 跨过阈值（如拖动吸附点）：最轻的一档。 */
    fun threshold(haptics: HapticFeedback) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    /** 一次操作被确认（如按压生效）：中等力度。 */
    fun confirm(haptics: HapticFeedback) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    /** 一轮操作成功完成：与 [confirm] 同为有力的一档（Compose 仅暴露两种反馈类型，见 View 路径的完全区分）。 */
    fun success(haptics: HapticFeedback) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    // ── View 路径 ─────────────────────────────────────────────────
    /** 跨过阈值：时钟轻点，最轻。 */
    fun threshold(view: android.view.View) {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    /** 操作确认：虚拟键点击，中等。 */
    fun confirm(view: android.view.View) {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** 成功完成：API 30+ 用 CONFIRM，低版本降级为 LONG_PRESS（仍是独立的一档）。 */
    fun success(view: android.view.View) {
        view.performHapticFeedback(successHapticConstant(android.os.Build.VERSION.SDK_INT))
    }

    /**
     * 成功档常量选择（纯函数，便于覆盖降级测试）。
     * `CONFIRM` 是 API 30 才有的常量；低于 30 退到 `LONG_PRESS`，不静默吞掉、不重复震动。
     */
    internal fun successHapticConstant(apiLevel: Int): Int =
        if (apiLevel >= 30) android.view.HapticFeedbackConstants.CONFIRM
        else android.view.HapticFeedbackConstants.LONG_PRESS
}
