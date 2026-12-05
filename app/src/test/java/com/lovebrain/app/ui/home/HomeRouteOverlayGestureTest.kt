package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.InspirationState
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 二级页浮层的手势边界，经真实 HomeRoute + 真实 HomeViewModel（哑依赖、真 Flow）。
 *
 * 命中测试事实：二级页容器只有绘制类修饰符，标题栏与页脚里没有可点子节点的位置在命中测试中是「透明」的；
 * 正文滚动容器自带滚动手势，天然不透明。所以穿透只可能发生在标题栏与页脚的留白处，
 * 路由层的空 pointerInput 正是补在这两处。每个不穿透断言都先用「同一坐标、无浮层时能点中下层」做对照，
 * 否则「下层未被触发」恒真，证明不了任何事。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，封面之下的宫格与二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeRouteOverlayGestureTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int): String = app.getString(id)

    private lateinit var mainDispatcher: TestDispatcher

    private val selectedTheme = MutableStateFlow(ThemeId.ROSE)
    private val selectThemeCalls = mutableListOf<String>()
    private val selectTheme: SelectThemeUseCase = mockk()

    /** [HomeIntent.ToggleAssistant] 的真实下游：启动卡是否被点中，只能在这里观测。 */
    private val assistantService: AssistantServicePort = mockk()
    private var startCalls = 0

    /** ViewModel 构造函数会同步读 selectedTheme.value，所以这颗必须在构造前就配好。 */
    private val themeRepository: ThemeRepository = mockk<ThemeRepository> {
        every { selectedTheme } returns this@HomeRouteOverlayGestureTest.selectedTheme
    }

    private lateinit var viewModel: HomeViewModel

    @Before
    fun setUp() {
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        coEvery { selectTheme.invoke(any()) } answers {
            selectThemeCalls += firstArg<ThemeId>().name
            CommitResult.Success
        }
        coEvery { themeRepository.select(any()) } returns CommitResult.Success
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun mount() {
        viewModel = HomeViewModel(
            knowledge = mockk<KnowledgeRepository> {
                every { observeSnapshot() } returns flowOf(KnowledgeSnapshot())
            },
            personContext = mockk<PersonContextRepository> {
                every { selectedPerson } returns MutableStateFlow(null)
            },
            providers = mockk<ProviderRepository> {
                every { configurations } returns flowOf(ProviderSnapshot())
            },
            capture = mockk<CaptureRepository> {
                every { settings } returns flowOf(CaptureSettings())
            },
            inspiration = mockk<InspirationRepository> {
                every { state } returns flowOf(InspirationState())
            },
            usage = mockk<UsageRepository> {
                every { usage } returns flowOf(UsageSummary())
                every { weeklySummary() } returns flowOf(WeeklySummary())
                every { entries(any()) } returns flowOf(emptyList())
            },
            themeRepository = themeRepository,
            selectTheme = selectTheme,
            assistantService = assistantService.also {
                every { it.windowState } returns MutableStateFlow(AssistantWindowState.STOPPED)
                // 悬浮窗权限给足：否则 ToggleAssistant 走不到 start()，「启动卡没被点中」会恒真
                every { it.permissions } returns MutableStateFlow(PermissionSnapshot(overlayGranted = true))
                every { it.refreshPermissions() } returns Unit
                every { it.start() } answers { startCalls += 1; true }
            },
            captureRuntime = mockk<CaptureRuntimePort> {
                every { diagnostics() } returns CaptureRuntimeDiagnostics()
            }
        )
        rule.setContent { LoveBrainTheme { HomeRoute(viewModel = viewModel) } }
        rule.waitForIdle()
    }

    /** viewModelScope 跑在 Main 上；StandardTestDispatcher 不自己出队，点击后必须手动推进。 */
    private fun drainViewModelJobs() {
        mainDispatcher.scheduler.advanceUntilIdle()
        rule.waitForIdle()
    }

    private fun boundsOf(tag: String): Rect =
        rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** 二级页正文滚动容器：全树唯一一个不贴顶的纵向滚动节点（另一个是概览自己的）。 */
    private fun overlayScrollBounds(): Rect =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .single { it.top > 0f }

    /** 在二级页容器的局部坐标系里点击；容器与根 Box 同为 fillMaxSize 且原点重合，root 坐标可直接用。 */
    private fun tapOverlayAt(point: Offset) {
        rule.onNodeWithTag(HomeTags.SUBPAGE).performTouchInput { click(point) }
        drainViewModelJobs()
    }

    private fun currentPage(): HomePage = viewModel.uiState.value.page

    @Test
    fun `sub page stays interactive and its own clicks are not swallowed by the overlay root`() {
        mount()

        // 走真实用户路径进入主题页：点概览右上角的主题钮
        rule.onNodeWithContentDescription(text(R.string.home7_change_theme)).performClick()
        drainViewModelJobs()
        rule.onNodeWithTag(HomeTags.SUBPAGE).assertIsDisplayed()

        // 浮层根节点的空 pointerInput 只挡穿透，不能吞掉子页自己的点击：点一张主题卡应落到 SelectTheme
        val greenIndex = ThemeId.entries.indexOf(ThemeId.GREEN)
        rule.onAllNodesWithTag(HomeTags.THEME_OPTION)[greenIndex].performClick()
        drainViewModelJobs()
        assertEquals(listOf("GREEN"), selectThemeCalls)

        // 关掉浮层，取下层启动卡的几何
        rule.onNodeWithContentDescription(text(R.string.home7_page_close)).performClick()
        drainViewModelJobs()
        rule.onNodeWithTag(HomeTags.SUBPAGE).assertDoesNotExist()
        val launch = boundsOf(HomeTags.LAUNCH_CARD)

        // 对照：无浮层时点启动卡必须触发 ToggleAssistant → start()，否则后面「启动卡没被点中」恒真
        val startAfterControl = startCalls + 1
        rule.onNodeWithTag(HomeTags.LAUNCH_CARD).performClick()
        drainViewModelJobs()
        assertEquals("对照组：无浮层时启动卡必须可点", startAfterControl, startCalls)

        // 再进主题页，找正落在启动卡范围内的卡片间隙：该处是浮层正文滚动容器的留白，没有可点子节点
        rule.onNodeWithContentDescription(text(R.string.home7_change_theme)).performClick()
        drainViewModelJobs()
        val cards = rule.onAllNodesWithTag(HomeTags.THEME_OPTION, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
        // 前提：确实存在一个落在启动卡范围内的卡片间隙，否则下面的点击证明不了任何事
        val gap = cards.zipWithNext().map { (a, b) -> a.bottom to b.top }
            .single { (top, bottom) -> top > launch.top && bottom < launch.bottom }
        val blank = Offset(launch.center.x, (gap.first + gap.second) / 2f)

        // 前提：同一坐标此刻在浮层里，且落在正文滚动容器内（不在标题栏/页脚）
        assertTrue(
            "夹具前提：卡片间隙须落在二级页正文滚动区内",
            overlayScrollBounds().contains(blank)
        )

        tapOverlayAt(blank)
        assertEquals("卡片间隙的点击不得穿透到下层启动卡", startAfterControl, startCalls)
    }

    @Test
    fun `blank header area does not fall through to the page underneath`() {
        mount()

        // 坐标定在「下层主题钮 ∩ 浮层标题栏」这条重叠带的中心：既压着下层可点节点，又落在浮层没有可点子节点的留白里。
        // Why 不能取主题钮中心：它多半在浮层滚动容器后面，那里本来就不透明，点上去证明不了拦截层的作用。
        // 浮层标题栏高 57dp，与下层几何无关，所以无浮层时就能算出这个坐标
        val themeButton = boundsOf(HomeTags.THEME_BUTTON)
        val headerBottom = with(app.resources.displayMetrics) { 57f * density }
        val overlap = themeButton.intersect(Rect(0f, 0f, themeButton.right, headerBottom))
        assertFalse("夹具前提：主题钮须有一部分露在浮层标题栏之下", overlap.isEmpty)
        val blank = overlap.center

        // 对照：无浮层时，对概览注入这个坐标的触摸必须打开主题页。不走 performClick——那点的是语义节点，
        // 证明不了「这个坐标能命中」，而它正是下面「没命中」要有意义的前提
        rule.onNodeWithTag(HomeTags.OVERVIEW).performTouchInput { click(blank) }
        drainViewModelJobs()
        assertEquals("对照组：无浮层时该坐标必须命中下层主题钮", HomePage.THEME, currentPage())

        // 回到概览，进入灵感页。Why 这页：标题栏留白的正下方是主题钮，一旦穿透页面会被切成主题页；
        // 而在主题页上穿透到主题钮是幂等的，看不出来
        rule.onNodeWithContentDescription(text(R.string.home7_page_close)).performClick()
        drainViewModelJobs()
        rule.onNodeWithTag(HomeTags.CARD_INSPIRATION).performClick()
        drainViewModelJobs()
        rule.onNodeWithTag(HomeTags.SUBPAGE).assertIsDisplayed()
        assertEquals(HomePage.INSPIRATION, currentPage())

        // 前提：同一坐标此刻在浮层的正文滚动区之上，即标题栏留白内
        assertTrue("夹具前提：该坐标须在二级页标题栏留白内", blank.y < overlayScrollBounds().top)

        tapOverlayAt(blank)
        assertEquals("标题栏留白的点击不得穿透到下层主题钮", HomePage.INSPIRATION, currentPage())
    }
}
