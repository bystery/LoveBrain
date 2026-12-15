package com.lovebrain.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainElevation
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
 * - 三大主 Tab 通过 [rememberSaveableStateHolder] 在切换时保留滚动位置与非瞬时状态；
 * - 抽屉/弹窗打开时保留底栏，暂时禁用导航并平滑变淡；人物详情不是模态，底栏保持可切；
 * - 根层提供 [LocalLoveBrainNotice] 并挂载杂志纸感轻提示浮条。
 */
@Composable
fun AppShellScreen(
    shellState: AppUiState,
    onShellIntent: (AppIntent) -> Unit,
    homeVm: HomeViewModel,
    knowledgeVm: KnowledgeViewModel,
    profileVm: ProfileViewModel,
    onHomeStatusBarDarkIconsChange: (Boolean) -> Unit = {},
    onProfileStatusBarDarkIconsChange: (Boolean) -> Unit = {},
    notice: LoveBrainNoticeItem? = null,
    onShowNotice: ((String) -> Unit)? = null,
    onDismissNotice: (Long) -> Unit = {}
) {
    val palette = LoveBrainTheme.colors
    val homeState by homeVm.uiState.collectAsState()
    val knowledgeState by knowledgeVm.uiState.collectAsState()
    val profileState by profileVm.uiState.collectAsState()
    // 在 Crossfade 外创建 SaveableStateHolder，确保切 Tab 时各目的地的 rememberScrollState 等可保存状态不丢失。
    val tabStateHolder = rememberSaveableStateHolder()

    // 外部未注入宿主回调时（如预览或独立调用），仍提供本地轻提示闭环。
    val localNoticeState = remember { LoveBrainNoticeState() }
    var localNotice by remember { mutableStateOf<LoveBrainNoticeItem?>(null) }
    val effectiveNotice = if (onShowNotice != null) notice else localNotice
    val effectiveShowNotice = onShowNotice ?: remember<(String) -> Unit>(localNoticeState) {
        { message: String -> localNotice = localNoticeState.next(localNotice, message) }
    }
    val effectiveDismissNotice: (Long) -> Unit = if (onShowNotice != null) {
        onDismissNotice
    } else {
        remember<(Long) -> Unit>(localNoticeState) {
            { id: Long -> localNotice = localNoticeState.dismissIfMatches(localNotice, id) }
        }
    }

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

    CompositionLocalProvider(LocalLoveBrainNotice provides effectiveShowNotice) {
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
                // Why 放在 Scaffold 内容槽内且早于 Crossfade：BackHandler 后注册者优先，
                // 保证三 Tab 内的抽屉/弹窗/详情返回键永远优先于壳层回退。
                BackHandler(enabled = shellState.route != AppRoute.Home || childOpen) {
                    if (!childOpen) onShellIntent(AppIntent.Back)
                }

                Crossfade(
                    targetState = shellState.route.destination,
                    modifier = Modifier.fillMaxSize(),
                    animationSpec = tween(
                        durationMillis = LoveBrainMotion.SELECTION_MS,
                        easing = LoveBrainMotion.StandardEasing
                    ),
                    label = "shell tab crossfade"
                ) { destination ->
                    tabStateHolder.SaveableStateProvider(key = destination.name) {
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

                LoveBrainNoticeOverlay(
                    notice = effectiveNotice,
                    onDismiss = effectiveDismissNotice,
                    modifier = Modifier.fillMaxSize()
                )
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
 * 判断底栏 Tab 点击是否应触发一次离散轻触感（方案 B 触觉策略）：
 * 仅在底栏可用，且（切向其他 Tab 或允许重选当前 Tab）时返回 true；
 * 禁用态或点击当前不可重选 Tab 时不重复震动。
 */
internal fun shouldTriggerNavTabHaptic(
    enabled: Boolean,
    clicked: MainDestination,
    active: MainDestination,
    reselectEnabled: Boolean
): Boolean = enabled && (clicked != active || reselectEnabled)

/**
 * 悬浮圆角胶囊底栏：
 * 选中滑块和按钮共用等宽分栏，弹窗禁用态平滑变淡且绝不改变尺寸或跳动。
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
    val chromeAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.52f,
        animationSpec = tween(
            durationMillis = LoveBrainMotion.EXIT_MS,
            easing = LoveBrainMotion.StandardEasing
        ),
        label = "bottom navigation enabled alpha"
    )
    // Why: 底部占位取 max(系统导航栏 inset, 13dp 保底)——手势/三键机型用系统 inset、不与保底高度叠加；
    //      无导航栏或预览环境下以 13dp 保底。外层不再用 navigationBarsPadding()，避免双重留白。
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSpace = if (bottomInset > ShellNavTokens.INDICATOR_AREA_HEIGHT) bottomInset else ShellNavTokens.INDICATOR_AREA_HEIGHT
    val barShape = RoundedCornerShape(ShellNavTokens.BAR_RADIUS)
    val barBorderColor = lerp(
        palette.line.copy(alpha = 0.72f),
        palette.accent.copy(alpha = 0.24f),
        chromeAlpha
    )
    val pillColor = palette.accent.copy(alpha = SELECTED_OVERLAY_ALPHA * chromeAlpha)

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
                .shadow(
                    elevation = LoveBrainElevation.Nav * chromeAlpha,
                    shape = barShape,
                    ambientColor = palette.dark,
                    spotColor = palette.dark
                )
                .clip(barShape)
                .background(palette.navBarSurface)
                .border(
                    width = ShellNavTokens.BAR_BORDER_WIDTH,
                    color = barBorderColor,
                    shape = barShape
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
                        color = pillColor,
                        shape = RoundedCornerShape(ShellNavTokens.BUTTON_RADIUS)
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
                        chromeAlpha = chromeAlpha,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (shouldTriggerNavTabHaptic(enabled, item.destination, active, reselectEnabled)) {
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
    chromeAlpha: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val activeColor = palette.accentDeep.copy(alpha = chromeAlpha)
    val inactiveColor = palette.navBarLabel.copy(alpha = 0.44f + 0.56f * chromeAlpha)
    val contentColor by animateColorAsState(
        targetValue = if (selected) activeColor else inactiveColor,
        animationSpec = tween(
            durationMillis = LoveBrainMotion.SELECTION_MS,
            easing = LoveBrainMotion.StandardEasing
        ),
        label = "navButtonContentColor"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val interactivePressed = pressed && enabled
    val scale by animateFloatAsState(
        targetValue = if (interactivePressed) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(interactivePressed),
        label = "navButtonPressScale"
    )
    Box(
        modifier = modifier
            .height(ShellNavTokens.BUTTON_HEIGHT)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(ShellNavTokens.BUTTON_RADIUS))
            .semantics {
                this.selected = selected
                if (!enabled) disabled()
            }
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

/** 底栏选中滑块叠层透明度：较默认 0.22f 略柔和，配合 accentDeep 提升五套主题下的选中态可读性。 */
private const val SELECTED_OVERLAY_ALPHA = 0.16f
