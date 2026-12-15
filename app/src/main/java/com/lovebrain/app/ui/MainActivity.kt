package com.lovebrain.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.lovebrain.app.R
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.shell.AppEffect
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.ui.shell.AppShellScreen
import com.lovebrain.app.ui.shell.AppShellTheme
import com.lovebrain.app.ui.shell.LoveBrainNoticeItem
import com.lovebrain.app.ui.shell.LoveBrainNoticeState
import com.lovebrain.app.ui.shell.LoveBrainNoticeTone
import com.lovebrain.app.viewmodel.AppShellViewModel
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * LoveBrain 单主入口 Activity。
 */
class MainActivity : ComponentActivity() {

    private val shellVm: AppShellViewModel by viewModel()
    private val homeVm: HomeViewModel by viewModel()
    private val knowledgeVm: KnowledgeViewModel by viewModel()
    private val profileVm: ProfileViewModel by viewModel()
    private val privateMedia: PrivateMediaStorePort by inject()
    private val openProviders = MutableStateFlow(false)
    private val pendingNoticeRes = MutableStateFlow<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // 首帧显示首页封面。页面接管后按状态栏下方的实际内容更新图标。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.light(Color.Transparent.toArgb(), EDGE_NAV_SCRIM)
        )
        super.onCreate(savedInstanceState)
        acceptNavigation(intent)

        setContent {
            val shellState by shellVm.uiState.collectAsState()
            val knowledgeState by knowledgeVm.uiState.collectAsState()
            val profileState by profileVm.uiState.collectAsState()
            val providersRequested by openProviders.collectAsState()
            var homeDarkIcons by remember { mutableStateOf(false) }
            var profileDarkIcons by remember { mutableStateOf(false) }
            val noticeState = remember { LoveBrainNoticeState() }
            val noticeHolder = remember { mutableStateOf<LoveBrainNoticeItem?>(null) }
            val showNotice = remember<(String, LoveBrainNoticeTone) -> Unit>(noticeState, noticeHolder) {
                { message: String, tone: LoveBrainNoticeTone ->
                    noticeHolder.value = noticeState.next(noticeHolder.value, message, tone)
                }
            }
            val showNeutralNotice = remember<(String) -> Unit>(showNotice) {
                { message: String -> showNotice(message, LoveBrainNoticeTone.Neutral) }
            }
            val dismissNotice = remember<(Long) -> Unit>(noticeState, noticeHolder) {
                { id: Long ->
                    noticeHolder.value = noticeState.dismissIfMatches(noticeHolder.value, id)
                }
            }
            val view = LocalView.current
            val iconsDark = systemBarIconsDark(
                route = shellState.route,
                homeDarkIcons = homeDarkIcons,
                profileDarkIcons = profileDarkIcons,
                knowledgeModal = knowledgeState.hasOpenModal,
                profileModal = profileState.hasOpenModal
            )
            // Why: 抽屉/二级页会整体改变窗口顶色，每次状态变化后重设一次，不依赖单次 enableEdgeToEdge。
            //      底部恒为纸色底栏 + 浅色条，导航栏图标固定深色，不随状态栏联动。
            DisposableEffect(view, iconsDark) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = iconsDark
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

            LaunchedEffect(noticeState, noticeHolder) {
                shellVm.effects.collect { effect ->
                    when (effect) {
                        is AppEffect.ShowError -> showNotice(effect.message, LoveBrainNoticeTone.Error)
                    }
                }
            }
            LaunchedEffect(noticeState, noticeHolder) {
                homeVm.effects.collect { effect ->
                    when (effect) {
                        HomeEffect.RequestOverlayPermission -> openOverlaySettings()
                        HomeEffect.RequestAccessibilityPermission -> openAccessibilitySettings()
                        is HomeEffect.NavigateToKnowledge ->
                            shellVm.dispatch(AppIntent.OpenKnowledgeFromHome(effect.personId))
                        HomeEffect.NavigateToKnowledgeList ->
                            shellVm.dispatch(AppIntent.OpenKnowledgeFromHome(null))
                        is HomeEffect.ShowMessage -> showNotice(effect.message, LoveBrainNoticeTone.Neutral)
                    }
                }
            }
            LaunchedEffect(pendingNoticeRes) {
                pendingNoticeRes.collect { resId ->
                    if (resId != null) {
                        showNotice(getString(resId), LoveBrainNoticeTone.Neutral)
                        pendingNoticeRes.value = null
                    }
                }
            }

            CompositionLocalProvider(LocalPrivateMediaStore provides privateMedia) {
                AppShellTheme(theme = shellState.theme) {
                    AppShellScreen(
                        shellState = shellState,
                        onShellIntent = shellVm::dispatch,
                        homeVm = homeVm,
                        knowledgeVm = knowledgeVm,
                        profileVm = profileVm,
                        onHomeStatusBarDarkIconsChange = { homeDarkIcons = it },
                        onProfileStatusBarDarkIconsChange = { profileDarkIcons = it },
                        notice = noticeHolder.value,
                        onShowNotice = showNeutralNotice,
                        onDismissNotice = dismissNotice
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

    private fun openOverlaySettings() = openSystemSettings(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
    )

    private fun openAccessibilitySettings() =
        openSystemSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun openSystemSettings(settings: Intent) {
        try {
            startActivity(settings)
        } catch (_: ActivityNotFoundException) {
            pendingNoticeRes.value = R.string.shell_settings_unavailable
        }
    }

    companion object {
        const val ACTION_OPEN_PROVIDERS = "com.lovebrain.app.OPEN_PROVIDERS"

        /** 三键导航栏机型上强制的不透明 scrim（AndroidX 推荐值 #E6FFFFFF；超出 Int 字面量范围，故由 Long 收窄）。 */
        private const val EDGE_NAV_SCRIM: Int = 0xE6FFFFFF.toInt()
    }
}

/** 透明状态栏使用所在页面报告的顶部色调，深遮罩显示浅色图标。 */
internal fun systemBarIconsDark(
    route: AppRoute,
    homeDarkIcons: Boolean,
    profileDarkIcons: Boolean,
    knowledgeModal: Boolean,
    profileModal: Boolean
): Boolean = when (route) {
    AppRoute.Home -> homeDarkIcons
    is AppRoute.Knowledge -> !knowledgeModal
    AppRoute.Profile -> profileDarkIcons && !profileModal
}
