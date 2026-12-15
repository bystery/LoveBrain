package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** 输入行固定在窗口顶部，建议、话题与分享内容共用一个竖向滚动区。 */
@Composable
internal fun FloatingInitialScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val topics = state.guideCache?.topics.orEmpty().ifEmpty { LocalTopics }
    val selected = topics.firstOrNull { it.id == state.selectedTopicId }
    val sharing = state.sharePhase != SharePhase.IDLE
    // 窗口高度固定（v1.4.2 同语义）：这一屏铺满它，不再自带「最大高度」。外层已是父容器给的有界区域，
    // 内容再多也只在下面的滚动柱里滚，顶不改窗口尺寸。
    Column(Modifier.fillMaxSize()) {
        // ➕ 输入行钉住：内容再长、滚动柱再深，添加消息 / 生成分享建议那颗也留在原处。
        Box(Modifier.fillMaxWidth()) {
            if (sharing) {
                PanelComposer(
                    "share_material", state.shareMaterial, "输入想分享的事情…", inputEvents,
                    onChange = { onIntent(FloatingIntent.UpdateShareMaterial(it)) },
                    actionLabel = "生成分享建议",
                    onAction = { onIntent(FloatingIntent.GenerateShare) },
                    enabled = !state.generating,
                    actionEnabled = state.providerReady && !state.generating
                )
            } else {
                MessageComposer(state, inputEvents, onIntent)
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(Modifier.width(76.dp), contentAlignment = Alignment.Center) {
                    RelationRing(state.activePerson?.phase ?: RelationPhase.UNKNOWN, state.activePerson?.scores?.average)
                }
                AdvicePane(state, selected, onIntent, onCopy, Modifier.weight(1f))
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                PanelAction(
                    "有事分享",
                    onClick = {
                        onIntent(if (state.sharePhase == SharePhase.TAGS) FloatingIntent.ExitShare else FloatingIntent.OpenShareTags)
                    },
                    height = 28.dp, shape = CircleShape, outlined = true, selected = sharing, enabled = !state.generating
                )
                topics.forEach { topic ->
                    PanelAction(
                        if (topic.label.startsWith("#")) topic.label else "#${topic.label}",
                        onClick = {
                            if (sharing) onIntent(FloatingIntent.ExitShare)
                            if (!sharing || selected?.id != topic.id) onIntent(FloatingIntent.SelectTopic(topic.id))
                        },
                        height = 28.dp, shape = CircleShape,
                        selected = !sharing && selected?.id == topic.id, enabled = !state.generating
                    )
                }
            }
            when {
                sharing && state.generating -> PanelAction(
                    "停止生成", onClick = { onIntent(FloatingIntent.StopGeneration) },
                    modifier = Modifier.fillMaxWidth(), primary = true
                )
                sharing && !state.providerReady -> ProviderMissing(onOpenAppPage)
            }
        }
    }
}

@Composable
internal fun MessageComposer(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit
) {
    PanelComposer(
        "panel_input", state.inputDraft, "粘贴或输入聊天消息…", inputEvents,
        onChange = { onIntent(FloatingIntent.UpdateInputDraft(it)) },
        actionLabel = "添加消息",
        onAction = { onIntent(FloatingIntent.AddManualMessage()) },
        enabled = !state.generating
    )
}

@Composable
private fun RelationRing(phase: RelationPhase, average: Double?) {
    val palette = LoveBrainTheme.colors
    val description = if (average == null) "当前阶段 ${phase.wireValue}" else
        "当前阶段 ${phase.wireValue}，关系评分 ${average.toInt()} 分"
    // 阶段环的底盘是实心渐变：跟面板统一透明度一起淡，否则 90% 透明时它是一块实心圆。
    // CompositionLocal 只能在组合阶段读，DrawScope 里读不到，所以先在这里取出
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Box(
        Modifier.size(74.dp).semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val diameter = size.minDimension
            drawCircle(
                Brush.radialGradient(
                    listOf(palette.card.copy(alpha = surfaceAlpha), palette.soft.copy(alpha = surfaceAlpha)),
                    center = Offset(diameter * 0.35f, diameter * 0.28f),
                    radius = diameter * 0.78f
                ),
                radius = diameter * 0.46f
            )
            drawCircle(palette.line, diameter * 0.46f, style = Stroke(1.dp.toPx()))
            val outer = diameter * 0.41f
            val inner = diameter * 0.34f
            drawCircle(palette.ringTrack, outer, style = Stroke(1.7.dp.toPx()))
            drawCircle(palette.line, inner, style = Stroke(0.7.dp.toPx()))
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
    onCopy: (String) -> Unit,
    modifier: Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    // 底色跟随面板统一透明度：外框多透，建议窗就多透，不留一块实心补丁
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Box(
        modifier.testTag(FloatingTags.ADVICE)
            .background(palette.card.copy(alpha = surfaceAlpha), shape)
            .border(1.dp, palette.line, shape)
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center
    ) {
        when (state.sharePhase) {
            SharePhase.IDLE -> key(topic?.id) { Advice(state.activeAdvice, topic) }
            SharePhase.TAGS -> ShareTags(state, onIntent)
            SharePhase.RESULTS -> ShareResults(state.shareResults, onCopy)
        }
    }
}

@Composable
private fun Advice(advice: GuideAdvice, topic: GuideTopic?) {
    val palette = LoveBrainTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (topic == null) {
            Text(advice.title, style = LoveBrainType.Body13.copy(fontWeight = FontWeight(650)), color = palette.dark)
            Text(advice.text, style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 17.sp), color = palette.muted)
        } else {
            topic.steps.forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.size(15.dp).background(
                            palette.soft.copy(alpha = LocalPanelSurfaceAlpha.current),
                            RoundedCornerShape(5.dp)
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text((index + 1).toString(), style = PanelMicro, color = palette.accentDeep)
                    }
                    Text(step, style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 17.sp), color = palette.muted)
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
        ShareGroup("风格", ShareStyles, state.selectedShareStyles) { FloatingIntent.ToggleShareStyle(it) },
        ShareGroup("目的", ShareGoals, state.selectedShareGoals) { FloatingIntent.ToggleShareGoal(it) }
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        groups.forEachIndexed { index, group ->
            val start = lerp(palette.paper, palette.soft, index / 2f)
            val end = lerp(start, palette.accentSoft, 0.22f)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 28.dp)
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

@Composable
private fun ShareResults(results: List<ShareResult>, onCopy: (String) -> Unit) {
    val palette = LoveBrainTheme.colors
    // 不再用 LazyColumn(fillMaxSize)：那会与外层竖柱形成同向嵌套；条数有限，直接摊在同一根柱里。
    Column(Modifier.fillMaxWidth()) {
        results.forEachIndexed { index, result ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 5.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        result.text, Modifier.weight(1f),
                        style = PanelLabel.copy(fontSize = 12.sp, lineHeight = 18.sp), color = palette.dark
                    )
                    PanelCopy(result.text, onCopy, "复制第 ${index + 1} 条分享建议", size = 25.dp)
                }
                Text(
                    result.path.joinToString(" → "),
                    Modifier.padding(top = 5.dp).drawBehind {
                        drawLine(palette.ringTrack, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), 2.dp.toPx())
                    }.padding(start = 7.dp),
                    style = PanelMicro, color = palette.muted
                )
            }
            if (index < results.lastIndex) HorizontalDivider(color = palette.line)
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
