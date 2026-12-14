package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.ReplyCandidate

/** 可折叠的「已归档候选」：明确标识它们是 AI 回复存档，不是真实对话。 */
@Composable
internal fun ArchivedCandidatesBlock(candidates: List<ReplyCandidate>) {
    val palette = LoveBrainTheme.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS),
        label = "archived chevron"
    )
    DetailCard(modifier = Modifier.padding(top = KnowledgeSpec.ARCHIVED_TOP).animateContentSize(tween(LoveBrainMotion.COMPONENT_MS))) {
        PressScaleBox(
            onClick = { expanded = !expanded },
            role = Role.Button,
            contentDescription = if (expanded) "收起已归档候选" else "展开已归档候选",
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("已归档候选 · ${candidates.size} 条", style = KnowledgeSpec.ARCHIVED_TITLE, color = palette.dark)
                    Text("AI 生成过的回复存档，与真实聊天分开保存", style = KnowledgeSpec.ARCHIVED_NOTE, color = KnowledgeInk.ink(palette, KnowledgeInk.SUB))
                }
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = KnowledgeText.InlineMore,
                    color = palette.accent,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.width(KnowledgeSpec.MEMORY_SUMMARY_GAP))
                KnowledgeIcon(
                    imageVector = LbIcons.ChevronDown,
                    tint = palette.accent,
                    modifier = Modifier
                        .size(KnowledgeSpec.MEMORY_CHEVRON)
                        .rotate(chevronRotation)
                )
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier.padding(top = KnowledgeSpec.ARCHIVED_TOGGLE_TOP),
                verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.ARCHIVED_ITEM_GAP)
            ) {
                candidates.forEach { candidate ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(KnowledgeSpec.ARCHIVED_ITEM_RADIUS))
                            .background(KnowledgeSpec.tile(palette))
                            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, RoundedCornerShape(KnowledgeSpec.ARCHIVED_ITEM_RADIUS))
                            .padding(KnowledgeSpec.ARCHIVED_ITEM_PADDING)
                    ) {
                        Text(candidate.tone, style = KnowledgeText.ChatTime, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(candidate.text, style = KnowledgeText.Body, color = palette.dark)
                    }
                }
            }
        }
    }
}
