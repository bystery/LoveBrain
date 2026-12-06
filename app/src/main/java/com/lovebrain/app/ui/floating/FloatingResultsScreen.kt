package com.lovebrain.app.ui.floating

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.ReplyCandidate
import kotlinx.coroutines.launch

@Composable
internal fun FloatingResultsScreen(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val round = state.round as? RoundState.Results
    if (round == null || round.visibleCandidates.isEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text("暂无候选回复", style = LoveBrainText.Body, color = palette.textPrimary)
            PanelAction("返回建议", onClick = { onIntent(FloatingIntent.SwitchScreen(PanelScreen.INITIAL)) })
        }
        return
    }

    val layout = state.settings.replyCardLayout
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("已选 ${round.selectedIds.size} 条", color = palette.textSecondary, style = LoveBrainText.Caption)
            ReplyLayoutOptions(layout, onIntent)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(round.batchIndex, round.visibleCandidates.first().id, layout) {
                if (layout == ReplyCardLayout.VERTICAL) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(round.visibleCandidates, key = { it.id.value }) {
                            ReplyCard(it, round, onIntent, onCopy)
                        }
                    }
                } else {
                    HorizontalReplies(round, onIntent, onCopy)
                }
            }
        }

        if (!state.providerReady && !round.hasNextLocalBatch && !state.generating) {
            ProviderMissing(onOpenAppPage)
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Text("${round.batchIndex + 1}/${round.totalBatches}", style = LoveBrainText.Caption, color = palette.textSecondary)
            val label = when {
                state.generating -> "停止生成"
                round.hasNextLocalBatch -> "换一批"
                else -> "重新生成"
            }
            PanelAction(
                label,
                onClick = {
                    val action = when {
                        state.generating -> FloatingIntent.StopGeneration
                        round.hasNextLocalBatch -> FloatingIntent.NextLocalBatch
                        else -> FloatingIntent.RegenerateReply
                    }
                    onIntent(action)
                },
                modifier = Modifier.weight(1f),
                enabled = state.generating || round.hasNextLocalBatch || state.providerReady
            )
            PanelAction(
                "下一轮", onClick = { onIntent(FloatingIntent.NextRound) },
                modifier = Modifier.weight(1f), primary = true, enabled = !state.generating
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HorizontalReplies(
    round: RoundState.Results,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit
) {
    val candidates = round.visibleCandidates
    val pager = rememberPagerState(pageCount = { candidates.size })
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(maxWidth * 0.82f),
                pageSpacing = Spacing.sm,
                verticalAlignment = Alignment.Top,
                key = { candidates[it].id.value }
            ) { page ->
                ReplyCard(
                    candidates[page], round, onIntent, onCopy,
                    Modifier.verticalScroll(rememberScrollState())
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            candidates.indices.forEach { index ->
                PanelAction(
                    if (index == pager.currentPage) "●" else "○",
                    onClick = { scope.launch { pager.animateScrollToPage(index) } },
                    modifier = Modifier.testTag(FloatingTags.REPLY_PAGE + index),
                    selected = index == pager.currentPage,
                    accessibilityLabel = "第 ${index + 1} 条候选"
                )
            }
        }
    }
}

@Composable
private fun ReplyCard(
    candidate: ReplyCandidate,
    round: RoundState.Results,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val selected = candidate.id in round.selectedIds
    val feedback = round.feedbackMap[candidate.id] ?: candidate.feedback
    var menuOpen by remember(candidate.id) { mutableStateOf(false) }
    PanelCard(
        modifier.fillMaxWidth().selectable(selected, role = Role.Checkbox,
            onClick = { onIntent(FloatingIntent.ToggleSelectCandidate(candidate.id)) })
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Box(
                Modifier.width(32.dp)
                    .background(if (selected) palette.accent else palette.soft, CircleShape)
                    .padding(vertical = Spacing.xs)
                    .testTag(FloatingTags.TONE + candidate.id.value),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    candidate.tone, color = if (selected) palette.card else palette.accent,
                    style = LoveBrainText.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(candidate.text, Modifier.weight(1f), color = palette.textPrimary, style = LoveBrainText.Body)
            if (selected) Text("✓", color = palette.accent, style = LoveBrainText.Body)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PanelCopy(candidate.text, onCopy, "复制回复")
            PanelAction(
                "…", onClick = { menuOpen = !menuOpen },
                modifier = Modifier.testTag(FloatingTags.FEEDBACK + candidate.id.value),
                accessibilityLabel = "回复反馈",
                selected = menuOpen
            )
        }
        if (menuOpen) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                val options = listOf("喜欢" to CandidateFeedback.LIKED, "不喜欢" to CandidateFeedback.DISLIKED)
                options.forEach { (label, option) ->
                    PanelAction(label, selected = feedback == option, onClick = {
                        onIntent(FloatingIntent.ToggleCandidateFeedback(candidate.id, option))
                        menuOpen = false
                    })
                }
            }
        }
    }
}

@Composable
internal fun ReplyLayoutOptions(layout: ReplyCardLayout, onIntent: (FloatingIntent) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        ReplyCardLayout.entries.forEach { option ->
            PanelAction(
                if (option == ReplyCardLayout.VERTICAL) "上下" else "左右",
                onClick = { onIntent(FloatingIntent.UpdateReplyCardLayout(option)) },
                selected = layout == option
            )
        }
    }
}
