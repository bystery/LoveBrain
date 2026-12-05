package com.lovebrain.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.feature.shell.AppUiState
import com.lovebrain.app.feature.shell.MainDestination
import com.lovebrain.app.ui.home.HomeRoute
import com.lovebrain.app.ui.knowledge.KnowledgeRoute
import com.lovebrain.app.ui.profile.ProfileRoute
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel

/**
 * 统一三 Tab 主壳（对齐 Phase 7.8 shell-navigation-tokens.json）：
 * 弹窗打开时只禁用导航点击，绝不隐藏或重排底部栏。
 */
@Composable
fun AppShellScreen(
    shellState: AppUiState,
    onShellIntent: (AppIntent) -> Unit,
    homeVm: HomeViewModel,
    knowledgeVm: KnowledgeViewModel,
    profileVm: ProfileViewModel
) {
    val palette = LoveBrainTheme.colors
    val knowledgeState by knowledgeVm.uiState.collectAsState()
    val profileState by profileVm.uiState.collectAsState()

    val modalOpen = knowledgeState.hasOpenModal || profileState.hasOpenModal
    LaunchedEffect(modalOpen) {
        onShellIntent(AppIntent.SetNavigationBlocked(modalOpen))
    }

    LaunchedEffect(shellState.route) {
        val kRoute = shellState.route as? AppRoute.Knowledge
        if (kRoute?.personId != null) {
            knowledgeVm.dispatch(KnowledgeIntent.OpenPerson(kRoute.personId))
        }
    }

    Scaffold(
        containerColor = palette.bg,
        bottomBar = {
            BottomNavigationBar(
                active = shellState.route.destination,
                enabled = !shellState.navigationBlocked,
                onSelect = { dest ->
                    val target = when (dest) {
                        MainDestination.HOME -> AppRoute.Home
                        MainDestination.KNOWLEDGE -> AppRoute.Knowledge()
                        MainDestination.PROFILE -> AppRoute.Profile
                    }
                    onShellIntent(AppIntent.Navigate(target))
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (shellState.route) {
                AppRoute.Home -> HomeRoute(viewModel = homeVm)
                is AppRoute.Knowledge -> KnowledgeRoute(viewModel = knowledgeVm)
                AppRoute.Profile -> ProfileRoute(viewModel = profileVm)
            }
        }
    }
}

@Composable
private fun BottomNavigationBar(
    active: MainDestination,
    enabled: Boolean,
    onSelect: (MainDestination) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val items = listOf(
        MainDestination.HOME to "首页",
        MainDestination.KNOWLEDGE to "知识库",
        MainDestination.PROFILE to "我的"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.paper)
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(palette.card)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (dest, label) ->
                val selected = dest == active
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(43.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(
                            if (selected) palette.accent.copy(alpha = 0.22f) else palette.card
                        )
                        .clickable(enabled = enabled) { onSelect(dest) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = label,
                            style = LoveBrainText.Caption.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (selected) palette.accent else palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}
