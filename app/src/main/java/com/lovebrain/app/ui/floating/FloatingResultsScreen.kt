package com.lovebrain.app.ui.floating

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainCopyMark
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.core.designsystem.loveBrainTabIndicator
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.StreamingCandidate
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.ReplyCandidate
import kotlinx.coroutines.delay

/** 结果屏测试锚点；与 [FloatingTags] 一样由 UI 层统一暴露给单测。 */
internal object ResultsTags {
    const val LIST = "floating_results_list"
    const val LIST_CONTAINER = "floating_results_list_container"
    const val CARD = "floating_reply_card_"
    const val SELECTED_BAR = "floating_selected_bar_"
    const val SELECTED_CHECK = "floating_selected_check_"
    const val STALE_HINT = "floating_results_stale_hint"
    const val PROGRESS = "floating_results_progress"
    const val REGENERATE = "floating_regenerate"
    const val STOP = "floating_stop_generation"
    const val NEXT_ROUND = "floating_next_round"
    const val PAGE_INDICATOR = "floating_page_indicator"
    /** 生成中、首字未到的「思考中」提示卡 */
    const val THINKING = "floating_results_thinking"
    /** 正在逐字吐出的流式卡：后缀是分支键 */
    const val STREAMING = "floating_results_streaming_"
    /** 结果屏根容器：有界高度下铺满，无界高度下仅铺宽 */
    const val ROOT = "floating_results_root"
    /** 贴底区：流式卡 / 进度 / 提示 / 操作行共用，内容过高时内部让位，操作行恒在最末 */
    const val FOOTER = "floating_results_footer"
    /** 贴底操作行：停止生成 / 换一批 + 下一轮 + resizeHandle */
    const val ACTIONS = "floating_results_actions"
}

private const val EMPTY_RESULTS_HINT = "暂无候选回复，可切到顶部「消息」添加对话"

/**
 * 结果屏中段的三种形态（纯函数，供单测锁定「哪一档画哪块」）：
 * - [CANDIDATES]：已有闭合候选，画纵向列表或横向翻页；
 * - [EMPTY]：无候选且未生成，画空态提示卡；
 * - [GENERATING]：生成中但还没有闭合候选，中段不占位，思考卡 / 流式卡在贴底区。
 */
internal enum class ResultsViewport { CANDIDATES, EMPTY, GENERATING }

internal fun resolveResultsViewport(hasCandidates: Boolean, generating: Boolean): ResultsViewport = when {
    hasCandidates -> ResultsViewport.CANDIDATES
    generating -> ResultsViewport.GENERATING
    else -> ResultsViewport.EMPTY
}

/**
 * 结果屏所处轮次形态：[NO_ROUND] 为尚未开始任何轮次（无消息、无候选、未生成），不展示「换一批 / 下一轮」。
 * 只要正在生成，即使还没有轮次与候选，也按 [ACTIVE] 处理——「停止生成」必须始终有落点。
 */
internal enum class ResultsStage { NO_ROUND, ACTIVE }

internal fun resolveResultsStage(hasRound: Boolean, hasCandidates: Boolean, generating: Boolean): ResultsStage =
    if (hasRound || hasCandidates || generating) ResultsStage.ACTIVE else ResultsStage.NO_ROUND

/**
 * 贴底区是否需要「可让位」的内容块：流式卡 / 思考卡 / 进度 / 过期提示 / 供应商提示任一在场。
 * 这些块高度随状态变化，放进可让位块后操作行才能恒定完整。
 */
internal fun resultsFooterHasYieldingBlock(
    viewport: ResultsViewport,
    streaming: Boolean,
    hasProgress: Boolean,
    stale: Boolean,
    providerMissing: Boolean
): Boolean = streaming || viewport == ResultsViewport.GENERATING || hasProgress || stale || providerMissing

/**
 * 贴底区可让位块的高度上限：有界高度下它最多占可用高度的 [RESULTS_FOOTER_MAX_FRACTION]，
 * 保证候选视口在「15 条满载 + 流式卡」时仍保有可见高度，可让位块超出后内部滚动。
 * 无界高度返回 0（dp），表示不设上限。
 */
internal const val RESULTS_FOOTER_MAX_FRACTION = 0.55f

internal fun resultsFooterMaxHeight(availableHeightDp: Float, boundedHeight: Boolean): Float =
    if (boundedHeight && availableHeightDp > 0f) availableHeightDp * RESULTS_FOOTER_MAX_FRACTION else 0f

/** 回复卡与单容器列表的紧凑几何标尺。 */
internal object ReplyCardDimens {
    /** 横向档固定卡宽；纵向档不读这个数（铺满单容器宽度、高按内容自适应）。 */
    val Width = 158.dp

    /** 单容器圆角（12dp）与横向独立卡圆角。 */
    val ContainerRadius = 12.dp
    val CardRadius = 10.dp

    /** 纵向列表行内边距 / 横向卡内边距。 */
    val RowHPad = 10.dp
    val RowVPad = 7.dp
    val HPad = 8.dp
    val VPad = 6.dp

    /** 横向卡片间距 / 列表与底部区基础间距。 */
    val CardSpacing = 5.dp
    val SectionGap = 6.dp

    /** 标签与正文间距、标签胶囊内边距、流式占位胶囊最小宽、分割线与底边渐隐高度。 */
    val SegmentGap = 7.dp
    val TagHPad = 6.dp
    val TagVPad = 2.dp
    val StreamingPlaceholderTagMinWidth = 42.dp
    val DividerThickness = 0.5.dp
    val BottomFadeHeight = 14.dp

    /** 选中态左侧高亮竖条与行尾小勾尺寸。 */
    val SelectedBarWidth = 3.dp
    val SelectedBarHeight = 18.dp
    val SelectedCheckSize = 14.dp
}

private const val STREAMING_TAG_PLACEHOLDER = "灵感"

/** 单个风格标签的分层配色：[container] 为底色（渲染时再乘面板透明度），[content] 为文字色。 */
@Immutable
internal data class ReplyTagColors(
    val container: Color,
    val content: Color
)

private val SoftTagColorSlots = listOf(
    ReplyTagColors(container = Color(0xFFF8E7EA), content = Color(0xFF9C4658)),
    ReplyTagColors(container = Color(0xFFF7EFE1), content = Color(0xFF8C5D23)),
    ReplyTagColors(container = Color(0xFFE8F1E7), content = Color(0xFF3F6D45)),
    ReplyTagColors(container = Color(0xFFE9EFF5), content = Color(0xFF425C73))
)

/**
 * 动态风格标签分层配色（适配全部 5 套主 App 主题，零硬编码旧策略词表）：
 * - 「推荐」（`key == "recommended"` 或 `tone == "推荐"`）：主题深强调底 + 纯白字，作为第一视觉落点；
 * - 其余动态 2–4 字自由 tag 按标签文本稳定哈希映射到 4 组柔和低饱和色板；
 * - 标签与键均为空时回退到当前主题的 `palette.soft` + `palette.accentDeep`。
 */
internal fun replyTagColors(
    key: String?,
    tone: String,
    palette: LoveBrainPalette
): ReplyTagColors {
    val trimmedTone = tone.trim()
    if (key == "recommended" || trimmedTone == "推荐") {
        return ReplyTagColors(container = palette.action, content = Color.White)
    }
    val seed = trimmedTone.ifEmpty { key?.trim().orEmpty() }
    if (seed.isEmpty()) {
        return ReplyTagColors(container = palette.soft, content = palette.accentDeep)
    }
    val slot = ((seed.hashCode() and 0x7fffffff) % SoftTagColorSlots.size)
    return SoftTagColorSlots[slot]
}

/**
 * 结果屏，严格三段式纵向布局。
 *
 * 宿主契约：真实悬浮窗下本屏被挂载在精确固定高度的容器内（`hasBoundedHeight == true`）；
 * 部分独立单测里处于无界高度（`hasBoundedHeight == false`）。
 *
 * 每一层 Column 只含「一个 weight 中段 + 非 weight 底段」。Column 先按序测非 weight 子项
 * （每个拿 `max = 剩余全高`），再把剩余高度分给 weight 子项（可缩到 0）：
 * 所以底段必须是非 weight 且**独占第一遍**——流式卡 / 进度 / 提示若留在底段之外，
 * 会先于操作行吃掉高度把它挤成 0。动态内容全部收进贴底区，贴底区内部再做一次同样的分层：
 * 可让位块（weight，内部滚动）让路，操作行（停止生成 / 换一批 + 下一轮 + resizeHandle）恒完整贴底。
 * 无界高度下 weight 退化为贴合内容，所有区块按固有高度排列，不炸单测。
 */
@Composable
internal fun FloatingResultsScreen(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit,
    resizeHandle: (@Composable () -> Unit)? = null
) {
    val round = state.round as? RoundState.Results
    val layout = state.settings.replyCardLayout
    val candidates = round?.candidates.orEmpty()
    val selectedId = round?.selectedId
    val streaming = state.streamingCandidate
    val generating = state.generating
    val enabled = !generating && !state.committingRound

    val viewport = resolveResultsViewport(hasCandidates = candidates.isNotEmpty(), generating = generating)
    val stage = resolveResultsStage(
        hasRound = round != null,
        hasCandidates = candidates.isNotEmpty(),
        generating = generating
    )
    val providerMissing = !state.providerReady && !generating
    val stale = round?.isStale == true

    var copiedCandidateId by remember { mutableStateOf<CandidateId?>(null) }
    var copyPulse by remember { mutableIntStateOf(0) }
    var lastSelectedId by remember { mutableStateOf(selectedId) }
    LaunchedEffect(selectedId) {
        val prev = lastSelectedId
        lastSelectedId = selectedId
        if (selectedId != null && selectedId != prev) {
            copiedCandidateId = selectedId
            copyPulse++
        } else if (selectedId == null) {
            copiedCandidateId = null
        }
    }
    LaunchedEffect(copyPulse) {
        if (copyPulse > 0) {
            delay(PANEL_COPY_FEEDBACK_MS)
            copiedCandidateId = null
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().testTag(ResultsTags.ROOT)) {
        val boundedHeight = constraints.hasBoundedHeight
        // 可让位块的高度上限：有界时封顶在可用高度的 55%，候选视口恒保有其余空间。
        val footerMaxHeightDp = resultsFooterMaxHeight(maxHeight.value, boundedHeight)
        // 中段：有界高度下用 weight(1f) 填满底段让出的剩余空间，使操作行恒定贴底、绝不被挤出视口。
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (boundedHeight) Modifier.fillMaxHeight() else Modifier),
            verticalArrangement = Arrangement.spacedBy(ReplyCardDimens.SectionGap)
        ) {
            Box(
                Modifier
                    .then(if (boundedHeight) Modifier.weight(1f) else Modifier)
                    .fillMaxWidth()
            ) {
                // 只在版式真正切换时重建列表；候选增减（首卡闭合、换一批）不再丢弃整个视口，
                // 避免流式期间滚动位置被重置。
                key(layout) {
                    when (viewport) {
                        ResultsViewport.CANDIDATES -> {
                            val card: @Composable (ReplyCandidate, Boolean, Modifier) -> Unit =
                                { candidate, bounded, modifier ->
                                    ReplyCard(
                                        candidate = candidate,
                                        selected = candidate.id == selectedId,
                                        copyFeedbackActive = candidate.id == copiedCandidateId,
                                        enabled = enabled,
                                        boundedHeight = bounded,
                                        onIntent = onIntent,
                                        modifier = modifier
                                    )
                                }
                            if (layout == ReplyCardLayout.VERTICAL) {
                                VerticalReplyList(
                                    candidates = candidates,
                                    selectedId = selectedId,
                                    copyFeedbackId = copiedCandidateId,
                                    enabled = enabled,
                                    onIntent = onIntent,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                HorizontalReplies(candidates, Modifier.fillMaxWidth(), card)
                            }
                        }
                        ResultsViewport.EMPTY -> {
                            if (stage == ResultsStage.NO_ROUND) {
                                EmptyRoundCard(EMPTY_RESULTS_HINT)
                            } else {
                                EmptyResultsCard(EMPTY_RESULTS_HINT)
                            }
                        }
                        ResultsViewport.GENERATING -> Unit
                    }
                }
            }

            val hasYieldingBlock = resultsFooterHasYieldingBlock(
                viewport = viewport,
                streaming = streaming != null,
                hasProgress = state.replyProgress != null,
                stale = stale,
                providerMissing = providerMissing
            )
            // 贴底区可能完全为空（无轮次、供应商就绪、未给缩放手柄）：不组合空容器，避免多出一段尾部间距。
            if (hasYieldingBlock || stage == ResultsStage.ACTIVE || resizeHandle != null) {
                ResultsFooter(
                    state = state,
                    stage = stage,
                    viewport = viewport,
                    streaming = streaming,
                    stale = stale,
                    hasYieldingBlock = hasYieldingBlock,
                    providerMissing = providerMissing,
                    yieldingMaxHeightDp = footerMaxHeightDp,
                    boundedHeight = boundedHeight,
                    onIntent = onIntent,
                    onOpenAppPage = onOpenAppPage,
                    resizeHandle = resizeHandle
                )
            }
        }
    }
}

/**
 * 贴底区。内部同样是「weight 可让位块 + 非 weight 操作行」：
 * 流式卡 / 思考卡 / 进度 / 过期提示 / 供应商提示全部落在可让位块里（封顶 [yieldingMaxHeightDp]，超出后内部滚动），
 * 操作行永远完整贴在最底。
 */
@Composable
private fun ResultsFooter(
    state: FloatingUiState,
    stage: ResultsStage,
    viewport: ResultsViewport,
    streaming: StreamingCandidate?,
    stale: Boolean,
    hasYieldingBlock: Boolean,
    providerMissing: Boolean,
    yieldingMaxHeightDp: Float,
    boundedHeight: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit,
    resizeHandle: (@Composable () -> Unit)?
) {
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(ResultsTags.FOOTER),
        verticalArrangement = Arrangement.spacedBy(ReplyCardDimens.SectionGap)
    ) {
        if (hasYieldingBlock) {
            val yieldModifier = if (boundedHeight) Modifier.weight(1f, fill = false) else Modifier
            Column(
                Modifier
                    .then(yieldModifier)
                    .fillMaxWidth()
                    .then(
                        if (yieldingMaxHeightDp > 0f) Modifier.heightIn(max = yieldingMaxHeightDp.dp) else Modifier
                    )
                    .clipToBounds()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ReplyCardDimens.SectionGap)
            ) {
                when {
                    streaming != null -> StreamingReplyCard(streaming)
                    viewport == ResultsViewport.GENERATING -> ThinkingCard()
                }
                state.replyProgress?.let { IncrementalProgress(it.receivedCount, it.totalCount) }
                if (providerMissing) ProviderMissing(onOpenAppPage)
                if (stale) StaleHint()
            }
        }
        when (stage) {
            ResultsStage.ACTIVE -> ResultActions(
                state = state,
                hasCandidates = viewport == ResultsViewport.CANDIDATES,
                onIntent = onIntent,
                resizeHandle = resizeHandle
            )
            // 尚无轮次：不画「换一批 / 下一轮」，但缩放手柄仍要有贴底落点。
            ResultsStage.NO_ROUND -> resizeHandle?.let {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { it() }
            }
        }
    }
}

/** 「消息已更新」过期轻提示，从操作栏里提出来归入可让位块。 */
@Composable
private fun StaleHint() {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(panelSurfaceColor(palette.warning.copy(alpha = 0.14f), surfaceAlpha))
            .border(
                1.dp,
                panelBorderColor(palette.warning.copy(alpha = 0.36f), surfaceAlpha),
                RoundedCornerShape(7.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag(ResultsTags.STALE_HINT),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "消息已更新，请重生成",
            style = PanelMicro,
            color = lerp(palette.warning, palette.dark, 0.35f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 尚无轮次时的空态卡：与正式容器同圆角同浅底。 */
@Composable
private fun EmptyRoundCard(text: String) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(ReplyCardDimens.ContainerRadius)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = surfaceAlpha))
            .border(1.dp, palette.line, shape)
            .padding(horizontal = ReplyCardDimens.RowHPad, vertical = 9.dp)
    ) {
        Text(text, style = LoveBrainType.Body13, color = palette.muted)
    }
}

/**
 * 纵向单容器列表：去套娃外框与卡片间隙，外层统一 12dp 圆角浅底 + 1dp 细边框，
 * 内部条目以 0.5dp 极细分割线分隔，底边叠加 14dp 极薄渐隐遮罩消除末行文字硬截断。
 */
@Composable
private fun VerticalReplyList(
    candidates: List<ReplyCandidate>,
    selectedId: CandidateId?,
    copyFeedbackId: CandidateId?,
    enabled: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val containerShape = RoundedCornerShape(ReplyCardDimens.ContainerRadius)
    val listState = rememberLazyListState()
    val canScrollForward by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.isNotEmpty() && listState.canScrollForward
        }
    }
    val containerSurface = panelSurfaceColor(palette.card, surfaceAlpha)
    val containerBorder = panelBorderColor(palette.line, surfaceAlpha)

    Box(
        modifier
            .testTag(ResultsTags.LIST_CONTAINER)
            .clip(containerShape)
            .background(containerSurface)
            .border(1.dp, containerBorder, containerShape)
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().testTag(ResultsTags.LIST),
            state = listState
        ) {
            itemsIndexed(candidates, key = { _, item -> item.id.value }) { index, candidate ->
                val selected = candidate.id == selectedId
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(ReplyCardDimens.DividerThickness)
                            .background(containerBorder)
                    )
                }
                Box(Modifier.fillMaxWidth()) {
                    ReplyCard(
                        candidate = candidate,
                        selected = selected,
                        copyFeedbackActive = candidate.id == copyFeedbackId,
                        enabled = enabled,
                        boundedHeight = false,
                        onIntent = onIntent
                    )
                }
            }
        }
        if (canScrollForward) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(ReplyCardDimens.BottomFadeHeight)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, containerSurface)
                        )
                    )
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(ReplyCardDimens.DividerThickness)
                .background(containerBorder)
        )
    }
}

@Composable
private fun EmptyResultsCard(text: String) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(ReplyCardDimens.ContainerRadius)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(panelSurfaceColor(palette.card, surfaceAlpha))
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), shape)
            .padding(horizontal = ReplyCardDimens.RowHPad, vertical = 9.dp)
    ) {
        Text(text, style = LoveBrainType.Body13, color = palette.textSecondary)
    }
}

/**
 * 生成中、首字未到的紧凑提示卡：与正式容器同圆角、同浅底 + 三圆点交错呼吸等待态。
 */
@Composable
private fun ThinkingCard() {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(ReplyCardDimens.ContainerRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(ResultsTags.THINKING)
            .clip(shape)
            .background(panelSurfaceColor(palette.card, alpha))
            .border(1.dp, panelBorderColor(palette.line, alpha), shape)
            .padding(horizontal = ReplyCardDimens.RowHPad, vertical = ReplyCardDimens.RowVPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ReplyCardDimens.SegmentGap)
    ) {
        PanelThinkingDots(color = palette.accent)
        Text(
            "军师正在思考回复…",
            Modifier.weight(1f),
            style = LoveBrainType.Body13.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
            color = palette.accentDeep,
            maxLines = 1
        )
    }
}

/**
 * 正在逐字吐出的流式卡：与正式行同宽对齐，复用分层风格标签，不保留复制占位宽；
 * 当 `candidate.tone` 尚未吐出（JSON 中 `text` 先于 `tag` 到达）时，左侧渲染定宽轻量占位胶囊，
 * 待真实 tag 到达后平滑替换，避免正文左右跳动。
 */
@Composable
private fun StreamingReplyCard(candidate: StreamingCandidate) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(ReplyCardDimens.ContainerRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(ResultsTags.STREAMING + candidate.key)
            .clip(shape)
            .background(panelSurfaceColor(palette.card, alpha))
            .border(1.dp, panelBorderColor(palette.accent, alpha), shape)
            .padding(horizontal = ReplyCardDimens.RowHPad, vertical = ReplyCardDimens.RowVPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ReplyCardDimens.SegmentGap)
    ) {
        StreamingSchemeTag(tone = candidate.tone, candidateKey = candidate.key)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            key(candidate.key) {
                StreamingTypewriterText(
                    text = candidate.text,
                    color = palette.textPrimary,
                    style = LoveBrainType.Body13.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    maxLines = 6
                )
            }
        }
    }
}

/** 流式卡左侧胶囊：空 tag 时渲染固定最小宽 42.dp 轻量占位「灵感」，真实 tag 到达后平滑替换且不抖正文。 */
@Composable
private fun StreamingSchemeTag(
    tone: String,
    candidateKey: String
) {
    val palette = LoveBrainTheme.colors
    val trimmedTone = tone.trim()
    val targetTone = trimmedTone.ifEmpty { STREAMING_TAG_PLACEHOLDER }
    val colors = if (trimmedTone.isEmpty()) {
        ReplyTagColors(container = palette.soft, content = palette.accentDeep)
    } else {
        replyTagColors(key = candidateKey, tone = trimmedTone, palette = palette)
    }
    Box(
        Modifier
            .widthIn(min = ReplyCardDimens.StreamingPlaceholderTagMinWidth)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.container.copy(alpha = LocalPanelSurfaceAlpha.current))
            .padding(horizontal = ReplyCardDimens.TagHPad, vertical = ReplyCardDimens.TagVPad),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = targetTone,
            animationSpec = tween(
                durationMillis = LoveBrainMotion.SELECTION_MS,
                easing = LoveBrainMotion.StandardEasing
            ),
            label = "streamingTagCrossfade"
        ) { shownTone ->
            Text(
                text = shownTone,
                color = colors.content,
                style = PanelLabel.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 真实到达条数读数：0 条时展示柔和流动等待条（不卡死、不造假百分比），到达后按真实比例推进。 */
@Composable
private fun IncrementalProgress(streamed: Int, expected: Int) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val trackColor = panelBorderColor(palette.ringTrack, surfaceAlpha)
    Row(
        Modifier.fillMaxWidth().testTag(ResultsTags.PROGRESS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (streamed <= 0) {
            LinearProgressIndicator(
                modifier = Modifier.weight(1f).height(3.dp),
                color = palette.accent,
                trackColor = trackColor
            )
        } else {
            LinearProgressIndicator(
                progress = { (streamed.toFloat() / expected.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.weight(1f).height(3.dp),
                color = palette.accent,
                trackColor = trackColor
            )
        }
        Text(
            if (streamed <= 0) "等待首批回复…" else "已收到 $streamed / $expected 条",
            style = PanelMicro.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
            color = palette.textSecondary,
            maxLines = 1
        )
    }
}

/**
 * 贴底紧凑单行操作栏（恒为贴底区最末一个非 weight 子项，绝不被裁切）：
 * - `isStale` 的「消息已更新」轻提示已在 [ResultsFooter] 的可让位块里，这里只读它来禁用「下一轮」；
 * - 左侧次级按钮「换一批 / 停止生成」占 4 份宽，右侧主按钮「下一轮」占 6 份宽；
 * - 未手动选中条目时「下一轮」保持可用（默认记入第 1 条）；
 * - 最右侧同行收纳 [resizeHandle]。
 */
@Composable
private fun ResultActions(
    state: FloatingUiState,
    hasCandidates: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    resizeHandle: (@Composable () -> Unit)?
) {
    val stale = (state.round as? RoundState.Results)?.isStale == true
    val canCommit = hasCandidates && !stale && !state.generating && !state.committingRound

    Row(
        Modifier
            .fillMaxWidth()
            .testTag(ResultsTags.ACTIONS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (resizeHandle != null) 5.dp else 6.dp)
    ) {
        val label = if (state.generating) "停止生成" else "换一批"
        val action = if (state.generating) FloatingIntent.StopGeneration else FloatingIntent.RegenerateReply
        PanelAction(
            label,
            onClick = { onIntent(action) },
            modifier = Modifier
                .weight(4f)
                .testTag(if (state.generating) ResultsTags.STOP else ResultsTags.REGENERATE),
            primary = false,
            fillWidth = true,
            enabled = !state.committingRound && (state.generating || state.providerReady),
            height = 34.dp,
            horizontalPadding = 6.dp
        )
        PanelAction(
            "下一轮",
            onClick = { onIntent(FloatingIntent.NextRound) },
            modifier = Modifier
                .weight(6f)
                .testTag(ResultsTags.NEXT_ROUND),
            primary = true,
            fillWidth = true,
            enabled = canCommit,
            height = 34.dp,
            horizontalPadding = 6.dp
        )
        resizeHandle?.invoke()
    }
}

/**
 * 横向档：并排滑着读的一排紧凑卡（无右侧复制方块，整卡点击派发 [FloatingIntent.TapCandidate]）。
 */
@OptIn(ExperimentalFoundationApi::class)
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
                .background(
                    panelSurfaceColor(palette.card, LocalPanelSurfaceAlpha.current),
                    RoundedCornerShape(MotionTokens.RadiusSm)
                )
                .border(
                    1.dp,
                    panelBorderColor(palette.line, LocalPanelSurfaceAlpha.current),
                    RoundedCornerShape(MotionTokens.RadiusSm)
                )
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = palette.accentDeep,
            style = PanelMicro
        )
    }
}

/**
 * 紧凑同行回复项：`[选中态 3dp 主题竖条][分层风格标签][正文 weight(1f)][选中态小勾 / 复制动效]`。
 *
 * - 无独立圆角外框（外框统一由外层单容器承担，条目间以 0.5dp 细线分隔）；
 * - 无右侧复制方块，100% 宽度归还正文；
 * - 整条点击派发 [FloatingIntent.TapCandidate]；仅选中行呈现高亮底 + 左侧竖条 + 行尾小勾（新复制时短时切为 [LoveBrainCopyMark] 动效后回落）。
 */
@Composable
private fun ReplyCard(
    candidate: ReplyCandidate,
    selected: Boolean,
    copyFeedbackActive: Boolean,
    enabled: Boolean,
    boundedHeight: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val cardShape = RoundedCornerShape(ReplyCardDimens.CardRadius)
    val selectionAnimSpec = tween<Float>(
        durationMillis = LoveBrainMotion.SELECTION_MS,
        easing = LoveBrainMotion.StandardEasing
    )
    val selectionColorSpec = tween<Color>(
        durationMillis = LoveBrainMotion.SELECTION_MS,
        easing = LoveBrainMotion.StandardEasing
    )
    val selectionProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = selectionAnimSpec,
        label = "replySelectionProgress"
    )
    val targetFill = if (selected) panelSurfaceColor(palette.selected, surfaceAlpha) else panelSurfaceColor(palette.card, surfaceAlpha)
    val animatedFill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = selectionColorSpec,
        label = "replyCardFill"
    )
    val targetBorder = if (selected) palette.action else palette.line
    val animatedBorder by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = selectionColorSpec,
        label = "replyCardBorder"
    )
    val containerModifier = if (boundedHeight) {
        modifier
            .width(ReplyCardDimens.Width)
            .heightIn(min = 38.dp)
            .loveBrainPress(enabled)
            .clip(cardShape)
            .background(animatedFill)
            .border(1.dp, panelBorderColor(animatedBorder, surfaceAlpha), cardShape)
    } else {
        modifier
            .fillMaxWidth()
            .loveBrainPress(enabled)
            .background(animatedFill)
    }

    Row(
        containerModifier
            .testTag(ResultsTags.CARD + candidate.id.value)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.Button,
                onClick = { onIntent(FloatingIntent.TapCandidate(candidate.id)) }
            )
            .padding(horizontal = ReplyCardDimens.RowHPad, vertical = ReplyCardDimens.RowVPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ReplyCardDimens.SegmentGap)
    ) {
        if (selectionProgress > 0.01f) {
            Box(
                Modifier
                    .size(
                        width = ReplyCardDimens.SelectedBarWidth,
                        height = ReplyCardDimens.SelectedBarHeight
                    )
                    .graphicsLayer {
                        alpha = selectionProgress
                        scaleY = 0.6f + 0.4f * selectionProgress
                    }
                    .then(
                        if (selected) Modifier.testTag(ResultsTags.SELECTED_BAR + candidate.id.value)
                        else Modifier.clearAndSetSemantics {}
                    )
                    .clip(CircleShape)
                    .background(palette.action)
            )
        }
        SchemeTag(
            tone = candidate.tone,
            key = candidate.key,
            testTag = FloatingTags.TONE + candidate.id.value
        )
        Text(
            candidate.text,
            Modifier.weight(1f),
            color = palette.textPrimary,
            style = LoveBrainType.Body13.copy(fontSize = 13.sp, lineHeight = 18.sp),
            maxLines = if (boundedHeight) 20 else 6,
            overflow = TextOverflow.Ellipsis
        )
        if (selectionProgress > 0.01f) {
            Box(
                Modifier
                    .size(ReplyCardDimens.SelectedCheckSize)
                    .graphicsLayer {
                        val contentAlpha = if (copyFeedbackActive) 1f else selectionProgress
                        val checkScale = 0.75f + 0.25f * selectionProgress
                        alpha = contentAlpha
                        scaleX = checkScale
                        scaleY = checkScale
                    }
                    .then(
                        if (selected) Modifier.testTag(ResultsTags.SELECTED_CHECK + candidate.id.value)
                        else Modifier.clearAndSetSemantics {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (copyFeedbackActive) {
                    LoveBrainCopyMark(
                        copied = true,
                        tint = FloatingSemantics.SuccessInk,
                        modifier = Modifier
                            .size(ReplyCardDimens.SelectedCheckSize)
                            .semantics { contentDescription = "已复制" }
                    )
                } else {
                    Icon(
                        imageVector = LbIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(ReplyCardDimens.SelectedCheckSize),
                        tint = palette.action
                    )
                }
            }
        }
    }
}

/** 风格标签胶囊：按 [replyTagColors] 分层配色，底色跟随 [LocalPanelSurfaceAlpha] 保持全窗透明一致。 */
@Composable
private fun SchemeTag(
    tone: String,
    key: String? = null,
    modifier: Modifier = Modifier,
    testTag: String? = null
) {
    val palette = LoveBrainTheme.colors
    val trimmedTone = tone.trim()
    val colors = replyTagColors(key = key, tone = trimmedTone, palette = palette)
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.container.copy(alpha = LocalPanelSurfaceAlpha.current))
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .padding(horizontal = ReplyCardDimens.TagHPad, vertical = ReplyCardDimens.TagVPad)
    ) {
        if (trimmedTone.isNotEmpty()) {
            Text(
                trimmedTone,
                color = colors.content,
                style = PanelLabel.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
        Modifier
            .width(if (compact) 76.dp else 100.dp)
            .selectableGroup()
            .loveBrainTabIndicator(layout.ordinal, ReplyCardLayout.entries.size, palette.accentDeep)
            .padding(bottom = 2.dp)
    ) {
        ReplyCardLayout.entries.forEach { option ->
            PanelAction(
                if (option == ReplyCardLayout.VERTICAL) "上下" else "左右",
                onClick = {
                    if (layout != option) {
                        onIntent(FloatingIntent.UpdateReplyCardLayout(option))
                        LoveBrainHaptics.threshold(view)
                    }
                },
                modifier = Modifier.weight(1f),
                selected = layout == option,
                height = 25.dp,
                shape = RoundedCornerShape(7.dp),
                horizontalPadding = if (compact) 3.dp else 7.dp
            )
        }
    }
}
