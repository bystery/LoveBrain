package com.lovebrain.app.ui.floating

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.FloatingUsageStat
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.knowledge.PersonPortrait
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 持续意图开启态下内容变更后的静默自动保存防抖时长。 */
private const val INTENTION_AUTO_SAVE_DEBOUNCE_MS = 400L

/**
 * 设置页滚动视口在 IME 弹出时最少保留的高度占可用高度的比例。
 * 悬浮窗系统窗口高度固定（见 OverlayPanelWindow），`imePadding()` 只会把视口压矮而不会把窗口顶高：
 * 最小高度档（220dp）遇上约 250dp 的键盘时，不封顶的 IME 内边距会把视口压成 0，整页内容不可见。
 */
internal const val SETTINGS_IME_KEEP_VIEWPORT_FRACTION = 0.4f

/**
 * 设置页应为 IME 让出的底部内边距（纯函数，单位与入参一致）：
 * 取 IME 实际高度，但封顶在「可用高度 − 最少保留的视口高度」；
 * 超出部分交给视口内部滚动——输入框仍可滚到，视口永远不会被压没。
 * 无界高度（[availableHeightDp] 不为正）时不设上限，行为与 `imePadding()` 一致。
 */
internal fun settingsImeBottomPadding(imeBottomDp: Float, availableHeightDp: Float): Float {
    val ime = imeBottomDp.coerceAtLeast(0f)
    if (availableHeightDp <= 0f) return ime
    val maxPadding = (availableHeightDp * (1f - SETTINGS_IME_KEEP_VIEWPORT_FRACTION)).coerceAtLeast(0f)
    return ime.coerceAtMost(maxPadding)
}

/**
 * 悬浮窗整窗设置页：「显示 / 内容 / 费用统计」三组。
 *
 * · 「显示」：透明度滑杆（自绘、拖动实时回调预览）/ 图标大小三档 / 回复卡片两档；
 * · 「内容」：当前人物（单行横向头像胶囊列，一点即切）与持续意图（开关联动显隐、
 *   通栏多行输入框、内嵌 `×` 静默清空、400ms 防抖 / 失焦 / 离页自动静默保存）；
 * · 「费用统计」：全部 5 项（今日 / 本次 / 首字 / 累计 / 已统计）静态紧凑卡片，等宽数字，不轮播。
 *
 * 透明底一律直接使用 [Color.Transparent]，绝不对 [Color.Transparent] 调用 `.copy(alpha = ...)`，
 * 防止 RGB=(0,0,0) 被覆写 alpha 形成纯黑实心底。
 *
 * 布局为「铺满的滚动视口 + 贴底浮层 [resizeHandle]」：有界高度下视口铺满并内部滚动，
 * 缩放手柄作为浮层恒贴右下角、不参与滚动也不被裁切；无界高度下按内容自然高度排列。
 * IME 避让量经 [settingsImeBottomPadding] 封顶后作为滚动内容底部的留白，视口高度恒不被键盘压没。
 *
 * [onOpenAppPage] / [onTemporarilyHide] / [onCloseWindow] 签名保留以维持宿主 `FloatingPanel` 接线不变。
 */
@Composable
internal fun FloatingSettingsScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit,
    onTemporarilyHide: () -> Unit,
    onCloseWindow: () -> Unit,
    resizeHandle: (@Composable () -> Unit)? = null
) {
    val settings = state.settings
    val intention = settings.persistentIntention
    val bottomPadding = if (resizeHandle != null) Gap.lg else Gap.xl
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxWidth().testTag(SettingsTags.ROOT)) {
        val boundedHeight = constraints.hasBoundedHeight
        // IME 避让量封顶：保证视口始终保有最少 40% 可见高度，超出部分交给视口内部滚动。
        val imePaddingDp = settingsImeBottomPadding(imeBottom.value, if (boundedHeight) maxHeight.value else 0f)
        // 有界高度下滚动视口铺满：内容超出时内部滚动，缩放手柄作为贴底浮层恒完整可见。
        val viewportModifier = if (boundedHeight) Modifier.fillMaxHeight() else Modifier
        Column(
            Modifier
                .fillMaxWidth()
                .then(viewportModifier)
                .verticalScroll(rememberScrollState())
                // 避让量作为滚动内容底部的留白，而不是压缩视口：视口高度恒定，
                // 输入框可滚到键盘上方，最小高度档下页面也不会被键盘压没。
                .padding(bottom = imePaddingDp.dp)
                .padding(top = Gap.sm, bottom = bottomPadding)
                .testTag(SettingsTags.VIEWPORT)
        ) {
            SettingsGroupTitle("显示", Modifier.testTag(SettingsTags.GROUP_DISPLAY))
            SettingsGroupCard(Modifier.testTag(SettingsTags.CARD_DISPLAY)) {
                SettingsOpacityEntry(settings.backdropOpacityPercent) {
                    onIntent(FloatingIntent.UpdateBackdropOpacity(it))
                }
                SettingsRowDivider()
                SettingsBubbleSizeEntry(settings.bubbleSizeDp) {
                    onIntent(FloatingIntent.UpdateBubbleSize(it))
                }
                SettingsRowDivider()
                SettingsReplyLayoutEntry(settings.replyCardLayout) {
                    onIntent(FloatingIntent.UpdateReplyCardLayout(it))
                }
            }

            SettingsGroupTitle("内容", Modifier.testTag(SettingsTags.GROUP_CONTENT))
            SettingsGroupCard(Modifier.testTag(SettingsTags.CARD_CONTENT)) {
                SettingsPersonEntry(
                    people = state.people,
                    active = state.activePerson,
                    onSelect = { onIntent(FloatingIntent.SelectPerson(it)) }
                )
                SettingsRowDivider()
                SettingsIntentionEntry(
                    enabled = intention.enabled,
                    draft = state.intentionDraft,
                    savedText = intention.text,
                    saving = state.intentionSaving,
                    inputEvents = inputEvents,
                    onToggle = { onIntent(FloatingIntent.TogglePersistentIntention(it)) },
                    onDraftChange = { onIntent(FloatingIntent.UpdatePersistentIntentionDraft(it)) },
                    onAutoSave = { onIntent(FloatingIntent.AutoSavePersistentIntention) },
                    onClear = { onIntent(FloatingIntent.ClearPersistentIntentionSilent) }
                )
            }

            SettingsGroupTitle("费用统计", Modifier.testTag(SettingsTags.GROUP_USAGE))
            SettingsUsageCard(
                usageStat = state.usageStat,
                modifier = Modifier.testTag(SettingsTags.CARD_USAGE)
            )
        }

        resizeHandle?.let {
            Box(
                modifier = Modifier.align(Alignment.BottomEnd),
                contentAlignment = Alignment.BottomEnd
            ) {
                it()
            }
        }
    }
}

/**
 * 当前人物切换的紧凑横排（供外部复用保留原签名）。
 *
 * 只读 [people] / [activePersonId] 两组读数，选中时把 [PersonId] 原样交给 [onSelect]。
 * 这是纯 UI 件——不碰 service、data，也不自己决定选谁；空列表给出可读占位而不是画一排空胶囊。
 */
@Composable
internal fun FloatingPersonSwitcher(
    people: List<PersonSummary>,
    activePersonId: PersonId?,
    onSelect: (PersonId) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (people.isEmpty()) {
        Text("还没有人物档案", style = PanelMicro, color = LoveBrainTheme.colors.textSecondary)
    } else {
        Row(
            modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            people.forEach { person ->
                PanelAction(
                    person.name,
                    onClick = { onSelect(person.id) },
                    selected = person.id == activePersonId,
                    enabled = enabled,
                    height = 28.dp,
                    shape = CircleShape,
                    horizontalPadding = 8.dp
                )
            }
        }
    }
}

// ═══ 间距（原型 `Spacing` 的数，只在这一族行里成立，故私有） ═══
private object Gap {
    val xs = 4.dp
    val sm = 6.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp
}

/** 页面几何：行版式 / 分段 / 自绘滑杆 / 开关 / 头像胶囊。 */
private object Dimens {
    /** 行版式下限。 */
    val RowMin = 48.dp

    /** 分段轨道容器内缩 / 格间距 / 单字档最小格宽 / 两字档最小格宽。 */
    val TrackPadding = 3.dp
    val TrackGap = 2.dp
    val CellMinWidth = 37.dp
    val CellMinWidthCompact = 49.dp

    /** 分段格可见高 28。 */
    val TrackVisible = 34.dp

    /** 自绘滑杆：可视槽 28 / 轨 4 / 球 15 / 白圈 2 / 最大宽 125 / 读数最小宽 27。 */
    val SliderVisible = 28.dp
    val Track = 4.dp
    val Thumb = 15.dp
    val ThumbRing = 2.dp
    val SliderMaxWidth = 125.dp
    val ReadoutMinWidth = 27.dp

    /** 36×20 开关：轨道 36×20、球 16、球离轨边 2。 */
    val SwitchTrackWidth = 36.dp
    val SwitchTrackHeight = 20.dp
    val SwitchThumb = 16.dp
    val SwitchThumbInset = 2.dp

    /** 横向人物胶囊：圆形头像 18dp、最小触控高度 36dp。 */
    val PersonAvatarSize = 18.dp
    val PersonCapsuleMinHeight = 36.dp
    val PersonCapsulePadH = 10.dp
    val PersonCapsulePadV = 6.dp

    /** 持续意图内嵌清除 `×` 按钮尺寸。 */
    val ClearIconSize = 14.dp
    val ClearTouchSize = 30.dp
}

/** 圆角标尺（`.settings-section` 的 13px 落成 Lg，其余沿用原型几何）。 */
private object Radius {
    val Sm = 6.dp
    val Md = 10.dp
    val Lg = 13.dp
    val Full = 999.dp
}

/** 字阶（原型 `AppTypography` 中本页用到的 3 档）。 */
private object Type {
    val LabelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
    val LabelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val LabelLarge = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val StatValue = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 15.sp,
        fontFeatureSettings = LoveBrainType.TABULAR_NUMS
    )
}

/** 本页 testTag 锚点。 */
private object SettingsTags {
    /** 设置页根容器：有界高度下铺满，无界高度下仅铺宽 */
    const val ROOT = "settings_root"
    /** 设置页滚动视口（含 IME 避让留白） */
    const val VIEWPORT = "settings_viewport"
    const val GROUP_DISPLAY = "settings-group-display"
    const val GROUP_CONTENT = "settings-group-content"
    const val GROUP_USAGE = "settings-group-usage"
    const val CARD_DISPLAY = "settings-card-display"
    const val CARD_CONTENT = "settings-card-content"
    const val CARD_USAGE = "settings-card-usage"
    const val SWITCH_TRACK = "settings-switch-track"
    const val SWITCH_THUMB = "settings-switch-thumb"
    const val ROW_OPACITY = "settings-row-opacity"
    const val ROW_SIZE = "settings-row-size"
    const val ROW_REPLY = "settings-row-reply"
    const val ROW_PERSON = "settings-row-person"
    const val ROW_INTENTION = "settings-row-intention"
    const val INTENTION_INPUT = "settings-intention-input"
    const val INTENTION_CLEAR = "settings-intention-clear"
    const val USAGE_EMPTY = "settings-usage-empty"
    const val USAGE_TODAY = "settings-usage-today"
    const val USAGE_LAST = "settings-usage-last"
    const val USAGE_FIRST_TOKEN = "settings-usage-first-token"
    const val USAGE_COUNT = "settings-usage-count"
    const val USAGE_TOTAL = "settings-usage-total"
}

/** 分段的一格：可见 28dp、直接用 [Color.Transparent] 透明底、选中实心主题色。 */
private object SegmentCell {
    val Height = 28.dp
    val Shape = RoundedCornerShape(Radius.Sm)
}

@Composable
private fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(top = Gap.md, bottom = Gap.md, start = Gap.xs),
        style = Type.LabelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = LoveBrainTheme.colors.textSecondary
    )
}

/** 分组卡：1dp line 细描边（随面板透明度联动）+ 13dp 圆角 + 纯透明底，无投影。 */
@Composable
private fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(Radius.Lg)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.Transparent, shape)
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), shape)
            .padding(horizontal = Gap.lg, vertical = Gap.xs)
    ) {
        content()
    }
}

/** 行分隔线：line 随面板透明度联动淡出一档（75%）。 */
@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = panelBorderColor(LoveBrainTheme.colors.line, LocalPanelSurfaceAlpha.current * 0.75f)
    )
}

/** 设置行：铺满宽 + 版式下限；不画外框、不垫横向 padding。 */
private fun Modifier.settingsEntryRow(): Modifier = fillMaxWidth().heightIn(min = Dimens.RowMin)

/** 行标签：labelLarge 12sp Medium + textPrimary，单行省略，自然宽。 */
@Composable
private fun SettingsRowLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        style = Type.LabelLarge,
        color = LoveBrainTheme.colors.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * 36×20 开关（`ProviderSection.MiniSwitch` 的几何）。外层 ≥48 见方只买热区与语义
 * （`toggleable` + `Role.Switch`），里面那颗 36×20 胶囊才是看得见的样子。开=主题色，关=line + 描边。
 */
@Composable
private fun SettingsSwitch(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressScale by panelPressScale(interaction)
    val trackColor by animateColorAsState(
        targetValue = panelSurfaceColor(if (checked) palette.action else palette.line, surfaceAlpha),
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "settingsSwitchTrack"
    )
    val trackBorder by animateColorAsState(
        targetValue = if (checked) Color.Transparent else panelBorderColor(palette.ringTrack, surfaceAlpha),
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "settingsSwitchBorder"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) {
            Dimens.SwitchTrackWidth - Dimens.SwitchThumb - Dimens.SwitchThumbInset
        } else {
            Dimens.SwitchThumbInset
        },
        animationSpec = LoveBrainMotion.snappySpring(),
        label = "settingsSwitchThumb"
    )
    Box(
        modifier = Modifier
            .heightIn(min = Dimens.RowMin)
            .widthIn(min = Dimens.RowMin)
            .toggleable(
                value = checked,
                role = Role.Switch,
                interactionSource = interaction,
                indication = null,
                onValueChange = { next ->
                    LoveBrainHaptics.threshold(view)
                    onCheckedChange(next)
                }
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(Dimens.SwitchTrackWidth, Dimens.SwitchTrackHeight)
                .testTag(SettingsTags.SWITCH_TRACK)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(CircleShape)
                .background(trackColor)
                .border(1.dp, trackBorder, CircleShape)
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbOffset)
                    .size(Dimens.SwitchThumb)
                    .testTag(SettingsTags.SWITCH_THUMB)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

/**
 * 透明度滑杆（自绘）：label + 细轨滑杆 + 百分比读数。
 *
 * 屏上是真透明度（0% = 完全不透明），盘上与回调仍是不透明度；换算走 [PanelBackdropOpacity]。
 * 跨过离散 5% 刻度时给单次极轻离散反馈，绝不逐像素触发。
 */
@Composable
private fun SettingsOpacityEntry(opacityPercent: Int, onOpacityChange: (Int) -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val view = LocalView.current
    val transparentEnd = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MIN_PERCENT)
    val opaqueEnd = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MAX_PERCENT)
    val span = transparentEnd - opaqueEnd
    val emitOpacity by rememberUpdatedState(onOpacityChange)
    var draggingTransparency by remember { mutableStateOf<Int?>(null) }
    var lastStepped by remember { mutableStateOf<Int?>(null) }
    var lastHapticOpacity by remember { mutableStateOf<Int?>(null) }
    val shownTransparency = draggingTransparency ?: PanelBackdropOpacity.transparencyOf(opacityPercent)
    val percentReadout = "$shownTransparency%"
    val sliderName = "透明度 $percentReadout"
    val commitStepped: (Int) -> Unit = { stepped ->
        draggingTransparency = PanelBackdropOpacity.transparencyOf(stepped)
        if (lastStepped != stepped) {
            lastStepped = stepped
            if (lastHapticOpacity != stepped) {
                lastHapticOpacity = stepped
                LoveBrainHaptics.threshold(view)
            }
            emitOpacity(stepped)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.settingsEntryRow().testTag(SettingsTags.ROW_OPACITY)
    ) {
        SettingsRowLabel("透明度")
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(Gap.xs))
        Box(
            Modifier
                .widthIn(max = Dimens.SliderMaxWidth)
                .fillMaxWidth()
                .heightIn(min = PanelTouch.MIN)
                .testTag(FloatingTags.OPACITY)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        shownTransparency.toFloat(),
                        opaqueEnd.toFloat()..transparentEnd.toFloat()
                    )
                    contentDescription = sliderName
                    stateDescription = percentReadout
                    setProgress { target ->
                        commitStepped(
                            PanelBackdropOpacity.fromTransparencyPercent(
                                target.roundToInt().coerceIn(opaqueEnd, transparentEnd)
                            )
                        )
                        true
                    }
                }
                .pointerInput(opaqueEnd, transparentEnd) {
                    detectTapGestures(onTap = { offset ->
                        lastHapticOpacity = null
                        commitStepped(
                            PanelBackdropOpacity.fromTransparencyPercent(
                                sliderTransparencyAt(
                                    offset.x, size.width.toFloat(), Dimens.Thumb.toPx() / 2f, opaqueEnd, span
                                )
                            )
                        )
                    })
                }
                .pointerInput(opaqueEnd, transparentEnd) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            lastHapticOpacity = null
                            commitStepped(
                                PanelBackdropOpacity.fromTransparencyPercent(
                                    sliderTransparencyAt(
                                        offset.x, size.width.toFloat(), Dimens.Thumb.toPx() / 2f, opaqueEnd, span
                                    )
                                )
                            )
                        },
                        onDragEnd = {
                            draggingTransparency = null
                            lastStepped = null
                            lastHapticOpacity = null
                        },
                        onDragCancel = {
                            draggingTransparency = null
                            lastStepped = null
                            lastHapticOpacity = null
                        }
                    ) { change, _ ->
                        change.consume()
                        commitStepped(
                            PanelBackdropOpacity.fromTransparencyPercent(
                                sliderTransparencyAt(
                                    change.position.x, size.width.toFloat(), Dimens.Thumb.toPx() / 2f, opaqueEnd, span
                                )
                            )
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val fraction = if (span <= 0) 0f else ((shownTransparency - opaqueEnd) / span.toFloat()).coerceIn(0f, 1f)
            val trackInk = panelBorderColor(palette.line, surfaceAlpha)
            val thumbOutline = panelBorderColor(palette.ringTrack, surfaceAlpha)
            Canvas(Modifier.fillMaxWidth().height(Dimens.SliderVisible)) {
                val centerY = size.height / 2f
                val stroke = Dimens.Track.toPx()
                val radius = Dimens.Thumb.toPx() / 2f
                val start = radius
                val end = (size.width - radius).coerceAtLeast(start + 1f)
                drawLine(trackInk, Offset(start, centerY), Offset(end, centerY), stroke, StrokeCap.Round)
                val thumbX = start + (end - start) * fraction
                if (fraction > 0f) {
                    drawLine(palette.action, Offset(start, centerY), Offset(thumbX, centerY), stroke, StrokeCap.Round)
                }
                drawCircle(Color.White, radius, Offset(thumbX, centerY))
                drawCircle(thumbOutline, radius, Offset(thumbX, centerY), style = Stroke(1.dp.toPx()))
                drawCircle(
                    palette.action,
                    (radius - Dimens.ThumbRing.toPx()).coerceAtLeast(0f),
                    Offset(thumbX, centerY)
                )
            }
        }
        Spacer(Modifier.width(Gap.xs))
        Text(
            percentReadout,
            Modifier.widthIn(min = Dimens.ReadoutMinWidth),
            style = Type.LabelMedium.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
            color = palette.accentDeep,
            textAlign = TextAlign.Right,
            maxLines = 1
        )
    }
}

/** 滑杆横轴换算（手势与绘制共用一把尺）：屏上 [x]（两端内缩半颗球）→ 视觉透明度整数。 */
private fun sliderTransparencyAt(x: Float, width: Float, radiusPx: Float, opaqueEnd: Int, span: Int): Int {
    if (span <= 0) return opaqueEnd
    val usable = (width - 2f * radiusPx).coerceAtLeast(1f)
    val fraction = ((x - radiusPx) / usable).coerceIn(0f, 1f)
    return opaqueEnd + (span * fraction).roundToInt()
}

/** 分段轨道（`.reply-layout-switch` 的皮）：soft 浅底 + 同高细描边 34dp 高，格子直接透明，选中才实心。 */
@Composable
private fun SettingsSegmentedPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val borderColor = panelBorderColor(palette.line, surfaceAlpha)
    Row(
        modifier
            .heightIn(min = Dimens.RowMin)
            .drawBehind {
                val strip = Dimens.TrackVisible.toPx()
                val top = (size.height - strip) / 2f
                val corner = CornerRadius(Radius.Md.toPx())
                drawRoundRect(
                    color = panelSurfaceColor(palette.soft, surfaceAlpha),
                    topLeft = Offset(0f, top),
                    size = Size(size.width, strip),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(0f, top),
                    size = Size(size.width, strip),
                    cornerRadius = corner,
                    style = Stroke(width = 1.dp.toPx())
                )
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.padding(horizontal = Dimens.TrackPadding),
            horizontalArrangement = Arrangement.spacedBy(Dimens.TrackGap),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/** 分段格视觉色解析：未选中恒为纯 [Color.Transparent]（绝不覆写 alpha 变纯黑）配清晰可读文字。 */
internal data class SettingsSegmentColors(
    val background: Color,
    val text: Color
)

internal fun settingsSegmentColors(
    isSelected: Boolean,
    palette: LoveBrainPalette,
    surfaceAlpha: Float
): SettingsSegmentColors = SettingsSegmentColors(
    background = if (isSelected) palette.action.copy(alpha = surfaceAlpha) else Color.Transparent,
    text = if (isSelected) Color.White else palette.textPrimary.copy(alpha = 0.80f)
)

/**
 * 分段的一格：可见 28dp，外盒垫到 48 只买热区；按压缩放统一走 [panelPressScale]，
 * 仅切换到新档位时触发一次轻离散触觉。
 */
@Composable
private fun SettingsSegmentCell(
    label: String,
    isSelected: Boolean,
    minWidth: Dp,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val view = LocalView.current
    val colors = settingsSegmentColors(isSelected, palette, surfaceAlpha)
    val animatedBg by animateColorAsState(
        targetValue = colors.background,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "segmentCellBg"
    )
    val interaction = remember { MutableInteractionSource() }
    val scale by panelPressScale(interaction)
    Box(
        Modifier
            .heightIn(min = Dimens.RowMin)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = {
                    if (!isSelected) {
                        LoveBrainHaptics.threshold(view)
                        onClick()
                    }
                }
            )
            .semantics { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .widthIn(min = minWidth)
                .height(SegmentCell.Height)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(SegmentCell.Shape)
                .background(animatedBg, SegmentCell.Shape)
                .then(
                    if (isSelected) {
                        Modifier.border(1.dp, panelBorderColor(palette.action, surfaceAlpha), SegmentCell.Shape)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = Gap.md),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                style = Type.LabelMedium,
                maxLines = 1,
                color = colors.text,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
            )
        }
    }
}

/** 「图标大小」：小 / 标准 / 大 三档分段，档位真值取自 [BubbleSizeTier]。 */
@Composable
private fun SettingsBubbleSizeEntry(sizeDp: Int, onSizeChange: (Int) -> Unit) {
    var selectedDp by remember(sizeDp) { mutableStateOf(BubbleSizeTier.snapDp(sizeDp)) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.settingsEntryRow().testTag(SettingsTags.ROW_SIZE)
    ) {
        SettingsRowLabel("图标大小")
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(Gap.sm))
        SettingsSegmentedPill(Modifier.selectableGroup()) {
            (BubbleSizeTier.ALLOWED_DP zip BubbleSizeLabels).forEach { (dp, label) ->
                SettingsSegmentCell(
                    label = label,
                    isSelected = dp == selectedDp,
                    minWidth = Dimens.CellMinWidth,
                    onClick = {
                        onSizeChange(dp)
                        selectedDp = BubbleSizeTier.snapDp(dp)
                    }
                )
            }
        }
    }
}

private val BubbleSizeLabels = listOf("小", "标准", "大")

/** 「回复卡片」：上下 | 左右 两档分段，顺序即读序。 */
@Composable
private fun SettingsReplyLayoutEntry(layout: ReplyCardLayout, onLayoutChange: (ReplyCardLayout) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.settingsEntryRow().testTag(SettingsTags.ROW_REPLY)
    ) {
        SettingsRowLabel("回复卡片")
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(Gap.sm))
        SettingsSegmentedPill(Modifier.selectableGroup()) {
            SettingsSegmentCell(
                label = "上下",
                isSelected = layout == ReplyCardLayout.VERTICAL,
                minWidth = Dimens.CellMinWidthCompact,
                onClick = { onLayoutChange(ReplyCardLayout.VERTICAL) }
            )
            SettingsSegmentCell(
                label = "左右",
                isSelected = layout == ReplyCardLayout.HORIZONTAL,
                minWidth = Dimens.CellMinWidthCompact,
                onClick = { onLayoutChange(ReplyCardLayout.HORIZONTAL) }
            )
        }
    }
}

/**
 * 「当前人物」：单行横向头像胶囊列（左标签 + 右侧横向可滚动胶囊列）。
 *
 * · 每颗胶囊：18dp 圆形 [PersonPortrait] + 人物名；
 * · 选中态：主题实底 `palette.action`（跟随面板透明度）+ 白字；
 * · 未选中态：`palette.soft.copy(alpha = surfaceAlpha)` + `palette.line` 细描边 + `palette.textPrimary`；
 * · 一点即切，无纵向展开列表；空列表保留清晰可读的「还没有人物档案」占位。
 */
@Composable
private fun SettingsPersonEntry(
    people: List<PersonSummary>,
    active: PersonSummary?,
    onSelect: (PersonId) -> Unit
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.RowMin)
            .testTag(SettingsTags.ROW_PERSON),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gap.md)
    ) {
        SettingsRowLabel("当前人物")
        if (people.isEmpty()) {
            Spacer(Modifier.weight(1f))
            Text(
                "还没有人物档案",
                style = Type.LabelMedium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Gap.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                people.forEach { person ->
                    SettingsPersonCapsule(
                        person = person,
                        isSelected = person.id == active?.id,
                        onClick = { onSelect(person.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsPersonCapsule(
    person: PersonSummary,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val interaction = remember { MutableInteractionSource() }
    val scale by panelPressScale(interaction)
    val shape = RoundedCornerShape(Radius.Full)
    val bgColor by animateColorAsState(
        targetValue = panelSurfaceColor(if (isSelected) palette.action else palette.soft, surfaceAlpha),
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "personCapsuleBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) palette.action else palette.line,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "personCapsuleBorder"
    )

    Box(
        modifier = Modifier
            .heightIn(min = Dimens.PersonCapsuleMinHeight)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = Dimens.PersonCapsuleMinHeight)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(shape)
                .background(bgColor, shape)
                .border(1.dp, panelBorderColor(borderColor, surfaceAlpha), shape)
                .padding(horizontal = Dimens.PersonCapsulePadH, vertical = Dimens.PersonCapsulePadV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Gap.xs)
        ) {
            Box(Modifier.size(Dimens.PersonAvatarSize).clip(CircleShape)) {
                PersonPortrait(person.avatarIndex, person.photoPath, Modifier.matchParentSize(), maxEdgePx = 96)
            }
            Text(
                person.name,
                style = Type.LabelMedium,
                color = if (isSelected) Color.White else palette.textPrimary,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 「持续意图」：开关行 + 联动展开的通栏多行输入框。
 *
 * · 开关关闭：`AnimatedVisibility(visible = enabled)` 收起下方输入区，但绝不清空草稿；
 * · 开关开启：展开通栏宽度多行输入框（`maxLines = 4`），右侧内嵌紧凑 `×` 清空图标；
 * · 静默自动保存：开启状态下内容变更防抖 400ms 自动派发 [FloatingIntent.AutoSavePersistentIntention]，
 *   输入框失焦与页面 `onDispose` 时若 `draft != savedText` 立即补发一次。
 */
@Composable
private fun SettingsIntentionEntry(
    enabled: Boolean,
    draft: String,
    savedText: String,
    saving: Boolean,
    inputEvents: PanelInputEvents,
    onToggle: (Boolean) -> Unit,
    onDraftChange: (String) -> Unit,
    onAutoSave: () -> Unit,
    onClear: () -> Unit
) {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentDraft by rememberUpdatedState(draft)
    val currentSavedText by rememberUpdatedState(savedText)
    val currentSaving by rememberUpdatedState(saving)
    val currentOnAutoSave by rememberUpdatedState(onAutoSave)

    var lastFlushedDraft by remember(draft) { mutableStateOf<String?>(null) }
    val flushIfDirty: () -> Unit = {
        val draftToFlush = currentDraft
        if (currentEnabled && draftToFlush != currentSavedText && !currentSaving && lastFlushedDraft != draftToFlush) {
            lastFlushedDraft = draftToFlush
            currentOnAutoSave()
        }
    }
    val latestFlush by rememberUpdatedState(flushIfDirty)

    var lastObservedDraft by remember { mutableStateOf(draft) }
    LaunchedEffect(enabled, draft) {
        // 初始脏草稿可能来自宿主同步，只有本次页面会话内真正的内容变更才启动防抖。
        if (draft == lastObservedDraft) return@LaunchedEffect
        lastObservedDraft = draft
        if (!enabled || draft == savedText || saving) return@LaunchedEffect
        delay(INTENTION_AUTO_SAVE_DEBOUNCE_MS)
        latestFlush()
    }

    DisposableEffect(Unit) {
        onDispose { latestFlush() }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.settingsEntryRow().testTag(SettingsTags.ROW_INTENTION),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SettingsRowLabel("持续意图")
            SettingsSwitch(
                checked = enabled,
                label = "启用持续意图",
                onCheckedChange = onToggle
            )
        }
        AnimatedVisibility(
            visible = enabled,
            enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)) +
                expandVertically(LoveBrainMotion.snappySpring()),
            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) +
                shrinkVertically(LoveBrainMotion.snappySpring())
        ) {
            PanelField(
                inputId = "settings_intention",
                value = draft,
                placeholder = "输入希望军师参考的意图…",
                inputEvents = inputEvents,
                onChange = onDraftChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = Gap.md)
                    .onFocusChanged { focusState ->
                        if (!focusState.hasFocus) {
                            latestFlush()
                        }
                    }
                    .testTag(SettingsTags.INTENTION_INPUT),
                maxLines = 4,
                trailingAction = {
                    AnimatedVisibility(
                        visible = draft.isNotEmpty(),
                        enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)) +
                            scaleIn(
                                animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
                                initialScale = 0.8f
                            ),
                        exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) +
                            scaleOut(
                                animationSpec = tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing),
                                targetScale = 0.8f
                            )
                    ) {
                        SettingsIntentionClearButton(onClick = onClear)
                    }
                }
            )
        }
    }
}

@Composable
private fun SettingsIntentionClearButton(onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressScale by panelPressScale(interaction)
    Box(
        modifier = Modifier
            .size(Dimens.ClearTouchSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "清空持续意图",
                onClick = onClick
            )
            .testTag(SettingsTags.INTENTION_CLEAR)
            .semantics { contentDescription = "清空持续意图" },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = LbIcons.Close,
            contentDescription = null,
            modifier = Modifier
                .size(Dimens.ClearIconSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
            tint = palette.textSecondary
        )
    }
}

/**
 * 「费用统计」紧凑卡片区：全部 5 项静态展示，不轮播。
 *
 * · 第一行（3 列等宽）：今日（主题高亮）/ 本次 / 首字（null 显示 `—`）
 * · 第二行（2 列等宽）：累计（`N次`）/ 已统计
 * · 数值统一使用 `TABULAR_NUMS` 等宽数字；`usageStat == null` 显示简洁「暂无费用统计」占位。
 */
@Composable
private fun SettingsUsageCard(
    usageStat: FloatingUsageStat?,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(Radius.Lg)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.Transparent, shape)
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), shape)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        if (usageStat == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "暂无费用统计",
                    modifier = Modifier.testTag(SettingsTags.USAGE_EMPTY),
                    style = Type.LabelMedium,
                    color = palette.textSecondary,
                    maxLines = 1
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Gap.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Gap.sm)
                ) {
                    SettingsUsageStatCell(
                        label = "今日",
                        value = usageStat.todayCost,
                        highlight = true,
                        modifier = Modifier.weight(1f).testTag(SettingsTags.USAGE_TODAY)
                    )
                    SettingsUsageStatCell(
                        label = "本次",
                        value = usageStat.lastCost,
                        highlight = false,
                        modifier = Modifier.weight(1f).testTag(SettingsTags.USAGE_LAST)
                    )
                    SettingsUsageStatCell(
                        label = "首字",
                        value = usageStat.firstTokenSeconds ?: "—",
                        highlight = false,
                        modifier = Modifier.weight(1f).testTag(SettingsTags.USAGE_FIRST_TOKEN)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Gap.sm)
                ) {
                    SettingsUsageStatCell(
                        label = "累计",
                        value = "${usageStat.generateCount}次",
                        highlight = false,
                        modifier = Modifier.weight(1f).testTag(SettingsTags.USAGE_COUNT)
                    )
                    SettingsUsageStatCell(
                        label = "已统计",
                        value = usageStat.totalCost,
                        highlight = false,
                        modifier = Modifier.weight(1f).testTag(SettingsTags.USAGE_TOTAL)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsUsageStatCell(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val cellShape = RoundedCornerShape(Radius.Md)
    Column(
        modifier = modifier
            .clip(cellShape)
            .background(panelSurfaceColor(palette.soft, surfaceAlpha), cellShape)
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha * 0.8f), cellShape)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label $value" },
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = Type.LabelSmall,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = Type.StatValue,
            color = if (highlight) palette.accentDeep else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
