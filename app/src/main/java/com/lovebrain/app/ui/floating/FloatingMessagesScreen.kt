package com.lovebrain.app.ui.floating

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.roundAdvisorNote
import com.lovebrain.app.feature.floating.roundMessages
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MediaParseStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.PersonPortrait
import com.lovebrain.app.ui.media.PrivateChatThumbnail
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val MESSAGE_LIST_CONTAINER_TAG = "floating_message_list_container"
internal const val MESSAGE_BUBBLE_TAG_PREFIX = "floating_message_bubble_"
internal const val MESSAGE_MEDIA_TAG_PREFIX = "floating_message_media_"
internal const val MESSAGE_AVATAR_TAG_PREFIX = "floating_message_avatar_"
internal const val MESSAGE_DELETE_TAG_PREFIX = "floating_message_delete_"
internal const val MESSAGE_SUPPLEMENT_TAG = "floating_supplement"
internal const val MESSAGE_GENERATE_TAG = "floating_generate_reply"
internal const val MESSAGE_STOP_TAG = "floating_stop_generation"
internal const val MESSAGE_CONFIRM_NOTE_TAG = "floating_confirm_note"
internal const val MESSAGE_SCREENSHOT_TAG = "floating_capture_screenshot"
internal const val MESSAGE_UPLOAD_TAG = "floating_upload_image"
internal const val MESSAGE_TOP_UPLOAD_TAG = "floating_top_upload_image"
internal const val MESSAGE_CLEAR_NOTE_TAG = "floating_clear_note"
internal const val MESSAGE_MEDIA_RETRY_TAG_PREFIX = "floating_message_media_retry_"
internal const val MESSAGE_MEDIA_CANCEL_TAG_PREFIX = "floating_message_media_cancel_"
internal const val MESSAGE_MEDIA_SUPPLEMENT_TAG_PREFIX = "floating_message_media_supplement_"
internal const val MESSAGE_MEDIA_DELETE_TAG_PREFIX = "floating_message_media_delete_"
internal const val MESSAGE_MEDIA_SUMMARY_INPUT_TAG_PREFIX = "floating_message_summary_input_"
internal const val MESSAGE_MEDIA_SUMMARY_DONE_TAG_PREFIX = "floating_message_summary_done_"
/** 消息屏根容器：有界高度下铺满，无界高度下仅铺宽 */
internal const val MESSAGE_SCREEN_ROOT_TAG = "floating_messages_root"
/** 消息屏底段：补充小字 / 供应商提示（可让位块）+ 三键操作行 */
internal const val MESSAGE_FOOTER_TAG = "floating_messages_footer"
/** 消息屏三键操作行《补充》《生成回复/解析中…》《上传/截屏》，恒完整贴底 */
internal const val MESSAGE_ACTIONS_TAG = "floating_messages_actions"

internal enum class MessageCenterActionRole {
    GENERATE,
    STOP,
    CONFIRM_NOTE
}

internal enum class MessageRightActionRole {
    UPLOAD,
    SCREENSHOT
}

internal data class MessageActionBarSpec(
    val supplementWeight: Float,
    val primaryWeight: Float,
    val rightWeight: Float,
    val supplementLabel: String,
    val primaryLabel: String,
    val primaryRole: MessageCenterActionRole,
    val primaryEmphasized: Boolean,
    val rightLabel: String,
    val rightRole: MessageRightActionRole,
    val showTopUploadButton: Boolean,
    val actionsLocked: Boolean,
    val supplementEnabled: Boolean,
    val primaryEnabled: Boolean,
    val rightEnabled: Boolean,
    val topUploadEnabled: Boolean
)

/**
 * 消息屏底部三键操作栏纯状态规格：
 * - 三键顺序恒为《补充》《生成回复/停止生成/确认补充/解析中…》《上传/截屏》，宽度比例严格 `1 : 2 : 1`；
 * - 未开启截屏采集（`!screenshotCaptureEnabled`，默认）：右下角直达「上传」；
 * - 已开启截屏采集（`screenshotCaptureEnabled`）：右下角为「截屏」，同时顶部输入行「+」旁提供轻量「上传图片」小按钮；
 * - `pickingImage` 或 `capturingScreenshot` 期间整行锁死防连点；
 * - `hasParsingMedia` 期间暂禁「生成回复」并显示「解析中…」，防止发空文本。
 */
internal fun resolveMessageActionBarSpec(
    hasMessages: Boolean,
    hasNote: Boolean,
    editingAdvisorNote: Boolean,
    generating: Boolean,
    capturingScreenshot: Boolean,
    pickingImage: Boolean = false,
    hasParsingMedia: Boolean = false,
    screenshotCaptureEnabled: Boolean = true,
    providerReady: Boolean
): MessageActionBarSpec {
    val actionsLocked = capturingScreenshot || pickingImage
    val busyMediaAction = capturingScreenshot || pickingImage
    val primaryRole = when {
        generating -> MessageCenterActionRole.STOP
        editingAdvisorNote -> MessageCenterActionRole.CONFIRM_NOTE
        else -> MessageCenterActionRole.GENERATE
    }
    val primaryLabel = when (primaryRole) {
        MessageCenterActionRole.STOP -> "停止生成"
        MessageCenterActionRole.CONFIRM_NOTE -> "确认补充"
        MessageCenterActionRole.GENERATE -> if (hasParsingMedia) "解析中…" else "生成回复"
    }
    val supplementLabel = when {
        editingAdvisorNote -> "退出补充"
        hasNote -> "改补充"
        else -> "补充"
    }
    val rightRole = if (screenshotCaptureEnabled) {
        MessageRightActionRole.SCREENSHOT
    } else {
        MessageRightActionRole.UPLOAD
    }
    val rightLabel = when (rightRole) {
        MessageRightActionRole.SCREENSHOT -> "截屏"
        MessageRightActionRole.UPLOAD -> "上传"
    }
    val supplementEnabled = !actionsLocked && !generating
    val primaryEnabled = when (primaryRole) {
        MessageCenterActionRole.STOP -> !busyMediaAction
        MessageCenterActionRole.CONFIRM_NOTE -> !actionsLocked
        MessageCenterActionRole.GENERATE -> !actionsLocked && !hasParsingMedia && providerReady && hasMessages
    }
    val primaryEmphasized = when (primaryRole) {
        MessageCenterActionRole.STOP -> true
        MessageCenterActionRole.CONFIRM_NOTE -> true
        MessageCenterActionRole.GENERATE -> hasMessages && !hasParsingMedia
    }
    return MessageActionBarSpec(
        supplementWeight = 1f,
        primaryWeight = 2f,
        rightWeight = 1f,
        supplementLabel = supplementLabel,
        primaryLabel = primaryLabel,
        primaryRole = primaryRole,
        primaryEmphasized = primaryEmphasized,
        rightLabel = rightLabel,
        rightRole = rightRole,
        showTopUploadButton = screenshotCaptureEnabled,
        actionsLocked = actionsLocked,
        supplementEnabled = supplementEnabled,
        primaryEnabled = primaryEnabled,
        rightEnabled = !actionsLocked && !generating,
        topUploadEnabled = !actionsLocked && !generating
    )
}

internal const val MESSAGE_MEDIA_SUMMARY_TAG_PREFIX = "floating_message_summary_"
private const val SCREENSHOT_PLACEHOLDER_TEXT = "[图片]"
internal const val MESSAGE_MEDIA_SUMMARY_COLLAPSED_MAX_LINES = 3
private val MessageBubbleScreenshotMaxSize = 160.dp

internal data class MessageBubbleContentSpec(
    val mediaKey: String?,
    val text: String,
    val summary: String?,
    val parseStatus: MediaParseStatus,
    val parseError: String?
)

/**
 * 解析单条消息气泡的渲染载荷：
 * - 兼容纯文本、纯图片与图文混合消息，并归一化空摘要（完整保留多行 `\n` 对话结构）；
 * - 带图消息若文本为空或仅为占位符 `[图片]`，不输出冗余占位文字（仅在用户手打文字或存在 `mediaSummary` 时展示文字）；
 * - 带图消息若存在非空 `mediaSummary`，无论当前处于 `READY` 还是 `FAILED` 均保留摘要展示。
 */
internal fun resolveMessageBubbleContent(message: CapturedMessage): MessageBubbleContentSpec {
    val mediaKey = message.mediaKey?.trim()?.takeIf { it.isNotEmpty() }
    val rawText = message.text.trim()
    val summary = message.mediaSummary
        ?.replace("\r\n", "\n")
        ?.replace('\r', '\n')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    val visibleText = if (mediaKey != null && (rawText.isEmpty() || rawText == SCREENSHOT_PLACEHOLDER_TEXT)) {
        ""
    } else {
        rawText
    }
    val parseError = message.mediaParseError?.trim()?.takeIf { it.isNotEmpty() }
    return MessageBubbleContentSpec(
        mediaKey = mediaKey,
        text = visibleText,
        summary = summary,
        parseStatus = message.mediaParseStatus,
        parseError = parseError
    )
}

/** 缩略图下方自动看图解析区的 4 种渲染态（纯函数，UI 与单测共用）。 */
internal enum class MessageMediaParseUiMode {
    PARSING,
    READY,
    FAILED,
    NONE
}

internal data class MessageMediaParseUiSpec(
    val mode: MessageMediaParseUiMode,
    val summary: String?,
    val errorText: String?,
    val canRetry: Boolean,
    val canDelete: Boolean
)

/**
 * 解析带图消息缩略图下方的看图解析区状态：
 * - [MediaParseStatus.PARSING]：展示轻量看图 loading；
 * - [MediaParseStatus.READY]（或任意态下 `mediaSummary` 非空）：展示默认折叠 3 行可展开编辑的解析文本；
 * - [MediaParseStatus.FAILED]（且无摘要）：展示错误原因 + 重试 / 补字 / 删除；
 * - [MediaParseStatus.NONE]：兼容旧历史无解析态图片，不额外占位。
 */
internal fun resolveMessageMediaParseUi(
    content: MessageBubbleContentSpec,
    actionsEnabled: Boolean
): MessageMediaParseUiSpec {
    if (content.mediaKey == null) {
        return MessageMediaParseUiSpec(
            mode = MessageMediaParseUiMode.NONE,
            summary = content.summary,
            errorText = null,
            canRetry = false,
            canDelete = false
        )
    }
    val mode = when {
        content.parseStatus == MediaParseStatus.PARSING -> MessageMediaParseUiMode.PARSING
        content.parseStatus == MediaParseStatus.READY || content.summary != null -> MessageMediaParseUiMode.READY
        content.parseStatus == MediaParseStatus.FAILED -> MessageMediaParseUiMode.FAILED
        else -> MessageMediaParseUiMode.NONE
    }
    val defaultError = "看图解析失败，可重试或手动补字"
    return MessageMediaParseUiSpec(
        mode = mode,
        summary = content.summary,
        errorText = if (mode == MessageMediaParseUiMode.FAILED) (content.parseError ?: defaultError) else null,
        canRetry = mode == MessageMediaParseUiMode.FAILED && actionsEnabled,
        canDelete = mode == MessageMediaParseUiMode.FAILED && actionsEnabled
    )
}

private val MediaDialogueSpeakerPrefix = Regex("^(对方|我)([：:])")

/** 顶部输入与底部动作区按内容测量，消息列表按内容撑开，超出窗口上限才内部滚动。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FloatingMessagesScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit,
    onReleaseInput: () -> Unit = {},
    onPreviewMediaChange: ((String?) -> Unit)? = null,
    onCaptureScreenshot: () -> Unit = {},
    onUploadImage: () -> Unit = {},
    resizeHandle: (@Composable () -> Unit)? = null
) {
    // 使用共享契约扩展属性兼容 Editing 与 Results（从回复页滑回消息页时完整保留列表与补充）
    val messages = state.round.roundMessages
    val note = state.round.roundAdvisorNote

    val hapticView = LocalView.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density

    val list = rememberLazyListState()
    // 「用户是不是正停在最新那条上」要**先于**新消息插入就有一个读数：
    // LaunchedEffect 等新条目布局完才跑，那时读到的永远是「贴底」，判定就成了摆设。
    // 所以用 snapshotFlow 持续把「贴底」维护成一个 state，新增时直接读它。
    // isScrollInProgress 不分手指滚动和程序滚动：自己发的 scrollToItem 期间它也是 true，
    // 若不拦，贴底读数会被自己的跟随滚动写成 false，连发两条时第二条就不跟了。
    val followSlackPx = with(LocalDensity.current) { 8.dp.toPx() }
    var atLatest by remember(state.activePerson?.id) { mutableStateOf(true) }
    var programmaticFollow by remember(state.activePerson?.id) { mutableStateOf(false) }
    var lastObservedCount by remember(list, state.activePerson?.id) { mutableIntStateOf(0) }
    LaunchedEffect(list, state.activePerson?.id) {
        snapshotFlow {
            val info = list.layoutInfo
            // 空态占位项不算消息：只看带 String key 的真消息条目
            val lastMessage = info.visibleItemsInfo.lastOrNull { it.key is String }
            info.totalItemsCount to shouldFollowNewMessage(
                lastVisibleOffset = lastMessage?.offset,
                lastVisibleSize = lastMessage?.size,
                lastVisibleIsFinal = lastMessage?.index == info.totalItemsCount - 1,
                viewportEnd = info.viewportEndOffset,
                slackPx = followSlackPx
            )
        }.collect { (count, follow) ->
            // 条目数刚变的那一拍是「数据已到、列表还没完成跟随」：保留原阅读位置，
            // 由下面的 effect 决定跟不跟；不能把「旧末条暂时不是新末条」误判成用户上翻。
            if (count != lastObservedCount) {
                lastObservedCount = count
            } else if (!programmaticFollow) {
                atLatest = follow
            }
        }
    }
    // 首帧（含换人物）直接钉在底部；之后只在本来就贴底时才跟到最新，且用瞬时滚动不播动画
    var settled by remember(state.activePerson?.id) { mutableStateOf(false) }
    val laidOutItemCount by remember(list, state.activePerson?.id) {
        derivedStateOf { list.layoutInfo.totalItemsCount }
    }
    LaunchedEffect(messages.size, laidOutItemCount, state.activePerson?.id) {
        val expectedItems = if (messages.isEmpty()) 1 else messages.size
        // LazyColumn 的新条目数要等一次测量才进来；早了 scrollToItem 会被旧总数夹住，随后不再重跑。
        if (list.layoutInfo.totalItemsCount != expectedItems) return@LaunchedEffect
        val follow = !settled
        settled = true
        if (follow || atLatest) {
            if (messages.isNotEmpty()) {
                programmaticFollow = true
                try {
                    list.scrollToItem(messages.lastIndex)
                } finally {
                    programmaticFollow = false
                }
                atLatest = true
            }
        }
    }

    // ── 长按拖动重排：认人靠 id，画位置靠累计位移 ────────────────────────────
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var dragSession by remember { mutableIntStateOf(0) }
    var edgeSpeedPx by remember { mutableFloatStateOf(0f) }
    var pendingSwapFrom by remember { mutableIntStateOf(-1) }
    val currentMessages by rememberUpdatedState(messages)
    val hasParsingMedia = messages.any { it.mediaParseStatus == MediaParseStatus.PARSING }
    val actionsLocked = state.generating || state.capturingScreenshot || state.pickingImage
    val canReorder by rememberUpdatedState(!actionsLocked)
    val edgeZonePx = MessageDrag.EDGE_ZONE_DP * density

    val endDrag = {
        draggedId = null
        dragOffsetY = 0f
        edgeSpeedPx = 0f
        pendingSwapFrom = -1
    }

    // 手指帧与自动滚动帧都只走这一颗：现读最新 layoutInfo，交换、补偿、夹持同一坐标空间。
    val runDragFrame: (Float?, Float) -> Int = { fingerY, requestedScrollPx ->
        val id = draggedId
        val layout = list.layoutInfo
        val rows = layout.visibleItemsInfo.map { DragSlot(it.index, it.offset, it.size, it.key as? String) }
        val dragged = rows.firstOrNull { it.key == id }
        val viewportStart = layout.viewportStartOffset
        val viewportEnd = layout.viewportEndOffset
        when {
            id == null || dragged == null || viewportEnd <= viewportStart -> {
                // 被拖那格从数据/视口里消失：就地结束，不让 draggedId 悬住把横滑一直压住
                if (id != null && dragged == null) endDrag()
                edgeSpeedPx = 0f
                0
            }
            !dragSwapIsSettled(dragged.index, pendingSwapFrom) -> {
                // 上一次交换还没落到布局：这一帧不滚，只维持手势
                edgeSpeedPx = fingerY?.let { edgeAutoScrollSpeedPx(it, viewportStart, viewportEnd, edgeZonePx) }
                    ?: requestedScrollPx
                0
            }
            else -> {
                val keepVisible = (MessageDrag.KEEP_VISIBLE_DP * density).toInt()
                val scrollPx = budgetedAutoScrollPx(requestedScrollPx, dragged, viewportStart, viewportEnd, keepVisible)
                val shifted = dragged.copy(offsetPx = dragged.offsetPx - scrollPx)
                val above = rows.firstOrNull { it.index == shifted.index - 1 }
                    ?.let { it.copy(offsetPx = it.offsetPx - scrollPx) }
                val below = rows.firstOrNull { it.index == shifted.index + 1 }
                    ?.let { it.copy(offsetPx = it.offsetPx - scrollPx) }
                var offsetPx = dragOffsetY + scrollPx
                var reorderTo: Int? = null
                var nextPending = -1
                val swap = dragSwapStep(shifted, offsetPx, above, below)
                val size = currentMessages.size
                if (swap != null && shifted.index in 0 until size && swap.newIndex in 0 until size) {
                    reorderTo = swap.newIndex
                    offsetPx += swap.offsetCompensationPx
                    nextPending = shifted.index
                }
                dragOffsetY = clampDragOffsetInsideViewport(
                    offsetPx, shifted.offsetPx, shifted.sizePx, viewportStart, viewportEnd
                )
                pendingSwapFrom = nextPending
                edgeSpeedPx = fingerY?.let { edgeAutoScrollSpeedPx(it, viewportStart, viewportEnd, edgeZonePx) }
                    ?: if (scrollPx != 0) requestedScrollPx else 0f
                reorderTo?.let { to ->
                    onIntent(FloatingIntent.MoveMessage(id, to))
                    // 离散触觉：仅跨过相邻行交换阈值时给单次最轻离散反馈，绝不逐帧震动
                    LoveBrainHaptics.threshold(haptics)
                }
                scrollPx
            }
        }
    }
    val dragFrame by rememberUpdatedState(runDragFrame)

    // 边缘自动滚动的唯一一颗任务：速度归零/抬指/条目丢失即退出。
    LaunchedEffect(dragSession, edgeSpeedPx) {
        if (edgeSpeedPx == 0f) return@LaunchedEffect
        while (draggedId != null && edgeSpeedPx != 0f) {
            val planned = runDragFrame(null, edgeSpeedPx)
            val scrolled = if (planned != 0) list.scrollBy(planned.toFloat()) else 0f
            if (scrolled != planned.toFloat()) dragOffsetY += scrolled - planned
            delay(MessageDrag.FRAME_MS)
        }
    }

    // 新增消息气泡一次性轻柔入场：排除首帧与切人物时已存在的消息集合，滚动时不重播
    var enteringEnabled by remember(state.activePerson?.id) { mutableStateOf(false) }
    val seenMessageIds = remember(state.activePerson?.id) { mutableStateMapOf<String, Boolean>() }
    val animatedMessageIds = remember(state.activePerson?.id) { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(state.activePerson?.id) {
        messages.forEach { seenMessageIds[it.id] = true }
        enteringEnabled = true
    }

    // 宿主契约：真实悬浮窗下本屏被挂载在精确固定高度的容器内（hasBoundedHeight == true）；
    // 部分独立单测里处于无界高度（hasBoundedHeight == false）。
    //
    // 严格三段式，每层 Column 只含「非 weight 固定段 + weight 可让位段」：
    // Column 先按序测非 weight 子项（max = 剩余全高），再把剩余分给 weight 子项（可缩到 0）。
    //   头部（输入行 / 补充编辑器 + 撤销条）  非 weight → 第一遍先测，恒完整；
    //   消息列表                            weight(1f) → 拿剩余，内部滚动，可缩到 0；
    //   底段（补充小字 + 供应商提示 + 三键）   非 weight → 第一遍先测，恒完整；内部再做一次同样分层：
    //       可让位块（补充小字 / 供应商提示，heightIn 封顶 + 内部滚动）让路，三键操作行永远完整贴底。
    // 无界高度下 weight 退化为贴合内容，所有区块按固有高度排列，不炸单测。
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .testTag(MESSAGE_SCREEN_ROOT_TAG)
    ) {
        val boundedHeight = constraints.hasBoundedHeight
        // 可让位块高度上限：有界时封顶在可用高度的 35%，消息列表恒保有主要可见高度。
        val yieldingMaxHeightDp = messagesFooterMaxHeight(maxHeight.value, boundedHeight)
        val previewImageMaxWidth = MessageBubbleScreenshotMaxSize
        val previewImageMaxHeight = MessageBubbleScreenshotMaxSize

        Column(
            Modifier
                .fillMaxWidth()
                .then(if (boundedHeight) Modifier.fillMaxHeight() else Modifier)
                .padding(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // ── 头部：固定段（非 weight，第一遍先测） ──
            AnimatedContent(
                targetState = state.editingAdvisorNote,
                modifier = Modifier.fillMaxWidth(),
                transitionSpec = {
                    val enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing))
                    val exit = fadeOut(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing))
                    val sizeTransform = SizeTransform { _, _ ->
                        tween(
                            durationMillis = LoveBrainMotion.SELECTION_MS,
                            easing = LoveBrainMotion.StandardEasing
                        )
                    }
                    (enter togetherWith exit).using(sizeTransform)
                },
                label = "message_header_mode"
            ) { editingNote ->
                if (editingNote) {
                    AdvisorNoteComposer(state, inputEvents, onIntent)
                } else {
                    MessageInputRow(state, inputEvents, onIntent, onUploadImage)
                }
            }

            // 撤销条放在列表外：长按重排按 visibleItemsInfo 的下标直接对消息下标，列表里不能多出一个头部 item
            AnimatedVisibility(
                visible = state.pendingMessageRemoval != null,
                enter = LoveBrainMotion.drawerIn,
                exit = LoveBrainMotion.drawerOut
            ) {
                RemovalUndoRow(onIntent)
            }

            // ── 中段：消息列表（weight，拿剩余高度，内部滚动） ──
            // 有界高度下撑满底段让出的剩余空间；有多少条消息就滚多少，超出视口内部滚动；
            // 空态仅占一行紧凑提示。
            BoxWithConstraints(
                Modifier
                    .then(if (boundedHeight) Modifier.weight(1f) else Modifier)
                    .fillMaxWidth()
                    .testTag(MESSAGE_LIST_CONTAINER_TAG)
            ) {
                // 气泡最大宽为行宽的 80%；头像保留后仍按完整行宽计算，长句不顶满整行。
                val bubbleMaxWidth = maxWidth * 0.8f
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .testTag(FloatingTags.MESSAGE_LIST)
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { offset ->
                                    val hit = list.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                                        offset.y >= item.offset && offset.y < item.offset + item.size
                                    }
                                    val hitId = hit?.key as? String
                                    if (canReorder && hitId != null && hitId.let { id -> currentMessages.any { it.id == id } }) {
                                        draggedId = hitId
                                        dragOffsetY = 0f
                                        edgeSpeedPx = 0f
                                        pendingSwapFrom = -1
                                        dragSession++
                                        LoveBrainHaptics.confirm(hapticView)
                                    }
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    if (draggedId == null) return@detectDragGesturesAfterLongPress
                                    // 先按手指走：位移原样累加，不等交换
                                    dragOffsetY += amount.y
                                    dragFrame(change.position.y, 0f)
                                },
                                onDragEnd = { endDrag() },
                                onDragCancel = { endDrag() }
                            )
                        },
                    state = list,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (messages.isEmpty()) {
                        item {
                            Text(
                                if (state.screenshotCaptureEnabled) {
                                    "暂无消息，在上方输入、上传图片或点击截屏添加"
                                } else {
                                    "暂无消息，在上方输入或点击「上传」添加聊天截图"
                                },
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                style = PanelLabel,
                                color = LoveBrainTheme.colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    items(messages, key = { it.id }) { message ->
                        val isDragged = draggedId == message.id
                        val shouldPlayEnter = if (enteringEnabled && seenMessageIds[message.id] != true) {
                            seenMessageIds[message.id] = true
                            val firstTime = animatedMessageIds[message.id] != true
                            if (firstTime) animatedMessageIds[message.id] = true
                            firstTime
                        } else {
                            false
                        }
                        MessageBubble(
                            message = message,
                            selfProfile = state.selfProfile,
                            person = state.activePerson,
                            bubbleMaxWidth = bubbleMaxWidth,
                            imageMaxWidth = previewImageMaxWidth,
                            imageMaxHeight = previewImageMaxHeight,
                            enabled = !actionsLocked && draggedId == null,
                            isDragged = isDragged,
                            draggedOffsetY = { dragOffsetY },
                            playEnter = shouldPlayEnter,
                            inputEvents = inputEvents,
                            onIntent = onIntent,
                            onReleaseInput = onReleaseInput,
                            onPreviewMedia = { key ->
                                onReleaseInput()
                                onPreviewMediaChange?.invoke(key)
                            },
                            modifier = if (isDragged) Modifier.zIndex(1f) else Modifier.animateItemPlacement()
                        )
                    }
                }
            }

            // ── 底段：固定段（非 weight，第一遍先测，恒完整） ──
            // 补充小字 / 供应商提示都是动态高度块，收进底段里封顶可滚的可让位块让路，
            // 三键操作行《补充》《生成回复》《上传/截屏》永远完整贴底、绝不被底边裁切。
            Column(
                Modifier
                    .fillMaxWidth()
                    .testTag(MESSAGE_FOOTER_TAG),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val showNote = note.isNotBlank() && !state.editingAdvisorNote
                val showProviderMissing = !state.providerReady && !state.generating && !state.editingAdvisorNote
                if (messagesFooterHasYieldingBlock(noteVisible = showNote, providerMissingVisible = showProviderMissing)) {
                    // 底段整体是非 weight 固定段，这里的可让位块只是它的普通子项：
                    // 不带 weight，靠 heightIn 封顶 + 内部滚动让路，三键操作行恒完整。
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
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // 补充小字：仅在非空且非编辑态时紧贴在底部操作栏正上方，未填时零占位
                        AnimatedVisibility(
                            visible = showNote,
                            enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)),
                            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing))
                        ) {
                            AdvisorNote(note, !actionsLocked, onIntent)
                        }
                        MessageProviderMissing(
                            visible = showProviderMissing,
                            locked = actionsLocked,
                            onOpenAppPage = onOpenAppPage
                        )
                    }
                }
                MessageActionBar(
                    state = state,
                    hasMessages = messages.isNotEmpty(),
                    hasNote = note.isNotBlank(),
                    hasParsingMedia = hasParsingMedia,
                    onIntent = onIntent,
                    onCaptureScreenshot = onCaptureScreenshot,
                    onUploadImage = onUploadImage,
                    resizeHandle = resizeHandle
                )
            }
        }
    }
}

/** 底段可让位块的高度上限占可用高度的比例：供应商提示约 30dp、补充小字约 20dp，35% 足以完整展示常态内容。 */
internal const val MESSAGES_FOOTER_MAX_FRACTION = 0.35f

/** 底段可让位块高度上限（dp）：有界且可用高度为正时按比例封顶，否则返回 0 表示不设上限。 */
internal fun messagesFooterMaxHeight(availableHeightDp: Float, boundedHeight: Boolean): Float =
    if (boundedHeight && availableHeightDp > 0f) availableHeightDp * MESSAGES_FOOTER_MAX_FRACTION else 0f

/** 消息屏底部区是否需要可让位块（补充小字或供应商提示任一在场）。 */
internal fun messagesFooterHasYieldingBlock(
    noteVisible: Boolean,
    providerMissingVisible: Boolean
): Boolean = noteVisible || providerMissingVisible

/**
 * 底部严格 `1 : 2 : 1` 三键紧凑贴底操作栏《补充》《生成回复/解析中…》《上传/截屏》。
 *
 * 左侧次级按钮为「补充 / 退出补充 / 改补充」，中间主按钮互斥复用「生成回复 / 解析中… / 停止生成 / 确认补充」，
 * 右侧按钮在默认未开启截屏采集时直达「上传」，已开启截屏采集时为「截屏」（顶部输入行旁提供轻量相册上传按钮）；
 * 选图进行中（`state.pickingImage`）或截屏中（`state.capturingScreenshot`）三键全部禁用防连点，不抢宿主焦点。
 * 供应商未就绪提示已上提到消息屏底段的可让位块，这里只保留恒完整的三键行。
 * 最右侧同行收纳 [resizeHandle]，与「建议」「回复」两屏一致：手柄恒贴右下角可见可拖、不与按钮重叠。
 */
@Composable
private fun MessageActionBar(
    state: FloatingUiState,
    hasMessages: Boolean,
    hasNote: Boolean,
    hasParsingMedia: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    onCaptureScreenshot: () -> Unit,
    onUploadImage: () -> Unit,
    resizeHandle: (@Composable () -> Unit)? = null
) {
    val hapticView = LocalView.current
    val spec = resolveMessageActionBarSpec(
        hasMessages = hasMessages,
        hasNote = hasNote,
        editingAdvisorNote = state.editingAdvisorNote,
        generating = state.generating,
        capturingScreenshot = state.capturingScreenshot,
        pickingImage = state.pickingImage,
        hasParsingMedia = hasParsingMedia,
        screenshotCaptureEnabled = state.screenshotCaptureEnabled,
        providerReady = state.providerReady
    )
    val primaryTag = when (spec.primaryRole) {
        MessageCenterActionRole.STOP -> MESSAGE_STOP_TAG
        MessageCenterActionRole.CONFIRM_NOTE -> MESSAGE_CONFIRM_NOTE_TAG
        MessageCenterActionRole.GENERATE -> MESSAGE_GENERATE_TAG
    }
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(MESSAGE_ACTIONS_TAG),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PanelAction(
            spec.supplementLabel,
            onClick = {
                LoveBrainHaptics.threshold(hapticView)
                onIntent(FloatingIntent.SetEditingAdvisorNote(!state.editingAdvisorNote))
            },
            modifier = Modifier
                .weight(spec.supplementWeight)
                .testTag(MESSAGE_SUPPLEMENT_TAG),
            primary = false,
            fillWidth = true,
            enabled = spec.supplementEnabled,
            selected = state.editingAdvisorNote,
            height = 34.dp,
            horizontalPadding = 6.dp
        ) { textColor ->
            AnimatedContent(
                targetState = spec.supplementLabel,
                transitionSpec = {
                    fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)) togetherWith
                        fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing))
                },
                label = "supplement_action_label"
            ) { shownLabel ->
                Text(
                    shownLabel,
                    style = PanelLabel,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        PanelAction(
            spec.primaryLabel,
            onClick = {
                LoveBrainHaptics.threshold(hapticView)
                val intent = when (spec.primaryRole) {
                    MessageCenterActionRole.STOP -> FloatingIntent.StopGeneration
                    MessageCenterActionRole.CONFIRM_NOTE -> FloatingIntent.ConfirmAdvisorNote
                    MessageCenterActionRole.GENERATE -> FloatingIntent.GenerateReply
                }
                onIntent(intent)
            },
            modifier = Modifier
                .weight(spec.primaryWeight)
                .testTag(primaryTag),
            primary = spec.primaryEmphasized,
            fillWidth = true,
            enabled = spec.primaryEnabled,
            height = 34.dp
        ) { textColor ->
            AnimatedContent(
                targetState = spec.primaryLabel,
                transitionSpec = {
                    fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)) togetherWith
                        fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing))
                },
                label = "primary_action_label"
            ) { shownLabel ->
                Text(
                    shownLabel,
                    style = PanelLabel,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        val rightTag = when (spec.rightRole) {
            MessageRightActionRole.SCREENSHOT -> MESSAGE_SCREENSHOT_TAG
            MessageRightActionRole.UPLOAD -> MESSAGE_UPLOAD_TAG
        }
        val rightIcon = when (spec.rightRole) {
            MessageRightActionRole.SCREENSHOT -> LbIcons.Screenshot
            MessageRightActionRole.UPLOAD -> LbIcons.Image
        }
        PanelAction(
            spec.rightLabel,
            onClick = {
                if (spec.rightEnabled) {
                    LoveBrainHaptics.threshold(hapticView)
                    when (spec.rightRole) {
                        MessageRightActionRole.SCREENSHOT -> onCaptureScreenshot()
                        MessageRightActionRole.UPLOAD -> onUploadImage()
                    }
                }
            },
            modifier = Modifier
                .weight(spec.rightWeight)
                .testTag(rightTag),
            primary = false,
            outlined = true,
            fillWidth = true,
            enabled = spec.rightEnabled,
            height = 34.dp,
            horizontalPadding = 6.dp
        ) { textColor ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = rightIcon,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = textColor
                )
                Text(
                    spec.rightLabel,
                    style = PanelLabel,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        resizeHandle?.invoke()
    }
}

/**
 * 供应商未就绪的紧凑单行提示（属于消息屏底段的可让位块）：保留三键布局与截屏采集能力，
 * 仅提示去主应用配置；截屏进行中禁用跳转按钮防连点。
 */
@Composable
private fun MessageProviderMissing(
    visible: Boolean,
    locked: Boolean,
    onOpenAppPage: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)),
        exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing))
    ) {
        val palette = LoveBrainTheme.colors
        val surfaceAlpha = LocalPanelSurfaceAlpha.current
        val shape = RoundedCornerShape(MotionTokens.RadiusSm)
        Row(
            Modifier
                .fillMaxWidth()
                .background(panelSurfaceColor(palette.soft, surfaceAlpha), shape)
                .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), shape)
                .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "尚未配置模型供应商",
                Modifier.weight(1f),
                style = PanelMicro,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            PanelAction(
                "去配置",
                onClick = onOpenAppPage,
                modifier = Modifier.testTag(FloatingTags.PROVIDERS),
                primary = true,
                enabled = !locked,
                height = 24.dp,
                horizontalPadding = 8.dp
            )
        }
    }
}

/**
 * 消息列表新增一条后要不要跟到最新（纯函数）。
 *
 * 只有用户本来就停在底部时才跟；正在往上翻看历史时来了新消息，阅读位置必须留在原地——
 * 以前是无条件动画滚到底，后台捕获一条就把人从正在看的那句拽走。
 *
 * @param lastVisibleOffset / [lastVisibleSize] 最后一个可见消息项的读数；一项都没有时为 null
 * @param lastVisibleIsFinal 那一项是否就是列表的最后一条。LazyColumn 在任何滚动位置都会把视口填满，
 * 最后一个*可见*项的底边永远贴着视口底，单看底边分不出「停在最新」和「停在中间」。
 * @param slackPx 容差（px）：吸收条目间距与像素取整，由调用方按 dp 换算后传入
 */
internal fun shouldFollowNewMessage(
    lastVisibleOffset: Int?,
    lastVisibleSize: Int?,
    lastVisibleIsFinal: Boolean,
    viewportEnd: Int,
    slackPx: Float
): Boolean {
    val offset = lastVisibleOffset ?: return true
    val size = lastVisibleSize ?: return true
    if (!lastVisibleIsFinal) return false
    // 末条的底边贴近视口底 = 本来就在看最新
    return offset + size >= viewportEnd - slackPx
}

/** 横滑删掉一条消息后的「撤销」条：几秒内可原样放回，过了窗口自动消失。 */
@Composable
private fun RemovalUndoRow(onIntent: (FloatingIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    Row(
        Modifier.fillMaxWidth()
            .background(panelSurfaceColor(palette.soft, surfaceAlpha), RoundedCornerShape(MotionTokens.RadiusSm))
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), RoundedCornerShape(MotionTokens.RadiusSm))
            .padding(start = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "已删除一条消息",
            Modifier.weight(1f),
            style = PanelLabel, color = palette.textPrimary.copy(alpha = 0.86f),
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        PanelAction(
            "撤销",
            onClick = { onIntent(FloatingIntent.UndoRemoveMessage) },
            modifier = Modifier.testTag(FloatingTags.UNDO_REMOVE),
            height = 28.dp, horizontalPadding = 9.dp, primary = true
        )
    }
}

/**
 * 顶部消息输入行：直接复用 [PanelComposer]（左侧自适应多行输入框 + 右侧外部 34dp 主色 `+` 按钮）；
 * 已开启截屏采集时在「+」按钮旁额外展示极轻量相册小图标按钮，点击直达相册上传图片。
 */
@Composable
private fun MessageInputRow(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onUploadImage: () -> Unit
) {
    val inputEnabled = !state.generating && !state.capturingScreenshot && !state.pickingImage
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        PanelComposer(
            inputId = "panel_input",
            value = state.inputDraft,
            placeholder = "粘贴或输入聊天消息…",
            inputEvents = inputEvents,
            onChange = { onIntent(FloatingIntent.UpdateInputDraft(it)) },
            actionLabel = "添加消息",
            onAction = { onIntent(FloatingIntent.AddManualMessage()) },
            modifier = Modifier.weight(1f),
            enabled = inputEnabled,
            actionEnabled = inputEnabled,
            actionIcon = LbIcons.FloatingPlus,
            actionPrimary = true,
            actionEmphasized = inputEnabled && state.inputDraft.isNotBlank(),
            onImeDone = null,
            maxLines = 3
        )
        if (state.screenshotCaptureEnabled) {
            PanelIconButton(
                icon = LbIcons.Image,
                label = "上传图片",
                onClick = {
                    if (inputEnabled) {
                        onUploadImage()
                    }
                },
                modifier = Modifier.testTag(MESSAGE_TOP_UPLOAD_TAG),
                size = PANEL_FIELD_HEIGHT,
                radius = 10.dp,
                glyph = 17.dp,
                enabled = inputEnabled,
                filled = false,
                tint = LoveBrainTheme.colors.accentDeep
            )
        }
    }
}

/**
 * 助手补充输入行（复用顶部输入框位置）：铺满整行宽，回车换行、点底栏「确认补充」提交；
 * 有文字时在框内右侧浅灰 `×` 平滑显隐用于清空草稿，不撑高输入框。
 */
@Composable
private fun AdvisorNoteComposer(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val clearInteraction = remember { MutableInteractionSource() }
    val clearScale by panelPressScale(clearInteraction)
    val noteEnabled = !state.generating && !state.capturingScreenshot && !state.pickingImage
    PanelField(
        inputId = "advisor_note",
        value = state.advisorNoteDraft,
        placeholder = "输入给助手的补充说明…",
        inputEvents = inputEvents,
        onChange = { onIntent(FloatingIntent.UpdateAdvisorNoteDraft(it)) },
        modifier = Modifier.fillMaxWidth(),
        enabled = noteEnabled,
        maxLines = 3,
        onImeDone = null,
        trailingAction = {
            AnimatedVisibility(
                visible = state.advisorNoteDraft.isNotEmpty(),
                enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)) +
                    scaleIn(
                        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
                        initialScale = 0.8f
                    ),
                exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) +
                    scaleOut(
                        animationSpec = tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing),
                        targetScale = 0.8f
                    )
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = noteEnabled,
                            interactionSource = clearInteraction,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = "清空补充",
                            onClick = { onIntent(FloatingIntent.UpdateAdvisorNoteDraft("")) }
                        )
                        .testTag(MESSAGE_CLEAR_NOTE_TAG)
                        .semantics { contentDescription = "清空补充" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LbIcons.Close,
                        contentDescription = null,
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer {
                                scaleX = clearScale
                                scaleY = clearScale
                            },
                        tint = palette.textSecondary
                    )
                }
            }
        }
    )
}

/**
 * 单条消息气泡：支持纯文本、带 `mediaKey` 的图片与图文混合展示；
 * 保留点击头像切换归属、水平轻滑（切归属 / 删除）与长按竖向拖拽重排。
 * 长按重排进行中（`isDragged` 或 `!enabled`）或内联编辑看图摘要时禁用水平轻滑，手势互不干扰。
 */
@Composable
private fun MessageBubble(
    message: CapturedMessage,
    selfProfile: UserProfile?,
    person: PersonSummary?,
    bubbleMaxWidth: Dp,
    imageMaxWidth: Dp,
    imageMaxHeight: Dp,
    enabled: Boolean,
    isDragged: Boolean,
    draggedOffsetY: () -> Float,
    playEnter: Boolean,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onReleaseInput: () -> Unit,
    onPreviewMedia: (mediaKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    // 气泡底是面板里最大的一块卡底：必须跟着面板统一透明度一起淡，否则 90% 透明时消息区一排实心块
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val mine = message.role == MessageRole.SELF
    // 气泡圆角：朝向发言者的一侧是 5dp 短角，其余三角 11dp（other 左上短、mine 右上短）。
    val shape = if (mine) RoundedCornerShape(11.dp, 5.dp, 11.dp, 11.dp)
    else RoundedCornerShape(5.dp, 11.dp, 11.dp, 11.dp)
    val bubbleColor = panelSurfaceColor(if (mine) FloatingSemantics.Outgoing else palette.card, surfaceAlpha)
    val bubbleBorder = panelBorderColor(if (mine) FloatingSemantics.OutgoingLine else palette.line, surfaceAlpha)
    val bubbleInk = if (mine) FloatingSemantics.OutgoingInk else palette.textPrimary
    val lift by animateFloatAsState(if (isDragged) 1.03f else 1f, label = "dragLift")

    val density = LocalDensity.current
    val slidePx = with(density) { 6.dp.toPx() }
    val appearProgress = remember(message.id) { Animatable(if (playEnter) 0f else 1f) }
    LaunchedEffect(message.id) {
        if (playEnter) {
            appearProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = LoveBrainMotion.TRANSITION_MS,
                    easing = LoveBrainMotion.StandardEasing
                )
            )
        }
    }

    var editingSummary by remember(message.id) { mutableStateOf(false) }
    val swipeEnabled = enabled && !isDragged && !editingSummary
    val swipeThresholdPx = with(density) { MessageSwipe.THRESHOLD_DP.dp.toPx() }
    val swipeMaxOffsetPx = with(density) { MessageSwipe.MAX_DRAG_DP.dp.toPx() }
    val latestSwipeEnabled by rememberUpdatedState(swipeEnabled)
    val latestMessageId by rememberUpdatedState(message.id)
    val latestRole by rememberUpdatedState(message.role)
    val latestOnIntent by rememberUpdatedState(onIntent)

    var rawSwipeOffsetPx by remember(message.id) { mutableFloatStateOf(0f) }
    val isSwipeDragging = !isDragged && rawSwipeOffsetPx != 0f
    val animatedSwipeOffsetPx by animateFloatAsState(
        targetValue = if (isDragged) 0f else dampMessageSwipeOffset(rawSwipeOffsetPx, swipeMaxOffsetPx),
        animationSpec = if (isSwipeDragging) tween(durationMillis = 0) else tween(durationMillis = 160),
        label = "messageSwipeOffset"
    )
    val draggableState = rememberDraggableState { delta ->
        if (latestSwipeEnabled) rawSwipeOffsetPx += delta
    }

    val rowModifier = Modifier
        .fillMaxWidth()
        .offset { IntOffset(animatedSwipeOffsetPx.roundToInt(), 0) }
        .graphicsLayer {
            translationY = if (isDragged) draggedOffsetY() else 0f
            scaleX = lift
            scaleY = lift
        }
        .graphicsLayer {
            val p = appearProgress.value
            alpha = p
            translationY = (1f - p) * slidePx
        }

    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 26.dp)
            .testTag(FloatingTags.MESSAGE + message.id)
            .draggable(
                state = draggableState,
                orientation = Orientation.Horizontal,
                enabled = swipeEnabled,
                onDragStarted = { rawSwipeOffsetPx = 0f },
                onDragStopped = {
                    val settledOffset = dampMessageSwipeOffset(rawSwipeOffsetPx, swipeMaxOffsetPx)
                    rawSwipeOffsetPx = 0f
                    if (!latestSwipeEnabled) return@draggable
                    when (resolveMessageSwipeAction(latestRole, settledOffset, swipeThresholdPx)) {
                        MessageSwipeAction.TOGGLE_ROLE -> {
                            latestOnIntent(
                                FloatingIntent.ToggleMessageRole(
                                    latestMessageId,
                                    if (latestRole == MessageRole.SELF) MessageRole.OTHER else MessageRole.SELF
                                )
                            )
                        }
                        MessageSwipeAction.DELETE -> {
                            latestOnIntent(FloatingIntent.RemoveMessage(latestMessageId))
                        }
                        MessageSwipeAction.NONE -> Unit
                    }
                }
            )
    ) {
        if (animatedSwipeOffsetPx != 0f) {
            SwipeRevealUnderlay(
                action = resolveMessageSwipeAction(message.role, animatedSwipeOffsetPx, swipeThresholdPx),
                offsetPx = animatedSwipeOffsetPx
            )
        }

        MessageBubbleRowContent(
            mine = mine,
            message = message,
            selfProfile = selfProfile,
            person = person,
            bubbleMaxWidth = bubbleMaxWidth,
            imageMaxWidth = imageMaxWidth,
            imageMaxHeight = imageMaxHeight,
            enabled = enabled,
            editingSummary = editingSummary,
            onEditingSummaryChange = { editingSummary = it },
            inputEvents = inputEvents,
            shape = shape,
            bubbleColor = bubbleColor,
            bubbleBorder = bubbleBorder,
            bubbleInk = bubbleInk,
            onIntent = onIntent,
            onReleaseInput = onReleaseInput,
            onPreviewMedia = onPreviewMedia,
            rowModifier = rowModifier
        )
    }
}

@Composable
private fun MessageBubbleRowContent(
    mine: Boolean,
    message: CapturedMessage,
    selfProfile: UserProfile?,
    person: PersonSummary?,
    bubbleMaxWidth: Dp,
    imageMaxWidth: Dp,
    imageMaxHeight: Dp,
    enabled: Boolean,
    editingSummary: Boolean,
    onEditingSummaryChange: (Boolean) -> Unit,
    inputEvents: PanelInputEvents,
    shape: RoundedCornerShape,
    bubbleColor: Color,
    bubbleBorder: Color,
    bubbleInk: Color,
    onIntent: (FloatingIntent) -> Unit,
    onReleaseInput: () -> Unit,
    onPreviewMedia: (mediaKey: String) -> Unit,
    rowModifier: Modifier
) {
    val hapticView = LocalView.current
    val content = resolveMessageBubbleContent(message)
    val mediaKey = content.mediaKey
    val parseSpec = resolveMessageMediaParseUi(content = content, actionsEnabled = enabled)
    val showSummaryEditor = editingSummary &&
        enabled &&
        parseSpec.mode != MessageMediaParseUiMode.PARSING &&
        (parseSpec.mode == MessageMediaParseUiMode.READY || parseSpec.mode == MessageMediaParseUiMode.FAILED)

    var summaryDraft by remember(message.id) { mutableStateOf(content.summary.orEmpty()) }
    var lastSyncedSummary by remember(message.id) { mutableStateOf(content.summary.orEmpty()) }
    if (!showSummaryEditor && content.summary.orEmpty() != lastSyncedSummary) {
        lastSyncedSummary = content.summary.orEmpty()
        summaryDraft = content.summary.orEmpty()
    }

    // 对方的行是 [头像][气泡]，我方的行是 [气泡][我的头像]；无裸露删除图标，靠左右滑或点头像操作。
    Row(
        rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, if (mine) Alignment.End else Alignment.Start)
    ) {
        if (!mine) {
            MessageAvatar(
                avatarIndex = person?.avatarIndex,
                photoPath = person?.photoPath,
                mine = false,
                enabled = enabled,
                onClick = { onIntent(FloatingIntent.ToggleMessageRole(message.id, MessageRole.SELF)) },
                modifier = Modifier.testTag(MESSAGE_AVATAR_TAG_PREFIX + message.id)
            )
        }
        Column(
            modifier = Modifier
                .widthIn(max = bubbleMaxWidth)
                .testTag(MESSAGE_BUBBLE_TAG_PREFIX + message.id)
                .background(bubbleColor, shape)
                .border(1.dp, bubbleBorder, shape)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (mediaKey != null) {
                val thumbnailDescription = content.summary ?: content.text.ifEmpty { "聊天截图" }
                PrivateChatThumbnail(
                    mediaKey = mediaKey,
                    contentDescription = thumbnailDescription,
                    modifier = Modifier
                        .widthIn(max = imageMaxWidth)
                        .heightIn(max = imageMaxHeight)
                        .testTag(MESSAGE_MEDIA_TAG_PREFIX + mediaKey),
                    contentScale = ContentScale.Fit,
                    onClick = if (enabled) {
                        {
                            LoveBrainHaptics.threshold(hapticView)
                            onPreviewMedia(mediaKey)
                        }
                    } else {
                        null
                    }
                )
            }
            if (content.text.isNotEmpty()) {
                Text(
                    text = content.text,
                    style = PanelLabel.copy(fontSize = 13.sp, lineHeight = 20.sp),
                    color = bubbleInk
                )
            }
            if (mediaKey != null) {
                when (parseSpec.mode) {
                    MessageMediaParseUiMode.PARSING -> {
                        MessageMediaParsingBlock(
                            messageId = message.id,
                            ink = bubbleInk,
                            // 取消不受气泡 enabled 约束：慢图解析期间「生成回复」被禁用，
                            // 生成在途时同样要能随时取消这张图，否则整轮会被单张慢图锁住。
                            onCancel = { onIntent(FloatingIntent.CancelVisionParse(message.id)) },
                            modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_TAG_PREFIX + message.id)
                        )
                    }
                    MessageMediaParseUiMode.READY -> {
                        val summaryText = parseSpec.summary.orEmpty()
                        if (showSummaryEditor) {
                            MessageMediaSummaryEditor(
                                messageId = message.id,
                                draft = summaryDraft,
                                placeholder = "输入或修改图片中的对话内容…",
                                primaryLabel = if (summaryDraft.trim().isNotEmpty() && summaryDraft.trim() != content.summary) {
                                    "完成"
                                } else {
                                    "收起"
                                },
                                primaryEnabled = true,
                                showCancel = false,
                                inputEvents = inputEvents,
                                onDraftChange = { summaryDraft = it },
                                onCommit = {
                                    val trimmed = summaryDraft.trim()
                                    if (trimmed.isNotEmpty() && trimmed != content.summary) {
                                        onIntent(FloatingIntent.UpdateMessageMediaSummary(message.id, trimmed))
                                        lastSyncedSummary = trimmed
                                    }
                                    onEditingSummaryChange(false)
                                    onReleaseInput()
                                },
                                onCancel = {
                                    summaryDraft = content.summary.orEmpty()
                                    onEditingSummaryChange(false)
                                    onReleaseInput()
                                },
                                modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_TAG_PREFIX + message.id)
                            )
                        } else if (summaryText.isNotEmpty()) {
                            MessageMediaSummaryBlock(
                                summary = summaryText,
                                ink = bubbleInk,
                                actionsEnabled = enabled,
                                onExpandEdit = {
                                    summaryDraft = summaryText
                                    lastSyncedSummary = summaryText
                                    onEditingSummaryChange(true)
                                },
                                modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_TAG_PREFIX + message.id)
                            )
                        }
                    }
                    MessageMediaParseUiMode.FAILED -> {
                        if (showSummaryEditor) {
                            MessageMediaSummaryEditor(
                                messageId = message.id,
                                draft = summaryDraft,
                                placeholder = "手动补充图片里的关键对话…",
                                primaryLabel = "保存",
                                primaryEnabled = summaryDraft.isNotBlank(),
                                showCancel = true,
                                inputEvents = inputEvents,
                                onDraftChange = { summaryDraft = it },
                                onCommit = {
                                    val trimmed = summaryDraft.trim()
                                    if (trimmed.isNotEmpty()) {
                                        onIntent(FloatingIntent.UpdateMessageMediaSummary(message.id, trimmed))
                                        lastSyncedSummary = trimmed
                                        onEditingSummaryChange(false)
                                        onReleaseInput()
                                    }
                                },
                                onCancel = {
                                    summaryDraft = content.summary.orEmpty()
                                    onEditingSummaryChange(false)
                                    onReleaseInput()
                                },
                                modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_TAG_PREFIX + message.id)
                            )
                        } else {
                            MessageMediaParseFailedBlock(
                                messageId = message.id,
                                errorText = parseSpec.errorText.orEmpty(),
                                actionsEnabled = enabled,
                                canRetry = parseSpec.canRetry,
                                canDelete = parseSpec.canDelete,
                                onRetry = { onIntent(FloatingIntent.RetryVisionParse(message.id)) },
                                onSupplement = {
                                    summaryDraft = content.summary.orEmpty()
                                    lastSyncedSummary = content.summary.orEmpty()
                                    onEditingSummaryChange(true)
                                },
                                onDelete = { onIntent(FloatingIntent.RemoveMessage(message.id)) },
                                modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_TAG_PREFIX + message.id)
                            )
                        }
                    }
                    MessageMediaParseUiMode.NONE -> {
                        if (content.summary != null) {
                            MessageMediaSummaryBlock(
                                summary = content.summary,
                                ink = bubbleInk,
                                actionsEnabled = enabled,
                                onExpandEdit = {
                                    summaryDraft = content.summary
                                    lastSyncedSummary = content.summary
                                    onEditingSummaryChange(true)
                                },
                                modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_TAG_PREFIX + message.id)
                            )
                        }
                    }
                }
            }
        }
        if (mine) {
            MessageAvatar(
                avatarIndex = selfProfile?.avatarIndex,
                photoPath = selfProfile?.photoPath,
                mine = true,
                enabled = enabled,
                onClick = { onIntent(FloatingIntent.ToggleMessageRole(message.id, MessageRole.OTHER)) },
                modifier = Modifier.testTag(MESSAGE_AVATAR_TAG_PREFIX + message.id)
            )
        }
    }
}

/** 缩略图下方看图解析进行中的轻量 loading 提示，右侧附「取消」以便随时中断慢图解析。 */
@Composable
private fun MessageMediaParsingBlock(
    messageId: String,
    ink: Color,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PanelThinkingDots(
            color = palette.accent,
            dotSize = 4.dp,
            spacing = 3.dp
        )
        Text(
            text = "正在看图解析…",
            modifier = Modifier.weight(1f),
            style = PanelMicro,
            color = ink.copy(alpha = 0.78f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        // 触控区撑到面板统一的下限（宽 40 / 高 34），视觉仍是一行居中小字：气泡内不放大块按钮，但要点得中。
        Box(
            modifier = Modifier
                .sizeIn(minWidth = PanelTouch.MIN, minHeight = 34.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClickLabel = "取消看图解析", onClick = onCancel)
                .testTag(MESSAGE_MEDIA_CANCEL_TAG_PREFIX + messageId),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "取消",
                style = PanelMicro.copy(fontWeight = FontWeight.Medium),
                color = palette.accentDeep,
                maxLines = 1
            )
        }
    }
}

/** 看图解析失败提示与三联紧凑操作：重试 / 补字（原地展开内联编辑）/ 删除。 */
@Composable
private fun MessageMediaParseFailedBlock(
    messageId: String,
    errorText: String,
    actionsEnabled: Boolean,
    canRetry: Boolean,
    canDelete: Boolean,
    onRetry: () -> Unit,
    onSupplement: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = LbIcons.Info,
                contentDescription = null,
                modifier = Modifier.padding(top = 1.dp).size(12.dp),
                tint = palette.error
            )
            Text(
                text = errorText,
                style = PanelMicro.copy(lineHeight = 14.sp),
                color = palette.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PanelAction(
                label = "重试",
                onClick = onRetry,
                modifier = Modifier
                    .weight(1f)
                    .testTag(MESSAGE_MEDIA_RETRY_TAG_PREFIX + messageId),
                primary = true,
                enabled = canRetry,
                height = 22.dp,
                shape = RoundedCornerShape(6.dp),
                horizontalPadding = 4.dp,
                fillWidth = true
            )
            PanelAction(
                label = "补字",
                onClick = onSupplement,
                modifier = Modifier
                    .weight(1f)
                    .testTag(MESSAGE_MEDIA_SUPPLEMENT_TAG_PREFIX + messageId),
                primary = false,
                enabled = actionsEnabled,
                height = 22.dp,
                shape = RoundedCornerShape(6.dp),
                horizontalPadding = 4.dp,
                fillWidth = true
            )
            PanelAction(
                label = "删除",
                onClick = onDelete,
                modifier = Modifier
                    .weight(1f)
                    .testTag(MESSAGE_MEDIA_DELETE_TAG_PREFIX + messageId),
                primary = false,
                enabled = canDelete,
                height = 22.dp,
                shape = RoundedCornerShape(6.dp),
                horizontalPadding = 4.dp,
                fillWidth = true
            )
        }
    }
}

/** 缩略图下方内联看图解析编辑框：复用 [PanelField] 与 [PanelInputEvents] 走悬浮窗安全焦点通道。 */
@Composable
private fun MessageMediaSummaryEditor(
    messageId: String,
    draft: String,
    placeholder: String,
    primaryLabel: String,
    primaryEnabled: Boolean,
    showCancel: Boolean,
    inputEvents: PanelInputEvents,
    onDraftChange: (String) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PanelField(
            inputId = MESSAGE_MEDIA_SUMMARY_INPUT_TAG_PREFIX + messageId,
            value = draft,
            placeholder = placeholder,
            inputEvents = inputEvents,
            onChange = onDraftChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(MESSAGE_MEDIA_SUMMARY_INPUT_TAG_PREFIX + messageId),
            enabled = true,
            maxLines = 4,
            onImeDone = null
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showCancel) {
                PanelAction(
                    label = "取消",
                    onClick = onCancel,
                    primary = false,
                    height = 22.dp,
                    shape = RoundedCornerShape(6.dp),
                    horizontalPadding = 7.dp
                )
            }
            PanelAction(
                label = primaryLabel,
                onClick = onCommit,
                modifier = Modifier.testTag(MESSAGE_MEDIA_SUMMARY_DONE_TAG_PREFIX + messageId),
                primary = primaryLabel != "收起",
                enabled = primaryEnabled,
                height = 22.dp,
                shape = RoundedCornerShape(6.dp),
                horizontalPadding = 7.dp
            )
        }
    }
}

private fun buildHighlightedSummaryText(
    text: String,
    speakerColor: Color,
    bodyColor: Color
) = buildAnnotatedString {
    val lines = text.split('\n')
    lines.forEachIndexed { index, line ->
        if (index > 0) append('\n')
        val match = MediaDialogueSpeakerPrefix.find(line)
        if (match != null) {
            val prefixEnd = match.range.last + 1
            withStyle(SpanStyle(color = speakerColor, fontWeight = FontWeight.SemiBold)) {
                append(line.substring(0, prefixEnd))
            }
            append(line.substring(prefixEnd))
        } else {
            append(line)
        }
    }
}

/**
 * 缩略图下方自动看图解析文本块（默认折叠 3 行 + 点击原地展开编辑）：
 * - 默认折叠为最多 3 行（`maxLines = 3` + `TextOverflow.Ellipsis`），对「对方：」「我：」发言人前缀加粗提亮；
 * - 底部附极轻提示「点击展开/编辑」，点击后原地切换为紧凑内联可编辑文本框。
 */
@Composable
private fun MessageMediaSummaryBlock(
    summary: String,
    ink: Color,
    actionsEnabled: Boolean,
    onExpandEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val speakerColor = palette.accentDeep
    val bodyColor = ink.copy(alpha = 0.84f)
    val annotated = remember(summary, speakerColor, bodyColor) {
        buildHighlightedSummaryText(summary, speakerColor, bodyColor)
    }
    val interaction = remember { MutableInteractionSource() }
    val pressScale by panelPressScale(interaction)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                enabled = actionsEnabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "展开并编辑图片解析内容",
                onClick = onExpandEdit
            )
            .padding(vertical = 1.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = annotated,
            style = PanelMicro.copy(lineHeight = 14.sp),
            color = bodyColor,
            maxLines = MESSAGE_MEDIA_SUMMARY_COLLAPSED_MAX_LINES,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "点击展开/编辑",
            style = PanelMicro,
            color = speakerColor.copy(alpha = 0.88f),
            maxLines = 1
        )
    }
}

/** 气泡水平滑动时露出的底层轻提示：切换归属提示文字，或红色删除图标。 */
@Composable
private fun BoxScope.SwipeRevealUnderlay(
    action: MessageSwipeAction,
    offsetPx: Float
) {
    if (action == MessageSwipeAction.NONE) return
    val palette = LoveBrainTheme.colors
    val progress = (abs(offsetPx) / 44f).coerceIn(0f, 1f)
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = progress },
        contentAlignment = if (offsetPx > 0f) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        when (action) {
            MessageSwipeAction.TOGGLE_ROLE -> {
                Text(
                    text = "切换归属",
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .clip(RoundedCornerShape(MotionTokens.RadiusSm))
                        .background(panelSurfaceColor(palette.accentSoft, LocalPanelSurfaceAlpha.current))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    style = PanelMicro,
                    color = palette.accentDeep,
                    maxLines = 1
                )
            }
            MessageSwipeAction.DELETE -> {
                Box(
                    Modifier
                        .padding(horizontal = 6.dp)
                        .clip(RoundedCornerShape(MotionTokens.RadiusSm))
                        .background(panelSurfaceColor(palette.error.copy(alpha = 0.14f), LocalPanelSurfaceAlpha.current))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        LbIcons.Trash,
                        contentDescription = "删除消息",
                        modifier = Modifier.size(14.dp),
                        tint = palette.error
                    )
                }
            }
            MessageSwipeAction.NONE -> Unit
        }
    }
}

@Composable
private fun MessageAvatar(
    avatarIndex: Int?,
    photoPath: String?,
    mine: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val interaction = remember { MutableInteractionSource() }
    val pressScale by panelPressScale(interaction)
    Box(
        modifier.size(23.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(7.dp))
            .background(panelSurfaceColor(palette.soft, surfaceAlpha))
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha), RoundedCornerShape(7.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = if (mine) "我，点击切换消息归属" else "对方，点击切换消息归属" },
        contentAlignment = Alignment.Center
    ) {
        if (avatarIndex != null) {
            PersonPortrait(avatarIndex, photoPath, Modifier.matchParentSize(), maxEdgePx = 216)
        } else {
            Icon(LbIcons.Person, null, Modifier.size(15.dp), tint = palette.accentDeep)
        }
    }
}

/** 助手补充的一行极紧凑小字：未填时零占位，点击重新进入补充编辑态。 */
@Composable
private fun AdvisorNote(note: String, enabled: Boolean, onIntent: (FloatingIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val interaction = remember { MutableInteractionSource() }
    val pressScale by panelPressScale(interaction)
    val shape = RoundedCornerShape(MotionTokens.RadiusSm)
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(panelSurfaceColor(palette.soft, surfaceAlpha * 0.65f))
            .border(1.dp, panelBorderColor(palette.line, surfaceAlpha * 0.8f), shape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = { onIntent(FloatingIntent.SetEditingAdvisorNote(true)) }
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "补充：$note",
            style = PanelMicro,
            color = palette.accentDeep,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
