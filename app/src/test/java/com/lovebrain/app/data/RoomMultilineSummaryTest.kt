package com.lovebrain.app.data

import android.util.Log
import androidx.room.withTransaction
import com.lovebrain.app.data.db.ActivityDao
import com.lovebrain.app.data.db.ChatDao
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonDao
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.ReplyCandidateDao
import com.lovebrain.app.data.db.ReplyCandidateEntity
import com.lovebrain.app.data.db.SupplementDao
import com.lovebrain.app.data.db.SupplementEntity
import com.lovebrain.app.data.db.UsageEventDao
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 聊天图片归档摘要精简、<history> 10 轮/2000 字头部截断、单轮超限兜底及多行截图展开的纯 JVM 单测。
 */
class RoomMultilineSummaryTest {

    private lateinit var db: LoveBrainDatabase
    private lateinit var personDao: PersonDao
    private lateinit var chatDao: ChatDao
    private lateinit var supplementDao: SupplementDao
    private lateinit var candidateDao: ReplyCandidateDao
    private lateinit var repo: RoomKnowledgeRepository

    private val clock = FixedClock(1_766_000_000_000L)
    private val dayKey = clock.today()
    private val personId = PersonId("p_1")
    private val validKey = "lb_chat_screen_01.jpg"

    private val storedChats = mutableListOf<ChatMessageEntity>()

    private val sampleCandidates = listOf(
        ReplyCandidateEntity(
            id = "gen_1:0",
            generationId = "gen_1",
            personId = personId.value,
            branchKey = "recommended",
            tone = "推荐",
            text = "先吃口热乎的别饿着",
            feedback = "NONE",
            archived = false,
            createdAtMillis = clock.epochMs()
        ),
        ReplyCandidateEntity(
            id = "gen_1:1",
            generationId = "gen_1",
            personId = personId.value,
            branchKey = "idea_1",
            tone = "走心",
            text = "辛苦啦周末补顿火锅",
            feedback = "NONE",
            archived = false,
            createdAtMillis = clock.epochMs()
        )
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        mockkStatic("androidx.room.RoomDatabaseKt")

        storedChats.clear()
        personDao = mockk(relaxed = true) {
            coEvery { getById(personId.value) } answers { samplePerson() }
            coEvery { getAll() } answers { listOf(samplePerson()) }
            coEvery { upsert(any()) } returns Unit
        }
        chatDao = mockk(relaxed = true) {
            coEvery { containsRound(personId.value, any()) } answers {
                val id = secondArg<String>()
                storedChats.any { it.roundId == id }
            }
            coEvery { insertAll(any()) } answers {
                storedChats.addAll(firstArg<List<ChatMessageEntity>>())
                Unit
            }
            coEvery { getForPerson(personId.value) } answers { storedChats.toList() }
            coEvery { getInArchiveOrder(personId.value) } answers { storedChats.toList() }
        }
        supplementDao = mockk(relaxed = true) {
            coEvery { getPendingFacts(personId.value) } returns emptyList()
            coEvery { getForPerson(personId.value) } returns emptyList()
        }
        candidateDao = mockk(relaxed = true) {
            coEvery { getByIds(any()) } answers {
                val ids = firstArg<List<String>>().toSet()
                sampleCandidates.filter { it.id in ids }
            }
            coEvery { markArchived(any()) } returns Unit
            coEvery { deleteUnarchivedBefore(any(), any()) } returns Unit
        }
        db = mockk(relaxed = true) {
            every { personDao() } returns personDao
            every { chatDao() } returns chatDao
            every { supplementDao() } returns supplementDao
            every { replyCandidateDao() } returns candidateDao
        }
        coEvery { any<LoveBrainDatabase>().withTransaction(any<suspend () -> Any?>()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }

        repo = RoomKnowledgeRepository(db, clock)
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
        unmockkStatic(Log::class)
    }

    private fun samplePerson(archivedRounds: Int = 0) = PersonEntity(
        id = personId.value,
        name = "林小鹿",
        bio = "",
        tagsJson = "[]",
        phase = "暧昧期",
        mbti = null,
        zodiac = null,
        scoresJson = null,
        paletteIndex = 0,
        avatarIndex = 0,
        photoPath = null,
        pinned = false,
        ageText = "",
        city = "",
        job = "",
        trait = "",
        ratio = null,
        observationJson = null,
        lifeJson = "[]",
        memoriesJson = "[]",
        recentJson = null,
        insightJson = null,
        trendJson = "[]",
        manuallyEditedFieldsJson = "[]",
        factsCursorRoundId = null,
        profileCursorRoundId = null,
        archivedRoundCount = archivedRounds,
        updatedAtMillis = clock.epochMs()
    )

    private fun stubPromptComposer(): PromptComposer = PromptComposer(
        PromptSourcePort { path ->
            javaClass.classLoader?.getResourceAsStream(path)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: error("Missing test prompt asset: $path")
        }
    )

    private fun screenshotMsg(
        id: String = "m_1",
        role: MessageRole = MessageRole.OTHER,
        text: String = "[图片]",
        mediaKey: String? = validKey,
        mediaSummary: String? = null
    ) = CapturedMessage(
        id = id,
        role = role,
        text = text,
        mediaKey = mediaKey,
        mediaSummary = mediaSummary
    )

    private fun seedRound(messages: List<ChatMessageEntity>) {
        storedChats.addAll(messages)
    }

    @Test
    fun `summary limits align at 2000 across RoomKnowledgeRepository and backup parser`() {
        assertEquals(2000, RoomKnowledgeRepository.CHAT_MEDIA_SUMMARY_LIMIT)
        assertEquals(280, RoomKnowledgeRepository.ARCHIVE_MEDIA_SUMMARY_LIMIT)
    }

    @Test
    fun `compactMediaSummaryForArchive extracts restoration section and truncates safely to 280 chars`() {
        assertNull(RoomKnowledgeRepository.compactMediaSummaryForArchive(null))
        assertNull(RoomKnowledgeRepository.compactMediaSummaryForArchive("  \r\n\t  "))

        val structured = """
            【画面解读】
            这段解读不应该进入归档摘要，避免占用过多历史预算。
            【画面还原】
              对方：今晚加班刚回家
              我：辛苦了，晚饭吃了没

            对方：[图片：刚煮好的番茄牛腩面]
            【关键信息】
            对方在寻求关心
        """.trimIndent()
        val compacted = RoomKnowledgeRepository.compactMediaSummaryForArchive(structured)
        assertEquals(
            "对方：今晚加班刚回家\n我：辛苦了，晚饭吃了没\n对方：[图片：刚煮好的番茄牛腩面]",
            compacted
        )
        assertFalse(compacted!!.contains("画面解读"))
        assertFalse(compacted.contains("关键信息"))

        val inlineStructured = "【画面还原】对方：在吗\n我：在的\n画面解读：简短打招呼"
        assertEquals(
            "对方：在吗\n我：在的",
            RoomKnowledgeRepository.compactMediaSummaryForArchive(inlineStructured)
        )

        val longText = "长".repeat(500)
        val truncated = RoomKnowledgeRepository.compactMediaSummaryForArchive(longText)
        assertEquals(280, truncated!!.length)
        assertEquals("长".repeat(280), truncated)

        // 边界落在转义闭合围栏反斜杠上时不残留孤立反斜杠
        val fenceBoundary = "a".repeat(278) + "</chat>"
        assertEquals("a".repeat(278) + "<", RoomKnowledgeRepository.compactMediaSummaryForArchive(fenceBoundary))
    }

    @Test
    fun `multiline dialogue converts full-width and half-width colons, emoji annotations, and trims blank lines`() = runTest {
        val rawSummary = "\r\n   \n" +
            "  对方：[表情：委屈撇嘴]  \r\n\r\n" +
            "我：[图片：刚煮好的面条]\n" +
            "   \t   \n" +
            "对方:今晚加班好累\n" +
            "我: [表情:摸摸头] 早点休息\n" +
            "对方：\n" +
            "我:\n" +
            "  对方:[图片:橘猫趴键盘]\r" +
            "我:刚下班太饿了\n" +
            "   \r\n"

        val result = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_colon_emoji"), personId),
            capturedMessages = listOf(screenshotMsg(mediaSummary = rawSummary)),
            selectedCandidateIds = listOf(CandidateId("gen_1:0"))
        )

        assertTrue(result is CommitResult.Success)
        val saved = storedChats.first { it.mediaPath != null }
        assertEquals(
            "对方：[表情：委屈撇嘴]\n" +
                "我：[图片：刚煮好的面条]\n" +
                "对方:今晚加班好累\n" +
                "我: [表情:摸摸头] 早点休息\n" +
                "对方：\n" +
                "我:\n" +
                "对方:[图片:橘猫趴键盘]\n" +
                "我:刚下班太饿了",
            saved.mediaSummary
        )
        assertFalse("空行必须被裁剪，不得残留连续换行", saved.mediaSummary!!.contains("\n\n"))

        val expectedDialogueLines = listOf(
            "PARTNER: [表情：委屈撇嘴]",
            "USER: [图片：刚煮好的面条]",
            "PARTNER: 今晚加班好累",
            "USER: [表情:摸摸头] 早点休息",
            "PARTNER: [图片/表情]",
            "USER: [图片/表情]",
            "PARTNER: [图片:橘猫趴键盘]",
            "USER: 刚下班太饿了",
            "USER: 先吃口热乎的别饿着"
        )
        assertEquals(expectedDialogueLines, repo.getRecentHistoryLines(personId, maxRounds = 3))
        assertEquals(
            expectedDialogueLines.map { "[$dayKey] $it" },
            repo.getUnprocessedEventsForFacts(personId).events
        )
        assertEquals(
            expectedDialogueLines.map { "[$dayKey] $it" },
            repo.getWindowEventsForProfile(personId, maxRounds = 5).events
        )
    }

    @Test
    fun `half-width colons, inline colons, English prefixes, and non-speaker lines never drop lines`() = runTest {
        val rawSummary = listOf(
            "",
            "对方:他说:明天见",
            "   ",
            "我:[表情:开心]",
            "对方：[图片：夕阳海边]",
            "对方：",
            "我:",
            "USER:英文前缀也不应漏行",
            "屏幕顶部时间 23:41",
            "我:最后一句"
        ).joinToString("\r\n")

        val result = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_half_colon"), personId),
            capturedMessages = listOf(
                screenshotMsg(
                    role = MessageRole.OTHER,
                    text = "截图附注",
                    mediaSummary = rawSummary
                )
            ),
            selectedCandidateIds = emptyList()
        )

        assertTrue(result is CommitResult.Success)
        val expectedHistory = listOf(
            "PARTNER: 他说:明天见 [图片/表情: 截图附注]",
            "USER: [表情:开心]",
            "PARTNER: [图片：夕阳海边]",
            "PARTNER: [图片/表情]",
            "USER: [图片/表情]",
            "PARTNER: [图片/表情: USER:英文前缀也不应漏行]",
            "PARTNER: [图片/表情: 屏幕顶部时间 23:41]",
            "USER: 最后一句"
        )
        assertEquals(expectedHistory, repo.getRecentHistoryLines(personId, maxRounds = 3))
        assertEquals(
            expectedHistory.map { "[$dayKey] $it" },
            repo.getUnprocessedEventsForFacts(personId).events
        )
        assertEquals(
            expectedHistory.map { "[$dayKey] $it" },
            repo.getWindowEventsForProfile(personId, maxRounds = 5).events
        )
    }

    @Test
    fun `single-line screenshot summary maps speaker prefix for both OTHER and SELF roles without nesting`() = runTest {
        val res = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_single_prefixed"), personId),
            capturedMessages = listOf(
                screenshotMsg(
                    id = "m_other_emoji",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaSummary = "对方：[表情：委屈撇嘴]"
                ),
                screenshotMsg(
                    id = "m_self_noodle",
                    role = MessageRole.SELF,
                    text = "刚煮好的",
                    mediaSummary = "我：[图片：刚煮好的面条]"
                ),
                screenshotMsg(
                    id = "m_self_about_partner",
                    role = MessageRole.SELF,
                    text = "[图片]",
                    mediaSummary = "对方:今晚加班好累"
                ),
                screenshotMsg(
                    id = "m_plain_single",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaSummary = "一只趴在键盘上的橘猫"
                )
            ),
            selectedCandidateIds = emptyList()
        )
        assertTrue(res is CommitResult.Success)

        val expected = listOf(
            "PARTNER: [表情：委屈撇嘴]",
            "USER: [图片：刚煮好的面条] [图片/表情: 刚煮好的]",
            "PARTNER: 今晚加班好累",
            "PARTNER: [图片/表情: 一只趴在键盘上的橘猫]"
        )
        assertEquals(expected, repo.getRecentHistoryLines(personId, maxRounds = 3))
        assertEquals(expected.map { "[$dayKey] $it" }, repo.getUnprocessedEventsForFacts(personId).events)
    }

    @Test
    fun `commitRoundAndArchive compacts 06_vision_parse output to 280 chars and feeds pure text reply prompt`() = runTest {
        val composer = stubPromptComposer()
        val visionPayload = composer.buildVisionParsePayload()
        assertTrue(visionPayload.system.isNotBlank())

        val longDialogue = "对方：今晚还在改方案\n我：辛苦了\n" + "对方：补充说明内容".repeat(80)
        assertTrue(longDialogue.length > 280)

        val archiveRes = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_compact_archive"), personId),
            capturedMessages = listOf(
                screenshotMsg(id = "m_1", mediaSummary = "【画面还原】\n$longDialogue\n【画面解读】\n这段解读会被剥离")
            ),
            selectedCandidateIds = listOf(CandidateId("gen_1:0"))
        )
        assertTrue(archiveRes is CommitResult.Success)

        val stored = storedChats.first { it.mediaPath != null }.mediaSummary!!
        assertTrue("归档后单图摘要必须精简到 280 字以内，实际 ${stored.length}", stored.length <= 280)
        assertFalse("归档摘要不得包含画面解读小节", stored.contains("画面解读"))
        assertTrue(stored.startsWith("对方：今晚还在改方案"))

        val history = repo.getRecentHistoryLines(personId)
        assertTrue(history.all { it.startsWith("USER: ") || it.startsWith("PARTNER: ") })

        val replyPayload = composer.buildReplyPayload(
            chatMessages = listOf("PARTNER: 你睡了吗"),
            historyLines = history
        )
        assertFalse(replyPayload.user.contains("[图片#"))
        assertTrue(replyPayload.user.contains("<history>"))
    }

    @Test
    fun `commitRoundAndArchive rejects mediaSummary over 2000 chars fail-fast and allows empty summary`() = runTest {
        val oversize = "对方：" + "长".repeat(RoomKnowledgeRepository.CHAT_MEDIA_SUMMARY_LIMIT - 2)
        assertEquals(2001, oversize.length)

        val rejected = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_over"), personId),
            capturedMessages = listOf(screenshotMsg(mediaSummary = oversize)),
            selectedCandidateIds = emptyList()
        )
        assertTrue("超过 2000 字的摘要必须 fail-fast 返回 Failure", rejected is CommitResult.Failure)
        assertTrue((rejected as CommitResult.Failure).message.contains("摘要"))
        assertTrue("拒收后不得写入任何聊天行", storedChats.isEmpty())

        val blankRes = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_blank"), personId),
            capturedMessages = listOf(screenshotMsg(mediaSummary = "  \r\n  ")),
            selectedCandidateIds = listOf(CandidateId("gen_1:1"))
        )
        assertTrue(blankRes is CommitResult.Success)
        assertNull("全空白摘要归一化后应落为 null", storedChats.first { it.mediaPath != null }.mediaSummary)
        assertEquals(
            listOf("PARTNER: [图片/表情]", "USER: 辛苦啦周末补顿火锅"),
            repo.getRecentHistoryLines(personId, maxRounds = 3)
        )
    }

    @Test
    fun `non-dialogue screenshot summary with blank lines keeps caption only on first line without dropping lines`() = runTest {
        val res = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_plain_multi"), personId),
            capturedMessages = listOf(
                screenshotMsg(
                    role = MessageRole.OTHER,
                    text = "看看这只猫",
                    mediaSummary = "\n  第一行描述  \r\n\r\n  第二行描述  \n   \n第三行描述\n"
                )
            ),
            selectedCandidateIds = emptyList()
        )
        assertTrue(res is CommitResult.Success)
        val expected = listOf(
            "PARTNER: 看看这只猫 [图片/表情: 第一行描述]",
            "PARTNER: [图片/表情: 第二行描述]",
            "PARTNER: [图片/表情: 第三行描述]"
        )
        assertEquals(expected, repo.getRecentHistoryLines(personId, maxRounds = 3))
        assertEquals(expected.map { "[$dayKey] $it" }, repo.getUnprocessedEventsForFacts(personId).events)
        assertEquals(expected.map { "[$dayKey] $it" }, repo.getWindowEventsForProfile(personId, maxRounds = 5).events)
    }

    @Test
    fun `getRecentHistoryLines caps at 10 rounds and drops oldest rounds first when exceeding 2000 chars`() = runTest {
        val baseTs = clock.epochMs()
        // 归档 12 轮，每轮 2 行约 220 字符：10 轮受 maxRounds=10 限制（剔除 r1/r2），2000 字上限进一步从头部剔除更旧轮次
        for (r in 1..12) {
            val tag = "R%02d".format(r)
            seedRound(
                messages = listOf(
                    ChatMessageEntity(
                        id = "${tag}_m_0",
                        personId = personId.value,
                        roundId = tag,
                        role = MessageRole.OTHER.name,
                        text = "${tag}对方消息" + "甲".repeat(95),
                        epochMillis = baseTs + r * 10L,
                        dayKey = dayKey
                    ),
                    ChatMessageEntity(
                        id = "${tag}_m_1",
                        personId = personId.value,
                        roundId = tag,
                        role = MessageRole.SELF.name,
                        text = "${tag}我方回复" + "乙".repeat(95),
                        epochMillis = baseTs + r * 10L + 1L,
                        dayKey = dayKey
                    )
                )
            )
        }

        // 默认 maxRounds=10, maxChars=2000：保留最近若干完整轮，最早轮次（含 R01..R04）被丢弃，最新 R12 完整保留
        val history = repo.getRecentHistoryLines(personId)
        val totalChars = history.sumOf { it.length + 1 }
        assertTrue("总字符数必须不超过 2000，实际 $totalChars", totalChars <= 2_000)
        assertTrue("最新轮 R12 必须完整保留", history.any { it.startsWith("PARTNER: R12对方消息") })
        assertTrue("最新轮 R12 我方回复必须完整保留", history.any { it.startsWith("USER: R12我方回复") })
        assertTrue("超出 10 轮上限的旧轮 R01 不得出现", history.none { it.contains("R01") })
        assertTrue("超出 2000 字预算的旧轮 R03 应从头部丢弃", history.none { it.contains("R03") })

        // 确认轮次保持旧→新时间顺序且无残缺轮（每个保留的 Rxx 成对出现 PARTNER + USER）
        val roundTags = history.map { it.substringAfter(": ").substring(0, 3) }.distinct()
        assertTrue("保留轮数应在 1..10 之间，实际 ${roundTags.size}", roundTags.size in 1..10)
        assertEquals("应保留到最新轮 R12", "R12", roundTags.last())
        assertEquals("每轮均应完整保留 PARTNER 与 USER 两行", roundTags.size * 2, history.size)
    }

    @Test
    fun `getRecentHistoryLines keeps at least latest 1 round bounded to maxChars when single round exceeds budget`() = runTest {
        val baseTs = clock.epochMs()
        seedRound(
            messages = listOf(
                ChatMessageEntity(
                    id = "r_old_0",
                    personId = personId.value,
                    roundId = "r_old",
                    role = MessageRole.OTHER.name,
                    text = "较早的一轮消息",
                    epochMillis = baseTs + 1,
                    dayKey = dayKey
                )
            )
        )
        seedRound(
            messages = listOf(
                ChatMessageEntity(
                    id = "r_huge_0",
                    personId = personId.value,
                    roundId = "r_huge",
                    role = MessageRole.OTHER.name,
                    text = "超长单轮消息" + "超".repeat(2_500),
                    epochMillis = baseTs + 2,
                    dayKey = dayKey
                )
            )
        )

        val history = repo.getRecentHistoryLines(personId, maxRounds = 10, maxChars = 200)
        assertTrue("单轮超限时绝不让 <history> 变空", history.isNotEmpty())
        assertTrue("必须保留最新 1 轮而非旧轮", history.none { it.contains("较早的一轮消息") })
        val totalChars = history.sumOf { it.length + 1 }
        assertTrue("截断后总字符数必须 <= maxChars，实际 $totalChars", totalChars <= 200)
        assertTrue("必须保留清晰的 PARTNER: 说话人前缀", history.first().startsWith("PARTNER: "))
        assertTrue(history.first().contains("超长单轮消息"))
    }

    @Test
    fun `local JSON deserialization ignores unknown keys so upgraded legacy records do not crash`() = runTest {
        val legacyPerson = samplePerson().copy(
            recentJson = """{"title":"近况","description":"准备考试","highlights":["周三模拟"],"validUntil":"2099-12-31","removedLegacyField":123}"""
        )
        coEvery { personDao.getById(personId.value) } returns legacyPerson
        coEvery { personDao.getAll() } returns listOf(legacyPerson)
        every { personDao.observeById(personId.value) } returns kotlinx.coroutines.flow.flowOf(legacyPerson)
        every { chatDao.observeForPerson(personId.value) } returns kotlinx.coroutines.flow.flowOf(emptyList())
        every { supplementDao.observeForPerson(personId.value) } returns kotlinx.coroutines.flow.flowOf(emptyList())

        val detail = repo.observeDetail(personId).first()
        assertEquals("近况", detail?.recent?.title)
        assertEquals("准备考试", detail?.recent?.description)

        val exported = repo.exportPreparedArchive(listOf(personId))
        assertEquals("近况", exported.records.single().recent?.title)
    }

    // ═══════════ 04_bg_facts 归档游标：只处理补充互动时不得清空现有游标 ═══════════

    private fun pendingSupplement(id: String, token: String = "tok_1") = SupplementEntity(
        id = id,
        personId = personId.value,
        date = dayKey,
        kind = SupplementKind.MEET.wireValue,
        text = "周六一起去了海边",
        audioPath = null,
        audioMime = null,
        createdAtMillis = clock.epochMs(),
        factsPendingToken = token
    )

    private suspend fun applyFactsAndReadCursor(
        factsCursor: String?,
        supplements: List<SupplementEntity>
    ): Pair<String?, String?> {
        coEvery { personDao.getById(personId.value) } returns samplePerson().copy(factsCursorRoundId = factsCursor)
        coEvery { supplementDao.getPendingFacts(personId.value) } returns supplements
        supplements.forEach { coEvery { supplementDao.getById(it.id) } returns it }
        val usageDao = mockk<UsageEventDao>(relaxed = true)
        val activityDao = mockk<ActivityDao>(relaxed = true)
        every { db.usageEventDao() } returns usageDao
        every { db.activityDao() } returns activityDao

        val input = repo.getUnprocessedEventsForFacts(personId)
        val res = repo.applyBgFactsResult(
            personId,
            BgFactsPromptOutput(),
            input,
            UsageEntry(
                id = "bg_facts_1", personId = personId, providerId = null, modelName = null,
                kind = UsageKind.MEMORY, source = UsageSource.MODEL_RESPONSE,
                epochMillis = clock.epochMs(), amountMicros = null, currency = null, firstTokenMillis = null
            )
        )
        assertTrue("仅处理补充互动的 facts 落库必须成功", res is CommitResult.Success)
        val upserted = slot<PersonEntity>()
        coVerify { personDao.upsert(capture(upserted)) }
        return input.latestRoundId to upserted.captured.factsCursorRoundId
    }

    /**
     * How it breaks red：`factsCursorRoundId = input.latestRoundId ?: entity.factsCursorRoundId?.takeUnless { sup_ }`
     * ⇒ 旧版 sup_ 游标在仅处理补充互动时被清成 null，下次归档聊天轮次触发全量重提取。
     */
    @Test
    fun `applying facts for supplements only keeps a legacy sup_ cursor instead of clearing it`() = runTest {
        val (latestRoundId, cursorAfter) = applyFactsAndReadCursor("sup_legacy", listOf(pendingSupplement("sup_new")))

        assertNull("没有纳入任何轮次，不得给出推进目标", latestRoundId)
        assertEquals("旧版 sup_ 游标必须原样保留", "sup_legacy", cursorAfter)
    }

    @Test
    fun `applying facts for supplements only keeps a round cursor that no longer exists in the archive`() = runTest {
        // 游标指向的轮次已被删除（不在 rounds 里）：过去 takeIf { it in rounds } 会把它清掉
        val (latestRoundId, cursorAfter) = applyFactsAndReadCursor("r_deleted", listOf(pendingSupplement("sup_new")))

        assertNull(latestRoundId)
        assertEquals("r_deleted", cursorAfter)
    }

    @Test
    fun `applying facts keeps the cursor when there is nothing pending at all`() = runTest {
        val (_, cursorAfter) = applyFactsAndReadCursor("sup_legacy", emptyList())

        assertEquals("sup_legacy", cursorAfter)
    }

    @Test
    fun `applying facts still advances the cursor to the last included round`() = runTest {
        seedRound(
            messages = listOf(
                ChatMessageEntity(
                    id = "r_new_m_0", personId = personId.value, roundId = "r_new",
                    role = MessageRole.OTHER.name, text = "对方消息", epochMillis = clock.epochMs(), dayKey = dayKey
                )
            )
        )
        val (latestRoundId, cursorAfter) = applyFactsAndReadCursor("sup_legacy", emptyList())

        assertEquals("r_new", latestRoundId)
        assertEquals("真正纳入了轮次才前进", "r_new", cursorAfter)
    }
}
