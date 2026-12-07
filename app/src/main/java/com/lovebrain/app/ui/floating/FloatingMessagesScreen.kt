package com.lovebrain.app.ui.floating

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.knowledge.PersonPortrait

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
    val note = round?.advisorNote.orEmpty()
    val list = rememberLazyListState()
    val latestMessage = messages.lastOrNull()?.id
    var deleteRevealed by remember(round?.context, state.generating) { mutableStateOf<String?>(null) }
    LaunchedEffect(latestMessage) {
        if (latestMessage != null) list.animateScrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.editingAdvisorNote) {
            PanelComposer(
                "advisor_note", state.advisorNoteDraft, "补充背景或告诉军师你的要求…", inputEvents,
                onChange = { onIntent(FloatingIntent.UpdateAdvisorNoteDraft(it)) },
                actionLabel = "确认补充", onAction = { onIntent(FloatingIntent.ConfirmAdvisorNote) },
                enabled = !state.generating, supplement = true
            )
        } else {
            MessageComposer(state, inputEvents, onIntent)
        }

        LazyColumn(
            Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 156.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Text("这里会显示手动添加或已捕获的消息。", style = PanelLabel, color = LoveBrainTheme.colors.muted)
                }
            }
            items(messages, key = { it.id }) { message ->
                MessageBubble(
                    message = message,
                    person = state.activePerson,
                    enabled = !state.generating,
                    deleteRevealed = deleteRevealed == message.id,
                    onRevealDelete = { deleteRevealed = if (deleteRevealed == message.id) null else message.id },
                    onChangeRole = {
                        deleteRevealed = null
                        onIntent(FloatingIntent.ToggleMessageRole(message.id, it))
                    },
                    onDelete = {
                        deleteRevealed = null
                        onIntent(FloatingIntent.RemoveMessage(message.id))
                    },
                    modifier = Modifier.animateItemPlacement()
                ) {
                    if (message.id == latestMessage) {
                        SupplementButton(state.editingAdvisorNote, note.isNotBlank(), !state.generating) {
                            onIntent(FloatingIntent.SetEditingAdvisorNote(!state.editingAdvisorNote))
                        }
                    }
                }
            }
        }
        if (note.isNotBlank() && !state.editingAdvisorNote) {
            AdvisorNote(note, !state.generating, onIntent)
        }

        when {
            state.generating -> PanelAction(
                "停止生成", onClick = { onIntent(FloatingIntent.StopGeneration) },
                modifier = Modifier.fillMaxWidth(), primary = true
            )
            state.editingAdvisorNote -> PanelAction(
                "确认补充", onClick = { onIntent(FloatingIntent.ConfirmAdvisorNote) },
                modifier = Modifier.fillMaxWidth(), primary = true
            )
            !state.providerReady -> ProviderMissing(onOpenAppPage)
            else -> PanelAction(
                "生成回复", onClick = { onIntent(FloatingIntent.GenerateReply) },
                modifier = Modifier.fillMaxWidth(), primary = true, enabled = messages.isNotEmpty()
            )
        }
    }
}

@Composable
private fun MessageBubble(
    message: CapturedMessage,
    person: PersonSummary?,
    enabled: Boolean,
    deleteRevealed: Boolean,
    onRevealDelete: () -> Unit,
    onChangeRole: (MessageRole) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    supplement: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val mine = message.role == MessageRole.SELF
    val otherRole = if (mine) MessageRole.OTHER else MessageRole.SELF
    val shape = if (mine) RoundedCornerShape(11.dp, 5.dp, 11.dp, 11.dp)
        else RoundedCornerShape(5.dp, 11.dp, 11.dp, 11.dp)
    val swipe = if (enabled) {
        Modifier.swipeMessage(message.id) { target ->
            if (target == message.role) onRevealDelete() else onChangeRole(target)
        }.semantics {
            customActions = listOf(CustomAccessibilityAction("删除消息") {
                onDelete()
                true
            })
        }
    } else {
        Modifier
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 26.dp).testTag(FloatingTags.MESSAGE + message.id).then(swipe),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, if (mine) Alignment.End else Alignment.Start)
    ) {
        if (mine && deleteRevealed) DeleteMessage(onDelete)
        if (!mine) MessageAvatar(person, mine = false, enabled = enabled) { onChangeRole(otherRole) }
        Text(
            message.text,
            Modifier.weight(1f, fill = false)
                .background(if (mine) FloatingSemantics.Outgoing else palette.card, shape)
                .border(1.dp, if (mine) FloatingSemantics.OutgoingLine else palette.line, shape)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            style = LoveBrainType.Body13.copy(lineHeight = 19.sp),
            color = if (mine) FloatingSemantics.OutgoingInk else palette.dark
        )
        if (mine) MessageAvatar(person = null, mine = true, enabled = enabled) { onChangeRole(otherRole) }
        if (!mine && deleteRevealed) DeleteMessage(onDelete)
        supplement()
    }
}

@Composable
private fun MessageAvatar(person: PersonSummary?, mine: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        Modifier.size(23.dp).clip(RoundedCornerShape(7.dp)).background(palette.soft)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (mine) "我，点击切换消息归属" else "对方，点击切换消息归属" },
        contentAlignment = Alignment.Center
    ) {
        if (person != null) {
            PersonPortrait(person.avatarIndex, person.photoPath, Modifier.matchParentSize(), maxEdgePx = 216)
        } else {
            Icon(LbIcons.Person, null, Modifier.size(15.dp), tint = palette.accentDeep)
        }
    }
}

@Composable
private fun DeleteMessage(onDelete: () -> Unit) {
    PanelIconButton(LbIcons.Trash, "删除消息", onDelete, size = 25.dp, radius = 7.dp,
        tint = LoveBrainTheme.colors.error)
}

@Composable
private fun SupplementButton(editing: Boolean, hasNote: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Box {
        PanelIconButton(
            LbIcons.Supplement,
            when {
                editing -> "退出补充"
                hasNote -> "修改补充"
                else -> "给军师补充"
            },
            onClick, size = 26.dp, radius = 7.dp, enabled = enabled, selected = editing,
            background = if (hasNote) palette.soft else palette.card,
            border = if (hasNote) palette.ringTrack else palette.line
        )
        if (hasNote && !editing) {
            Box(
                Modifier.align(Alignment.TopEnd).size(7.dp)
                    .background(palette.accent, CircleShape).border(1.dp, palette.card, CircleShape)
            )
        }
    }
}

@Composable
private fun AdvisorNote(note: String, enabled: Boolean, onIntent: (FloatingIntent) -> Unit) {
    val clear = { onIntent(FloatingIntent.ClearAdvisorNote) }
    val swipe = if (enabled) {
        Modifier.swipeMessage("advisor-note") { clear() }
            .semantics {
                customActions = listOf(CustomAccessibilityAction("清空补充") {
                    clear()
                    true
                })
            }
    } else {
        Modifier
    }
    Text(
        "我让军师注意 ${note}",
        Modifier.fillMaxWidth().then(swipe)
            .clickable(enabled = enabled) { onIntent(FloatingIntent.SetEditingAdvisorNote(true)) }
            .padding(horizontal = 2.dp, vertical = 3.dp),
        style = PanelLabel, color = LoveBrainTheme.colors.accentDeep,
        maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}
