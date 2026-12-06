package com.lovebrain.app.ui.floating

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.ReplyCandidate
import kotlinx.coroutines.launch

@Composable
internal fun FloatingResultsScreen(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val round = state.round as? RoundState.Results
    val candidates = round?.visibleCandidates.orEmpty()
    if (round == null || candidates.isEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("暂无候选回复", style = LoveBrainType.Body13, color = LoveBrainTheme.colors.dark)
            PanelAction("返回建议", onClick = { onIntent(FloatingIntent.SwitchScreen(PanelScreen.INITIAL)) })
        }
        return
    }

    val layout = state.settings.replyCardLayout
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        key(round.batchIndex, candidates.first().id, layout) {
            var feedbackMenu by remember { mutableStateOf<CandidateId?>(null) }
            val card: @Composable (ReplyCandidate, Modifier) -> Unit = { candidate, modifier ->
                ReplyCard(
                    candidate = candidate,
                    selected = candidate.id in round.selectedIds,
                    feedback = round.feedbackMap[candidate.id] ?: candidate.feedback,
                    menuOpen = feedbackMenu == candidate.id,
                    onSelect = { onIntent(FloatingIntent.ToggleSelectCandidate(candidate.id)) },
                    onToggleMenu = { feedbackMenu = if (feedbackMenu == candidate.id) null else candidate.id },
                    onFeedback = {
                        onIntent(FloatingIntent.ToggleCandidateFeedback(candidate.id, it))
                        feedbackMenu = null
                    },
                    onCopy = onCopy,
                    modifier = modifier
                )
            }
            val viewport = Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 218.dp)
            if (layout == ReplyCardLayout.VERTICAL) {
                LazyColumn(viewport, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(candidates, key = { it.id.value }) { card(it, Modifier) }
                }
            } else {
                HorizontalReplies(candidates, viewport, card)
            }
        }

        if (!state.providerReady && !round.hasNextLocalBatch && !state.generating) ProviderMissing(onOpenAppPage)
        ResultActions(state, round, onIntent)
    }
}

@Composable
private fun ResultActions(state: FloatingUiState, round: RoundState.Results, onIntent: (FloatingIntent) -> Unit) {
    val (label, action) = when {
        state.generating -> "停止生成" to FloatingIntent.StopGeneration
        round.hasNextLocalBatch -> "换一批" to FloatingIntent.NextLocalBatch
        else -> "重新生成" to FloatingIntent.RegenerateReply
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "${round.batchIndex + 1}/${round.totalBatches}",
            style = PanelMicro.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
            color = LoveBrainTheme.colors.muted,
            maxLines = 1
        )
        ReplyLayoutOptions(state.settings.replyCardLayout, onIntent, compact = true)
        PanelAction(
            label, onClick = { onIntent(action) }, modifier = Modifier.weight(1f),
            enabled = state.generating || round.hasNextLocalBatch || state.providerReady,
            horizontalPadding = 4.dp
        )
        PanelAction(
            "下一轮", onClick = { onIntent(FloatingIntent.NextRound) },
            modifier = Modifier.weight(1f), primary = true, enabled = !state.generating, horizontalPadding = 4.dp
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HorizontalReplies(
    candidates: List<ReplyCandidate>,
    modifier: Modifier,
    card: @Composable (ReplyCandidate, Modifier) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val pager = rememberPagerState(pageCount = { candidates.size })
    val scope = rememberCoroutineScope()
    Column(modifier) {
        BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
            val pageWidth = minOf(maxWidth * 0.82f, 270.dp)
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(pageWidth),
                pageSpacing = 8.dp,
                contentPadding = PaddingValues(end = maxWidth - pageWidth),
                verticalAlignment = Alignment.Top,
                key = { candidates[it].id.value }
            ) { page ->
                card(candidates[page], Modifier.verticalScroll(rememberScrollState()))
            }
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.Center) {
            candidates.indices.forEach { index ->
                val selected = index == pager.currentPage
                Box(
                    Modifier.size(width = 26.dp, height = 19.dp)
                        .testTag(FloatingTags.REPLY_PAGE + index)
                        .semantics { contentDescription = "第 ${index + 1} 条候选" }
                        .selectable(selected, role = Role.Tab, onClick = {
                            scope.launch { pager.animateScrollToPage(index) }
                        }),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(if (selected) 7.dp else 5.dp)
                            .background(if (selected) palette.accent else palette.ringTrack, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplyCard(
    candidate: ReplyCandidate,
    selected: Boolean,
    feedback: CandidateFeedback,
    menuOpen: Boolean,
    onSelect: () -> Unit,
    onToggleMenu: () -> Unit,
    onFeedback: (CandidateFeedback) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(if (selected) palette.selected else palette.card)
            .border(1.dp, if (selected) palette.accent else palette.line, shape)
            .selectable(selected, role = Role.Checkbox, onClick = onSelect)
            .heightIn(min = 38.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.width(26.dp).height(20.dp)
                    .background(if (selected) palette.accentSoft else palette.soft, RoundedCornerShape(6.dp))
                    .testTag(FloatingTags.TONE + candidate.id.value),
                contentAlignment = Alignment.Center
            ) {
                Text(candidate.tone, color = palette.accentDeep, style = PanelLabel,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(candidate.text, Modifier.weight(1f), color = palette.dark, style = LoveBrainType.Body13)
            PanelCopy(candidate.text, onCopy, "复制回复")
            val feedbackLabel = when (feedback) {
                CandidateFeedback.LIKED -> "回复反馈，已喜欢"
                CandidateFeedback.DISLIKED -> "回复反馈，已不喜欢"
                CandidateFeedback.NONE -> "回复反馈"
            }
            PanelIconButton(
                LbIcons.More, feedbackLabel, onToggleMenu,
                modifier = Modifier.testTag(FloatingTags.FEEDBACK + candidate.id.value),
                size = 23.dp, radius = 7.dp, glyph = 15.dp, selected = menuOpen,
                background = if (feedback == CandidateFeedback.NONE) palette.card else palette.accentSoft
            )
        }
        if (menuOpen) FeedbackOptions(feedback, onFeedback)
    }
}

private data class FeedbackOption(val label: String, val value: CandidateFeedback, val icon: Int)

private val FeedbackOptions = listOf(
    FeedbackOption("喜欢", CandidateFeedback.LIKED, R.drawable.ic_thumb_up),
    FeedbackOption("不喜欢", CandidateFeedback.DISLIKED, R.drawable.ic_thumb_down)
)

@Composable
private fun FeedbackOptions(feedback: CandidateFeedback, onFeedback: (CandidateFeedback) -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
        FeedbackOptions.forEach { option ->
            val selected = feedback == option.value
            val shape = RoundedCornerShape(7.dp)
            Row(
                Modifier.height(26.dp).clip(shape).background(if (selected) palette.accentSoft else palette.soft)
                    .selectable(selected, role = Role.Button, onClick = { onFeedback(option.value) })
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(option.icon), null, Modifier.size(13.dp), tint = palette.accentDeep)
                Text(option.label, style = PanelLabel, color = palette.accentDeep, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun ReplyLayoutOptions(
    layout: ReplyCardLayout,
    onIntent: (FloatingIntent) -> Unit,
    compact: Boolean = false
) {
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ReplyCardLayout.entries.forEach { option ->
            PanelAction(
                if (option == ReplyCardLayout.VERTICAL) "上下" else "左右",
                onClick = { onIntent(FloatingIntent.UpdateReplyCardLayout(option)) },
                selected = layout == option, height = 25.dp, shape = RoundedCornerShape(7.dp),
                horizontalPadding = if (compact) 3.dp else 7.dp
            )
        }
    }
}
