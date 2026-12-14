package com.lovebrain.app.ui.knowledge

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.model.WeeklySummary
import com.lovebrain.app.ui.home.HomeTags
import com.lovebrain.app.ui.shell.AppShellScreen
import com.lovebrain.app.viewmodel.AppShellViewModel
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 知识库各抽屉对底栏的锁，经真实 `AppShellScreen` + 真实 `AppShellViewModel` + 真实 `KnowledgeViewModel` 验证。
 *
 * 底栏锁是三层协作的结果：`hasOpenModal` → `SetNavigationBlocked` → 底栏 `clickable(enabled)`。
 * 任何一层换成 mock 都证明不了锁真的生效，也证明不了「关抽屉后一定解锁」。
 *
 * 人物详情是二级页但不是模态：没有抽屉时底栏必须可切，切走的三个目的地由「详情页底栏」一组用例守住。
 *
 * 每个锁断言都先做对照组：无抽屉时点同一个底栏按钮必须能切页，否则「点了没切」恒真。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class KnowledgeShellLockTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private lateinit var mainDispatcher: TestDispatcher
    private lateinit var repository: FakeKnowledgeRepository
    private lateinit var knowledgeVm: KnowledgeViewModel
    private lateinit var shellVm: AppShellViewModel

    @Before
    fun setUp() {
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun person(id: String) = PersonSummary(id = PersonId(id), name = "小鹿", bio = "安静")

    private fun personContext() = mockk<PersonContextRepository> {
        every { selectedPerson } returns MutableStateFlow(null)
        coEvery { remember(any()) } returns CommitResult.Success
    }

    private fun themeRepository() = mockk<ThemeRepository> {
        every { selectedTheme } returns MutableStateFlow(ThemeId.GREEN)
        coEvery { select(any()) } returns CommitResult.Success
    }

    private fun selectTheme(): SelectThemeUseCase = mockk<SelectThemeUseCase>().also {
        coEvery { it.invoke(any()) } returns CommitResult.Success
    }

    /** 保存补充互动后会被触发的后台任务；本轮不验证它的行为，只需要它不抛异常。 */
    private fun backgroundCoordinator(): BackgroundKnowledgeCoordinator =
        mockk<BackgroundKnowledgeCoordinator>(relaxed = true)

    private fun mount(people: List<PersonSummary> = emptyList(), openKnowledge: Boolean = true) {
        repository = FakeKnowledgeRepository(people)
        knowledgeVm = KnowledgeViewModel(
            repository = repository,
            savePerson = SavePersonUseCase(repository),
            personContext = personContext(),
            candidates = FakeReplyCandidateRepository(),
            backgroundCoordinator = backgroundCoordinator(),
            archive = mockk<KnowledgeArchivePort>(),
            profile = mockk<ProfileRepository> {
                every { observeProfile() } returns MutableStateFlow(UserProfile())
            },
            appScope = kotlinx.coroutines.MainScope()
        )
        shellVm = AppShellViewModel(
            themeRepository = themeRepository(),
            selectTheme = selectTheme(),
            personContext = personContext()
        )
        val homeVm = HomeViewModel(
            knowledge = repository,
            personContext = personContext(),
            providers = mockk<ProviderRepository> { every { configurations } returns flowOf(ProviderSnapshot()) },
            capture = object : CaptureRepository {
                override val settings: Flow<CaptureSettings> = flowOf(CaptureSettings())
                override suspend fun save(settings: CaptureSettings) = CommitResult.Success
            },
            inspiration = mockk<InspirationRepository> { every { state } returns flowOf(InspirationState()) },
            usage = mockk<UsageRepository> {
                every { usage } returns flowOf(UsageSummary())
                every { weeklySummary() } returns flowOf(WeeklySummary())
                every { entries(any()) } returns flowOf(emptyList())
            },
            themeRepository = themeRepository(),
            selectTheme = selectTheme(),
            assistantService = mockk<AssistantServicePort> {
                every { windowState } returns MutableStateFlow(AssistantWindowState.STOPPED)
                every { permissions } returns MutableStateFlow(PermissionSnapshot())
                every { refreshPermissions() } returns Unit
            },
            captureRuntime = mockk<CaptureRuntimePort> { every { diagnostics() } returns CaptureRuntimeDiagnostics() }
        )
        val profileVm = ProfileViewModel(mockk<ProfileRepository> {
            every { observeProfile() } returns flowOf(UserProfile())
            coEvery { getProfile() } returns UserProfile()
            coEvery { saveProfile(any()) } returns CommitResult.Success
        })
        val media = mockk<PrivateMediaStorePort>(relaxed = true)
        rule.setContent {
            val shellState by shellVm.uiState.collectAsState()
            CompositionLocalProvider(LocalPrivateMediaStore provides media) {
                LoveBrainTheme {
                    AppShellScreen(
                        shellState = shellState,
                        onShellIntent = shellVm::dispatch,
                        homeVm = homeVm,
                        knowledgeVm = knowledgeVm,
                        profileVm = profileVm
                    )
                }
            }
        }
        drain()
        if (openKnowledge) tapTab("知识库")
    }

    /** viewModelScope 跑在 Main 上；StandardTestDispatcher 不自己出队，操作后必须手动推进。 */
    private fun drain() {
        mainDispatcher.scheduler.advanceUntilIdle()
        rule.waitForIdle()
    }

    private fun tapTab(label: String) {
        rule.onNodeWithText(label).performClick()
        drain()
    }

    /**
     * 点遮罩本身。抽屉只占屏幕下半部分，而遮罩是全屏的：点节点中心会落在抽屉身上，
     * 所以必须点抽屉之外的区域（屏幕左上角）。
     */
    private fun tapScrim() {
        rule.onNodeWithTag(KnowledgeTags.SCRIM).performTouchInput { click(Offset(8f, 8f)) }
        drain()
    }

    private fun assertLocked() {
        assertTrue("hasOpenModal 必须为真", knowledgeVm.uiState.value.hasOpenModal)
        assertTrue("底栏必须处于锁定态", shellVm.uiState.value.navigationBlocked)
    }

    /** 无抽屉即无锁：详情页也不例外，锁只属于模态抽屉。 */
    private fun assertDrawerClosed() {
        assertFalse("hasOpenModal 必须为假", knowledgeVm.uiState.value.hasOpenModal)
        assertFalse("无抽屉时底栏不得锁定（人物详情也不例外）", shellVm.uiState.value.navigationBlocked)
    }

    private fun inDetail(): Boolean =
        knowledgeVm.uiState.value.screen is com.lovebrain.app.feature.knowledge.KnowledgeScreenState.Detail

    private fun openDetailOf(id: String) {
        rule.onNodeWithTag(KnowledgeTags.PERSON_CARD).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertIsDisplayed()
        assertEquals(PersonId(id), (knowledgeVm.uiState.value.screen as com.lovebrain.app.feature.knowledge.KnowledgeScreenState.Detail).id)
    }

    // ———————————————— 对照组 ————————————————

    @Test
    fun `control - without any drawer the bottom bar switches route and comes back`() {
        mount(openKnowledge = false)
        assertDrawerClosed()
        assertEquals("默认首屏是首页", AppRoute.Home, shellVm.uiState.value.route)

        tapTab("知识库")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()
        assertEquals(AppRoute.Home, shellVm.uiState.value.route)
        assertDrawerClosed()
    }

    // ———————————————— 路由回传与重建 ————————————————

    /**
     * 首页带人物进入知识库 → 详情返回列表：主壳 personId 必须清空、底栏锁必须解除；
     * 壳层重建后的 effect 只以 route 为输入，此时不会再次 OpenPerson。
     */
    @Test
    fun `returning from the detail clears the routed person and unlocks the bar`() {
        mount(listOf(person("p1")), openKnowledge = false)
        val personId = PersonId("p1")

        shellVm.dispatch(AppIntent.OpenKnowledgeFromHome(personId))
        drain()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertIsDisplayed()
        assertEquals(AppRoute.Knowledge(personId), shellVm.uiState.value.route)

        rule.onNodeWithTag("${KnowledgeTags.TAB_CHIP}RECORD").performClick()
        drain()
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()

        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
        assertEquals("返回列表后主壳必须清空 personId", AppRoute.Knowledge(null), shellVm.uiState.value.route)
        assertNull("重建的壳层 effect 不会携带旧人物", (shellVm.uiState.value.route as AppRoute.Knowledge).personId)
        assertFalse("返回列表后底栏锁必须解除", shellVm.uiState.value.navigationBlocked)

        // 锁必须真的解开：底栏要能切走
        tapTab("我的")
        assertEquals(AppRoute.Profile, shellVm.uiState.value.route)
    }

    // ———————————————— 列表页抽屉 ————————————————

    @Test
    fun `transfer drawer locks the bar and tapping a tab does not switch route`() {
        mount()
        rule.onNodeWithTag(KnowledgeTags.OPEN_TRANSFER).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.TRANSFER_SHEET).assertIsDisplayed()

        assertLocked()
        // 底栏必须仍然可见（只禁用点击，绝不隐藏）
        rule.onNodeWithText("首页").assertIsDisplayed()
        tapTab("首页")
        assertTrue("抽屉打开时点底栏不得切页", shellVm.uiState.value.route is AppRoute.Knowledge)
    }

    @Test
    fun `closing the transfer drawer with the close button unlocks the bar`() {
        mount()
        rule.onNodeWithTag(KnowledgeTags.OPEN_TRANSFER).performClick()
        drain()
        assertLocked()

        rule.onNodeWithContentDescription("关闭").performClick()
        drain()

        assertDrawerClosed()
        // 不只是状态位归零：底栏必须真的重新能切页
        tapTab("首页")
        assertEquals(AppRoute.Home, shellVm.uiState.value.route)
    }

    @Test
    fun `tapping the scrim closes the drawer and unlocks the bar`() {
        mount()
        rule.onNodeWithTag(KnowledgeTags.OPEN_TRANSFER).performClick()
        drain()
        assertLocked()

        tapScrim()

        rule.onNodeWithTag(KnowledgeTags.TRANSFER_SHEET).assertDoesNotExist()
        assertDrawerClosed()
    }

    @Test
    fun `empty library still exposes the import and export entry`() {
        mount()
        // 首次装机、人物全删之后的用户只能靠它恢复备份：空态下顶栏必须在
        rule.onNodeWithTag(KnowledgeTags.EMPTY_STATE).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.OPEN_TRANSFER).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.ADD_PERSON).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.EMPTY_ADD_PERSON).assertIsDisplayed()
    }

    // ———————————————— 详情页底栏 ————————————————

    /**
     * 需求 P0-2：进入二级知识库后，底部三个区域必须都能点。
     * 三条用例各自从「人物详情」出发，分别验证「首页」「知识库」「我的」，互不依赖执行顺序。
     */

    @Test
    fun `inside the detail tapping home returns to the list and switches to home`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")
        assertDrawerClosed()
        assertTrue("夹具前提：必须停在人物详情", inDetail())

        tapTab("首页")

        assertEquals(AppRoute.Home, shellVm.uiState.value.route)
        assertFalse("切走后屏态必须回到列表，不得残留在旧人物", inDetail())
        rule.onNodeWithTag(HomeTags.OVERVIEW).assertIsDisplayed()
    }

    @Test
    fun `inside the detail tapping knowledge returns to the list`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        tapTab("知识库")

        assertTrue("点当前 Tab 只回列表，不换目的地", shellVm.uiState.value.route is AppRoute.Knowledge)
        assertEquals("回到列表后主壳必须清空 personId", AppRoute.Knowledge(null), shellVm.uiState.value.route)
        assertFalse(inDetail())
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertDoesNotExist()
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
        // 回列表后底栏照常可切：没有留下任何锁
        tapTab("首页")
        assertEquals(AppRoute.Home, shellVm.uiState.value.route)
    }

    @Test
    fun `inside the detail tapping profile returns to the list and switches to profile`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        tapTab("我的")

        assertEquals(AppRoute.Profile, shellVm.uiState.value.route)
        assertFalse("切走后屏态必须回到列表，不得残留在旧人物", inDetail())
        rule.onNodeWithTag("profile_route").assertIsDisplayed()
    }

    @Test
    fun `coming back to knowledge after switching away lands on the list not the old detail`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        tapTab("我的")
        assertEquals(AppRoute.Profile, shellVm.uiState.value.route)
        tapTab("知识库")

        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
        assertNull("路由不得携带旧人物", (shellVm.uiState.value.route as AppRoute.Knowledge).personId)
        assertFalse("回到知识库必须停在列表", inDetail())
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertDoesNotExist()
    }

    @Test
    fun `leaving knowledge by a non-bar navigation also resets the detail screen`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        // 悬浮窗「供应商设置」走的就是这条路径：不经底栏，直接 Navigate(Home)
        shellVm.dispatch(AppIntent.Navigate(AppRoute.Home))
        drain()

        assertEquals(AppRoute.Home, shellVm.uiState.value.route)
        assertFalse("非底栏切走时屏态同样必须归位", inDetail())

        // 首页「去知识库列表」要的是列表，不能被残留的旧人物详情顶掉
        shellVm.dispatch(AppIntent.OpenKnowledgeFromHome(null))
        drain()
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertDoesNotExist()
    }

    @Test
    fun `tapping the active knowledge tab on the list does nothing`() {
        mount(listOf(person("p1")))
        assertDrawerClosed()

        // 对照：重选回调只在人物详情下生效，列表页点「知识库」不得产生任何副作用
        tapTab("知识库")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
        assertFalse(inDetail())
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
    }

    @Test
    fun `back inside the detail still returns to the list`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()

        assertFalse("解锁底栏不得改变返回键：详情页返回仍是回列表", inDetail())
        assertTrue("回列表不得顺带切走目的地", shellVm.uiState.value.route is AppRoute.Knowledge)
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
    }

    // ———————————————— 详情页抽屉 ————————————————

    @Test
    fun `dismissing the manage drawer unlocks the bar even inside the detail`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")
        assertDrawerClosed()

        rule.onNodeWithContentDescription("人物管理").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.MANAGE_SHEET).assertIsDisplayed()
        assertLocked()
        tapTab("我的")
        assertTrue("抽屉打开时点底栏不得切页", shellVm.uiState.value.route is AppRoute.Knowledge)

        tapScrim()
        rule.onNodeWithTag(KnowledgeTags.MANAGE_SHEET).assertDoesNotExist()
        assertDrawerClosed()
        assertTrue("关抽屉只收抽屉，人还在详情页", inDetail())
        // 解锁必须是真的：关抽屉后底栏立刻能切走
        tapTab("我的")
        assertEquals(AppRoute.Profile, shellVm.uiState.value.route)
    }

    @Test
    fun `manage then edit then discard never dead-locks the bar`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithContentDescription("人物管理").performClick()
        drain()
        assertLocked()

        // 管理抽屉换成编辑抽屉：锁必须全程不断
        rule.onNodeWithText("编辑人物").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.MANAGE_SHEET).assertDoesNotExist()
        assertLocked()

        // 没改动：直接关，不该弹脏检查
        rule.onNodeWithContentDescription("关闭编辑").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertDrawerClosed()
        tapTab("我的")
        assertEquals("放弃编辑后底栏必须真的能用", AppRoute.Profile, shellVm.uiState.value.route)
    }

    @Test
    fun `saving closes the content editor and unlocks the bar inside the detail`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithTag("${KnowledgeTags.CARD_EDIT}人格观察").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).assertIsDisplayed()
        assertLocked()
        tapTab("首页")
        assertTrue("抽屉打开时点底栏不得切页", shellVm.uiState.value.route is AppRoute.Knowledge)

        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR_SAVE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).assertDoesNotExist()
        assertDrawerClosed()
        assertTrue("保存只收编辑器，人还在详情页", inDetail())
        tapTab("首页")
        assertEquals("保存后底栏必须真的能用", AppRoute.Home, shellVm.uiState.value.route)
    }

    @Test
    fun `supplement drawer locks the bar and the back gesture closes only the drawer`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")
        rule.onNodeWithTag("${KnowledgeTags.TAB_CHIP}RECORD").performClick()
        drain()

        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_OPEN).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertIsDisplayed()
        assertLocked()

        // 返回键优先级：有抽屉时先关抽屉，不能退回列表
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()

        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertDoesNotExist()
        assertTrue("返回必须只关抽屉，人还在详情页", knowledgeVm.uiState.value.screen is com.lovebrain.app.feature.knowledge.KnowledgeScreenState.Detail)
        assertDrawerClosed()
    }

    @Test
    fun `cover asset picker opens directly without editor, locks the bar, and dismissing saves nothing`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertLocked()

        rule.onNodeWithContentDescription("关闭图鉴").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertDoesNotExist()
        assertNull(repository.currentDetail(PersonId("p1"))?.summary?.mbti)
        assertDrawerClosed()
    }

    @Test
    fun `picking a value from the cover badge persists immediately and closes the picker`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()
        assertLocked()

        rule.onNodeWithTag("${KnowledgeTags.ASSET_OPTION}INTJ").performClick()
        drain()

        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertDoesNotExist()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertEquals("INTJ", repository.currentDetail(PersonId("p1"))?.summary?.mbti)
        assertDrawerClosed()
    }

    @Test
    fun `a tap on the drawer itself never falls through to the content underneath`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        val badge = rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performTouchInput { click(center) }
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()

        val sheet = rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).fetchSemanticsNode().boundsInRoot
        assertTrue("夹具前提：图鉴面板必须盖住下方展牌", sheet.top < badge.bottom && badge.top < sheet.bottom)

        // 点图鉴面板顶部留白（握手条区）：若穿透，下层按钮或遮罩会被误触
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).performTouchInput { click(Offset(width / 2f, 2f)) }
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()
        assertLocked()
    }
}
