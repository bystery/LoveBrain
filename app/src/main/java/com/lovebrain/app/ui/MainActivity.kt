package com.lovebrain.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.shell.AppEffect
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.ui.shell.AppShellScreen
import com.lovebrain.app.ui.shell.SHELL_CONSUMES_STATUS_BAR
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.viewmodel.AppShellViewModel
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.android.ext.android.inject
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * LoveBrain v1.5 单主入口 Activity（替代旧 SetupActivity / KnowledgeBaseActivity / KbEditActivity）。
 * 保持 FLAG_SECURE 防聊天与画像截屏泄漏。
 */
class MainActivity : ComponentActivity() {

    private val shellVm: AppShellViewModel by viewModel()
    private val homeVm: HomeViewModel by viewModel()
    private val knowledgeVm: KnowledgeViewModel by viewModel()
    private val profileVm: ProfileViewModel by viewModel()
    private val privateMedia: PrivateMediaStorePort by inject()
    private val openProviders = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Why: 必须在 super.onCreate 前启用，首帧即沉浸，避免状态栏/导航栏先黑后透的跳变。
        //      首屏为知识库（纸色顶），故初始取浅色外观；之后图标明暗见下方 DisposableEffect 与
        //      SHELL_CONSUMES_STATUS_BAR 的交接条件。导航栏始终浅色系（纸色底栏），三键机型用浅色 scrim。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.Transparent.toArgb(), Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.light(Color.Transparent.toArgb(), EDGE_NAV_SCRIM)
        )
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        acceptNavigation(intent)

        setContent {
            val shellState by shellVm.uiState.collectAsState()
            val homeState by homeVm.uiState.collectAsState()
            val knowledgeState by knowledgeVm.uiState.collectAsState()
            val profileState by profileVm.uiState.collectAsState()
            val providersRequested by openProviders.collectAsState()
            val view = LocalView.current
            val iconsDark = systemBarIconsDark(
                route = shellState.route,
                homePage = homeState.page,
                homeModal = homeState.showOverlayPermissionSheet,
                knowledgeModal = knowledgeState.hasOpenModal,
                profileModal = profileState.hasOpenModal
            )
            // Why: SHELL_CONSUMES_STATUS_BAR 为 true 时壳层统一让出状态栏，状态栏下方恒为浅色 palette.bg，
            //      此时必须固定深色图标，否则首页封面/详情/我的页/抽屉会出现「浅底白字」撕裂。
            //
            // 交接条件（重制包 1 / 3）：把 statusBarsPadding() 从 AppShellScreen 下放到首页概览、我的页壁纸
            // 与各抽屉遮罩自身（令封面/遮罩通顶）时，须在同一提交内把 SHELL_CONSUMES_STATUS_BAR 置为 false，
            // 本处即自动切回按页判定的 systemBarIconsDark()，无需再改 MainActivity。
            val lightStatusBars = if (SHELL_CONSUMES_STATUS_BAR) true else iconsDark
            // Why: 抽屉/二级页会整体改变窗口顶色，每次状态变化后重设一次，不依赖单次 enableEdgeToEdge。
            //      底部恒为纸色底栏 + 浅色条，导航栏图标固定深色，不随状态栏联动。
            DisposableEffect(view, lightStatusBars) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = lightStatusBars
                controller.isAppearanceLightNavigationBars = true
                onDispose { }
            }
            LaunchedEffect(providersRequested, shellState.navigationBlocked) {
                if (providersRequested && !shellState.navigationBlocked) {
                    shellVm.dispatch(AppIntent.Navigate(AppRoute.Home))
                    homeVm.dispatch(HomeIntent.Open(HomePage.PROVIDERS))
                    openProviders.value = false
                }
            }

            LaunchedEffect(Unit) {
                shellVm.effects.collect { effect ->
                    when (effect) {
                        is AppEffect.ShowError ->
                            Toast.makeText(this@MainActivity, effect.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            LaunchedEffect(Unit) {
                homeVm.effects.collect { effect ->
                    when (effect) {
                        HomeEffect.RequestOverlayPermission -> openOverlaySettings()
                        HomeEffect.RequestAccessibilityPermission -> openAccessibilitySettings()
                        is HomeEffect.NavigateToKnowledge ->
                            shellVm.dispatch(AppIntent.Navigate(AppRoute.Knowledge(effect.personId)))
                        is HomeEffect.ShowMessage ->
                            Toast.makeText(this@MainActivity, effect.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }

            CompositionLocalProvider(LocalPrivateMediaStore provides privateMedia) {
                LoveBrainTheme(theme = shellState.theme) {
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
    }

    override fun onResume() {
        super.onResume()
        homeVm.dispatch(HomeIntent.RefreshPermissions)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptNavigation(intent)
    }

    private fun acceptNavigation(intent: Intent) {
        if (intent.action == ACTION_OPEN_PROVIDERS) {
            openProviders.value = true
            setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
        }
    }

    private fun openOverlaySettings() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    companion object {
        const val ACTION_OPEN_PROVIDERS = "com.lovebrain.app.OPEN_PROVIDERS"

        /** 三键导航栏机型上强制的不透明 scrim（AndroidX 推荐值 #E6FFFFFF；超出 Int 字面量范围，故由 Long 收窄）。 */
        private const val EDGE_NAV_SCRIM: Int = 0xE6FFFFFF.toInt()
    }
}

/**
 * 状态栏图标是否用深色（= 当前页顶色为浅色）。返回 false 表示顶色偏暗、图标应为浅色。
 * Why: 沉浸式下状态栏透明，图标明暗必须随当前页顶色逐屏判定，否则封面白字区会出现白图标不可见。
 *
 * 顶色偏亮（深图标）：知识库列表与详情（最终原型 05-cover-alignment.css 把 `.status` 与 `.topline`
 * 覆写为 paper 底 + dark 字，即洁净纸色顶栏）、首页二级页（纸色实底浮层）。
 * 顶色偏暗（浅图标）：首页概览封面（左侧 85% 深色遮罩 + 白字）、我的页壁纸（原型 `.status` 为白字 + 投影）、
 * 以及任意抽屉打开时的半透黑遮罩。
 *
 * 仅在 [SHELL_CONSUMES_STATUS_BAR] 为 false 时生效；为 true 时壳层让出状态栏，图标固定深色。
 */
internal fun systemBarIconsDark(
    route: AppRoute,
    homePage: HomePage,
    homeModal: Boolean,
    knowledgeModal: Boolean,
    profileModal: Boolean
): Boolean {
    // Why: 抽屉的半透黑遮罩盖住整个内容区（含状态栏区域），优先级高于下层页面本身的顶色。
    if (homeModal || knowledgeModal || profileModal) return false
    return when (route) {
        AppRoute.Home -> homePage != HomePage.OVERVIEW
        // Why: 知识库列表与详情均为纸色顶栏，一律深图标；详情封面卡是内嵌在纸色顶栏之下的。
        is AppRoute.Knowledge -> true
        AppRoute.Profile -> false
    }
}
