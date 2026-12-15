package com.lovebrain.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.ShellNavTokens
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.feature.shell.AppUiState
import com.lovebrain.app.feature.shell.MainDestination
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.ui.home.HomeRoute
import com.lovebrain.app.ui.knowledge.KnowledgeRoute
import com.lovebrain.app.ui.profile.ProfileRoute
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 统一三 Tab 主壳：
 * 抽屉/弹窗打开时保留底栏，暂时禁用导航；人物详情不是模态，底栏保持可切。
 */
@Composable
fun AppShellScreen(
    shellState: AppUiState,
    onShellIntent: (AppIntent) -> Unit,
    homeVm: HomeViewModel,
    knowledgeVm: KnowledgeViewModel,
    profileVm: ProfileViewModel,
    onHomeStatusBarDarkIconsChange: (Boolean) -> Unit = {},
    onProfileStatusBarDarkIconsChange: (Boolean) -> Unit = {}
) {
    val palette = LoveBrainTheme.colors
    val homeState by homeVm.uiState.collectAsState()
    val knowledgeState by knowledgeVm.uiState.collectAsState()
    val profileState by profileVm.uiState.collectAsState()

    // 人物详情是二级页但不是模态：底栏保持可点，切 Tab 时由下方 onSelect 先退回列表。
    // Why 抽屉仍算子页：抽屉是模态层，底下内容不应被切走。
    val childOpen = when (shellState.route) {
        AppRoute.Home -> homeState.page != HomePage.OVERVIEW || homeState.hasOpenModal
        is AppRoute.Knowledge -> knowledgeState.hasOpenModal
        AppRoute.Profile -> profileState.hasOpenModal
    }
    LaunchedEffect(childOpen, shellState.route) {
        onShellIntent(AppIntent.SetNavigationBlocked(shellState.route, childOpen))
    }
    BackHandler(enabled = shellState.route != AppRoute.Home || childOpen) {
        if (!childOpen) onShellIntent(AppIntent.Back)
    }

    // 首页 → 知识库人物：路由里的 personId 只负责一次性派发；详情已打开时不再重发，
    // 否则旋转/重组会重开旧详情并覆盖详情内进度。
    LaunchedEffect(shellState.route) {
        val personId = (shellState.route as? AppRoute.Knowledge)?.personId ?: return@LaunchedEffect
        val openDetailId = (knowledgeVm.uiState.value.screen as? KnowledgeScreenState.Detail)?.id
        if (openDetailId != personId) {
            knowledgeVm.dispatch(KnowledgeIntent.OpenPerson(personId))
        }
    }

    // 知识库 → 主壳：主壳 personId 单向镜像屏态（详情 id / 列表为 null），
    // 返回列表后必须清空，重建的壳层 effect 才不会再 OpenPerson。
    LaunchedEffect(shellState.route) {
        val route = shellState.route as? AppRoute.Knowledge ?: return@LaunchedEffect
        knowledgeVm.uiState
            .map { (it.screen as? KnowledgeScreenState.Detail)?.id }
            .distinctUntilChanged()
            .collect { detailId ->
                if (route.personId != detailId) {
                    onShellIntent(AppIntent.SyncKnowledgePerson(detailId))
                }
            }
    }

    // 离开知识库目的地时详情屏态必须归位：底栏已解锁，悬浮窗「供应商设置」等不经底栏的
    // Navigate(Home) 也会直接切走，否则屏态残留在旧人物，下次回知识库仍停在详情。
    LaunchedEffect(shellState.route.destination) {
        if (shellState.route.destination != MainDestination.KNOWLEDGE) {
            val screen = knowledgeVm.uiState.value.screen
            if (screen is KnowledgeScreenState.Detail) knowledgeVm.dispatch(KnowledgeIntent.GoList)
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
                enabled = !childOpen && !shellState.navigationBlocked,
                reselectEnabled = shellState.route is AppRoute.Knowledge &&
                    knowledgeState.screen is KnowledgeScreenState.Detail,
                onSelect = { dest ->
                    val target = when (dest) {
                        MainDestination.HOME -> AppRoute.Home
                        MainDestination.KNOWLEDGE -> AppRoute.Knowledge()
                        MainDestination.PROFILE -> AppRoute.Profile
                    }
                    // 从人物详情切 Tab：先回列表，让 KnowledgeViewModel 的屏态与路由同时归位，
                    // 否则下次回到知识库仍停在旧人物详情。
                    if (knowledgeState.screen is KnowledgeScreenState.Detail) {
                        knowledgeVm.dispatch(KnowledgeIntent.GoList)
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
                // 消费掉 Scaffold 底栏已占用的底部 insets，避免抽屉内 imePadding() 再次叠加底栏高度
                .consumeWindowInsets(innerPadding)
                // 状态栏安全区不由壳层垫：首页封面、我的页壁纸、抽屉遮罩都要通顶，各页面自己让位
        ) {
            Crossfade(
                targetState = shellState.route.destination,
                modifier = Modifier.fillMaxSize(),
                animationSpec = tween(
                    durationMillis = LoveBrainMotion.SELECTION_MS,
                    easing = LoveBrainMotion.StandardEasing
                ),
                label = "shell tab crossfade"
            ) { destination ->
                when (destination) {
                    MainDestination.HOME -> HomeRoute(
                        viewModel = homeVm,
                        onStatusBarDarkIconsChange = onHomeStatusBarDarkIconsChange
                    )
                    MainDestination.KNOWLEDGE -> KnowledgeRoute(viewModel = knowledgeVm)
                    MainDestination.PROFILE -> ProfileRoute(
                        viewModel = profileVm,
                        onStatusBarDarkIconsChange = onProfileStatusBarDarkIconsChange
                    )
                }
            }
        }
    }
}

/** 底部导航条目：对应底部栏的三个主目的地。 */
private data class NavItem(
    val destination: MainDestination,
    @StringRes val label: Int,
    val icon: ImageVector
)

private val NAV_ITEMS = listOf(
    NavItem(MainDestination.HOME, R.string.shell_home, LbIcons.Home),
    NavItem(MainDestination.KNOWLEDGE, R.string.shell_knowledge, LbIcons.OpenBook),
    NavItem(MainDestination.PROFILE, R.string.shell_profile, LbIcons.Person)
)

/**
 * 悬浮圆角胶囊底栏：
 * 选中滑块和按钮共用等宽分栏。
 */
@Composable
private fun BottomNavigationBar(
    active: MainDestination,
    enabled: Boolean,
    /** 点当前 Tab 是否也回调 onSelect；仅知识库停在人物详情时为真。 */
    reselectEnabled: Boolean = false,
    onSelect: (MainDestination) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val activeIndex = NAV_ITEMS.indexOfFirst { it.destination == active }
    val indicatorIndex by animateFloatAsState(
        targetValue = activeIndex.toFloat(),
        animationSpec = LoveBrainMotion.snappySpring(),
        label = "bottom navigation selection"
    )
    // Why: 底部占位取 max(系统导航栏 inset, 13dp 保底)——手势/三键机型用系统 inset、不与保底高度叠加；
    //      无导航栏或预览环境下以 13dp 保底。外层不再用 navigationBarsPadding()，避免双重留白。
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSpace = if (bottomInset > ShellNavTokens.INDICATOR_AREA_HEIGHT) bottomInset else ShellNavTokens.INDICATOR_AREA_HEIGHT
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // 底栏从上至下由 wall 混色过渡到 paper
            .background(
                Brush.verticalGradient(
                    0f to palette.navStripTop,
                    1f to palette.paper
                )
            )
            .padding(horizontal = ShellNavTokens.STRIP_HORIZONTAL_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .padding(top = ShellNavTokens.STRIP_TOP_GAP)
                .height(ShellNavTokens.BAR_HEIGHT)
                .clip(RoundedCornerShape(ShellNavTokens.BAR_RADIUS))
                .background(palette.navBarSurface)
                .border(
                    width = ShellNavTokens.BAR_BORDER_WIDTH,
                    color = palette.accent.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(ShellNavTokens.BAR_RADIUS)
                )
                .padding(horizontal = ShellNavTokens.BAR_PADDING_HORIZONTAL),
            contentAlignment = Alignment.CenterStart
        ) {
            val slotWidth = maxWidth / NAV_ITEMS.size
            Box(
                Modifier
                    .offset(x = slotWidth * indicatorIndex)
                    .width(slotWidth)
                    .height(ShellNavTokens.BUTTON_HEIGHT)
                    .background(
                        palette.accent.copy(alpha = ShellNavTokens.SELECTED_OVERLAY_ALPHA),
                        RoundedCornerShape(ShellNavTokens.BUTTON_RADIUS)
                    )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NAV_ITEMS.forEach { item ->
                    NavButton(
                        item = item,
                        selected = item.destination == active,
                        enabled = enabled,
                        reselectEnabled = reselectEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (item.destination != active) {
                                LoveBrainHaptics.threshold(haptics)
                                onSelect(item.destination)
                            } else if (reselectEnabled) {
                                // 点当前 Tab 只有一种响应：停在人物详情时点「知识库」回列表。
                                LoveBrainHaptics.threshold(haptics)
                                onSelect(item.destination)
                            }
                        }
                    )
                }
            }
        }
        // 手势条留白区：系统手势条画在这里，不再自绘；高度取 max(导航栏 inset, 13dp)。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(bottomSpace)
        )
    }
}

@Composable
private fun NavButton(
    item: NavItem,
    selected: Boolean,
    enabled: Boolean,
    reselectEnabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val contentColor = if (selected) palette.accent else palette.navBarLabel
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed && enabled),
        label = "navButtonPressScale"
    )
    Box(
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(ShellNavTokens.BUTTON_RADIUS))
            .semantics { this.selected = selected }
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
                text = stringResource(item.label),
                style = if (selected) LoveBrainType.NavLabelActive else LoveBrainType.NavLabel,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
