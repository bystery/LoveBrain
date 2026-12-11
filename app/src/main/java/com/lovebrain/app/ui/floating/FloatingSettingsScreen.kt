package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.home.HomeSwitch
import kotlin.math.roundToInt

/**
 * 悬浮窗整窗设置页（紧凑分组族）。
 *
 * 这一页只把宿主交下来的读数画成分组行，再把写操作原样发回 [onIntent]；不读 service、data，
 * 也不替宿主判断"该不该隐藏/该不该停窗"——[onTemporarilyHide] 与 [onCloseWindow] 由主控接好。
 * 每一条写操作都对应一条持久化意图（含[持续意图]的"关闭后保留文字"），宿主的回执沿原链返回，
 * 这一页不缓存第二份、也不吞掉任何一条写 intent。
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
    val palette = LoveBrainTheme.colors
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 当前人物：与紧凑顶栏共用同一份切换行，写口是 SelectPerson 一条。
        SettingsGroup("当前人物", LbIcons.Person) {
            FloatingPersonSwitcher(
                people = state.people,
                activePersonId = state.activePerson?.id,
                onSelect = { onIntent(FloatingIntent.SelectPerson(it)) }
            )
        }

        SettingsGroup("持续意图", LbIcons.Supplement) {
            SettingsSwitch("启用持续意图", intention.enabled) {
                onIntent(FloatingIntent.TogglePersistentIntention(it))
            }
            PanelField(
                "settings_intention", state.intentionDraft, "例如：自然收尾并铺垫周末见面", inputEvents,
                onChange = { onIntent(FloatingIntent.UpdatePersistentIntentionDraft(it)) },
                maxLines = 3
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    "启用后用于生成回复，关闭后保留文字。",
                    Modifier.weight(1f), style = PanelMicro, color = palette.muted
                )
                PanelAction(
                    "清空意图",
                    onClick = { onIntent(FloatingIntent.ClearPersistentIntention) },
                    enabled = state.intentionDraft.isNotEmpty() || intention.text.isNotEmpty(), height = 25.dp
                )
                PanelAction(
                    "保存",
                    onClick = { onIntent(FloatingIntent.SavePersistentIntention) },
                    enabled = state.intentionDraft != intention.text && !state.intentionSaving, height = 25.dp,
                    primary = true
                )
            }
        }

        SettingsGroup("外观与显示", LbIcons.Palette) {
            SettingsRow("主题 · 跟随主应用") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(9.dp).background(palette.accent, CircleShape))
                    SettingsValue(state.theme.displayName)
                }
            }
            SettingsRow("悬浮窗透明度") {
                OpacityControl(settings.backdropOpacityPercent) { onIntent(FloatingIntent.UpdateBackdropOpacity(it)) }
            }
            SettingsRow("悬浮球大小") {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    BubbleSizeLabels.forEach { (size, label) ->
                        PanelAction(
                            label, onClick = { onIntent(FloatingIntent.UpdateBubbleSize(size)) },
                            selected = size == settings.bubbleSizeDp, height = 25.dp, shape = CircleShape,
                            horizontalPadding = 7.dp
                        )
                    }
                }
            }
        }

        SettingsGroup("交互行为", LbIcons.Gear) {
            SettingsSwitch("点击窗外自动收起", settings.autoCollapseOutside) {
                onIntent(FloatingIntent.UpdateAutoCollapseOutside(it))
            }
            SettingsSwitch("自动捕获消息", state.captureSettings?.requestedEnabled == true,
                enabled = state.captureSettings != null) {
                onIntent(FloatingIntent.UpdateAutoCapture(it))
            }
            SettingsRow("默认回复卡片排列") {
                ReplyLayoutOptions(settings.replyCardLayout, onIntent)
            }
        }

        SettingsGroup("关联人物数据", LbIcons.BadgeBook) {
            SettingsRow("已归档对话") {
                SettingsValue(when {
                    state.archivedRoundCount != null -> "${state.archivedRoundCount} 轮"
                    state.activePerson == null -> "未关联人物"
                    else -> "读取中"
                })
            }
            PanelAction("打开主应用的供应商设置", onClick = onOpenAppPage, height = 28.dp)
        }

        // 窗口操作：临时隐藏只改可见性、保留位置；关闭窗口走宿主那条停止链。
        // 两颗都把后果交给宿主，页内不存任何"是否隐藏/是否停窗"的本地态。
        SettingsGroup("窗口操作", LbIcons.Eye) {
            PanelAction(
                "临时隐藏", onClick = onTemporarilyHide,
                modifier = Modifier.fillMaxWidth(), height = 30.dp, outlined = true
            )
            PanelAction(
                "关闭窗口", onClick = onCloseWindow,
                modifier = Modifier.fillMaxWidth(), height = 30.dp, outlined = true
            )
        }
    }
}

/**
 * 当前人物切换的紧凑横排行：设置页与主控的紧凑顶栏共用这一份。
 *
 * 只读 [people] / [activePersonId] 两组读数，选中时把 [PersonId] 原样交给 [onSelect]。
 * 这是纯 UI 件——不碰 service、data，也不自己决定选谁；空列表给出可读占位而不是画一排空胶囊。
 * 主控在紧凑顶栏里可直接复用本函数，写口同样接 `FloatingIntent.SelectPerson`。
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

private val BubbleSizeLabels = mapOf(
    BubbleSizeTier.SMALL_DP to "小",
    BubbleSizeTier.STANDARD_DP to "标准",
    BubbleSizeTier.LARGE_DP to "大"
)

@Composable
private fun SettingsGroup(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val palette = LoveBrainTheme.colors
    PanelCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(25.dp).background(palette.soft, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, Modifier.size(15.dp), tint = palette.accentDeep)
            }
            Text(title, style = PanelLabel.copy(fontWeight = FontWeight.Bold), color = palette.dark)
        }
        HorizontalDivider(color = palette.line)
        content()
    }
}

@Composable
private fun SettingsRow(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 33.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = PanelLabel, color = LoveBrainTheme.colors.dark)
        content()
    }
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    SettingsRow(label) {
        HomeSwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { onCheckedChange(!checked) },
            modifier = Modifier.semantics { contentDescription = label }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpacityControl(opacity: Int, onOpacityChange: (Int) -> Unit) {
    val palette = LoveBrainTheme.colors
    val transparency = PanelBackdropOpacity.transparencyOf(opacity)
    val transparencyRange = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MAX_PERCENT).toFloat()..
        PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MIN_PERCENT).toFloat()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Slider(
            value = transparency.toFloat(),
            onValueChange = { value ->
                val updated = PanelBackdropOpacity.fromTransparencyPercent(value.roundToInt())
                if (updated != opacity) onOpacityChange(updated)
            },
            modifier = Modifier.width(92.dp).height(32.dp).testTag(FloatingTags.OPACITY).semantics {
                contentDescription = "悬浮窗透明度"
                stateDescription = "${transparency}%"
            },
            valueRange = transparencyRange,
            steps = PanelBackdropOpacity.steps.size - 2,
            thumb = { Box(Modifier.size(13.dp).background(palette.action, CircleShape)) },
            track = { slider ->
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val stroke = size.height
                    val from = if (rtl) size.width else 0f
                    val to = if (rtl) 0f else size.width
                    val fraction = (slider.value - transparencyRange.start) /
                        (transparencyRange.endInclusive - transparencyRange.start)
                    val progress = from + (to - from) * fraction
                    drawLine(palette.ringTrack, Offset(from, center.y), Offset(to, center.y), stroke, StrokeCap.Round)
                    if (fraction > 0f) {
                        drawLine(palette.action, Offset(from, center.y), Offset(progress, center.y), stroke, StrokeCap.Round)
                    }
                }
            }
        )
        SettingsValue("${transparency}%")
    }
}

@Composable
private fun SettingsValue(value: String) {
    Text(
        value, style = PanelLabel.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
        color = LoveBrainTheme.colors.accentDeep, maxLines = 1
    )
}
