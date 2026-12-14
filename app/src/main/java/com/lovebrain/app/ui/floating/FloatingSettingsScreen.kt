package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.FloatingTokens142 as T
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import kotlin.math.roundToInt

/**
 * 悬浮窗整窗设置页（v1.4.2「显示 / 内容 / 悬浮助手」三组骨架的移植）。
 *
 * 版面照 142 `ui/panel/settings/LoveBrainSettingsContent.kt`：全页只有三张组外框，**组名画在框外**，
 * 框内只排行与分隔线。横向内缩的唯一主人是组外框，于是同组里标签的左缘、控件的右缘各自对齐同一条线。
 * 行只渲染一行（`settingsEntryRow`：铺满宽 + 版式下限 48dp），不画外框、不垫横向 padding。
 *
 * 三组与 142 的对应：
 * · 「显示」：透明度滑杆 / 图标大小三档 / 回复卡片两档。v1.5 独有的主题只读值、点击窗外收起、
 *   自动捕获也并入本组尾（142 没有这三项，但不另起第四组）；
 * · 「内容」：142 是「当前知识库」，v1.5 按人物组织数据 ⇒ 文案微调为「当前人物」，样式沿用
 *   142 的"库名 + › 展开列表"（[PersonOptionLine] 即 142 `KbOptionLine`）；持续意图 = 开关 + 同行输入与保存；
 * · 「悬浮助手」：v1.5 没有服务开关 Intent（启停归宿主），本组承载已归档对话、供应商设置入口、
 *   临时隐藏与关闭窗口。
 *
 * 无状态：全部读数来自 [FloatingUiState]，写操作原样发回 [onIntent]（零新增 Intent）；
 * [onOpenAppPage] / [onTemporarilyHide] / [onCloseWindow] 由宿主接。页头（返回 / 标题 / 收起）归宿主
 * `FloatingPanel`，本页不画第二颗。
 *
 * 颜色 / 圆角 / 字阶全部取 [FloatingTokens142]（142 亮色令牌），不随主应用 5 套主题变色。
 * 间距不借 HEAD 的 `Spacing`（档位与 142 同名不同值），本文件按 142 `Spacing` 的数落成私有常量。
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
    val activePerson = state.activePerson
    // 142 `.content{padding:5px 10px 17px}`：顶 4 / 底 16；组间呼吸由组名那一行给，不另堆 Spacer
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(top = Gap.sm, bottom = Gap.xl)
    ) {
        SettingsGroupTitle("显示", Modifier.testTag(SettingsTags.GROUP_DISPLAY))
        SettingsGroupCard(Modifier.testTag(SettingsTags.CARD_DISPLAY)) {
            // v1.5 独有（142 无）：只读值，放首行
            SettingsValueEntry(label = "主题 · 跟随主应用", value = state.theme.displayName)
            SettingsRowDivider()
            SettingsOpacityEntry(settings.backdropOpacityPercent) { onIntent(FloatingIntent.UpdateBackdropOpacity(it)) }
            SettingsRowDivider()
            SettingsBubbleSizeEntry(settings.bubbleSizeDp) { onIntent(FloatingIntent.UpdateBubbleSize(it)) }
            SettingsRowDivider()
            SettingsReplyLayoutEntry(settings.replyCardLayout) { onIntent(FloatingIntent.UpdateReplyCardLayout(it)) }
            SettingsRowDivider()
            SettingsSwitchEntry(
                label = "点击窗外自动收起", checked = settings.autoCollapseOutside,
                onCheckedChange = { onIntent(FloatingIntent.UpdateAutoCollapseOutside(it)) }
            )
            SettingsRowDivider()
            SettingsSwitchEntry(
                label = "自动捕获消息", checked = state.captureSettings?.requestedEnabled == true,
                enabled = state.captureSettings != null,
                onCheckedChange = { onIntent(FloatingIntent.UpdateAutoCapture(it)) }
            )
        }

        SettingsGroupTitle("内容", Modifier.testTag(SettingsTags.GROUP_CONTENT))
        SettingsGroupCard(Modifier.testTag(SettingsTags.CARD_CONTENT)) {
            SettingsPersonEntry(
                people = state.people,
                activePersonId = activePerson?.id,
                activeName = activePerson?.name,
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

        SettingsGroupTitle("悬浮助手", Modifier.testTag(SettingsTags.GROUP_ASSISTANT))
        SettingsGroupCard(Modifier.testTag(SettingsTags.CARD_ASSISTANT)) {
            SettingsValueEntry(label = "已归档对话", value = when {
                state.archivedRoundCount != null -> "${state.archivedRoundCount} 轮"
                activePerson == null -> "未关联人物"
                else -> "读取中"
            })
            SettingsRowDivider()
            SettingsActionEntry(label = "打开主应用的供应商设置", onClick = onOpenAppPage)
            SettingsRowDivider()
            // 142 这一行只有一颗"开/关"开关；v1.5 是两件事——临时隐藏只改可见性（服务继续）、
            // 关闭窗口走宿主那条停止链。不合并成一颗开关（合并会丢掉「临时隐藏」），
            // 左侧照 142 排"标签 + 状态行"，右侧两颗胶囊。两颗都把后果交给宿主。
            SettingsAssistantEntry(onTemporarilyHide = onTemporarilyHide, onCloseWindow = onCloseWindow)
        }
    }
}

/**
 * 当前人物切换的紧凑横排行：宿主紧凑顶栏（[FloatingPanel] 的 `PanelHeader`）在用这一份。
 *
 * 只读 [people] / [activePersonId] 两组读数，选中时把 [PersonId] 原样交给 [onSelect]。
 * 这是纯 UI 件——不碰 service、data，也不自己决定选谁；空列表给出可读占位而不是画一排空胶囊。
 * 设置页正文已改走 142 的「当前人物 + › 展开列表」（[SettingsPersonEntry]），本函数只服务顶栏，
 * 顶栏换 142 皮归页头那一包，这里保持原样。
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

// ═══ 142 间距（`core/designsystem/Spacing.kt`，与 HEAD 的 Spacing 同名不同值，故私有） ═══
private object Gap {
    val xs = 2.dp
    val sm = 4.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp
}

/** 142 `SettingsRowDimens` + `SettingsSliderDimens`：只在这一族行里成立的形状参数。 */
private object Dimens {
    /** 行版式下限 = 142 `AppDimens.TOUCH_TARGET_MIN_DP`。 */
    val RowMin = 48.dp
    /** 分段轨道容器内缩 / 格间距 / 单字档最小格宽 / 两字档最小格宽。 */
    val TrackPadding = 3.dp
    val TrackGap = 2.dp
    val CellMinWidth = 37.dp
    val CellMinWidthCompact = 49.dp
    /** 分段格可见高 28 + 上下各 3。 */
    val TrackVisible = 34.dp
    /** 透明度滑杆：轨 4 / 球 15 / 白圈 2 / 最大宽 125 / 读数最小宽 27。 */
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
    /** 实心动作按钮可见高 = 142 `AppDimens.INPUT_ROW_HEIGHT_DP`。 */
    val ActionHeight = 36.dp
    const val ArrowFontSizeSp = 17
}

/** 本页 testTag 锚点（142 `settings-*` 同名）。 */
private object SettingsTags {
    const val GROUP_DISPLAY = "settings-group-display"
    const val GROUP_CONTENT = "settings-group-content"
    const val GROUP_ASSISTANT = "settings-group-assistant"
    const val CARD_DISPLAY = "settings-card-display"
    const val CARD_CONTENT = "settings-card-content"
    const val CARD_ASSISTANT = "settings-card-assistant"
    const val SWITCH_TRACK = "settings-switch-track"
    const val SWITCH_THUMB = "settings-switch-thumb"
    const val ROW_OPACITY = "settings-row-opacity"
    const val ROW_SIZE = "settings-row-size"
    const val ROW_REPLY = "settings-row-reply"
    const val ROW_PERSON = "settings-row-person"
    const val ROW_INTENTION = "settings-row-intention"
    const val ROW_ASSISTANT = "settings-row-assistant"
    const val PERSON_OPTIONS = "settings-person-options"
    const val PERSON_OPTION = "settings-person-option"
    const val INTENT_SAVE = "settings-save-button"
}

/** 142 `LbChipStyles.segmentedPill` 一格：可见 28dp、透明底、选中实心主色。 */
private object SegmentCell {
    val Height = 28.dp
    val Shape = RoundedCornerShape(T.RadiusSm)
}

@Composable
private fun SettingsGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        // labelSmall 10sp + SemiBold + TextSecondary；原型 `.section-title{padding:10px 5px 7px}` 收到 8/8/4
        modifier = modifier.padding(top = Gap.md, bottom = Gap.md, start = Gap.sm),
        style = T.LabelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = T.TextSecondary
    )
}

/** 142 `settingsEntryGroupCard`：圆角 lg + SurfaceCard + 1dp Border + 横 12 竖 2。 */
@Composable
private fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(T.RadiusLg)
    Column(
        modifier.fillMaxWidth().clip(shape).background(T.SurfaceCard, shape)
            .border(1.dp, T.Border, shape).padding(horizontal = Gap.lg, vertical = Gap.xs)
    ) { content() }
}

/** 142 `SettingsRowDivider`：1dp BorderLight，比外框描边浅一档。 */
@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(thickness = 1.dp, color = T.BorderLight)
}

/** 142 `settingsEntryRow`：铺满宽 + 版式下限；不画外框、不垫横向 padding。 */
private fun Modifier.settingsEntryRow(): Modifier = fillMaxWidth().heightIn(min = Dimens.RowMin)

/** 142 `LbRowLabel`：labelLarge 12sp Medium + TextPrimary，单行省略，自然宽。 */
@Composable
private fun SettingsRowLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = T.LabelLarge, color = T.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * 36×20 开关（142 `ui/home/ProviderSection.kt` 的 `MiniSwitch` 原样）。
 * 外层 ≥48 见方只买热区与语义（`toggleable` + `Role.Switch`），里面那颗 36×20 胶囊才是看得见的样子。
 */
@Composable
private fun SettingsSwitch(
    checked: Boolean,
    label: String,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier.heightIn(min = Dimens.RowMin).widthIn(min = Dimens.RowMin)
            .toggleable(
                value = checked, enabled = enabled, role = Role.Switch,
                interactionSource = interaction, indication = null, onValueChange = onCheckedChange
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        SettingsSwitchTrack(checked)
    }
}

/** 142 `MiniSwitchTrack`：纯视觉，不带点击与语义。 */
@Composable
private fun SettingsSwitchTrack(checked: Boolean) {
    Box(
        Modifier.size(Dimens.SwitchTrackWidth, Dimens.SwitchTrackHeight)
            .testTag(SettingsTags.SWITCH_TRACK)
            .clip(CircleShape).background(if (checked) T.Primary else T.Neutral300.copy(alpha = 0.5f))
    ) {
        Box(
            Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(Dimens.SwitchThumbInset).size(Dimens.SwitchThumb)
                .testTag(SettingsTags.SWITCH_THUMB)
                .shadow(1.dp, CircleShape).clip(CircleShape).background(T.White)
        )
    }
}

/** 「标签 ……… [开关]」一行。 */
@Composable
private fun SettingsSwitchEntry(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.settingsEntryRow(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SettingsRowLabel(label)
        SettingsSwitch(checked = checked, label = label, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

/** 「标签 ……… 值」只读行：值走 labelMedium 11sp + TextSecondary，右对齐省略。 */
@Composable
private fun SettingsValueEntry(label: String, value: String) {
    Row(Modifier.settingsEntryRow(), verticalAlignment = Alignment.CenterVertically) {
        SettingsRowLabel(label)
        Spacer(Modifier.weight(1f))
        Text(
            value, Modifier.weight(1f, fill = false), style = T.LabelMedium, color = T.TextSecondary,
            textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** 「标签 ……………… ›」整行可点：142 知识库那一行的脸，用作动作入口。 */
@Composable
private fun SettingsActionEntry(label: String, onClick: () -> Unit) {
    Row(
        Modifier.settingsEntryRow().clip(RoundedCornerShape(T.RadiusSm))
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SettingsRowLabel(label)
        Text("›", fontSize = Dimens.ArrowFontSizeSp.sp, color = T.TextHint, maxLines = 1)
    }
}

/**
 * 透明度滑杆（142 `SettingsOpacityEntry` 原样）：label + 细轨滑杆 + 百分比读数。
 * 屏上是**真透明度**（0% = 完全不透明），盘上与回调仍是**不透明度**；换算只走 [PanelBackdropOpacity] 那对镜像口。
 * 拖动途中按 5% 吸附。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsOpacityEntry(opacityPercent: Int, onOpacityChange: (Int) -> Unit) {
    val transparentEnd = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MIN_PERCENT)
    val opaqueEnd = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MAX_PERCENT)
    var draggingTransparency by remember { mutableStateOf<Int?>(null) }
    val shownTransparency = (draggingTransparency ?: PanelBackdropOpacity.transparencyOf(opacityPercent))
        .coerceIn(opaqueEnd, transparentEnd)
    val percentReadout = "$shownTransparency%"
    val sliderName = "透明度 $percentReadout"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.settingsEntryRow().testTag(SettingsTags.ROW_OPACITY)
    ) {
        SettingsRowLabel("透明度")
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(Gap.sm))
        Slider(
            value = shownTransparency.toFloat(),
            onValueChange = { next ->
                // 142 的预览/提交分离：拖动只改本行读数，松手才发一次现有持久化 Intent。
                draggingTransparency = PanelBackdropOpacity.transparencyOf(
                    PanelBackdropOpacity.fromTransparencyPercent(next.roundToInt())
                )
            },
            onValueChangeFinished = {
                val transparency = draggingTransparency ?: shownTransparency
                draggingTransparency = null
                val stepped = PanelBackdropOpacity.fromTransparencyPercent(transparency)
                if (stepped != opacityPercent) onOpacityChange(stepped)
            },
            valueRange = opaqueEnd.toFloat()..transparentEnd.toFloat(),
            steps = 0,
            thumb = {
                Canvas(Modifier.size(Dimens.Thumb)) {
                    val ring = Dimens.ThumbRing.toPx()
                    val outer = Dimens.Thumb.toPx() / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(T.White, outer, center)
                    drawCircle(T.Primary, outer - ring, center)
                }
            },
            track = { state ->
                val range = state.valueRange
                val span = range.endInclusive - range.start
                val filled = if (span <= 0f) 0f else ((state.value - range.start) / span).coerceIn(0f, 1f)
                Canvas(Modifier.fillMaxWidth().height(Dimens.Track)) {
                    val centerY = size.height / 2f
                    val stroke = Dimens.Track.toPx()
                    drawLine(T.BorderLight, Offset(0f, centerY), Offset(size.width, centerY), stroke, StrokeCap.Round)
                    if (filled > 0f) {
                        drawLine(T.Primary, Offset(0f, centerY), Offset(size.width * filled, centerY), stroke, StrokeCap.Round)
                    }
                }
            },
            // 先 widthIn 封顶再 fillMaxWidth：反过来 weight 会把约束钉成 min=max，收不回 125
            modifier = Modifier.widthIn(max = Dimens.SliderMaxWidth).fillMaxWidth().heightIn(min = Dimens.RowMin)
                .testTag(FloatingTags.OPACITY)
                .semantics { contentDescription = sliderName; stateDescription = percentReadout }
        )
        Spacer(Modifier.width(Gap.sm))
        Text(
            percentReadout, Modifier.widthIn(min = Dimens.ReadoutMinWidth), style = T.LabelMedium,
            color = T.TextHint, textAlign = TextAlign.Right, maxLines = 1
        )
    }
}

/** 分段轨道（142 `SettingsSegmentedPill`）：`SurfaceInset` 浅底 34dp 高，格子透明，选中才实心。 */
@Composable
private fun SettingsSegmentedPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.heightIn(min = Dimens.RowMin).drawBehind {
            val strip = Dimens.TrackVisible.toPx()
            drawRoundRect(
                color = T.SurfaceInset,
                topLeft = Offset(0f, (size.height - strip) / 2f),
                size = Size(size.width, strip),
                cornerRadius = CornerRadius(T.RadiusMd.toPx())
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

/** 分段的一格（142 `LbChipStyles.segmentedPill`）：可见 28dp，外盒垫到 48 只买热区；选中 `Primary` 底白字。 */
@Composable
private fun SettingsSegmentCell(
    label: String,
    isSelected: Boolean,
    minWidth: Dp,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed) 0.94f else 1f
    Box(
        Modifier.heightIn(min = Dimens.RowMin)
            .clickable(
                interactionSource = interaction, indication = null,
                role = Role.Tab, enabled = true, onClick = onClick
            )
            .semantics { selected = isSelected },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.widthIn(min = minWidth).height(SegmentCell.Height).graphicsLayer {
                scaleX = scale; scaleY = scale
            }.clip(SegmentCell.Shape)
                .background(if (isSelected) T.Primary else T.Transparent, SegmentCell.Shape)
                // 静息与选中都不描边（142 `border = T.Transparent`）：格子带描边会读成独立按钮
                .border(1.dp, T.Transparent, SegmentCell.Shape)
                .padding(horizontal = Gap.md),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, style = T.LabelMedium, maxLines = 1,
                color = if (isSelected) T.White else T.TextHint,
                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal
            )
        }
    }
}

/** 「图标大小」：小 / 标准 / 大 三档分段，档位真值取自 [BubbleSizeTier]。 */
@Composable
private fun SettingsBubbleSizeEntry(sizeDp: Int, onSizeChange: (Int) -> Unit) {
    // 142：宿主读数是普通取值、没有可观察通道，所以点一下先按同一把尺及时重绘；读回值到了再让位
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
 * 「当前人物」：默认一行——左标签，右当前人物名 + 箭头（收起 `›` / 展开 `⌄`），**整行可点**展开列表。
 * 展开态只是屏幕上的开合（不落盘）；名字只在切换真的落地后才跟着换，不预涂。
 *
 * 与 142 的一处有意不同：142 的库行在"一本库都没有"时整行 `return`。这里保留 v1.5 的可读占位
 * 「还没有人物档案」——整行消失会让用户以为设置页少了东西，而一颗点开是空的行更糟。
 */
@Composable
private fun SettingsPersonEntry(
    people: List<PersonSummary>,
    activePersonId: PersonId?,
    activeName: String?,
    onSelect: (PersonId) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val hasPeople = people.isNotEmpty()
    // 展开永远可用——哪怕只有当前这一个，也要让用户点得开看到"扫描就剩这一个"（142 同款）
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.settingsEntryRow().clip(RoundedCornerShape(T.RadiusSm))
                .clickable(enabled = hasPeople, role = Role.Button, onClickLabel = "切换当前人物") {
                    expanded = !expanded
                }
                .testTag(SettingsTags.ROW_PERSON)
        ) {
            SettingsRowLabel("当前人物")
            Row(
                Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End
            ) {
                Text(
                    activeName ?: if (hasPeople) "" else "还没有人物档案",
                    Modifier.weight(1f), style = T.LabelMedium, color = T.TextSecondary,
                    textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (hasPeople) {
                    Text(
                        if (expanded) "⌄" else "›", Modifier.padding(start = Gap.xs),
                        fontSize = Dimens.ArrowFontSizeSp.sp, color = T.TextHint, maxLines = 1
                    )
                }
            }
        }
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().padding(top = Gap.sm, bottom = Gap.md).testTag(SettingsTags.PERSON_OPTIONS)
            ) {
                SettingsRowDivider()
                people.forEach { person ->
                    PersonOptionLine(person.name, isCurrent = person.id == activePersonId) {
                        expanded = false
                        onSelect(person.id)
                    }
                }
            }
        }
    }
}

/** 展开列表里的一行（142 `KbOptionLine`）：当前项 `PrimaryLight` 底 + `PrimaryDark` 字且按不动。 */
@Composable
private fun PersonOptionLine(name: String, isCurrent: Boolean, onPick: () -> Unit) {
    val shape = RoundedCornerShape(T.RadiusSm)
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.RowMin).clip(shape)
            .background(if (isCurrent) T.PrimaryLight else T.Transparent, shape)
            .clickable(enabled = !isCurrent, role = Role.Button, onClick = onPick)
            .padding(horizontal = Gap.md, vertical = Gap.xs)
            .testTag(SettingsTags.PERSON_OPTION),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            name, Modifier.fillMaxWidth(), style = T.LabelMedium,
            color = if (isCurrent) T.PrimaryDark else T.TextHint, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 「持续意图」：开关行 + 其下紧跟的兄弟段（同框、不画分隔线）——单行输入 + 「保存」+「清空意图」。
 *
 * 与 142 的一处有意不同：142 关着时输入段整段不组合。v1.5 的写口支持"关着也能改草稿并保存"
 * （`SavePersistentIntention` 以当前开关值原样写回，`PanelTouchTargetTest` 守着这条契约），
 * 所以这一段**常驻**；开关只决定意图是否注入生成，不决定草稿能不能编辑。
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
            LbFieldInput(
                value = draft, onValueChange = onDraftChange, placeholder = "输入希望军师参考的意图…",
                onInputIntent = { inputEvents.request("settings_intention") },
                onFocusChange = { inputEvents.focusChanged("settings_intention", it) },
                textStyle = T.LabelMedium, modifier = Modifier.weight(1f)
            )
            SettingsSolidAction(
                "保存", onClick = onSave, enabled = draft != savedText && !saving,
                modifier = Modifier.testTag(SettingsTags.INTENT_SAVE)
            )
            SettingsSolidAction("清空意图", onClick = onClear, enabled = draft.isNotEmpty() || savedText.isNotEmpty())
        }
    }
}

/**
 * 动作芯片：实心档（142 `LbChipStyles.actionSolid`，`Primary` 底白字）或描边档（`actionOutline`，
 * 透明底 + `Border` 描边 + `TextPrimary` 字）。可见高 36dp、圆角 md 10dp，外盒垫到 48 只买热区。
 */
@Composable
private fun SettingsSolidAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    outlined: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed) 0.96f else 1f
    val shape = RoundedCornerShape(T.RadiusMd)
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
                .background(if (outlined) T.Transparent else T.Primary, shape)
                // 实心档描边与底同色（142 `border = Primary`）：同一条链，无分支
                .border(1.dp, if (outlined) T.Border else T.Primary, shape)
                .padding(horizontal = Gap.lg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, style = T.LabelMedium, maxLines = 1,
                color = if (outlined) T.TextPrimary else T.White, fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * 「悬浮助手」组里的窗口动作行（142 `SettingsAssistantEntry` 的脸）：左侧一竖排 = 行标签 + 10sp 状态读数，
 * 右侧是动作。142 这里只有一颗开/关；v1.5 拆成「临时隐藏」（服务继续）与「关闭窗口」（停服务）两颗，
 * 整行不接点击，会点的只有行尾这两颗。
 */
@Composable
private fun SettingsAssistantEntry(
    onTemporarilyHide: () -> Unit,
    onCloseWindow: () -> Unit
) {
    Row(
        Modifier.settingsEntryRow().testTag(SettingsTags.ROW_ASSISTANT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Gap.sm)
    ) {
        Column(Modifier.weight(1f)) {
            SettingsRowLabel("悬浮助手")
            Text(
                // 本页只由存活中的 OverlayPanelWindow 组合；关闭窗口后宿主立即销毁整窗，故这里不是第二份服务状态。
                "运行中", Modifier.padding(top = Gap.xs),
                style = T.LabelSmall, color = T.TextHint, maxLines = 1
            )
        }
        SettingsSolidAction("临时隐藏", onClick = onTemporarilyHide, enabled = true, outlined = true)
        SettingsSolidAction("关闭窗口", onClick = onCloseWindow, enabled = true)
    }
}
