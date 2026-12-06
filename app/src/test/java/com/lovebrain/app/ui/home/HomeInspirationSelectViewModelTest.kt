package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 收藏夹点选的第二层：经真实 HomeViewModel + 真实 LocalInspirationRepository 走完整条链路，
 * 验证「点第几条 → 那一条成为当前条目 → 回到今日页 → 当前条目已持久化」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeInspirationSelectViewModelTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private lateinit var mainDispatcher: TestDispatcher

    /** 只给灵感用到的两个属性配「背后有真实字段」的桩；碰到的其它属性保持 MockK 默认的 fail-fast。 */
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
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun drain() {
        mainDispatcher.scheduler.advanceUntilIdle()
        rule.waitForIdle()
    }

    private fun mount() {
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
        rule.setContent { LoveBrainTheme { HomeRoute(viewModel = viewModel) } }
        drain()
        // 走真实用户路径进入灵感页：点概览宫格里的「今日灵感」卡。HomeRoute 只在非 OVERVIEW 页才组合二级页
        rule.onNodeWithTag(HomeTags.CARD_INSPIRATION).performClick()
        drain()
        rule.onNodeWithTag(HomeTags.SUBPAGE).assertIsDisplayed()
    }

    private fun quoteOf(id: String): String = viewModel.uiState.value.inspiration.items.first { it.id == id }.quote

    /**
     * 把匹配限定在二级页子树内。Why：HomeRoute 让概览常驻底层以保住滚动位置，其宫格「今日灵感」卡
     * 也显示当前条目的引语，同一句引语会同时出现在两层，不限定就会命中两个节点。
     */
    private fun inSubpage(matcher: SemanticsMatcher): SemanticsMatcher =
        matcher and hasAnyAncestor(hasTestTag(HomeTags.SUBPAGE))

    @Test
    fun `choosing a saved quote returns to today with that quote as current and persisted`() {
        mount()
        // 当前条目是目录第一条（仓库对空 currentId 的回退）；先收藏第 3 条与第 5 条
        assertEquals("insp_1", viewModel.uiState.value.inspiration.currentId)
        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite("insp_3"))
        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite("insp_5"))
        drain()
        assertEquals(setOf("insp_3", "insp_5"), viewModel.uiState.value.inspiration.savedIds)

        viewModel.dispatch(HomeIntent.SelectInspirationTab(InspirationTab.SAVED))
        drain()
        rule.onNodeWithTag(HomeTags.SUBPAGE).assertIsDisplayed()
        // 收藏夹按目录顺序列出第 3 条、第 5 条；点第 2 行即第 5 条
        rule.onNode(inSubpage(hasText(quoteOf("insp_3")))).assertIsDisplayed()
        rule.onNode(inSubpage(hasText(quoteOf("insp_5")))).performClick()
        drain()

        val after = viewModel.uiState.value
        assertEquals("回到今日页（原型 v.tab=0）", InspirationTab.TODAY, after.inspirationTab)
        assertEquals("被点的那一条成为当前条目", "insp_5", after.inspiration.currentId)
        assertEquals("当前条目已持久化", "insp_5", storeCurrentId)
        assertEquals("点选不是取消收藏", setOf("insp_3", "insp_5"), after.inspiration.savedIds)
        // 回到今日页后看到的就是被点的那条
        rule.onNode(inSubpage(hasText(quoteOf("insp_5")))).assertIsDisplayed()

        // 对照：换一条点，当前条目必须跟着换，证明上面换的是「被点的那条」而不是固定值
        viewModel.dispatch(HomeIntent.SelectInspirationTab(InspirationTab.SAVED))
        drain()
        rule.onNode(inSubpage(hasText(quoteOf("insp_3")))).performClick()
        drain()
        assertEquals("insp_3", viewModel.uiState.value.inspiration.currentId)
        assertEquals(InspirationTab.TODAY, viewModel.uiState.value.inspirationTab)
        assertEquals("insp_3", storeCurrentId)
        rule.onNode(inSubpage(hasText(quoteOf("insp_3")))).assertIsDisplayed()
    }

    @Test
    fun `the today page can still unfavorite the quote that was just chosen`() {
        mount()
        viewModel.dispatch(HomeIntent.ToggleInspirationFavorite("insp_4"))
        drain()
        viewModel.dispatch(HomeIntent.SelectInspiration("insp_4"))
        drain()
        assertEquals("insp_4", viewModel.uiState.value.inspiration.currentId)
        rule.onNode(inSubpage(hasText(quoteOf("insp_4")))).assertIsDisplayed()

        // 今日页上那条「已收藏」按钮派发的是不带 id 的切换，作用于当前条目
        rule.onNode(inSubpage(hasText(app.getString(R.string.home7_inspiration_saved_state)))).performClick()
        drain()
        assertEquals(emptySet<String>(), viewModel.uiState.value.inspiration.savedIds)
        assertEquals("取消收藏不改变当前条目", "insp_4", viewModel.uiState.value.inspiration.currentId)
    }
}
