package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.domain.backup.ImportParseResult
import com.lovebrain.app.domain.backup.ImportRejection
import com.lovebrain.app.domain.backup.PORTABLE_FORMAT
import com.lovebrain.app.domain.backup.PORTABLE_VERSION
import com.lovebrain.app.domain.backup.PortableBackupParser
import com.lovebrain.app.domain.backup.StreamTooLargeException
import com.lovebrain.app.domain.backup.readBounded
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.feature.knowledge.calibrateTrend
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.TrendPoint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * 知识库 UI 层里不依赖 Android 的纯逻辑：导入边界、音频命名、文件台账、聊天过滤、内容解析、图鉴对照。
 * 这些规则是任务 B 数据正确性的核心，逐条钉住。
 */
class KnowledgePureLogicTest {

    // ———————————————— 导入边界 ————————————————

    private fun envelopeJson(format: String = PORTABLE_FORMAT, version: Int = PORTABLE_VERSION, names: List<String> = listOf("林小鹿")): String {
        val records = names.joinToString(",") { """{"id":"p_$it","name":"$it"}""" }
        return """{"format":"$format","version":$version,"avatarLibrary":"roles12","records":[$records],"pinned":null,"exportedAt":""}"""
    }

    @Test
    fun `valid backup parses and keeps every record`() {
        val result = PortableBackupParser.parse(envelopeJson(names = listOf("林小鹿", "小鱼")))
        assertTrue(result is ImportParseResult.Ready)
        assertEquals(2, (result as ImportParseResult.Ready).envelope.records.size)
    }

    @Test
    fun `malformed json is rejected as NotJson`() {
        assertEquals(ImportParseResult.Rejected(ImportRejection.NotJson), PortableBackupParser.parse("{not json"))
        assertEquals(ImportParseResult.Rejected(ImportRejection.NotJson), PortableBackupParser.parse(""))
    }

    @Test
    fun `wrong format or version is rejected`() {
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse(envelopeJson(format = "something-else"))
        )
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse(envelopeJson(version = 2))
        )
    }

    @Test
    fun `backup with no importable record is rejected`() {
        // 没有记录
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse("""{"format":"$PORTABLE_FORMAT","version":1,"records":[]}""")
        )
        // 只有空名记录
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse(envelopeJson(names = listOf("   ")))
        )
    }

    @Test
    fun `a blank name rejects a backup before a mixed batch can be imported`() {
        val json = """{"format":"$PORTABLE_FORMAT","version":1,"records":[{"id":"a","name":"  "},{"id":"b","name":"有效"}]}"""
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse(json)
        )
    }

    @Test
    fun `readBounded stops as soon as the limit is exceeded`() {
        val stream = ByteArrayInputStream(ByteArray(64))
        var thrown: StreamTooLargeException? = null
        try {
            readBounded(stream, limitBytes = 40)
        } catch (e: StreamTooLargeException) {
            thrown = e
        }
        assertNotNull("超过上限必须抛出", thrown)
        assertEquals(40L, thrown!!.limitBytes)
    }

    @Test
    fun `readBounded reads exactly the available bytes under the limit`() {
        val payload = ByteArray(100) { (it % 251).toByte() }
        val read = readBounded(ByteArrayInputStream(payload), limitBytes = 100)
        assertTrue(read.contentEquals(payload))
    }

    @Test
    fun `export file name follows the prototype pattern`() {
        assertEquals("persona-album-all-2026-12-06.zip", exportFileName(personOnly = false, today = "2026-12-06"))
        assertEquals("persona-album-person-2026-12-06.zip", exportFileName(personOnly = true, today = "2026-12-06"))
    }

    // ———————————————— 头像与补充互动 ————————————————

    @Test
    fun `legacy voice and note kinds map safely to other`() {
        assertEquals(listOf("MEET", "CALL", "GIFT", "OTHER"), SupplementKind.entries.map { it.name })
        assertEquals(SupplementKind.OTHER, SupplementKind.fromWire("voice"))
        assertEquals(SupplementKind.OTHER, SupplementKind.fromWire("note"))
        assertEquals(SupplementKind.GIFT, SupplementKind.fromWire("gift"))
        assertEquals(SupplementKind.CALL, SupplementKind.fromWire("通话"))
    }

    @Test
    fun `avatar file names are flat and unique per pick`() {
        val a = PrivateMediaKey.avatar("jpg")
        val b = PrivateMediaKey.avatar("jpg")
        assertTrue(a.startsWith(PrivateMediaKey.AVATAR_PREFIX) && !a.contains('/'))
        assertTrue(a.endsWith(".jpg"))
        assertTrue("每次选图必须是唯一不可变名", a != b)
        assertEquals("png", PrivateMediaKey.avatar("png").substringAfterLast('.'))
        assertEquals("webp", PrivateMediaKey.avatar("webp").substringAfterLast('.'))
    }

    @Test
    fun `photo mime rules accept heic heif jpg null and reject explicit non-images`() {
        assertEquals("image/png", PrivateMediaFormat.avatarMime("image/png"))
        assertEquals("image/jpeg", PrivateMediaFormat.avatarMime("image/JPEG"))
        assertEquals("image/jpeg", PrivateMediaFormat.avatarMime("image/jpg"))
        assertEquals("image/webp", PrivateMediaFormat.avatarMime("image/webp; charset=binary"))
        assertEquals("image/heic", PrivateMediaFormat.avatarMime("image/heic"))
        assertEquals("image/heif", PrivateMediaFormat.avatarMime("image/heif; charset=binary"))
        assertEquals("image/heic", PrivateMediaFormat.avatarMime("image/heic-sequence"))
        assertNull(PrivateMediaFormat.avatarMime("image/gif"))
        assertNull(PrivateMediaFormat.avatarMime("image/svg+xml"))
        assertNull(PrivateMediaFormat.avatarMime("audio/mpeg"))
        assertNull(PrivateMediaFormat.avatarMime(null))

        assertTrue(PrivateMediaFormat.isSupportedAvatarMime("image/heic"))
        assertTrue(PrivateMediaFormat.isSupportedAvatarMime("image/heif"))
        assertTrue(PrivateMediaFormat.isSupportedAvatarMime("image/jpg"))
        assertTrue(PrivateMediaFormat.isSupportedAvatarMime("image/*"))
        assertTrue(PrivateMediaFormat.isSupportedAvatarMime(null))
        assertTrue(PrivateMediaFormat.isSupportedAvatarMime("application/octet-stream"))
        assertFalse(PrivateMediaFormat.isSupportedAvatarMime("audio/mpeg"))
        assertFalse(PrivateMediaFormat.isSupportedAvatarMime("application/pdf"))
        assertFalse(PrivateMediaFormat.isSupportedAvatarMime("text/plain"))

        assertTrue(PrivateMediaFormat.isHeifMime("image/heic"))
        assertTrue(PrivateMediaFormat.isHeifMime("image/heif"))
        assertFalse(PrivateMediaFormat.isHeifMime("image/jpeg"))
        assertFalse(PrivateMediaFormat.isHeifMime(null))
    }

    @Test
    fun `settling an observed batch keeps files staged during cleanup`() {
        val before = SessionFileLedger().record("lb_avatar_a.jpg").record("lb_avatar_old.png")
        val later = before.record("lb_avatar_b.jpg")
        assertEquals(setOf("lb_avatar_b.jpg"), later.settled(before.written).written)
    }

    // ———————————————— 聊天过滤 ————————————————

    private fun message(day: String, id: String, text: String, role: MessageRole = MessageRole.OTHER) = ChatRecord(
        id = id, personId = PersonId("p"), roundId = RoundId("r"), role = role, text = text,
        epochMillis = 0L, dayKey = day
    )

    private val chats = listOf(
        ChatGroup("2026-11-26", listOf(message("2026-11-26", "1", "今天想吃寿喜烧"), message("2026-11-26", "2", "你上次提那家吗", MessageRole.SELF))),
        ChatGroup("2026-11-20", listOf(message("2026-11-20", "3", "刚看完一部剧")))
    )

    @Test
    fun `chat search is case insensitive and keeps only the matching message of a group`() {
        val hit = filterChats(chats, query = "寿喜烧", dayKey = null)
        assertEquals(1, hit.size)
        assertEquals("2026-11-26", hit[0].dayKey)
        // 组内只留命中的那条（对齐原型），不是整组保留
        assertEquals(1, hit[0].messages.size)
        assertEquals("今天想吃寿喜烧", hit[0].messages[0].text)
        assertTrue(filterChats(chats, query = "寿喜烧", dayKey = null)[0].messages.none { it.isMine() })
    }

    @Test
    fun `chat search drops groups with no matching message`() {
        val hit = filterChats(chats, query = "不存在的词", dayKey = null)
        assertTrue(hit.isEmpty())
    }

    @Test
    fun `day filter narrows before the keyword filter`() {
        val hit = filterChats(chats, query = "剧", dayKey = "2026-11-26")
        assertTrue("当天没有匹配词的组要整组丢弃", hit.isEmpty())
        assertEquals(1, filterChats(chats, query = "", dayKey = "2026-11-20").size)
    }

    @Test
    fun `chat day options are newest first and de-duplicated`() {
        val groups = chats + ChatGroup("2026-11-26", emptyList())
        assertEquals(listOf("2026-11-26", "2026-11-20"), chatDayOptions(groups))
    }

    @Test
    fun `message count reflects the filtered result`() {
        assertEquals(3, countMessages(chats))
        assertEquals(1, countMessages(filterChats(chats, "寿喜烧", null)))
    }

    // ———————————————— 融合时间线 ————————————————

    private fun supplement(id: String, date: String, text: String, kind: SupplementKind = SupplementKind.MEET, createdAtMillis: Long = 0L) =
        SupplementItem(id, PersonId("p"), date, kind, text, createdAtMillis)

    /** 固定时区：穿插规则要把 epoch 毫秒判成「哪一天」，不能跟着跑测试的机器时区漂。 */
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 2026-11-26 当天上海本地时间 `HH:mm` 的 epoch 毫秒。 */
    private fun at(time: String): Long = OffsetDateTime.parse("2026-11-26T$time+08:00").toInstant().toEpochMilli()

    private fun chat(id: String, time: String, text: String = "消息"): ChatRecord =
        message("2026-11-26", id, text).copy(epochMillis = at(time))

    private fun List<TimelineEntry>.ids(): List<String> = map {
        when (it) {
            is TimelineEntry.Chat -> it.record.id
            is TimelineEntry.Supplement -> it.item.id
        }
    }

    private fun TimelineDay.ids(): List<String> = entries.ids()

    @JvmName("timelineDayListIds")
    private fun List<TimelineDay>.ids(): List<String> = flatMap { it.entries.ids() }

    @Test
    fun `timeline merge unions chat days and supplement days in descending order`() {
        val merged = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(message("2026-11-26", "1", "寿喜烧")))),
            supplements = listOf(supplement("s1", "2026-11-30", "散步"), supplement("s2", "2026-11-26", "喝咖啡")),
            zoneId = zone
        )
        assertEquals(listOf("2026-11-30", "2026-11-26"), merged.map { it.dayKey })
        // 只有补充互动、没有聊天的日期也正常建组
        assertEquals(0, merged[0].messages.size)
        assertEquals(1, merged[0].supplements.size)
        assertEquals(1, merged[1].messages.size)
        assertEquals(1, merged[1].supplements.size)
        // entries 与两个投影说的是同一份数据
        assertEquals(1, merged[1].entries.count { it is TimelineEntry.Chat })
        assertEquals(listOf("寿喜烧"), merged[1].messages.map { it.text })
    }

    @Test
    fun `same-day supplements ascend by createdAtMillis and ids break ties`() {
        // 没有聊天的一天：同日创建的补充互动按创建时间升序，同刻再按 id 稳排
        val merged = mergeTimelineDays(
            chats = emptyList(),
            supplements = listOf(
                supplement("s_z", "2026-11-26", "晚", createdAtMillis = at("18:00")),
                supplement("s_b", "2026-11-26", "同刻乙", createdAtMillis = at("09:00")),
                supplement("s_a", "2026-11-26", "同刻甲", createdAtMillis = at("09:00"))
            ),
            zoneId = zone
        )
        assertEquals(listOf("s_a", "s_b", "s_z"), merged.single().ids())
        assertTrue(merged.single().messages.isEmpty())
    }

    @Test
    fun `timeline filter applies query and day to both chats and supplements`() {
        val days = mergeTimelineDays(
            chats = listOf(
                ChatGroup("2026-11-26", listOf(message("2026-11-26", "1", "今天想吃寿喜烧"))),
                ChatGroup("2026-11-20", listOf(message("2026-11-20", "2", "刚看完一部剧")))
            ),
            // s1 是「见面」、s2 是「其他」：下面按种类标签过滤时，两天才分得开
            supplements = listOf(
                supplement("s1", "2026-11-26", "喝咖啡", kind = SupplementKind.MEET),
                supplement("s2", "2026-11-15", "散步", kind = SupplementKind.OTHER)
            ),
            zoneId = zone
        )
        // 关键词同时命中聊天与补充互动，两种类型都保留
        val byQuery = filterTimeline(days, "咖啡", null) { it.kind.label }
        assertEquals(1, byQuery.size)
        assertTrue(byQuery[0].messages.isEmpty())
        assertEquals(listOf("s1"), byQuery[0].supplements.map { it.id })
        assertEquals(listOf("s1"), byQuery[0].entries.ids())
        // 日期筛选拿到当天的聊天 + 补充互动
        val byDay = filterTimeline(days, "", "2026-11-26") { it.kind.label }
        assertEquals(1, byDay.size)
        assertEquals(1, byDay[0].messages.size)
        assertEquals(1, byDay[0].supplements.size)
        // 全不命中 → 整天丢弃
        assertTrue(filterTimeline(days, "不存在的词", null) { it.kind.label }.isEmpty())
        // 种类标签也能命中：只有 s1 是「见面」，s2 那天不该被带上
        val byKind = filterTimeline(days, "见面", null) { it.kind.label }
        assertEquals(listOf("2026-11-26"), byKind.map { it.dayKey })
        assertEquals(listOf("s1"), byKind.single().supplements.map { it.id })
    }

    @Test
    fun `timeline entry count merges messages and supplements`() {
        val days = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(message("2026-11-26", "1", "a"), message("2026-11-26", "2", "b")))),
            supplements = listOf(supplement("s1", "2026-11-26", "c")),
            zoneId = zone
        )
        assertEquals(3, countTimelineEntries(days))
        assertEquals(3, days.single().entries.size)
    }

    // ———————————————— 时间线精确穿插 ————————————————

    @Test
    fun `same-day supplement lands exactly between the two chats it falls between`() {
        val day = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(chat("m1", "09:00"), chat("m2", "12:00"), chat("m3", "15:00")))),
            supplements = listOf(
                supplement("s_early", "2026-11-26", "早于所有聊天", createdAtMillis = at("08:00")),
                supplement("s_mid", "2026-11-26", "夹在中间", createdAtMillis = at("10:30")),
                supplement("s_late", "2026-11-26", "晚于所有聊天", createdAtMillis = at("16:00"))
            ),
            zoneId = zone
        ).single()
        assertEquals(listOf("s_early", "m1", "s_mid", "m2", "m3", "s_late"), day.ids())
        // 投影各自保持时间序，且合起来正好是 entries
        assertEquals(listOf("m1", "m2", "m3"), day.messages.map { it.id })
        assertEquals(listOf("s_early", "s_mid", "s_late"), day.supplements.map { it.id })
    }

    @Test
    fun `chat comes first when a supplement shares its exact timestamp`() {
        val day = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(chat("m1", "10:00"), chat("m2", "10:00")))),
            supplements = listOf(supplement("s1", "2026-11-26", "同刻", createdAtMillis = at("10:00"))),
            zoneId = zone
        ).single()
        // 同刻：聊天在前（且同刻的聊天之间按 id 稳排），补充互动紧随其后
        assertEquals(listOf("m1", "m2", "s1"), day.ids())
    }

    @Test
    fun `backfilled supplements go to the end of their day in ascending createdAtMillis then id`() {
        val day = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(chat("m1", "09:00")))),
            supplements = listOf(
                // 11-27 补录 11-26 的事：即使创建时刻晚于所有聊天，也不参与穿插
                supplement("s_back_z", "2026-11-26", "次日补录", createdAtMillis = OffsetDateTime.parse("2026-11-27T08:00+08:00").toInstant().toEpochMilli()),
                supplement("s_back_a", "2026-11-26", "次日补录", createdAtMillis = OffsetDateTime.parse("2026-11-27T08:00+08:00").toInstant().toEpochMilli()),
                // 没有创建时间（0 或负数）的旧数据同样是补录
                supplement("s_zero", "2026-11-26", "无时间戳"),
                supplement("s_neg", "2026-11-26", "负时间戳", createdAtMillis = -5L),
                // 真正当天创建的仍按时间穿插
                supplement("s_mid", "2026-11-26", "当天", createdAtMillis = at("08:00"))
            ),
            zoneId = zone
        ).single()
        assertEquals(listOf("s_mid", "m1", "s_neg", "s_zero", "s_back_a", "s_back_z"), day.ids())
    }

    @Test
    fun `supplement-only days stand alone as their own group`() {
        val merged = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(chat("m1", "09:00")))),
            supplements = listOf(supplement("s1", "2026-11-25", "没有聊天的一天"), supplement("s2", "2026-11-24", "也没有", createdAtMillis = at("09:00"))),
            zoneId = zone
        )
        assertEquals(listOf("2026-11-26", "2026-11-25", "2026-11-24"), merged.map { it.dayKey })
        val standalone = merged[1]
        assertTrue(standalone.messages.isEmpty())
        assertEquals(listOf("s1"), standalone.ids())
        assertFalse(standalone.isEmpty)
    }

    @Test
    fun `weave does not trust input order of chats or supplements`() {
        // 仓库按 rowid 读聊天（插入序）、补充互动两条读取路径一升一降：乱序输入必须得到同一个结果
        val shuffled = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(chat("m2", "12:00"), chat("m1", "09:00")))),
            supplements = listOf(
                supplement("s_late", "2026-11-26", "晚", createdAtMillis = at("13:00")),
                supplement("s_early", "2026-11-26", "早", createdAtMillis = at("10:00"))
            ),
            zoneId = zone
        )
        val ordered = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(chat("m1", "09:00"), chat("m2", "12:00")))),
            supplements = listOf(
                supplement("s_early", "2026-11-26", "早", createdAtMillis = at("10:00")),
                supplement("s_late", "2026-11-26", "晚", createdAtMillis = at("13:00"))
            ),
            zoneId = zone
        )
        assertEquals(listOf("m1", "s_early", "m2", "s_late"), shuffled.ids())
        assertEquals(ordered, shuffled)
    }

    @Test
    fun `the day boundary of a supplement follows the given zone`() {
        // 创建时刻 2026-11-26T00:30 上海时间 = 2026-11-25T16:30 UTC：按上海算 26 号当天，按 UTC 算就是 25 号补录到 26 号
        val created = OffsetDateTime.parse("2026-11-26T00:30+08:00").toInstant().toEpochMilli()
        val item = supplement("s1", "2026-11-26", "刚过午夜", createdAtMillis = created)
        val chats = listOf(ChatGroup("2026-11-26", listOf(chat("m1", "01:00"))))
        assertEquals(listOf("s1", "m1"), mergeTimelineDays(chats, listOf(item), zoneId = zone).single().ids())
        assertEquals(listOf("m1", "s1"), mergeTimelineDays(chats, listOf(item), zoneId = ZoneId.of("UTC")).single().ids())
    }

    @Test
    fun `search and day filters keep the woven order and drop empty days`() {
        val days = mergeTimelineDays(
            chats = listOf(
                ChatGroup("2026-11-26", listOf(chat("m1", "09:00", "早安"), chat("m2", "15:00", "晚上见，吃寿喜烧"))),
                ChatGroup(
                    "2026-11-25",
                    listOf(
                        message("2026-11-25", "m3", "早安").copy(
                            epochMillis = OffsetDateTime.parse("2026-11-25T09:00+08:00").toInstant().toEpochMilli()
                        )
                    )
                )
            ),
            supplements = listOf(
                supplement("s1", "2026-11-26", "见了面", SupplementKind.MEET, createdAtMillis = at("10:00")),
                supplement("s2", "2026-11-25", "打了电话", SupplementKind.CALL, createdAtMillis = OffsetDateTime.parse("2026-11-25T11:00+08:00").toInstant().toEpochMilli())
            ),
            zoneId = zone
        )
        assertEquals(listOf("m1", "s1", "m2", "m3", "s2"), days.ids())
        // 关键词只留命中项，但相对顺序不变
        assertEquals(listOf("s1", "m2"), filterTimeline(days, "见", null) { it.kind.label }.ids())
        assertEquals(listOf("m1", "m3"), filterTimeline(days, "早安", null) { it.kind.label }.ids())
        // 种类标签命中
        assertEquals(listOf("s2"), filterTimeline(days, "通话", null) { it.kind.label }.ids())
        // 日期筛选只留当天，穿插顺序照旧
        val byDay = filterTimeline(days, "", "2026-11-26") { it.kind.label }
        assertEquals(listOf("2026-11-26"), byDay.map { it.dayKey })
        assertEquals(listOf("m1", "s1", "m2"), byDay.ids())
        // 关键词与日期同时生效：25 号没有「见面」→ 整天丢弃
        assertTrue(filterTimeline(days, "见面", "2026-11-25") { it.kind.label }.isEmpty())
        // 全不命中 → 全部丢弃
        assertTrue(filterTimeline(days, "不存在的词", null) { it.kind.label }.isEmpty())
        // 计数跟着过滤结果走
        assertEquals(5, countTimelineEntries(days))
        assertEquals(2, countTimelineEntries(filterTimeline(days, "见", null) { it.kind.label }))
    }

    @Test
    fun `timeline day options union chats and supplements newest first`() {
        val options = timelineDayOptions(
            chats = listOf(ChatGroup("2026-11-26", emptyList())),
            supplements = listOf(supplement("s1", "2026-11-30", "散步"), supplement("s2", "2026-11-26", "喝咖啡"))
        )
        assertEquals(listOf("2026-11-30", "2026-11-26"), options)
    }
    @Test
    fun `self messages are mine`() {
        assertTrue(message("d", "1", "x", MessageRole.SELF).isMine())
        assertFalse(message("d", "1", "x", MessageRole.OTHER).isMine())
    }

    @Test
    fun `trend short date strips the year`() {
        assertEquals("11.26", shortDate("2026-11-26"))
        assertEquals("raw", shortDate("raw"))
    }

    @Test
    fun `energy verdict has three bands`() {
        assertEquals("你更主动", energyVerdict(57))
        assertEquals("对方更主动", energyVerdict(43))
        assertEquals("彼此呼应", energyVerdict(44))
        assertEquals("彼此呼应", energyVerdict(56))
    }

    @Test
    fun `life editor keeps existing ids and allocates new ids without colliding`() {
        val existing = listOf(LifeItem("L1", "日常", "旧内容"), LifeItem("L5", "兴趣", "旧兴趣"))
        val rows = listOf(
            EditableLifeRow(id = "L1", category = "日常", content = "旧内容"),
            EditableLifeRow(id = "L5", category = "兴趣", content = "新兴趣"),
            EditableLifeRow(category = "饮食", content = "咖啡 | 茶")
        )
        val saved = (ContentEditing.buildStructuredLife(rows, existing) as StructuredBuildResult.Success).value
        assertEquals(listOf("L1", "L5", "L6"), saved.map { it.id })
        assertEquals("咖啡 | 茶", saved.last().content)
    }

    @Test
    fun `structured editors reject overflow before storage can truncate rows`() {
        val lives = List(201) { EditableLifeRow(content = "生活") }
        val memories = List(201) { EditableMemoryRow(fullDate = "2026-12-01", title = "共同记忆") }
        val traits = List(5) { EditableTraitRow(label = "维度", value = "观察") }
        assertTrue(ContentEditing.buildStructuredLife(lives, emptyList()) is StructuredBuildResult.Error)
        assertTrue(ContentEditing.buildStructuredMemories(memories, emptyList()) is StructuredBuildResult.Error)
        assertTrue(ContentEditing.buildStructuredObservation("", "", "", traits, "") is StructuredBuildResult.Error)
    }

    @Test
    fun `empty optional structured cards can be cleared`() {
        val observation = ContentEditing.buildStructuredObservation("", "", "", emptyList(), "")
        assertNull((observation as StructuredBuildResult.Success).value)
        assertNull(ContentEditing.buildStructuredRecent("", "", emptyList(), "", null))
        assertNull(ContentEditing.buildInsight("  ", ""))
    }

    @Test
    fun `supplement date validation rejects malformed input`() {
        assertTrue(isValidSupplementDate("2026-12-06"))
        assertFalse(isValidSupplementDate("2026-13-40"))
        assertFalse(isValidSupplementDate(""))
        assertFalse(isValidSupplementDate("昨天"))
    }

    // ———————————————— 补充互动排序 ————————————————

    @Test
    fun `supplements sort newest date first then by id`() {
        val items = listOf(
            SupplementItem("b", PersonId("p"), "2026-01-01", SupplementKind.MEET, ""),
            SupplementItem("c", PersonId("p"), "2026-03-01", SupplementKind.CALL, ""),
            SupplementItem("a", PersonId("p"), "2026-01-01", SupplementKind.GIFT, "")
        )
        assertEquals(listOf("c", "b", "a"), sortedSupplements(items).map { it.id })
    }

    @Test
    fun `same day supplements sort newest createdAtMillis first`() {
        val items = listOf(
            SupplementItem("sup_z", PersonId("p"), "2026-03-01", SupplementKind.MEET, "早", createdAtMillis = 100L),
            SupplementItem("sup_a", PersonId("p"), "2026-03-01", SupplementKind.CALL, "晚", createdAtMillis = 200L)
        )
        assertEquals(listOf("sup_a", "sup_z"), sortedSupplements(items).map { it.id })
    }

    // ———————————————— 结构化内容编辑校验 ————————————————

    @Test
    fun `structured memories keep all three states, legacy null, and blank content without dropping rows`() {
        val existing = listOf(
            MemoryItem("M1", "2026-01-01", "约看展", "", MemoryStatus.PLANNED),
            MemoryItem("M2", "2026-01-02", "旧状态", "内容", null),
            MemoryItem("M3", "2026-01-03", "爽约", "改期", MemoryStatus.CANCELLED)
        )
        val rows = listOf(
            EditableMemoryRow("k1", "M1", "2026-01-01", "约看展（更新）", "", MemoryStatus.PLANNED, "2026-01-01"),
            EditableMemoryRow("k2", "M2", "2026-01-02", "旧状态", "内容", null, "2026-01-02"),
            EditableMemoryRow("k3", "M3", "2026-01-03", "爽约", "改期", MemoryStatus.CANCELLED, "2026-01-03"),
            EditableMemoryRow("k4", null, "2026-02-01", "新记忆", "", MemoryStatus.OCCURRED, null)
        )
        val result = ContentEditing.buildStructuredMemories(rows, existing)
        assertTrue(result is StructuredBuildResult.Success)
        val saved = (result as StructuredBuildResult.Success).value
        assertEquals(4, saved.size)
        assertEquals(listOf("M1", "M2", "M3", "M4"), saved.map { it.id })
        assertEquals(listOf(MemoryStatus.PLANNED, null, MemoryStatus.CANCELLED, MemoryStatus.OCCURRED), saved.map { it.status })
    }

    @Test
    fun `structured editors reject incomplete rows explicitly instead of dropping them silently`() {
        val lifeRes = ContentEditing.buildStructuredLife(
            listOf(EditableLifeRow("k1", "L1", "日常", "")),
            emptyList()
        )
        assertTrue(lifeRes is StructuredBuildResult.Error)

        val memRes = ContentEditing.buildStructuredMemories(
            listOf(EditableMemoryRow("k1", null, "2026-13-40", "标题", "", MemoryStatus.OCCURRED, null)),
            emptyList()
        )
        assertTrue(memRes is StructuredBuildResult.Error)

        val obsRes = ContentEditing.buildStructuredObservation(
            label = "温柔",
            title = "观察",
            description = "描述",
            traits = listOf(EditableTraitRow("k1", "沟通", "")),
            advice = ""
        )
        assertTrue(obsRes is StructuredBuildResult.Error)
    }

    // ———————————————— 趋势校准与焦点同步 ————————————————

    @Test
    fun `calibrateTrend prevents a single short message day from spiking to 100`() {
        val singleMsgChats = listOf(
            ChatGroup("2026-11-20", listOf(message("2026-11-20", "1", "嗨"))),
            ChatGroup("2026-11-21", listOf(message("2026-11-21", "2", "早安")))
        )
        val rawTrend = listOf(TrendPoint("2026-11-20", 100), TrendPoint("2026-11-21", 100))
        val calibrated = calibrateTrend(rawTrend, singleMsgChats)
        assertEquals(2, calibrated.size)
        assertTrue("单条消息日不应拉满 100：${calibrated[0].score}", calibrated[0].score < 30)
        assertTrue("单条消息日不应拉满 100：${calibrated[1].score}", calibrated[1].score < 30)
        assertEquals(rawTrend, calibrateTrend(rawTrend, emptyList()))
    }

    @Test
    fun `trend nearestPointIndex forgives edge taps and uses 2D radius for steep points`() {
        val points = listOf(
            TrendPoint("2026-11-20", 20),
            TrendPoint("2026-11-21", 80),
            TrendPoint("2026-11-22", 50)
        )
        val pad = 20f
        val step = 50f
        val height = 138f
        val hitRadius = 40f
        // 点 0 在 x=20，边缘向左偏移 30px (=0.6*step <= 0.65*step) 仍直接命中
        assertEquals(0, TrendLayout.nearestPointIndex(points, tapX = -10f, tapY = 10f, scrollPx = 0f, padPx = pad, stepPx = step, canvasHeightPx = height, hitRadiusPx = hitRadius))
        // 点 2 在 x=120、score=50 (y=66.5)，边缘向右偏移 36px (0.72*step) 且纵向接近 → 2D 半径命中
        assertEquals(2, TrendLayout.nearestPointIndex(points, tapX = 156f, tapY = 69f, scrollPx = 0f, padPx = pad, stepPx = step, canvasHeightPx = height, hitRadiusPx = hitRadius))
        // 同样的横向偏移 36px 但纵向偏离过大 → 超过 2D 半径不误触
        assertNull(TrendLayout.nearestPointIndex(points, tapX = 156f, tapY = 115f, scrollPx = 0f, padPx = pad, stepPx = step, canvasHeightPx = height, hitRadiusPx = hitRadius))
        // 空列表安全返回 null
        assertNull(TrendLayout.nearestPointIndex(emptyList(), tapX = 20f, tapY = 20f, scrollPx = 0f, padPx = pad, stepPx = step, canvasHeightPx = height, hitRadiusPx = hitRadius))
    }

    @Test
    fun `radar vertex hit test picks closest vertex within threshold and rejects far taps`() {
        assertTrue(RADAR_HIT_RADIUS_DP >= 24f)
        val vertices = listOf(
            Offset(100f, 40f),
            Offset(150f, 80f),
            Offset(130f, 140f),
            Offset(70f, 140f),
            Offset(50f, 80f)
        )
        assertEquals(0, nearestRadarVertexIndex(vertices, tapX = 108f, tapY = 45f, maxDistancePx = 28f))
        assertEquals(2, nearestRadarVertexIndex(vertices, tapX = 120f, tapY = 132f, maxDistancePx = 28f))
        assertNull(nearestRadarVertexIndex(vertices, tapX = 100f, tapY = 100f, maxDistancePx = 28f))
        assertNull(nearestRadarVertexIndex(emptyList(), tapX = 100f, tapY = 100f, maxDistancePx = 28f))
        assertNull(nearestRadarVertexIndex(vertices, tapX = 100f, tapY = 40f, maxDistancePx = 0f))
    }

    // ———————————————— 详情封面布局防回归 ————————————————

    /** 详情封面源码，去掉行注释——说明文字里的 `heightIn` / `weight` / `matchParentSize` 不该触发守卫。 */
    private fun detailCoverSource(): String {
        val root = File("src/main/java/com/lovebrain/app")
            .takeIf { it.isDirectory }
            ?: File("app/src/main/java/com/lovebrain/app")
        assertTrue("找不到主源码目录：$root", root.isDirectory)
        val file = File(root, "ui/knowledge/KnowledgeDetailCover.kt")
        assertTrue("找不到详情封面源码：$file", file.isFile)
        return file.readLines(Charsets.UTF_8).joinToString("\n") { it.substringBefore("//") }
    }

    /** `Box(modifier = Modifier.matchParentSize()) { … }` 这一整块（含花括号内的内容）。 */
    private fun matchParentBlock(src: String): String {
        val open = src.indexOf("Modifier.matchParentSize()")
        assertTrue("封面必须有一个 matchParentSize 盒来装满铺层", open >= 0)
        assertEquals("matchParentSize 盒只能有一个", -1, src.indexOf("Modifier.matchParentSize()", open + 1))
        val body = src.indexOf('{', open)
        var depth = 0
        for (i in body until src.length) {
            when (src[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return src.substring(open, i + 1)
                }
            }
        }
        throw AssertionError("matchParentSize 盒的花括号没有配平")
    }

    /**
     * v1.5.3 线上回归的根因：封面躺在 verticalScroll 列里（高度上限无穷），右侧立绘按位图固有高度（500dp 上下）参与定尺寸，
     * 把封面撑爆。旧解法是 `.height(手算的精确值)` 钉死——代价是高度公式必须复刻整条左栏的测量，漏一段就裁切或缩图。
     *
     * 现解法直击根因：房间图 / 立绘 / 遮罩这些满铺层一律放进 `matchParentSize` 盒。按 Box 的测量顺序，
     * `matchParentSize` 子项不参与父尺寸计算（先量其余子项定出盒子尺寸，再拿这个固定尺寸去量它们），
     * 所以位图再高也撑不动封面；封面的高度只由左栏文字决定，`heightIn(min = 177dp)` 只是内容偏少时的视觉下限。
     */
    @Test
    fun `detail cover keeps full-bleed layers out of sizing so the portrait can never stretch it`() {
        val src = detailCoverSource()
        val fullBleed = matchParentBlock(src)
        listOf("CoverBackdrop()", "CoverPortrait(", "coverSideShade(palette)", "coverBottomShade()").forEach { layer ->
            assertTrue("满铺层 $layer 必须在 matchParentSize 盒内（否则立绘会按位图高度撑爆封面）", layer in fullBleed)
        }
        // 参与定尺寸的只有左栏文字与阶段标：它们必须在盒外，封面高度才等于左栏实高
        val outside = src.removeRange(src.indexOf(fullBleed), src.indexOf(fullBleed) + fullBleed.length)
        assertTrue("左栏信息块必须在 matchParentSize 盒外（它决定封面高度）", "CoverLeftIdentity(" in outside)
        assertFalse("左栏信息块不得进入 matchParentSize 盒", "CoverLeftIdentity(" in fullBleed)
        assertTrue(
            "封面容器必须给下限 .heightIn(min = KnowledgeSpec.COVER_HEIGHT)",
            ".heightIn(min = KnowledgeSpec.COVER_HEIGHT)" in outside
        )
        assertFalse(
            "KnowledgeDetailCover.kt 不得再用 .height(…) 钉死高度：手算的预测高度一漏段就裁切 / 缩图",
            Regex("""\.height\(""").containsMatchIn(src)
        )
        assertEquals("内容不足时的封面下限维持 177dp 视觉密度", 177.dp, KnowledgeSpec.COVER_HEIGHT)
    }

    /**
     * MBTI / 星座展牌：紧跟标签下方，`Row(spacedBy(COVER_SYMBOL_GAP))` 里两枚固定宽并排。
     * 展牌行 `weight(1f)` 会沉到左栏底部（封面被撑高时即白底区，白字隐身）；展牌 `weight(1f)` 平分宽度会把展牌硬拉宽。
     */
    @Test
    fun `mbti and zodiac symbols sit side by side at a fixed width without weight`() {
        val src = detailCoverSource()
        val firstSymbol = src.indexOf("CatalogSymbol(")
        val rowStart = src.lastIndexOf("Row(", firstSymbol)
        assertTrue("找不到包着展牌的 Row", rowStart >= 0)
        val rowBlock = src.substring(rowStart, firstSymbol)
        assertTrue(
            "展牌行间距必须是 Arrangement.spacedBy(KnowledgeSpec.COVER_SYMBOL_GAP)",
            "spacedBy(KnowledgeSpec.COVER_SYMBOL_GAP)" in rowBlock
        )
        assertEquals("封面上不应再有任何 weight", 0, Regex("""\.weight\(""").findAll(src).count())
        assertEquals("两枚展牌都必须固定宽", 2, Regex("""\.width\(KnowledgeSpec\.COVER_SYMBOL_WIDTH\)""").findAll(src).count())
        assertEquals("展牌点击回调：MBTI", 1, Regex("""onClick = callbacks\.onPickMbti""").findAll(src).count())
        assertEquals("展牌点击回调：星座", 1, Regex("""onClick = callbacks\.onPickZodiac""").findAll(src).count())
        assertEquals("展牌 testTag：MBTI", 1, Regex("""testTag\(KnowledgeTags\.MBTI_BADGE\)""").findAll(src).count())
        assertEquals("展牌 testTag：星座", 1, Regex("""testTag\(KnowledgeTags\.ZODIAC_BADGE\)""").findAll(src).count())
        assertEquals("两枚展牌都必须按 COVER_SYMBOL_ART 给图高", 2, Regex("""artSize = KnowledgeSpec\.COVER_SYMBOL_ART""").findAll(src).count())
    }

    /**
     * 封面图对齐昵称：展牌贴起边（起边内边距为 0），展牌槽与昵称同处一个左栏、共用 [KnowledgeSpec.NAMEBLOCK_START] 起边内边距，
     * 所以昵称左缘 = 展牌槽起边 = 首枚方图左缘。居中摆放时图两侧各空出「(槽宽 − 图宽) ÷ 2」，首枚图被推离昵称、两图之间被拉宽——
     * 这正是旧版 27dp 图放进 72dp 槽的缺陷，这里逐条钉死。
     */
    @Test
    fun `cover symbols align their leading edge with the name and pack tightly`() {
        val src = detailCoverSource()
        assertEquals(
            "两枚展牌都必须贴起边",
            2,
            Regex("""align = CatalogSymbolAlign\.Leading""").findAll(src).count()
        )
        assertEquals("贴起边时起边内边距必须为 0（槽起边即图起边）", 0.dp, CatalogSymbolLayout.startPadding(CatalogSymbolAlign.Leading))
        assertEquals(
            "居中时保留原起边内边距（《我的》页排版不变）",
            CatalogSymbolLayout.PLATE_PADDING_H,
            CatalogSymbolLayout.startPadding(CatalogSymbolAlign.Center)
        )
        // 左栏只有一个起边内边距来源：昵称 / 元信息 / 标签块 / 展牌行都是 Column 的直接子项，展牌行自身不得再带起边或横向 padding，
        // 否则展牌行的左缘会偏离昵称左缘。定位展牌行要从第一枚 CatalogSymbol 往回找最近的 `Row(`（不是 `FlowRow(`——标签块也是 Row 结尾）
        val identityBody = src.substring(src.indexOf("private fun CoverLeftIdentity("))
        val firstSymbol = identityBody.indexOf("CatalogSymbol(")
        assertTrue("找不到 CoverLeftIdentity 里的展牌", firstSymbol >= 0)
        val rowStartInIdentity = identityBody.lastIndexOf("Row(", firstSymbol)
        assertFalse(
            "展牌行不能定位到标签块的 FlowRow 上",
            rowStartInIdentity >= "Flow".length &&
                identityBody.substring(rowStartInIdentity - "Flow".length, rowStartInIdentity) == "Flow"
        )
        val rowHeader = identityBody.substring(rowStartInIdentity, firstSymbol)
        assertTrue(
            "展牌行只允许上间距，不得带起边 / 横向 padding",
            "Modifier.padding(top = KnowledgeSpec.COVER_SYMBOLS_TOP)" in rowHeader &&
                Regex("""padding\((?:start|horizontal|end)\s*=""").containsMatchIn(rowHeader).not()
        )

        // 槽宽必须装得下顶满高度的横图：图高 × MBTI 最大宽高比（303/262）≤ 槽宽 − 止边内边距，否则图被压窄、高度随之缩水发糊
        val artWidth = KnowledgeSpec.COVER_SYMBOL_WIDTH - CatalogSymbolLayout.PLATE_PADDING_H
        val mbtiWidestAspect = 303f / 262f
        assertTrue(
            "展牌槽内宽 ${artWidth}dp 必须装得下 ${KnowledgeSpec.COVER_SYMBOL_ART}dp 高的最宽 MBTI 图（宽高比 $mbtiWidestAspect）",
            artWidth.value >= KnowledgeSpec.COVER_SYMBOL_ART.value * mbtiWidestAspect
        )
        // 两枚图之间的净距 = 行间距 + 止边内边距，不得再被居中留白拉宽
        val artGap = KnowledgeSpec.COVER_SYMBOL_GAP + CatalogSymbolLayout.PLATE_PADDING_H
        assertTrue("两枚图之间的净距 ${artGap}dp 必须紧凑（≤ 16dp）", artGap.value <= 16f)

        // 图高对齐《我的》页 56dp 质感；上下内边距 + 图 + 字间距 + 两行字构成展牌实高 = 6 + 56 + 1 + 12 + 11 + 6
        assertEquals("封面展牌图高对齐《我的》页 56dp", 56.dp, KnowledgeSpec.COVER_SYMBOL_ART)
        val symbolHeight = CatalogSymbolLayout.PLATE_PADDING_V * 2 + KnowledgeSpec.COVER_SYMBOL_ART +
            CatalogSymbolLayout.TEXT_GAP +
            with(Density(1f, 1f)) {
                CatalogSymbolSpec.VALUE_STYLE.lineHeight.toDp() + CatalogSymbolSpec.SUBTITLE_STYLE.lineHeight.toDp()
            }
        assertEquals("单枚展牌实高", 92.dp, symbolHeight)
        assertTrue("展牌实高必须满足 48dp 触控热区", symbolHeight >= 48.dp)
    }

    /**
     * 封面图不得被缩成糊图：封面不给展牌限高（高度由内容决定），所以 [catalogArtHeight] 必须原样返回期望图高，
     * 既不落到 [CatalogSymbolLayout.ART_MIN] 的下限、也不被某个「剩余高度」压缩。大字号下同理——变高的只有两行字。
     */
    @Test
    fun `cover symbols never shrink their art below the requested size`() {
        val textHeight = with(Density(1f, 1f)) {
            CatalogSymbolSpec.VALUE_STYLE.lineHeight.toDp() + CatalogSymbolLayout.TEXT_GAP +
                CatalogSymbolSpec.SUBTITLE_STYLE.lineHeight.toDp()
        }
        assertEquals(
            "不限高时图高就是 COVER_SYMBOL_ART",
            KnowledgeSpec.COVER_SYMBOL_ART,
            catalogArtHeight(KnowledgeSpec.COVER_SYMBOL_ART, Dp.Infinity, textHeight)
        )
        assertTrue("封面图高必须明显大于可缩下限，才谈得上清晰", KnowledgeSpec.COVER_SYMBOL_ART >= CatalogSymbolLayout.ART_MIN * 3)

        // 按真实资产宽高比走一遍适配：横图 MBTI 顶满高度、竖图星座按高度收窄，两枚图高度一致
        val boxWidth = KnowledgeSpec.COVER_SYMBOL_WIDTH - CatalogSymbolLayout.PLATE_PADDING_H
        val (mbtiW, mbtiH) = catalogArtFrame(boxWidth, KnowledgeSpec.COVER_SYMBOL_ART, 303f / 262f)
        assertEquals("最宽的 MBTI 图顶满高度", KnowledgeSpec.COVER_SYMBOL_ART, mbtiH)
        assertEquals("最宽的 MBTI 图宽度 = 高 × 宽高比", KnowledgeSpec.COVER_SYMBOL_ART * (303f / 262f), mbtiW)
        val (zodiacW, zodiacH) = catalogArtFrame(boxWidth, KnowledgeSpec.COVER_SYMBOL_ART, 279f / 331f)
        assertEquals("最窄的星座图同样顶满高度", KnowledgeSpec.COVER_SYMBOL_ART, zodiacH)
        assertEquals("星座图按高度收窄", KnowledgeSpec.COVER_SYMBOL_ART * (279f / 331f), zodiacW)
    }
}
