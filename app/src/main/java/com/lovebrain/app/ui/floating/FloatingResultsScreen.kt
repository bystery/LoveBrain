package com.lovebrain.app.ui.floating

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.loveBrainHover
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.core.designsystem.loveBrainTabIndicator
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.ReplyCandidate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 结果屏独有测试锚点；与 [FloatingTags] 一样由 UI 层统一暴露给单测。 */
internal object ResultsTags {
    const val LIST = "floating_results_list"
    const val COPY = "floating_copy_"
    const val PROGRESS = "floating_results_progress"
    const val REGENERATE = "floating_regenerate"
    const val STOP = "floating_stop_generation"
    const val NEXT_ROUND = "floating_next_round"
    const val BACK_TO_MESSAGES = "floating_back_to_messages"
    const val DISCARD = "floating_discard_round"
    const val CONFIRM_DISCARD = "floating_confirm_discard_round"
    const val KEEP_ROUND = "floating_keep_round"
}

@Composable
internal fun FloatingResultsScreen(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val round = state.round as? RoundState.Results
    val layout = state.settings.replyCardLayout
    val candidates = round?.candidates.orEmpty()

    if (round == null && candidates.isEmpty() && !state.generating) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("暂无候选回复", style = LoveBrainType.Body13, color = LoveBrainTheme.colors.dark)
            PanelAction("返回消息", onClick = { onIntent(FloatingIntent.BackToMessages) })
        }
        return
    }

    val selectedId = round?.selectedId
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val viewport = Modifier.weight(1f, fill = false).fillMaxWidth()
        key(candidates.firstOrNull()?.id, layout) {
            val card: @Composable (ReplyCandidate, Modifier) -> Unit = { candidate, modifier ->
                ReplyCard(
                    candidate = candidate,
                    selected = candidate.id == selectedId,
                    enabled = !state.generating && !state.committingRound,
                    onSelect = { onIntent(FloatingIntent.ToggleSelectCandidate(candidate.id)) },
                    onIntent = onIntent,
                    modifier = modifier
                )
            }
            if (layout == ReplyCardLayout.VERTICAL) {
                if (candidates.isEmpty() && !state.generating) {
                    Text("暂无候选回复", style = LoveBrainType.Body13, color = LoveBrainTheme.colors.dark)
                }
                LazyColumn(viewport.testTag(ResultsTags.LIST), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(candidates, key = { it.id.value }) { card(it, Modifier) }
                }
            } else if (candidates.isNotEmpty()) {
                HorizontalReplies(candidates, viewport, card)
            }
        }

        state.replyProgress?.let { IncrementalProgress(it.receivedCount, it.totalCount) }
        if (!state.providerReady && !state.generating) ProviderMissing(onOpenAppPage)
        ResultActions(state, selectedId, onIntent)
    }
}

/** 流式到达的条数是真实读数，不伪造总数、不画假进度百分比。 */
@Composable
private fun IncrementalProgress(streamed: Int, expected: Int) {
    val palette = LoveBrainTheme.colors
    Row(
        Modifier.fillMaxWidth().testTag(ResultsTags.PROGRESS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        LinearProgressIndicator(
            progress = { streamed.toFloat() / expected },
            modifier = Modifier.weight(1f).height(3.dp),
            color = palette.accent,
            trackColor = palette.ringTrack
        )
        Text(
            "已收到 $streamed / $expected 条",
            style = PanelMicro.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
            color = palette.muted,
            maxLines = 1
        )
    }
}

@Composable
private fun ResultActions(
    state: FloatingUiState,
    selectedId: CandidateId?,
    onIntent: (FloatingIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val stale = (state.round as? RoundState.Results)?.isStale == true
    val canCommit = selectedId != null && !stale && !state.generating && !state.committingRound

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (stale) {
            Text(
                "已捕获新消息，请重生成后进入下一轮",
                style = PanelMicro,
                color = palette.warning,
                maxLines = 1
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val label = if (state.generating) "停止生成" else "换一批"
            val action = if (state.generating) FloatingIntent.StopGeneration else FloatingIntent.RegenerateReply
            PanelAction(
                label,
                onClick = { onIntent(action) },
                modifier = Modifier.weight(1f)
                    .testTag(if (state.generating) ResultsTags.STOP else ResultsTags.REGENERATE),
                enabled = !state.committingRound && (state.generating || state.providerReady),
                horizontalPadding = 4.dp
            )
            PanelAction(
                "下一轮",
                onClick = { onIntent(FloatingIntent.NextRound) },
                modifier = Modifier.weight(1f).testTag(ResultsTags.NEXT_ROUND),
                primary = true,
                enabled = canCommit,
                horizontalPadding = 4.dp
            )
        }
        if (state.confirmDiscardRound) {
            // 「放弃本轮」点过一下：整行换成内联确认条，丢弃多少条候选写在明面上，
            // 真正执行的那颗做成描边样式，与旁边「继续挑选」明确区分
            val candidateCount = (state.round as? RoundState.Results)?.candidates?.size ?: 0
            Row(
                Modifier.fillMaxWidth()
                    .background(palette.soft, RoundedCornerShape(MotionTokens.RadiusSm))
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    "将丢弃 $candidateCount 条候选",
                    Modifier.weight(1f),
                    style = PanelLabel, color = palette.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                PanelAction(
                    "继续挑选",
                    onClick = { onIntent(FloatingIntent.CancelDiscardRound) },
                    modifier = Modifier.testTag(ResultsTags.KEEP_ROUND),
                    height = 28.dp, horizontalPadding = 8.dp
                )
                PanelAction(
                    "确认放弃",
                    onClick = { onIntent(FloatingIntent.ConfirmDiscardRound) },
                    modifier = Modifier.testTag(ResultsTags.CONFIRM_DISCARD),
                    height = 28.dp, horizontalPadding = 8.dp, outlined = true
                )
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ReplyLayoutOptions(state.settings.replyCardLayout, onIntent, compact = true)
                Spacer(Modifier.weight(1f))
                PanelAction(
                    "返回消息",
                    onClick = { onIntent(FloatingIntent.BackToMessages) },
                    enabled = !state.committingRound,
                    modifier = Modifier.testTag(ResultsTags.BACK_TO_MESSAGES),
                    height = 25.dp, horizontalPadding = 5.dp
                )
                PanelAction(
                    "放弃本轮",
                    onClick = { onIntent(FloatingIntent.DiscardRound) },
                    enabled = !state.committingRound,
                    modifier = Modifier.testTag(ResultsTags.DISCARD),
                    height = 25.dp, horizontalPadding = 5.dp
                )
            }
        }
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
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PanelIconButton(LbIcons.FloatingBack, "上一条候选",
                { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                enabled = pager.currentPage > 0, size = 25.dp)
            Text("${pager.currentPage + 1} / ${candidates.size}", color = palette.accentDeep, style = PanelMicro)
            PanelIconButton(LbIcons.ChevronRight, "下一条候选",
                { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                enabled = pager.currentPage < candidates.lastIndex, size = 25.dp)
        }
    }
}

/** 清爽卡片：语气 + 正文 + 复制；点击卡片本身切换单选（再点一次取消）。 */
@Composable
private fun ReplyCard(
    candidate: ReplyCandidate,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    Column(
        modifier.fillMaxWidth().loveBrainPress(enabled).clip(shape)
            .background(if (selected) palette.selected else palette.card)
            .border(1.dp, if (selected) palette.accent else palette.line, shape)
            .loveBrainHover(palette.accent, enabled)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                candidate.tone,
                Modifier
                    .background(if (selected) palette.accentSoft else palette.soft, RoundedCornerShape(6.dp))
                    .testTag(FloatingTags.TONE + candidate.id.value)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                color = palette.accentDeep, style = PanelLabel
            )
            CopyCandidateButton(candidate, enabled, onIntent)
        }
        Text(candidate.text, color = palette.dark, style = LoveBrainType.Body13)
    }
}

/**
 * 直接复制：图标形变为对勾并带回弹，触发一次轻震；选中由 CopyCandidate 意图交由 VM 完成。
 * 剪贴板写入走 VM 的 CopyText 效应，UI 不重复写。
 */
@Composable
private fun CopyCandidateButton(
    candidate: ReplyCandidate,
    enabled: Boolean,
    onIntent: (FloatingIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val view = LocalView.current
    var copyCount by remember(candidate.id) { mutableIntStateOf(0) }
    val copied = copyCount > 0
    LaunchedEffect(copyCount) {
        if (copyCount > 0) {
            delay(1_200)
            copyCount = 0
        }
    }
    PanelIconButton(
        LbIcons.Copy, if (copied) "已复制" else "复制回复",
        onClick = {
            onIntent(FloatingIntent.CopyCandidate(candidate.id))
            copyCount++
            LoveBrainHaptics.threshold(view)
        },
        modifier = Modifier.testTag(ResultsTags.COPY + candidate.id.value),
        size = 28.dp, radius = 7.dp, glyph = 15.dp, enabled = enabled,
        background = if (copied) FloatingSemantics.SuccessBg else palette.soft,
        tint = if (copied) FloatingSemantics.SuccessInk else palette.accentDeep,
        copyState = copied
    )
}

@Composable
internal fun ReplyLayoutOptions(
    layout: ReplyCardLayout,
    onIntent: (FloatingIntent) -> Unit,
    compact: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val view = LocalView.current
    Row(
        Modifier.width(if (compact) 76.dp else 100.dp).selectableGroup()
            .loveBrainTabIndicator(layout.ordinal, ReplyCardLayout.entries.size, palette.accentDeep)
            .padding(bottom = 2.dp)
    ) {
        ReplyCardLayout.entries.forEach { option ->
            PanelAction(
                if (option == ReplyCardLayout.VERTICAL) "上下" else "左右",
                onClick = {
                    if (layout != option) {
                        onIntent(FloatingIntent.UpdateReplyCardLayout(option))
                        LoveBrainHaptics.confirm(view)
                    }
                },
                modifier = Modifier.weight(1f),
                selected = layout == option, height = 25.dp, shape = RoundedCornerShape(7.dp),
                horizontalPadding = if (compact) 3.dp else 7.dp
            )
        }
    }
}
