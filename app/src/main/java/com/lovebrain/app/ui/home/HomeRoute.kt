package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.ui.home.HomeSpec as Spec

/**
 * 首页路由壳：只做「订阅 state + 分发意图」。
 * 概览恒在最底层并保持组合（返回时不丢滚动位置）；二级页按 [HomePage] 叠在其上，自带返回键处理。
 */
@Composable
fun HomeRoute(viewModel: HomeViewModel) {
    val state by viewModel.uiState.collectAsState()
    val palette = LoveBrainTheme.colors

    Box(modifier = Modifier.fillMaxSize()) {
        HomeOverviewScreen(state = state, onIntent = viewModel::dispatch)
        if (state.page != HomePage.OVERVIEW) {
            // Why: 浮层根节点必须自己接住触摸。HomeSubPage 只有绘制类修饰符，标题栏等没有可点子节点的区域
            // 在命中测试里是「透明」的，不加这一层，点到这些区域会穿透到下层概览。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // 原型 `.dveil{background:#21191f30}`：主题 dark 的 19%，压暗下层概览、把纸色面板衬出来
                    .background(palette.dark.copy(alpha = Spec.VEIL_ALPHA))
                    .pointerInput(Unit) {}
            ) {
                when (state.page) {
                    HomePage.PROVIDERS -> HomeProvidersPage(state = state, onIntent = viewModel::dispatch)
                    HomePage.CAPTURE -> HomeCapturePage(state = state, onIntent = viewModel::dispatch)
                    HomePage.INSPIRATION -> HomeInspirationPage(state = state, onIntent = viewModel::dispatch)
                    HomePage.WEEK -> HomeWeekPage(state = state, onIntent = viewModel::dispatch)
                    HomePage.USAGE -> HomeUsagePage(state = state, onIntent = viewModel::dispatch)
                    HomePage.THEME -> HomeThemePage(state = state, onIntent = viewModel::dispatch)
                    HomePage.RECENT_PEOPLE -> HomePeoplePage(state = state, onIntent = viewModel::dispatch)
                    // 外层 if 已排除；枚举新增页面时这里会先报错，而不是静默叠出一张空浮层。
                    HomePage.OVERVIEW -> Unit
                }
            }
        }
    }
}
