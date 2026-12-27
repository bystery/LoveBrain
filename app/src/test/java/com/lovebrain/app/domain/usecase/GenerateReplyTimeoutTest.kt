package com.lovebrain.app.domain.usecase

import android.util.Log
import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.ProfileInput
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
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
import com.lovebrain.app.util.StreamedReplyPartial
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 01_reply 一份合法的流式数组输出（1 条 recommended + 14 条 ideas = 15 张卡），供预算与流式解析用例使用 */
private val REPLY_JSON = """
    {
      "recommended": "终于解放了 先吃口热乎的",
      "ideas": [
        {"tag": "推拉", "text": "这么拼"},
        {"tag": "逗趣", "text": "渡劫成功"},
        {"tag": "走心", "text": "肯定饿坏了"},
        {"tag": "高冷", "text": "辛苦了"},
        {"tag": "礼貌", "text": "赶紧回家歇着"},
        {"tag": "分享", "text": "我前两天也加到这个点"},
        {"tag": "暧昧", "text": "周末让我请你"},
        {"tag": "邀约", "text": "周末吃寿喜烧？"},
        {"tag": "边界", "text": "饭得按时吃"},
        {"tag": "抽离", "text": "先洗个澡晚点聊"},
        {"tag": "顺接", "text": "点外卖还是自己做"},
        {"tag": "延展", "text": "是那个上线项目吗"},
        {"tag": "表达", "text": "真佩服你能扛到现在"},
        {"tag": "转场", "text": "对了那部悬疑剧更新了"}
      ]
    }
""".trimIndent()

/**
 * 流式主回复的整轮总超时、纯文本化媒体格式化、流式增量解析与其余 UseCase 温度/历史窗口契约测试。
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
    private val selectedModel = SelectedModel(
        providerId = ProviderId("prov_1"), modelId = ModelId("m1"), modelName = "m",
        credentialRef = CredentialRef("secure:prov_1"),
        endpoint = config.baseUrl
    )
    private val useCase = GenerateReplyUseCase(
        gateway, composer, commits, FixedClock(), usage, promptDispatcher = Dispatchers.Unconfined
    )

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

    private fun request(
        messages: List<CapturedMessage> = listOf(CapturedMessage("m1", MessageRole.OTHER, "在吗"))
    ) = GenerationRequest(
        id = GenerationId("gen_1"),
        round = RoundContext(RoundId("r1"), PersonId("p1")),
        selectedModel = selectedModel,
        kind = UsageKind.REPLY,
        messages = messages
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
        val partials = mutableListOf<StreamedReplyPartial>()
        val emitted = mutableListOf<ReplyCandidate>()
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns flow {
            // 逐字符投喂，模拟最细粒度的 SSE 分帧
            response.forEach { emit(StreamEvent.Chunk(it.toString())) }
            emit(StreamEvent.Complete(response))
        }

        val outcome = useCase(
            request(),
            onPartialCandidate = { partial -> partials.add(partial) },
            onCandidate = { emitted.add(it) }
        )

        assertTrue(outcome is GenerationOutcome.Completed)
        // recommended 与 idea_1 均逐条单调变长，末条 partial 与完整候选一致
        val recPartials = partials.filter { it.key == "recommended" }
        assertTrue("recommended 必须产生增量 partial", recPartials.isNotEmpty())
        for ((index, entry) in recPartials.withIndex()) {
            assertEquals(0, entry.index)
            assertEquals("推荐", entry.tag)
            val prev = recPartials.take(index).lastOrNull()?.text.orEmpty()
            assertTrue("partial 必须单调递增：#$index $entry prev=$prev", entry.text.startsWith(prev))
        }
        assertEquals("终于解放了 先吃口热乎的", recPartials.last().text)

        val ideaPartials = partials.filter { it.key == "idea_1" }
        assertTrue("idea_1 必须产生增量 partial", ideaPartials.isNotEmpty())
        for ((index, entry) in ideaPartials.withIndex()) {
            assertEquals(1, entry.index)
            assertEquals("推拉", entry.tag)
            val prev = ideaPartials.take(index).lastOrNull()?.text.orEmpty()
            assertTrue("idea partial 必须单调递增：#$index $entry prev=$prev", entry.text.startsWith(prev))
        }
        assertEquals("这么拼", ideaPartials.last().text)

        // 完整候选恰好 15 张，与终态拍平一致
        assertEquals(15, emitted.size)
        assertEquals("recommended", emitted.first().key)
        assertEquals("推荐", emitted.first().tone)
        assertEquals("idea_14", emitted.last().key)
        assertEquals("转场", emitted.last().tone)
        // firstTokenMillis 只认真实首个 content chunk（Chunk 事件在真实链路只在非空 content 时发射）；
        // FixedClock 不推进，首个 chunk 与 startedMs 同刻，故首字耗时确定为 0
        val completed = outcome as GenerationOutcome.Completed
        assertEquals(0L, completed.result.usage.firstTokenMillis)
        verify(exactly = 1) {
            gateway.generateStream(any(), any(), false, config, emptyList(), AppConfig.TEMPERATURE_MAIN)
        }
    }

    @Test
    fun `a slow drip stream is cut off by the whole round timeout`() = runTest {
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns slowDrip(30_000L)

        val outcome = useCase(request())

        // 虚拟时钟上滴到 60_000ms 仍未结束：读超时从不触发，只有整轮封顶能让它停下
        assertEquals(ReplyFailureKind.Timeout, (outcome as GenerationOutcome.Failure).kind)
        assertEquals(ReplyFailureKind.Timeout.userMessage, outcome.message)
        coVerify(exactly = 0) { commits.completeReply(any(), any()) }
    }

    @Test
    fun `a stream that finishes inside the budget is not mistaken for a timeout`() = runTest {
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns flow {
            emit(StreamEvent.Chunk("…"))
            delay(10_000L)
            emit(StreamEvent.Complete(REPLY_JSON))
        }

        val outcome = useCase(request())

        assertTrue("预算内结束的流必须正常完成，实到 $outcome", outcome is GenerationOutcome.Completed)
        assertEquals(15, (outcome as GenerationOutcome.Completed).result.candidates.size)
        verify(exactly = 1) {
            gateway.generateStream(any(), any(), false, config, emptyList(), AppConfig.TEMPERATURE_MAIN)
        }
    }

    @Test
    fun `reply publishes closed candidates before completion and commits the same deduplicated order`() = runTest {
        val response = REPLY_JSON
            .replace("终于解放了 先吃口热乎的", "Ａ！ 去吧")
            .replace("这么拼", "a去吧")
            .replace("\"ideas\":", "\"unknown\":[{\"recommended\":\"忽略\"}],\"ideas\":")
        val next = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<Unit>()
        val emitted = mutableListOf<ReplyCandidate>()
        val split = response.indexOf("\"ideas\"")
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns flow {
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
        // 14 条 ideas 中首条与 recommended 归一化重复被去重，故共 14 张不重复候选
        assertEquals(14, emitted.size)
        assertEquals("idea_14", emitted.last().key)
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
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns flow {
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
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns slowDrip(30_000L)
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
    fun `GenerateShareUseCase returns ProviderMissing when unconfigured and uses TEMPERATURE_MAIN when configured`() = runTest {
        val shareRequest = ShareGenerationRequest(
            id = GenerationId("share_1"),
            personId = PersonId("p1"),
            selectedModel = selectedModel,
            material = "今天路过一家老书店"
        )
        val shareUseCase = GenerateShareUseCase(gateway, composer, commits, FixedClock(), usage)

        every { gateway.configForTicket(any()) } returns null
        val missingOutcome = shareUseCase(shareRequest)
        assertEquals(ReplyFailureKind.ProviderMissing, (missingOutcome as ShareGenerationOutcome.Failure).kind)
        coVerify(exactly = 0) { gateway.generateRawWithMetadata(any(), any(), any(), any(), any(), any()) }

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
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), config, false, emptyList(), AppConfig.TEMPERATURE_MAIN)
        } returns RawGenerationResult(shareJson, "stop")

        val completed = shareUseCase(shareRequest)
        assertTrue(completed is ShareGenerationOutcome.Completed)
        coVerify(exactly = 1) {
            gateway.generateRawWithMetadata(any(), any(), config, false, emptyList(), AppConfig.TEMPERATURE_MAIN)
        }
    }

    @Test
    fun `guide uses 10 rounds and TEMPERATURE_GUIDE while bg tasks use TEMPERATURE_BG without thinking`() = runTest {
        val pid = PersonId("p1")
        val knowledge = mockk<KnowledgeRepository>()
        val profile = mockk<ProfileRepository>()
        val guideCache = mockk<GuideCacheRepository>()
        val usageRepo = mockk<UsageRepository>()

        every { gateway.snapshotProviderConfig() } returns config
        coEvery { knowledge.getDetail(pid) } returns PersonDetail(PersonSummary(pid, "小鹿", ""))
        coEvery { knowledge.getRecentHistoryLines(pid, any(), any()) } returns emptyList()
        coEvery { profile.getProfile() } returns UserProfile()
        coEvery { guideCache.save(any()) } returns CommitResult.Success
        coEvery { usageRepo.record(any()) } returns CommitResult.Success
        val guideJson = """{"defaultAdvice":{"title":"轻接当下","text":"自然聊聊"},"topics":[{"label":"近况","steps":["a","b","c"]}],"shareTypes":["日常"]}"""
        coEvery { gateway.generateRawWithMetadata(any(), any(), config, false, any(), any()) } answers {
            val user = secondArg<String>()
            val temp = arg<Double?>(5)
            when {
                "<new_events>" in user -> {
                    assertEquals(AppConfig.TEMPERATURE_BG, temp)
                    RawGenerationResult("{}", "stop")
                }
                "<window_events>" in user -> {
                    assertEquals(AppConfig.TEMPERATURE_BG, temp)
                    RawGenerationResult("""{"phase":"暧昧期"}""", "stop")
                }
                else -> {
                    assertEquals(AppConfig.TEMPERATURE_GUIDE, temp)
                    RawGenerationResult(guideJson, "stop")
                }
            }
        }

        val refreshGuide = RefreshGuideUseCase(gateway, composer, knowledge, profile, guideCache, usageRepo, FixedClock())
        assertEquals(CommitResult.Success, refreshGuide(pid))
        coVerify(exactly = 1) {
            knowledge.getRecentHistoryLines(pid, AppConfig.HISTORY_MAX_ROUNDS, AppConfig.HISTORY_MAX_CHARS)
        }
        coVerify(exactly = 1) {
            gateway.generateRawWithMetadata(any(), any(), config, false, emptyList(), AppConfig.TEMPERATURE_GUIDE)
        }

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
        coEvery { knowledge.applyBgProfileResult(pid, any(), "r_20", any(), isNull()) } returns CommitResult.Success

        val coordinator = BackgroundKnowledgeCoordinator(gateway, composer, knowledge, refreshGuide, FixedClock(), usageRepo)
        coordinator.onRoundArchivedOrSupplementAdded(pid)

        // 1 次 03_guide + 1 次 04_bg_facts + 1 次 05_bg_profile + 协调器结束后触发的 1 次 03_guide
        coVerify(exactly = 2) {
            gateway.generateRawWithMetadata(any(), any(), config, false, emptyList(), AppConfig.TEMPERATURE_GUIDE)
        }
        coVerify(exactly = 2) {
            gateway.generateRawWithMetadata(any(), any(), config, false, emptyList(), AppConfig.TEMPERATURE_BG)
        }
        coVerify(exactly = 0) {
            gateway.generateRawWithMetadata(any(), any(), config, true, any(), any())
        }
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
        coEvery { knowledge.getRecentHistoryLines(personId, any(), any()) } returns emptyList()
        coEvery { profile.getProfile() } returns UserProfile()
        coEvery { usageRepo.record(capture(recorded)) } returns CommitResult.Success
        coEvery {
            gateway.generateRawWithMetadata(any(), any(), config, false, any(), any())
        } returns RawGenerationResult(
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
    fun `media messages send only parsed summary or edited text to 01_reply without attaching raw images`() = runTest {
        var capturedUserPrompt = ""
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } answers {
            capturedUserPrompt = secondArg()
            flow {
                emit(StreamEvent.Chunk(REPLY_JSON))
                emit(StreamEvent.Complete(REPLY_JSON))
            }
        }

        val mediaRequest = request(
            messages = listOf(
                CapturedMessage(
                    id = "m_summary",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "lb_chat_summary.jpg",
                    mediaSummary = "对方：今晚方便语音吗"
                ),
                CapturedMessage(
                    id = "m_edited",
                    role = MessageRole.SELF,
                    text = "我刚到家 十点打给你",
                    mediaKey = "lb_chat_edited.jpg",
                    mediaSummary = null
                ),
                CapturedMessage(
                    id = "m_placeholder_only",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "lb_chat_unparsed.jpg",
                    mediaSummary = null
                ),
                CapturedMessage(
                    id = "m_summary_priority",
                    role = MessageRole.OTHER,
                    text = "旧占位文本",
                    mediaKey = "lb_chat_both.jpg",
                    mediaSummary = "对方：刚下班好累"
                )
            )
        )

        val outcome = useCase(mediaRequest)
        assertTrue("带图消息仅传文本摘要应成功完成生成", outcome is GenerationOutcome.Completed)
        val completed = outcome as GenerationOutcome.Completed
        assertEquals(15, completed.result.candidates.size)
        // Bug 3：带解析摘要的图片消息用中性 [图片记录] 承接，绝不强加 USER/PARTNER 前缀覆盖内部发言人标注
        assertTrue(capturedUserPrompt.contains("[图片记录] 对方：今晚方便语音吗"))
        assertTrue(capturedUserPrompt.contains("USER: 我刚到家 十点打给你"))
        assertTrue(capturedUserPrompt.contains("[图片记录] 对方：刚下班好累"))
        assertFalse("带摘要的图片消息严禁外层发言人前缀", capturedUserPrompt.contains("PARTNER: 对方：今晚方便语音吗"))
        assertTrue("纯 [图片] 占位且无摘要的消息不得拼入 <chat>", !capturedUserPrompt.contains("lb_chat_unparsed"))
        assertTrue("不得把冗余 [图片] 占位符喂给 01_reply", !capturedUserPrompt.contains("[图片]"))
        assertTrue("有 mediaSummary 时应优先于 msg.text", !capturedUserPrompt.contains("旧占位文本"))
        verify(exactly = 1) {
            gateway.generateStream(any(), any(), false, config, emptyList(), AppConfig.TEMPERATURE_MAIN)
        }
        coVerify(exactly = 1) { commits.completeReply(mediaRequest, any()) }
    }

    @Test
    fun `media only message without summary or edited text fails fast without calling gateway`() = runTest {
        val unparsedRequest = request(
            messages = listOf(
                CapturedMessage(
                    id = "m_only",
                    role = MessageRole.OTHER,
                    text = "[图片]",
                    mediaKey = "lb_chat_only.jpg"
                )
            )
        )

        val outcome = useCase(unparsedRequest)

        assertTrue(outcome is GenerationOutcome.Failure)
        assertEquals(ReplyFailureKind.Parse, (outcome as GenerationOutcome.Failure).kind)
        verify(exactly = 0) { gateway.generateStream(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `prompt assets are read off the caller thread and failures still map to PromptRead`() = runTest {
        // 记录 PromptSourcePort.read 实际执行所在的线程，与 runTest 的调用方线程比对
        val callerThread = Thread.currentThread()
        val readThreads = mutableListOf<Thread>()
        val trackingComposer = PromptComposer(PromptSourcePort { path ->
            readThreads += Thread.currentThread()
            "prompt"
        })
        val trackingUseCase = GenerateReplyUseCase(gateway, trackingComposer, commits, FixedClock(), usage)
        every { gateway.generateStream(any(), any(), any(), any(), any(), any()) } returns flow {
            emit(StreamEvent.Chunk(REPLY_JSON))
            emit(StreamEvent.Complete(REPLY_JSON))
        }

        val outcome = trackingUseCase(request())

        assertTrue(outcome is GenerationOutcome.Completed)
        assertEquals("01_reply 恰好读取一份 Prompt 资产", 1, readThreads.size)
        assertTrue(
            "资产读取必须切到 IO 线程，不能在调用方线程（${callerThread.name}）上同步读盘，实际：${readThreads.single().name}",
            readThreads.single() !== callerThread
        )

        // 资产缺失仍须映射为 PromptRead，不被线程切换改变语义
        val missingComposer = PromptComposer(PromptSourcePort { path -> throw PromptAssetMissingException(path) })
        val missingUseCase = GenerateReplyUseCase(gateway, missingComposer, commits, FixedClock(), usage)
        val missingOutcome = missingUseCase(request())
        assertTrue(missingOutcome is GenerationOutcome.Failure)
        assertEquals(ReplyFailureKind.PromptRead, (missingOutcome as GenerationOutcome.Failure).kind)
    }
}
