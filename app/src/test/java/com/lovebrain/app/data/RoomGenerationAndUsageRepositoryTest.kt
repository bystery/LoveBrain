package com.lovebrain.app.data

import androidx.room.withTransaction
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonDao
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.ReplyCandidateDao
import com.lovebrain.app.data.db.ReplyCandidateEntity
import com.lovebrain.app.data.db.UsageEventDao
import com.lovebrain.app.data.db.UsageEventEntity
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.ShareGenerationResult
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
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 账本落库的人物归一化契约：record / completeReply / completeShare 三处共用同一口径，
 * 生成期间人物被删除时绝不留下指向已删人物的悬空 personId。
 */
class RoomGenerationAndUsageRepositoryTest {

    private lateinit var db: LoveBrainDatabase
    private lateinit var personDao: PersonDao
    private lateinit var usageEventDao: UsageEventDao
    private lateinit var candidateDao: ReplyCandidateDao
    private lateinit var repo: RoomGenerationAndUsageRepository

    private val clock = FixedClock(1_766_000_000_000L)
    private val personId = PersonId("p_alive")
    private val deletedPersonId = PersonId("p_gone")

    private val insertedUsage = mutableListOf<UsageEventEntity>()

    @Before
    fun setUp() {
        mockkStatic("androidx.room.RoomDatabaseKt")
        insertedUsage.clear()

        personDao = mockk(relaxed = true) {
            coEvery { getById(personId.value) } returns person(personId.value, "林小鹿")
            coEvery { getById(deletedPersonId.value) } returns null
        }
        usageEventDao = mockk(relaxed = true) {
            coEvery { insert(any()) } answers {
                insertedUsage += firstArg<UsageEventEntity>()
            }
        }
        candidateDao = mockk(relaxed = true)
        db = mockk(relaxed = true) {
            every { personDao() } returns personDao
            every { usageEventDao() } returns usageEventDao
            every { replyCandidateDao() } returns candidateDao
        }
        coEvery { any<LoveBrainDatabase>().withTransaction(any<suspend () -> Any?>()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }

        repo = RoomGenerationAndUsageRepository(db, clock)
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    private fun person(id: String, name: String) = PersonEntity(
        id = id,
        name = name,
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
        archivedRoundCount = 0,
        updatedAtMillis = clock.epochMs()
    )

    private fun usage(personId: PersonId?, label: String = "") = UsageEntry(
        id = "usage_1",
        personId = personId,
        personDisplayLabel = label,
        providerId = ProviderId("prov_1"),
        modelName = "m1",
        kind = UsageKind.REPLY,
        source = UsageSource.MODEL_RESPONSE,
        epochMillis = clock.epochMs(),
        amountMicros = 1200L,
        currency = "CNY",
        firstTokenMillis = 300L
    )

    private val selectedModel = SelectedModel(
        providerId = ProviderId("prov_1"),
        modelId = ModelId("m1"),
        modelName = "m1",
        credentialRef = CredentialRef("secure:prov_1"),
        endpoint = "https://api.example.com/v1/chat/completions"
    )

    private fun candidate(personId: PersonId) = ReplyCandidate(
        id = CandidateId("gen_1:0"),
        generationId = GenerationId("gen_1"),
        personId = personId,
        key = "recommended",
        tone = "推荐",
        text = "先吃口热乎的别饿着",
        feedback = CandidateFeedback.NONE
    )

    @Test
    fun `record anonymizes a dangling personId when the person was deleted mid-generation`() = runTest {
        assertEquals(CommitResult.Success, repo.record(usage(deletedPersonId, label = "林小鹿")))

        val row = insertedUsage.single()
        assertNull("已删人物不得留下悬空 personId", row.personId)
        assertEquals("已删除人物", row.personDisplayLabel)
    }

    @Test
    fun `record keeps a live personId and fills the display label from the person name`() = runTest {
        assertEquals(CommitResult.Success, repo.record(usage(personId)))

        val row = insertedUsage.single()
        assertEquals(personId.value, row.personId)
        assertEquals("人物在时以名字补默认标签", "林小鹿", row.personDisplayLabel)
    }

    @Test
    fun `completeShare anonymizes a dangling personId when the person was deleted mid-generation`() = runTest {
        val result = ShareGenerationResult(
            generationId = GenerationId("gen_share"),
            results = emptyList(),
            usage = usage(deletedPersonId, label = "林小鹿")
        )

        // 过去这里只按 request.personId 查名字，查不到就写空标签，personId 原样悬空落库
        assertEquals(
            CommitResult.Success,
            repo.completeShare(
                ShareGenerationRequest(
                    id = GenerationId("gen_share"),
                    personId = deletedPersonId,
                    selectedModel = selectedModel
                ),
                result
            )
        )

        val row = insertedUsage.single()
        assertNull(row.personId)
        assertEquals("已删除人物", row.personDisplayLabel)
    }

    @Test
    fun `completeShare fills the person name for a live person`() = runTest {
        val request = ShareGenerationRequest(GenerationId("gen_share"), personId, selectedModel)
        assertEquals(
            CommitResult.Success,
            repo.completeShare(request, ShareGenerationResult(GenerationId("gen_share"), emptyList(), usage(personId)))
        )

        val row = insertedUsage.single()
        assertEquals(personId.value, row.personId)
        assertEquals("林小鹿", row.personDisplayLabel)
    }

    @Test
    fun `completeShare leaves a personless share entry untouched without touching the person table`() = runTest {
        // 分享本就允许不带人物：personId 为 null 时不查库、不归一化、标签保持原样
        assertEquals(
            CommitResult.Success,
            repo.completeShare(
                ShareGenerationRequest(GenerationId("gen_share"), null, selectedModel),
                ShareGenerationResult(GenerationId("gen_share"), emptyList(), usage(null))
            )
        )

        val row = insertedUsage.single()
        assertNull(row.personId)
        assertEquals("", row.personDisplayLabel)
        coVerify(exactly = 0) { personDao.getById(any()) }
    }

    @Test
    fun `completeReply anonymizes the usage row when its personId no longer resolves`() = runTest {
        // 轮次人物仍在（候选可落库），但账单条的 personId 指向另一个已删人物
        val result = GenerationResult(
            generationId = GenerationId("gen_1"),
            candidates = listOf(candidate(personId)),
            usage = usage(deletedPersonId, label = "林小鹿")
        )

        assertEquals(
            CommitResult.Success,
            repo.completeReply(
                GenerationRequest(
                    id = GenerationId("gen_1"),
                    round = RoundContext(RoundId("r_1"), personId),
                    selectedModel = selectedModel,
                    kind = UsageKind.REPLY,
                    messages = emptyList()
                ),
                result
            )
        )

        val row = insertedUsage.single()
        assertNull(row.personId)
        assertEquals("已删除人物", row.personDisplayLabel)
        val candidates = slot<List<ReplyCandidateEntity>>()
        coVerify { candidateDao.upsertAll(capture(candidates)) }
        assertEquals(personId.value, candidates.captured.single().personId)
    }

    @Test
    fun `completeReply still refuses to commit when the round person no longer exists`() = runTest {
        val res = repo.completeReply(
            GenerationRequest(
                id = GenerationId("gen_1"),
                round = RoundContext(RoundId("r_1"), deletedPersonId),
                selectedModel = selectedModel,
                kind = UsageKind.REPLY,
                messages = emptyList()
            ),
            GenerationResult(GenerationId("gen_1"), listOf(candidate(deletedPersonId)), usage(deletedPersonId))
        )

        assertTrue("轮次人物已删时必须显式失败，不得落候选", res is CommitResult.Failure)
        assertTrue(insertedUsage.isEmpty())
        coVerify(exactly = 0) { candidateDao.upsertAll(any()) }
    }
}
