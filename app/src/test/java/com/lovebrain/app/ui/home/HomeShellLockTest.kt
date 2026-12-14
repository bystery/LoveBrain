package com.lovebrain.app.ui.home

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.InspirationState
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.model.WeeklySummary
import com.lovebrain.app.ui.knowledge.FakeKnowledgeRepository
import com.lovebrain.app.ui.knowledge.FakeReplyCandidateRepository
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 首页悬浮窗权限引导抽屉对底栏的锁，经真实 `AppShellScreen` + 真实三个 ViewModel 验证（审计问题 4）。
 *
 * 修复前 `AppShellScreen` 的 `modalOpen` 只看知识库与我的页，首页弹层打开时底栏照常能切 Tab；
 * 三个页面的模态必须是同一把尺。授权返回后抽屉自消、锁自行解开，不得留下一条锁死的底栏。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeShellLockTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private lateinit var mainDispatcher: TestDispatcher
    private lateinit var shellVm: AppShellViewModel
    private lateinit var homeVm: HomeViewModel

    /** 系统权限的可变真源：用例直接推值，模拟「去系统设置授权后返回本页」。 */
    private val permissions: MutableStateFlow<PermissionSnapshot> = MutableStateFlow(PermissionSnapshot())

    @Before
    fun setUp() {
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        permissions.value = PermissionSnapshot()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun mount() {
        val repository = FakeKnowledgeRepository()
        val theme = mockk<ThemeRepository> {
            every { selectedTheme } returns MutableStateFlow(ThemeId.GREEN)
            coEvery { select(any()) } returns CommitResult.Success
        }
        val selectTheme: SelectThemeUseCase = mockk()
        coEvery { selectTheme.invoke(any()) } returns CommitResult.Success
        val personContext = mockk<PersonContextRepository> {
            every { selectedPerson } returns MutableStateFlow(null)
            coEvery { remember(any()) } returns CommitResult.Success
        }
        homeVm = HomeViewModel(
            knowledge = repository,
            personContext = personContext,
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
            themeRepository = theme,
            selectTheme = selectTheme,
            assistantService = mockk<AssistantServicePort> {
                every { windowState } returns MutableStateFlow(AssistantWindowState.STOPPED)
                every { permissions } returns this@HomeShellLockTest.permissions
                every { refreshPermissions() } returns Unit
                every { start() } returns true
            },
            captureRuntime = mockk<CaptureRuntimePort> { every { diagnostics() } returns CaptureRuntimeDiagnostics() }
        )
        shellVm = AppShellViewModel(themeRepository = theme, selectTheme = selectTheme, personContext = personContext)
        val knowledgeVm = KnowledgeViewModel(
            repository = repository,
            savePerson = SavePersonUseCase(repository),
            personContext = personContext,
            candidates = FakeReplyCandidateRepository(),
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            archive = mockk<KnowledgeArchivePort>(),
            profile = mockk<ProfileRepository> { every { observeProfile() } returns flowOf(UserProfile()) },
            appScope = kotlinx.coroutines.MainScope()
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

    private fun drain() {
        mainDispatcher.scheduler.advanceUntilIdle()
        rule.waitForIdle()
    }

    private fun tapTab(label: String) {
        rule.onNodeWithText(label).performClick()
        drain()
    }

    /** 走真实用户路径：进首页 → 点启动卡（无悬浮窗权限 → 弹引导抽屉）。 */
    private fun openPermissionSheet() {
        tapTab("首页")
        assertEquals(AppRoute.Home, shellVm.uiState.value.route)
        rule.onNodeWithTag(HomeTags.LAUNCH_CARD).performClick()
        drain()
        rule.onNodeWithTag(HomeTags.PERMISSION_SHEET).assertIsDisplayed()
    }

    private fun assertLocked() {
        assertTrue("hasOpenModal 必须为真", homeVm.uiState.value.hasOpenModal)
        assertTrue("底栏必须处于锁定态", shellVm.uiState.value.navigationBlocked)
    }

    private fun assertUnlocked() {
        assertFalse("hasOpenModal 必须为假", homeVm.uiState.value.hasOpenModal)
        assertFalse("底栏必须处于解锁态", shellVm.uiState.value.navigationBlocked)
    }

    // ———————————————— 对照组 ————————————————

    @Test
    fun `control - without the sheet the bottom bar switches to home and comes back`() {
        mount()
        assertEquals("默认首屏是首页", AppRoute.Home, shellVm.uiState.value.route)
        assertUnlocked()

        tapTab("知识库")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
        tapTab("首页")
        assertEquals("对照组：无弹层时点底栏必须切页", AppRoute.Home, shellVm.uiState.value.route)

        tapTab("知识库")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
        assertUnlocked()
    }

    // ———————————————— 弹层锁定 ————————————————

    @Test
    fun `the overlay permission sheet locks the bottom bar and tapping a tab does not switch route`() {
        mount()
        openPermissionSheet()
        assertLocked()
        // 底栏必须仍然可见（只禁用点击，绝不隐藏）
        rule.onNodeWithText("知识库").assertIsDisplayed()

        tapTab("知识库")
        assertTrue("弹层打开时点底栏不得切页", shellVm.uiState.value.route is AppRoute.Home)
        tapTab("我的")
        assertTrue(shellVm.uiState.value.route is AppRoute.Home)
    }

    @Test
    fun `closing the sheet by its close button unlocks the bar and the bar really works again`() {
        mount()
        openPermissionSheet()
        assertLocked()

        // 关闭钮在抽屉标题行右侧：按「无障碍名 + 祖先是抽屉」定位，不依赖树的枚举顺序
        val closeLabel = app.getString(R.string.home7_page_close)
        val closeButton = hasContentDescription(closeLabel) and hasAnyAncestor(hasTestTag(HomeTags.PERMISSION_SHEET))
        rule.onNode(closeButton).performClick()
        drain()
        rule.onNodeWithTag(HomeTags.PERMISSION_SHEET).assertDoesNotExist()
        assertUnlocked()

        // 不只是状态位归零：底栏必须真的重新能切页
        tapTab("知识库")
        assertTrue(shellVm.uiState.value.route is AppRoute.Knowledge)
    }

    @Test
    fun `granting the permission while the sheet is open dismisses it and unlocks the bar by itself`() {
        mount()
        openPermissionSheet()
        assertLocked()

        // 去系统设置授权后返回本页：onResume → RefreshPermissions，权限流变 true
        permissions.value = PermissionSnapshot(overlayGranted = true)
        homeVm.dispatch(HomeIntent.RefreshPermissions)
        drain()

        rule.onNodeWithTag(HomeTags.PERMISSION_SHEET).assertDoesNotExist()
        assertUnlocked()
        // 锁必须真的解开：否则用户授权回来面对的是一条点不动的底栏
        tapTab("我的")
        assertTrue("授权返回后底栏必须恢复可用", shellVm.uiState.value.route is AppRoute.Profile)
    }
}
