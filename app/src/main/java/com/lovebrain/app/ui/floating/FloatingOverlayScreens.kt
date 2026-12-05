package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.BubbleUiState
import com.lovebrain.app.viewmodel.FloatingWindowViewModel

/**
 * 悬浮球视图（使用 I09 引力图标，透明度经 PanelBackdropOpacity.effectiveAlpha 统一换算）。
 * 零 service 依赖，由 DI 装配进 OverlayBubbleWindow。
 */
@Composable
fun FloatingBubbleView(
    state: BubbleUiState,
    onBubbleClick: () -> Unit,
    onDragDelta: (Float, Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val alpha = PanelBackdropOpacity.effectiveAlpha(
        opacityPercentRaw = state.backdropOpacityPercent,
        idleDimmed = state.idleDimmed,
        readabilityFloor = true
    )
    Box(
        modifier = Modifier
            .size(state.sizeDp.dp)
            .alpha(alpha)
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onBubbleClick() })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.x, dragAmount.y)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_attraction_i09),
            contentDescription = "打开 LoveBrain 悬浮面板",
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * 悬浮窗 4 屏主壳（Worker 任务 D 施工域）：
 * - 跟随全局 5 主题（LoveBrainTheme）；
 * - 注册 Compose 焦点清理回调（供 OverlayPanelWindow.releaseInput 释放焦点）；
 * - 决策 3：RESULTS 屏不含任何改写/本地编辑框；
 * - 决策 4B：SETTINGS 屏包含独立「持续意图」开关与输入框，实时落盘并透传 INTENTION。
 */
@Composable
fun FloatingPanelRoot(
    viewModel: FloatingWindowViewModel,
    onInputFocusChange: (inputId: String, focused: Boolean) -> Unit,
    onInputIntent: (inputId: String) -> Unit,
    onClearComposeFocus: (() -> Unit) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    onCollapse: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val focusManager = LocalFocusManager.current

    LaunchedEffect(focusManager) {
        onClearComposeFocus { focusManager.clearFocus(force = true) }
    }

    LoveBrainTheme(theme = state.theme) {
        val palette = LoveBrainTheme.colors
        val bgAlpha = PanelBackdropOpacity.effectiveAlpha(
            opacityPercentRaw = state.settings.backdropOpacityPercent,
            idleDimmed = false,
            readabilityFloor = false
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(MotionTokens.RadiusLg))
                .background(palette.paper.copy(alpha = bgAlpha))
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.activePerson?.name ?: "LoveBrain 军师",
                    style = LoveBrainText.Subtitle,
                    color = palette.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Button(onClick = {
                        val next = if (state.screen == PanelScreen.SETTINGS) PanelScreen.INITIAL else PanelScreen.SETTINGS
                        viewModel.dispatch(FloatingIntent.SwitchScreen(next))
                    }) {
                        Text(if (state.screen == PanelScreen.SETTINGS) "返回" else "设置")
                    }
                    Button(onClick = onCollapse) { Text("收起") }
                }
            }

            when (state.screen) {
                PanelScreen.INITIAL -> {
                    LbFieldInput(
                        value = state.inputDraft,
                        onValueChange = { viewModel.dispatch(FloatingIntent.UpdateInputDraft(it)) },
                        placeholder = "输入或粘贴对方消息…",
                        onInputIntent = { onInputIntent("panel_input") },
                        onFocusChange = { focused -> onInputFocusChange("panel_input", focused) }
                    )
                    Text(
                        text = state.activeAdvice.title,
                        style = LoveBrainText.Subtitle,
                        color = palette.textPrimary
                    )
                    Text(
                        text = state.activeAdvice.text,
                        style = LoveBrainText.Caption,
                        color = palette.textSecondary
                    )
                }
                PanelScreen.MESSAGES -> {
                    val editing = state.round as? RoundState.Editing
                    Text(
                        text = "本轮消息：${editing?.messages?.size ?: 0} 条",
                        style = LoveBrainText.Body,
                        color = palette.textPrimary
                    )
                    Button(
                        onClick = { viewModel.dispatch(FloatingIntent.GenerateReply) },
                        enabled = !state.generating,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (state.generating) "生成中…" else "生成回复")
                    }
                }
                PanelScreen.RESULTS -> {
                    val results = state.round as? RoundState.Results
                    val visible = results?.visibleCandidates.orEmpty()
                    visible.forEach { cand ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "[${cand.tone}] ${cand.text}",
                                style = LoveBrainText.Body,
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { onCopy(cand.text) }) { Text("复制") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Button(onClick = {
                            if (results?.hasNextLocalBatch == true) {
                                viewModel.dispatch(FloatingIntent.NextLocalBatch)
                            } else {
                                viewModel.dispatch(FloatingIntent.RegenerateReply)
                            }
                        }) {
                            Text(if (results?.hasNextLocalBatch == true) "换一批" else "重新生成")
                        }
                        Button(onClick = { viewModel.dispatch(FloatingIntent.NextRound) }) {
                            Text("下一轮")
                        }
                    }
                }
                PanelScreen.SETTINGS -> {
                    Text(
                        text = "持续意图（透传至回复生成）",
                        style = LoveBrainText.Subtitle,
                        color = palette.textPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("启用持续意图", style = LoveBrainText.Body, color = palette.textPrimary)
                        Switch(
                            checked = state.settings.persistentIntention.enabled,
                            onCheckedChange = { enabled ->
                                viewModel.dispatch(
                                    FloatingIntent.UpdatePersistentIntention(
                                        text = state.settings.persistentIntention.text,
                                        enabled = enabled
                                    )
                                )
                            }
                        )
                    }
                    LbFieldInput(
                        value = state.settings.persistentIntention.text,
                        onValueChange = { txt ->
                            viewModel.dispatch(
                                FloatingIntent.UpdatePersistentIntention(
                                    text = txt,
                                    enabled = state.settings.persistentIntention.enabled
                                )
                            )
                        },
                        placeholder = "例如：自然收尾并顺便铺垫周末见面",
                        maxLines = 3,
                        onInputIntent = { onInputIntent("settings_intention") },
                        onFocusChange = { focused -> onInputFocusChange("settings_intention", focused) }
                    )
                    Button(onClick = onOpenAppPage, modifier = Modifier.fillMaxWidth()) {
                        Text("打开主应用设置")
                    }
                }
            }
        }
    }
}
