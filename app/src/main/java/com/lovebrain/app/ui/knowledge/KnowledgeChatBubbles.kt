package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.media.PrivateChatLightbox
import com.lovebrain.app.ui.media.PrivateChatThumbnail

private const val CHAT_MEDIA_TAG_PREFIX = "kb_chat_media_"
private const val CHAT_MEDIA_SUMMARY_TAG_PREFIX = "kb_chat_media_summary_"
private val ChatMediaSummaryShape = RoundedCornerShape(8.dp)

/** 日期头：两侧各一段 22% 宽的细线，文字居中夹在中间。 */
@Composable
internal fun ChatDayHeader(day: String, modifier: Modifier = Modifier) {
    val rule = Modifier
        .height(KnowledgeSpec.CHAT_DAY_RULE_HEIGHT)
        .background(KnowledgeSpec.CHAT_DAY_RULE)
    Row(
        modifier = modifier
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f - KnowledgeSpec.CHAT_DAY_RULE_FRACTION * 2f)
                .padding(horizontal = 8.dp)
        )
        Box(modifier = rule.weight(KnowledgeSpec.CHAT_DAY_RULE_FRACTION))
    }
}

/**
 * 左右完全对称的气泡布局：
 * - 对方在左、我方在右，均以顶角对齐头像且尖角靠向己侧头像；
 * - 基于整行可用宽度计算同一气泡最大宽度上限，避免左右气泡最大宽度不等或挤掉右侧头像。
 * - 我方头像用 [ChatSelfAvatar] 画真实个人头像（资料缺失时回退轻柔默认图标）。
 * - 带 `mediaKey` 的聊天图片渲染 [PrivateChatThumbnail]，点击以纯 Compose [PrivateChatLightbox] 全屏预览，并展示 `mediaSummary`。
 */
@Composable
internal fun ChatBubble(message: ChatRecord, summary: PersonSummary, self: UserProfile?, tone: PersonPalette) {
    val palette = LoveBrainTheme.colors
    val mine = message.isMine()
    val mediaKey = message.mediaKey?.takeIf { it.isNotBlank() }
    val mediaSummary = message.mediaSummary?.takeIf { it.isNotBlank() }
    var previewMediaKey by remember(message.id, mediaKey) { mutableStateOf<String?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val bubbleMax = (maxWidth * KnowledgeSpec.CHAT_BUBBLE_MAX_FRACTION - KnowledgeSpec.CHAT_AVATAR - KnowledgeSpec.CHAT_ROW_GAP)
            .coerceAtLeast(120.dp)
            .coerceAtMost(420.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            if (!mine) {
                PersonPortrait(
                    avatarIndex = summary.avatarIndex,
                    photoFileName = summary.photoPath,
                    modifier = Modifier
                        .size(KnowledgeSpec.CHAT_AVATAR)
                        .clip(RoundedCornerShape(KnowledgeSpec.CHAT_AVATAR_RADIUS))
                        .background(tone.light)
                        .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, RoundedCornerShape(KnowledgeSpec.CHAT_AVATAR_RADIUS))
                )
                Spacer(modifier = Modifier.width(KnowledgeSpec.CHAT_ROW_GAP))
            }
            Column(
                modifier = Modifier.widthIn(max = bubbleMax),
                horizontalAlignment = if (mine) Alignment.End else Alignment.Start
            ) {
                val radius = KnowledgeSpec.CHAT_BUBBLE_RADIUS
                val shape = if (mine) RoundedCornerShape(radius, 0.dp, radius, radius) else RoundedCornerShape(0.dp, radius, radius, radius)
                val bubbleBg = if (mine) palette.chatOutgoingBg else palette.card
                val bubbleBorder = if (mine) palette.chatOutgoingBorder else palette.line
                val bubbleInk = if (mine) palette.chatOutgoingInk else palette.dark
                if (mediaKey != null) {
                    ChatBubbleMediaCard(
                        mediaKey = mediaKey,
                        caption = message.text.takeIf { it.isNotBlank() && it != "[图片]" },
                        mediaSummary = mediaSummary,
                        shape = shape,
                        bubbleBg = bubbleBg,
                        bubbleBorder = bubbleBorder,
                        bubbleInk = bubbleInk,
                        mine = mine,
                        onPreview = { previewMediaKey = mediaKey }
                    )
                } else {
                    ChatBubbleTextSurface(
                        text = message.text,
                        shape = shape,
                        bubbleBg = bubbleBg,
                        bubbleBorder = bubbleBorder,
                        bubbleInk = bubbleInk,
                        mediaSummary = mediaSummary,
                        mine = mine
                    )
                }
                Text(
                    text = if (message.dayKey == "日期未记录") "时间未记录" else formatChatTime(message.epochMillis),
                    style = KnowledgeText.ChatTime,
                    color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                    modifier = Modifier.padding(top = KnowledgeSpec.CHAT_TIME_TOP)
                )
            }
            if (mine) {
                Spacer(modifier = Modifier.width(KnowledgeSpec.CHAT_ROW_GAP))
                ChatSelfAvatar(self = self)
            }
        }
    }

    previewMediaKey?.let { activeKey ->
        PrivateChatLightbox(
            mediaKey = activeKey,
            summary = mediaSummary,
            onDismiss = { previewMediaKey = null }
        )
    }
}

@Composable
private fun ChatBubbleTextSurface(
    text: String,
    shape: RoundedCornerShape,
    bubbleBg: Color,
    bubbleBorder: Color,
    bubbleInk: Color,
    mediaSummary: String?,
    mine: Boolean
) {
    Column(
        modifier = Modifier
            .clip(shape)
            .background(bubbleBg)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, bubbleBorder, shape)
            .padding(horizontal = KnowledgeSpec.CHAT_BUBBLE_PADDING_H, vertical = KnowledgeSpec.CHAT_BUBBLE_PADDING_V)
    ) {
        Text(
            text = text,
            style = KnowledgeText.ChatBubble,
            color = bubbleInk
        )
        if (mediaSummary != null) {
            Spacer(Modifier.height(4.dp))
            ChatMediaSummaryNote(summary = mediaSummary, mine = mine)
        }
    }
}

@Composable
private fun ChatBubbleMediaCard(
    mediaKey: String,
    caption: String?,
    mediaSummary: String?,
    shape: RoundedCornerShape,
    bubbleBg: Color,
    bubbleBorder: Color,
    bubbleInk: Color,
    mine: Boolean,
    onPreview: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val summaryBg = if (mine) palette.card.copy(alpha = 0.72f) else palette.soft
    Column(
        modifier = Modifier
            .clip(shape)
            .background(bubbleBg)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, bubbleBorder, shape)
            .padding(horizontal = KnowledgeSpec.CHAT_BUBBLE_PADDING_H, vertical = KnowledgeSpec.CHAT_BUBBLE_PADDING_V),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PrivateChatThumbnail(
            mediaKey = mediaKey,
            contentDescription = mediaSummary ?: caption ?: "聊天图片",
            modifier = Modifier
                .widthIn(max = 188.dp)
                .heightIn(max = 220.dp)
                .testTag(CHAT_MEDIA_TAG_PREFIX + mediaKey),
            onClick = onPreview
        )
        if (caption != null) {
            Text(
                text = caption,
                style = KnowledgeText.ChatBubble,
                color = bubbleInk
            )
        }
        if (mediaSummary != null) {
            Box(
                modifier = Modifier
                    .clip(ChatMediaSummaryShape)
                    .background(summaryBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag(CHAT_MEDIA_SUMMARY_TAG_PREFIX + mediaKey)
            ) {
                ChatMediaSummaryNote(summary = mediaSummary, mine = mine)
            }
        }
    }
}

@Composable
private fun ChatMediaSummaryNote(summary: String, mine: Boolean) {
    val palette = LoveBrainTheme.colors
    val summaryInk = if (mine) palette.chatOutgoingInk.copy(alpha = 0.86f) else KnowledgeInk.ink(palette, KnowledgeInk.SUB)
    Text(
        text = "图片摘要：$summary",
        style = KnowledgeText.CardNote,
        color = summaryInk,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

/** 我方消息右侧的头像：真实个人资料优先，资料未就绪时回退轻柔默认图标。 */
@Composable
private fun ChatSelfAvatar(self: UserProfile?) {
    val palette = LoveBrainTheme.colors
    val plate = Modifier
        .size(KnowledgeSpec.CHAT_AVATAR)
        .clip(RoundedCornerShape(KnowledgeSpec.CHAT_AVATAR_RADIUS))
        .background(KnowledgeSpec.CHAT_ME_PLATE)
        .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, RoundedCornerShape(KnowledgeSpec.CHAT_AVATAR_RADIUS))
    if (self != null) {
        PersonPortrait(
            avatarIndex = self.avatarIndex,
            photoFileName = self.photoPath,
            modifier = plate
        )
    } else {
        Box(modifier = plate, contentAlignment = Alignment.Center) {
            KnowledgeIcon(imageVector = LbIcons.Person, tint = palette.accent, modifier = Modifier.size(16.dp))
        }
    }
}
