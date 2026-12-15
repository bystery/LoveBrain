package com.lovebrain.app.ui.floating

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.PersonPortrait
import kotlinx.coroutines.delay

internal const val MESSAGE_LIST_CONTAINER_TAG = "floating_message_list_container"
internal const val MESSAGE_BUBBLE_TAG_PREFIX = "floating_message_bubble_"
internal const val MESSAGE_AVATAR_TAG_PREFIX = "floating_message_avatar_"
internal const val MESSAGE_DELETE_TAG_PREFIX = "floating_message_delete_"
internal const val MESSAGE_SUPPLEMENT_TAG = "floating_supplement"
internal const val MESSAGE_GENERATE_TAG = "floating_generate_reply"
internal const val MESSAGE_STOP_TAG = "floating_stop_generation"
internal const val MESSAGE_CONFIRM_NOTE_TAG = "floating_confirm_note"
internal const val MESSAGE_CLEAR_NOTE_TAG = "floating_clear_note"

/** 输入与动作区按内容测量，消息列表使用窗口剩余高度。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FloatingMessagesScreen(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit
) {
    val round = state.round as? RoundState.Editing
    val messages = round?.messages.orEmpty()
    val note = round?.advisorNote.orEmpty()

    val hapticView = LocalView.current
    val haptic = { LoveBrainHaptics.threshold(hapticView) }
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
    val canReorder by rememberUpdatedState(!state.generating)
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
                    haptic()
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

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.editingAdvisorNote) {
            AdvisorNoteComposer(state, inputEvents, onIntent)
        } else {
            MessageInputRow(state, inputEvents, onIntent)
        }

        // 撤销条放在列表外：长按重排按 visibleItemsInfo 的下标直接对消息下标，列表里不能多出一个头部 item
        AnimatedVisibility(
            visible = state.pendingMessageRemoval != null,
            enter = LoveBrainMotion.drawerIn,
            exit = LoveBrainMotion.drawerOut
        ) {
            RemovalUndoRow(onIntent)
        }

        // Phase 7 `message-list`：透明底 + 一根极细描边，不再有整块圆角浅灰底。
        // 面板浓度只压底色，这里没有底色可压——正文与气泡照常满不透明。
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(1.dp, LoveBrainTheme.colors.line, RoundedCornerShape(MotionTokens.RadiusMd))
                .testTag(MESSAGE_LIST_CONTAINER_TAG)
                .padding(3.dp)
        ) {
            // 142 气泡最大宽为行宽的 80%；头像保留后仍按完整行宽计算，长句不顶满整行。
            val bubbleMaxWidth = maxWidth * 0.8f
            LazyColumn(
                Modifier
                    .fillMaxSize()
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
                                haptic()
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
                        Text("这里会显示手动添加或已捕获的消息。", style = PanelLabel, color = LoveBrainTheme.colors.muted)
                    }
                }
                items(messages, key = { it.id }) { message ->
                    val isDragged = draggedId == message.id
                    MessageBubble(
                        message = message,
                        selfProfile = state.selfProfile,
                        person = state.activePerson,
                        bubbleMaxWidth = bubbleMaxWidth,
                        enabled = !state.generating && draggedId == null,
                        isDragged = isDragged,
                        draggedOffsetY = { dragOffsetY },
                        onIntent = onIntent,
                        modifier = if (isDragged) Modifier.zIndex(1f) else Modifier.animateItemPlacement()
                    )
                }
            }
        }

        // 独立、带可见标签的补充入口已并入底部单行操作栏（[MessageActionBar]）。
        if (note.isNotBlank() && !state.editingAdvisorNote) {
            AdvisorNote(note, !state.generating, onIntent)
        }

        MessageActionBar(state, messages.isNotEmpty(), note.isNotBlank(), onIntent, onOpenAppPage)
    }
}

/**
 * 底部单行操作栏（Phase 7 `panel-actions`）：左侧次级「补充」，右侧主按钮。
 *
 * 「生成回复 / 停止生成 / 确认补充」挤在同一颗主按钮位上互斥复用；
 * 供应商未就绪时整个主位换成 [ProviderMissing]——继续画一颗点了没反应的「生成回复」
 * 是假入口，测试也靠「生成回复」不存在来钉住这一点。
 */
@Composable
private fun MessageActionBar(
    state: FloatingUiState,
    hasMessages: Boolean,
    hasNote: Boolean,
    onIntent: (FloatingIntent) -> Unit,
    onOpenAppPage: () -> Unit
) {
    if (!state.providerReady && !state.generating && !state.editingAdvisorNote) {
        ProviderMissing(onOpenAppPage)
        return
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val supplementLabel = when {
            state.editingAdvisorNote -> "退出补充"
            hasNote -> "修改补充"
            else -> "补充"
        }
        PanelAction(
            supplementLabel,
            onClick = { onIntent(FloatingIntent.SetEditingAdvisorNote(!state.editingAdvisorNote)) },
            modifier = Modifier.testTag(MESSAGE_SUPPLEMENT_TAG),
            enabled = !state.generating,
            selected = state.editingAdvisorNote,
            height = 34.dp
        )
        val (primaryLabel, primaryIntent) = when {
            state.generating -> "停止生成" to FloatingIntent.StopGeneration
            state.editingAdvisorNote -> "确认补充" to FloatingIntent.ConfirmAdvisorNote
            else -> "生成回复" to FloatingIntent.GenerateReply
        }
        val primaryTag = when {
            state.generating -> MESSAGE_STOP_TAG
            state.editingAdvisorNote -> MESSAGE_CONFIRM_NOTE_TAG
            else -> MESSAGE_GENERATE_TAG
        }
        PanelAction(
            primaryLabel,
            onClick = { onIntent(primaryIntent) },
            modifier = Modifier.weight(1f).testTag(primaryTag),
            primary = true,
            enabled = when {
                state.generating -> true
                state.editingAdvisorNote -> true
                else -> hasMessages
            },
            height = 34.dp
        )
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
            .background(palette.soft.copy(alpha = surfaceAlpha), RoundedCornerShape(MotionTokens.RadiusSm))
            .padding(start = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "已删除一条消息",
            Modifier.weight(1f),
            style = PanelLabel, color = palette.textSecondary,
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

/** 消息输入：两行 + heightIn，长文本黏贴与系统大字号都不再被固定单行高度裁掉。 */
@Composable
private fun MessageInputRow(    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        PanelField(
            "panel_input", state.inputDraft, "粘贴或输入聊天消息…", inputEvents,
            onChange = { onIntent(FloatingIntent.UpdateInputDraft(it)) },
            modifier = Modifier.weight(1f).heightIn(min = PANEL_FIELD_HEIGHT, max = 72.dp),
            enabled = !state.generating,
            maxLines = 2
        )
        PanelIconButton(
            LbIcons.FloatingPlus, "添加消息", { onIntent(FloatingIntent.AddManualMessage()) },
            size = 36.dp, radius = 11.dp, glyph = 19.dp, filled = true, enabled = !state.generating
        )
    }
}

/** 军师补充输入：多行 + heightIn(min)，长句不被单行固定高度裁掉。 */
@Composable
private fun AdvisorNoteComposer(
    state: FloatingUiState,
    inputEvents: PanelInputEvents,
    onIntent: (FloatingIntent) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        PanelField(
            "advisor_note", state.advisorNoteDraft, "补充背景或告诉军师你的要求…", inputEvents,
            onChange = { onIntent(FloatingIntent.UpdateAdvisorNoteDraft(it)) },
            modifier = Modifier.weight(1f).heightIn(min = 56.dp, max = 120.dp),
            enabled = !state.generating,
            maxLines = 4,
            supplement = true
        )
        PanelIconButton(
            LbIcons.FloatingPlus, "确认补充", { onIntent(FloatingIntent.ConfirmAdvisorNote) },
            size = 36.dp, radius = 11.dp, glyph = 19.dp, filled = true, enabled = !state.generating
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: CapturedMessage,
    selfProfile: UserProfile?,
    person: PersonSummary?,
    bubbleMaxWidth: Dp,
    enabled: Boolean,
    isDragged: Boolean,
    draggedOffsetY: () -> Float,
    onIntent: (FloatingIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    // 气泡底是面板里最大的一块卡底：必须跟着面板统一透明度一起淡，否则 90% 透明时消息区一排实心块
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val mine = message.role == MessageRole.SELF
    // Phase 7 气泡圆角：朝向发言者的一侧是 5dp 短角，其余三角 11dp（other 左上短、mine 右上短）。
    val shape = if (mine) RoundedCornerShape(11.dp, 5.dp, 11.dp, 11.dp)
    else RoundedCornerShape(5.dp, 11.dp, 11.dp, 11.dp)
    val bubbleColor = (if (mine) FloatingSemantics.Outgoing else palette.card).copy(alpha = surfaceAlpha)
    val bubbleBorder = if (mine) FloatingSemantics.OutgoingLine else palette.line
    val bubbleInk = if (mine) FloatingSemantics.OutgoingInk else palette.textPrimary
    val lift by animateFloatAsState(if (isDragged) 1.03f else 1f, label = "dragLift")

    // Phase 7 `message-row`：对方的行是 [头像][气泡]，我方的行是 [气泡][我的头像]。
    // 头像点击切归属；行尾小删除钮替代旧的横滑删除。横滑让位给三态横滑切屏。
    Row(
        modifier.fillMaxWidth().heightIn(min = 26.dp).testTag(FloatingTags.MESSAGE + message.id)
            .graphicsLayer {
                translationY = if (isDragged) draggedOffsetY() else 0f
                scaleX = lift
                scaleY = lift
            },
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
        Row(
            Modifier.weight(1f, fill = false).widthIn(max = bubbleMaxWidth),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                Modifier.testTag(MESSAGE_BUBBLE_TAG_PREFIX + message.id)
                    .background(bubbleColor, shape)
                    .border(1.dp, bubbleBorder, shape)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(message.text, style = PanelLabel.copy(fontSize = 13.sp, lineHeight = 20.sp), color = bubbleInk)
            }
            if (enabled) {
                Box(
                    Modifier.size(24.dp)
                        .testTag(MESSAGE_DELETE_TAG_PREFIX + message.id)
                        .clickable(role = Role.Button) { onIntent(FloatingIntent.RemoveMessage(message.id)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        LbIcons.Trash, "删除消息",
                        Modifier.size(13.dp), tint = palette.textHint
                    )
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
    Box(
        modifier.size(23.dp).clip(RoundedCornerShape(7.dp))
            .background(palette.soft.copy(alpha = LocalPanelSurfaceAlpha.current))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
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

/** 军师补充的一行展示：点击重新打开补充输入；「清空」走行尾小图标，不再用横滑。 */
@Composable
private fun AdvisorNote(note: String, enabled: Boolean, onIntent: (FloatingIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(MotionTokens.RadiusSm))
            .clickable(enabled = enabled) { onIntent(FloatingIntent.SetEditingAdvisorNote(true)) }
            .background(palette.soft.copy(alpha = LocalPanelSurfaceAlpha.current))
            .padding(start = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "我让军师注意 ${note}",
            Modifier.weight(1f).padding(vertical = 4.dp),
            style = PanelLabel, color = palette.accentDeep,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Box(
            Modifier.size(24.dp)
                .testTag(MESSAGE_CLEAR_NOTE_TAG)
                .clickable(enabled = enabled, role = Role.Button) { onIntent(FloatingIntent.ClearAdvisorNote) },
            contentAlignment = Alignment.Center
        ) {
            Icon(LbIcons.Close, "清空补充", Modifier.size(13.dp), tint = palette.textHint)
        }
    }
}
