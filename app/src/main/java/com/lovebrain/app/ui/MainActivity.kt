package com.lovebrain.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.home.HomeEffect
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.shell.AppEffect
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.ui.shell.AppShellScreen
import com.lovebrain.app.viewmodel.AppShellViewModel
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * LoveBrain v1.5 单主入口 Activity（替代旧 SetupActivity / KnowledgeBaseActivity / KbEditActivity）。
 * 保持 FLAG_SECURE 防聊天与画像截屏泄漏。
 */
class MainActivity : ComponentActivity() {

    private val shellVm: AppShellViewModel by viewModel()
    private val homeVm: HomeViewModel by viewModel()
    private val knowledgeVm: KnowledgeViewModel by viewModel()
    private val profileVm: ProfileViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        setContent {
            val shellState by shellVm.uiState.collectAsState()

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

    override fun onResume() {
        super.onResume()
        homeVm.dispatch(HomeIntent.RefreshPermissions)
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
}
