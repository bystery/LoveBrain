package com.lovebrain.app.ui.floating

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.loveBrainTabIndicator
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.ReplyCandidate
import kotlinx.coroutines.delay

/** 结果屏独有测试锚点；与 [FloatingTags] 一样由 UI 层统一暴露给单测。 */
internal object ResultsTags {
    const val LIST = "floating_results_list"
    const val CARD = "floating_reply_card_"
    const val COPY = "floating_copy_"
    const val COPY_BOX = "floating_copy_box_"
    const val PROGRESS = "floating_results_progress"
    const val REGENERATE = "floating_regenerate"
    const val STOP = "floating_stop_generation"
    const val NEXT_ROUND = "floating_next_round"
    const val PAGE_INDICATOR = "floating_page_indicator"
}

/** 复制成功后对勾停留的时长（142 `SchemeCopyFeedback.TICK_MS`）。 */
internal const val COPY_TICK_MS = 1_000L

/**
 * Phase 7 回复卡（`.reply-card`）：单行三段式，紧凑小卡。
 *
 * 旧 142 三行巨卡（158×150、阴影、12dp 内边距）整体废弃；这里逐值对齐
 * `styles.css` 的 `reply-list` / `reply-card` / `reply-main` / `copy-btn`。
 */
internal object ReplyCardDimens {
    /** 横向档固定卡宽；纵向档不读这个数（宽铺满、高按内容）。 */
    val Width = 158.dp

    /** 卡片内边距（水平 / 纵向各取 Phase 7 `padding: 3px 6px` 的量化值）。 */
    val HPad = 8.dp
    val VPad = 5.dp

    /** 卡片之间的间距（Phase 7 `reply-list gap: 5px`）。 */
    val CardSpacing = 5.dp

    /** 三段式卡内的三段间距与标签胶囊、复制钮的规格（Phase 7 `.reply-index` / `.copy-btn`）。 */
    val SegmentGap = 6.dp
    val TagHPad = 6.dp
    val TagVPad = 3.dp
    val CopyBox = 28.dp
    val CopyGlyph = 13.dp

    /** 卡内动作的按压缩放与时长（142 `lbPressCurve`：120ms，默认 FastOutSlowIn 缓动）。 */
    const val ACTION_PRESS_SCALE = 0.92f
    const val ACTION_PRESS_MS = 120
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
            Text(
                "暂无候选回复，左右滑动回到消息页添加消息",
                style = LoveBrainType.Body13, color = LoveBrainTheme.colors.muted
            )
        }
        return
    }

    val selectedId = round?.selectedId
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ReplyCardDimens.CardSpacing)) {
        val viewport = Modifier.weight(1f).fillMaxWidth()
        key(candidates.firstOrNull()?.id, layout) {
            // Phase 7：整卡与复制钮都能选中——点卡是轻量选中，复制是选中 + 写剪贴板。
            val card: @Composable (ReplyCandidate, Boolean, Modifier) -> Unit = { candidate, bounded, modifier ->
                ReplyCard(
                    candidate = candidate,
                    selected = candidate.id == selectedId,
                    enabled = !state.generating && !state.committingRound,
                    boundedHeight = bounded,
                    onIntent = onIntent,
                    modifier = modifier
                )
            }
            if (layout == ReplyCardLayout.VERTICAL) {
                if (candidates.isEmpty() && !state.generating) {
                    Text("暂无候选回复", style = LoveBrainType.Body13, color = LoveBrainTheme.colors.muted)
                }
                LazyColumn(
                    viewport.testTag(ResultsTags.LIST),
                    verticalArrangement = Arrangement.spacedBy(ReplyCardDimens.CardSpacing)
                ) {
                    items(candidates, key = { it.id.value }) { card(it, false, Modifier) }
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

/**
 * 底部动作区（Phase 7 `result-bottom`）：一行紧凑动作，不再有第二行导航、确认条或入口。
 * 「返回消息 / 放弃本轮」及其二次确认已随 Phase 7 交互收敛删除——回消息页走三态横滑。
 */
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
                height = 34.dp,
                horizontalPadding = 4.dp
            )
            PanelAction(
                "下一轮",
                onClick = { onIntent(FloatingIntent.NextRound) },
                modifier = Modifier.weight(1f).testTag(ResultsTags.NEXT_ROUND),
                primary = true,
                enabled = canCommit,
                height = 34.dp,
                horizontalPadding = 4.dp
            )
        }
    }
}

/**
 * 横向档：并排滑着读的一排紧凑卡（Phase 7 同样是横向滚动列表）。
 * 翻页器前后按钮废弃：滑动直接翻，底部只留一条「第 n / m 条」指示。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HorizontalReplies(
    candidates: List<ReplyCandidate>,
    modifier: Modifier,
    card: @Composable (ReplyCandidate, Boolean, Modifier) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val pager = rememberPagerState(pageCount = { candidates.size })
    val cardWidth = ReplyCardDimens.Width
    BoxWithConstraints(modifier) {
        HorizontalPager(
            state = pager,
            pageSize = PageSize.Fixed(cardWidth),
            pageSpacing = ReplyCardDimens.CardSpacing,
            contentPadding = PaddingValues(end = (maxWidth - cardWidth).coerceAtLeast(0.dp)),
            verticalAlignment = Alignment.Top,
            key = { candidates[it].id.value }
        ) { page ->
            card(candidates[page], true, Modifier)
        }
        Text(
            "${pager.currentPage + 1} / ${candidates.size}",
            Modifier
                .align(Alignment.BottomEnd)
                .testTag(ResultsTags.PAGE_INDICATOR)
                .background(palette.card, RoundedCornerShape(MotionTokens.RadiusSm))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = palette.accentDeep,
            style = PanelMicro
        )
    }
}

/**
 * Phase 7 回复卡（`.reply-card` + `.reply-main`）：一行三段式——
 * `[语气标签小胶囊][正文 weight(1f)][复制钮 28dp]`，纵向居中，任何情况下标签与复制钮
 * 都不会掉到第二行。选中态 = 主题色描边 + 浅色底（Phase 7 `selected` 变量的主题化翻译）。
 *
 * 点卡片或点复制钮都会派发 [FloatingIntent.ToggleSelectCandidate]；复制钮额外派发
 * [FloatingIntent.CopyCandidate]，剪贴板写入由 VM 完成，UI 不重复写。
 *
 * [boundedHeight]：横向档卡高固定、正文在卡内滚动；纵向档按内容长高，
 * 溢出交给外层列表。
 */
@Composable
private fun ReplyCard(
    candidate: ReplyCandidate,
    selected: Boolean,
    enabled: Boolean,
    boundedHeight: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    val border = if (selected) palette.accent else palette.line
    val fill = if (selected) palette.selected else palette.card
    val cardSize = if (boundedHeight) {
        Modifier.width(ReplyCardDimens.Width).heightIn(min = 38.dp)
    } else {
        Modifier.fillMaxWidth()
    }
    Row(
        modifier.then(cardSize)
            .testTag(ResultsTags.CARD + candidate.id.value)
            .clip(shape)
            .background(fill)
            .border(if (selected) 2.dp else 1.dp, border, shape)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.Button,
                onClick = { onIntent(FloatingIntent.ToggleSelectCandidate(candidate.id)) }
            )
            .padding(horizontal = ReplyCardDimens.HPad, vertical = ReplyCardDimens.VPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ReplyCardDimens.SegmentGap)
    ) {
        SchemeTag(candidate)
        Text(
            candidate.text,
            Modifier.weight(1f),
            color = palette.textPrimary,
            style = LoveBrainType.Body13.copy(fontSize = 13.sp, lineHeight = 18.sp),
            maxLines = if (boundedHeight) 20 else 6,
            overflow = TextOverflow.Ellipsis
        )
        CopyAction(candidate, enabled, onIntent)
    }
}

/** 卡片标签：小胶囊，`accentSoft` 底 + `accentDeep` 字（Phase 7 `reply-index` 的主题化翻译）。 */
@Composable
private fun SchemeTag(candidate: ReplyCandidate) {
    val palette = LoveBrainTheme.colors
    Box(
        Modifier
            .background(palette.accentSoft, RoundedCornerShape(MotionTokens.RadiusSm))
            .testTag(FloatingTags.TONE + candidate.id.value)
            .padding(horizontal = ReplyCardDimens.TagHPad, vertical = ReplyCardDimens.TagVPad)
    ) {
        Text(
            candidate.tone,
            color = palette.accentDeep,
            style = PanelLabel.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 「复制」：Phase 7 `copy-btn`——28dp 见方、7dp 圆角、13dp 字形、soft 底。
 * 点下：图标换成对勾并染成功色，[COPY_TICK_MS] 后收回；派发 `CopyCandidate`，
 * 选中由 VM 完成。触控盒 ≥ [PanelTouch.MIN]。
 */
@Composable
private fun CopyAction(
    candidate: ReplyCandidate,
    enabled: Boolean,
    onIntent: (FloatingIntent) -> Unit
) {
    val view = LocalView.current
    val palette = LoveBrainTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) ReplyCardDimens.ACTION_PRESS_SCALE else 1f,
        animationSpec = tween(ReplyCardDimens.ACTION_PRESS_MS),
        label = "copyActionScale"
    )
    var copied by remember(candidate.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPY_TICK_MS)
            copied = false
        }
    }
    val description = if (copied) "已复制" else "复制回复"
    Box(
        Modifier.sizeIn(minWidth = PanelTouch.MIN, minHeight = PanelTouch.MIN)
            .testTag(ResultsTags.COPY + candidate.id.value)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    onIntent(FloatingIntent.CopyCandidate(candidate.id))
                    copied = true
                    LoveBrainHaptics.threshold(view)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(ReplyCardDimens.CopyBox)
                .testTag(ResultsTags.COPY_BOX + candidate.id.value)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .background(if (copied) FloatingSemantics.SuccessBg else palette.soft)
                .clip(RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center
        ) {
            val glyph = Modifier.size(ReplyCardDimens.CopyGlyph)
            if (copied) {
                Icon(LbIcons.Check, contentDescription = null, glyph, tint = FloatingSemantics.SuccessInk)
            } else {
                Icon(LbIcons.Copy, contentDescription = null, glyph, tint = palette.accentDeep)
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
