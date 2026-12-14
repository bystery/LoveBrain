package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.SupplementItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 纪事 Tab 的聊天过滤：先按天筛，再在组内按关键词筛，空组丢弃。
 *
 * 纯函数，保证「搜索 + 按天筛选」的准确性可以被直接断言。
 *
 * @param query 关键词，大小写不敏感；空白表示不过滤
 * @param dayKey 选中的日期；null 表示全部日期
 */
fun filterChats(groups: List<ChatGroup>, query: String, dayKey: String?): List<ChatGroup> {
    val needle = query.trim().lowercase()
    return groups
        .filter { dayKey == null || it.dayKey == dayKey }
        .mapNotNull { group ->
            val kept = group.messages.filter { needle.isEmpty() || it.text.lowercase().contains(needle) }
            if (kept.isEmpty()) null else group.copy(messages = kept)
        }
}

/** 过滤后剩余的消息条数（页面底部的「N 条消息」）。 */
fun countMessages(groups: List<ChatGroup>): Int = groups.sumOf { it.messages.size }

/** 聊天里可选的日期，按天Key降序（最近的在前）。 */
fun chatDayOptions(groups: List<ChatGroup>): List<String> = groups.map { it.dayKey }.distinct().sortedDescending()

/** 聊天时间 `HH:mm`：从 epoch 毫秒换算，时区跟随设备（与仓库其余处同用 java.time）。 */
fun formatChatTime(epochMillis: Long): String =
    DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMillis))

/** 补充互动按日期倒序（最新在前），同日按创建时间倒序，再按 id 倒序。 */
fun sortedSupplements(items: List<SupplementItem>): List<SupplementItem> =
    items.sortedWith(
        compareByDescending<SupplementItem> { it.date }
            .thenByDescending { it.createdAtMillis }
            .thenByDescending { it.id }
    )

/** 消息是否由「我」发出（右气泡）。 */
fun ChatRecord.isMine(): Boolean = role == MessageRole.SELF

/** 统一时间线里的一天：聊天气泡与补充互动小字条按原始顺序共存。 */
data class TimelineDay(
    val dayKey: String,
    val messages: List<ChatRecord>,
    val supplements: List<SupplementItem>
) {
    val isEmpty: Boolean get() = messages.isEmpty() && supplements.isEmpty()
}

/**
 * 把聊天记录与补充互动按 YYYY-MM-DD 融合为统一的按天时间线：
 * - 只有补充互动、没有聊天的日期也正常建组；
 * - 组内聊天保持原顺序，补充互动按「同日创建倒序」排在当天聊天之后；
 * - 输出按日期降序（最近的在前）。
 */
fun mergeTimelineDays(chats: List<ChatGroup>, supplements: List<SupplementItem>): List<TimelineDay> {
    val byDay = linkedMapOf<String, TimelineDay>()
    chats.forEach { group ->
        byDay[group.dayKey] = TimelineDay(
            dayKey = group.dayKey,
            messages = group.messages,
            supplements = byDay[group.dayKey]?.supplements.orEmpty()
        )
    }
    sortedSupplements(supplements).forEach { item ->
        val existing = byDay[item.date]
        byDay[item.date] = if (existing == null) {
            TimelineDay(dayKey = item.date, messages = emptyList(), supplements = listOf(item))
        } else {
            existing.copy(supplements = existing.supplements + item)
        }
    }
    return byDay.values.sortedByDescending { it.dayKey }
}

/**
 * 时间线过滤：关键词与日期同时作用于聊天气泡与补充互动，两者都空的日期整组丢弃。
 * 补充互动按「种类标签 + 正文」匹配；聊天按正文匹配。
 */
fun filterTimeline(
    days: List<TimelineDay>,
    query: String,
    dayKey: String?,
    supplementKindLabel: (SupplementItem) -> String
): List<TimelineDay> {
    val needle = query.trim().lowercase()
    return days
        .filter { dayKey == null || it.dayKey == dayKey }
        .mapNotNull { day ->
            val keptMessages = day.messages.filter { needle.isEmpty() || it.text.lowercase().contains(needle) }
            val keptSupplements = day.supplements.filter {
                needle.isEmpty() || it.text.lowercase().contains(needle) ||
                    supplementKindLabel(it).lowercase().contains(needle)
            }
            if (keptMessages.isEmpty() && keptSupplements.isEmpty()) null
            else day.copy(messages = keptMessages, supplements = keptSupplements)
        }
}

/** 过滤后时间线的总条目数（聊天气泡 + 补充互动小字条）。 */
fun countTimelineEntries(days: List<TimelineDay>): Int =
    days.sumOf { it.messages.size + it.supplements.size }

/** 时间线里可选的日期（聊天与补充互动的并集），按天Key降序（最近的在前）。 */
fun timelineDayOptions(chats: List<ChatGroup>, supplements: List<SupplementItem>): List<String> =
    mergeTimelineDays(chats, supplements).map { it.dayKey }
