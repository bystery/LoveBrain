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
