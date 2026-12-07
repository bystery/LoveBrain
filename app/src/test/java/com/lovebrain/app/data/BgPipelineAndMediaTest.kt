package com.lovebrain.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.media.PrivateMediaStore
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.RefreshGuideUseCase
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ExportedPersonRecord
import com.lovebrain.app.model.ExportedSupplement
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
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
class BgPipelineAndMediaTest {
    private lateinit var context: Context
    private lateinit var db: LoveBrainDatabase
    private lateinit var repo: RoomKnowledgeRepository
    private val personId = PersonId("test_person")
    private var today = "2026-10-10"
    private val clock = object : Clock {
        override fun wallClock() = "$today 12:00"
        override fun today() = this@BgPipelineAndMediaTest.today
        override fun epochMs() = 1_791_633_600_000L
    }

    @Before
    fun openDb() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LoveBrainDatabase::class.java).build()
        repo = RoomKnowledgeRepository(db, clock, PrivateMediaStore(context, db))
    }

    @After
    fun closeDb() = db.close()

    @Test
    fun supplementChangesDoNotResetChatCursor() = runBlocking {
        seed()
        val supplement = supplement("第一次线下见面")
        assertEquals(CommitResult.Success, repo.saveSupplement(supplement))
        val withoutChat = repo.getUnprocessedEventsForFacts(personId)
        assertEquals(0, withoutChat.pendingRoundCount)
        assertNull(withoutChat.latestRoundId)
        assertEquals(1, withoutChat.events.size)
        assertEquals(CommitResult.Success, repo.applyBgFactsResult(personId, BgFactsPromptOutput(), withoutChat, usage("facts_1")))
        assertNull(repo.getDetail(personId)?.factsCursorRoundId)
        assertTrue(repo.getUnprocessedEventsForFacts(personId).events.isEmpty())

        archive(1..10)
        val initialChats = repo.getUnprocessedEventsForFacts(personId)
        assertEquals(10, initialChats.pendingRoundCount)
        assertEquals("round_10", initialChats.latestRoundId)
        assertEquals(CommitResult.Success, repo.applyBgFactsResult(personId, BgFactsPromptOutput(), initialChats, usage("facts_2")))

        repo.saveSupplement(supplement.copy(text = "更新前的版本", date = "2026-09-01"))
        val beforeEdit = repo.getUnprocessedEventsForFacts(personId)
        assertEquals("round_10", beforeEdit.latestRoundId)
        assertEquals(0, beforeEdit.pendingRoundCount)
        assertEquals(1, beforeEdit.events.size)
        repo.saveSupplement(supplement.copy(text = "更新后仍待提取", date = "2026-09-01"))
        assertTrue(repo.applyBgFactsResult(personId, BgFactsPromptOutput(), beforeEdit, usage("facts_3")) is CommitResult.Failure)
        assertFalse(
            "补充互动令牌变更拒写时不得把 usage 事件落库",
            db.usageEventDao().observeAll().first().any { it.id == "facts_3" }
        )
        val afterEdit = repo.getUnprocessedEventsForFacts(personId)
        assertEquals(1, afterEdit.events.size)
        assertTrue(afterEdit.events.single().endsWith("更新后仍待提取"))
        assertEquals("round_10", afterEdit.latestRoundId)
        assertEquals(CommitResult.Success, repo.applyBgFactsResult(personId, BgFactsPromptOutput(), afterEdit, usage("facts_4")))
        assertTrue(repo.getUnprocessedEventsForFacts(personId).events.isEmpty())

        archive(11..11)
        val next = repo.getUnprocessedEventsForFacts(personId)
        assertEquals(1, next.pendingRoundCount)
        assertEquals(2, next.events.size)
        assertTrue(next.events.all { it.endsWith("测试消息 11") })
    }

    @Test
    fun crossedThresholdsRunOnceAndPersistPriceMetadata() = runBlocking {
        seed()
        archive(1..21)
        archive(21..21)
        assertEquals(21, repo.getDetail(personId)?.archivedRoundCount)
        assertEquals(21, repo.getWindowEventsForProfile(personId).pendingRoundCount)
        val gateway = mockk<AiGateway>()
        every { gateway.snapshotProviderConfig() } returns ProviderRequestConfig(
            ticketId = "test-provider",
            apiKey = "unit-test",
            baseUrl = "https://api.example.test",
            model = "test-model",
            providerName = "测试工单"
        )
        val tasks = mutableListOf<String>()
        coEvery { gateway.generateRawWithMetadata(any(), any(), any(), any()) } answers {
            assertTrue("后台任务必须开启思考模式", arg<Boolean>(3))
            val user = secondArg<String>()
            if ("<new_events>" in user) {
                tasks += "facts"
                RawGenerationResult("{}", "stop", usage = StreamUsage(costYuan = 0.0001236))
            } else {
                assertTrue("05_bg_profile 缺少必需的对话窗口", "<window_events>" in user)
                tasks += "profile"
                RawGenerationResult("""{"phase":"暧昧期"}""", "stop")
            }
        }
        val refresh = mockk<RefreshGuideUseCase>()
        coEvery { refresh(personId) } returns CommitResult.Success
        val coordinator = BackgroundKnowledgeCoordinator(gateway, composer(), repo, refresh, clock)
        coordinator.onRoundArchivedOrSupplementAdded(personId)
        coordinator.onRoundArchivedOrSupplementAdded(personId)

        assertEquals(listOf("facts", "profile"), tasks)
        assertEquals(RelationPhase.AMBIGUOUS, repo.getDetail(personId)?.summary?.phase)
        assertEquals("round_21", repo.getDetail(personId)?.factsCursorRoundId)
        assertEquals("round_21", repo.getDetail(personId)?.profileCursorRoundId)
        val usageRows = db.usageEventDao().observeAll().first()
        val factsUsage = usageRows.single { it.id.startsWith("bg_facts_") }
        val profileUsage = usageRows.single { it.id.startsWith("bg_profile_") }
        assertEquals(124L, factsUsage.amountMicros)
        assertEquals("CNY", factsUsage.currency)
        assertEquals("测试工单", factsUsage.providerName)
        assertNull(profileUsage.amountMicros)
        assertNull(profileUsage.currency)
    }

    @Test
    fun expiredRecentStatusIsOmittedFromDetailsAndExport() = runBlocking {
        seed()
        assertEquals(CommitResult.Success, repo.updateRecentStatus(personId, RecentStatus("近况", "测试", validUntil = today)))
        assertEquals("近况", repo.getDetail(personId)?.recent?.title)
        today = "2026-10-11"
        assertNull(repo.getDetail(personId)?.recent)
        assertNull(repo.exportPortable().records.single().recent)
        assertTrue(repo.updateRecentStatus(personId, RecentStatus("近况", "测试", validUntil = "2026-02-30")) is CommitResult.Failure)
    }

    @Test
    fun invalidRecordRejectsWholeImportAndValidOverflowIsBounded() = runBlocking {
        val valid = ExportedPersonRecord("ok", "长".repeat(25), tags = listOf("甲", "乙", "丙", "丁"))
        val invalid = ExportedPersonRecord("invalid", "有效昵称", memories = listOf(listOf("缺正文", "错误结构")))
        val result = repo.importPortable(KnowledgeExportEnvelope(records = listOf(valid, invalid)))
        assertTrue(result is CommitResult.Failure)
        assertTrue((result as CommitResult.Failure).message.contains("第 2 个"))
        assertTrue(db.personDao().getAll().isEmpty())
        assertEquals(CommitResult.Success, repo.importPortable(KnowledgeExportEnvelope(records = listOf(valid))))
        val imported = repo.getDetail(PersonId("ok")) ?: error("导入人物缺失")
        assertEquals("长".repeat(20), imported.summary.name)
        assertEquals(listOf("甲", "乙", "丙"), imported.summary.tags)
    }

    @Test
    fun cleanupRespectsSharedReferencesAcrossCurrentAndLegacyMediaLocations() = runBlocking {
        val avatar = PrivateMediaKey.avatar("png")
        val audio = PrivateMediaKey.audio("m4a")
        val avatarFile = File(context.filesDir, avatar).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val audioFile = File(context.filesDir, "media/audio/$audio").apply {
            check(parentFile?.let { it.isDirectory || it.mkdirs() } == true)
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val another = PersonId("another")
        assertEquals(CommitResult.Success, repo.savePerson(PersonDraft(id = personId, name = "甲", photoPath = avatar)))
        assertEquals(CommitResult.Success, repo.savePerson(PersonDraft(id = another, name = "乙", photoPath = avatar)))
        assertEquals(CommitResult.Success, repo.saveSupplement(supplement("语音").copy(audioPath = audio, audioMime = "audio/mp4")))
        val archived = repo.exportPreparedArchive(listOf(personId))
        assertEquals(2, archived.version)
        assertTrue(repo.importPortable(archived) is CommitResult.Failure)
        assertEquals(avatar, archived.records.single().photoPath)
        assertEquals(audio, archived.records.single().supplements.single().audioPath)
        assertEquals(CommitResult.Success, repo.deleteSupplement(personId, "sup_test"))
        assertFalse(audioFile.exists())
        assertEquals(CommitResult.Success, repo.deletePerson(personId))
        assertTrue(avatarFile.exists())
        assertEquals(CommitResult.Success, repo.savePerson(PersonDraft(id = another, name = "乙", photoPath = null)))
        assertFalse(avatarFile.exists())
    }

    @Test
    fun preparedArchiveRestoresAttachmentsWithNewSupplementIds() = runBlocking {
        val photo = PrivateMediaKey.avatar("png")
        val audio = PrivateMediaKey.audio("m4a")
        val source = ExportedPersonRecord(
            id = personId.value,
            name = "备份人物",
            photoPath = photo,
            supplements = listOf(ExportedSupplement(today, SupplementKind.VOICE, "留音", audio, "audio/mp4", 1L))
        )
        assertTrue(repo.importPortable(KnowledgeExportEnvelope(records = listOf(source))) is CommitResult.Failure)
        val archive = KnowledgeExportEnvelope(version = 2, records = listOf(source))
        assertEquals(CommitResult.Success, repo.importPreparedArchive(archive))
        assertEquals(CommitResult.Success, repo.importPreparedArchive(archive))
        val added = db.personDao().getAll().map { person ->
            assertEquals(photo, person.photoPath)
            db.supplementDao().getForPerson(person.id).single()
        }
        assertEquals(2, added.size)
        assertEquals(2, added.map { it.id }.distinct().size)
        assertTrue(added.all { it.audioPath == audio && it.audioMime == "audio/mp4" })
    }

    private suspend fun seed() {
        assertEquals(CommitResult.Success, repo.savePerson(PersonDraft(id = personId, name = "测试人物")))
    }

    private fun supplement(text: String) = SupplementItem(
        id = "sup_test",
        personId = personId,
        date = today,
        kind = SupplementKind.NOTE,
        text = text,
        createdAtMillis = clock.epochMs()
    )

    private suspend fun archive(indices: IntRange) {
        for (index in indices) {
            assertEquals(
                CommitResult.Success,
                repo.commitRoundAndArchive(
                    RoundContext(RoundId("round_$index"), personId),
                    listOf(
                        CapturedMessage("other_$index", MessageRole.OTHER, "测试消息 $index"),
                        CapturedMessage("self_$index", MessageRole.SELF, "测试消息 $index")
                    ),
                    emptyList()
                )
            )
        }
    }

    private fun composer() = PromptComposer(PromptSourcePort { path ->
        val stream = javaClass.classLoader?.getResourceAsStream(path) ?: throw PromptAssetMissingException(path)
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    })

    private fun usage(id: String) = UsageEntry(
        id = id,
        personId = personId,
        providerId = null,
        modelName = "fixture",
        kind = UsageKind.MEMORY,
        source = UsageSource.MODEL_RESPONSE,
        epochMillis = clock.epochMs(),
        amountMicros = null,
        currency = null,
        firstTokenMillis = null
    )
}
