package com.lovebrain.app.ui.home

import com.lovebrain.app.data.LocalInspirationRepository
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.InspirationTab
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.WeeklySummary
import com.lovebrain.app.viewmodel.HomeViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 灵感收藏夹点选与取消收藏：经真实 HomeViewModel + LocalInspirationRepository（纯 JVM）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeInspirationSelectViewModelTest {

    private lateinit var mainDispatcher: TestDispatcher
    private var storeCurrentId: String? = null
    private var storeSavedIds: Set<String> = emptySet()
    private val store: SettingsStorePort = mockk()
    private lateinit var viewModel: HomeViewModel

    @Before
    fun setUp() {
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        every { store.inspirationCurrentId } answers { storeCurrentId }
        every { store.inspirationCurrentId = any() } answers { storeCurrentId = firstArg(); Unit }
        every { store.inspirationSavedIds } answers { storeSavedIds }
        every { store.inspirationSavedIds = any() } answers { storeSavedIds = firstArg(); Unit }

        val selectTheme: SelectThemeUseCase = mockk()
        coEvery { selectTheme.invoke(any()) } returns CommitResult.Success
        viewModel = HomeViewModel(
            knowledge = mockk<KnowledgeRepository> { every { observeSnapshot() } returns flowOf(KnowledgeSnapshot()) },
            personContext = mockk<PersonContextRepository> { every { selectedPerson } returns MutableStateFlow(null) },
            providers = mockk<ProviderRepository> { every { configurations } returns flowOf(ProviderSnapshot()) },
            capture = mockk<CaptureRepository> { every { settings } returns flowOf(CaptureSettings()) },
            inspiration = LocalInspirationRepository(store),
            usage = mockk<UsageRepository> {
                every { usage } returns flowOf(UsageSummary())
                every { weeklySummary() } returns flowOf(WeeklySummary())
                every { entries(any()) } returns flowOf(emptyList())
            },
            themeRepository = mockk<ThemeRepository> { every { selectedTheme } returns MutableStateFlow(ThemeId.ROSE) },
            selectTheme = selectTheme,
            assistantService = mockk<AssistantServicePort> {
                every { windowState } returns MutableStateFlow(AssistantWindowState.STOPPED)
                every { permissions } returns MutableStateFlow(PermissionSnapshot())
            },
            captureRuntime = mockk<CaptureRuntimePort> { every { diagnostics() } returns CaptureRuntimeDiagnostics() }
        )
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `choosing a saved quote returns to today with that quote as current and persisted`() {
        assertEquals("insp_1", viewModel.uiState.value.inspiration.currentId)
        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite("insp_3"))
        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite("insp_5"))
        viewModel.dispatch(HomeIntent.SelectInspirationTab(InspirationTab.SAVED))
        viewModel.dispatch(HomeIntent.SelectInspiration("insp_5"))
        mainDispatcher.scheduler.advanceUntilIdle()

        val after = viewModel.uiState.value
        assertEquals(InspirationTab.TODAY, after.inspirationTab)
        assertEquals("insp_5", after.inspiration.currentId)
        assertEquals("insp_5", storeCurrentId)
        assertEquals(setOf("insp_3", "insp_5"), after.inspiration.savedIds)

        viewModel.dispatch(HomeIntent.SelectInspirationTab(InspirationTab.SAVED))
        viewModel.dispatch(HomeIntent.SelectInspiration("insp_3"))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals("insp_3", viewModel.uiState.value.inspiration.currentId)
        assertEquals(InspirationTab.TODAY, viewModel.uiState.value.inspirationTab)
        assertEquals("insp_3", storeCurrentId)
    }

    @Test
    fun `the today page can still unfavorite the quote that was just chosen`() {
        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite("insp_4"))
        viewModel.dispatch(HomeIntent.SelectInspiration("insp_4"))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals("insp_4", viewModel.uiState.value.inspiration.currentId)

        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite(null))
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(emptySet<String>(), viewModel.uiState.value.inspiration.savedIds)
        assertEquals("insp_4", viewModel.uiState.value.inspiration.currentId)
    }
}
