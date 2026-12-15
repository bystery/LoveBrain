package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.knowledge.PersonPortrait
import kotlin.math.roundToInt

/**
 * 悬浮窗整窗设置页：「显示 / 内容」两组（参考 phase7 `styles.css` 的
 * `.settings-page` / `.settings-section` / `.settings-row`）。
 *
 * v1.5 精简后的页面：
 * · 「显示」：透明度滑杆（自绘、拖动**实时**回调预览）/ 图标大小三档 / 回复卡片两档；
 *   「主题 · 跟随主应用」只读行、「点击窗外自动收起」、「自动捕获消息」与整个「悬浮助手」组
 *   都已在这次重构里删除——主题即主 App 主题（颜色全量取 [LoveBrainTheme.colors]，
 *   不再引用 `FloatingTokens142` 的任何蓝灰硬编码），悬浮助手相关动作归宿主页头。
 * · 「内容」：当前人物（头像胶囊 + 展开带头像列表）与持续意图。
 *
 * [onOpenAppPage] / [onTemporarilyHide] / [onCloseWindow] 已无页内入口，但**签名保留**：
 * 宿主 `FloatingPanel` 的接线不动，合回时不产生跨文件改动。
 *
 * 无状态：全部读数来自 [FloatingUiState]，写操作原样发回 [onIntent]（零新增 Intent）。
 * 页头（返回 / 标题 / 收起）归宿主 `FloatingPanel`，本页不画第二颗。
 *
 * 分组卡照 CSS：1dp line 细描边、13dp 圆角、底色透明——杜绝实心白块
 * 叠加在透明外框上，也零黑影（无 `.shadow`）。所有可点件 `indication = null`，关闭波纹。
 */
@Composable
internal fun FloatingSettingsScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit,
    onTemporarilyHide: () -> Unit,
    onCloseWindow: () -> Unit
) {
    val settings = state.settings
    val intention = settings.persistentIntention
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(top = Gap.sm, bottom = Gap.xl)
    ) {
        SettingsGroupTitle("显示", Modifier.testTag(SettingsTags.GROUP_DISPLAY))
        SettingsGroupCard(Modifier.testTag(SettingsTags.CARD_DISPLAY)) {
            SettingsOpacityEntry(settings.backdropOpacityPercent) { onIntent(FloatingIntent.UpdateBackdropOpacity(it)) }
            SettingsRowDivider()
            SettingsBubbleSizeEntry(settings.bubbleSizeDp) { onIntent(FloatingIntent.UpdateBubbleSize(it)) }
            SettingsRowDivider()
            SettingsReplyLayoutEntry(settings.replyCardLayout) { onIntent(FloatingIntent.UpdateReplyCardLayout(it)) }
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
                onSave = { onIntent(FloatingIntent.SavePersistentIntention) },
                onClear = { onIntent(FloatingIntent.ClearPersistentIntention) }
            )
        }
    }
}

/**
 * 当前人物切换的紧凑横排：宿主紧凑顶栏（[FloatingPanelHeader142]）在用这一份。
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
        Text("还没有人物档案", style = PanelMicro, color = LoveBrainTheme.colors.muted)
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
    val xs = 2.dp
    val sm = 4.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp
}

/** 页面几何：行版式 / 分段 / 自绘滑杆 / 开关 / 动作按钮。 */
private object Dimens {
    /** 行版式下限 = `AppDimens.TOUCH_TARGET_MIN_DP`。 */
    val RowMin = 48.dp
    /** 分段轨道容器内缩 / 格间距 / 单字档最小格宽 / 两字档最小格宽。 */
    val TrackPadding = 3.dp
    val TrackGap = 2.dp
    val CellMinWidth = 37.dp
    val CellMinWidthCompact = 49.dp
    /** 分段格可见高 28 + 上下各 3。 */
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
    /** 实心动作按钮可见高 = `AppDimens.INPUT_ROW_HEIGHT_DP`。 */
    val ActionHeight = 36.dp
    const val ArrowFontSizeSp = 17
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
}

/** 本页 testTag 锚点。 */
private object SettingsTags {
    const val GROUP_DISPLAY = "settings-group-display"
    const val GROUP_CONTENT = "settings-group-content"
    const val CARD_DISPLAY = "settings-card-display"
    const val CARD_CONTENT = "settings-card-content"
    const val SWITCH_TRACK = "settings-switch-track"
    const val SWITCH_THUMB = "settings-switch-thumb"
    const val ROW_OPACITY = "settings-row-opacity"
    const val ROW_SIZE = "settings-row-size"
    const val ROW_REPLY = "settings-row-reply"
    const val ROW_PERSON = "settings-row-person"
    const val ROW_INTENTION = "settings-row-intention"
    const val PERSON_OPTIONS = "settings-person-options"
    const val PERSON_OPTION = "settings-person-option"
    const val INTENT_SAVE = "settings-save-button"
}

/** 分段的一格：可见 28dp、透明底、选中实心主题色。 */
private object SegmentCell {
    val Height = 28.dp
    val Shape = RoundedCornerShape(Radius.Sm)
}

@Composable
private fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        // 原型 `.section-title{padding:10px 5px 7px}` 收到 8/8/4
        modifier = modifier.padding(top = Gap.md, bottom = Gap.md, start = Gap.sm),
        style = Type.LabelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = LoveBrainTheme.colors.textSecondary
    )
}

/** 分组卡：1dp line 细描边 + 13dp 圆角 + 透明底（照 `.settings-section`），无投影。 */
@Composable
private fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Radius.Lg)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Color.Transparent, shape)
            .border(1.dp, palette.line, shape).padding(horizontal = Gap.lg, vertical = Gap.xs)
    ) { content() }
}

/** 行分隔线：line 再淡一档（`.settings-row` 的 `line 75%`）。 */
@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(thickness = 1.dp, color = LoveBrainTheme.colors.line.copy(alpha = 0.75f))
}

/** 设置行：铺满宽 + 版式下限；不画外框、不垫横向 padding。 */
private fun Modifier.settingsEntryRow(): Modifier = fillMaxWidth().heightIn(min = Dimens.RowMin)

/** 行标签：labelLarge 12sp Medium + textPrimary，单行省略，自然宽。 */
@Composable
private fun SettingsRowLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = Type.LabelLarge, color = LoveBrainTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * 36×20 开关（`ProviderSection.MiniSwitch` 的几何）。外层 ≥48 见方只买热区与语义
 * （`toggleable` + `Role.Switch`），里面那颗 36×20 胶囊才是看得见的样子。开=主题色，关=line。
 */
@Composable
private fun SettingsSwitch(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier.heightIn(min = Dimens.RowMin).widthIn(min = Dimens.RowMin)
            .toggleable(
                value = checked, role = Role.Switch,
                interactionSource = interaction, indication = null, onValueChange = onCheckedChange
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(Dimens.SwitchTrackWidth, Dimens.SwitchTrackHeight)
                .testTag(SettingsTags.SWITCH_TRACK)
                .clip(CircleShape).background((if (checked) palette.action else palette.line).copy(alpha = surfaceAlpha))
        ) {
            Box(
                Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(Dimens.SwitchThumbInset).size(Dimens.SwitchThumb)
                    .testTag(SettingsTags.SWITCH_THUMB)
                    .clip(CircleShape).background(Color.White)
            )
        }
    }
}

/**
 * 透明度滑杆（自绘）：label + 细轨滑杆 + 百分比读数。
 *
 * 屏上是**真透明度**（0% = 完全不透明），盘上与回调仍是**不透明度**；换算只走 [PanelBackdropOpacity]
 * 那对镜像口，范围动态取 `MIN_PERCENT..MAX_PERCENT`。轨道与居中圆点都画在同一只 [androidx.compose.foundation.Canvas]
 * 里——球心恒在轨道中线上，不再有 Material3 Slider 那种 thumb 被钉在 TopStart 的偏移。
 *
 * **拖动即提交**：每跨过一格（5% 吸附）就实时回调 [onOpacityChange]，宿主当场刷窗口透明度，
 * 所见即所得；连续落在同一格不重发。点击轨道任意位置同效。
 */
@Composable
private fun SettingsOpacityEntry(opacityPercent: Int, onOpacityChange: (Int) -> Unit) {
    val palette = LoveBrainTheme.colors
    val transparentEnd = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MIN_PERCENT)
    val opaqueEnd = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MAX_PERCENT)
    val span = transparentEnd - opaqueEnd
    val emitOpacity by rememberUpdatedState(onOpacityChange)
    // 拖动预览（屏上真透明度）与"本条手势已提交过的格位"；松手即清——宿主回写读数落地后，
    // 下一条手势从干净状态起步，起点在已持久化的那一格也照常提交。
    var draggingTransparency by remember { mutableStateOf<Int?>(null) }
    var lastStepped by remember { mutableStateOf<Int?>(null) }
    val shownTransparency = draggingTransparency ?: PanelBackdropOpacity.transparencyOf(opacityPercent)
    val percentReadout = "$shownTransparency%"
    val sliderName = "透明度 $percentReadout"
    val commitStepped: (Int) -> Unit = { stepped ->
        draggingTransparency = PanelBackdropOpacity.transparencyOf(stepped)
        if (lastStepped != stepped) {
            lastStepped = stepped
            emitOpacity(stepped)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.settingsEntryRow().testTag(SettingsTags.ROW_OPACITY)
    ) {
        SettingsRowLabel("透明度")
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(Gap.sm))
        Box(
            Modifier
                // 先 widthIn 封顶再 fillMaxWidth：反过来 weight 会把约束钉成 min=max，收不回 125。
                // 高度给 40dp 触控下限，内部 Canvas 固定 28dp 可视高、由 contentAlignment 居中——
                // 轨道与球心始终落在行中线上，不再有 M3 Slider 的 thumb 钉在 TopStart 的偏移。
                .widthIn(max = Dimens.SliderMaxWidth).fillMaxWidth().heightIn(min = PanelTouch.MIN)
                .testTag(FloatingTags.OPACITY)
                .semantics {
                    // 无障碍：当进度条读（真透明度轴），宿主测试与读屏都走 SetProgress 这一条口
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        shownTransparency.toFloat(), opaqueEnd.toFloat()..transparentEnd.toFloat()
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
                        },
                        onDragCancel = {
                            draggingTransparency = null
                            lastStepped = null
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
            Canvas(Modifier.fillMaxWidth().height(Dimens.SliderVisible)) {
                val centerY = size.height / 2f
                val stroke = Dimens.Track.toPx()
                val radius = Dimens.Thumb.toPx() / 2f
                val start = radius
                val end = (size.width - radius).coerceAtLeast(start + 1f)
                drawLine(palette.line, Offset(start, centerY), Offset(end, centerY), stroke, StrokeCap.Round)
                val thumbX = start + (end - start) * fraction
                if (fraction > 0f) {
                    drawLine(palette.action, Offset(start, centerY), Offset(thumbX, centerY), stroke, StrokeCap.Round)
                }
                // 球心恒在轨道中线上：两颗圆都画在 centerY，白圈包主题色芯
                drawCircle(Color.White, radius, Offset(thumbX, centerY))
                drawCircle(palette.action, (radius - Dimens.ThumbRing.toPx()).coerceAtLeast(0f), Offset(thumbX, centerY))
            }
        }
        Spacer(Modifier.width(Gap.sm))
        Text(
            percentReadout, Modifier.widthIn(min = Dimens.ReadoutMinWidth), style = Type.LabelMedium,
            color = palette.accentDeep, textAlign = TextAlign.Right, maxLines = 1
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

/** 分段轨道（`.reply-layout-switch` 的皮）：soft 浅底 34dp 高，格子透明，选中才实心；底色跟面板透明度一起淡。 */
@Composable
private fun SettingsSegmentedPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Row(
        modifier.heightIn(min = Dimens.RowMin).drawBehind {
            val strip = Dimens.TrackVisible.toPx()
            drawRoundRect(
                color = palette.soft.copy(alpha = surfaceAlpha),
                topLeft = Offset(0f, (size.height - strip) / 2f),
                size = Size(size.width, strip),
                cornerRadius = CornerRadius(Radius.Md.toPx())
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

/** 分段的一格：可见 28dp，外盒垫到 48 只买热区；选中主题色实心底白字，无波纹。 */
@Composable
private fun SettingsSegmentCell(
    label: String,
    isSelected: Boolean,
    minWidth: Dp,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed) 0.94f else 1f
    Box(
        Modifier.heightIn(min = Dimens.RowMin)
            .clickable(
                interactionSource = interaction, indication = null,
                role = Role.Tab, onClick = onClick
            )
            .semantics { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.widthIn(min = minWidth).height(SegmentCell.Height).graphicsLayer {
                scaleX = scale; scaleY = scale
            }.clip(SegmentCell.Shape)
                .background(
                    (if (isSelected) palette.action else Color.Transparent).copy(alpha = LocalPanelSurfaceAlpha.current),
                    SegmentCell.Shape
                )
                .border(1.dp, Color.Transparent, SegmentCell.Shape)
                .padding(horizontal = Gap.md),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, style = Type.LabelMedium, maxLines = 1,
                color = if (isSelected) Color.White else palette.textHint,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
            )
        }
    }
}

/** 「图标大小」：小 / 标准 / 大 三档分段，档位真值取自 [BubbleSizeTier]。 */
@Composable
private fun SettingsBubbleSizeEntry(sizeDp: Int, onSizeChange: (Int) -> Unit) {
    // 宿主读数是普通取值、没有可观察通道，所以点一下先按同一把尺及时重绘；读回值到了再让位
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
                SettingsSegmentCell(label, isSelected = dp == selectedDp, minWidth = Dimens.CellMinWidth,
                    onClick = { onSizeChange(dp); selectedDp = BubbleSizeTier.snapDp(dp) })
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
            SettingsSegmentCell("上下", isSelected = layout == ReplyCardLayout.VERTICAL,
                minWidth = Dimens.CellMinWidthCompact, onClick = { onLayoutChange(ReplyCardLayout.VERTICAL) })
            SettingsSegmentCell("左右", isSelected = layout == ReplyCardLayout.HORIZONTAL,
                minWidth = Dimens.CellMinWidthCompact, onClick = { onLayoutChange(ReplyCardLayout.HORIZONTAL) })
        }
    }
}

/**
 * 「当前人物」：默认一行——左标签，右**头像胶囊**（与主页顶部那颗同款：soft 底 + line 描边 +
 * 16dp 圆头像 + 名字 + 箭头），**整行可点**展开列表。展开态只是屏幕上的开合（不落盘）；
 * 名字只在切换真的落地后才跟着换，不预涂。
 *
 * 一处有意不同：原型在"一条档案都没有"时整行不画。这里保留可读占位
 * 「还没有人物档案」——整行消失会让用户以为设置页少了东西。
 */
@Composable
private fun SettingsPersonEntry(
    people: List<PersonSummary>,
    active: PersonSummary?,
    onSelect: (PersonId) -> Unit
) {
    val palette = LoveBrainTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val hasPeople = people.isNotEmpty()
    val rowInteraction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.settingsEntryRow().clip(RoundedCornerShape(Radius.Sm))
                .clickable(
                    enabled = hasPeople, role = Role.Button, onClickLabel = "切换当前人物",
                    interactionSource = rowInteraction, indication = null
                ) { expanded = !expanded }
                .testTag(SettingsTags.ROW_PERSON)
        ) {
            SettingsRowLabel("当前人物")
            Spacer(Modifier.weight(1f))
            if (hasPeople) {
                PersonPill(
                    name = people.firstOrNull { it.id == active?.id }?.name
                        ?: active?.name ?: "选择人物",
                    avatarIndex = people.firstOrNull { it.id == active?.id }?.avatarIndex
                        ?: active?.avatarIndex ?: 0,
                    photoPath = active?.photoPath,
                    expanded = expanded
                )
            } else {
                Text("还没有人物档案", style = Type.LabelMedium, color = palette.textHint, maxLines = 1)
            }
        }
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().padding(top = Gap.sm, bottom = Gap.md).testTag(SettingsTags.PERSON_OPTIONS)
            ) {
                SettingsRowDivider()
                people.forEach { person ->
                    PersonOptionLine(person, isCurrent = person.id == active?.id) {
                        expanded = false
                        onSelect(person.id)
                    }
                }
            }
        }
    }
}

/** 人物胶囊（主页顶部同款）：soft 底 + 1dp line 描边全圆角，16dp 圆头像 + 名字 + 开合箭头。 */
@Composable
private fun PersonPill(name: String, avatarIndex: Int, photoPath: String?, expanded: Boolean) {
    val palette = LoveBrainTheme.colors
    val pillShape = RoundedCornerShape(Radius.Full)
    Row(
        Modifier.clip(pillShape).background(palette.soft.copy(alpha = LocalPanelSurfaceAlpha.current), pillShape)
            .border(1.dp, palette.line, pillShape)
            .padding(horizontal = Gap.lg, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.size(16.dp).clip(CircleShape)) {
            PersonPortrait(avatarIndex, photoPath, Modifier.matchParentSize(), maxEdgePx = 96)
        }
        Text(
            name, Modifier.weight(1f, fill = false), style = Type.LabelMedium,
            color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(if (expanded) "⌄" else "›", fontSize = Dimens.ArrowFontSizeSp.sp, color = palette.textHint, maxLines = 1)
    }
}

/** 展开列表里的一行：20dp 圆头像 + 名字；当前项 accentSoft 柔底 + accent 细描边且按不动。 */
@Composable
private fun PersonOptionLine(person: PersonSummary, isCurrent: Boolean, onPick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Radius.Sm)
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.RowMin).clip(shape)
            .background(
                (if (isCurrent) palette.accentSoft else Color.Transparent).copy(alpha = LocalPanelSurfaceAlpha.current),
                shape
            )
            .border(1.dp, if (isCurrent) palette.accent else Color.Transparent, shape)
            .clickable(
                enabled = !isCurrent, role = Role.Button,
                interactionSource = interaction, indication = null, onClick = onPick
            )
            .padding(horizontal = Gap.md, vertical = Gap.xs)
            .testTag(SettingsTags.PERSON_OPTION),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gap.sm)
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape)) {
            PersonPortrait(person.avatarIndex, person.photoPath, Modifier.matchParentSize(), maxEdgePx = 96)
        }
        Text(
            person.name, Modifier.weight(1f), style = Type.LabelMedium,
            color = if (isCurrent) palette.accentDeep else palette.textSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 「持续意图」：开关行 + 其下紧跟的兄弟段（同框、不画分隔线）——单行输入 + 「保存」+「清空意图」。
 *
 * 写口支持"关着也能改草稿并保存"（`SavePersistentIntention` 以当前开关值原样写回），
 * 所以这一段**常驻**；开关只决定意图是否注入生成。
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
    onSave: () -> Unit,
    onClear: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.settingsEntryRow().testTag(SettingsTags.ROW_INTENTION),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SettingsRowLabel("持续意图")
            SettingsSwitch(
                checked = enabled, label = "启用持续意图",
                onCheckedChange = { onToggle(it) }
            )
        }
        Row(
            Modifier.settingsEntryRow(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Gap.sm)
        ) {
            CompositionLocalProvider(LocalLoveBrainPalette provides panelFieldPalette(LoveBrainTheme.colors)) {
                LbFieldInput(
                    value = draft, onValueChange = onDraftChange, placeholder = "输入希望军师参考的意图…",
                    onInputIntent = { inputEvents.request("settings_intention") },
                    onFocusChange = { inputEvents.focusChanged("settings_intention", it) },
                    textStyle = Type.LabelMedium, modifier = Modifier.weight(1f)
                )
            }
            SettingsSolidAction(
                "保存", onClick = onSave, enabled = draft != savedText && !saving,
                modifier = Modifier.testTag(SettingsTags.INTENT_SAVE)
            )
            SettingsSolidAction("清空意图", onClick = onClear, enabled = draft.isNotEmpty() || savedText.isNotEmpty(), outlined = true)
        }
    }
}

/**
 * 动作芯片：实心档（主题色底白字）或描边档（透明底 + line 描边 + textSecondary 字）。
 * 可见高 36dp、圆角 10dp，外盒垫到 48 只买热区；无波纹，按压 0.96 缩放。
 */
@Composable
private fun SettingsSolidAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    outlined: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed) 0.96f else 1f
    val shape = RoundedCornerShape(Radius.Md)
    Box(
        modifier.heightIn(min = Dimens.RowMin).widthIn(min = Dimens.RowMin)
            .clickable(
                interactionSource = interaction, indication = null,
                role = Role.Button, enabled = enabled, onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.height(Dimens.ActionHeight).graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(shape)
                .background(
                    (if (!outlined && enabled) palette.action else Color.Transparent).copy(alpha = LocalPanelSurfaceAlpha.current),
                    shape
                )
                .border(1.dp, if (outlined || !enabled) palette.line else palette.action, shape)
                .padding(horizontal = Gap.lg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, style = Type.LabelMedium, maxLines = 1,
                color = when {
                    outlined -> if (enabled) palette.textSecondary else palette.textHint
                    enabled -> Color.White
                    else -> palette.textHint
                },
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
