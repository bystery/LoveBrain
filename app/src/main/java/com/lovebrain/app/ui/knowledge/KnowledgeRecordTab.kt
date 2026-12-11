package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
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
 * Tab「纪事」：补充互动卡 → 聊天工具栏（有聊天才显示搜索 + 按天胶囊）→ 聊天列表 → 脚注。
 */
@Composable
fun RecordTab(
    detail: PersonDetail,
    tone: PersonPalette,
    query: String,
    selectedDay: String?,
    archivedCandidates: List<ReplyCandidate>,
    focusedSupplementId: String?,
    callbacks: RecordCallbacks
) {
    val palette = LoveBrainTheme.colors
    val hasChats = detail.chats.isNotEmpty()
    val visible = filterChats(detail.chats, query, selectedDay)
    val days = chatDayOptions(detail.chats)

    if (detail.supplements.isNotEmpty()) {
        DetailCard(modifier = Modifier.padding(bottom = KnowledgeSpec.CARD_GAP)) {
            CardHeader(title = "补充互动", icon = LbIcons.Notebook, note = "${detail.supplements.size} 条")
            Column(
                modifier = Modifier.padding(top = KnowledgeSpec.SUPP_ITEMS_TOP),
                verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.SUPP_ITEM_GAP)
            ) {
                sortedSupplements(detail.supplements).forEach { item ->
                    RecordSupplement(
                        item = item,
                        focused = item.id == focusedSupplementId,
                        onEdit = { callbacks.onEditSupplement(item) }
                    )
                }
            }
        }
    }

    if (hasChats) {
        ChatToolbar(query = query, days = days, selectedDay = selectedDay, callbacks = callbacks)
    }

    if (visible.isEmpty()) {
        Column(modifier = Modifier.testTag(KnowledgeTags.CHAT_EMPTY)) {
            DetailCard {
                if (!hasChats) {
                    EmptyBlock(
                        text = "还没有聊天记录。",
                        icon = LbIcons.Chat,
                        actionLabel = "补充互动",
                        onAction = callbacks.onAddSupplement
                    )
                } else {
                    EmptyBlock(
                        text = "没有匹配的聊天记录。",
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
            visible.forEach { group ->
                ChatDayGroup(group = group, summary = detail.summary, tone = tone)
            }
        }
        Text(
            text = "${countMessages(visible)} 条消息 · ${if (query.isNotBlank() || selectedDay != null) "筛选结果" else "全部记录"}",
            style = KnowledgeText.ChatFoot,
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

/** 搜索框 + 按天筛选轨道（仅在有聊天记录时显示）。 */
@Composable
private fun ChatToolbar(query: String, days: List<String>, selectedDay: String?, callbacks: RecordCallbacks) {
    LbFieldInput(
        value = query,
        onValueChange = callbacks.onSearch,
        placeholder = "搜索聊天记录",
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
        DayChip(text = "全部日期", selected = selectedDay == null, onClick = { callbacks.onSelectDay(null) })
        days.forEach { day ->
            DayChip(text = day, selected = selectedDay == day, onClick = { callbacks.onSelectDay(day) })
        }
    }
}

/** 按天筛选胶囊（横向轨道，保证舒适触控高度）。 */
@Composable
private fun DayChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(18.dp)
    PressScaleBox(
        onClick = onClick,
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
            maxLines = 1
        )
    }
}
