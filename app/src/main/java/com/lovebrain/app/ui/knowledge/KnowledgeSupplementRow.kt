package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind

/**
 * 一条补充互动（原型 `.suppitem`）：顶行「种类 + 日期」→ 正文 → 来源行「手动补充[ · 语音] + 编辑」。
 * [focused] 为真时描边高亮并带 `已定位` 状态——从「人物」Tab 点进来时靠它滚到这一条。
 * [audio] 由调用方注入播放条，这一层只决定它摆在正文之后。
 */
@Composable
internal fun SupplementRow(
    item: SupplementItem,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
    focused: Boolean = false,
    audio: (@Composable (String, String?) -> Unit)? = null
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
    // 既当「有没有语音」的判据，又把非空证明带进作用域：布尔值挡不住 Kotlin 对可空入参的类型检查
    val voicePath: String? = item.audioPath?.takeIf { it.isNotBlank() && audio != null }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .then(open)
            .then(highlight)
            // tag 是与路由流程单测约定的字面量（`kb_supplement_row_<id>`），不进 KnowledgeTags：那张表的 57 个值是既有契约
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
        if (voicePath != null && audio != null) {
            Spacer(modifier = Modifier.height(KnowledgeSpec.SUPP_AUDIO_TOP))
            audio(voicePath, item.audioMime)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = KnowledgeSpec.SUPP_SOURCE_TOP),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (voicePath != null) "手动补充 · 语音" else "手动补充",
                style = KnowledgeText.SuppSource,
                color = KnowledgeInk.ink(palette, KnowledgeInk.HINT)
            )
            if (onEdit != null) {
                PressScaleBox(onClick = onEdit, role = Role.Button) {
                    Text("编辑", style = KnowledgeText.SuppEdit, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 原型 `kindIcons`（见面→pin、约会→heart、电话→phone、共同活动→calendar、其他→book）按工程种类取最贴近的一枚。 */
internal fun supplementIcon(kind: SupplementKind): ImageVector = when (kind) {
    SupplementKind.MEET -> LbIcons.PushPin
    SupplementKind.CALL -> LbIcons.Phone
    SupplementKind.VOICE -> LbIcons.Mic
    SupplementKind.GIFT -> LbIcons.Heart
    SupplementKind.NOTE -> LbIcons.Notebook
}
