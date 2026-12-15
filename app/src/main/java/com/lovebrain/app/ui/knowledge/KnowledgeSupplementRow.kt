package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind

/**
 * 时间线里的一条补充互动：微信系统提示式的单行居中轻量小字条。
 * 无卡片硬边框，贴合文字宽度居中排版；「[小图标] 种类 · 摘要」单行省略，
 * 点击触发轻触感与轻缩放，直接弹出编辑抽屉。
 */
@Composable
internal fun SupplementStrip(
    item: SupplementItem,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        PressScaleBox(
            onClick = onEdit,
            role = Role.Button,
            // 整条即编辑入口：读屏与路由流程测试都靠这个名字认出它
            contentDescription = "编辑补充互动：${item.kind.label}",
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(shape)
                .background(palette.soft.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
                // tag 是与路由流程单测约定的字面量（`kb_supplement_row_<id>`）
                .testTag("kb_supplement_row_${item.id}"),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.SUPP_KIND_ICON_GAP)
            ) {
                KnowledgeIcon(
                    imageVector = supplementIcon(item.kind),
                    tint = palette.accent,
                    modifier = Modifier.size(KnowledgeSpec.SUPP_KIND_ICON)
                )
                Text(
                    text = "${item.kind.label} · ${item.text}",
                    style = KnowledgeText.ChatFoot.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                    color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 补充互动各类型对应的图标映射（时间线条、种类选择格共用）。 */
internal fun supplementIcon(kind: SupplementKind): ImageVector = when (kind) {
    SupplementKind.MEET -> LbIcons.PushPin
    SupplementKind.CALL -> LbIcons.Phone
    SupplementKind.GIFT -> LbIcons.Heart
    SupplementKind.OTHER -> LbIcons.Notebook
}
