package com.lovebrain.app.ui.floating

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainCopyMark
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.model.GuideAdvice
import com.lovebrain.app.model.GuideTopic
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.ShareResult
import kotlinx.coroutines.delay

/** 初始屏与有事分享独立结果面板的测试锚点。 */
internal object InitialShareTags {
    const val LIST = "floating_share_results_list"
    const val RESULT_ITEM = "floating_share_result_"
    const val SUMMARY = "floating_share_summary"
    const val BACK_TO_TAGS = "floating_share_back_tags"
    const val REGENERATE = "floating_share_regenerate"
    const val THINKING = "floating_share_thinking"
    /** 初始屏根容器：有界高度下铺满，无界高度下仅铺宽 */
    const val ROOT = "floating_initial_root"
    /** 分享结果面板底段：供应商提示（可让位块）+ 操作行 */
    const val FOOTER = "floating_share_footer"
    /** 分享结果面板操作行：← 改条件 + 换一批 + resizeHandle */
    const val ACTIONS = "floating_share_actions"
}

/** 点击整条复制后浅高亮与行尾小勾停留时长。 */
internal const val SHARE_COPY_FEEDBACK_MS = 1_200L

/**
 * 初始屏（默认 `#话题` + `有事分享` 选条件合一）与有事分享独立结果面板（`SharePhase.RESULTS`）。
 *
 * 严格三段式，每层 Column 只含「非 weight 固定段 + weight 可让位段」：
 * Column 先按序测非 weight 子项（max = 剩余全高），再把剩余分给 weight 子项（可缩到 0）。
 *   顶部输入行            非 weight → 第一遍先测，恒完整；
 *   中间建议 / 选条件区    weight(1f)（仅有界高度）→ 拿剩余，内部滚动；
 *   底部 #标签栏 + resizeHandle   非 weight → 第一遍先测，恒完整贴底。
 * 有界高度（真实悬浮窗，`hasBoundedHeight == true`）下根容器铺满；无界高度（部分独立单测）下仅铺宽、
 * weight 退化为贴合内容，所有区块按固有高度排列。
 */
@Composable
internal fun FloatingInitialScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    resizeHandle: (@Composable () -> Unit)? = null
) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag(InitialShareTags.ROOT)) {
        val boundedHeight = constraints.hasBoundedHeight
        if (state.sharePhase == SharePhase.RESULTS) {
            ShareResultsPanel(
                state = state,
                inputEvents = inputEvents,
                onIntent = onIntent,
                onCopy = onCopy,
                onOpenAppPage = onOpenAppPage,
                resizeHandle = resizeHandle,
                boundedHeight = boundedHeight,
                availableHeightDp = maxHeight.value
            )
        } else {
            InitialTopicsBody(state, inputEvents, onIntent, onOpenAppPage, resizeHandle, boundedHeight)
        }
    }
}

/** 初始屏主形态（`IDLE` / `TAGS`）：顶部输入行 + 中间建议 / 选条件区 + 底部 #标签栏。 */
@Composable
private fun InitialTopicsBody(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit,
    resizeHandle: (@Composable () -> Unit)?,
    boundedHeight: Boolean
) {
    val topics = state.guideCache?.topics.orEmpty().ifEmpty { LocalTopics }
    val selected = topics.firstOrNull { it.id == state.selectedTopicId }
    val sharing = state.sharePhase == SharePhase.TAGS

    Column(
        Modifier
            .fillMaxWidth()
            .then(if (boundedHeight) Modifier.fillMaxHeight() else Modifier),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 顶部输入行钉住：#话题 用「+」录入消息，有事分享 用「发送」生成建议（生成中原地变停止）
        Box(Modifier.fillMaxWidth()) {
            if (sharing) {
                PanelComposer(
                    inputId = "share_material",
                    value = state.shareMaterial,
                    placeholder = "输入想分享的事情…",
                    inputEvents = inputEvents,
                    onChange = { onIntent(FloatingIntent.UpdateShareMaterial(it)) },
                    actionLabel = if (state.generating) "停止生成" else "生成分享建议",
                    onAction = {
                        onIntent(
                            if (state.generating) FloatingIntent.StopGeneration else FloatingIntent.GenerateShare
                        )
                    },
                    enabled = true,
                    actionEnabled = state.generating || state.providerReady,
                    actionIcon = if (state.generating) LbIcons.Stop else LbIcons.Send,
                    actionPrimary = true,
                    actionEmphasized = state.generating || (state.providerReady && state.shareMaterial.isNotBlank())
                )
            } else {
                PanelComposer(
                    inputId = "panel_input",
                    value = state.inputDraft,
                    placeholder = "粘贴或输入聊天消息…",
                    inputEvents = inputEvents,
                    onChange = { onIntent(FloatingIntent.UpdateInputDraft(it)) },
                    actionLabel = "添加消息",
                    onAction = { onIntent(FloatingIntent.AddManualMessage()) },
                    enabled = !state.generating,
                    actionEnabled = !state.generating,
                    actionIcon = LbIcons.FloatingPlus,
                    actionPrimary = true
                )
            }
        }

        // 中间建议 / 选条件区：weight 拿剩余高度，上限内可滚，短内容紧贴底部标签栏收口
        Column(
            Modifier
                .then(if (boundedHeight) Modifier.weight(1f) else Modifier)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.width(76.dp), contentAlignment = Alignment.Center) {
                    RelationRing(
                        state.activePerson?.phase ?: RelationPhase.UNKNOWN,
                        state.activePerson?.scores?.average
                    )
                }
                AdvicePane(state, selected, onIntent, Modifier.weight(1f))
            }
            if (sharing && !state.providerReady && !state.generating) {
                ProviderMissing(onOpenAppPage)
            }
        }

        // 底部横滑 #标签栏 + 同行最右侧贴角收纳 resizeHandle（不另起空行）
        Row(
            Modifier
                .fillMaxWidth()
                .testTag(InitialShareTags.ACTIONS),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PanelAction(
                    "有事分享",
                    onClick = {
                        onIntent(
                            if (state.sharePhase == SharePhase.TAGS) FloatingIntent.ExitShare
                            else FloatingIntent.OpenShareTags
                        )
                    },
                    height = 28.dp,
                    shape = CircleShape,
                    outlined = true,
                    selected = sharing,
                    enabled = !state.generating
                )
                topics.forEach { topic ->
                    PanelAction(
                        if (topic.label.startsWith("#")) topic.label else "#${topic.label}",
                        onClick = {
                            if (sharing) onIntent(FloatingIntent.ExitShare)
                            if (!sharing || selected?.id != topic.id) {
                                onIntent(FloatingIntent.SelectTopic(topic.id))
                            }
                        },
                        height = 28.dp,
                        shape = CircleShape,
                        selected = !sharing && selected?.id == topic.id,
                        enabled = !state.generating
                    )
                }
            }
            resizeHandle?.let {
                Box(
                    Modifier.padding(start = 2.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    it()
                }
            }
        }
    }
}

/**
 * 面板 2：有事分享独立结果面板（`SharePhase.RESULTS`）。
 * 隐藏左侧关系圆圈与底部 `#标签栏`，把 100% 宽度留给开场白文案；
 * 顶部保留可编辑输入与原地停止按钮，底部并排「← 改条件」与「换一批」形成闭环。
 *
 * 同样是三段式：输入行（非 weight）→ 结果滚动区（weight，拿剩余）→ 底段（非 weight，恒完整）；
 * 底段内部把供应商提示放进封顶可滚的可让位块（heightIn + verticalScroll，不带 weight），操作行永远完整贴底。
 */
@Composable
private fun ShareResultsPanel(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit,
    resizeHandle: (@Composable () -> Unit)?,
    boundedHeight: Boolean,
    availableHeightDp: Float
) {
    val palette = LoveBrainTheme.colors
    val summary = remember(
        state.selectedShareTypes,
        state.selectedShareStyles,
        state.selectedShareGoals
    ) {
        formatShareConditionSummary(
            types = state.selectedShareTypes,
            styles = state.selectedShareStyles,
            goals = state.selectedShareGoals
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .then(if (boundedHeight) Modifier.fillMaxHeight() else Modifier),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        ShareComposerRow(state, inputEvents, onIntent)

        if (summary.isNotEmpty()) {
            Text(
                summary,
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .testTag(InitialShareTags.SUMMARY),
                style = PanelMicro,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 结果滚动区：weight 拿剩余高度，超限时滚动并在顶/底加极薄渐隐遮罩消除硬截断
        Box(
            Modifier
                .then(if (boundedHeight) Modifier.weight(1f) else Modifier)
                .fillMaxWidth()
        ) {
            val scrollState = rememberScrollState()
            val surfaceAlpha = LocalPanelSurfaceAlpha.current
            Column(
                Modifier
                    .fillMaxWidth()
                    .testTag(InitialShareTags.LIST)
                    .verticalScroll(scrollState)
            ) {
                when {
                    state.generating && state.shareResults.isEmpty() -> ShareThinkingPlaceholder()
                    state.shareResults.isNotEmpty() -> ShareResultsList(state.shareResults, onCopy)
                    !state.generating -> Text(
                        "暂无开场白建议，可点击下方「换一批」重新生成",
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        style = PanelLabel,
                        color = palette.textSecondary
                    )
                }
            }
            if (scrollState.canScrollBackward) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(10.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    palette.paper.copy(alpha = surfaceAlpha),
                                    palette.paper.copy(alpha = 0f)
                                )
                            )
                        )
                )
            }
            if (scrollState.canScrollForward) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(10.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    palette.paper.copy(alpha = 0f),
                                    palette.paper.copy(alpha = surfaceAlpha)
                                )
                            )
                        )
                )
            }
        }

        // ── 底段（非 weight，第一遍先测，恒完整）：供应商提示进封顶可滚的可让位块，操作行永远贴底 ──
        Column(
            Modifier
                .fillMaxWidth()
                .testTag(InitialShareTags.FOOTER),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (!state.providerReady && !state.generating) {
                // 可让位块是底段的普通子项而非 weight：与消息屏 / 结果屏同口径，
                // 封顶在可用高度的 35% 并内部滚动，空间再紧也不会把操作行挤出视口。
                val yieldingMaxHeightDp = messagesFooterMaxHeight(availableHeightDp, boundedHeight)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (yieldingMaxHeightDp > 0f) {
                                Modifier.heightIn(max = yieldingMaxHeightDp.dp)
                            } else {
                                Modifier
                            }
                        )
                        .clipToBounds()
                        .verticalScroll(rememberScrollState())
                ) {
                    ProviderMissing(onOpenAppPage)
                }
            }

            // 底部紧凑操作栏：← 改条件(4) + 换一批(6) + 贴边 resizeHandle
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag(InitialShareTags.ACTIONS),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                PanelAction(
                    "← 改条件",
                    onClick = { onIntent(FloatingIntent.BackToShareTags) },
                    modifier = Modifier
                        .weight(4f)
                        .testTag(InitialShareTags.BACK_TO_TAGS),
                    primary = false,
                    enabled = true,
                    height = 34.dp,
                    horizontalPadding = 6.dp,
                    fillWidth = true
                )
                PanelAction(
                    "换一批",
                    onClick = { onIntent(FloatingIntent.GenerateShare) },
                    modifier = Modifier
                        .weight(6f)
                        .testTag(InitialShareTags.REGENERATE),
                    primary = true,
                    enabled = state.providerReady && !state.generating,
                    height = 34.dp,
                    horizontalPadding = 6.dp,
                    fillWidth = true
                )
                resizeHandle?.let {
                    Box(
                        Modifier.padding(start = 1.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        it()
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareComposerRow(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit
) {
    PanelComposer(
        inputId = "share_material",
        value = state.shareMaterial,
        placeholder = "输入想分享的事情…",
        inputEvents = inputEvents,
        onChange = { onIntent(FloatingIntent.UpdateShareMaterial(it)) },
        actionLabel = if (state.generating) "停止生成" else "生成分享建议",
        onAction = {
            onIntent(
                if (state.generating) FloatingIntent.StopGeneration else FloatingIntent.GenerateShare
            )
        },
        enabled = true,
        actionEnabled = state.generating || state.providerReady,
        actionIcon = if (state.generating) LbIcons.Stop else LbIcons.Send,
        actionPrimary = true,
        actionEmphasized = state.generating || (state.providerReady && state.shareMaterial.isNotBlank())
    )
}

internal fun formatShareConditionSummary(
    types: Set<String>,
    styles: Set<String>,
    goals: Set<String>
): String {
    val selected = types + styles + goals
    return if (selected.isEmpty()) "" else "已选：${selected.joinToString(" · ")}"
}

private val LeadingParallelStepPrefix = Regex("^(?:(?:第[一二三四五六七八九十\\d]+[步条个项]?|[①②③④⑤⑥⑦⑧⑨⑩]|\\d+[.、)）]|(?:破冰|承接|展开|收尾|转场)\\s*[:：])\\s*)+")

/**
 * 清洗并列可选项文案：去掉递增编号前缀，拆分旧数据中用 `→` / `->` 连接的串，
 * 过滤空白与流程提示占位，确保话题建议与分享方向统一呈现为无先后顺序的并列可选项。
 */
internal fun sanitizeParallelOptions(rawOptions: List<String>): List<String> = rawOptions
    .flatMap { item -> item.split("→", "->") }
    .map { part -> part.trim().replace(LeadingParallelStepPrefix, "").trim() }
    .filter { it.isNotEmpty() }

/** 生成中、结果尚未到达时的紧凑三圆点呼吸占位（绝不伪造进度百分比）。 */
@Composable
private fun ShareThinkingPlaceholder() {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(InitialShareTags.THINKING)
            .clip(shape)
            .background(panelSurfaceColor(palette.card, surfaceAlpha), shape)
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), shape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PanelThinkingDots(color = palette.accent)
        Text(
            "正在构思开场白…",
            Modifier.weight(1f),
            style = LoveBrainType.Body13.copy(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
            color = palette.accentDeep,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RelationRing(phase: RelationPhase, average: Double?) {
    val palette = LoveBrainTheme.colors
    val description = if (average == null) "当前阶段 ${phase.wireValue}" else
        "当前阶段 ${phase.wireValue}，关系评分 ${average.toInt()} 分"
    // 阶段环的底盘与描边跟随面板统一透明度一起淡，正文阶段名保持满不透明。
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Box(
        Modifier.size(74.dp).semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val diameter = size.minDimension
            drawCircle(
                Brush.radialGradient(
                    listOf(
                        panelSurfaceColor(palette.card, surfaceAlpha),
                        panelSurfaceColor(palette.soft, surfaceAlpha)
                    ),
                    center = Offset(diameter * 0.35f, diameter * 0.28f),
                    radius = diameter * 0.78f
                ),
                radius = diameter * 0.46f
            )
            drawCircle(panelBorderColor(palette.line, surfaceAlpha), diameter * 0.46f, style = Stroke(1.dp.toPx()))
            val outer = diameter * 0.41f
            val inner = diameter * 0.34f
            drawCircle(panelBorderColor(palette.ringTrack, surfaceAlpha), outer, style = Stroke(1.7.dp.toPx()))
            drawCircle(panelBorderColor(palette.line, surfaceAlpha), inner, style = Stroke(0.8.dp.toPx()))
            val phaseProgress = phase.stepIndex.toFloat() / RelationPhase.entries.last().stepIndex
            if (phaseProgress > 0f) {
                drawArc(
                    Brush.linearGradient(listOf(palette.accentSoft, palette.accent, palette.accentDeep)),
                    -90f, phaseProgress * 360f, false,
                    center - Offset(outer, outer), Size(outer * 2, outer * 2),
                    style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            if (average != null && average > 0) {
                drawArc(
                    palette.accentDeep, -90f, average.coerceAtMost(100.0).toFloat() * 3.6f, false,
                    center - Offset(inner, inner), Size(inner * 2, inner * 2),
                    style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        Text(
            phase.wireValue, color = palette.dark, textAlign = TextAlign.Center,
            style = LoveBrainType.Body13.copy(fontSize = 15.sp, fontWeight = FontWeight(650))
        )
    }
}

@Composable
private fun AdvicePane(
    state: FloatingUiState,
    topic: GuideTopic?,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    // 底色与边框跟随面板统一透明度：外框多透，建议窗就多透，正文保持满不透明。
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Box(
        modifier.testTag(FloatingTags.ADVICE)
            .background(panelSurfaceColor(palette.card, surfaceAlpha), shape)
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), shape)
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center
    ) {
        when (state.sharePhase) {
            SharePhase.IDLE -> key(topic?.id) { Advice(state.activeAdvice, topic) }
            SharePhase.TAGS -> ShareTags(state, onIntent)
            SharePhase.RESULTS -> Unit
        }
    }
}

@Composable
private fun Advice(advice: GuideAdvice, topic: GuideTopic?) {
    val palette = LoveBrainTheme.colors
    val bodyInk = palette.textPrimary.copy(alpha = 0.86f)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (topic == null) {
            Text(advice.title, style = LoveBrainType.Body13.copy(fontWeight = FontWeight(650)), color = palette.dark)
            Text(advice.text, style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 17.sp), color = bodyInk)
        } else {
            val cleanedSteps = remember(topic.id, topic.steps) {
                sanitizeParallelOptions(topic.steps)
            }
            if (cleanedSteps.isEmpty()) {
                Text(advice.title, style = LoveBrainType.Body13.copy(fontWeight = FontWeight(650)), color = palette.dark)
                Text(advice.text, style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 17.sp), color = bodyInk)
            } else {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (topic.label.isNotBlank()) {
                        Text(
                            text = if (topic.label.startsWith("#")) topic.label else "#${topic.label}",
                            style = PanelMicro.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accentDeep,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    cleanedSteps.forEach { option ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .padding(top = 6.dp)
                                    .size(5.dp)
                                    .background(palette.accent, CircleShape)
                            )
                            Text(
                                text = option,
                                style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 17.sp),
                                color = bodyInk
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ShareGroup(
    val label: String,
    val options: List<String>,
    val selected: Set<String>,
    val toggle: (String) -> FloatingIntent
)

@Composable
private fun ShareTags(state: FloatingUiState, onIntent: (FloatingIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val groups = listOf(
        ShareGroup("类型", (state.guideCache?.shareTypes.orEmpty() + ShareTypes).distinct(),
            state.selectedShareTypes) { FloatingIntent.ToggleShareType(it) },
        ShareGroup("风格", ShareStyles, state.selectedShareStyles) { tag -> FloatingIntent.ToggleShareStyle(tag) },
        ShareGroup("目的", ShareGoals, state.selectedShareGoals) { tag -> FloatingIntent.ToggleShareGoal(tag) }
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        groups.forEachIndexed { index, group ->
            val start = lerp(palette.paper, palette.soft, index / 2f)
            val end = lerp(start, palette.accentSoft, 0.22f)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 26.dp)
                    .background(
                        Brush.horizontalGradient(
                            // 行底跟面板统一透明度一起淡：把整条渐变的 alpha 乘上同一颗读数
                            0f to start.copy(alpha = surfaceAlpha),
                            1f to end.copy(alpha = surfaceAlpha)
                        ),
                        RoundedCornerShape(7.dp)
                    )
                    .padding(start = 5.dp, end = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    group.label, Modifier.width(30.dp), style = PanelMicro.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accentDeep, maxLines = 1
                )
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    group.options.forEach { option ->
                        PanelAction(
                            option, onClick = { onIntent(group.toggle(option)) },
                            selected = option in group.selected, enabled = !state.generating,
                            height = 24.dp, shape = RoundedCornerShape(7.dp), horizontalPadding = 6.dp
                        )
                    }
                }
            }
        }
    }
}

/**
 * 单容器浅底 + `0.5dp` 极细分割线结果列表。
 * 无右侧复制方块，100% 宽度留给开场白文案；点击整条直接复制并给 1.2s 浅高亮 + 行尾 [LoveBrainCopyMark]。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ShareResultsList(results: List<ShareResult>, onCopy: (String) -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val view = LocalView.current
    val latestOnCopy by rememberUpdatedState(onCopy)
    val containerShape = RoundedCornerShape(MotionTokens.RadiusMd)
    val dividerColor = panelBorderColor(palette.line, surfaceAlpha)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(panelSurfaceColor(palette.card, surfaceAlpha))
            .border(1.dp, dividerColor, containerShape)
    ) {
        results.forEachIndexed { index, result ->
            key(index, result.text, result.path) {
                var copied by remember { mutableStateOf(false) }
                val interaction = remember { MutableInteractionSource() }
                val pressScale by panelPressScale(interaction)
                LaunchedEffect(copied) {
                    if (copied) {
                        delay(SHARE_COPY_FEEDBACK_MS)
                        copied = false
                    }
                }
                val rowBg by animateColorAsState(
                    targetValue = if (copied) panelSurfaceColor(palette.selected, surfaceAlpha) else Color.Transparent,
                    animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
                    label = "shareRowCopyBg"
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .testTag(InitialShareTags.RESULT_ITEM + index)
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .background(rowBg)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                if (copied) return@clickable
                                latestOnCopy(result.text)
                                LoveBrainHaptics.success(view)
                                copied = true
                            }
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            result.text,
                            Modifier.weight(1f),
                            style = LoveBrainType.Body13.copy(fontSize = 13.sp, lineHeight = 19.sp),
                            color = palette.textPrimary
                        )
                        if (copied) {
                            Box(
                                Modifier
                                    .padding(top = 2.dp)
                                    .size(15.dp)
                                    .semantics { contentDescription = "已复制" },
                                contentAlignment = Alignment.Center
                            ) {
                                LoveBrainCopyMark(
                                    copied = true,
                                    tint = FloatingSemantics.SuccessInk,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                    val pathOptions = remember(result.path) { sanitizeParallelOptions(result.path) }
                    if (pathOptions.isNotEmpty()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "可选方向",
                                style = PanelMicro.copy(fontWeight = FontWeight.Medium),
                                color = palette.accentDeep,
                                maxLines = 1
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                pathOptions.forEach { option ->
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                panelSurfaceColor(palette.soft, surfaceAlpha),
                                                RoundedCornerShape(6.dp)
                                            )
                                            .border(
                                                0.5.dp,
                                                panelBorderColor(palette.line, surfaceAlpha),
                                                RoundedCornerShape(6.dp)
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = option,
                                            style = PanelMicro.copy(lineHeight = 14.sp),
                                            color = palette.accentDeep,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (index < results.lastIndex) {
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            }
        }
    }
}

private val ShareTypes = listOf("生活趣事", "美食", "工作", "旅行", "照片", "音乐", "吐槽", "表达想念")
private val ShareStyles = listOf("自然", "幽默", "温柔", "暧昧", "简短", "有趣")
private val ShareGoals = listOf("分享日常", "开启聊天", "增进了解", "表达想念", "引出邀约")

private val LocalTopics = listOf(
    GuideTopic("today", "#今天的状态", listOf("今天忙完了吗？晚饭吃了什么？", "忙了一天，晚上一般会怎么放松？", "最近有没有什么让你觉得开心的小事？")),
    GuideTopic("drama", "#最近看的剧", listOf("今天忙完了吗？有没有好好吃饭？", "最近下班后会看点什么放松？", "最近有没有哪部剧特别上头，值得推荐？")),
    GuideTopic("weekend", "#周末安排", listOf("这周工作是不是挺满的？", "忙完这阵子，周末应该能轻松一点吧？", "如果有半天空闲，你更想出去走走还是宅家？")),
    GuideTopic("food", "#美食", listOf("今天吃饭了吗？别又忙到忘记吃。", "最近有没有吃到什么不错的东西？", "你更喜欢找新店，还是有固定的心头好？")),
    GuideTopic("work", "#工作近况", listOf("今天听起来挺忙的，终于能歇一会儿了。", "最近是不是一直这么忙？", "如果能调整一下，你最想先改善哪件事？")),
    GuideTopic("music", "#音乐", listOf("忙完之后一般怎么让自己放松？", "我最近会听歌切换心情，你平时也会吗？", "最近单曲循环的是哪一首？"))
)
