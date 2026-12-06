package com.lovebrain.app.ui.floating

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MessageRole

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FloatingMessagesScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val round = state.round as? RoundState.Editing
    val messages = round?.messages.orEmpty()
    val list = rememberLazyListState()
    val latestMessage = messages.lastOrNull()?.id
    LaunchedEffect(latestMessage) {
        if (latestMessage != null) list.animateScrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (state.editingAdvisorNote) {
            PanelComposer(
                "advisor_note", state.advisorNoteDraft, "补充背景或告诉军师你的要求…", inputEvents,
                onChange = { onIntent(FloatingIntent.UpdateAdvisorNoteDraft(it)) },
                actionLabel = "确认补充", onAction = { onIntent(FloatingIntent.ConfirmAdvisorNote) }
            )
        } else {
            MessageComposer(state, inputEvents, onIntent)
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            if (messages.isEmpty()) {
                item {
                    Text(
                        "这里会显示手动添加或已捕获的消息。",
                        style = LoveBrainText.Caption,
                        color = LoveBrainTheme.colors.textSecondary
                    )
                }
            }
            items(messages, key = { it.id }) { message ->
                MessageBubble(message, !state.generating, onIntent, Modifier.animateItemPlacement())
            }
        }
        AdvisorNote(state, round?.advisorNote.orEmpty(), onIntent)

        when {
            state.generating -> PanelAction(
                "停止生成", onClick = { onIntent(FloatingIntent.StopGeneration) },
                modifier = Modifier.fillMaxWidth(), primary = true
            )
            !state.providerReady -> ProviderMissing(onOpenAppPage)
            else -> PanelAction(
                "生成回复", onClick = { onIntent(FloatingIntent.GenerateReply) },
                modifier = Modifier.fillMaxWidth(), primary = true,
                enabled = messages.isNotEmpty() && !state.editingAdvisorNote
            )
        }
    }
}

@Composable
private fun MessageBubble(
    message: CapturedMessage,
    enabled: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val mine = message.role == MessageRole.SELF
    val otherRole = if (mine) MessageRole.OTHER else MessageRole.SELF
    val role = if (mine) "我" else "对方"
    val toggle = { target: MessageRole ->
        if (target != message.role) onIntent(FloatingIntent.ToggleMessageRole(message.id, target))
    }
    val swipe = if (enabled) Modifier.swipeMessage(message.id, toggle) else Modifier
    Row(
        modifier.fillMaxWidth().testTag(FloatingTags.MESSAGE + message.id).then(swipe),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, if (mine) Alignment.End else Alignment.Start)
    ) {
        if (!mine) MessageRoleButton(role, enabled) { toggle(otherRole) }
        Text(
            message.text,
            Modifier.weight(1f, fill = false)
                .background(if (mine) palette.soft else palette.card, RoundedCornerShape(MotionTokens.RadiusMd))
                .padding(Spacing.sm),
            style = LoveBrainText.Body,
            color = palette.textPrimary
        )
        if (mine) MessageRoleButton(role, enabled) { toggle(otherRole) }
        PanelAction(
            "×", onClick = { onIntent(FloatingIntent.RemoveMessage(message.id)) },
            enabled = enabled, accessibilityLabel = "删除消息"
        )
    }
}

@Composable
private fun MessageRoleButton(role: String, enabled: Boolean, onClick: () -> Unit) {
    PanelAction(role, onClick, enabled = enabled, accessibilityLabel = "当前归属${role}，点击切换")
}

@Composable
private fun AdvisorNote(state: FloatingUiState, note: String, onIntent: (FloatingIntent) -> Unit) {
    val modifier = if (note.isNotBlank() && !state.generating) {
        Modifier.swipeMessage("advisor-note") { onIntent(FloatingIntent.ClearAdvisorNote) }
    } else {
        Modifier
    }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        PanelAction(
            if (state.editingAdvisorNote) "退出补充" else "✦ 补充给军师",
            onClick = { onIntent(FloatingIntent.SetEditingAdvisorNote(!state.editingAdvisorNote)) },
            enabled = !state.generating,
            selected = state.editingAdvisorNote
        )
        if (note.isNotBlank() || state.advisorNoteDraft.isNotBlank()) {
            PanelAction("清空", onClick = { onIntent(FloatingIntent.ClearAdvisorNote) }, enabled = !state.generating)
        }
    }
    if (note.isNotBlank() && !state.editingAdvisorNote) {
        PanelCard(modifier.fillMaxWidth()) {
            Text("我让军师注意 $note", color = LoveBrainTheme.colors.textPrimary, style = LoveBrainText.Caption)
        }
    }
}
