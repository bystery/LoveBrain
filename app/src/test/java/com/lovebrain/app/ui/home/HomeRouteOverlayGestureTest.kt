package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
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
import org.junit.Assert.assertNotNull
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

    /**
     * 在二级页容器上点击一个 root 坐标 [point]。
     * Why 必须减去容器自身的 topLeft：`performTouchInput` 的坐标是相对该节点 local 坐标系的，
     * 而 SUBPAGE 节点让出了顶沿（`boundsInRoot.top = SUBPAGE_TOP`），直接传 root 坐标会让实际落点整体下移，
     * 与「无浮层时同一坐标」的对照组不再同点。
     */
    private fun tapOverlayAt(point: Offset) {
        val origin = boundsOf(HomeTags.SUBPAGE).topLeft
        rule.onNodeWithTag(HomeTags.SUBPAGE).performTouchInput { click(point - origin) }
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

        // 改进人物页找「滚动区内、没有可点子节点、且正下方压着启动卡」的点。
        // Why 不在主题页找：版式照原型重排后，主题页在启动卡纵向范围内被页头与主题卡铺满，没有这样的留白；
        // 人物页是空态（只有一段居中文字），启动卡两侧有大片留白。这里验证的不变量不变——滚动容器自身拦住点击
        rule.onNodeWithTag(HomeTags.PERSON_PILL).performClick()
        drainViewModelJobs()
        assertEquals("夹具前提：人物页应已打开", HomePage.RECENT_PEOPLE, currentPage())
        val scroll = overlayScrollBounds()
        val overlapTop = maxOf(launch.top, scroll.top)
        val overlapBottom = minOf(launch.bottom, scroll.bottom)
        assertTrue(
            "夹具前提：启动卡须有一段露在二级页正文滚动区之后，否则下面的点击证明不了任何事",
            overlapBottom - overlapTop > with(app.resources.displayMetrics) { 8f * density }
        )

        // 只看「浮层内」的可点节点。Why 必须限定祖先：概览恒在组合中，其启动卡/工具条/宫格同样带 OnClick，
        // 且与浮层共用同一片坐标——不限定就会把被遮住的下层节点也算成「浮层内有东西」，扫描永远找不到留白。
        // 扫描是纯几何计算，不触发重组；用未合并树：合并会把可点容器与其子节点并成一颗，漏判子节点
        val inOverlay = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and hasAnyAncestor(hasTestTag(HomeTags.SUBPAGE))
        val clickables = rule.onAllNodes(inOverlay, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
        // 在「启动卡 ∩ 滚动区」重叠带内按 4dp 网格扫，取第一个不属于任何浮层可点节点的点。
        // Why 横向先让过圆角半径：启动卡是 37dp 圆角的胶囊，左右两端「在矩形内、却不在卡面上」，
        // 那里的点击无浮层时本来也落不到卡上；取到这种点，下面的同点对照就无法成立。
        // 纵向不让：卡高只有 90dp，缩掉两个半径就无处取点；胶囊左右两端之间整段都是直边
        val density = app.resources.displayMetrics.density
        val step = 4f * density
        val radius = HomeSpec.LAUNCH_RADIUS.value * density
        val xRange = generateSequence(launch.left + radius + step) { it + step }.takeWhile { it < launch.right - radius }
        val yRange = generateSequence(overlapTop + step) { it + step }.takeWhile { it < overlapBottom }
        val blank = xRange.flatMap { x -> yRange.map { y -> Offset(x, y) } }
            .firstOrNull { point -> clickables.none { it.contains(point) } }

        // 前提一：确实找到了这样一个点——否则该处全是可点节点，「点击不穿透」证明不了任何事
        assertNotNull(
            "夹具前提：启动卡与滚动区的重叠带内须有一处没有可点子节点（可点节点：${clickables.size} 个）",
            blank
        )

        // 前提二：该坐标确实在浮层正文滚动区内（不在标题栏/页脚）
        assertTrue("夹具前提：取点须落在二级页正文滚动区内", scroll.contains(blank!!))

        // 同点对照：关掉浮层，对概览注入「同一 root 坐标」的触摸，它必须真的能点中启动卡。
        // Why 不能沿用上面那次 performClick：那是语义点击，证明不了这个坐标命中得了；
        // 而它正是下面「没命中」要有意义的前提
        rule.onNodeWithContentDescription(text(R.string.home7_page_close)).performClick()
        drainViewModelJobs()
        rule.onNodeWithTag(HomeTags.SUBPAGE).assertDoesNotExist()
        val startBeforeControlClick = startCalls
        rule.onNodeWithTag(HomeTags.OVERVIEW).performTouchInput { click(blank) }
        drainViewModelJobs()
        assertEquals("同点对照：无浮层时该坐标必须命中启动卡", startBeforeControlClick + 1, startCalls)

        // 重开人物页，同一个坐标再点一次：这次必须被浮层拦住
        val startAfterControl = startCalls
        rule.onNodeWithTag(HomeTags.PERSON_PILL).performClick()
        drainViewModelJobs()
        assertEquals("夹具前提：人物页应已重新打开", HomePage.RECENT_PEOPLE, currentPage())

        tapOverlayAt(blank)
        assertEquals("滚动区留白的点击不得穿透到下层启动卡", startAfterControl, startCalls)
    }

    @Test
    fun `blank header area does not fall through to the page underneath`() {
        mount()

        // 坐标定在「下层主题钮 ∩ 浮层标题栏」这条重叠带的中心：既压着下层可点节点，又落在浮层没有可点子节点的留白里。
        // Why 不能取主题钮中心：它多半在浮层滚动容器后面，那里本来就不透明，点上去证明不了拦截层的作用。
        // 标题栏 = 浮层顶沿 + 57dp，与下层几何无关，所以无浮层时就能算出这个坐标。
        // 浮层顶沿取 HomeSpec.SUBPAGE_TOP（浮层露出下层封面的高度）：写死「从屏幕顶起 57dp」会在该值变动后悄悄错位
        val themeButton = boundsOf(HomeTags.THEME_BUTTON)
        val density = app.resources.displayMetrics.density
        val headerTop = HomeSpec.SUBPAGE_TOP.value * density
        val headerBottom = headerTop + HomeSpec.SUBPAGE_HEADER_HEIGHT.value * density
        val overlap = themeButton.intersect(Rect(0f, headerTop, themeButton.right, headerBottom))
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

        // 前提一：同一坐标此刻在浮层的正文滚动区之上，即标题栏留白内
        assertTrue("夹具前提：该坐标须在二级页标题栏留白内", blank.y < overlayScrollBounds().top)

        // 前提二：用实测几何复核取点时所依据的标题栏范围。取点是在无浮层时按 HomeSpec 推算的，
        // 浮层真的打开后顶沿必须与推算一致，且取点落在「实测顶沿 .. 顶沿 + 57dp」之内——否则上面的坐标是错位的
        val measuredTop = boundsOf(HomeTags.SUBPAGE).top
        assertEquals(
            "浮层顶沿应与取点时的推算一致",
            HomeSpec.SUBPAGE_TOP.value * density,
            measuredTop,
            0.5f * density
        )
        assertTrue(
            "取点须落在实测标题栏内：y=${blank.y / density}dp，标题栏 ${measuredTop / density}..${(measuredTop + HomeSpec.SUBPAGE_HEADER_HEIGHT.value * density) / density}dp",
            blank.y >= measuredTop && blank.y < measuredTop + HomeSpec.SUBPAGE_HEADER_HEIGHT.value * density
        )

        tapOverlayAt(blank)
        assertEquals("标题栏留白的点击不得穿透到下层主题钮", HomePage.INSPIRATION, currentPage())
    }
}
