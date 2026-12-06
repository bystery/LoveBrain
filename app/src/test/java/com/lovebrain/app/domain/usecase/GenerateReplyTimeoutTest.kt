package com.lovebrain.app.domain.usecase

import android.util.Log
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.FixedClock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.UsageKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val composer = PromptComposer(PromptSourcePort { "prompt" })

    private val config = ProviderRequestConfig(
        ticketId = "t", apiKey = "k", baseUrl = "https://x.example.com/v1/chat/completions",
        model = "m", thinkingMode = 0, generateTimeoutMs = 60_000L
    )
    private val useCase = GenerateReplyUseCase(gateway, composer, commits, FixedClock())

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
}
