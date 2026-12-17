package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.SupplementItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 纪事 Tab 的聊天过滤：先按天筛，再在组内按关键词筛（同步匹配正文与截图摘要），空组丢弃。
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
            val kept = group.messages.filter { needle.isEmpty() || it.matchesChatQuery(needle) }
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

/** 时间线里的一个可渲染条目：一条聊天，或一条补充互动小字条。 */
sealed interface TimelineEntry {
    data class Chat(val record: ChatRecord) : TimelineEntry
    data class Supplement(val item: SupplementItem) : TimelineEntry
}

/**
 * 统一时间线里的一天。
 * [entries] 是聊天与补充互动穿插后的最终渲染顺序；[messages] / [supplements] 是它按类型拆出的两个只读投影。
 */
data class TimelineDay(
    val dayKey: String,
    val entries: List<TimelineEntry>
) {
    val messages: List<ChatRecord> get() = entries.filterIsInstance<TimelineEntry.Chat>().map { it.record }
    val supplements: List<SupplementItem> get() = entries.filterIsInstance<TimelineEntry.Supplement>().map { it.item }

    val isEmpty: Boolean get() = entries.isEmpty()
}

/**
 * 把聊天记录与补充互动按 YYYY-MM-DD 融合为统一的按天时间线，并在每天内部按时间精确穿插：
 * - **同日创建**的补充互动（`createdAtMillis` 落在 `date` 当天）：按创建时间升序夹进时间相邻的两条聊天之间，
 *   时间戳相同时聊天在前，再按 id 稳排；
 * - **跨天补录**（`date` 与创建日期不同，或没有创建时间）：排在该日聊天记录末尾，多条按创建时间升序、再按 id 稳排；
 * - 只有补充互动、没有聊天的日期也正常建组；
 * - 输出按日期降序（最近的在前）。
 *
 * 两边的输入顺序都不可信：聊天在仓库里按 rowid（插入顺序）读出，补充互动的两条读取路径一条升序一条降序，
 * 所以这里一律在函数内重排，结果只取决于数据本身。
 *
 * [zoneId] 只用来判断「创建时刻属于哪一天」；[TimelineDay.dayKey] 与 [SupplementItem.date] 本身都是本地日期字符串。
 */
fun mergeTimelineDays(
    chats: List<ChatGroup>,
    supplements: List<SupplementItem>,
    zoneId: ZoneId = ZoneId.systemDefault()
): List<TimelineDay> {
    val messagesByDay = linkedMapOf<String, MutableList<ChatRecord>>()
    chats.forEach { group ->
        messagesByDay.getOrPut(group.dayKey) { mutableListOf() }.addAll(group.messages)
    }
    val supplementsByDay = linkedMapOf<String, MutableList<SupplementItem>>()
    supplements.forEach { item ->
        supplementsByDay.getOrPut(item.date) { mutableListOf() }.add(item)
    }
    return (messagesByDay.keys + supplementsByDay.keys).sortedDescending().map { dayKey ->
        weaveDay(dayKey, messagesByDay[dayKey].orEmpty(), supplementsByDay[dayKey].orEmpty(), zoneId)
    }
}

/** 一天内部的穿插：聊天按时间升序过一遍，创建时间严格更早的同日补充互动先落地；跨天补录整体排到末尾。 */
private fun weaveDay(
    dayKey: String,
    messages: List<ChatRecord>,
    supplements: List<SupplementItem>,
    zoneId: ZoneId
): TimelineDay {
    val inline = mutableListOf<TimelineEntry.Supplement>()
    val appended = mutableListOf<TimelineEntry.Supplement>()
    supplements.forEach { item ->
        val entry = TimelineEntry.Supplement(item)
        if (item.createdAtMillis > 0L && Instant.ofEpochMilli(item.createdAtMillis).atZone(zoneId).toLocalDate().toString() == item.date) {
            inline += entry
        } else {
            appended += entry
        }
    }
    // 同日创建：创建时间升序；同一时刻的补充互动之间按 id 稳排
    inline.sortWith(compareBy({ it.item.createdAtMillis }, { it.item.id }))
    val entries = mutableListOf<TimelineEntry>()
    var cursor = 0
    // 聊天同样按时间升序（同刻按 id 稳排）：用 `<` 而不是 `<=` 比较，时间戳相同时聊天自然排在前
    messages.sortedWith(compareBy({ it.epochMillis }, { it.id })).forEach { message ->
        while (cursor < inline.size && inline[cursor].item.createdAtMillis < message.epochMillis) {
            entries += inline[cursor++]
        }
        entries += TimelineEntry.Chat(message)
    }
    // 创建时间不早于当天最后一条聊天的同日补充互动，落在聊天序列末尾、跨天补录之前
    while (cursor < inline.size) {
        entries += inline[cursor++]
    }
    // 跨天补录：创建时间升序（没有创建时间的 0 排最前），再按 id 稳排
    appended.sortWith(compareBy({ it.item.createdAtMillis }, { it.item.id }))
    entries += appended
    return TimelineDay(dayKey = dayKey, entries = entries)
}

private val MEDIA_PLACEHOLDER_TOKENS = setOf("[图片]", "[图片#]")

/**
 * 聊天消息关键词匹配：同步匹配正文与截图 `mediaSummary`；
 * 含截图/摘要的消息若正文仅为 `[图片]` 占位符则跳过占位符，避免搜「图片」误命中无文字纯截图。
 */
private fun ChatRecord.matchesChatQuery(needle: String): Boolean {
    if (needle.isEmpty()) return true
    val hasMedia = !mediaKey.isNullOrBlank() || !mediaSummary.isNullOrBlank()
    val effectiveText = if (hasMedia && text.trim() in MEDIA_PLACEHOLDER_TOKENS) "" else text
    return effectiveText.lowercase().contains(needle) ||
        (mediaSummary?.lowercase()?.contains(needle) == true)
}

/**
 * 时间线过滤：关键词与日期同时作用于 [TimelineEntry]，聊天与补充互动都空的日期整组丢弃，穿插后的相对顺序保持不变。
 * 补充互动按「种类标签 + 正文」匹配；聊天按正文与截图摘要匹配。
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
            val kept = day.entries.filter {
                when (it) {
                    is TimelineEntry.Chat -> it.record.matchesChatQuery(needle)
                    is TimelineEntry.Supplement -> needle.isEmpty() || it.item.text.lowercase().contains(needle) ||
                        supplementKindLabel(it.item).lowercase().contains(needle)
                }
            }
            if (kept.isEmpty()) null else day.copy(entries = kept)
        }
}

/** 过滤后时间线的总条目数（聊天气泡 + 补充互动小字条）。 */
fun countTimelineEntries(days: List<TimelineDay>): Int = days.sumOf { it.entries.size }

/** 时间线里可选的日期（聊天与补充互动的并集），按天Key降序（最近的在前）。 */
fun timelineDayOptions(chats: List<ChatGroup>, supplements: List<SupplementItem>): List<String> =
    mergeTimelineDays(chats, supplements).map { it.dayKey }
