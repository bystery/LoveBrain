package com.lovebrain.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.ReplyCandidateEntity
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.PersonCatalogField
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgIdentityPatch
import com.lovebrain.app.model.BgLifeOp
import com.lovebrain.app.model.BgMemoryOp
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.ObservationTrait
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class KnowledgeDataContractsTest {
    private lateinit var db: LoveBrainDatabase
    private lateinit var repository: RoomKnowledgeRepository
    private val clock = FixedClock()
    private val person = PersonId("test-person")
    private val composer = PromptComposer(PromptSourcePort { error("unused asset: $it") })

    @Before
    fun openDb() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LoveBrainDatabase::class.java).build()
        repository = RoomKnowledgeRepository(db, clock)
        assertEquals(CommitResult.Success, repository.savePerson(PersonDraft(id = person, name = "小鹿")))
    }

    @After
    fun closeDb() = db.close()

    @Test
    fun `one selected candidate is archived once and interaction ratio measures self`() = runBlocking {
        val second = PersonId("second")
        repository.savePerson(PersonDraft(id = second, name = "小雨"))
        val time = clock.epochMs()
        fun candidate(id: String, createdAt: Long) =
            ReplyCandidateEntity(id, "g1", person.value, id, "语气", id, "NONE", false, createdAt)
        db.replyCandidateDao().upsertAll(listOf(
            candidate("selected", time),
            candidate("other", time),
            candidate("expired", time - 25 * 60 * 60 * 1000)
        ))
        val round = RoundContext(RoundId("first-round"), person)
        val captured = listOf(
            CapturedMessage("m1", MessageRole.SELF, "你好"),
            CapturedMessage("m2", MessageRole.OTHER, "你好呀"),
            CapturedMessage("m3", MessageRole.SELF, "周末有安排吗")
        )
        val selected = CandidateId("selected")
        assertTrue(repository.commitRoundAndArchive(round, captured, listOf(selected, CandidateId("other"))) is CommitResult.Failure)
        assertTrue(db.chatDao().getForPerson(person.value).isEmpty())
        repeat(2) {
            assertEquals(CommitResult.Success, repository.commitRoundAndArchive(round, captured, listOf(selected, selected)))
        }
        val detail = requireNotNull(repository.getDetail(person))
        assertEquals(1, detail.archivedRoundCount)
        assertEquals(75, detail.ratio)
        val chat = detail.chats.flatMap { it.messages }
        assertEquals(4, chat.size)
        assertEquals(MessageRole.SELF, chat.last().role)
        assertEquals("selected", chat.last().text)
        assertEquals(listOf("selected"), db.replyCandidateDao().observeArchivedForPerson(person.value).first().map { it.id })
        assertEquals(listOf("other"), db.replyCandidateDao().getByIds(listOf("expired", "other")).map { it.id })
        val reverse = chat.mapIndexed { index, row ->
            CapturedMessage("r$index", if (row.role == MessageRole.SELF) MessageRole.OTHER else MessageRole.SELF, row.text)
        }
        assertEquals(CommitResult.Success, repository.commitRoundAndArchive(RoundContext(RoundId("second-round"), second), reverse, emptyList()))
        assertEquals(25, repository.getDetail(second)?.ratio)
    }

    @Test
    fun `background results preserve all manually edited fields including intentional clears`() = runBlocking {
        val life = (1..201).map { LifeItem("L$it", "兴趣", "条目 $it") }
        val memory = MemoryItem("M1", clock.today(), "看展", "周末去", MemoryStatus.PLANNED)
        val observation = Observation("慢热", "相处舒服", "步调稳定", listOf(ObservationTrait("方式", "耐心")), "顺其自然")
        assertEquals(CommitResult.Success, repository.updateObservation(person, "手填短评", observation))
        assertEquals(CommitResult.Success, repository.replaceLifeItems(person, life))
        assertEquals(CommitResult.Success, repository.replaceMemories(person, listOf(memory)))
        assertEquals(CommitResult.Success, repository.updateRecentStatus(person, null))
        assertEquals(CommitResult.Success, repository.updateInsight(person, null))
        val facts = composer.parseBgFacts("""
            {"life":[{"op":"remove","target_id":"L2"}],
             "memories":[{"op":"update","target_id":"M1","status":"occurred"}],
             "recent":{"op":"update","title":"覆盖","description":"覆盖","valid_until":"2026/12/30"}}
        """.trimIndent())
        val input = repository.getUnprocessedEventsForFacts(person)
        assertEquals(CommitResult.Success, repository.applyBgFactsResult(person, facts, input, usage("facts")))
        val profile = composer.parseBgProfile("""
            {"observation":{"trait":"覆盖","description":"覆盖"},
             "insight":{"title":"覆盖","description":"覆盖"}}
        """.trimIndent())
        assertEquals(CommitResult.Success, repository.applyBgProfileResult(person, profile, "round", usage("profile")))
        val detail = requireNotNull(repository.getDetail(person))
        assertEquals(setOf("observation", "life", "memories", "recent", "insight"), detail.manuallyEditedFields - "name")
        assertEquals("手填短评", detail.trait)
        assertEquals(observation, detail.observation)
        assertEquals(life.takeLast(200), detail.life)
        assertEquals(listOf(memory), detail.memories)
        assertNull(detail.recent)
        assertNull(detail.insight)
    }

    @Test
    fun `facts expiry and incremental profile scores tolerate missing evidence`() = runBlocking {
        val facts = composer.parseBgFacts("""
            {"recent":{"op":"update","title":"近况","description":"准备活动","valid_until":"tomorrow"}}
        """.trimIndent())
        assertEquals(CommitResult.Success, repository.applyBgFactsResult(
            person, facts, repository.getUnprocessedEventsForFacts(person), usage("facts")
        ))
        assertEquals(RecentStatus("近况", "准备活动"), repository.getDetail(person)?.recent)
        val partial = composer.parseBgProfile("""{"scores":{"intimacy":60},"observation":{"description":"保留观察"}}""")
        assertEquals(CommitResult.Success, repository.applyBgProfileResult(person, partial, "r1", usage("r1")))
        assertNull(repository.getDetail(person)?.summary?.scores)
        val remainder = composer.parseBgProfile("""
            {"scores":{"emotion":55,"trust":40,"safety":70,"initiative":50},
             "observation":{"label":"慢热","title":"愿意分享","traits":[],"advice":"先接话"}}
        """.trimIndent())
        assertEquals(CommitResult.Success, repository.applyBgProfileResult(person, remainder, "r2", usage("r2")))
        assertEquals(listOf(60, 55, 40, 70, 50), repository.getDetail(person)?.summary?.scores?.toOrderedList())
        assertTrue(requireNotNull(db.personDao().getById(person.value)).observationJson.orEmpty().contains("保留观察"))
    }

    @Test
    fun `bounded facts input advances only past included rounds and refuses replay`() = runBlocking {
        repeat(8) { idx ->
            val round = RoundContext(RoundId("r$idx"), person)
            assertEquals(CommitResult.Success, repository.commitRoundAndArchive(
                round, listOf(CapturedMessage("m$idx", MessageRole.OTHER, "测".repeat(4_000))), emptyList()
            ))
        }
        val first = repository.getUnprocessedEventsForFacts(person)
        assertTrue(first.hasMore)
        assertEquals("r4", first.latestRoundId)
        assertTrue(first.events.sumOf { it.length + 1 } <= 12_000)
        assertEquals(CommitResult.Success, repository.applyBgFactsResult(person, BgFactsPromptOutput(), first, usage("first")))
        assertTrue(repository.applyBgFactsResult(person, BgFactsPromptOutput(), first, usage("stale")) is CommitResult.Failure)
        val next = repository.getUnprocessedEventsForFacts(person)
        assertFalse(next.hasMore)
        assertEquals(3, next.pendingRoundCount)
        assertEquals("r7", next.latestRoundId)
    }

    // ═══════════ 阶段 3 数据层返工：旧快照 → 后台写 → 用户保存 的确定性交错 ═══════════

    @Test
    fun `stale editor save keeps background identity while explicit catalog clears survive extraction`() = runBlocking {
        val stale = PersonDraft(id = person, name = "小鹿")
        assertEquals(
            CommitResult.Success,
            repository.applyBgFactsResult(
                person,
                BgFactsPromptOutput(identity = BgIdentityPatch(city = "上海", job = "设计师", mbti = "INTJ", zodiac = "天秤")),
                repository.getUnprocessedEventsForFacts(person),
                usage("stale-bg")
            )
        )
        assertEquals("INTJ", repository.getDetail(person)?.summary?.mbti)
        assertEquals("天秤", repository.getDetail(person)?.summary?.zodiac)
        assertFalse("mbti" in repository.getDetail(person)!!.manuallyEditedFields)
        assertEquals(
            CommitResult.Success,
            repository.savePerson(stale.copy(ageText = "27"), markManual = true, original = stale)
        )
        val saved = repository.getDetail(person)!!
        assertEquals("27", saved.ageText)
        assertEquals("旧快照保存不得清掉后台城市", "上海", saved.city)
        assertEquals("旧快照保存不得清掉后台职业", "设计师", saved.job)
        assertFalse("city" in saved.manuallyEditedFields)
        assertFalse("job" in saved.manuallyEditedFields)

        assertEquals(CommitResult.Success, repository.updatePersonCatalog(person, PersonCatalogField.MBTI, null))
        assertEquals(CommitResult.Success, repository.updatePersonCatalog(person, PersonCatalogField.ZODIAC, ""))
        assertEquals(
            CommitResult.Success,
            repository.applyBgFactsResult(
                person,
                BgFactsPromptOutput(identity = BgIdentityPatch(mbti = "ENFP", zodiac = "天蝎")),
                repository.getUnprocessedEventsForFacts(person),
                usage("catalog-bg")
            )
        )
        val cleared = repository.getDetail(person)!!
        assertNull(cleared.summary.mbti)
        assertNull(cleared.summary.zodiac)
        assertTrue("mbti" in cleared.manuallyEditedFields)
        assertTrue("zodiac" in cleared.manuallyEditedFields)
    }

    @Test
    fun `stale item snapshot keeps background rows and field edits without collision overwrite`() = runBlocking {
        assertEquals(
            CommitResult.Success,
            repository.applyBgFactsResult(
                person,
                BgFactsPromptOutput(life = listOf(BgLifeOp(op = "add", category = "日常", content = "原始"))),
                repository.getUnprocessedEventsForFacts(person),
                usage("life-seed")
            )
        )
        val originalLife = repository.getDetail(person)!!.life
        assertEquals(
            CommitResult.Success,
            repository.applyBgFactsResult(
                person,
                BgFactsPromptOutput(
                    life = listOf(
                        BgLifeOp(op = "update", targetId = "L1", content = "后台改内容"),
                        BgLifeOp(op = "add", category = "日常", content = "后台新增")
                    )
                ),
                repository.getUnprocessedEventsForFacts(person),
                usage("life-bg")
            )
        )
        assertEquals(
            CommitResult.Success,
            repository.editLifeItems(
                person,
                originalLife,
                listOf(originalLife.single().copy(category = "兴趣"), LifeItem("L2", "兴趣", "用户新增"))
            )
        )
        val life = repository.getDetail(person)!!.life
        assertEquals(3, life.size)
        assertEquals("兴趣", life.single { it.id == "L1" }.category)
        assertEquals("后台改内容", life.single { it.id == "L1" }.content)
        assertEquals("L2", life.single { it.content == "后台新增" }.id)
        assertFalse(life.single { it.content == "用户新增" }.id == "L2")

        assertEquals(
            CommitResult.Success,
            repository.applyBgFactsResult(
                person,
                BgFactsPromptOutput(
                    memories = listOf(BgMemoryOp(op = "add", date = "2026-12-01", title = "看展", content = "原内容"))
                ),
                repository.getUnprocessedEventsForFacts(person),
                usage("mem-seed")
            )
        )
        val originalMemories = repository.getDetail(person)!!.memories
        assertEquals(
            CommitResult.Success,
            repository.applyBgFactsResult(
                person,
                BgFactsPromptOutput(
                    memories = listOf(
                        BgMemoryOp(op = "update", targetId = "M1", content = "后台补全"),
                        BgMemoryOp(op = "add", date = "2026-12-02", title = "后台新增", content = "后台内容", status = "occurred")
                    )
                ),
                repository.getUnprocessedEventsForFacts(person),
                usage("mem-bg")
            )
        )
        assertEquals(
            CommitResult.Success,
            repository.editMemories(
                person,
                originalMemories,
                listOf(
                    originalMemories.single().copy(status = MemoryStatus.OCCURRED),
                    MemoryItem("M2", "2026-12-03", "用户新增", "用户内容")
                )
            )
        )
        val memories = repository.getDetail(person)!!.memories
        assertEquals(3, memories.size)
        val m1 = memories.single { it.id == "M1" }
        assertEquals(MemoryStatus.OCCURRED, m1.status)
        assertEquals("后台补全", m1.content)
        assertEquals("M2", memories.single { it.content == "后台内容" }.id)
        assertFalse(memories.single { it.content == "用户内容" }.id == "M2")
    }

    private fun usage(id: String) = UsageEntry(
        id = id, personId = person, providerId = null, modelName = "mock",
        kind = UsageKind.MEMORY, source = UsageSource.MODEL_RESPONSE,
        epochMillis = clock.epochMs(), amountMicros = null, currency = null, firstTokenMillis = null
    )
}
