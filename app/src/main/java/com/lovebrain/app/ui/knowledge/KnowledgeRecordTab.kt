package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.UserProfile
import kotlinx.coroutines.launch

/** 纪事 Tab 的对外事件。 */
class RecordCallbacks(
    val onSearch: (String) -> Unit,
    val onSelectDay: (String?) -> Unit,
    val onEditSupplement: (SupplementItem) -> Unit,
    val onDeleteSupplement: (SupplementItem) -> Unit,
    val onAddSupplement: () -> Unit
)

/**
 * Tab「纪事」：搜索工具栏（有内容才显示）→ 聊天与补充互动按时间穿插的统一时间线 → 脚注。
 * 补充互动以微信系统提示式单行居中轻量小字条融入对应时间点，仅对本次会话新增条目做一次性入场动效。
 */
@Composable
fun RecordTab(
    detail: PersonDetail,
    tone: PersonPalette,
    self: UserProfile?,
    query: String,
    selectedDay: String?,
    archivedCandidates: List<ReplyCandidate>,
    callbacks: RecordCallbacks
) {
    val palette = LoveBrainTheme.colors
    val hasChats = detail.chats.isNotEmpty()
    val hasSupplements = detail.supplements.isNotEmpty()
    // 时间线数据（按天分组的聊天气泡 + 补充互动）与工具栏的日期选项是两个口径：
    // 过滤与计数吃 TimelineDay，下拉吃 dayKey 字符串；后者由前者派生，日期天然一致
    val timeline = remember(detail.chats, detail.supplements) {
        mergeTimelineDays(detail.chats, detail.supplements)
    }
    val days = remember(timeline) { timeline.map { it.dayKey } }
    val visible = remember(timeline, query, selectedDay) {
        filterTimeline(timeline, query, selectedDay, supplementKindLabel = { it.kind.label })
    }
    val personKey = detail.summary.id.value
    val initialEntryKeys = remember(personKey) {
        visible.flatMap { day -> day.entries.map(::timelineEntryKey) }.toHashSet()
    }
    val seenEntryKeys = remember(personKey) { mutableSetOf<String>() }

    if (hasChats || hasSupplements) {
        ChatToolbar(query = query, days = days, selectedDay = selectedDay, callbacks = callbacks)
    }

    if (visible.isEmpty()) {
        Column(modifier = Modifier.testTag(KnowledgeTags.CHAT_EMPTY)) {
            DetailCard {
                if (!hasChats && !hasSupplements) {
                    EmptyBlock(
                        text = "还没有聊天记录。",
                        icon = LbIcons.Chat,
                        actionLabel = "补充互动",
                        onAction = callbacks.onAddSupplement
                    )
                } else {
                    EmptyBlock(
                        text = "没有匹配的记录。",
                        icon = LbIcons.Chat,
                        actionLabel = "清除筛选",
                        onAction = {
                            callbacks.onSearch("")
                            callbacks.onSelectDay(null)
                        }
                    )
                }
            }
        }
    } else {
        Column(modifier = Modifier.testTag(KnowledgeTags.CHAT_LIST)) {
            visible.forEachIndexed { dayIndex, day ->
                TimelineDayGroup(
                    day = day,
                    isFirstDay = dayIndex == 0,
                    summary = detail.summary,
                    self = self,
                    tone = tone,
                    initialEntryKeys = initialEntryKeys,
                    seenEntryKeys = seenEntryKeys,
                    onEditSupplement = callbacks.onEditSupplement
                )
            }
        }
        Text(
            text = "${countTimelineEntries(visible)} 条记录 · ${if (query.isNotBlank() || selectedDay != null) "筛选结果" else "全部记录"}",
            style = KnowledgeText.ChatFoot.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
            color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = KnowledgeSpec.CHAT_FOOT_VERTICAL)
        )
    }

    if (archivedCandidates.isNotEmpty()) {
        ArchivedCandidatesBlock(candidates = archivedCandidates)
    }
}

/** 一天的统一时间线分组：日期头 → 按时间精确穿插的聊天气泡与补充互动提示条。 */
@Composable
private fun TimelineDayGroup(
    day: TimelineDay,
    isFirstDay: Boolean,
    summary: PersonSummary,
    self: UserProfile?,
    tone: PersonPalette,
    initialEntryKeys: Set<String>,
    seenEntryKeys: MutableSet<String>,
    onEditSupplement: (SupplementItem) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.CHAT_LIST_GAP)
    ) {
        ChatDayHeader(
            day = day.dayKey,
            modifier = if (isFirstDay) Modifier else Modifier.padding(top = KnowledgeSpec.CHAT_LIST_GAP)
        )
        day.entries.forEach { entry ->
            val key = timelineEntryKey(entry)
            TimelineEntryRow(
                entryKey = key,
                entry = entry,
                summary = summary,
                self = self,
                tone = tone,
                initialEntryKeys = initialEntryKeys,
                seenEntryKeys = seenEntryKeys,
                onEditSupplement = onEditSupplement
            )
        }
    }
}

/**
 * 时间线单条容器：首次加载与滚动不抖动；仅对本次会话新增的聊天/补充互动执行一次 220ms 轻柔滑入+淡入。
 */
@Composable
private fun TimelineEntryRow(
    entryKey: String,
    entry: TimelineEntry,
    summary: PersonSummary,
    self: UserProfile?,
    tone: PersonPalette,
    initialEntryKeys: Set<String>,
    seenEntryKeys: MutableSet<String>,
    onEditSupplement: (SupplementItem) -> Unit
) {
    val shouldAnimate = remember(entryKey) {
        entryKey !in initialEntryKeys && entryKey !in seenEntryKeys
    }
    val alpha = remember(entryKey) { Animatable(if (shouldAnimate) 0f else 1f) }
    val offsetY = remember(entryKey) { Animatable(if (shouldAnimate) 10f else 0f) }
    LaunchedEffect(entryKey) {
        seenEntryKeys.add(entryKey)
        if (shouldAnimate) {
            val spec = tween<Float>(
                durationMillis = LoveBrainMotion.TRANSITION_MS,
                easing = LoveBrainMotion.StandardEasing
            )
            launch { alpha.animateTo(1f, spec) }
            offsetY.animateTo(0f, spec)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha.value
                this.translationY = offsetY.value
            }
    ) {
        when (entry) {
            is TimelineEntry.Chat -> ChatBubble(
                message = entry.record,
                summary = summary,
                self = self,
                tone = tone
            )
            is TimelineEntry.Supplement -> SupplementStrip(
                item = entry.item,
                onEdit = { onEditSupplement(entry.item) }
            )
        }
    }
}

private fun timelineEntryKey(entry: TimelineEntry): String = when (entry) {
    is TimelineEntry.Chat -> "chat:${entry.record.id}"
    is TimelineEntry.Supplement -> "supp:${entry.item.id}"
}

/** 搜索框 + 按天筛选轨道（仅在时间线有内容时显示）。 */
@Composable
private fun ChatToolbar(query: String, days: List<String>, selectedDay: String?, callbacks: RecordCallbacks) {
    LbFieldInput(
        value = query,
        onValueChange = callbacks.onSearch,
        placeholder = "搜索聊天记录",
        useCardSurface = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(KnowledgeTags.CHAT_SEARCH),
        textStyle = KnowledgeText.ChatField
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.CHAT_TOOLBAR_GAP, bottom = KnowledgeSpec.CHAT_DAY_RAIL_BOTTOM)
            .horizontalScroll(rememberScrollState())
            .testTag(KnowledgeTags.CHAT_DAY_RAIL),
        horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.CHAT_DAY_CHIP_GAP)
    ) {
        DayChip(
            text = "全部日期",
            selected = selectedDay == null,
            haptic = selectedDay != null,
            onClick = { callbacks.onSelectDay(null) }
        )
        days.forEach { day ->
            DayChip(
                text = day,
                selected = selectedDay == day,
                haptic = selectedDay != day,
                onClick = { callbacks.onSelectDay(day) }
            )
        }
    }
}

/** 按天筛选胶囊（横向轨道，保证舒适触控高度）。 */
@Composable
private fun DayChip(
    text: String,
    selected: Boolean,
    haptic: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(18.dp)
    PressScaleBox(
        onClick = onClick,
        haptic = haptic,
        role = Role.Tab,
        contentDescription = if (selected) "$text，已选中" else text,
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) palette.accent else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = KnowledgeSpec.CHAT_DAY_CHIP_PADDING_H, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = KnowledgeText.ChatDayChip,
            color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
