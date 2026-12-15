package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind

/**
 * 时间线里的一条补充互动：微信系统提示式的「居中浅底极简小字条」。
 * 一条即一击区（36dp 起）：「[小图标] 种类 · 正文摘要」最多两行，整条可点直接弹编辑，
 * 走 `PressScaleBox` 轻缩放、无默认暗黑波纹。
 * [focused] 为真时描边高亮并带 `已定位` 状态，并把这一条滚进视口——从「人物」Tab 点进来时
 * 靠它落到这一条上，而不只是把它标亮却留在屏幕外。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SupplementStrip(
    item: SupplementItem,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    onEdit: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.SUPP_ITEM_RADIUS)
    val highlight = if (focused) {
        Modifier
            .border(KnowledgeSpec.SUPP_FOCUS_WIDTH, palette.accent, shape)
            .semantics { stateDescription = "已定位" }
    } else {
        Modifier
    }
    // 定位滚动：只在被定位的那一条上挂请求器，等尺寸量到后再滚（否则滚的是 0 高）
    var bringIntoView: Modifier = Modifier
    if (focused) {
        val requester = remember { BringIntoViewRequester() }
        var size by remember { mutableStateOf(Rect.Zero) }
        val density = LocalDensity.current
        LaunchedEffect(requester, size, density) {
            if (size == Rect.Zero) return@LaunchedEffect
            // 底部给悬浮按钮留出空间，别让目标条被它盖住
            val reserve = with(density) { KnowledgeSpec.FOCUS_BOTTOM_RESERVE.toPx() }
            requester.bringIntoView(Rect(0f, 0f, size.width, size.height + reserve))
        }
        bringIntoView = Modifier
            .bringIntoViewRequester(requester)
            .onGloballyPositioned { size = Rect(0f, 0f, it.size.width.toFloat(), it.size.height.toFloat()) }
    }
    PressScaleBox(
        onClick = onEdit,
        role = Role.Button,
        // 整条即编辑入口：读屏与路由流程测试都靠这个名字认出它
        contentDescription = "编辑补充互动：${item.kind.label}",
        modifier = modifier
            .then(bringIntoView)
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .then(highlight)
            // tag 是与路由流程单测约定的字面量（`kb_supplement_row_<id>`）
            .testTag("kb_supplement_row_${item.id}"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = KnowledgeSpec.SUPP_ITEM_PADDING, vertical = 5.dp)
        ) {
            KnowledgeIcon(
                imageVector = supplementIcon(item.kind),
                tint = palette.accent,
                modifier = Modifier.size(KnowledgeSpec.SUPP_KIND_ICON)
            )
            Text(
                text = "${item.kind.label} · ${item.text}",
                style = KnowledgeText.ChatFoot,
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = KnowledgeSpec.SUPP_KIND_ICON_GAP)
            )
        }
    }
}

/**
 * 人物 Tab「共同记忆」卡里的补充互动预览：顶行「种类 + 日期」→ 正文 → 来源行「手动补充 + 编辑」。
 * [focused] 为真时描边高亮并带 `已定位` 状态——从「人物」Tab 点进来时靠它滚到这一条。
 */
@Composable
internal fun SupplementRow(
    item: SupplementItem,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
    focused: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.SUPP_ITEM_RADIUS)
    val open = if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "在纪事中查看", onClick = onOpen)
    val highlight = if (focused) {
        Modifier
            .border(KnowledgeSpec.SUPP_FOCUS_WIDTH, palette.accent, shape)
            .semantics { stateDescription = "已定位" }
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .then(open)
            .then(highlight)
            // tag 是与路由流程单测约定的字面量（`kb_supplement_row_<id>`）
            .testTag("kb_supplement_row_${item.id}")
            .padding(KnowledgeSpec.SUPP_ITEM_PADDING)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.SUPP_KIND_ICON_GAP)) {
                KnowledgeIcon(imageVector = supplementIcon(item.kind), tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.SUPP_KIND_ICON))
                Text(item.kind.label, style = KnowledgeText.SuppKind, color = palette.accent, maxLines = 1)
            }
            Text(item.date, style = KnowledgeText.SuppItemTop, color = KnowledgeInk.ink(palette, KnowledgeInk.SUB), maxLines = 1)
        }
        if (item.text.isNotBlank()) {
            Text(
                text = item.text,
                style = KnowledgeText.SuppBody,
                color = palette.dark,
                modifier = Modifier.padding(top = KnowledgeSpec.SUPP_ITEM_BODY_TOP)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.SUPP_SOURCE_TOP),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "手动补充",
                style = KnowledgeText.SuppSource,
                color = KnowledgeInk.ink(palette, KnowledgeInk.HINT)
            )
            if (onEdit != null) {
                PressScaleBox(
                    onClick = onEdit,
                    role = Role.Button,
                    modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 6.dp)
                ) {
                    Text("编辑", style = KnowledgeText.SuppEdit, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 补充互动各类型对应的图标映射（时间线条、人物 Tab 预览卡、种类选择格共用）。 */
internal fun supplementIcon(kind: SupplementKind): ImageVector = when (kind) {
    SupplementKind.MEET -> LbIcons.PushPin
    SupplementKind.CALL -> LbIcons.Phone
    SupplementKind.GIFT -> LbIcons.Heart
    SupplementKind.OTHER -> LbIcons.Notebook
}
