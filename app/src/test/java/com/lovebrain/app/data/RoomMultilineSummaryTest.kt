package com.lovebrain.app.data

import android.util.Log
import androidx.room.withTransaction
import com.lovebrain.app.data.db.ChatDao
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonDao
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.ReplyCandidateDao
import com.lovebrain.app.data.db.ReplyCandidateEntity
import com.lovebrain.app.data.db.SupplementDao
import com.lovebrain.app.domain.backup.CHAT_MEDIA_SUMMARY_LIMIT as BACKUP_CHAT_MEDIA_SUMMARY_LIMIT
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 多行聊天截图对话归档闭环（PromptComposer -> RoomKnowledgeRepository -> getRecentHistoryLines / asPromptEvents）
 * 的纯 JVM 单测：覆盖 2000 字上限一致性、全/半角冒号、表情/图片标注、空行裁剪与超限拒收。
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
            branchKey = "tones.warm",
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
                val roundId = secondArg<String>()
                storedChats.any { it.roundId == roundId }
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

    private fun buildRawReplyJson(summaries: List<String>): String {
        val encoded = summaries.joinToString(",") { summary ->
            val escaped = summary
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
            "\"$escaped\""
        }
        return """
            {
              "recommended": "先吃口热乎的别饿着",
              "tones": {"bad_boy": "这么拼", "playful": "辛苦啦", "warm": "先吃口热乎的别饿着", "calm": "早点歇"},
              "social_moves": {"courtesy": "注意身体", "share_self": "我也刚加完班"},
              "escalation": {"flirt": "周末请你吃火锅", "invite": "周末吃火锅？", "boundary": "先顾好自己", "pull_back": "先忙完再聊"},
              "directions": {"follow": "还在改方案吗", "expand": "晚饭吃了没", "express": "加班真熬人", "pivot": "周末有安排吗"},
              "image_summaries": [$encoded]
            }
        """.trimIndent()
    }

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

    @Test
    fun `summary limits align at 2000 across PromptComposer, RoomKnowledgeRepository, and backup parser`() {
        assertEquals(2000, PromptComposer.IMAGE_SUMMARY_LIMIT)
        assertEquals(2000, RoomKnowledgeRepository.CHAT_MEDIA_SUMMARY_LIMIT)
        assertEquals(2000, BACKUP_CHAT_MEDIA_SUMMARY_LIMIT)
        assertEquals(PromptComposer.IMAGE_SUMMARY_LIMIT, RoomKnowledgeRepository.CHAT_MEDIA_SUMMARY_LIMIT)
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
    fun `PromptComposer 2000-char multiline summary archives into Room and expands intact into history, bg_facts, and prompts`() = runTest {
        val composer = stubPromptComposer()
        val line1 = "对方：[表情：委屈撇嘴]"
        val line2 = "我：[图片：刚煮好的面条]"
        val line3Prefix = "对方："
        val line4Prefix = "我："
        val fixedHead = "$line1\n$line2\n$line3Prefix"
        val line3 = line3Prefix + "方".repeat(400)
        val line4 = line4Prefix + "好".repeat(2000 - fixedHead.length - 400 - 1 - line4Prefix.length)
        val exact2000 = "$line1\n$line2\n$line3\n$line4"
        assertEquals(2000, exact2000.length)

        val over2000 = exact2000 + "超"
        val parsed = composer.parseAndFlattenReply(
            rawJson = buildRawReplyJson(listOf(exact2000, over2000, "\r\n  对方:半角冒号\r\n\r\n我:也保留  \r\n")),
            generationId = GenerationId("gen_1"),
            personId = personId,
            createdAtMillis = clock.epochMs()
        )

        assertEquals(3, parsed.imageSummaries.size)
        assertEquals(exact2000, parsed.imageSummaries[0])
        assertEquals(exact2000, parsed.imageSummaries[1])
        assertEquals("对方:半角冒号\n\n我:也保留", parsed.imageSummaries[2])
        assertTrue(parsed.imageSummaries.all { it.length <= PromptComposer.IMAGE_SUMMARY_LIMIT })

        val archiveRes = repo.commitRoundAndArchive(
            round = RoundContext(RoundId("r_e2e_2000"), personId),
            capturedMessages = listOf(
                screenshotMsg(id = "m_1", mediaSummary = parsed.imageSummaries[0]),
                screenshotMsg(id = "m_2", mediaSummary = parsed.imageSummaries[1]),
                screenshotMsg(id = "m_3", mediaSummary = parsed.imageSummaries[2])
            ),
            selectedCandidateIds = listOf(CandidateId("gen_1:0"))
        )
        assertTrue("2000 字多行摘要必须能顺利落库，不得被 require 拒收", archiveRes is CommitResult.Success)

        val storedSummaries = storedChats.filter { it.mediaPath != null }.map { it.mediaSummary }
        assertEquals(listOf(exact2000, exact2000, "对方:半角冒号\n我:也保留"), storedSummaries)
        assertTrue(storedSummaries.all { it!!.length <= RoomKnowledgeRepository.CHAT_MEDIA_SUMMARY_LIMIT })

        // 验证 04_bg_facts / 05_bg_profile / getRecentHistoryLines 全链不拍扁、不漏行
        val history = repo.getRecentHistoryLines(personId, maxRounds = 3)
        assertTrue(history.contains(line1.replace("对方：", "PARTNER: ")))
        assertTrue(history.contains(line2.replace("我：", "USER: ")))
        assertTrue(history.contains(line3.replace("对方：", "PARTNER: ")))
        assertTrue(history.contains(line4.replace("我：", "USER: ")))
        assertTrue(history.contains("PARTNER: 半角冒号"))
        assertTrue(history.contains("USER: 也保留"))

        val factsEvents = repo.getUnprocessedEventsForFacts(personId).events
        assertTrue(factsEvents.contains("[$dayKey] PARTNER: [表情：委屈撇嘴]"))
        assertTrue(factsEvents.contains("[$dayKey] USER: [图片：刚煮好的面条]"))
        assertTrue(factsEvents.contains("[$dayKey] ${line3.replace("对方：", "PARTNER: ")}"))
        assertTrue(factsEvents.contains("[$dayKey] ${line4.replace("我：", "USER: ")}"))

        // 喂回 PromptComposer 三套下游 Prompt，确保换行原样保留
        val replyPayload = composer.buildReplyPayload(
            chatMessages = listOf("PARTNER: [图片]"),
            historyLines = history,
            messageImageNumbers = listOf(1)
        )
        assertTrue(replyPayload.user.contains("\nPARTNER: [图片#1]\n</chat>"))
        assertTrue(replyPayload.user.contains("\nPARTNER: [表情：委屈撇嘴]\nUSER: [图片：刚煮好的面条]\n"))

        val factsPayload = composer.buildBgFactsPayload(newEvents = factsEvents)
        assertTrue(factsPayload.user.contains("\n[$dayKey] PARTNER: [表情：委屈撇嘴]\n[$dayKey] USER: [图片：刚煮好的面条]\n"))

        val profilePayload = composer.buildBgProfilePayload(windowEvents = factsEvents)
        assertTrue(profilePayload.user.contains("\n[$dayKey] PARTNER: [表情：委屈撇嘴]\n[$dayKey] USER: [图片：刚煮好的面条]\n"))

        // 完整归档导出同样原样保留 2000 字多行摘要
        val exported = repo.exportPreparedArchive(listOf(personId))
        val exportedSummaries = exported.records.single().chatMessages.filter { it.mediaKey != null }.map { it.mediaSummary }
        assertEquals(listOf(exact2000, exact2000, "对方:半角冒号\n我:也保留"), exportedSummaries)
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
        assertEquals("", storedChats.first { it.mediaPath != null }.mediaSummary)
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
}
