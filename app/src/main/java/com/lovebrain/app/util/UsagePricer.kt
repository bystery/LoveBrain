package com.lovebrain.app.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * 用量计价器与金额格式化工具（纯 JVM，无 Android 依赖）。
 *
 * 计费口径：
 * - 双条件计费：工单主机属于 deepseek.com 且 API 返回的 usage 带缓存命中/未命中字段；
 * - 档位按工单模型名匹配，旧 deepseek-chat / deepseek-reasoner 按官方 V4 Flash 别名计价；
 * - 高峰时段 = 北京时间周一至周五 9:00-12:00、14:00-18:00（左闭右开），其余为低谷；
 * - 价格表单位 = 元/百万 tokens；其他模型（UNKNOWN 档）不计费返回 0。
 *
 * 展示口径：双条件不满足或非 FLASH/PRO 档时，由调用方展示占位符（不把未知画成 ¥0.00）。
 */
internal object UsagePricer {

    // U+00A5（货币符号）使用码位转义，避免编码转换破坏符号；格式化固定使用 ROOT locale 保持小数点一致
    const val AMOUNT_FORMAT = "\u00A5%.2f"
    private const val MICROS_PER_YUAN = 1_000_000.0

    /** 计价档位：按模型名匹配；UNKNOWN = 其他模型，不计费 */
    enum class PriceTier { FLASH, PRO, UNKNOWN }

    private const val PER_MILLION = 1_000_000.0

    /** 价格表（元/百万 tokens）：Triple(缓存命中, 缓存未命中, 输出) */
    private val FLASH_OFF_PEAK = Triple(0.05, 1.5, 4.5)
    private val FLASH_PEAK = Triple(0.10, 3.0, 9.0)
    private val PRO_OFF_PEAK = Triple(0.15, 4.5, 13.5)
    private val PRO_PEAK = Triple(0.30, 9.0, 27.0)

    private val BEIJING: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 档位判定：flash 优先，防止双关键词模型名互扰。 */
    fun priceTier(model: String): PriceTier {
        val s = model.lowercase()
        return when {
            s == "deepseek-chat" || s == "deepseek-reasoner" -> PriceTier.FLASH
            s.contains("flash") -> PriceTier.FLASH
            s.contains("pro") -> PriceTier.PRO
            else -> PriceTier.UNKNOWN
        }
    }

    /** 高峰判定：北京时间周一至周五 [9:00,12:00)∪[14:00,18:00)，左闭右开 */
    fun isPeakHourBeijing(instant: Instant): Boolean {
        val zdt = instant.atZone(BEIJING)
        if (zdt.dayOfWeek >= DayOfWeek.SATURDAY) return false
        val minutes = zdt.hour * 60 + zdt.minute
        return minutes in 9 * 60 until 12 * 60 || minutes in 14 * 60 until 18 * 60
    }

    /** 本次金额（元）；UNKNOWN 档返回 0（不计费） */
    fun costYuan(
        cacheHitTokens: Long,
        cacheMissTokens: Long,
        outputTokens: Long,
        tier: PriceTier,
        peak: Boolean
    ): Double {
        val (hit, miss, out) = when (tier) {
            PriceTier.FLASH -> if (peak) FLASH_PEAK else FLASH_OFF_PEAK
            PriceTier.PRO -> if (peak) PRO_PEAK else PRO_OFF_PEAK
            PriceTier.UNKNOWN -> return 0.0
        }
        return (cacheHitTokens * hit + cacheMissTokens * miss + outputTokens * out) / PER_MILLION
    }

    /** 计费双条件：DeepSeek 主机且 usage 带缓存字段。 */
    fun shouldBill(baseUrl: String, usageHasCacheFields: Boolean): Boolean {
        if (!usageHasCacheFields) return false
        val host = try {
            java.net.URI(baseUrl).host?.lowercase() ?: return false
        } catch (_: java.net.URISyntaxException) {
            return false
        }
        return host == "deepseek.com" || host.endsWith(".deepseek.com")
    }

    /** 将元金额格式化为两位小数的人民币展示串（如 "¥1.23"）。 */
    fun formatYuan(amount: Double): String = String.format(Locale.ROOT, AMOUNT_FORMAT, amount)

    /** 将微元金额换算并格式化为两位小数的人民币展示串（如 1_230_000L -> "¥1.23"）。 */
    fun formatYuanMicros(amountMicros: Long): String = formatYuan(amountMicros / MICROS_PER_YUAN)
}
