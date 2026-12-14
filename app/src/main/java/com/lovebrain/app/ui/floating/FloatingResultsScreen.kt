package com.lovebrain.app.ui.floating

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.FloatingTokens142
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
import kotlinx.coroutines.launch

/** 结果屏独有测试锚点；与 [FloatingTags] 一样由 UI 层统一暴露给单测。 */
internal object ResultsTags {
    const val LIST = "floating_results_list"
    const val CARD = "floating_reply_card_"
    const val COPY = "floating_copy_"
    const val COPY_BOX = "floating_copy_box_"
    const val COPY_GLYPH = "floating_copy_glyph_"
    const val PROGRESS = "floating_results_progress"
    const val REGENERATE = "floating_regenerate"
    const val STOP = "floating_stop_generation"
    const val NEXT_ROUND = "floating_next_round"
    const val BACK_TO_MESSAGES = "floating_back_to_messages"
    const val DISCARD = "floating_discard_round"
    const val CONFIRM_DISCARD = "floating_confirm_discard_round"
    const val KEEP_ROUND = "floating_keep_round"
}

/** 复制成功后对勾停留的时长（142 `SchemeCopyFeedback.TICK_MS`）。 */
internal const val COPY_TICK_MS = 1_000L

/**
 * 回复卡片的尺寸，逐个照抄 142 的 `SchemeCardDimens` / `Spacing` / `AppDimens`，改动任意一个数
 * 等于改 142 的卡片规格。内边距与卡间距同为 `Spacing.md`，阴影是 `ELEVATION_DEFAULT_DP`。
 */
internal object ReplyCardDimens {
    /** 横向档固定卡宽 / 卡高；纵向档不读这两个数（宽铺满、高按内容）。 */
    val Width = 158.dp
    val Height = 150.dp
    /** 卡片内边距，也是卡片之间的间距（142 `Spacing.md`）。 */
    val Padding = 12.dp
    /** 卡片阴影高度。 */
    val Elevation = 2.dp
    /** 描边：静息 1dp `Border`；选中（最近复制的那张）加粗到 2dp `Primary`，同 142 赞/踩/改写中的规则。 */
    val BorderWidth = 1.dp
    val SelectedBorderWidth = 2.dp
    val TagHPad = 6.dp
    val TagVPad = 3.dp
    val TagToBodyGap = 6.dp
    val BodyToActionsGap = 4.dp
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
            Text("暂无候选回复", style = LoveBrainType.Body13, color = LoveBrainTheme.colors.dark)
            PanelAction("返回消息", onClick = { onIntent(FloatingIntent.BackToMessages) })
        }
        return
    }

    val selectedId = round?.selectedId
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val viewport = Modifier.weight(1f).fillMaxWidth()
        key(candidates.firstOrNull()?.id, layout) {
            // 卡片纯阅读：整卡不挂任何点击/选中语义，选中态只由「复制」写入（见 [ReplyCard]）。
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
                    Text("暂无候选回复", style = LoveBrainType.Body13, color = LoveBrainTheme.colors.dark)
                }
                LazyColumn(
                    viewport.testTag(ResultsTags.LIST),
                    verticalArrangement = Arrangement.spacedBy(ReplyCardDimens.Padding)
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
            // 结果页不再放「上下 / 左右」：排列方式只在设置页切换，这一行只留两个导航动作。
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
            ) {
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

/**
 * 横向档：并排滑着读的一排卡。142 `ResultArea.SchemeCardsRow` 用 `LazyRow` 承载同一规格——
 * 固定 158×150 的卡、12dp 间距；这里保留既有的翻页器与前后按钮，只换成 142 的卡的尺寸。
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
    val scope = rememberCoroutineScope()
    val cardWidth = ReplyCardDimens.Width
    Column(modifier) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(cardWidth),
                pageSpacing = ReplyCardDimens.Padding,
                contentPadding = PaddingValues(end = (maxWidth - cardWidth).coerceAtLeast(0.dp)),
                verticalAlignment = Alignment.Top,
                key = { candidates[it].id.value }
            ) { page ->
                card(candidates[page], true, Modifier)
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

/**
 * 回复卡片，照 142 `SchemeCard` 的默认态（标签 → 正文 → 右下操作）逐项复刻：
 * `SurfaceCard` 底、16dp 圆角、2dp 阴影、1dp 描边、12dp 内边距。
 *
 * 与 142 唯一的差别是**整卡不接点击**：142 点卡进入「调整/改写」，那条链路这里不移植。
 * 卡片只读，唯一动作是右下角的「复制」。选中态只用描边表达：`selectedId` 由 VM 在
 * `CopyCandidate` 时写入，「下一轮」据此可用，不需要用户先点一下卡片。
 *
 * [boundedHeight]：横向档卡片固定高，正文占满余下空间并在卡内滚动；纵向档按内容长高，
 * 溢出交给外层列表（142 `SchemeCardDimens.hasBoundedContentHeight`）。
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
    val shape = RoundedCornerShape(FloatingTokens142.RadiusLg)
    val cardSize = if (boundedHeight) {
        Modifier.width(ReplyCardDimens.Width).height(ReplyCardDimens.Height)
    } else {
        Modifier.fillMaxWidth()
    }
    Box(
        modifier.then(cardSize)
            .shadow(ReplyCardDimens.Elevation, shape)
            .clip(shape)
            .background(FloatingTokens142.SurfaceCard)
            .border(
                if (selected) ReplyCardDimens.SelectedBorderWidth else ReplyCardDimens.BorderWidth,
                if (selected) FloatingTokens142.Primary else FloatingTokens142.Border,
                shape
            )
            .testTag(ResultsTags.CARD + candidate.id.value)
            .padding(ReplyCardDimens.Padding)
    ) {
        Column(
            Modifier.fillMaxWidth().then(if (boundedHeight) Modifier.fillMaxHeight() else Modifier),
            verticalArrangement = Arrangement.Top
        ) {
            SchemeTag(candidate)
            Spacer(Modifier.height(ReplyCardDimens.TagToBodyGap))
            Box(
                Modifier.fillMaxWidth().then(
                    if (boundedHeight) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier
                )
            ) {
                Text(
                    candidate.text,
                    color = FloatingTokens142.TextPrimary,
                    style = FloatingTokens142.BodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)
                )
            }
            Spacer(Modifier.height(ReplyCardDimens.BodyToActionsGap))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CopyAction(candidate, enabled, onIntent)
            }
        }
    }
}

/** 卡片标签：`labelSmall` SemiBold，`PrimaryDark` 字压在 `PrimaryLight` 底上（142 `SchemeCard` 标签行）。 */
@Composable
private fun SchemeTag(candidate: ReplyCandidate) {
    Text(
        candidate.tone,
        Modifier
            .background(FloatingTokens142.PrimaryLight, RoundedCornerShape(FloatingTokens142.RadiusSm))
            .testTag(FloatingTags.TONE + candidate.id.value)
            .padding(horizontal = ReplyCardDimens.TagHPad, vertical = ReplyCardDimens.TagVPad),
        color = FloatingTokens142.PrimaryDark,
        style = FloatingTokens142.LabelSmall.copy(fontWeight = FontWeight.SemiBold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * 「复制」：142 `CardCompactAction`——28dp 见方的盒、6dp 圆角、13dp 字形，按压缩放 0.92。
 * 可视盒仍是 28dp，但 `clickable` 挂在外层不小于 [PanelTouch.MIN] 的触控盒上（见 [CopyAction]）。
 * 点下：图标换成对勾并染主色，[COPY_TICK_MS] 后收回；同时派发 `CopyCandidate`，剪贴板写入与
 * 选中都由 VM 完成，UI 不重复写。
 */
@Composable
private fun CopyAction(
    candidate: ReplyCandidate,
    enabled: Boolean,
    onIntent: (FloatingIntent) -> Unit
) {
    val view = LocalView.current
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
            .clickable(enabled = enabled, role = Role.Button, onClick = {
                onIntent(FloatingIntent.CopyCandidate(candidate.id))
                copied = true
                LoveBrainHaptics.threshold(view)
            }),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(FloatingTokens142.CardActionBox)
                .testTag(ResultsTags.COPY_BOX + candidate.id.value)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(FloatingTokens142.RadiusSm)),
            contentAlignment = Alignment.Center
        ) {
            val glyph = Modifier.size(FloatingTokens142.CardActionGlyph)
                .testTag(ResultsTags.COPY_GLYPH + candidate.id.value)
            if (copied) {
                Icon(LbIcons.Check, contentDescription = null, glyph, tint = FloatingTokens142.Primary)
            } else {
                Icon(
                    painterResource(R.drawable.ic_copy), contentDescription = null,
                    glyph, tint = FloatingTokens142.TextSecondary
                )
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
