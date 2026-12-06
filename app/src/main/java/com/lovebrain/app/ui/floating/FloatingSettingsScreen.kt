package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        SettingsGroup("持续意图") {
            SettingsSwitch("启用持续意图", intention.enabled) {
                onIntent(FloatingIntent.UpdatePersistentIntention(intention.text, it))
            }
            PanelField(
                "settings_intention",
                intention.text,
                "例如：自然收尾并铺垫周末见面",
                inputEvents,
                onChange = { onIntent(FloatingIntent.UpdatePersistentIntention(it, intention.enabled)) },
                maxLines = 3
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    "启用后用于生成回复，关闭后保留文字。",
                    Modifier.weight(1f), style = LoveBrainText.Caption, color = palette.textSecondary
                )
                PanelAction(
                    "清空意图",
                    onClick = { onIntent(FloatingIntent.UpdatePersistentIntention("", intention.enabled)) },
                    enabled = intention.text.isNotEmpty()
                )
            }
        }

        SettingsGroup("外观与显示") {
            SettingsValue("主题 · 跟随主应用", state.theme.displayName)
            val transparency = PanelBackdropOpacity.transparencyOf(settings.backdropOpacityPercent)
            SettingsValue("悬浮窗透明度", "$transparency%")
            Slider(
                value = transparency.toFloat(),
                onValueChange = { value ->
                    val opacity = PanelBackdropOpacity.fromTransparencyPercent(value.roundToInt())
                    if (opacity != settings.backdropOpacityPercent) onIntent(FloatingIntent.UpdateBackdropOpacity(opacity))
                },
                modifier = Modifier.testTag(FloatingTags.OPACITY).semantics {
                    contentDescription = "悬浮窗透明度"
                    stateDescription = "$transparency%"
                },
                valueRange = PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MAX_PERCENT).toFloat()..
                    PanelBackdropOpacity.transparencyOf(PanelBackdropOpacity.MIN_PERCENT).toFloat(),
                steps = PanelBackdropOpacity.steps.size - 2
            )
            Text("悬浮球大小", style = LoveBrainText.Caption, color = palette.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                for ((size, label) in BubbleSizeLabels) {
                    PanelAction(label, selected = size == settings.bubbleSizeDp,
                        onClick = { onIntent(FloatingIntent.UpdateBubbleSize(size)) })
                }
            }
        }

        SettingsGroup("交互行为") {
            SettingsSwitch("点击窗外自动收起", settings.autoCollapseOutside) {
                onIntent(FloatingIntent.UpdateAutoCollapseOutside(it))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("默认回复卡片排列", style = LoveBrainText.Caption, color = palette.textPrimary)
                ReplyLayoutOptions(settings.replyCardLayout, onIntent)
            }
        }

        SettingsGroup("关联人物数据") {
            SettingsValue("已归档对话", when {
                state.archivedRoundCount != null -> "${state.archivedRoundCount} 轮"
                state.activePerson == null -> "未关联人物"
                else -> "读取中"
            })
            PanelAction("打开主应用的供应商设置", onClick = onOpenAppPage)
        }
    }
}

private val BubbleSizeLabels = mapOf(
    BubbleSizeTier.SMALL_DP to "小",
    BubbleSizeTier.STANDARD_DP to "标准",
    BubbleSizeTier.LARGE_DP to "大"
)

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    PanelCard(Modifier.fillMaxWidth()) {
        Text(title, style = LoveBrainText.Subtitle, color = LoveBrainTheme.colors.textPrimary)
        content()
    }
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = LoveBrainText.Caption, color = LoveBrainTheme.colors.textPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = label }
        )
    }
}

@Composable
private fun SettingsValue(label: String, value: String) {
    val palette = LoveBrainTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = LoveBrainText.Caption, color = palette.textPrimary)
        Text(value, style = LoveBrainText.Caption, color = palette.textSecondary)
    }
}
