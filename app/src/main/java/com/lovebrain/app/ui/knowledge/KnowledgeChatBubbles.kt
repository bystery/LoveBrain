package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.media.PrivateChatLightbox
import com.lovebrain.app.ui.media.PrivateChatThumbnail

internal const val CHAT_MEDIA_SUMMARY_MAX_CHARS = 2000
private const val CHAT_MEDIA_TAG_PREFIX = "kb_chat_media_"
private const val CHAT_MEDIA_SUMMARY_TAG_PREFIX = "kb_chat_media_summary_"
private const val CHAT_MEDIA_SUMMARY_HEADER = "聊天截图记录"
private const val CHAT_MEDIA_SUMMARY_EXPAND_HINT = "点击展开全部对话"
private const val CHAT_MEDIA_SUMMARY_COLLAPSE_HINT = "收起完整对话"
private val DIALOGUE_SPEAKER_PREFIXES = listOf("对方：", "我：", "对方:", "我:")
private val ChatMediaSummaryShape = RoundedCornerShape(8.dp)
private val ChatMediaSummaryToggleShape = RoundedCornerShape(4.dp)
private val ChatMediaSummaryCollapsedMaxHeight = 240.dp
private val ChatMediaSummaryToggleMinHeight = 36.dp
private val ChatMediaSummaryMaxWidth = 248.dp

internal data class MediaSummaryPreview(
    val normalizedText: String,
    val isMultilineDialogue: Boolean,
    val hasSpeakerLabels: Boolean,
    val shouldCollapse: Boolean
)

/** 归一化聊天截图描述：保留 `\n` 多行换行并对齐 2000 字上限，识别「对方：/我：」逐行对话结构。 */
internal fun prepareMediaSummaryPreview(rawSummary: String): MediaSummaryPreview? {
    val normalized = rawSummary
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .trim()
    if (normalized.isEmpty()) return null
    val clipped = if (normalized.length > CHAT_MEDIA_SUMMARY_MAX_CHARS) {
        normalized.take(CHAT_MEDIA_SUMMARY_MAX_CHARS).trimEnd()
    } else {
        normalized
    }
    if (clipped.isEmpty()) return null
    val lines = clipped.split('\n')
    val hasAnySpeakerPrefix = lines.any { line ->
        val trimmed = line.trimStart()
        DIALOGUE_SPEAKER_PREFIXES.any { trimmed.startsWith(it) }
    }
    val isMultilineDialogue = lines.size >= 2 && (hasAnySpeakerPrefix || lines.size >= 4)
    val hasSpeakerLabels = isMultilineDialogue && hasAnySpeakerPrefix
    val shouldCollapse = !isMultilineDialogue && (
        lines.any { it.length > 42 } || clipped.length > 84
        )
    return MediaSummaryPreview(
        normalizedText = clipped,
        isMultilineDialogue = isMultilineDialogue,
        hasSpeakerLabels = hasSpeakerLabels,
        shouldCollapse = shouldCollapse
    )
}

private fun buildDialogueAnnotatedString(
    text: String,
    speakerColor: Color,
    bodyColor: Color
): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    lines.forEachIndexed { index, line ->
        if (index > 0) append('\n')
        val trimmedStart = line.trimStart()
        val speakerPrefix = DIALOGUE_SPEAKER_PREFIXES.firstOrNull { trimmedStart.startsWith(it) }
        if (speakerPrefix != null) {
            withStyle(SpanStyle(color = speakerColor, fontWeight = FontWeight.SemiBold)) {
                append(speakerPrefix)
            }
            withStyle(SpanStyle(color = bodyColor)) {
                append(trimmedStart.removePrefix(speakerPrefix))
            }
        } else {
            withStyle(SpanStyle(color = bodyColor)) {
                append(line)
            }
        }
    }
}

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
    val summaryPreview = remember(mediaSummary) {
        mediaSummary?.let(::prepareMediaSummaryPreview)
    }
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
        if (summaryPreview != null) {
            Spacer(Modifier.height(4.dp))
            ChatMediaSummaryNote(
                preview = summaryPreview,
                mine = mine,
                surfaceBg = bubbleBg,
                includePrefix = true
            )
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
    val summaryPreview = remember(mediaSummary) {
        mediaSummary?.let(::prepareMediaSummaryPreview)
    }
    val summaryBg = if (mine) palette.card else palette.paper
    val summaryBorder = if (mine) bubbleBorder else palette.line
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
            contentDescription = summaryPreview?.normalizedText ?: caption ?: "聊天图片",
            modifier = Modifier
                .widthIn(max = 210.dp)
                .heightIn(max = 240.dp)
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
        if (summaryPreview != null) {
            Box(
                modifier = Modifier
                    .widthIn(max = ChatMediaSummaryMaxWidth)
                    .clip(ChatMediaSummaryShape)
                    .background(summaryBg)
                    .border(1.dp, summaryBorder, ChatMediaSummaryShape)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag(CHAT_MEDIA_SUMMARY_TAG_PREFIX + mediaKey)
            ) {
                ChatMediaSummaryNote(preview = summaryPreview, mine = mine, surfaceBg = summaryBg)
            }
        }
    }
}

@Composable
private fun ChatMediaSummaryNote(
    preview: MediaSummaryPreview,
    mine: Boolean,
    surfaceBg: Color,
    includePrefix: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val labelInk = if (mine) palette.chatOutgoingInk.copy(alpha = 0.78f) else KnowledgeInk.ink(palette, KnowledgeInk.SUB)
    val bodyInk = if (mine || preview.isMultilineDialogue) palette.dark else palette.chatOutgoingInk
    val speakerInk = palette.accent
    // 我方纯文字气泡底为 chatOutgoingBg，palette.action 仅 4.02–4.47:1，改用 chatOutgoingInk（8.23–8.66:1）达标 WCAG AA；
    // 我方图片卡摘要块底为 card、对方气泡底为 card/paper，palette.action 均达 4.56–5.36:1。
    val toggleInk = if (mine && surfaceBg == palette.chatOutgoingBg) palette.chatOutgoingInk else palette.action

    if (preview.isMultilineDialogue) {
        var expanded by remember(preview.normalizedText) { mutableStateOf(false) }
        var hasOverflow by remember(preview.normalizedText) { mutableStateOf(false) }
        val annotatedText = remember(preview.normalizedText, speakerInk, bodyInk) {
            if (preview.hasSpeakerLabels) {
                buildDialogueAnnotatedString(
                    text = preview.normalizedText,
                    speakerColor = speakerInk,
                    bodyColor = bodyInk
                )
            } else {
                AnnotatedString(preview.normalizedText)
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = CHAT_MEDIA_SUMMARY_HEADER,
                style = KnowledgeText.CardNote.copy(fontWeight = FontWeight.Medium),
                color = labelInk
            )
            // 折叠态不挂内部 verticalScroll，避免手指竖滑摘要时抢占外层时间线滚动，仅限高裁切并提示展开。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (!expanded) {
                            Modifier
                                .heightIn(max = ChatMediaSummaryCollapsedMaxHeight)
                                .clipToBounds()
                        } else {
                            Modifier
                        }
                    )
            ) {
                Text(
                    text = annotatedText,
                    style = KnowledgeText.Body.copy(lineHeight = 21.sp),
                    color = bodyInk,
                    onTextLayout = { layout ->
                        if (!expanded && layout.didOverflowHeight) {
                            hasOverflow = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (hasOverflow || expanded) {
                ChatMediaSummaryToggle(
                    expanded = expanded,
                    ink = toggleInk,
                    onToggle = { expanded = !expanded }
                )
            }
        }
    } else {
        var expanded by remember(preview.normalizedText) { mutableStateOf(false) }
        val displayText = if (includePrefix) "图片摘要：${preview.normalizedText}" else preview.normalizedText
        Column(
            modifier = if (preview.shouldCollapse) Modifier.fillMaxWidth() else Modifier,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = displayText,
                style = KnowledgeText.CardNote.copy(lineHeight = 17.sp),
                color = bodyInk,
                maxLines = if (preview.shouldCollapse && !expanded) 3 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis
            )
            if (preview.shouldCollapse) {
                ChatMediaSummaryToggle(
                    expanded = expanded,
                    ink = toggleInk,
                    onToggle = { expanded = !expanded }
                )
            }
        }
    }
}

@Composable
private fun ChatMediaSummaryToggle(
    expanded: Boolean,
    ink: Color,
    onToggle: () -> Unit
) {
    val label = if (expanded) CHAT_MEDIA_SUMMARY_COLLAPSE_HINT else CHAT_MEDIA_SUMMARY_EXPAND_HINT
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = ChatMediaSummaryToggleMinHeight)
                .clip(ChatMediaSummaryToggleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = label,
                    onClick = onToggle
                )
                .padding(horizontal = 4.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = KnowledgeText.CardNote.copy(fontWeight = FontWeight.Medium),
                color = ink
            )
        }
    }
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
