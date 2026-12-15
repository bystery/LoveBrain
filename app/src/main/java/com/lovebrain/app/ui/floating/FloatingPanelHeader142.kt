package com.lovebrain.app.ui.floating

/*
 * 紧凑单行顶栏（方案 B 三态点击切换）：
 *
 *   [8dp 极细拖动手柄 —— 挂在 FloatingPanel.kt，整条可拖动移动悬浮窗]
 *   [⚙ 设置 / < 返回]  [ 建议 | 消息 | 回复 ] 或 「设置」  [⌄ 收起]
 *
 * - 左右按钮：无底色透明紧凑图标按钮（去掉厚重 30dp soft 方块底色），按压缩放 + 极轻按压反馈。
 * - 中段（非设置页）：三态分段胶囊 `[ 建议 | 消息 | 回复 ]`，底层平滑弹簧药丸指示器 + 文字色平滑过渡；
 *   「消息」有消息或「回复」有缓存候选时，对应非选中标签右上角带一枚 4dp 主题提示圆点。
 * - 中段（设置页）：居中显示「设置」标题，左按钮切为返回（CloseSettings）。
 * - 主题 100% 跟随主 App：全部走 `LoveBrainTheme.colors`。
 */

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.loveBrainHover
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.feature.floating.roundMessages
import kotlin.math.roundToInt

/** 顶栏可视行高（紧凑 32dp）。 */
internal val PanelHeaderRowHeight = 32.dp

/** 顶栏左右图标按钮可视尺寸与字形尺寸。 */
internal val PanelHeadButtonSize = 28.dp
private val PanelHeadButtonGlyph = 17.dp
private val PanelHeaderPillHeight = 26.dp
private val PanelHeaderPillPad = 2.dp
private val PanelHeaderDotSize = 4.dp

private val PanelHeadButtonShape = RoundedCornerShape(8.dp)
private val PanelHeaderPillShape = RoundedCornerShape(10.dp)
private val PanelHeaderSegmentShape = RoundedCornerShape(8.dp)

/** 顶栏三态分段标签的测试锚点前缀（后接 `INITIAL` / `MESSAGES` / `RESULTS`）。 */
internal const val HEADER_TAB_TAG_PREFIX = "floating_header_tab_"

private data class HeaderTabSpec(
    val screen: PanelScreen,
    val label: String,
    val showDot: Boolean
)

private data class HeaderTabBounds(
    val x: IntOffset,
    val width: Int
)

private val HeaderTabDpConverter = TwoWayConverter<Dp, AnimationVector2D>(
    convertToVector = { value ->
        val raw = if (value.isSpecified) value.value else 0f
        AnimationVector2D(raw, raw)
    },
    convertFromVector = { it.v1.dp }
)

/**
 * 紧凑单行顶栏：`[⚙/返回] [ 建议 | 消息 | 回复  或  设置 ] [⌄]`。
 * 这一行**不装拖动手势**：整扇窗的拖动归上方 8dp 手柄（[FloatingTags.GRAB]）。
 */
@Composable
internal fun FloatingPanelHeader142(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCollapse: () -> Unit
) {
    val settings = state.screen == PanelScreen.SETTINGS
    val palette = LoveBrainTheme.colors
    Row(
        Modifier.fillMaxWidth().height(PanelHeaderRowHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (settings) {
            PanelHeadButton(rememberVectorPainter(LbIcons.FloatingBack), "返回设置页") {
                onIntent(FloatingIntent.CloseSettings)
            }
            Text(
                "设置",
                Modifier.weight(1f),
                style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        } else {
            PanelHeadButton(rememberVectorPainter(LbIcons.Gear), "设置") {
                onIntent(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
            }
            val tabs = listOf(
                HeaderTabSpec(
                    screen = PanelScreen.INITIAL,
                    label = "建议",
                    showDot = state.sharePhase != SharePhase.IDLE || state.shareResults.isNotEmpty()
                ),
                HeaderTabSpec(
                    screen = PanelScreen.MESSAGES,
                    label = "消息",
                    showDot = state.round.roundMessages.isNotEmpty()
                ),
                HeaderTabSpec(
                    screen = PanelScreen.RESULTS,
                    label = "回复",
                    showDot = (state.round as? RoundState.Results)?.candidates?.isNotEmpty() == true || state.generating
                )
            )
            Box(
                Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                PanelHeaderSegmentedTabs(
                    tabs = tabs,
                    activeScreen = state.screen,
                    onSelect = { target ->
                        if (target != state.screen) {
                            onIntent(FloatingIntent.SwitchScreen(target))
                        }
                    }
                )
            }
        }
        PanelHeadButton(painterResource(R.drawable.ic_chevron_down), "收起悬浮窗", onClick = onCollapse)
    }
}

@Composable
private fun PanelHeaderSegmentedTabs(
    tabs: List<HeaderTabSpec>,
    activeScreen: PanelScreen,
    onSelect: (PanelScreen) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val latestOnSelect by rememberUpdatedState(onSelect)

    var measured by remember { mutableStateOf(false) }
    var remeasureVersion by remember { mutableStateOf(0) }
    val tabBounds = remember { mutableStateMapOf<PanelScreen, HeaderTabBounds>() }
    val activeBounds = tabBounds[activeScreen]
    val targetX = activeBounds?.let { with(density) { it.x.x.toDp() } } ?: Dp.Unspecified
    val targetWidth = activeBounds?.let { with(density) { it.width.toDp() } } ?: Dp.Unspecified

    val pillOffsetX = remember { Animatable(Dp.Unspecified, HeaderTabDpConverter) }
    val pillWidth = remember { Animatable(Dp.Unspecified, HeaderTabDpConverter) }

    LaunchedEffect(targetX, targetWidth, remeasureVersion) {
        if (!targetX.isSpecified || !targetWidth.isSpecified) return@LaunchedEffect
        val liveX = tabBounds[activeScreen]?.let { with(density) { it.x.x.toDp() } } ?: targetX
        val liveWidth = tabBounds[activeScreen]?.let { with(density) { it.width.toDp() } } ?: targetWidth
        val prevX = pillOffsetX.targetValue
        val prevWidth = pillWidth.targetValue
        val boundsChanged = !prevX.isSpecified || !prevWidth.isSpecified || targetX != prevX || targetWidth != prevWidth
        val springSpec = LoveBrainMotion.snappySpring<Dp>()
        when {
            boundsChanged && measured -> coroutineScope {
                launch { pillOffsetX.animateTo(targetX, animationSpec = springSpec) }
                launch { pillWidth.animateTo(targetWidth, animationSpec = springSpec) }
            }
            boundsChanged || measured -> {
                pillOffsetX.snapTo(liveX)
                pillWidth.snapTo(liveWidth)
            }
        }
        measured = true
    }

    Box(
        modifier = Modifier
            .height(PanelHeaderPillHeight)
            .clip(PanelHeaderPillShape)
            .background(palette.soft.copy(alpha = alpha * 0.7f), PanelHeaderPillShape)
            .padding(PanelHeaderPillPad)
    ) {
        if (pillOffsetX.value.isSpecified && pillWidth.value.isSpecified) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = pillOffsetX.value)
                    .width(pillWidth.value)
                    .fillMaxHeight()
                    .clip(PanelHeaderSegmentShape)
                    .background(palette.action)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val isTabSelected = activeScreen == tab.screen
                PanelHeaderSegment(
                    label = tab.label,
                    selected = isTabSelected,
                    showDot = tab.showDot,
                    testTag = HEADER_TAB_TAG_PREFIX + tab.screen.name,
                    onBoundsChanged = { x, width ->
                        val next = HeaderTabBounds(x = IntOffset(x, 0), width = width)
                        if (tabBounds[tab.screen] != next) {
                            tabBounds[tab.screen] = next
                            if (measured && isTabSelected) {
                                remeasureVersion++
                            }
                        }
                    },
                    onClick = {
                        LoveBrainHaptics.threshold(haptics)
                        if (!isTabSelected) {
                            latestOnSelect(tab.screen)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PanelHeaderSegment(
    label: String,
    selected: Boolean,
    showDot: Boolean,
    testTag: String,
    onBoundsChanged: (x: Int, width: Int) -> Unit,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed),
        label = "headerTabPress"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) Color.White else palette.textSecondary,
        animationSpec = tween(
            durationMillis = LoveBrainMotion.SELECTION_MS,
            easing = LoveBrainMotion.StandardEasing
        ),
        label = "headerTabLabelColor"
    )
    Box(
        modifier = Modifier
            .testTag(testTag)
            .fillMaxHeight()
            .onGloballyPositioned { coords ->
                onBoundsChanged(coords.positionInParent().x.roundToInt(), coords.size.width)
            }
            .clip(PanelHeaderSegmentShape)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                this.role = Role.Tab
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .loveBrainHover(palette.accent)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = PanelLabel.copy(
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = labelColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (!selected && showDot) {
                Box(
                    Modifier
                        .size(PanelHeaderDotSize)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
            }
        }
    }
}

/**
 * ⚙ / 返回 / 收起：无底色透明紧凑图标按钮（按压缩放 + 极轻按压反馈），无厚重方块底色。
 */
@Composable
private fun PanelHeadButton(
    icon: Painter,
    label: String,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed),
        label = "headBtnPress"
    )
    val iconTint = if (pressed) palette.accent else palette.textSecondary
    val boxModifier = if (pressed) {
        Modifier.clip(PanelHeadButtonShape).background(palette.action.copy(alpha = 0.10f), PanelHeadButtonShape)
    } else {
        Modifier.clip(PanelHeadButtonShape)
    }
    Box(
        modifier = Modifier
            .size(width = PanelTouch.MIN, height = PanelHeaderRowHeight)
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    LoveBrainHaptics.threshold(haptics)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(PanelHeadButtonSize)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(boxModifier)
                .loveBrainHover(palette.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, Modifier.size(PanelHeadButtonGlyph), tint = iconTint)
        }
    }
}
