package com.lovebrain.app.data

import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.domain.dailyChatWeight
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.TrendPoint

/** 轮次顺序由各轮第一条归档行决定，后续补行不改变该轮的位置。 */
internal fun List<ChatMessageEntity>.groupByArchiveRound(): Map<String, List<ChatMessageEntity>> =
    groupBy(ChatMessageEntity::roundId)

internal fun computeLocalRatio(chats: List<ChatMessageEntity>): Int? {
    if (chats.size < 4) return null
    val selfCount = chats.count { it.role == MessageRole.SELF.name }
    return (selfCount * 100L / chats.size).toInt()
}

internal fun computeLocalTrend(chats: List<ChatMessageEntity>): List<TrendPoint> {
    val weights = chats.groupingBy { it.dayKey }
        .fold(0L) { total, chat -> total + dailyChatWeight(chat.text) }
        .toSortedMap()
    val maxWeight = weights.values.maxOrNull() ?: return emptyList()
    return weights.map { (day, weight) ->
        TrendPoint(date = day, score = (weight * 100 / maxWeight).toInt().coerceIn(5, 100))
    }
}
