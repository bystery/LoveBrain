package com.lovebrain.app.feature.knowledge

import com.lovebrain.app.domain.dailyChatWeight
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.TrendPoint

private const val DAILY_WEIGHT_REFERENCE = 600L

internal fun calibrateTrend(trend: List<TrendPoint>, chats: List<ChatGroup>): List<TrendPoint> {
    val weights = chats.asSequence()
        .filter { it.dayKey.isNotBlank() && it.dayKey != "日期未记录" && it.messages.isNotEmpty() }
        .groupingBy { it.dayKey }
        .fold(0L) { total, group -> total + group.messages.sumOf { dailyChatWeight(it.text) } }
    val maximum = weights.values.maxOrNull() ?: return trend
    val denominator = maxOf(maximum, DAILY_WEIGHT_REFERENCE)

    // 导入档案可能只保留了原始趋势。根据仍存在的对话校准对应日期。
    val calibrated = sortedMapOf<String, Int>()
    trend.forEach { calibrated[it.date] = it.score.coerceIn(0, 100) }
    weights.forEach { (day, weight) ->
        calibrated[day] = ((weight * 100L) / denominator).toInt().coerceIn(5, 100)
    }
    return calibrated.map { (day, score) -> TrendPoint(date = day, score = score) }
}
