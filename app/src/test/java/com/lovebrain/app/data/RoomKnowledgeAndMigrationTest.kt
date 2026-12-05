package com.lovebrain.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgIdentityPatch
import com.lovebrain.app.model.BgLifeOp
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.BgScoresOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/**
 * 覆盖 v1.5 核心数据与拍板决议：
 * - 决策 1A：删人物级联删资料/聊天/候选，匿名化保留 UsageEvent 账本；
 * - 决策 2A：commitRoundAndArchive 双轨落库（归档候选 + 写入真实对话流水 + 递增 archivedRoundCount）；
 * - 04_bg_facts 人工编辑字段保护；
 * - 05_bg_profile 五维全非 null 才更新；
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
    fun `bg_facts respects manually edited fields and bg_profile requires all 5 non-null scores`() = runBlocking {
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
            newFactsCursorRoundId = "r_10",
            usage = dummyUsage
        )
        val afterFacts = knowledgeRepo.getDetail(pid)!!
        assertEquals("人工填过的城市不得被 AI 覆盖", "杭州", afterFacts.city)
        assertEquals("未人工填写的空字段允许 AI 补漏", "设计师", afterFacts.job)
        assertEquals(1, afterFacts.life.size)

        // 部分 null 分数不得写入雷达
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
        assertNull("任一维度为 null 时雷达应保持 null", partial.summary.scores)

        // 5 维全非 null 时正常写入
        knowledgeRepo.applyBgProfileResult(
            personId = pid,
            output = BgProfilePromptOutput(
                scores = BgScoresOutput(intimacy = 70, emotion = 75, trust = 60, safety = 55, initiative = 65)
            ),
            newProfileCursorRoundId = "r_40",
            usage = dummyUsage.copy(id = "u_bg3")
        )
        val full = knowledgeRepo.getDetail(pid)!!
        assertEquals(75, full.summary.scores?.emotion)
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
        File(kbDir, "moment").mkdirs()
        File(kbDir, "moment/recent.md").writeText("HER: 今天好累\nME: 辛苦了早点休息")

        val settings = mockk<SettingsStorePort>(relaxed = true)
        val migrator = LegacyV142Migrator(kbRoot, db, settings, fixedClock)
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
}
