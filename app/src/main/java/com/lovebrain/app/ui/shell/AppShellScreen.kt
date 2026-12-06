package com.lovebrain.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.ShellNavTokens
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
 * 壳层是否统一让出状态栏。`false`：壳层不再垫状态栏，封面与抽屉遮罩由各页面自己通顶，
 * 状态栏图标明暗由 MainActivity 的 `systemBarIconsDark()` 按页判定。
 *
 * 包 1 / 3 已把 `statusBarsPadding()` 下放到首页概览、我的页壁纸与各抽屉遮罩自身，
 * 知识库（重制包 2）的列表顶栏与详情导航栏也已自带安全区，所以交接完成、恒为 `false`。
 */
const val SHELL_CONSUMES_STATUS_BAR = false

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
    val homeState by homeVm.uiState.collectAsState()
    val knowledgeState by knowledgeVm.uiState.collectAsState()
    val profileState by profileVm.uiState.collectAsState()

    // 三个页面的模态同一把尺：任何一页有抽屉/弹层打开，底栏一律锁定
    val modalOpen = homeState.hasOpenModal || knowledgeState.hasOpenModal || profileState.hasOpenModal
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
        // Why: 沉浸式下由壳层自己分配安全区——内容留出状态栏，底栏留出导航条；
        //      containerColor 画满整窗，状态栏下方是主题底色而非系统黑边。
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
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
                // 状态栏安全区不由壳层垫：首页封面、我的页壁纸、抽屉遮罩都要通顶，各页面自己让位
        ) {
            when (shellState.route) {
                AppRoute.Home -> HomeRoute(viewModel = homeVm)
                is AppRoute.Knowledge -> KnowledgeRoute(viewModel = knowledgeVm)
                AppRoute.Profile -> ProfileRoute(viewModel = profileVm)
            }
        }
    }
}

/** 底部导航条目：图标与标签一一对应原型 `.app-nav` 的三个按钮。 */
private data class NavItem(
    val destination: MainDestination,
    val label: String,
    val icon: ImageVector
)

private val NAV_ITEMS = listOf(
    NavItem(MainDestination.HOME, "首页", LbIcons.Home),
    NavItem(MainDestination.KNOWLEDGE, "知识库", LbIcons.OpenBook),
    NavItem(MainDestination.PROFILE, "我的", LbIcons.Person)
)

/**
 * 悬浮圆角胶囊底栏（严格对齐 shell-navigation-tokens.json）：
 * 条高 66 = 胶囊 52（内含上下各 3px 内边距）+ 手势条区 13 + 顶部余量 1；
 * 胶囊 radius 26、左右外边距 9、水平内边距 8、按钮 43/radius 21。
 */
@Composable
private fun BottomNavigationBar(
    active: MainDestination,
    enabled: Boolean,
    onSelect: (MainDestination) -> Unit
) {
    val palette = LoveBrainTheme.colors
    // Why: 底部占位取 max(系统导航栏 inset, 原型手势条区 13dp)——手势/三键机型用系统 inset、不与 13dp 叠加；
    //      无导航栏或预览环境下以 13dp 保底。外层不再用 navigationBarsPadding()，避免双重留白。
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSpace = if (bottomInset > ShellNavTokens.INDICATOR_AREA_HEIGHT) bottomInset else ShellNavTokens.INDICATOR_AREA_HEIGHT
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Why: 原型 `.app-bottom` linear-gradient(0deg, paper, paper 91% + wall)：0deg 向上，底为 paper、顶为 wall 混色。
            .background(
                Brush.verticalGradient(
                    0f to palette.navStripTop,
                    1f to palette.paper
                )
            )
            .padding(horizontal = ShellNavTokens.STRIP_HORIZONTAL_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = ShellNavTokens.STRIP_TOP_GAP)
                .height(ShellNavTokens.BAR_HEIGHT)
                .shadow(
                    elevation = ShellNavTokens.BAR_SHADOW_ELEVATION,
                    shape = RoundedCornerShape(ShellNavTokens.BAR_RADIUS),
                    clip = false,
                    // Why: 原型阴影为 accent 12% 的极淡投影，这里用低透明度黑近似，避免 accent 污染色偏。
                    ambientColor = ShellNavTokens.BAR_SHADOW_COLOR,
                    spotColor = ShellNavTokens.BAR_SHADOW_COLOR
                )
                .clip(RoundedCornerShape(ShellNavTokens.BAR_RADIUS))
                .background(palette.navBarSurface)
                .border(
                    width = ShellNavTokens.BAR_BORDER_WIDTH,
                    color = LoveBrainGlass.BorderNav,
                    shape = RoundedCornerShape(ShellNavTokens.BAR_RADIUS)
                )
                .padding(horizontal = ShellNavTokens.BAR_PADDING_HORIZONTAL),
            horizontalArrangement = Arrangement.spacedBy(ShellNavTokens.BAR_GAP),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NAV_ITEMS.forEach { item ->
                // Why: weight 属于 RowScope，必须由 Row 内的调用处施加，NavButton 自身不耦合父布局。
                NavButton(
                    item = item,
                    selected = item.destination == active,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(item.destination) }
                )
            }
        }
        // 手势条留白区（原型 `.app-indicator`）：系统手势条画在这里，不再自绘；高度取 max(导航栏 inset, 13dp)。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(bottomSpace)
        )
    }
}

/**
 * 单个导航按钮：20dp 线框图标 + 10sp 标签；选中态为主题 accent 径向淡光晕 + accent 加粗。
 * Why: 选中态必须是径向渐变而非实色块——原型 `.app-nav button.on` 为 radial-gradient(accent 22% → transparent 75%)。
 */
@Composable
private fun NavButton(
    item: NavItem,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val contentColor = if (selected) palette.accent else palette.navBarLabel
    // Why: indication 与 interactionSource 必须成对出现；原型 `.app-nav button` 无 ripple，故关闭指示器。
    val interaction = remember { MutableInteractionSource() }
    // Why: radial-gradient(ellipse, accent 22%, transparent 75%)，向四周淡出的光晕而非实色块；
    //      未选中态不加背景修饰符（background 的 Brush / Color 重载不能在同一表达式里混用）。
    val glow = if (selected) {
        Modifier.background(
            Brush.radialGradient(
                colorStops = arrayOf(
                    0f to palette.accent.copy(alpha = ShellNavTokens.SELECTED_OVERLAY_ALPHA),
                    0.75f to Color.Transparent,
                    1f to Color.Transparent
                )
            )
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .height(ShellNavTokens.BUTTON_HEIGHT)
            .clip(RoundedCornerShape(ShellNavTokens.BUTTON_RADIUS))
            .then(glow)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Tab,
                onClickLabel = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ShellNavTokens.BUTTON_CONTENT_GAP)
        ) {
            // Why: 文字节点本身就是语义文本，图标不再声明 description，避免与标签重复被测试匹配到两次。
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(ShellNavTokens.ICON_SIZE)
            )
            Text(
                text = item.label,
                style = if (selected) LoveBrainType.NavLabelActive else LoveBrainType.NavLabel,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
