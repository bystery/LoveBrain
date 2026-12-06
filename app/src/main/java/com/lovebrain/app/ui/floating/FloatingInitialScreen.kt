package com.lovebrain.app.ui.floating

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.model.GuideTopic
import com.lovebrain.app.model.RelationPhase

@Composable
internal fun FloatingInitialScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit,
    onOpenAppPage: () -> Unit
) {
    when (state.sharePhase) {
        SharePhase.IDLE -> InitialAdvice(state, inputEvents, onIntent)
        SharePhase.TAGS -> ShareTags(state, inputEvents, onIntent, onOpenAppPage)
        SharePhase.RESULTS -> ShareResults(state, onIntent, onCopy)
    }
}

@Composable
private fun InitialAdvice(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val topics = state.guideCache?.topics.orEmpty().ifEmpty { LocalTopics }
    val selected = topics.firstOrNull { it.id == state.selectedTopicId }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        MessageComposer(state, inputEvents, onIntent)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            RelationRing(state.activePerson?.phase ?: RelationPhase.UNKNOWN, state.activePerson?.scores?.average)
            PanelCard(Modifier.weight(1f)) {
                if (selected == null) {
                    Text(state.activeAdvice.title, style = LoveBrainText.Subtitle, color = palette.textPrimary)
                    Text(state.activeAdvice.text, style = LoveBrainText.Caption, color = palette.textSecondary)
                } else {
                    selected.steps.forEachIndexed { index, step ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            Text((index + 1).toString(), style = LoveBrainText.Caption, color = palette.accent)
                            Text(step, style = LoveBrainText.Caption, color = palette.textPrimary)
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            PanelAction("有事分享", onClick = { onIntent(FloatingIntent.OpenShareTags) }, primary = true)
            topics.forEach { topic ->
                PanelAction(
                    topic.label,
                    onClick = { onIntent(FloatingIntent.SelectTopic(topic.id)) },
                    selected = selected?.id == topic.id
                )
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
    Box(
        Modifier.size(74.dp).background(palette.card, CircleShape)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val arcs = listOf(
                (phase.stepIndex.toFloat() / RelationPhase.entries.last().stepIndex) to 5.dp.toPx(),
                ((average ?: 0.0).toFloat().coerceIn(0f, 100f) / 100f) to 11.dp.toPx()
            )
            arcs.forEach { (progress, inset) ->
                val ringSize = Size(size.width - 2 * inset, size.height - 2 * inset)
                val origin = Offset(inset, inset)
                drawArc(palette.line, -90f, 360f, false, origin, ringSize, style = Stroke(1.5.dp.toPx()))
                if (progress > 0) {
                    drawArc(palette.accent, -90f, progress * 360f, false, origin, ringSize,
                        style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
        Text(phase.wireValue, style = LoveBrainText.Caption, color = palette.textPrimary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ShareTags(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        PanelComposer(
            "share_material", state.shareMaterial, "输入想分享的事情…", inputEvents,
            onChange = { onIntent(FloatingIntent.UpdateShareMaterial(it)) },
            actionLabel = "生成分享建议",
            onAction = { onIntent(FloatingIntent.GenerateShare) },
            enabled = !state.generating,
            actionEnabled = state.providerReady && !state.generating
        )
        val groups = listOf(
            ShareGroup("类型", (state.guideCache?.shareTypes.orEmpty() + ShareTypes).distinct(),
                state.selectedShareTypes) { FloatingIntent.ToggleShareType(it) },
            ShareGroup("风格", ShareStyles, state.selectedShareStyles) { FloatingIntent.ToggleShareStyle(it) },
            ShareGroup("目的", ShareGoals, state.selectedShareGoals) { FloatingIntent.ToggleShareGoal(it) }
        )
        groups.forEach { group -> ShareTagRow(group, !state.generating, onIntent) }
        if (!state.providerReady) ProviderMissing(onOpenAppPage)
        if (state.generating) {
            PanelAction("停止生成", onClick = { onIntent(FloatingIntent.StopGeneration) }, primary = true)
        } else {
            PanelAction("返回建议", onClick = { onIntent(FloatingIntent.ExitShare) })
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
private fun ShareTagRow(group: ShareGroup, enabled: Boolean, onIntent: (FloatingIntent) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Text(group.label, style = LoveBrainText.Caption, color = LoveBrainTheme.colors.textSecondary)
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            group.options.forEach { option ->
                PanelAction(option, onClick = { onIntent(group.toggle(option)) }, enabled = enabled, selected = option in group.selected)
            }
        }
    }
}

@Composable
private fun ShareResults(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCopy: (String) -> Unit
) {
    val palette = LoveBrainTheme.colors
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            itemsIndexed(state.shareResults) { index, result ->
                PanelCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text(result.text, Modifier.weight(1f), style = LoveBrainText.Body, color = palette.textPrimary)
                        PanelCopy(result.text, onCopy, "复制第 ${index + 1} 条分享建议")
                    }
                    Text(result.path.joinToString(" → "), style = LoveBrainText.Caption, color = palette.textSecondary)
                }
            }
        }
        PanelAction("返回分享标签", onClick = { onIntent(FloatingIntent.OpenShareTags) })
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
