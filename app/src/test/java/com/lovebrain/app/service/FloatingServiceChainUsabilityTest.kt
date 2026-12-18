package com.lovebrain.app.service

import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.ParseVisionUseCase
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.CredentialRef
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.ModelConfig
import com.lovebrain.app.model.ModelId
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderConfig
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingServiceChainUsabilityTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `cancelling in-flight reply leaves chain usable and paginates 15 candidates in batches of 3`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val aiGateway = mockk<AiGateway>()
        val personId = PersonId("p_1")
        val providerId = ProviderId("prov_1")
        val reqConfig = ProviderRequestConfig(
            ticketId = providerId.value,
            apiKey = "sk-test",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-v4-flash"
        )
        every { aiGateway.configForTicket(providerId.value) } returns reqConfig

        val sampleJson = """
            {
              "recommended": "终于解放了 先吃口热乎的",
              "ideas": [
                {"text": "这么拼", "tag": "轻吐槽"},
                {"text": "渡劫成功", "tag": "逗趣"},
                {"text": "肯定饿坏了", "tag": "关心"},
                {"text": "辛苦了", "tag": "短反应"},
                {"text": "赶紧回家歇着", "tag": "实在"},
                {"text": "我前两天也加到这个点", "tag": "聊自己"},
                {"text": "周末让我请你", "tag": "推进"},
                {"text": "周末吃寿喜烧？", "tag": "邀约"},
                {"text": "饭得按时吃", "tag": "提醒"},
                {"text": "先洗个澡晚点聊", "tag": "收尾"},
                {"text": "点外卖还是自己做", "tag": "顺接"},
                {"text": "是那个上线项目吗", "tag": "追问"},
                {"text": "真佩服你能扛到现在", "tag": "捧场"},
                {"text": "对了那部悬疑剧更新了", "tag": "转场"}
              ]
            }
        """.trimIndent()

        var calls = 0
        every { aiGateway.generateStream(any(), any(), any(), any(), any(), any()) } answers {
            calls++
            if (calls == 1) {
                flow {
                    emit(StreamEvent.Chunk("{\"recommended\":\"先展示这条\""))
                    entered.complete(Unit)
                    gate.await()
                }
            } else {
                flow { emit(StreamEvent.Complete(sampleJson)) }
            }
        }

        val promptComposer = PromptComposer(PromptSourcePort { "static" })
        val commits = mockk<GenerationCommitRepository>()
        coEvery { commits.completeReply(any(), any()) } returns CommitResult.Success

        val clock = object : Clock {
            override fun wallClock() = "12:00"
            override fun today() = "2026-12-06"
            override fun epochMs() = 1000L
        }

        val knowledge = mockk<KnowledgeRepository>(relaxed = true)
        every { knowledge.observeSnapshot() } returns flowOf(
            KnowledgeSnapshot(listOf(PersonSummary(id = personId, name = "林小鹿", bio = "")), personId)
        )
        coEvery { knowledge.getDetail(personId) } returns null
        coEvery { knowledge.getRecentHistoryLines(personId, any(), any()) } returns emptyList()

        val providers = mockk<ProviderRepository>()
        every { providers.configurations } returns flowOf(
            ProviderSnapshot(
                providers = listOf(
                    ProviderConfig(
                        id = providerId,
                        name = "DeepSeek",
                        endpoint = "https://api.deepseek.com/v1",
                        credentialRef = CredentialRef("secure:prov_1"),
                        models = listOf(ModelConfig(ModelId("deepseek-v4-flash"), "deepseek-v4-flash")),
                        activeModelId = ModelId("deepseek-v4-flash")
                    )
                ),
                activeId = providerId
            )
        )

        val profileRepo = mockk<ProfileRepository>()
        every { profileRepo.observeProfile() } returns flowOf(UserProfile())
        coEvery { profileRepo.getProfile() } returns UserProfile()

        val themeRepo = mockk<ThemeRepository>()
        every { themeRepo.selectedTheme } returns MutableStateFlow(ThemeId.GREEN)

        val personContext = mockk<PersonContextRepository>()
        every { personContext.selectedPerson } returns MutableStateFlow(personId)

        val guideRepo = mockk<GuideCacheRepository>()
        every { guideRepo.observeForPerson(any()) } returns flowOf(null)

        val candRepo = mockk<ReplyCandidateRepository>(relaxed = true)
        every { candRepo.observeForPerson(any()) } returns flowOf(emptyList())

        val settingsStore = mockk<SettingsStorePort>(relaxed = true)
        val usageRepo = mockk<UsageRepository> {
            every { usage } returns flowOf(UsageSummary())
            every { entries(any()) } returns flowOf(emptyList())
        }
        val coordinator = ForegroundOperationCoordinator(CoroutineScope(SupervisorJob() + Dispatchers.Default))

        val vm = FloatingWindowViewModel(
            themeRepository = themeRepo,
            knowledge = knowledge,
            personContext = personContext,
            profileRepository = profileRepo,
            providerRepository = providers,
            guideCacheRepository = guideRepo,
            candidateRepository = candRepo,
            usageRepository = usageRepo,
            settingsStore = settingsStore,
            captureRepository = mockk<CaptureRepository> { every { settings } returns flowOf(com.lovebrain.app.model.CaptureSettings()) },
            captureRuntime = mockk(relaxed = true),
            assistantService = mockk<AssistantServicePort>(relaxed = true),
            promptComposer = promptComposer,
            generateReply = GenerateReplyUseCase(aiGateway, promptComposer, commits, clock, usageRepo),
            generateShare = mockk<GenerateShareUseCase>(relaxed = true),
            parseVision = mockk<ParseVisionUseCase>(relaxed = true),
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            coordinator = coordinator,
            media = mockk<PrivateMediaStorePort>(relaxed = true)
        )

        vm.dispatch(FloatingIntent.UpdateInputDraft("刚加完班好累"))
        vm.dispatch(FloatingIntent.AddManualMessage())
        vm.dispatch(FloatingIntent.GenerateReply)
        entered.await()
        assertTrue(vm.uiState.value.generating)
        val preview = vm.uiState.value.round as RoundState.Results
        assertEquals("先展示这条", preview.candidates.single().text)
        assertEquals(1, vm.uiState.value.replyProgress?.receivedCount)

        // 停止第一次请求并释放旧 gate
        vm.dispatch(FloatingIntent.StopGeneration)
        gate.complete(Unit)
        delay(100)
        assertFalse(vm.uiState.value.generating)
        assertTrue(vm.uiState.value.round is RoundState.Editing)

        // 再次发起生成后，结果一次展示完整的 15 条。
        vm.dispatch(FloatingIntent.GenerateReply)
        delay(200)
        val results = vm.uiState.value.round as RoundState.Results
        assertEquals(15, results.candidates.size)
        assertEquals("推荐", results.candidates.first().tone)
        val firstChoice = results.candidates[0].id
        val secondChoice = results.candidates[1].id
        vm.dispatch(FloatingIntent.ToggleSelectCandidate(firstChoice))
        vm.dispatch(FloatingIntent.ToggleSelectCandidate(secondChoice))
        assertEquals(secondChoice, (vm.uiState.value.round as RoundState.Results).selectedId)

        assertEquals(2, calls)
        vm.dispatch(FloatingIntent.RegenerateReply)
        delay(200)
        val replacement = vm.uiState.value.round as RoundState.Results
        assertEquals(3, calls)
        assertEquals(15, replacement.candidates.size)
        assertTrue(replacement.candidates.first().generationId != results.candidates.first().generationId)

        vm.dispose()
    }
}
