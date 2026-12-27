package com.lovebrain.app.domain

/**
 * 单条聊天消息折算成趋势权重的唯一公式：`10 + min(文本长度, 80)`。
 *
 * 趋势在两处落地——`data` 层的本地趋势（`computeLocalTrend`）与 `feature` 层的导入校准
 * （`calibrateTrend`）——两边此前各写一份、连累加类型都不一致。此处只收敛公式本身；
 * 按天分组累加与「哪些天参与」（如「日期未记录」要不要剔除）由各调用方按自己的既有语义决定。
 */
internal const val DAILY_CHAT_BASE_WEIGHT = 10L
internal const val DAILY_CHAT_TEXT_CAP = 80

internal fun dailyChatWeight(text: String): Long =
    DAILY_CHAT_BASE_WEIGHT + text.length.coerceAtMost(DAILY_CHAT_TEXT_CAP)
