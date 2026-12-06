package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 通栏动作行（原型 `.action`）：19dp 图标 + 标题 + 可选小注，底下一条分隔线，无底色。
 * 人物管理与迁移两个抽屉共用；[tag] 落在可点节点上，语义测试靠它找「导入知识库」这类入口。
 *
 * [danger] 为真时整行用危险色（原型 `.action.delete{color:#a64e58}`），小注取其弱化档。
 * 禁用时整体降到 45%（原型 `.action:disabled{opacity:.45}`）——[PressScaleBox] 不替调用方决定禁用外观。
 */
@Composable
internal fun ActionRow(
    icon: ImageVector,
    title: String,
    note: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    tag: String? = null
) {
    val palette = LoveBrainTheme.colors
    val ink = if (danger) palette.error else palette.dark
    val tagged = if (tag == null) Modifier else Modifier.testTag(tag)
    Column(modifier = modifier.fillMaxWidth()) {
        PressScaleBox(
            onClick = onClick,
            enabled = enabled,
            role = Role.Button,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = if (enabled) 1f else KnowledgeSpec.ACTION_ROW_DISABLED_ALPHA }
                .then(tagged),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = KnowledgeSpec.ACTION_ROW_PADDING_V, horizontal = KnowledgeSpec.ACTION_ROW_PADDING_H),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KnowledgeIcon(imageVector = icon, tint = ink, modifier = Modifier.size(KnowledgeSpec.ACTION_ROW_ICON))
                Spacer(modifier = Modifier.width(KnowledgeSpec.ACTION_ROW_GAP))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = KnowledgeText.ActionRow, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (note != null) {
                        Text(
                            text = note,
                            style = KnowledgeText.ActionNote,
                            color = if (danger) KnowledgeSpec.dangerMuted(palette) else KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = KnowledgeSpec.ACTION_ROW_NOTE_TOP)
                        )
                    }
                }
            }
        }
        HorizontalRule()
    }
}

/** 一根 1dp 分隔线（原型各处的 `border-bottom:1px solid`）。 */
@Composable
internal fun HorizontalRule(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(KnowledgeSpec.CARD_BORDER_WIDTH)
            .background(LoveBrainTheme.colors.line)
    )
}

/** 柔色提示块（原型 `.transfer-note` / `.guide`）：`card 48% + soft` 的底、细描边、10 圆角。 */
@Composable
internal fun NoteBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.TRANSFER_NOTE_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .padding(KnowledgeSpec.TRANSFER_NOTE_PADDING)
    ) {
        content()
    }
}

/** 可滚动的名单（原型 `.import-preview{max-height:180px;overflow:auto}`）：每行「姓名 … 阶段」，底下分隔线。 */
@Composable
internal fun PreviewList(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = KnowledgeSpec.TRANSFER_PREVIEW_MAX_HEIGHT)
            .verticalScroll(rememberScrollState())
    ) {
        content()
    }
}

/** 名单里的一行：姓名在左、阶段在右（原型 `.import-preview div`）。 */
@Composable
internal fun PreviewRow(name: String, phase: String) {
    val palette = LoveBrainTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = KnowledgeSpec.TRANSFER_PREVIEW_ROW_PADDING_V, horizontal = KnowledgeSpec.TRANSFER_PREVIEW_ROW_PADDING_H),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(name, style = KnowledgeText.TransferRow, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                text = phase,
                style = KnowledgeText.TransferPhase,
                color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                maxLines = 1,
                modifier = Modifier.padding(start = KnowledgeSpec.TRANSFER_PREVIEW_GAP)
            )
        }
        HorizontalRule()
    }
}
