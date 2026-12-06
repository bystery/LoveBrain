package com.lovebrain.app.ui.knowledge

/**
 * 封面能量环的角度（原型 CSS `conic-gradient(from var(--kb-angle), accent 0 r%, ink r% 100%)`）。
 *
 * 起始角 `270 − r×1.8`：两段的分界线始终以**正上方**为中心对称——我的那一段从左上斜向上、绕一圈回到右上，
 * 所以不论比例多少，环顶都是两种颜色的交汇处。返回 `[起点角, 我方弧度]`，单位度，0° 指向右、顺时针为正。
 */
fun ringArc(ratio: Int): Pair<Float, Float> {
    val clamped = ratio.coerceIn(0, 100)
    return (270f - clamped * 1.8f) to clamped * 3.6f
}

/** 环内数值：有值时 `我:对方`，未知时是占位符——**不用 0:100 假装有值**。 */
fun ringValue(ratio: Int?): String = if (ratio == null) "—" else "$ratio:${100 - ratio}"

/** 环内结论：未知时「待积累」，有值时用 [energyVerdict]（与趋势图共用同一个阈值函数）。 */
fun ringNote(ratio: Int?): String = if (ratio == null) "待积累" else energyVerdict(ratio)
