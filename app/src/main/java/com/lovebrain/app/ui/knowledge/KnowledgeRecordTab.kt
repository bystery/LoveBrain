package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.SupplementItem

/** 纪事 Tab 的对外事件。 */
class RecordCallbacks(
    val onSearch: (String) -> Unit,
    val onSelectDay: (String?) -> Unit,
    val onEditSupplement: (SupplementItem) -> Unit,
    val onDeleteSupplement: (SupplementItem) -> Unit,
    val onAddSupplement: () -> Unit
)

/**
 * Tab 3「纪事」：补充互动全列表 → 聊天工具栏（搜索 + 按天胶囊）→ 左右气泡 → 可折叠已归档候选。
 *
 * 过滤本身不在这一层做：[query] 与 [selectedDay] 由 ViewModel 持有，这里只负责渲染
 * [filterChats] 的结果，保证「输入即筛」与 ViewModel 状态同步，而不是 UI 自己藏一份。
 */
@Composable
fun RecordTab(
    detail: PersonDetail,
    tone: PersonPalette,
    query: String,
    selectedDay: String?,
    archivedCandidates: List<ReplyCandidate>,
    focusedSupplementId: String?,
    audio: @Composable (String, String?) -> Unit,
    callbacks: RecordCallbacks
) {
    val palette = LoveBrainTheme.colors
    val visible = filterChats(detail.chats, query, selectedDay)
    val days = chatDayOptions(detail.chats)

    if (detail.supplements.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Spacing.md)
                .clip(RoundedCornerShape(18.dp))
                .background(palette.card)
                .padding(Spacing.lg)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.sm),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("补充互动", style = KnowledgeText.SectionTitle, color = palette.dark)
                Text("${detail.supplements.size} 条", style = KnowledgeText.Caption, color = palette.textSecondary)
            }
            sortedSupplements(detail.supplements).forEach { item ->
                key(item.id) {
                    RecordSupplement(item, item.id == focusedSupplementId, { callbacks.onEditSupplement(item) }, audio)
                }
            }
        }
    }

    // 聊天工具栏
    LbFieldInput(
        value = query,
        onValueChange = callbacks.onSearch,
        placeholder = "搜索聊天记录",
        modifier = Modifier
            .fillMaxWidth()
            .testTag(KnowledgeTags.CHAT_SEARCH)
    )
    Spacer(Modifier.height(Spacing.sm))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag(KnowledgeTags.CHAT_DAY_RAIL),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Chip(text = "全部日期", selected = selectedDay == null, onClick = { callbacks.onSelectDay(null) })
        days.forEach { day ->
            Chip(text = day, selected = selectedDay == day, onClick = { callbacks.onSelectDay(day) })
        }
    }
    Spacer(Modifier.height(Spacing.md))

    if (visible.isEmpty()) {
        Text(
            text = if (detail.chats.isEmpty()) "还没有聊天记录。" else "没有匹配的聊天记录。",
            style = KnowledgeText.Body,
            color = palette.textSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.xl)
                .testTag(KnowledgeTags.CHAT_EMPTY)
        )
    } else {
        Column(modifier = Modifier.testTag(KnowledgeTags.CHAT_LIST)) {
            visible.forEach { group ->
                Text(
                    group.dayKey,
                    style = KnowledgeText.Caption.copy(fontWeight = FontWeight.Medium),
                    color = palette.textSecondary,
                    modifier = Modifier.padding(vertical = Spacing.sm)
                )
                group.messages.forEach { message -> ChatBubble(message, tone) }
            }
        }
        Text(
            text = "${countMessages(visible)} 条消息 · ${if (query.isNotBlank() || selectedDay != null) "筛选结果" else "全部记录"}",
            style = KnowledgeText.Caption,
            color = palette.textSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.sm),
            textAlign = TextAlign.Center
        )
    }

    if (archivedCandidates.isNotEmpty()) {
        ArchivedCandidatesBlock(archivedCandidates)
    }
    Spacer(Modifier.height(Spacing.xl))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordSupplement(
    item: SupplementItem,
    focused: Boolean,
    onEdit: () -> Unit,
    audio: @Composable (String, String?) -> Unit
) {
    if (!focused) {
        SupplementRow(item, onEdit = onEdit, audio = audio)
        return
    }

    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    LaunchedEffect(requester, size, density) {
        if (size == IntSize.Zero) return@LaunchedEffect
        // 长记录定位到正文开头，并给悬浮按钮留下空间。
        val leadingHeight = with(density) { minOf(size.height.toFloat(), 160.dp.toPx()) + 76.dp.toPx() }
        requester.bringIntoView(Rect(0f, 0f, size.width.toFloat(), leadingHeight))
    }
    SupplementRow(
        item = item,
        modifier = Modifier.bringIntoViewRequester(requester).onGloballyPositioned { size = it.size },
        onEdit = onEdit,
        focused = true,
        audio = audio
    )
}

/** 左 `OTHER` / 右 `SELF` 的对话气泡。 */
@Composable
private fun ChatBubble(message: ChatRecord, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    val mine = message.isMine()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!mine) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tone.light)
            )
            Spacer(Modifier.width(Spacing.sm))
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Text(
                message.text,
                style = KnowledgeText.Body,
                color = palette.dark,
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (mine) tone.light.copy(alpha = 0.55f) else palette.card)
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
            )
            Text(
                if (message.dayKey == "日期未记录") "时间未记录" else formatChatTime(message.epochMillis),
                style = KnowledgeText.Tiny,
                color = palette.textHint
            )
        }
        if (mine) {
            Spacer(Modifier.width(Spacing.sm))
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) { Text("我", style = KnowledgeText.Tiny, color = palette.accent) }
        }
    }
}

/** 可折叠的「已归档候选」：明确标识它们是 AI 回复存档，不是真实对话。 */
@Composable
private fun ArchivedCandidatesBlock(candidates: List<ReplyCandidate>) {
    val palette = LoveBrainTheme.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.md)
            .clip(RoundedCornerShape(18.dp))
            .background(palette.soft)
            .padding(Spacing.lg)
    ) {
        PressScaleBox(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart,
            centerContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("已归档候选 · ${candidates.size} 条", style = KnowledgeText.SectionTitle, color = palette.dark)
                        Text("AI 生成过的回复存档，与真实聊天分开保存", style = KnowledgeText.Caption, color = palette.textSecondary)
                    }
                    Text(if (expanded) "收起" else "展开", style = KnowledgeText.Small, color = palette.accent)
                }
            }
        )
        if (expanded) {
            Spacer(Modifier.height(Spacing.sm))
            candidates.forEach { candidate ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = Spacing.sm)
                        .clip(RoundedCornerShape(13.dp))
                        .background(palette.card)
                        .padding(Spacing.md)
                ) {
                    Text(candidate.tone, style = KnowledgeText.Tiny, color = palette.accent)
                    Spacer(Modifier.height(2.dp))
                    Text(candidate.text, style = KnowledgeText.Body, color = palette.dark)
                }
            }
        }
    }
}
