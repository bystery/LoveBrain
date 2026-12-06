package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 列表顶栏（原型 `.header` + `.header-actions.naked`）：左侧眉标 + 衬线大标题，右侧两枚无边框图标钮——
 * 导入与导出、新建人物。新建钮用动作墨色，迁移钮用主题强调色。
 */
@Composable
internal fun LibraryHeader(
    onAddPerson: () -> Unit,
    onOpenTransfer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = KnowledgeSpec.HEADER_TOP, bottom = KnowledgeSpec.HEADER_BOTTOM),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "MY PRIVATE ALBUM", style = KnowledgeText.Eyebrow, color = KnowledgeInk.ink(palette, KnowledgeInk.EYEBROW))
            Text(
                text = "我的人物志",
                style = KnowledgeText.Heading,
                color = palette.dark,
                modifier = Modifier.padding(top = KnowledgeSpec.EYEBROW_BOTTOM)
            )
        }
        HeaderIconButton(
            label = "导入与导出",
            tag = KnowledgeTags.OPEN_TRANSFER,
            icon = LbIcons.TransferBook,
            tint = palette.accent,
            onClick = onOpenTransfer
        )
        Spacer(modifier = Modifier.width(KnowledgeSpec.HEADER_BUTTON_GAP))
        HeaderIconButton(
            label = "新建人物",
            tag = KnowledgeTags.ADD_PERSON,
            icon = LbIcons.AddPerson,
            tint = KnowledgeInk.ink(palette, KnowledgeInk.ACTION),
            onClick = onAddPerson
        )
    }
}

/** 顶栏图标钮（原型 `.header-actions .add`）：38dp、圆角 12、无底无边。 */
@Composable
private fun HeaderIconButton(label: String, tag: String, icon: ImageVector, tint: Color, onClick: () -> Unit) {
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        contentDescription = label,
        modifier = Modifier
            .size(KnowledgeSpec.HEADER_BUTTON)
            .clip(RoundedCornerShape(KnowledgeSpec.HEADER_BUTTON_RADIUS))
            .testTag(tag)
    ) {
        KnowledgeIcon(imageVector = icon, tint = tint, modifier = Modifier.size(KnowledgeSpec.HEADER_ICON))
    }
}

/** 分区标（原型 `.section`）：左侧名称 + 右侧衬线两位计数。 */
@Composable
internal fun SectionLabel(title: String, count: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = KnowledgeSpec.SECTION_HORIZONTAL, vertical = 0.dp)
            .padding(bottom = KnowledgeSpec.SECTION_BOTTOM),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = KnowledgeText.SectionTitle, color = KnowledgeInk.ink(palette, KnowledgeInk.SECTION))
        Text(count, style = KnowledgeText.SectionCount, color = KnowledgeInk.ink(palette, KnowledgeInk.COUNT))
    }
}

/** 空态引导（原型 `.empty-state`）：两张错开的纸 + 人物线稿 + 标题 + 两行说明 + 主按钮。 */
@Composable
internal fun EmptyLibrary(modifier: Modifier = Modifier, onAddPerson: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = KnowledgeSpec.EMPTY_MIN_HEIGHT)
            .padding(KnowledgeSpec.EMPTY_PADDING)
            .testTag(KnowledgeTags.EMPTY_STATE),
        horizontalAlignment = Alignment.CenterHorizontally,
        // 原型 `.empty-state{gap:12px}` 统一管子元素间距；整体居中靠 `justify-content:center`，不靠逐个堆 padding
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.EMPTY_GAP, Alignment.CenterVertically)
    ) {
        EmptyArt()
        Text(text = "从认识一个人开始", style = KnowledgeText.EmptyTitle, color = palette.dark)
        Text(
            text = "把想了解的人收藏在这里。\n每一次聊天，都让档案慢慢丰富。",
            style = KnowledgeText.EmptyBody,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            textAlign = TextAlign.Center,
            // 原型 `.empty-state p{margin:0 0 10px}`：在统一的 12px 间距之外，说明与按钮之间再多留 10
            modifier = Modifier.padding(bottom = KnowledgeSpec.EMPTY_BODY_BOTTOM)
        )
        PrimaryButton(
            text = "添加第一个人物",
            onClick = onAddPerson,
            modifier = Modifier.testTag(KnowledgeTags.EMPTY_ADD_PERSON)
        )
    }
}

/** 两张纸（原型 `.empty-art`）：后一张偏紫、左倾 12°，前一张纸色、右倾 11° 并压着人物线稿。 */
@Composable
private fun EmptyArt() {
    val palette = LoveBrainTheme.colors
    // 原型 `.empty-art{margin:0 0 12px}`：在统一的 12px 间距之外，纸稿与标题之间再多留一格
    Box(modifier = Modifier.padding(bottom = KnowledgeSpec.EMPTY_ART_BOTTOM)) {
        Box(
            modifier = Modifier
                .size(KnowledgeSpec.EMPTY_ART_WIDTH, KnowledgeSpec.EMPTY_ART_HEIGHT)
                .clearAndSetSemantics { }
        ) {
            Paper(
                modifier = Modifier
                    .absoluteOffset(KnowledgeSpec.EMPTY_PAPER_BACK_START, KnowledgeSpec.EMPTY_PAPER_BACK_TOP)
                    .rotate(KnowledgeSpec.EMPTY_PAPER_BACK_ROTATION),
                color = KnowledgeSpec.emptyPaperBack(palette)
            )
            Paper(
                modifier = Modifier
                    .absoluteOffset(KnowledgeSpec.EMPTY_PAPER_FRONT_START, KnowledgeSpec.EMPTY_PAPER_FRONT_TOP)
                    .rotate(KnowledgeSpec.EMPTY_PAPER_FRONT_ROTATION),
                color = palette.paper
            ) {
                KnowledgeIcon(
                    imageVector = LbIcons.Person,
                    tint = KnowledgeSpec.emptyPaperIcon(palette),
                    modifier = Modifier.size(KnowledgeSpec.EMPTY_ART_ICON)
                )
            }
        }
    }
}

@Composable
private fun Paper(modifier: Modifier, color: Color, content: @Composable () -> Unit = {}) {
    Box(
        modifier = modifier
            .size(KnowledgeSpec.EMPTY_PAPER_WIDTH, KnowledgeSpec.EMPTY_PAPER_HEIGHT)
            .clip(RoundedCornerShape(KnowledgeSpec.EMPTY_PAPER_RADIUS))
            .background(color)
            .border(KnowledgeSpec.EMPTY_PAPER_BORDER_WIDTH, KnowledgeSpec.emptyPaperEdge(LoveBrainTheme.colors), RoundedCornerShape(KnowledgeSpec.EMPTY_PAPER_RADIUS)),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
