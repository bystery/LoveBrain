package com.lovebrain.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.PersonCatalogField
import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.RefreshGuideUseCase
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgIdentityPatch
import com.lovebrain.app.model.BgLifeOp
import com.lovebrain.app.model.BgMemoryOp
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.BgScoresOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.model.UserProfile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 覆盖 v1.5 核心数据与拍板决议：
 * - 决策 1A：删人物级联删资料/聊天/候选，匿名化保留 UsageEvent 账本；
 * - 决策 2A：commitRoundAndArchive 双轨落库（归档候选 + 写入真实对话流水 + 递增 archivedRoundCount）；
 * - 04_bg_facts 人工编辑字段保护；
 * - 05_bg_profile 将非空雷达分数与已有维度合并；
 * - LegacyV142Migrator 老库迁移（8 阶段 -> 7 阶段，旧五维置 null 禁错位硬塞）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class RoomKnowledgeAndMigrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var db: LoveBrainDatabase
    private lateinit var knowledgeRepo: RoomKnowledgeRepository
    private lateinit var genUsageRepo: RoomGenerationAndUsageRepository

    private val fixedClock = object : Clock {
        override fun wallClock() = "12:00"
        override fun today() = "2026-12-06"
        override fun epochMs() = 1_765_000_000_000L
    }

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, LoveBrainDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        knowledgeRepo = RoomKnowledgeRepository(db, fixedClock)
        genUsageRepo = RoomGenerationAndUsageRepository(db, fixedClock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `decision 1A and 2A - dual-track round commit then person delete anonymizes usage`() = runBlocking {
        val pid = PersonId("p_alice")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿", city = "杭州"), markManual = true)
        )

        val round = RoundContext(RoundId("r_1"), pid)
        val genId = GenerationId("g_1")
        val candId = CandidateId("g_1:0")
        val usage = UsageEntry(
            id = "g_1",
            personId = pid,
            personDisplayLabel = "林小鹿",
            providerId = ProviderId("prov_1"),
            modelName = "deepseek-v4-flash",
            kind = UsageKind.REPLY,
            source = UsageSource.MODEL_RESPONSE,
            epochMillis = fixedClock.epochMs(),
            amountMicros = 12_500L,
            currency = "CNY",
            firstTokenMillis = 320L
        )
        val req = GenerationRequest(
            id = genId,
            round = round,
            selectedModel = SelectedModel(
                ProviderId("prov_1"), ModelId("deepseek-v4-flash"), "deepseek-v4-flash",
                CredentialRef("secure:prov_1"), "https://api.deepseek.com/v1"
            ),
            kind = UsageKind.REPLY,
            messages = listOf(CapturedMessage("m1", MessageRole.OTHER, "刚下班好饿"))
        )
        val res = GenerationResult(
            generationId = genId,
            candidates = listOf(ReplyCandidate(candId, genId, pid, "recommended", "推荐", "赶紧去吃口热乎的")),
            usage = usage
        )
        assertEquals(CommitResult.Success, genUsageRepo.completeReply(req, res))

        // 决策 2A：双轨归档选中候选 + 写入真实对话流水
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.commitRoundAndArchive(
                round = round,
                capturedMessages = req.messages,
                selectedCandidateIds = listOf(candId)
            )
        )
        val detail = knowledgeRepo.getDetail(pid)!!
        assertEquals(1, detail.archivedRoundCount)
        val allMsgs = detail.chats.flatMap { it.messages }
        assertEquals(2, allMsgs.size)
        assertEquals(MessageRole.OTHER, allMsgs[0].role)
        assertEquals(MessageRole.SELF, allMsgs[1].role)
        assertEquals("赶紧去吃口热乎的", allMsgs[1].text)
        assertEquals(1, genUsageRepo.observeForPerson(pid).first().size)

        // 决策 1A：删除人物后级联清理资料/聊天/候选，匿名化保留 UsageEntry
        assertEquals(CommitResult.Success, knowledgeRepo.deletePerson(pid))
        assertNull(knowledgeRepo.getDetail(pid))
        assertTrue(genUsageRepo.observeForPerson(pid).first().isEmpty())

        val remainingUsage = genUsageRepo.entries(UsageFilter.ALL).first()
        assertEquals(1, remainingUsage.size)
        assertNull("删人物后 UsageEntry.personId 应置空匿名化", remainingUsage.first().personId)
        assertEquals("已删除人物", remainingUsage.first().personDisplayLabel)
        assertEquals(12_500L, remainingUsage.first().amountMicros)
    }

    @Test
    fun `bg_facts respects manually edited fields and profile merges partial scores`() = runBlocking {
        val pid = PersonId("p_bob")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿", city = "杭州"), markManual = true)

        val dummyUsage = UsageEntry(
            id = "u_bg1", personId = pid, providerId = null, modelName = "m",
            kind = UsageKind.MEMORY, source = UsageSource.MODEL_RESPONSE,
            epochMillis = fixedClock.epochMs(), amountMicros = null, currency = null, firstTokenMillis = null
        )
        knowledgeRepo.applyBgFactsResult(
            personId = pid,
            output = BgFactsPromptOutput(
                identity = BgIdentityPatch(city = "上海", job = "设计师"),
                life = listOf(BgLifeOp(op = "add", category = "兴趣", content = "喜欢悬疑片"))
            ),
            input = FactsInput(10, "r_10", emptyList(), emptyList()),
            usage = dummyUsage
        )
        val afterFacts = knowledgeRepo.getDetail(pid)!!
        assertEquals("人工填过的城市不得被 AI 覆盖", "杭州", afterFacts.city)
        assertEquals("未人工填写的空字段允许 AI 补漏", "设计师", afterFacts.job)
        assertEquals(1, afterFacts.life.size)

        knowledgeRepo.applyBgProfileResult(
            personId = pid,
            output = BgProfilePromptOutput(
                phase = "暧昧期",
                scores = BgScoresOutput(intimacy = 70, emotion = null, trust = 60, safety = 55, initiative = 65)
            ),
            newProfileCursorRoundId = "r_20",
            usage = dummyUsage.copy(id = "u_bg2")
        )
        val partial = knowledgeRepo.getDetail(pid)!!
        assertEquals(RelationPhase.AMBIGUOUS, partial.summary.phase)
        assertNull(partial.summary.scores)
        val savedPartial = Json.decodeFromString<BgScoresOutput>(db.personDao().getById(pid.value)!!.scoresJson!!)
        assertEquals(BgScoresOutput(intimacy = 70, trust = 60, safety = 55, initiative = 65), savedPartial)

        knowledgeRepo.applyBgProfileResult(
            personId = pid,
            output = BgProfilePromptOutput(
                scores = BgScoresOutput(emotion = 75)
            ),
            newProfileCursorRoundId = "r_40",
            usage = dummyUsage.copy(id = "u_bg3")
        )
        val full = knowledgeRepo.getDetail(pid)!!
        assertEquals(75, full.summary.scores?.emotion)
        assertEquals(70, full.summary.scores?.intimacy)
    }

    @Test
    fun `legacy v142 migrator maps 8 stages to 7 stages and forces old scores to null`() = runBlocking {
        val kbRoot = tmp.newFolder("knowledge")
        val kbDir = File(kbRoot, "xiaolu").apply { mkdirs() }
        File(kbDir, "kb.json").writeText(
            """{"name":"xiaolu","displayName":"小鹿","stage":"危机期","turnCount":12,"active":true}"""
        )
        File(kbDir, "understand").mkdirs()
        File(kbDir, "understand/me.md").writeText("我是一个产品经理，喜欢阅读")
        File(kbDir, "understand/her.md").writeText("城市：杭州\n职业：插画师")
        File(kbDir, "understand/warmth.md").writeText("## 当前状态\n- 阶段标签：危机期")
        File(kbDir, "moment").mkdirs()
        File(kbDir, "moment/recent.md").writeText("HER: 今天好累\nME: 辛苦了早点休息")

        val settings = mockk<SettingsStorePort>(relaxed = true)
        val migrator = migrator(kbRoot, settings)
        val count = migrator.migrateIfNeeded()
        assertEquals(1, count)

        val migrated = knowledgeRepo.getDetail(PersonId("legacy_xiaolu"))!!
        assertEquals("小鹿", migrated.summary.name)
        assertEquals("旧 8 阶段危机期应降级映射为磨合期", RelationPhase.ADJUSTING, migrated.summary.phase)
        assertNull("旧五维语义不对等必须置 null", migrated.summary.scores)
        assertEquals(2, migrated.chats.flatMap { it.messages }.size)

        val selfProfile = genUsageRepo.getProfile()
        assertTrue(selfProfile.intro.contains("产品经理"))
    }

    @Test
    fun legacyUpgradeRetainsStructuredDataAndRetriesOnlyBrokenDirectories() = runBlocking {
        val root = tmp.newFolder("structured_legacy")
        val good = legacyPerson(root, "good")
        val missing = legacyPerson(root, "missing")
        val corrupt = legacyPerson(root, "corrupt")
        assertTrue(File(missing, "understand/warmth.md").delete())
        File(corrupt, "understand/her.md").writeBytes(byteArrayOf(0xc3.toByte(), 0x28))
        val settings = mockk<SettingsStorePort>(relaxed = true)
        var completed = false
        every { settings.v15MigrationCompleted } answers { completed }
        every { settings.v15MigrationCompleted = any() } answers { completed = firstArg() }

        val migrator = migrator(root, settings)
        assertEquals(2, migrator.migrateIfNeeded())
        assertFalse(completed)
        assertEquals(0, migrator.migrateIfNeeded())
        val migrated = knowledgeRepo.getDetail(PersonId("legacy_good")) ?: error("有效人物未迁移")
        assertEquals("阿澈", migrated.summary.name)
        assertEquals("26", migrated.ageText)
        assertEquals("杭州", migrated.city)
        assertEquals("编辑", migrated.job)
        assertEquals(listOf("家庭背景", "兴趣库", "雷区"), migrated.life.map { it.category })
        assertEquals(RelationPhase.ADJUSTING, migrated.summary.phase)
        assertNull(migrated.summary.scores)
        assertTrue(migrated.insight?.description?.contains("承诺度：67/100") == true)
        assertEquals("2026-10-01", migrated.memories.single().fullDate)
        assertEquals(listOf("示例开头", "示例回复"), migrated.chats.single().messages.map { it.text })
        assertEquals(1, migrated.archivedRoundCount)

        val self = genUsageRepo.getProfile()
        assertEquals("阿岚", self.name)
        assertEquals("27", self.ageText)
        assertEquals("苏州", self.city)
        assertEquals("教师", self.job)
        assertEquals(listOf("阅读", "摄影"), self.choices["interests"]?.get("culture"))
        assertTrue(self.customOptions.isEmpty())
        assertNull(knowledgeRepo.getDetail(PersonId("legacy_missing"))!!.insight)

        File(good, "understand/her.md").copyTo(File(corrupt, "understand/her.md"), overwrite = true)
        assertEquals(1, migrator.migrateIfNeeded())
        assertTrue(completed)
        assertEquals(0, migrator.migrateIfNeeded())
        assertEquals(3, db.personDao().getAll().size)
    }

    @Test
    fun `v2 merges four legacy sources without touching current data or skipping pending native rounds`() = runBlocking {
        val root = tmp.newFolder("legacy_incremental")
        val legacy = legacyPerson(root, "active")
        legacyPerson(root, "already_deleted")
        File(legacy, "kb.json").writeText("""{"name":"active","active":true}""")
        assertTrue(File(legacy, "memory").mkdir())
        assertTrue(File(legacy, "recent").mkdir())
        val duplicateRound = """
            - [2026-10-08 10:30]
            <!-- round:msgIds:abc -->
            她：归档问题
            #线下约定

            补充第二段
            我：归档回答
            我：归档回答
        """.trimIndent()
        File(legacy, "memory/raw_topic.md").writeText(
            """
            # [2026-10-09 11:00] 旧话题
            ## [2026-10-09 11:00] 状态变化
            她：这行只是状态注记
            ### [2026-10-09 11:00] 对话记录
            """.trimIndent() + "\n" + duplicateRound
        )
        File(legacy, "memory/raw_chat.md").writeText(
            duplicateRound + "\n\n" + """
            - [2026-10-09 10:30]
            HER: 暂存问题
            ME: 暂存回答
            """.trimIndent()
        )
        File(legacy, "moment/recent.md").writeText(
            """
            - [2026-10-10 10:30]
            她：旧版已写入这条
            我（确认已发送）：本轮新增的确认
            """.trimIndent()
        )
        File(legacy, "recent/chatlog.md").writeText(
            """
            <!-- sent:2026-10-11 10:30 linked:null version:fixture candidate:null -->
            我（确认已发送）：独立确认
            """.trimIndent()
        )

        val pid = PersonId("legacy_active")
        assertEquals(CommitResult.Success, knowledgeRepo.savePerson(PersonDraft(id = pid, name = "新版手改", city = "长沙"), markManual = true))
        val originalId = "${pid.value}_legacy_4"
        val originalRound = "${pid.value}_round_2"
        val epoch = LocalDateTime.of(2026, 10, 10, 10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val original = ChatMessageEntity(originalId, pid.value, originalRound, MessageRole.OTHER.name, "旧版已写入这条", epoch + 4, "2026-10-10")
        db.chatDao().insertAll(listOf(original))
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.commitRoundAndArchive(
                RoundContext(RoundId("native_round"), pid),
                listOf(CapturedMessage("native_message", MessageRole.OTHER, "新版原有对话")),
                emptyList()
            )
        )
        val settings = mockk<SettingsStorePort>(relaxed = true)
        every { settings.v15MigrationCompleted } returns true
        every { settings.selectedPersonId } returns null
        var completed = false
        every { settings.v15MigrationV2Completed } answers { completed }
        every { settings.v15MigrationV2Completed = any() } answers { completed = firstArg() }
        val personContext = SettingsPersonContextRepository(settings)
        val migrator = migrator(root, settings, personContext)

        assertEquals(1, migrator.migrateIfNeeded())
        assertTrue(completed)
        assertNull(db.personDao().getById("legacy_already_deleted"))
        assertEquals(pid, personContext.selectedPerson.value)
        assertEquals(0, migrator.migrateIfNeeded())
        completed = false // 模拟数据事务成功之后、偏好标记持久化之前中断。
        assertEquals(0, migrator.migrateIfNeeded())
        assertTrue(completed)

        val archived = db.chatDao().getInArchiveOrder(pid.value)
        assertEquals(
            listOf(
                "归档问题\n#线下约定\n\n补充第二段", "归档回答", "归档回答",
                "暂存问题", "暂存回答", "旧版已写入这条", "本轮新增的确认", "独立确认", "新版原有对话"
            ),
            archived.map { it.text }
        )
        assertEquals(original, archived.single { it.id == originalId })
        assertEquals(originalRound, archived.single { it.text == "本轮新增的确认" }.roundId)
        val detail = knowledgeRepo.getDetail(pid)!!
        assertEquals("新版手改", detail.summary.name)
        assertEquals("长沙", detail.city)
        assertEquals(5, detail.archivedRoundCount)
        assertEquals(55, detail.ratio)
        assertEquals(5, detail.trend.size)
        assertEquals(archived[7].roundId, detail.factsCursorRoundId)
        val pending = knowledgeRepo.getUnprocessedEventsForFacts(pid)
        assertEquals(1, pending.pendingRoundCount)
        assertEquals("native_round", pending.latestRoundId)
        assertTrue(pending.events.single().endsWith("新版原有对话"))
    }

    @Test
    fun `same minute historical supplement keeps the facts cursor at the last grouped round`() = runBlocking {
        val root = tmp.newFolder("same_minute_history")
        val legacy = legacyPerson(root, "same_minute")
        val memory = File(legacy, "memory").also { check(it.mkdir()) }
        File(memory, "raw_topic.md").writeText(
            """
            - [2026-10-10 10:30]
            她：第一轮
            - [2026-10-10 10:30]
            她：第二轮
            """.trimIndent()
        )
        File(legacy, "moment/recent.md").writeText(
            """
            - [2026-10-10 10:30]
            她：第一轮
            我：补回第一轮的回复
            """.trimIndent()
        )

        val personId = PersonId("legacy_same_minute")
        assertEquals(CommitResult.Success, knowledgeRepo.savePerson(PersonDraft(id = personId, name = "同分钟人物")))
        val nativeRound = RoundId("native_round")
        assertEquals(CommitResult.Success, knowledgeRepo.commitRoundAndArchive(
            RoundContext(nativeRound, personId),
            listOf(CapturedMessage("native_message", MessageRole.OTHER, "新版待抽取")),
            emptyList()
        ))
        val settings = mockk<SettingsStorePort>(relaxed = true)
        every { settings.v15MigrationCompleted } returns true
        var completed = false
        every { settings.v15MigrationV2Completed } answers { completed }
        every { settings.v15MigrationV2Completed = any() } answers { completed = firstArg() }
        val migrator = migrator(root, settings)

        assertEquals(1, migrator.migrateIfNeeded())
        val archive = db.chatDao().getInArchiveOrder(personId.value)
        assertEquals(listOf("第一轮", "补回第一轮的回复", "第二轮", "新版待抽取"), archive.map { it.text })
        assertEquals(1, archive.take(3).map { it.epochMillis }.distinct().size)
        val firstRoundId = archive[0].roundId
        val secondRoundId = archive[2].roundId
        assertEquals(listOf(firstRoundId, firstRoundId, secondRoundId, nativeRound.value), archive.map { it.roundId })
        assertFalse(firstRoundId == secondRoundId)

        repeat(2) { pass ->
            assertEquals(secondRoundId, knowledgeRepo.getDetail(personId)?.factsCursorRoundId)
            val facts = knowledgeRepo.getUnprocessedEventsForFacts(personId)
            assertEquals(1, facts.pendingRoundCount)
            assertEquals(nativeRound.value, facts.latestRoundId)
            assertTrue(facts.events.single().endsWith("新版待抽取"))
            if (pass == 0) {
                completed = false
                assertEquals(0, migrator.migrateIfNeeded())
                assertEquals(archive, db.chatDao().getInArchiveOrder(personId.value))
            }
        }
    }

    @Test
    fun `v2 persists head and middle supplements in chat order and replays with original timestamps`() = runBlocking {
        val root = tmp.newFolder("ordered_history")
        val legacy = legacyPerson(root, "ordered")
        val memory = File(legacy, "memory").also { check(it.mkdir()) }
        File(memory, "raw_chat.md").writeText(
            """
            - [2026-10-10 10:29]
            HER: Earlier
            - [2026-10-10 10:30]
            HER: Head A
            ME: Head B
            - [2026-10-10 10:30]
            <!-- round:msgIds:middle -->
            HER: Middle A
            ME: Middle B
            HER: Middle C
            - [2026-10-10 10:31]
            ME: Later
            """.trimIndent()
        )
        File(legacy, "moment/recent.md").writeText(
            """
            - [2026-10-10 10:30]
            <!-- round:msgIds:middle -->
            ME: Middle B
            HER: Middle C
            HER: Middle C
            ME: Middle D
            """.trimIndent()
        )
        val pid = PersonId("legacy_ordered")
        assertEquals(CommitResult.Success, knowledgeRepo.savePerson(PersonDraft(id = pid, name = "Ordered")))
        val epoch = LocalDateTime.of(2026, 10, 10, 10, 30)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val originals = listOf(
            ChatMessageEntity("${pid.value}_legacy_4", pid.value, "head", MessageRole.SELF.name, "Head B", epoch + 4, "2026-10-10"),
            ChatMessageEntity("${pid.value}_legacy_5", pid.value, "middle", MessageRole.OTHER.name, "Middle A", epoch + 5, "2026-10-10"),
            ChatMessageEntity("${pid.value}_legacy_6", pid.value, "middle", MessageRole.OTHER.name, "Middle C", epoch + 6, "2026-10-10")
        )
        db.chatDao().insertAll(originals)
        val settings = mockk<SettingsStorePort>(relaxed = true)
        every { settings.v15MigrationCompleted } returns true
        var completed = false
        every { settings.v15MigrationV2Completed } answers { completed }
        every { settings.v15MigrationV2Completed = any() } answers { completed = firstArg() }
        val migrator = migrator(root, settings)

        assertEquals(1, migrator.migrateIfNeeded())
        val chat = db.chatDao().getForPerson(pid.value)
        assertEquals(
            listOf("Earlier", "Head A", "Head B", "Middle A", "Middle B", "Middle C", "Middle C", "Middle D", "Later"),
            chat.map { it.text }
        )
        assertEquals(
            listOf("head", "head", "middle", "middle", "middle", "middle", "middle"),
            chat.subList(1, 8).map { it.roundId }
        )
        assertEquals(originals, chat.filter { row -> originals.any { it.id == row.id } })
        assertEquals(chat, db.chatDao().getInArchiveOrder(pid.value))
        assertEquals(chat, db.chatDao().observeForPerson(pid.value).first())

        completed = false
        assertEquals(0, migrator.migrateIfNeeded())
        assertTrue(completed)
        assertEquals(chat, db.chatDao().getForPerson(pid.value))

        val backup = knowledgeRepo.exportPreparedArchive(listOf(pid))
        assertEquals(CommitResult.Success, knowledgeRepo.importPreparedArchive(backup))
        val restoredId = db.personDao().getAll().single { it.id != pid.value }.id
        val restored = db.chatDao().getForPerson(restoredId)
        assertEquals(chat.map { it.text to it.epochMillis }, restored.map { it.text to it.epochMillis })
        assertEquals(chat.map { it.roundId }, restored.map { it.roundId })
    }

    @Test
    fun `self profile starts from active knowledge and discards template text and built in option duplicates`() = runBlocking {
        val root = tmp.newFolder("legacy_active_profile")
        legacyPerson(root, "alphabetically_first")
        val active = legacyPerson(root, "z_active")
        File(active, "kb.json").writeText("""{"name":"z_active","active":true}""")
        File(active, "understand/me.md").writeText(
            """
            <!-- 模板说明
            称呼：注释中的名字
            更新规则：自动重写
            -->
            **更新规则**
            下面是更新规则正文
            ## 基本信息
            - 称呼/年龄/职业/城市：活跃库称呼 / （待填写） / 工程师 / 无锡
            - 兴趣库：阅读、旅行、观鸟、待补充
            - 家庭背景：与祖辈生活
            - 雷区：个人空间、过度催促
            - 核心特质：慢热
            - MBTI：……
            自己填写的介绍<!-- 行内模板 -->
            **更新频率**: per 5 topics
            """.trimIndent()
        )
        val settings = mockk<SettingsStorePort>(relaxed = true)
        every { settings.selectedPersonId } returns null
        val personContext = SettingsPersonContextRepository(settings)
        assertEquals(2, migrator(root, settings, personContext).migrateIfNeeded())
        assertEquals(PersonId("legacy_z_active"), personContext.selectedPerson.value)
        val profile = genUsageRepo.getProfile()
        assertEquals("活跃库称呼", profile.name)
        assertEquals("", profile.ageText)
        assertEquals("无锡", profile.city)
        assertEquals("自己填写的介绍", profile.intro)
        assertNull(profile.mbti)
        assertEquals(listOf("阅读"), profile.choices["interests"]?.get("culture"))
        assertEquals(listOf("旅行", "观鸟"), profile.choices["interests"]?.get("life"))
        assertEquals(mapOf("interests:life" to listOf("观鸟"), "values:bounds" to listOf("过度催促")), profile.customOptions)
    }

    @Test
    fun `v2 cleans stored legacy intro and repairs inverted ratios without an old knowledge directory`() = runBlocking {
        val existing = UserProfile(
            name = "新版名字",
            intro = "写下来的第一行\n<!-- 旧注释\n更新规则：不应显示\n-->\n**更新规则**：旧规则正文\n\n**更新频率**：原有说明\n写下来的第二行",
            choices = mapOf("interests" to mapOf("culture" to listOf("摄影")))
        )
        assertEquals(CommitResult.Success, genUsageRepo.saveProfile(existing))
        val personId = PersonId("existing")
        assertEquals(CommitResult.Success, knowledgeRepo.savePerson(PersonDraft(id = personId, name = "现有人物")))
        val captured = (1..4).map { index ->
            CapturedMessage("m_$index", if (index == 1) MessageRole.OTHER else MessageRole.SELF, "测试 $index")
        }
        assertEquals(CommitResult.Success, knowledgeRepo.commitRoundAndArchive(
            RoundContext(RoundId("existing_round"), personId), captured, emptyList()
        ))
        val person = requireNotNull(db.personDao().getById(personId.value))
        db.personDao().upsert(person.copy(ratio = 25))
        val settings = mockk<SettingsStorePort>(relaxed = true)
        every { settings.v15MigrationCompleted } returns true
        assertEquals(0, migrator(File(tmp.root, "absent_legacy"), settings).migrateIfNeeded())
        assertEquals(existing.copy(intro = "写下来的第一行\n\n\n写下来的第二行"), genUsageRepo.getProfile())
        assertEquals(person, db.personDao().getById(personId.value))
    }

    @Test
    fun `stored intro keeps prose after metadata and removes only template placeholders`() = runBlocking {
        val existing = UserProfile(
            name = "新版名字",
            intro = """
                **更新频率**
                我喜欢徒步
                - 职业：待填写
                **更新规则**
                也喜欢摄影
                - 安抚方式：待了解（文字或语音）
                - 职业：设计师
                徒步计划：待定
            """.trimIndent()
        )
        assertEquals(CommitResult.Success, genUsageRepo.saveProfile(existing))
        val settings = mockk<SettingsStorePort>(relaxed = true)
        every { settings.v15MigrationCompleted } returns true
        assertEquals(0, migrator(File(tmp.root, "absent_legacy"), settings).migrateIfNeeded())
        assertEquals(
            existing.copy(intro = "我喜欢徒步\n也喜欢摄影\n- 职业：设计师\n徒步计划：待定"),
            genUsageRepo.getProfile()
        )
    }

    private fun migrator(
        root: File,
        settings: SettingsStorePort,
        personContext: SettingsPersonContextRepository = SettingsPersonContextRepository(settings)
    ) = LegacyV142Migrator(
        root,
        db,
        settings,
        fixedClock,
        personContext,
        ProfileCategory.entries.associateWith { category ->
            ProfileCatalog.groups(category).associate { it.id to it.options }
        }
    )

    @Test
    fun roomV1UpgradePreservesPersonAudioAndStartsSupplementExtraction() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "lovebrain_room_v1_fixture.db"
        val schemaFile = sequenceOf(File("schemas"), File("app/schemas"))
            .map { File(it, "com.lovebrain.app.data.db.LoveBrainDatabase/1.json") }
            .first { it.isFile }
        val schema = Json.parseToJsonElement(schemaFile.readText()).jsonObject.getValue("database").jsonObject
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            schema.getValue("entities").jsonArray.forEach { raw ->
                val entity = raw.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                old.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity.getValue("indices").jsonArray.forEach { index ->
                    old.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.execSQL(
                """INSERT INTO persons (id,name,bio,tagsJson,phase,paletteIndex,avatarIndex,pinned,ageText,city,job,
                   trait,lifeJson,memoriesJson,trendJson,manuallyEditedFieldsJson,archivedRoundCount,updatedAtMillis)
                   VALUES ('v1_person','测试人物','','[]','待了解',0,0,0,'','','','','[]','[]','[]','[]',0,1)"""
            )
            old.execSQL(
                """INSERT INTO supplements (id,personId,date,kind,text,audioPath,audioMime,createdAtMillis)
                   VALUES ('sup_v1','v1_person','2026-10-10','voice','测试随记','lb_audio_fixture.m4a','audio/mp4',1)"""
            )
            old.version = 1
        }
        val migrated = Room.databaseBuilder(context, LoveBrainDatabase::class.java, name)
            .addMigrations(LoveBrainDatabase.MIGRATION_1_2).build()
        try {
            val repo = RoomKnowledgeRepository(migrated, fixedClock)
            val id = PersonId("v1_person")
            assertEquals("lb_audio_fixture.m4a", migrated.supplementDao().getById("sup_v1")?.audioPath)
            assertEquals(SupplementKind.OTHER, repo.getDetail(id)?.supplements?.single()?.kind)
            val queued = repo.getUnprocessedEventsForFacts(id)
            assertEquals("sup_v1", queued.supplements.single().id)
            assertTrue(queued.events.single().endsWith("测试随记"))
            assertNull(queued.latestRoundId)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    private fun legacyPerson(root: File, id: String): File {
        val person = File(root, id).also { check(it.mkdir()) }
        val understand = File(person, "understand").also { check(it.mkdir()) }
        File(person, "kb.json").writeText("""{"name":"$id","displayName":"备选称呼","stage":"修复期"}""")
        File(understand, "her.md").writeText(
            """
            ## 基本信息
            - 称呼/年龄/职业/城市：阿澈 / 26岁 / 编辑 / 杭州
            - 家庭背景：与祖辈长大
            - 兴趣库：插画
            - 雷区：说教
            ## 性格画像
            - 核心特质：独立
            - 她吃哪套：温柔陪伴
            """.trimIndent()
        )
        File(understand, "me.md").writeText(
            """
            ## 基本信息
            - 称呼/年龄/职业/城市：阿岚/27/教师/苏州
            - 兴趣库：阅读、摄影
            """.trimIndent()
        )
        File(understand, "warmth.md").writeText(
            """
            ## 当前状态
            - 阶段标签：危机期
            - 趋势：回退
            - 下一步动作建议：尊重空间
            ## 状态向量
            - 亲密度：51/100
            - 信任度：58/100
            - 承诺度：67/100
            - 激情：47/100
            - 安全感：69/100
            - 向量解读：需要增加耐心
            ## 关键事件
            1. 2026-10-01 一起参观展览 / 升温
            """.trimIndent()
        )
        File(person, "moment").also { check(it.mkdir()) }
        File(person, "moment/recent.md").writeText(
            """
            - [2026-10-10 10:30]
            她：示例开头
            我（最终回复：方案A-温柔）：示例回复
            """.trimIndent()
        )
        return person
    }

    // ═══════════ 长程记忆闭环：04_bg_facts → Room → Prompt ═══════════

    private fun realComposer(): PromptComposer = PromptComposer(PromptSourcePort { path ->
        val stream = javaClass.classLoader?.getResourceAsStream(path)
            ?: throw PromptAssetMissingException(path)
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    })

    private fun bgUsage(id: String, personId: PersonId) = UsageEntry(
        id = id, personId = personId, providerId = null, modelName = "m",
        kind = UsageKind.MEMORY, source = UsageSource.MODEL_RESPONSE,
        epochMillis = fixedClock.epochMs(), amountMicros = null, currency = null, firstTokenMillis = null
    )

    /** 取 <profile> 里以「- 」开头的记忆行；同时校验记忆段标题在，免得空集合被误读成「全被过滤」。 */
    private fun memoryLinesOf(profile: String): List<String> {
        assertTrue("记忆段标题必须在：$profile", profile.contains("共同记忆（日期 | 状态 | 标题 | 内容）："))
        return profile.lines().filter { it.startsWith("- ") && " | " in it }
    }

    @Test
    fun `memories written by bg_facts reach the partner profile with status and cancelled ones drop out`() = runBlocking {
        val pid = PersonId("p_mem")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿", city = "杭州"), markManual = true)

        // 04_bg_facts 第一轮：新增一条计划中的约定
        knowledgeRepo.applyBgFactsResult(
            personId = pid,
            output = BgFactsPromptOutput(
                memories = listOf(BgMemoryOp(op = "add", date = "2026-12-12", title = "周六看展", content = "她说想去新美术馆", status = "planned"))
            ),
            input = FactsInput(1, "r_1", emptyList(), emptyList()),
            usage = bgUsage("u_m1", pid)
        )
        val planned = memoryLinesOf(realComposer().formatPartnerProfile(knowledgeRepo.getDetail(pid)!!))
        assertEquals(listOf("- 2026-12-12 | 计划中 | 周六看展 | 她说想去新美术馆"), planned)

        // 第二轮：约定兑现，另加一条已取消的约定
        knowledgeRepo.applyBgFactsResult(
            personId = pid,
            output = BgFactsPromptOutput(
                memories = listOf(
                    BgMemoryOp(op = "update", targetId = "M1", status = "occurred", content = "看完了整场展"),
                    BgMemoryOp(op = "add", date = "2026-12-13", title = "周日温泉", content = "临时有事没去成", status = "cancelled")
                )
            ),
            input = FactsInput(1, "r_2", emptyList(), emptyList()),
            usage = bgUsage("u_m2", pid)
        )
        val stored = knowledgeRepo.getDetail(pid)!!.memories
        assertEquals("取消状态必须随记录落库，不能退化成 null", 2, stored.size)
        assertEquals("cancelled", stored[1].status?.wireValue)

        val profile = realComposer().formatPartnerProfile(knowledgeRepo.getDetail(pid)!!)
        assertEquals(
            listOf("- 2026-12-12 | 已发生 | 周六看展 | 看完了整场展"),
            memoryLinesOf(profile)
        )
        assertFalse("已取消的约定不得以任何形态进入前台 <profile>", profile.contains("周日温泉") || profile.contains("温泉"))

        // 对照：把同一条记忆改成「已发生」后它必须回到 profile，证明上面「没出现」是因为状态而不是别的原因
        knowledgeRepo.replaceMemories(pid, stored.map { if (it.id == "M2") it.copy(status = MemoryStatus.OCCURRED) else it })
        val revived = memoryLinesOf(realComposer().formatPartnerProfile(knowledgeRepo.getDetail(pid)!!))
        assertTrue("对照组：非取消状态的同一条记忆必须可见", revived.any { "周日温泉" in it })
    }

    @Test
    fun `portable export drops cancelled memories so an import never revives them as occurred`() = runBlocking {
        val pid = PersonId("p_portable")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿", city = "杭州"), markManual = true)
        knowledgeRepo.replaceMemories(
            pid,
            listOf(
                MemoryItem("M1", "2026-12-01", "一起爬山", "爬到了山顶"),
                MemoryItem("M2", "2026-12-02", "周末旅行", "没去成", MemoryStatus.CANCELLED),
                MemoryItem("M3", "2026-12-03", "看电影", "她选的悬疑片", MemoryStatus.PLANNED)
            )
        )

        val envelope = knowledgeRepo.exportPortable(listOf(pid))
        // 导出格式不变：仍是 knowledge-v1 的无状态三元组
        assertEquals("persona-album-preview", envelope.format)
        assertEquals(1, envelope.version)
        assertEquals(
            listOf(
                listOf("2026-12-01", "一起爬山", "爬到了山顶"),
                listOf("2026-12-03", "看电影", "她选的悬疑片")
            ),
            envelope.records.single().memories
        )

        // 换一个全新的库模拟「导入到另一台设备」
        val otherDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            LoveBrainDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val imported = RoomKnowledgeRepository(otherDb, fixedClock)
            assertEquals(CommitResult.Success, imported.importPortable(envelope))
            val importedMemories = imported.getDetail(pid)!!.memories
            assertEquals(listOf("一起爬山", "看电影"), importedMemories.map { it.title })
            val profile = realComposer().formatPartnerProfile(imported.getDetail(pid)!!)
            assertFalse("已取消的约定不得以「已发生」复活", profile.contains("周末旅行") || profile.contains("没去成"))
            // 三元组不带状态，导回的记忆一律按「已发生」读——未取消的记忆原样可见
            assertEquals(
                listOf("- 2026-12-01 | 已发生 | 一起爬山 | 爬到了山顶", "- 2026-12-03 | 已发生 | 看电影 | 她选的悬疑片"),
                memoryLinesOf(profile)
            )
        } finally {
            otherDb.close()
        }
    }

    /** 把 [count] 轮真实对话归档，推进 archivedRoundCount；不选候选，只落对方消息。 */
    private suspend fun archiveRounds(pid: PersonId, count: Int) {
        repeat(count) { index ->
            assertEquals(
                CommitResult.Success,
                knowledgeRepo.commitRoundAndArchive(
                    round = RoundContext(RoundId("r_$index"), pid),
                    capturedMessages = listOf(CapturedMessage("m_$index", MessageRole.OTHER, "第 ${index + 1} 轮对话")),
                    selectedCandidateIds = emptyList()
                )
            )
        }
    }

    @Test
    fun `bg_profile is fed the same active memories as the foreground profile - newest ones, with status, no cancelled`() = runBlocking {
        val pid = PersonId("p_bgprofile")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿", city = "杭州"), markManual = true)
        // 25 条有效 + 2 条已取消：超过 05_bg_profile 的 20 条上限，才能分清「最新 20」与「最早 20」
        val active = (1..25).map { n -> MemoryItem("M$n", "2026-11-%02d".format(n), "约定$n", "内容$n") }
        val cancelled = listOf(
            MemoryItem("M26", "2026-12-01", "已取消的旅行", "没去成", MemoryStatus.CANCELLED),
            MemoryItem("M27", "2026-12-02", "已取消的晚餐", "临时有事", MemoryStatus.CANCELLED)
        )
        knowledgeRepo.replaceMemories(pid, active + cancelled)
        // 05_bg_profile 每 20 轮归档触发一次；这一步同时让 04_bg_facts 触发（每 10 轮）
        archiveRounds(pid, PromptComposer.BG_PROFILE_INTERVAL_ROUNDS)
        assertEquals(20, knowledgeRepo.getDetail(pid)!!.archivedRoundCount)

        val sentPrompts = mutableListOf<String>()
        val gateway = mockk<AiGateway>()
        every { gateway.snapshotProviderConfig() } returns ProviderRequestConfig(
            ticketId = "prov_1", apiKey = "test-key-not-real", baseUrl = "https://api.example.test/v1", model = "m"
        )
        coEvery { gateway.generateRawWithMetadata(any(), any(), any(), any()) } answers {
            assertFalse("后台抽取默认走直出", arg<Boolean>(3))
            val user = secondArg<String>()
            sentPrompts += user
            // 04_bg_facts 回空操作：不让它的写回改掉本用例摆好的记忆；05_bg_profile 回一份带阶段的真实输出，证明它真的跑完并落库
            if ("<partner_facts>" in user) {
                RawGenerationResult(content = """{"phase":"暧昧期"}""", finishReason = "stop")
            } else {
                RawGenerationResult(content = "{}", finishReason = "stop")
            }
        }
        val coordinator = BackgroundKnowledgeCoordinator(
            gateway = gateway,
            promptComposer = realComposer(),
            knowledge = knowledgeRepo,
            // 两条链路都成功后协调器会刷新 03_guide；它不是本用例的对象，但必须是「成功」，否则等于吞掉一次真实失败
            refreshGuide = mockk<RefreshGuideUseCase>().also { guide -> coEvery { guide(pid) } returns CommitResult.Success },
            clock = fixedClock,
            usageRepository = genUsageRepo
        )
        coordinator.onRoundArchivedOrSupplementAdded(pid)

        // 第 20 轮两条链路都跑；按各自独有的 XML 块名取那一次的 prompt
        val factsPrompt = sentPrompts.single { "<new_events>" in it }
        val profilePrompt = sentPrompts.single { "<partner_facts>" in it }
        assertEquals("两条链路各调用模型一次", 2, sentPrompts.size)
        // 协调器入口不返回结果，「05 真的跑完」只能由写回库的副作用证明
        assertEquals(RelationPhase.AMBIGUOUS, knowledgeRepo.getDetail(pid)!!.summary.phase)

        val facts = profilePrompt.substringAfter("<partner_facts>").substringBefore("</partner_facts>")
        val sentMemories = facts.lines().filter { it.startsWith("- ") && " | " in it }
        assertEquals(
            "05_bg_profile 取最新的 ${PromptComposer.BG_PROFILE_MEMORY_LIMIT} 条，保持旧→新",
            (6..25).map { "- 2026-11-%02d | 已发生 | 约定$it | 内容$it".format(it) },
            sentMemories
        )
        assertFalse("已取消的约定不得喂给 05_bg_profile", facts.contains("已取消的") || facts.contains("没去成") || facts.contains("临时有事"))
        assertFalse("最早的 5 条不在最新 20 条之内", sentMemories.any { it.contains("约定1 |") || it.contains("约定5 |") })

        // 04_bg_facts 负责维护记忆，必须看到全量现状（含已取消的）才能正确发出 remove / update，这里不过滤
        val existingMemories = factsPrompt.substringAfter("<existing_memories>").substringBefore("</existing_memories>")
        assertEquals(27, existingMemories.lines().count { it.startsWith("[M") })
        assertTrue("[M26] 2026-12-01 | cancelled | 已取消的旅行 | 没去成" in existingMemories)

        // 对照：前台 <profile> 与 05 同源，只是上限不同
        val foreground = memoryLinesOf(realComposer().formatPartnerProfile(knowledgeRepo.getDetail(pid)!!))
        assertEquals((14..25).map { "- 2026-11-%02d | 已发生 | 约定$it | 内容$it".format(it) }, foreground)
    }

    @Test
    fun `applyBgFactsResult rolls back usage_events atomically when supplement token changes`() = runBlocking {
        val pid = PersonId("p_atomic_facts")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        val supplement = SupplementItem(
            id = "sup_atomic",
            personId = pid,
            date = fixedClock.today(),
            kind = SupplementKind.OTHER,
            text = "初始补充",
            createdAtMillis = fixedClock.epochMs()
        )
        assertEquals(CommitResult.Success, knowledgeRepo.saveSupplement(supplement))
        val snapshot = knowledgeRepo.getUnprocessedEventsForFacts(pid)
        assertEquals(1, snapshot.supplements.size)

        // 修改补充内容使 factsPendingToken 变更，随后用旧快照提交提取结果必须失败且不得写 usage_events
        assertEquals(CommitResult.Success, knowledgeRepo.saveSupplement(supplement.copy(text = "编辑后的补充")))
        val outcome = knowledgeRepo.applyBgFactsResult(
            personId = pid,
            output = BgFactsPromptOutput(
                life = listOf(BgLifeOp(op = "add", category = "日常", content = "不应落库"))
            ),
            input = snapshot,
            usage = bgUsage("u_atomic_rollback", pid)
        )
        assertTrue(outcome is CommitResult.Failure)
        assertTrue(knowledgeRepo.getDetail(pid)!!.life.isEmpty())
        assertTrue(
            "事务回滚后 usage_events 不得残留被拒请求的记录",
            db.usageEventDao().observeAll().first().none { it.id == "u_atomic_rollback" }
        )
    }

    @Test
    fun `applyBgFactsResult allocates non-colliding L3 when L1 is removed from L1 and L2`() = runBlocking {
        val pid = PersonId("p_life_seq")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    life = listOf(
                        BgLifeOp(op = "add", category = "日常", content = "第一条"),
                        BgLifeOp(op = "add", category = "日常", content = "第二条")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_seq_initial", pid)
            )
        )

        // 先删除 L1 剩下 [L2]（size=1），再新增条目时序号必须取 max+1 得到 L3，不得与现有 L2 碰撞
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(life = listOf(BgLifeOp(op = "remove", targetId = "L1"))),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_seq_1", pid)
            )
        )
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(life = listOf(BgLifeOp(op = "add", category = "日常", content = "第三条"))),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_seq_2", pid)
            )
        )
        val afterTwoRounds = knowledgeRepo.getDetail(pid)!!.life
        assertEquals(listOf("L2", "L3"), afterTwoRounds.map { it.id })
        assertEquals(listOf("第二条", "第三条"), afterTwoRounds.map { it.content })

        // 同一次提交里同时 remove L2 再 add 新条也同样递增到 L4
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    life = listOf(
                        BgLifeOp(op = "remove", targetId = "L2"),
                        BgLifeOp(op = "add", category = "日常", content = "第四条")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_seq_3", pid)
            )
        )
        assertEquals(listOf("L3", "L4"), knowledgeRepo.getDetail(pid)!!.life.map { it.id })
    }

    @Test
    fun `getUnprocessedEventsForFacts recovers instead of throwing when factsCursorRoundId is missing`() = runBlocking {
        val pid = PersonId("p_missing_cursor")
        knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        archiveRounds(pid, 1)

        val current = db.personDao().getById(pid.value)!!
        db.personDao().upsert(current.copy(factsCursorRoundId = "missing_round_id"))

        val recovered = knowledgeRepo.getUnprocessedEventsForFacts(pid)
        assertEquals(1, recovered.pendingRoundCount)
        assertEquals("r_0", recovered.latestRoundId)
        assertTrue(recovered.events.any { "第 1 轮对话" in it })
    }

    // ═══════════ 阶段 3 数据层返工：旧快照 → 后台写 → 用户保存 的确定性交错 ═══════════

    @Test
    fun `stale editor snapshot keeps background city job and cover photo`() = runBlocking {
        val pid = PersonId("p_stale_editor")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(
                PersonDraft(id = pid, name = "林小鹿", photoPath = "lb_avatar_cover.png"),
                markManual = true
            )
        )
        val stale = PersonDraft(id = pid, name = "林小鹿", photoPath = "lb_avatar_cover.png")

        // 用户打开编辑器后，后台补全了城市与职业
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(identity = BgIdentityPatch(city = "上海", job = "设计师")),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_stale_identity", pid)
            )
        )
        val afterBg = knowledgeRepo.getDetail(pid)!!
        assertEquals("上海", afterBg.city)
        assertEquals("设计师", afterBg.job)

        // 用户只改了年龄；城市/职业/封面并未在旧快照里编辑过，必须保留后台最新值
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(stale.copy(ageText = "26"), markManual = true, original = stale)
        )
        val saved = knowledgeRepo.getDetail(pid)!!
        assertEquals("26", saved.ageText)
        assertEquals("保存旧快照不得清掉后台补充的城市", "上海", saved.city)
        assertEquals("保存旧快照不得清掉后台补充的职业", "设计师", saved.job)
        assertEquals("lb_avatar_cover.png", saved.summary.photoPath)
        assertTrue("age" in saved.manuallyEditedFields)
        assertFalse("未修改的 city 不应被标记人工保护", "city" in saved.manuallyEditedFields)
        assertFalse("未修改的 job 不应被标记人工保护", "job" in saved.manuallyEditedFields)
    }

    @Test
    fun `explicit catalog clear stays empty and manual after later background extraction`() = runBlocking {
        val pid = PersonId("p_catalog_clear")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"))
        )
        // 后台先填入 MBTI / 星座；此时并没有人工标记
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(identity = BgIdentityPatch(mbti = "INTJ", zodiac = "天秤")),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_catalog_fill", pid)
            )
        )
        assertEquals("INTJ", knowledgeRepo.getDetail(pid)!!.summary.mbti)
        assertEquals("天秤", knowledgeRepo.getDetail(pid)!!.summary.zodiac)
        assertFalse("mbti" in knowledgeRepo.getDetail(pid)!!.manuallyEditedFields)

        assertEquals(
            CommitResult.Success,
            knowledgeRepo.updatePersonCatalog(pid, PersonCatalogField.MBTI, null)
        )
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.updatePersonCatalog(pid, PersonCatalogField.ZODIAC, "  ")
        )

        // 后台随后提取出新的 MBTI / 星座，不得回填用户显式清空的字段
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(identity = BgIdentityPatch(mbti = "ENFP", zodiac = "天蝎")),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_catalog_refill", pid)
            )
        )
        val cleared = knowledgeRepo.getDetail(pid)!!
        assertNull(cleared.summary.mbti)
        assertNull(cleared.summary.zodiac)
        assertTrue("清空 MBTI 也必须留下人工标记", "mbti" in cleared.manuallyEditedFields)
        assertTrue("清空星座也必须留下人工标记", "zodiac" in cleared.manuallyEditedFields)

        // 单字段写入只影响该字段
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.updatePersonCatalog(pid, PersonCatalogField.MBTI, "ENFP")
        )
        val patched = knowledgeRepo.getDetail(pid)!!
        assertEquals("ENFP", patched.summary.mbti)
        assertNull("只改 MBTI 不得连带清掉星座", patched.summary.zodiac)
    }

    @Test
    fun `editing life items merges around background additions and remaps id collisions`() = runBlocking {
        val pid = PersonId("p_life_merge")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        )
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(life = listOf(BgLifeOp(op = "add", category = "日常", content = "原始"))),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_life_seed", pid)
            )
        )
        val original = knowledgeRepo.getDetail(pid)!!.life
        assertEquals(listOf("L1"), original.map { it.id })

        // 编辑器打开期间：后台更新 L1 的 content，并新增 L2
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    life = listOf(
                        BgLifeOp(op = "update", targetId = "L1", content = "后台改内容"),
                        BgLifeOp(op = "add", category = "日常", content = "后台新增")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_life_bg", pid)
            )
        )
        assertEquals(listOf("L1", "L2"), knowledgeRepo.getDetail(pid)!!.life.map { it.id })

        // 用户只改 L1 的 category；新增条目的 ID 与后台 L2 撞车
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.editLifeItems(
                pid,
                original,
                listOf(original.single().copy(category = "兴趣"), LifeItem("L2", "兴趣", "用户新增"))
            )
        )

        val merged = knowledgeRepo.getDetail(pid)!!.life
        assertEquals(3, merged.size)
        val l1 = merged.single { it.id == "L1" }
        assertEquals("用户改过的 category 采用用户值", "兴趣", l1.category)
        assertEquals("未改的 content 采用后台最新值", "后台改内容", l1.content)
        val backgroundAdded = merged.single { it.content == "后台新增" }
        assertEquals("后台新增条目原样保留", "L2", backgroundAdded.id)
        val userAdded = merged.single { it.content == "用户新增" }
        assertFalse("用户新增行不得覆盖后台新增行", userAdded.id == "L2")
        assertEquals(3, merged.map { it.id }.distinct().size)
        assertTrue("life" in knowledgeRepo.getDetail(pid)!!.manuallyEditedFields)
    }

    @Test
    fun `editing memories merges fields keeps background additions and remaps collisions`() = runBlocking {
        val pid = PersonId("p_mem_merge")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        )
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    memories = listOf(
                        BgMemoryOp(op = "add", date = "2026-12-01", title = "看展", content = "原内容", status = "planned")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_mem_seed", pid)
            )
        )
        val original = knowledgeRepo.getDetail(pid)!!.memories
        assertEquals(listOf("M1"), original.map { it.id })

        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    memories = listOf(
                        BgMemoryOp(op = "update", targetId = "M1", content = "后台补全"),
                        BgMemoryOp(op = "add", date = "2026-12-02", title = "后台新增", content = "后台内容", status = "occurred")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_mem_bg", pid)
            )
        )
        assertEquals(listOf("M1", "M2"), knowledgeRepo.getDetail(pid)!!.memories.map { it.id })

        // 用户只改 M1 的 status；新增条目 ID 与后台 M2 撞车
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.editMemories(
                pid,
                original,
                listOf(
                    original.single().copy(status = MemoryStatus.OCCURRED),
                    MemoryItem("M2", "2026-12-03", "用户新增", "用户内容")
                )
            )
        )

        val merged = knowledgeRepo.getDetail(pid)!!.memories
        assertEquals(3, merged.size)
        val m1 = merged.single { it.id == "M1" }
        assertEquals("用户改过的 status 采用用户值", MemoryStatus.OCCURRED, m1.status)
        assertEquals("未改的 content 采用后台最新值", "后台补全", m1.content)
        assertEquals("看展", m1.title)
        assertEquals("2026-12-01", m1.fullDate)
        assertEquals("M2", merged.single { it.content == "后台内容" }.id)
        assertFalse("用户新增行不得覆盖后台新增行", merged.single { it.content == "用户内容" }.id == "M2")
        assertEquals(3, merged.map { it.id }.distinct().size)
        assertTrue("memories" in knowledgeRepo.getDetail(pid)!!.manuallyEditedFields)
    }

    @Test
    fun `editing life items restores user edited rows after background deletion and drops untouched ones`() = runBlocking {
        val pid = PersonId("p_life_bg_delete")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        )
        // 铺两行 original，模拟编辑器打开时的快照
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    life = listOf(
                        BgLifeOp(op = "add", category = "日常", content = "第一行"),
                        BgLifeOp(op = "add", category = "日常", content = "第二行")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_life_del_seed", pid)
            )
        )
        val original = knowledgeRepo.getDetail(pid)!!.life
        assertEquals(listOf("L1", "L2"), original.map { it.id })

        // 后台删除两行，用户编辑器对此一无所知
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    life = listOf(
                        BgLifeOp(op = "remove", targetId = "L1"),
                        BgLifeOp(op = "remove", targetId = "L2")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_life_del_apply", pid)
            )
        )
        assertTrue(knowledgeRepo.getDetail(pid)!!.life.isEmpty())

        // 用户只改第一行，第二行保持原样后保存
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.editLifeItems(
                pid,
                original,
                listOf(original[0].copy(content = "用户改过的第一行"), original[1])
            )
        )

        // 后台删除：改过的第一行必须恢复，未改的第二行保持删除
        val merged = knowledgeRepo.getDetail(pid)!!.life
        assertEquals(listOf("L1"), merged.map { it.id })
        assertEquals("用户改过的第一行", merged.single().content)
        assertTrue("life" in knowledgeRepo.getDetail(pid)!!.manuallyEditedFields)
    }

    @Test
    fun `editing memories restores only user edited rows after background deletion`() = runBlocking {
        val pid = PersonId("p_mem_bg_delete")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        )
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    memories = listOf(
                        BgMemoryOp(op = "add", date = "2026-12-01", title = "第一件", content = "第一件内容", status = "planned"),
                        BgMemoryOp(op = "add", date = "2026-12-02", title = "第二件", content = "第二件内容", status = "planned")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_mem_del_seed", pid)
            )
        )
        val original = knowledgeRepo.getDetail(pid)!!.memories
        assertEquals(listOf("M1", "M2"), original.map { it.id })

        // 后台删除两行，用户编辑器对此一无所知
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.applyBgFactsResult(
                personId = pid,
                output = BgFactsPromptOutput(
                    memories = listOf(
                        BgMemoryOp(op = "remove", targetId = "M1"),
                        BgMemoryOp(op = "remove", targetId = "M2")
                    )
                ),
                input = FactsInput(0, null, emptyList(), emptyList()),
                usage = bgUsage("u_mem_del_apply", pid)
            )
        )
        assertTrue(knowledgeRepo.getDetail(pid)!!.memories.isEmpty())

        // 用户只改第一行的标题，第二行保持原样后保存
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.editMemories(
                pid,
                original,
                listOf(original[0].copy(title = "用户改过的标题"), original[1])
            )
        )

        // 后台删除：改过的第一行必须恢复，未改的第二行保持删除
        val merged = knowledgeRepo.getDetail(pid)!!.memories
        assertEquals(listOf("M1"), merged.map { it.id })
        assertEquals("用户改过的标题", merged.single().title)
        assertEquals("第一件内容", merged.single().content)
        assertTrue("memories" in knowledgeRepo.getDetail(pid)!!.manuallyEditedFields)
    }

    @Test
    fun `editLifeItems rejects merged overflow instead of truncating`() = runBlocking {
        val pid = PersonId("p_life_overflow")
        assertEquals(
            CommitResult.Success,
            knowledgeRepo.savePerson(PersonDraft(id = pid, name = "林小鹿"), markManual = true)
        )
        val background = (1..200).map { LifeItem("L$it", "日常", "后台$it") }
        assertEquals(CommitResult.Success, knowledgeRepo.replaceLifeItems(pid, background))
        val user = (1..200).map { LifeItem("U$it", "兴趣", "用户$it") }

        val outcome = knowledgeRepo.editLifeItems(pid, emptyList(), user)
        assertTrue("合并后超过 200 条必须失败而不得截断", outcome is CommitResult.Failure)
        assertEquals(200, knowledgeRepo.getDetail(pid)!!.life.size)
    }
}
