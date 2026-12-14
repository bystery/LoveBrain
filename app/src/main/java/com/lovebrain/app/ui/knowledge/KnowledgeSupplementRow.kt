package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.SupplementItem

/**
 * 时间线里的一条补充互动：微信系统提示式的「居中浅底极简小字条」。
 * 一条即一击区（36dp 起）：「[小图标] 种类 · 正文摘要」最多两行，整条可点直接弹编辑，
 * 走 `PressScaleBox` 轻缩放、无默认暗黑波纹。
 * [focused] 为真时描边高亮并带 `已定位` 状态——从「人物」Tab 点进来时靠它滚到这一条。
 */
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
    PressScaleBox(
        onClick = onEdit,
        role = Role.Button,
        modifier = modifier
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
