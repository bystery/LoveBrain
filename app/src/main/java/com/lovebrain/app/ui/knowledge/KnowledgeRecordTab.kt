package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
 * Tab「纪事」（原型 `recordPanel`）：补充互动卡 → 聊天工具栏（搜索 + 按天胶囊）→ 聊天列表 → 脚注。
 *
 * 过滤本身不在这一层做：[query] 与 [selectedDay] 由 ViewModel 持有，这里只渲染 [filterChats] 的结果，
 * 保证「输入即筛」与 ViewModel 状态同步，而不是 UI 自己藏一份。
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
        // 本 Tab 是面板容器的唯一子节点，卡与卡之间的 11dp 间距不会自动给到这里，得自己补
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
                        onEdit = { callbacks.onEditSupplement(item) },
                        audio = audio
                    )
                }
            }
        }
    }

    ChatToolbar(query = query, days = days, selectedDay = selectedDay, callbacks = callbacks)

    if (visible.isEmpty()) {
        // 空态保留独立 tag：路由流程单测靠它断言「筛选无结果」与「从未导入」两种空
        Column(modifier = Modifier.testTag(KnowledgeTags.CHAT_EMPTY)) {
            DetailCard {
                EmptyBlock(
                    text = if (detail.chats.isEmpty()) "还没有聊天记录。" else "没有匹配的聊天记录。",
                    icon = LbIcons.Notebook
                )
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

/** 搜索框 + 按天筛选轨道（原型 `chatToolbar`：搜索框与日期下拉之间 7，整组距聊天列表 12）。 */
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

/** 按天筛选胶囊（原型为 `<select>`；Android 落为横向轨道，见 [KnowledgeSpec.CHAT_DAY_CHIP_HEIGHT]）。 */
@Composable
private fun DayChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.CHAT_DAY_CHIP_RADIUS)
    PressScaleBox(
        onClick = onClick,
        role = Role.Tab,
        contentDescription = if (selected) "$text，已选中" else text,
        modifier = Modifier
            .height(KnowledgeSpec.CHAT_DAY_CHIP_HEIGHT)
            .clip(shape)
            .background(if (selected) palette.accent else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = KnowledgeSpec.CHAT_DAY_CHIP_PADDING_H)
    ) {
        Text(
            text = text,
            style = KnowledgeText.ChatDayChip,
            color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
            maxLines = 1
        )
    }
}
