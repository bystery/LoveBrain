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
import com.lovebrain.app.feature.knowledge.CatalogKind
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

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

    @Test
    fun `timeline merge unions chat days and supplement days in descending order`() {
        val merged = mergeTimelineDays(
            chats = listOf(ChatGroup("2026-11-26", listOf(message("2026-11-26", "1", "寿喜烧")))),
            supplements = listOf(supplement("s1", "2026-11-30", "散步"), supplement("s2", "2026-11-26", "喝咖啡"))
        )
        assertEquals(listOf("2026-11-30", "2026-11-26"), merged.map { it.dayKey })
        // 只有补充互动、没有聊天的日期也正常建组
        assertEquals(0, merged[0].messages.size)
        assertEquals(1, merged[0].supplements.size)
        assertEquals(1, merged[1].messages.size)
        assertEquals(1, merged[1].supplements.size)
    }

    @Test
    fun `timeline supplements within a day keep newest createdAtMillis first`() {
        val merged = mergeTimelineDays(emptyList(), listOf(
            supplement("sup_z", "2026-03-01", "早", createdAtMillis = 100L),
            supplement("sup_a", "2026-03-01", "晚", createdAtMillis = 200L)
        ))
        assertEquals(listOf("sup_a", "sup_z"), merged.single().supplements.map { it.id })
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
            )
        )
        // 关键词同时命中聊天与补充互动，两种类型都保留
        val byQuery = filterTimeline(days, "咖啡", null) { it.kind.label }
        assertEquals(1, byQuery.size)
        assertTrue(byQuery[0].messages.isEmpty())
        assertEquals(listOf("s1"), byQuery[0].supplements.map { it.id })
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
            supplements = listOf(supplement("s1", "2026-11-26", "c"))
        )
        assertEquals(3, countTimelineEntries(days))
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

    // ———————————————— 图鉴对照 ————————————————

    @Test
    fun `zodiac names pair with the matching asset key`() {
        // 按下标配对会把「白羊座」配上「水瓶座」的图；这里逐对钉住
        assertEquals("images/zodiac-aries.webp", KnowledgeCatalog.find(CatalogKind.ZODIAC, "白羊座")?.assetPath)
        assertEquals("images/zodiac-cancer.webp", KnowledgeCatalog.find(CatalogKind.ZODIAC, "巨蟹座")?.assetPath)
        assertEquals("images/zodiac-pisces.webp", KnowledgeCatalog.find(CatalogKind.ZODIAC, "双鱼座")?.assetPath)
        assertEquals(12, KnowledgeCatalog.zodiac.size)
        assertEquals(12, KnowledgeCatalog.zodiac.map { it.assetPath }.toSet().size)
    }

    @Test
    fun `mbti entries match the registry order and images`() {
        assertEquals(16, KnowledgeCatalog.mbti.size)
        assertEquals("images/mbti-INTJ.webp", KnowledgeCatalog.find(CatalogKind.MBTI, "INTJ")?.assetPath)
        assertEquals("建筑师", KnowledgeCatalog.find(CatalogKind.MBTI, "INTJ")?.title)
        assertNull(KnowledgeCatalog.find(CatalogKind.MBTI, "XXXX"))
        assertNull(KnowledgeCatalog.find(CatalogKind.ZODIAC, null))
    }

    @Test
    fun `zodiac entries carry their element as the note and never repeat the name twice`() {
        // 原型瓦片是 `<b>星座名</b><small>ZOD[v][0]</small>`：主文是落盘值，副文是元素。
        // 星座条目的 value 与 title 同为「白羊座」，副文若取 title 就会上下两行都显示星座名
        assertEquals("白羊座", KnowledgeCatalog.find(CatalogKind.ZODIAC, "白羊座")?.title)
        assertEquals("火象星座", KnowledgeCatalog.find(CatalogKind.ZODIAC, "白羊座")?.note)
        assertEquals("土象星座", KnowledgeCatalog.find(CatalogKind.ZODIAC, "金牛座")?.note)
        assertEquals("风象星座", KnowledgeCatalog.find(CatalogKind.ZODIAC, "双子座")?.note)
        assertEquals("水象星座", KnowledgeCatalog.find(CatalogKind.ZODIAC, "巨蟹座")?.note)
        KnowledgeCatalog.zodiac.forEach { entry ->
            assertTrue("副文不得与主文重复：${entry.value}", entry.note != entry.value && entry.note != entry.title)
        }
        // 黄道序每四个一轮元素
        val elements = listOf("火象星座", "土象星座", "风象星座", "水象星座")
        KnowledgeCatalog.zodiac.forEachIndexed { index, entry ->
            assertEquals(elements[index % 4], entry.note)
        }
    }

    @Test
    fun `mbti entries have a chinese title distinct from the stored value`() {
        // 原型 `<b>INTJ</b><small>MB[v][0]</small>` 的副文是中文名，落在 title 上
        assertEquals("建筑师", KnowledgeCatalog.find(CatalogKind.MBTI, "INTJ")?.title)
        KnowledgeCatalog.mbti.forEach { entry ->
            assertTrue("副文不得与主文重复：${entry.value}", entry.title != entry.value)
        }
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
    fun `syncFocusOnScroll keeps focus inside the paged window`() {
        val step = TrendLayout.step(320f, 19f)
        assertEquals(6, TrendLayout.syncFocusOnScroll(0f, step, 10))
        assertEquals(9, TrendLayout.syncFocusOnScroll(TrendLayout.maxScroll(320f, 19f, 10, step), step, 10))
    }

    // ———————————————— 能量环 ————————————————

    @Test
    fun `ring arc keeps the colour boundary centred on top for any ratio`() {
        // 起点 = 270 − r×1.8，弧长 = r×3.6（原型 conic-gradient）
        assertEquals(270f to 0f, ringArc(0))
        assertEquals(180f to 180f, ringArc(50))
        assertEquals(90f to 360f, ringArc(100))
        assertEquals(167.4f to 205.2f, ringArc(57))
    }

    @Test
    fun `ring arc clamps out of range ratios instead of drawing a broken arc`() {
        assertEquals(ringArc(0), ringArc(-5))
        assertEquals(ringArc(100), ringArc(150))
    }

    @Test
    fun `ring value and note never fake a zero for a missing ratio`() {
        assertEquals("—", ringValue(null))
        assertEquals("待积累", ringNote(null))
        assertEquals("57:43", ringValue(57))
        assertEquals("你更主动", ringNote(57))
        assertEquals("0:100", ringValue(0))
        assertEquals("对方更主动", ringNote(0))
    }

    // ———————————————— 趋势图窗口 ————————————————

    private val tenPoints = (1..10).map { TrendPoint(date = "2026-01-%02d".format(it), score = it * 10) }

    @Test
    fun `trend window shows seven points spaced across the viewport`() {
        // step = (视口 − 2×19) / 6
        assertEquals(47f, TrendLayout.step(320f, 19f), 0.001f)
        // 视口放不下时不除零
        assertEquals(1f, TrendLayout.step(10f, 19f), 0.001f)
    }

    @Test
    fun `trend visible range starts at the oldest point and steps by whole windows`() {
        val step = TrendLayout.step(320f, 19f)
        assertEquals(0..6, TrendLayout.visibleRange(0f, step, 10))
        // 滚过两个步距 → 从第 3 个点开始
        assertEquals(2..8, TrendLayout.visibleRange(step * 2f, step, 10))
        // 滚过头也不会越过最后一个点：起点钳到最后一个点，区间收成单点
        assertEquals(9..9, TrendLayout.visibleRange(step * 9f, step, 10))
        assertEquals(IntRange.EMPTY, TrendLayout.visibleRange(0f, step, 0))
    }

    @Test
    fun `trend max scroll is the overflow beyond one viewport`() {
        val step = TrendLayout.step(320f, 19f)
        // 总宽 = 19 + 9×47 + 19 = 461；可滚动 = 461 − 320 = 141
        assertEquals(141f, TrendLayout.maxScroll(320f, 19f, 10, step), 0.001f)
        // 点数少到不满一屏时不可滚动
        assertEquals(0f, TrendLayout.maxScroll(320f, 19f, 5, step), 0.001f)
    }

    @Test
    fun `trend range label names the first and last visible dates`() {
        val step = TrendLayout.step(320f, 19f)
        assertEquals("01.01 – 01.07", TrendLayout.rangeLabel(tenPoints, 0f, step))
        assertEquals("01.04 – 01.10", TrendLayout.rangeLabel(tenPoints, TrendLayout.maxScroll(320f, 19f, 10, step), step))
    }

    @Test
    fun `trend y axis scales the prototype viewBox to the canvas height`() {
        // y = (112 − v×0.91) × (画布高 / 138)
        assertEquals(112f, TrendLayout.yOf(0, 138f), 0.001f)
        assertEquals(21f, TrendLayout.yOf(100, 138f), 0.001f)
        assertEquals(56f, TrendLayout.yOf(0, 69f), 0.001f)
        // 越界分值钳在 0..100
        assertEquals(TrendLayout.yOf(100, 138f), TrendLayout.yOf(150, 138f), 0.001f)
    }
}
