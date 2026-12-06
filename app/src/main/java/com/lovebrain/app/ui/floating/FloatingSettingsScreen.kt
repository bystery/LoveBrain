package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import com.lovebrain.app.ui.home.HomeSwitch
import kotlin.math.roundToInt

@Composable
internal fun FloatingSettingsScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val settings = state.settings
    val intention = settings.persistentIntention
    val palette = LoveBrainTheme.colors
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsGroup("持续意图", LbIcons.Supplement) {
            SettingsSwitch("启用持续意图", intention.enabled) {
                onIntent(FloatingIntent.UpdatePersistentIntention(intention.text, it))
            }
            PanelField(
                "settings_intention", intention.text, "例如：自然收尾并铺垫周末见面", inputEvents,
                onChange = { onIntent(FloatingIntent.UpdatePersistentIntention(it, intention.enabled)) },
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
                    onClick = { onIntent(FloatingIntent.UpdatePersistentIntention("", intention.enabled)) },
                    enabled = intention.text.isNotEmpty(), height = 25.dp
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
private fun SettingsSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    SettingsRow(label) {
        HomeSwitch(
            checked = checked,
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
