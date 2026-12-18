package com.lovebrain.app.data

import android.util.Log
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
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
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CostScope
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ApiUsageTrackerAndCaptureNoticeTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        Dispatchers.resetMain()
    }

    @Test
    fun `logUsage handles JsonNull and non-integer usage fields safely`() {
        val prefs = mockk<SecurePrefs>(relaxed = true)
        every { prefs.loadApiStats() } returns null
        val tracker = ApiUsageTracker(prefs)

        val root = Json.parseToJsonElement(
            """
            {
              "usage": {
                "prompt_tokens": null,
                "completion_tokens": "42",
                "prompt_cache_hit_tokens": "bad",
                "prompt_cache_miss_tokens": null
              }
            }
            """.trimIndent()
        ).jsonObject

        val usage = tracker.logUsage(
            root = root,
            config = ProviderRequestConfig("t1", "sk-x", "https://api.example.com/v1/chat/completions", "m1"),
            scope = CostScope.FOREGROUND
        )

        assertNotNull(usage)
        assertNull(usage!!.promptTokens)
        assertEquals(42, usage.completionTokens)
    }

    @Test
    fun `logUsage returns null without throwing when usage field is non-object`() {
        val prefs = mockk<SecurePrefs>(relaxed = true)
        every { prefs.loadApiStats() } returns null
        val tracker = ApiUsageTracker(prefs)
        val config = ProviderRequestConfig("t1", "sk-x", "https://api.example.com/v1/chat/completions", "m1")

        val stringUsage = Json.parseToJsonElement("""{"usage": "invalid"}""").jsonObject
        val arrayUsage = Json.parseToJsonElement("""{"usage": [1, 2, 3]}""").jsonObject

        assertNull(tracker.logUsage(stringUsage, config, CostScope.FOREGROUND))
        assertNull(tracker.logUsage(arrayUsage, config, CostScope.FOREGROUND))
    }

    @Test
    fun `capturing without active person surfaces pendingCaptureNotice and clears on consume or selection`() {
        val personId = PersonId("p1")
        val selectedPerson = MutableStateFlow<PersonId?>(null)
        val snapshot = MutableStateFlow(KnowledgeSnapshot(emptyList(), null))

        val knowledge = mockk<KnowledgeRepository>(relaxed = true) {
            every { observeSnapshot() } returns snapshot
        }
        val personContext = mockk<PersonContextRepository> {
            every { this@mockk.selectedPerson } returns selectedPerson
        }
        val usageRepo = mockk<UsageRepository> {
            every { usage } returns flowOf(UsageSummary())
            every { entries(any()) } returns flowOf(emptyList())
        }
        val vm = FloatingWindowViewModel(
            themeRepository = mockk<ThemeRepository> { every { selectedTheme } returns MutableStateFlow(ThemeId.GREEN) },
            knowledge = knowledge,
            personContext = personContext,
            profileRepository = mockk<ProfileRepository> { every { observeProfile() } returns flowOf(UserProfile()) },
            providerRepository = mockk<ProviderRepository> { every { configurations } returns flowOf(ProviderSnapshot()) },
            guideCacheRepository = mockk<GuideCacheRepository>(relaxed = true),
            candidateRepository = mockk<ReplyCandidateRepository>(relaxed = true),
            usageRepository = usageRepo,
            settingsStore = mockk<SettingsStorePort>(relaxed = true),
            captureRepository = mockk<CaptureRepository> { every { settings } returns flowOf(CaptureSettings()) },
            captureRuntime = mockk(relaxed = true),
            assistantService = mockk<AssistantServicePort>(relaxed = true),
            promptComposer = PromptComposer(PromptSourcePort { "static" }),
            generateReply = mockk<GenerateReplyUseCase>(relaxed = true),
            generateShare = mockk<GenerateShareUseCase>(relaxed = true),
            parseVision = mockk<ParseVisionUseCase>(relaxed = true),
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            coordinator = ForegroundOperationCoordinator(CoroutineScope(SupervisorJob() + Dispatchers.Default)),
            media = mockk<PrivateMediaStorePort>(relaxed = true)
        )

        assertFalse(vm.onCapturedScreenshot("lb_chat_notice_1.jpg"))
        assertEquals(FloatingWindowViewModel.NO_ACTIVE_PERSON_NOTICE, vm.uiState.value.pendingCaptureNotice)

        vm.dispatch(FloatingIntent.ConsumeCaptureNotice)
        assertNull(vm.uiState.value.pendingCaptureNotice)

        // 再次无人物捕获后创建并选入人物，提示自动消解
        assertFalse(vm.onCapturedScreenshot("lb_chat_notice_2.jpg"))
        assertNotNull(vm.uiState.value.pendingCaptureNotice)
        snapshot.value = KnowledgeSnapshot(listOf(PersonSummary(personId, "小鹿", "")), personId)
        selectedPerson.value = personId
        assertNull(vm.uiState.value.pendingCaptureNotice)

        vm.dispose()
    }
}
