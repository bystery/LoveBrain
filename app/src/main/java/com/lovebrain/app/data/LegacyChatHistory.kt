package com.lovebrain.app.data

import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.model.MessageRole
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private const val UNKNOWN_DAY = "日期未记录"
private val timestampFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)
private val timestamp = """\d{4}-\d{2}-\d{2} \d{2}:\d{2}"""
private val chatTimestamp = Regex("""^(?:-\s+)?\[($timestamp)]\s*(.*)$""")
private val chatSpeaker = Regex("""^(?:-\s+)?(ME|HER|我|她|他|对方)\s*[:：]\s*(.*)$""")
private val finalReply = Regex("""^(?:-\s+)?我[（(](?:最终回复[:：].*?|确认已发送)[）)]\s*[:：]\s*(.*)$""")
private val archiveChatHeading = Regex("""^### \[$timestamp] 对话记录\s*$""")
private val archiveBoundary = Regex("""^(?:#\s+\[$timestamp].*|##\s+\[$timestamp]\s+状态变化)\s*$""")
private val htmlComment = Regex("""<!--.*?(?:-->|\z)""", RegexOption.DOT_MATCHES_ALL)
private val roundMarker = Regex("""^<!-- round:msgIds:(.+?)\s*-->$""")
private val sentMarker = Regex("""^<!-- sent:($timestamp)\s+linked:\S+\s+version:(\S+).*-->$""")

internal data class LegacyChatMessage(val role: String, val text: String)
internal data class LegacyChatRound(
    val time: LocalDateTime?,
    val sourceKey: String?,
    val messages: List<LegacyChatMessage>
)

/** 解读旧 Markdown 的对话正文，保留轮次、消息顺序及旧版实际发出记录。 */
internal fun parseLegacyChatRounds(markdown: String, topicArchive: Boolean): List<LegacyChatRound> {
    val text = htmlComment.replace(markdown) { match ->
        match.value.takeIf { roundMarker.matches(it) || sentMarker.matches(it) }.orEmpty()
    }
    val hasChatSections = topicArchive && text.lineSequence().any { archiveChatHeading.matches(it) }
    val rounds = mutableListOf<LegacyChatRound>()
    val messages = mutableListOf<Pair<String, StringBuilder>>()
    var time: LocalDateTime? = null
    var sourceKey: String? = null
    var previous: StringBuilder? = null
    var inChatSection = !hasChatSections

    fun startRound(newTime: LocalDateTime? = null, key: String? = null) {
        val content = messages.mapNotNull { (role, body) ->
            body.toString().trim().takeIf(String::isNotEmpty)?.let { LegacyChatMessage(role, it) }
        }
        if (content.isNotEmpty()) rounds += LegacyChatRound(time, sourceKey, content)
        messages.clear()
        previous = null
        time = newTime
        sourceKey = key
    }

    for (raw in text.lineSequence()) {
        val line = raw.trim()
        val startsChatSection = hasChatSections && archiveChatHeading.matches(raw)
        if (startsChatSection || hasChatSections && archiveBoundary.matches(raw)) {
            startRound()
            inChatSection = startsChatSection
            continue
        }
        if (!inChatSection) continue
        val round = roundMarker.matchEntire(line)
        if (round != null) {
            val marker = round.groupValues[1].trim()
            sourceKey = marker.takeIf(String::isNotEmpty)?.let { "round:$it" }
            previous = null
            continue
        }
        val sent = sentMarker.matchEntire(line)
        if (sent != null) {
            val version = sent.groupValues[2].takeUnless { it == "null" }
            startRound(LocalDateTime.parse(sent.groupValues[1], timestampFormat), version?.let { "sent:$it" })
            continue
        }
        val dated = chatTimestamp.matchEntire(line)
        if (dated != null) startRound(LocalDateTime.parse(dated.groupValues[1], timestampFormat))
        val body = dated?.groupValues?.get(2)?.trim() ?: line
        val final = finalReply.matchEntire(body)
        val dialog = chatSpeaker.matchEntire(body)
        when {
            final != null || dialog != null -> {
                val role = if (final != null || dialog?.groupValues?.get(1) in setOf("ME", "我")) {
                    MessageRole.SELF
                } else {
                    MessageRole.OTHER
                }
                val content = final?.groupValues?.get(1) ?: checkNotNull(dialog).groupValues[2]
                previous = StringBuilder(content.trim()).also { messages += role.name to it }
            }
            body.startsWith("我的想法：") || body.startsWith("（用户偏好") -> previous = null
            dated == null -> previous?.append('\n')?.append(raw.trimEnd())
        }
    }
    startRound()
    return rounds
}

internal fun ChatMessageEntity.isLegacyChat(): Boolean = id.startsWith("${personId}_legacy_")

internal fun legacySequence(personId: String, id: String): Long? {
    val suffix = id.removePrefix("${personId}_legacy_")
    return suffix.toLongOrNull() ?: suffix.takeIf { it.startsWith("import_") }
        ?.substringAfterLast('_')?.toLongOrNull()
}

internal fun ChatMessageEntity.legacyEpoch(): Long =
    if (dayKey == UNKNOWN_DAY) 0L else epochMillis - (legacySequence(personId, id) ?: 0L)

/** 每份源中的同日同分钟轮次逐一匹配，保留同轮重复发言及已有新版本正文。 */
internal fun mergeLegacyChats(
    personId: String,
    sources: List<List<LegacyChatRound>>,
    existing: List<ChatMessageEntity>
): List<ChatMessageEntity> {
    val zone = ZoneId.systemDefault()
    val orderedRounds = existing.filter { it.isLegacyChat() }.groupByArchiveRound().map { (id, rows) ->
        val time = rows.minOf { it.legacyEpoch() }.takeUnless { rows.first().dayKey == UNKNOWN_DAY }
        StoredLegacyRound(id, time, rows)
    }.toMutableList()
    val rounds = orderedRounds.groupBy { it.time }
        .mapValues { (_, rows) -> rows.toMutableList() }
        .toMutableMap()
    val roundIds = existing.mapTo(mutableSetOf()) { it.roundId }
    val messageIds = existing.mapTo(mutableSetOf()) { it.id }
    val markedRounds = mutableMapOf<String, StoredLegacyRound>()
    var nextRound = 0
    for (source in sources) {
        val matchedInSource = mutableSetOf<String>()
        for (parsed in source) {
            val time = parsed.time?.atZone(zone)?.toInstant()?.toEpochMilli()
            val parsedKeys = parsed.messages.map(LegacyChatMessage::matchKey)
            val sameMinute = rounds.getOrPut(time) { mutableListOf() }
            val compatible = sameMinute.filter {
                it.id !in matchedInSource && (parsed.sourceKey == null || it.sourceKey == null)
            }
            val marked = parsed.sourceKey?.let(markedRounds::get)
            val stored = marked
                ?: compatible.firstOrNull { it.messageKeys == parsedKeys }
                ?: compatible.singleOrNull {
                    val storedKeys = it.messageKeys
                    storedKeys.isSubsequenceOf(parsedKeys) || parsedKeys.isSubsequenceOf(storedKeys)
                }
                ?: run {
                    var newId: String
                    do {
                        newId = "${personId}_round_v2_${nextRound++}"
                    } while (!roundIds.add(newId))
                    StoredLegacyRound(newId, time, emptyList()).also {
                        sameMinute += it
                        orderedRounds += it
                    }
                }
            matchedInSource += stored.id
            if (parsed.sourceKey != null) {
                stored.sourceKey = parsed.sourceKey
                markedRounds[parsed.sourceKey] = stored
            }
            val storedKeys = stored.messageKeys
            if (parsedKeys.isSubsequenceOf(storedKeys)) continue
            var nextMessage = stored.rows.size
            stored.rows = mergeRoundRows(stored.rows, storedKeys, parsedKeys) { index ->
                val message = parsed.messages[index]
                var id: String
                do {
                    id = "${personId}_legacy_v2_${stored.id}_${nextMessage++}"
                } while (!messageIds.add(id))
                ChatMessageEntity(
                    id = id,
                    personId = personId,
                    roundId = stored.id,
                    role = message.role,
                    text = message.text,
                    epochMillis = stored.time ?: 0L,
                    dayKey = parsed.time?.toLocalDate()?.toString() ?: UNKNOWN_DAY
                )
            }
        }
    }
    return orderedRounds.sortedBy { it.time ?: 0L }.flatMap { it.rows }
}

private class StoredLegacyRound(
    val id: String,
    val time: Long?,
    var rows: List<ChatMessageEntity>,
    var sourceKey: String? = null
) {
    val messageKeys: List<LegacyChatMessage> get() = rows.map { LegacyChatMessage(it.role, it.text).matchKey() }
}

private fun mergeRoundRows(
    rows: List<ChatMessageEntity>,
    stored: List<LegacyChatMessage>,
    parsed: List<LegacyChatMessage>,
    createRow: (Int) -> ChatMessageEntity
): List<ChatMessageEntity> {
    if (stored.isSubsequenceOf(parsed)) {
        var index = 0
        return parsed.mapIndexed { position, key ->
            if (stored.getOrNull(index) == key) rows[index++] else createRow(position)
        }
    }

    // Marked fragments can each contribute rows around their shared subsequence.
    val shared = Array(stored.size + 1) { IntArray(parsed.size + 1) }
    for (i in stored.indices.reversed()) {
        for (j in parsed.indices.reversed()) {
            shared[i][j] = if (stored[i] == parsed[j]) 1 + shared[i + 1][j + 1]
            else maxOf(shared[i + 1][j], shared[i][j + 1])
        }
    }
    return buildList {
        var i = 0
        var j = 0
        while (i < stored.size && j < parsed.size) {
            when {
                stored[i] == parsed[j] -> {
                    add(rows[i++])
                    j++
                }
                shared[i + 1][j] >= shared[i][j + 1] -> add(rows[i++])
                else -> add(createRow(j++))
            }
        }
        addAll(rows.subList(i, rows.size))
        while (j < parsed.size) add(createRow(j++))
    }
}

// V1 写入时逐行去空白，匹配历史记录时沿用该口径，新增消息保留原始段落。
private fun LegacyChatMessage.matchKey(): LegacyChatMessage =
    copy(text = text.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString("\n"))

private fun List<LegacyChatMessage>.isSubsequenceOf(other: List<LegacyChatMessage>): Boolean {
    var matched = 0
    for (message in other) {
        if (getOrNull(matched) == message) matched++
    }
    return matched == size
}
