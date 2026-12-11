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

    private fun mount(people: List<PersonSummary> = emptyList()) {
        repository = FakeKnowledgeRepository(people)
        knowledgeVm = KnowledgeViewModel(
            repository = repository,
            savePerson = SavePersonUseCase(repository),
            personContext = personContext(),
            candidates = FakeReplyCandidateRepository(),
            backgroundCoordinator = backgroundCoordinator(),
            archive = mockk<KnowledgeArchivePort>(),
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

    private fun assertUnlocked() {
        assertFalse("hasOpenModal 必须为假", knowledgeVm.uiState.value.hasOpenModal)
        assertFalse("底栏必须处于解锁态", shellVm.uiState.value.navigationBlocked)
    }

    private fun openDetailOf(id: String) {
        rule.onNodeWithTag(KnowledgeTags.PERSON_CARD).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertIsDisplayed()
        assertEquals(PersonId(id), (knowledgeVm.uiState.value.screen as com.lovebrain.app.feature.knowledge.KnowledgeScreenState.Detail).id)
    }

    // ———————————————— 对照组 ————————————————

    @Test
    fun `control - without any drawer the bottom bar switches route and comes back`() {
        mount()
        assertUnlocked()
        assertTrue("默认首屏是知识库", shellVm.uiState.value.route is AppRoute.Knowledge)

        tapTab("首页")
        assertEquals("对照组：无抽屉时点底栏必须切页", AppRoute.Home, shellVm.uiState.value.route)

        tapTab("知识库")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
        assertUnlocked()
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

        assertUnlocked()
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
        assertUnlocked()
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

    // ———————————————— 详情页抽屉 ————————————————

    @Test
    fun `manage drawer locks the bar and the scrim unlocks it`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")
        assertUnlocked()

        rule.onNodeWithContentDescription("人物管理").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.MANAGE_SHEET).assertIsDisplayed()
        assertLocked()
        tapTab("我的")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)

        tapScrim()
        rule.onNodeWithTag(KnowledgeTags.MANAGE_SHEET).assertDoesNotExist()
        assertUnlocked()
        // 仍在详情页：关抽屉不等于返回
        assertTrue(knowledgeVm.uiState.value.screen is com.lovebrain.app.feature.knowledge.KnowledgeScreenState.Detail)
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
        assertUnlocked()
        tapTab("我的")
        assertEquals("放弃编辑后底栏必须真的能用", AppRoute.Profile, shellVm.uiState.value.route)
    }

    @Test
    fun `content editor locks the bar and saving unlocks it`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithTag("${KnowledgeTags.CARD_EDIT}人格观察").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).assertIsDisplayed()
        assertLocked()
        tapTab("首页")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)

        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR_SAVE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).assertDoesNotExist()
        assertUnlocked()
    }

    @Test
    fun `supplement drawer locks the bar and the back gesture closes only the drawer`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_OPEN).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertIsDisplayed()
        assertLocked()

        // 返回键优先级：有抽屉时先关抽屉，不能退回列表
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()

        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertDoesNotExist()
        assertTrue("返回必须只关抽屉，人还在详情页", knowledgeVm.uiState.value.screen is com.lovebrain.app.feature.knowledge.KnowledgeScreenState.Detail)
        assertUnlocked()
    }

    @Test
    fun `asset picker sits above the editor, applies the value and keeps the rest of the draft`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        // 从详情展牌进来：编辑抽屉与图鉴选择器同时打开，锁必须只有一份状态且为真
        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()
        assertLocked()

        // 选择器是后组合的，必须真的在最上层可点——否则用户看得见却点不着
        rule.onNodeWithTag("${KnowledgeTags.ASSET_OPTION}INTJ").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertDoesNotExist()
        // 选值回写草稿，且没有把编辑抽屉关掉：用户还要继续填别的
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()
        val draft = (knowledgeVm.uiState.value.editor as com.lovebrain.app.feature.knowledge.EditorState.Editing).draft
        assertEquals("INTJ", draft.mbti)
        assertEquals("小鹿", draft.name)
        assertLocked()

        // 选过的值只是草稿：此时关编辑器属于「有未保存修改」，必须走脏检查而不是悄悄关掉
        rule.onNodeWithContentDescription("关闭编辑").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DISCARD_CONFIRM).assertIsDisplayed()
        assertLocked()

        rule.onNodeWithText("放弃修改").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertUnlocked()
        // 放弃就是放弃：刚选的 MBTI 不能落库
        assertNull(repository.currentDetail(PersonId("p1"))?.summary?.mbti)
    }

    @Test
    fun `picking a value from the cover badge and saving persists it and unlocks the bar`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performClick()
        drain()
        rule.onNodeWithTag("${KnowledgeTags.ASSET_OPTION}INTJ").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SAVE).performClick()
        drain()

        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertEquals("INTJ", repository.currentDetail(PersonId("p1"))?.summary?.mbti)
        assertUnlocked()
    }

    @Test
    fun `a tap on the drawer itself never falls through to the content underneath`() {
        mount(listOf(person("p1")))
        openDetailOf("p1")

        // 对照：无抽屉时，对展牌注入一次真实触摸必须弹出图鉴。
        // 不用 performClick——那点的是语义节点，证明不了「这个坐标能命中」，而它正是下面「没命中」要有意义的前提
        val badge = rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performTouchInput { click(center) }
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()

        // 关掉图鉴只留编辑抽屉：此时展牌就在抽屉正下方
        rule.onNodeWithContentDescription("关闭图鉴").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertDoesNotExist()
        val sheet = rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).fetchSemanticsNode().boundsInRoot
        assertTrue("夹具前提：展牌必须有一段被编辑抽屉盖住", sheet.top < badge.bottom && badge.top < sheet.bottom)

        // 点编辑抽屉自己的留白（紧贴抽屉顶边）：若穿透，下层的展牌会再次弹出图鉴
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).performTouchInput { click(Offset(width / 2f, 2f)) }
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertDoesNotExist()
        assertLocked()
    }
}
