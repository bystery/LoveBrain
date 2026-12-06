package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.PersonSummary

/** 一天的聊天（原型 `.chatDay` + 其后的 `.msg`）：居中日期头，下面是这一天的气泡，间隔 8。 */
@Composable
internal fun ChatDayGroup(group: ChatGroup, summary: PersonSummary, tone: PersonPalette) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ChatDayHeader(day = group.dayKey)
        Column(verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.CHAT_LIST_GAP)) {
            group.messages.forEach { message -> ChatBubble(message = message, summary = summary, tone = tone) }
        }
    }
}

/** 日期头（原型 `.chatDay`）：两侧各一段 22% 宽的细线，文字居中夹在中间。 */
@Composable
private fun ChatDayHeader(day: String) {
    val rule = Modifier
        .height(KnowledgeSpec.CHAT_DAY_RULE_HEIGHT)
        .background(KnowledgeSpec.CHAT_DAY_RULE)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.CHAT_DAY_TOP, bottom = KnowledgeSpec.CHAT_DAY_BOTTOM),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = rule.weight(KnowledgeSpec.CHAT_DAY_RULE_FRACTION))
        Text(
            text = day,
            style = KnowledgeText.ChatDay,
            color = KnowledgeInk.ink(LoveBrainTheme.colors, KnowledgeInk.SUB),
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f - KnowledgeSpec.CHAT_DAY_RULE_FRACTION * 2f)
        )
        Box(modifier = rule.weight(KnowledgeSpec.CHAT_DAY_RULE_FRACTION))
    }
}

/**
 * 左「对方」/ 右「我」的气泡（原型 `.msg`）。对方气泡缺左上角，我方缺右上角。
 * 「气泡 + 时间」这一列最宽占行的 76%（原型 `.bubbleWrap{max-width:76%}`，360dp 命中 `@media(max-width:390px)`）。
 * 我方底色 `--person-soft`、描边 `--person-bg`，对应人物配色的 [PersonPalette.bg2] / [PersonPalette.bg]。
 */
@Composable
internal fun ChatBubble(message: ChatRecord, summary: PersonSummary, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    val mine = message.isMine()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!mine) {
            PersonPortrait(
                avatarIndex = summary.avatarIndex,
                photoFileName = summary.photoPath,
                modifier = Modifier
                    .size(KnowledgeSpec.CHAT_AVATAR)
                    .clip(RoundedCornerShape(KnowledgeSpec.CHAT_AVATAR_RADIUS))
                    .background(tone.light)
            )
            Spacer(modifier = Modifier.width(KnowledgeSpec.CHAT_ROW_GAP))
        }
        Column(modifier = Modifier.fillMaxWidth(KnowledgeSpec.CHAT_BUBBLE_MAX_FRACTION)) {
            val radius = KnowledgeSpec.CHAT_BUBBLE_RADIUS
            val shape = if (mine) RoundedCornerShape(radius, 0.dp, radius, radius) else RoundedCornerShape(0.dp, radius, radius, radius)
            Text(
                text = message.text,
                style = KnowledgeText.ChatBubble,
                color = palette.dark,
                modifier = Modifier
                    .clip(shape)
                    .background(if (mine) tone.bg2 else palette.card)
                    .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (mine) tone.bg else palette.line, shape)
                    .padding(horizontal = KnowledgeSpec.CHAT_BUBBLE_PADDING_H, vertical = KnowledgeSpec.CHAT_BUBBLE_PADDING_V)
                    .align(if (mine) Alignment.End else Alignment.Start)
            )
            Text(
                text = if (message.dayKey == "日期未记录") "时间未记录" else formatChatTime(message.epochMillis),
                style = KnowledgeText.ChatTime,
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                modifier = Modifier
                    .padding(top = KnowledgeSpec.CHAT_TIME_TOP)
                    .align(if (mine) Alignment.End else Alignment.Start)
            )
        }
        if (mine) {
            Spacer(modifier = Modifier.width(KnowledgeSpec.CHAT_ROW_GAP))
            Box(
                modifier = Modifier
                    .size(KnowledgeSpec.CHAT_AVATAR)
                    .clip(RoundedCornerShape(KnowledgeSpec.CHAT_AVATAR_RADIUS))
                    .background(KnowledgeSpec.CHAT_ME_PLATE),
                contentAlignment = Alignment.Center
            ) {
                Text("我", style = KnowledgeText.MeBox, color = palette.accent)
            }
        }
    }
}
