package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.feature.knowledge.CatalogKind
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
    fun `records with blank names are dropped but valid ones survive`() {
        val json = """{"format":"$PORTABLE_FORMAT","version":1,"records":[{"id":"a","name":"  "},{"id":"b","name":"有效"}]}"""
        val result = PortableBackupParser.parse(json) as ImportParseResult.Ready
        assertEquals(2, result.envelope.records.size)
        assertTrue(result.envelope.records.any { it.name == "有效" })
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
        assertEquals("persona-album-all-2026-12-06.json", exportFileName(personOnly = false, today = "2026-12-06"))
        assertEquals("persona-album-person-2026-12-06.json", exportFileName(personOnly = true, today = "2026-12-06"))
    }

    // ———————————————— 音频命名 ————————————————

    @Test
    fun `audio file names are flat, owned and unique per write`() {
        val recorded = SupplementAudioFiles.newRecordedName()
        val uploaded = SupplementAudioFiles.newUploadedName("mp3")
        listOf(recorded, uploaded).forEach { name ->
            assertFalse("openFileOutput 不接受路径分隔符：$name", name.contains('/'))
            assertTrue("必须带本层前缀：$name", name.startsWith(SupplementAudioFiles.PREFIX))
        }
        assertEquals("m4a", recorded.substringAfterLast('.'))
        assertEquals("mp3", uploaded.substringAfterLast('.'))
        // 编辑已有互动时重录会再写一次：唯一名才不会覆盖库里正被引用的那份
        assertTrue("每次写入必须是唯一名", SupplementAudioFiles.newRecordedName() != recorded)
    }

    @Test
    fun `avatar file names are flat and unique per pick`() {
        val a = newAvatarFileName("image/jpeg")
        val b = newAvatarFileName("image/jpeg")
        assertTrue(a.startsWith(AVATAR_FILE_PREFIX) && !a.contains('/'))
        assertTrue(a.endsWith(".jpg"))
        assertTrue("每次选图必须是唯一不可变名", a != b)
        assertEquals("png", newAvatarFileName("image/png").substringAfterLast('.'))
        assertEquals("webp", newAvatarFileName("image/webp").substringAfterLast('.'))
    }

    @Test
    fun `audio mime whitelist maps to extensions and rejects the rest`() {
        assertEquals("mp3", audioExtensionFor("audio/mpeg"))
        assertEquals("m4a", audioExtensionFor("audio/x-m4a"))
        assertEquals("m4a", audioExtensionFor("audio/mp4; codecs=mp4a.40.2"))
        assertNull(audioExtensionFor("text/plain"))
        assertNull(audioExtensionFor(null))
    }

    @Test
    fun `photo mime whitelist accepts png jpeg webp only`() {
        assertEquals("image/png", acceptedPhotoMime("image/png"))
        assertEquals("image/jpeg", acceptedPhotoMime("image/JPEG"))
        assertEquals("image/webp", acceptedPhotoMime("image/webp; charset=binary"))
        assertNull(acceptedPhotoMime("image/gif"))
        assertNull(acceptedPhotoMime("image/svg+xml"))
        assertNull(acceptedPhotoMime(null))
    }

    // ———————————————— 文件台账 ————————————————
    // 台账不推断保存成败，只做集合差：写过的 − 等确认的 − 仍被引用的 = 孤儿

    @Test
    fun `a discarded photo is an orphan because nothing references it`() {
        val ledger = SessionFileLedger().record("lb_avatar_a.jpg")
        val result = ledger.settle(referenced = emptySet(), audioReferenced = true)
        assertEquals(setOf("lb_avatar_a.jpg"), result.orphans)
        assertTrue("清掉孤儿后台账归零", result.ledger == SessionFileLedger())
    }

    @Test
    fun `the saved photo survives and the replaced draft is cleaned`() {
        val ledger = SessionFileLedger()
            .record("lb_avatar_a.jpg")
            .record("lb_avatar_b.jpg")
        // b 落进快照成为持久引用，a 被换掉：只删 a
        val result = ledger.settle(referenced = setOf("lb_avatar_b.jpg"), audioReferenced = true)
        assertEquals(setOf("lb_avatar_a.jpg"), result.orphans)
        // b 被数据层确认收下，整体退出台账：它此后归数据层管，不再参与界面层的任何对账
        assertEquals(SessionFileLedger(), result.ledger)
    }

    @Test
    fun `a confirmed file is out of reach of every later settlement`() {
        // 这正是误删的根：已落库的文件若留在台账里，用户退回列表后引用从视野消失，下次对账就会删掉它
        val confirmed = SessionFileLedger()
            .record("lb_avatar_b.jpg")
            .settle(referenced = setOf("lb_avatar_b.jpg"), audioReferenced = true)
            .ledger
        // 回到列表、快照暂时为空：文件必须已经不在台账里，无论引用是否可见都不会再被当成孤儿
        val later = confirmed.settle(referenced = emptySet(), audioReferenced = false)
        assertTrue(later.orphans.isEmpty())
        assertEquals(SessionFileLedger(), later.ledger)
    }

    @Test
    fun `the original photo never enters a delete list because the snapshot references it`() {
        // 只改昵称不换图：原照仍在快照里且不在本次写过的集合里，怎么算都不会被删
        val ledger = SessionFileLedger().record("lb_avatar_new.jpg")
        val result = ledger.settle(referenced = setOf("lb_avatar_orig.jpg"), audioReferenced = true)
        assertEquals(setOf("lb_avatar_new.jpg"), result.orphans)
        assertFalse(result.orphans.contains("lb_avatar_orig.jpg"))
    }

    @Test
    fun `reverting to a default avatar retires the staged photo`() {
        val ledger = SessionFileLedger().record("lb_avatar_new.jpg")
        val result = ledger.settle(referenced = emptySet(), audioReferenced = true)
        assertEquals(setOf("lb_avatar_new.jpg"), result.orphans)
    }

    @Test
    fun `a file awaiting confirmation is never deleted before the snapshot shows it`() {
        // 保存刚派发、写库还没落地：快照里没有它，但它在等确认，不能当孤儿
        val ledger = SessionFileLedger().record("lb_avatar_new.jpg").await(listOf("lb_avatar_new.jpg"))
        val result = ledger.settle(referenced = emptySet(), audioReferenced = true)
        assertTrue("写库落地前不得删除", result.orphans.isEmpty())
        assertEquals(setOf("lb_avatar_new.jpg"), result.ledger.awaiting)
    }

    @Test
    fun `a landed reference leaves the ledger entirely and is kept`() {
        val waiting = SessionFileLedger().record("lb_audio_a.m4a").await(listOf("lb_audio_a.m4a"))
        val result = waiting.settle(referenced = setOf("lb_audio_a.m4a"), audioReferenced = true)
        assertTrue(result.orphans.isEmpty())
        // 音频引用只在详情在屏时可见：确认收下后必须退出台账，否则切人物时它必被误删
        assertEquals(SessionFileLedger(), result.ledger)
    }

    @Test
    fun `a landed audio survives leaving the detail that referenced it`() {
        // 保存语音后回到列表 / 切到别的人物：引用看不见了，但文件早已退出台账，不该再出现在任何对账里
        val landed = SessionFileLedger()
            .record("lb_audio_a.m4a")
            .await(listOf("lb_audio_a.m4a"))
            .settle(referenced = setOf("lb_audio_a.m4a"), audioReferenced = true)
            .ledger
        assertTrue(landed.written.isEmpty() && landed.awaiting.isEmpty())
        val offScreen = landed.settle(referenced = emptySet(), audioReferenced = true)
        assertTrue(offScreen.orphans.isEmpty())
    }

    @Test
    fun `audio written this session is never settled while its references are invisible`() {
        // 列表态下任何音频都不参与结算——哪怕它既不在等确认也没被引用
        val ledger = SessionFileLedger().record("lb_audio_draft.m4a")
        val result = ledger.settle(referenced = emptySet(), audioReferenced = false)
        assertTrue(result.orphans.isEmpty())
        assertEquals(ledger, result.ledger)
    }

    @Test
    fun `a finished save hands its files back to the reference check`() {
        // 保存失败：豁免必须终结，否则无人引用的草稿文件永远删不掉
        val failed = SessionFileLedger()
            .record("lb_avatar_new.jpg")
            .await(listOf("lb_avatar_new.jpg"))
            .finishSave()
        assertTrue(failed.awaiting.isEmpty())
        val result = failed.settle(referenced = emptySet(), audioReferenced = true)
        assertEquals(setOf("lb_avatar_new.jpg"), result.orphans)
    }

    @Test
    fun `a finished save keeps files the snapshot does reference`() {
        // 保存其实成功了、只是状态没及时同步：引用在场，文件照样保留
        val finished = SessionFileLedger()
            .record("lb_avatar_new.jpg")
            .await(listOf("lb_avatar_new.jpg"))
            .finishSave()
        val result = finished.settle(referenced = setOf("lb_avatar_new.jpg"), audioReferenced = true)
        assertTrue(result.orphans.isEmpty())
        assertEquals(SessionFileLedger(), result.ledger)
    }

    @Test
    fun `an awaiting photo is not deleted even while audio references are invisible`() {
        // 头像保存后立刻退到列表：照片引用要等回流，此刻既不能当孤儿，也不能被音频规则误伤
        val ledger = SessionFileLedger().record("lb_avatar_new.jpg").await(listOf("lb_avatar_new.jpg"))
        val result = ledger.settle(referenced = emptySet(), audioReferenced = false)
        assertTrue(result.orphans.isEmpty())
        assertEquals(ledger, result.ledger)
    }

    @Test
    fun `awaiting audio is left alone while its reference is not visible`() {
        // 补充互动的音频引用只在人物详情在屏时可见：看不见引用不等于没有引用
        val waiting = SessionFileLedger().record("lb_audio_a.m4a").await(listOf("lb_audio_a.m4a"))
        val result = waiting.settle(referenced = emptySet(), audioReferenced = false)
        assertTrue(result.orphans.isEmpty())
        assertEquals(waiting, result.ledger)
    }

    @Test
    fun `a new save request replaces the previous waiting set`() {
        // 同一时刻只有一个保存在飞：上一轮等确认的文件此时已有结论，交回引用关系判断
        val ledger = SessionFileLedger()
            .record("lb_audio_old.m4a").await(listOf("lb_audio_old.m4a"))
            .await(listOf("lb_audio_new.m4a"))
        val result = ledger.settle(referenced = setOf("lb_audio_new.m4a"), audioReferenced = true)
        assertEquals(setOf("lb_audio_old.m4a"), result.orphans)
        assertTrue(result.ledger.awaiting.isEmpty())
    }

    @Test
    fun `re-recording an existing supplement never touches its saved audio`() {
        // 已保存的音频不在「本次写过」的集合里：重录再取消，库里的那份不受影响
        val ledger = SessionFileLedger().record("lb_audio_fresh.m4a")
        val result = ledger.settle(referenced = setOf("lb_audio_saved.m4a"), audioReferenced = true)
        assertEquals(setOf("lb_audio_fresh.m4a"), result.orphans)
    }

    @Test
    fun `only files written in this session can become orphans`() {
        val ledger = SessionFileLedger().record("lb_avatar_a.jpg")
        val result = ledger.settle(referenced = setOf("lb_avatar_other.jpg"), audioReferenced = true)
        assertEquals(setOf("lb_avatar_a.jpg"), result.orphans)
    }

    @Test
    fun `a ledger with nothing written reports nothing`() {
        val result = SessionFileLedger().settle(referenced = setOf("lb_avatar_a.jpg"), audioReferenced = true)
        assertTrue(result.orphans.isEmpty())
        assertEquals(SessionFileLedger(), result.ledger)
    }

    @Test
    fun `null media references are dropped from the referenced set`() {
        val referenced = referencedMediaFiles(photoPaths = listOf("lb_avatar_a.jpg", null), audioPaths = listOf(null, "lb_audio_b.m4a"))
        assertEquals(setOf("lb_avatar_a.jpg", "lb_audio_b.m4a"), referenced)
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

    // ———————————————— 内容解析 ————————————————

    @Test
    fun `life lines keep ids of unchanged rows and number changed rows after the max`() {
        val existing = listOf(LifeItem("L1", "日常", "旧内容"), LifeItem("L5", "兴趣", "旧兴趣"))
        val parsed = ContentEditing.parseLife("日常 | 旧内容\n兴趣 | 新兴趣\n饮食 | 咖啡", existing)
        assertEquals(3, parsed.size)
        // 未改动的行继承原 id；改过或新增的行从现有最大序号之后取号，不冒用别人的 id
        assertEquals(listOf("L1", "L6", "L7"), parsed.map { it.id })
        assertEquals("咖啡", parsed[2].content)
    }

    @Test
    fun `a life list with no parseable ids still starts from one`() {
        val parsed = ContentEditing.parseLife("日常 | 内容", listOf(LifeItem("legacy-a", "日常", "别的")))
        assertEquals("L1", parsed.single().id)
    }

    @Test
    fun `malformed life lines are dropped`() {
        val parsed = ContentEditing.parseLife("只有一段\n | 空\n合法 | 内容", emptyList())
        assertEquals(1, parsed.size)
        assertEquals("合法", parsed[0].category)
    }

    @Test
    fun `memory rows keep ids and status only when every field is unchanged`() {
        val existing = listOf(MemoryItem("M1", "2026-01-01", "旧", "旧内容", MemoryStatus.PLANNED))
        // 改了内容的行不再继承「已计划」：后台按 id 定位增量，旧状态属于旧内容
        val parsed = ContentEditing.parseMemories("2026-01-01 | 旧 | 新内容\n2026-02-02 | 新 | 新内容", existing)
        assertEquals(listOf("M2", "M3"), parsed.map { it.id })
        assertEquals(MemoryStatus.OCCURRED, parsed[0].status)
        assertEquals(MemoryStatus.OCCURRED, parsed[1].status)

        val same = ContentEditing.parseMemories("2026-01-01 | 旧 | 旧内容", existing)
        assertEquals("M1", same.single().id)
        assertEquals(MemoryStatus.PLANNED, same.single().status)
    }

    @Test
    fun `observation is null only when every field is blank`() {
        assertNull(ContentEditing.buildObservation("", "", "", "", ""))
        val observation = ContentEditing.buildObservation("安静", "观察标题", "描述", "爱猫 | 养了两只\n", "多倾听")
        assertNotNull(observation)
        assertEquals(1, observation!!.traits.size)
        assertEquals("爱猫", observation.traits[0].label)
        assertEquals("多倾听", observation.advice)
    }

    @Test
    fun `traits are capped at four`() {
        val text = (1..6).joinToString("\n") { "项$it | 值$it" }
        assertEquals(4, ContentEditing.parseTraits(text).size)
    }

    @Test
    fun `highlights split on both comma kinds and are capped at six and 22 chars`() {
        val highlights = ContentEditing.parseHighlights("a, b，c,  ,${"x".repeat(30)}")
        assertEquals(listOf("a", "b", "c", "x".repeat(22)), highlights)
        assertEquals(6, ContentEditing.parseHighlights((1..9).joinToString(",") { "w$it" }).size)
    }

    @Test
    fun `recent and insight are null when blank`() {
        assertNull(ContentEditing.buildRecent("", "", "关键词"))
        assertNull(ContentEditing.buildInsight("  ", ""))
        assertNotNull(ContentEditing.buildRecent("状态", "", ""))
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
}
