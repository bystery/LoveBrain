package com.lovebrain.app.domain.usecase

import android.util.Log
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.ProfileInput
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.ShareGenerationOutcome
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UserProfile
import io.mockk.coEvery
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 01_reply 一份合法的 15 分支输出，供"流在预算内结束"的对照用例使用 */
private val REPLY_JSON = """
    {
      "recommended": "终于解放了 先吃口热乎的",
      "tones": {"bad_boy": "这么拼", "playful": "渡劫成功", "warm": "肯定饿坏了", "calm": "辛苦了"},
      "social_moves": {"courtesy": "赶紧回家歇着", "share_self": "我前两天也加到这个点"},
      "escalation": {"flirt": "周末让我请你", "invite": "周末吃寿喜烧？", "boundary": "饭得按时吃", "pull_back": "先洗个澡晚点聊"},
      "directions": {"follow": "点外卖还是自己做", "expand": "是那个上线项目吗", "express": "真佩服你能扛到现在", "pivot": "对了那部悬疑剧更新了"}
    }
""".trimIndent()

/**
 * 流式主回复的整轮总超时。
 *
 * OkHttp 的读超时只管"两个 token 之间最多等多久"，管不住慢滴水：上游每隔几十秒吐一个字符，
 * 读超时永远不触发，前台槽位会被一条永不结束的流占住。这一族钉的是用例层的整轮封顶——
 * 按工单档位（[ProviderRequestConfig.generateTimeoutMs]）到点即判超时，并且与外部取消分得开。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GenerateReplyTimeoutTest {

    private val gateway: AiGateway = mockk()
    private val commits: GenerationCommitRepository = mockk()
    private val usage: UsageRepository = mockk()
    private val composer = PromptComposer(PromptSourcePort { "prompt" })

    private val config = ProviderRequestConfig(
        ticketId = "t", apiKey = "k", baseUrl = "https://x.example.com/v1/chat/completions",
        model = "m", generateTimeoutMs = 60_000L
    )
    private val useCase = GenerateReplyUseCase(gateway, composer, commits, FixedClock(), usage)

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>(), any()) } returns 0
        every { gateway.configForTicket(any()) } returns config
    }

    @Before
    fun stubCommits() {
        coEvery { commits.completeReply(any(), any()) } returns CommitResult.Success
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private fun request() = GenerationRequest(
        id = GenerationId("gen_1"),
        round = RoundContext(RoundId("r1"), PersonId("p1")),
        selectedModel = SelectedModel(
            providerId = ProviderId("prov_1"), modelId = ModelId("m1"), modelName = "m",
            credentialRef = CredentialRef("secure:prov_1"),
            endpoint = config.baseUrl
        ),
        kind = UsageKind.REPLY,
        messages = listOf(CapturedMessage("m1", MessageRole.OTHER, "在吗"))
    )

    /** 一条永不完的慢滴水流：每 [intervalMs] 吐一个字符，断流间隔远小于任何读超时。 */
    private fun slowDrip(intervalMs: Long): Flow<StreamEvent> = flow {
        while (true) {
            emit(StreamEvent.Chunk("…"))
            delay(intervalMs)
        }
    }

    @Test
    fun `partial candidate callback streams decoded text incrementally before the card closes`() = runTest {
        val response = REPLY_JSON
        val partials = mutableListOf<Pair<String, String>>()
        val emitted = mutableListOf<ReplyCandidate>()
        every { gateway.generateStream(any(), any(), any(), any()) } returns flow {
            // 逐字符投喂，模拟最细粒度的 SSE 分帧
            response.forEach { emit(StreamEvent.Chunk(it.toString())) }
            emit(StreamEvent.Complete(response))
        }

        val outcome = useCase(request(), { key, partial -> partials.add(key to partial) }) { emitted.add(it) }

        assertTrue(outcome is GenerationOutcome.Completed)
        // partial 只对追踪 key 发生、逐条变长、末条与完整候选一致
        assertTrue(partials.all { it.first in PromptComposer.REPLY_TONE_LABELS.keys })
        for ((index, entry) in partials.withIndex()) {
            val prev = partials.take(index).lastOrNull { it.first == entry.first }?.second.orEmpty()
            assertTrue("partial 必须单调递增：#$index $entry prev=$prev", entry.second.startsWith(prev))
        }
        assertEquals("终于解放了 先吃口热乎的", partials.last { it.first == "recommended" }.second)
        // 完整候选恰好 15 张，与终态拍平一致
        assertEquals(15, emitted.size)
        // firstTokenMillis 只认真实首个 content chunk（Chunk 事件在真实链路只在非空 content 时发射）
        val firstToken = (outcome as GenerationOutcome.Completed).result.usage.firstTokenMillis
        assertTrue("firstTokenMillis 必须为非负值", firstToken!! >= 0L)
    }

    @Test
    fun `a slow drip stream is cut off by the whole round timeout`() = runTest {
        every { gateway.generateStream(any(), any(), any(), any()) } returns slowDrip(30_000L)

        val outcome = useCase(request())

        // 虚拟时钟上滴到 60_000ms 仍未结束：读超时从不触发，只有整轮封顶能让它停下
        assertEquals(ReplyFailureKind.Timeout, (outcome as GenerationOutcome.Failure).kind)
        assertEquals(ReplyFailureKind.Timeout.userMessage, outcome.message)
        coVerify(exactly = 0) { commits.completeReply(any(), any()) }
    }

    @Test
    fun `a stream that finishes inside the budget is not mistaken for a timeout`() = runTest {
        every { gateway.generateStream(any(), any(), any(), any()) } returns flow {
            emit(StreamEvent.Chunk("…"))
            delay(10_000L)
            emit(StreamEvent.Complete(REPLY_JSON))
        }

        val outcome = useCase(request())

        assertTrue("预算内结束的流必须正常完成，实到 $outcome", outcome is GenerationOutcome.Completed)
        assertEquals(15, (outcome as GenerationOutcome.Completed).result.candidates.size)
        verify(exactly = 1) { gateway.generateStream(any(), any(), false, config) }
    }

    @Test
    fun `reply publishes closed candidates before completion and commits the same deduplicated order`() = runTest {
        val response = REPLY_JSON
            .replace("终于解放了 先吃口热乎的", "Ａ！ 去吧")
            .replace("这么拼", "a去吧")
            .replace("\"tones\":", "\"unknown\":[{\"recommended\":\"忽略\"}],\"tones\":")
        val next = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<Unit>()
        val emitted = mutableListOf<ReplyCandidate>()
        val split = response.indexOf("\"tones\"")
        every { gateway.generateStream(any(), any(), any(), any()) } returns flow {
            response.take(split).forEach { emit(StreamEvent.Chunk(it.toString())) }
            next.await()
            response.substring(split).forEach { emit(StreamEvent.Chunk(it.toString())) }
            complete.await()
            emit(StreamEvent.Complete(response))
        }

        val outcome = async { useCase(request()) { emitted.add(it) } }
        runCurrent()
        assertEquals(listOf("recommended"), emitted.map { it.key })
        coVerify(exactly = 0) { commits.completeReply(any(), any()) }

        next.complete(Unit)
        runCurrent()
        assertEquals(14, emitted.size)
        assertEquals("directions.pivot", emitted.last().key)
        coVerify(exactly = 0) { commits.completeReply(any(), any()) }

        complete.complete(Unit)
        val result = (outcome.await() as GenerationOutcome.Completed).result
        assertEquals(emitted, result.candidates)
        coVerify(exactly = 1) { commits.completeReply(any(), result) }
    }

    @Test
    fun `reply with invalid shape still records consumed provider usage`() = runTest {
        val raw = """{"recommended":"部分回复"}"""
        val recorded = mutableListOf<UsageEntry>()
        coEvery { usage.record(capture(recorded)) } returns CommitResult.Success
        every { gateway.generateStream(any(), any(), any(), any()) } returns flow {
            emit(StreamEvent.Chunk(raw))
            emit(StreamEvent.Complete(raw, StreamUsage(promptTokens = 130, completionTokens = 12, costYuan = 0.003)))
        }

        val result = useCase(request())

        assertEquals(ReplyFailureKind.Parse, (result as GenerationOutcome.Failure).kind)
        assertEquals(3_000L, recorded.single().amountMicros)
        assertEquals(request().id.value, recorded.single().id)
        coVerify(exactly = 0) { commits.completeReply(any(), any()) }
    }

    @Test
    fun `external cancellation passes through and is never reported as a timeout`() = runTest {
        every { gateway.generateStream(any(), any(), any(), any()) } returns slowDrip(30_000L)
        var returned: GenerationOutcome? = null
        val job = launch {
            returned = useCase(request())
        }
        // 只推进到流滴出第一个字符：此时用例挂在 collect 上，远未到 60s 的整轮预算
        runCurrent()
        job.cancel()
        job.join()

        assertNull("外部取消后用例不得返回任何结果（取消必须穿透，不能被包装成超时）", returned)
        assertTrue(job.isCancelled)
    }

    @Test
    fun `GenerateShareUseCase returns ProviderMissing when unconfigured and disables thinking when configured`() = runTest {
        val shareRequest = ShareGenerationRequest(
            id = GenerationId("share_1"),
            personId = PersonId("p1"),
            selectedModel = request().selectedModel,
            material = "今天路过一家老书店"
        )
        val shareUseCase = GenerateShareUseCase(gateway, composer, commits, FixedClock(), usage)

        every { gateway.configForTicket(any()) } returns null
        val missingOutcome = shareUseCase(shareRequest)
        assertEquals(ReplyFailureKind.ProviderMissing, (missingOutcome as ShareGenerationOutcome.Failure).kind)
        coVerify(exactly = 0) { gateway.generateRawWithMetadata(any(), any(), any(), any()) }

        every { gateway.configForTicket(any()) } returns config
        coEvery { commits.completeShare(any(), any()) } returns CommitResult.Success
        val shareJson = buildString {
            append("""{"results":[""")
            repeat(8) { idx ->
                if (idx > 0) append(",")
                append("""{"text":"开场$idx","path":["A","B","C"]}""")
            }
            append("]}")
        }
        coEvery { gateway.generateRawWithMetadata(any(), any(), config, false) } returns
            RawGenerationResult(shareJson, "stop")

        val completed = shareUseCase(shareRequest)
        assertTrue(completed is ShareGenerationOutcome.Completed)
        coVerify(exactly = 1) { gateway.generateRawWithMetadata(any(), any(), config, false) }
    }

    @Test
    fun `guide and background tasks start without thinking parameters`() = runTest {
        val pid = PersonId("p1")
        val knowledge = mockk<KnowledgeRepository>()
        val profile = mockk<ProfileRepository>()
        val guideCache = mockk<GuideCacheRepository>()
        val usageRepo = mockk<UsageRepository>()

        every { gateway.snapshotProviderConfig() } returns config
        coEvery { knowledge.getDetail(pid) } returns PersonDetail(PersonSummary(pid, "小鹿", ""))
        coEvery { knowledge.getRecentHistoryLines(pid, any()) } returns emptyList()
        coEvery { profile.getProfile() } returns UserProfile()
        coEvery { guideCache.save(any()) } returns CommitResult.Success
        coEvery { usageRepo.record(any()) } returns CommitResult.Success
        val guideJson = """{"defaultAdvice":{"title":"轻接当下","text":"自然聊聊"},"topics":[{"label":"近况","steps":["a","b","c"]}],"shareTypes":["日常"]}"""
        coEvery { gateway.generateRawWithMetadata(any(), any(), config, false) } answers {
            val user = secondArg<String>()
            when {
                "<new_events>" in user -> RawGenerationResult("{}", "stop")
                "<window_events>" in user -> RawGenerationResult("""{"phase":"暧昧期"}""", "stop")
                else -> RawGenerationResult(guideJson, "stop")
            }
        }

        val refreshGuide = RefreshGuideUseCase(gateway, composer, knowledge, profile, guideCache, usageRepo, FixedClock())
        assertEquals(CommitResult.Success, refreshGuide(pid))
        coVerify(exactly = 1) { gateway.generateRawWithMetadata(any(), any(), config, false) }

        coEvery { knowledge.getUnprocessedEventsForFacts(pid) } returns FactsInput(
            pendingRoundCount = PromptComposer.BG_FACTS_INTERVAL_ROUNDS,
            latestRoundId = "r_20",
            events = listOf("[2026-12-06] PARTNER: 你好"),
            supplements = emptyList()
        )
        coEvery { knowledge.getWindowEventsForProfile(pid, any()) } returns ProfileInput(
            pendingRoundCount = PromptComposer.BG_PROFILE_INTERVAL_ROUNDS,
            latestRoundId = "r_20",
            events = listOf("[2026-12-06] PARTNER: 你好")
        )
        coEvery { knowledge.applyBgFactsResult(pid, any(), any(), any()) } returns CommitResult.Success
        coEvery { knowledge.applyBgProfileResult(pid, any(), "r_20", any()) } returns CommitResult.Success

        val coordinator = BackgroundKnowledgeCoordinator(gateway, composer, knowledge, refreshGuide, FixedClock(), usageRepo)
        coordinator.onRoundArchivedOrSupplementAdded(pid)

        // 1 次 03_guide + 1 次 04_bg_facts + 1 次 05_bg_profile + 协调器结束后触发的 1 次 03_guide
        coVerify(exactly = 4) { gateway.generateRawWithMetadata(any(), any(), config, false) }
        coVerify(exactly = 0) { gateway.generateRawWithMetadata(any(), any(), config, true) }
    }

    @Test
    fun `malformed guide response records billed usage without replacing the cache`() = runTest {
        val personId = PersonId("p1")
        val knowledge = mockk<KnowledgeRepository>()
        val profile = mockk<ProfileRepository>()
        val guideCache = mockk<GuideCacheRepository>()
        val usageRepo = mockk<UsageRepository>()
        val recorded = mutableListOf<UsageEntry>()
        every { gateway.snapshotProviderConfig() } returns config
        coEvery { knowledge.getDetail(personId) } returns PersonDetail(PersonSummary(personId, "小鹿", ""))
        coEvery { knowledge.getRecentHistoryLines(personId, any()) } returns emptyList()
        coEvery { profile.getProfile() } returns UserProfile()
        coEvery { usageRepo.record(capture(recorded)) } returns CommitResult.Success
        coEvery { gateway.generateRawWithMetadata(any(), any(), config, false) } returns RawGenerationResult(
            content = "malformed",
            finishReason = "stop",
            usage = StreamUsage(promptTokens = 21, completionTokens = 8, costYuan = 0.125)
        )

        val refresh = RefreshGuideUseCase(gateway, composer, knowledge, profile, guideCache, usageRepo, FixedClock())
        assertEquals(CommitResult.Failure(ReplyFailureKind.Parse.userMessage), refresh(personId))
        assertEquals(125_000L, recorded.single().amountMicros)
        assertEquals(UsageKind.MEMORY, recorded.single().kind)
        coVerify(exactly = 0) { guideCache.save(any()) }
    }

    @Test
    fun `screenshot only message with zero typed text attaches inline image and forwards clean marker`() = runTest {
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val mediaStore = mockk<PrivateMediaStorePort>()
        coEvery { mediaStore.readChatMediaBytes("lb_chat_only.jpg") } returns jpegBytes

        val capturedAttachments = mutableListOf<List<InlineImageAttachment>>()
        var capturedUserPrompt = ""
        val replyWithSummary = REPLY_JSON.trim().removeSuffix("}") +
            ",\"image_summaries\":[\"对方问今晚方便语音吗\"]}"

        every { gateway.generateStream(any(), any(), any(), any(), any()) } answers {
            capturedUserPrompt = secondArg()
            capturedAttachments += arg<List<InlineImageAttachment>>(4)
            flow {
                emit(StreamEvent.Complete(replyWithSummary))
            }
        }

        val multimodalUseCase = GenerateReplyUseCase(
            gateway, composer, commits, FixedClock(), usage, mediaStore,
            mediaDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        )
        val screenshotRequest = request().copy(
            messages = listOf(
                CapturedMessage(
                    id = "m_shot",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "lb_chat_only.jpg"
                )
            )
        )

        val outcome = multimodalUseCase(screenshotRequest)
        assertTrue("纯截屏无手打文字应成功完成生成", outcome is GenerationOutcome.Completed)
        val completed = outcome as GenerationOutcome.Completed
        assertEquals(15, completed.result.candidates.size)
        assertEquals(listOf("对方问今晚方便语音吗"), completed.result.imageSummaries)
        assertTrue("纯截屏应输出干净的 [图片#1] 标记", capturedUserPrompt.contains("\nPARTNER: [图片#1]\n</chat>"))
        assertTrue("不得将冗余 [图片] 占位符喂给模型", !capturedUserPrompt.contains("[图片#1] [图片]"))
        assertEquals(1, capturedAttachments.single().size)
        assertEquals("image/jpeg", capturedAttachments.single().single().mimeType)
        assertTrue(completed.result.candidates.all { it.text.isNotBlank() })
        coVerify(exactly = 1) { commits.completeReply(screenshotRequest, any()) }
    }
}
