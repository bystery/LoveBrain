package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.SupplementItem

/** 详情页对外事件；路由层翻译成 `KnowledgeIntent` 或抽屉开关。 */
class DetailCallbacks(
    val onBack: () -> Unit,
    val onSelectTab: (KnowledgeTab) -> Unit,
    val onManage: () -> Unit,
    val onPickMbti: () -> Unit,
    val onPickZodiac: () -> Unit,
    val onSearch: (String) -> Unit,
    val onSelectDay: (String?) -> Unit,
    val onAddSupplement: () -> Unit,
    val onEditSupplement: (SupplementItem) -> Unit,
    val onDeleteSupplement: (SupplementItem) -> Unit,
    val onEditObservation: () -> Unit,
    val onEditLife: () -> Unit,
    val onEditMemories: () -> Unit,
    val onEditRecent: () -> Unit,
    val onEditInsight: () -> Unit
)

/**
 * 人物详情（对齐原型 `renderDetail`）：沉浸封面 → Tab 轨道 → 面板 → 悬浮「补充互动」按钮。
 *
 * [detail] 为 null（仓库还没吐出第一帧）时整页只画封面占位，不画任何数据——绝不拿空对象冒充「还没有数据」。
 *
 * @param backEnabled 有抽屉打开时为 false：返回键先关抽屉，不退回列表。
 */
@Composable
fun KnowledgeDetailScreen(
    detail: PersonDetail?,
    tab: KnowledgeTab,
    backEnabled: Boolean,
    chatSearchQuery: String,
    selectedChatDay: String?,
    archivedCandidates: List<ReplyCandidate>,
    audio: @Composable (String, String?) -> Unit,
    callbacks: DetailCallbacks
) {
    BackHandler(enabled = backEnabled, onBack = callbacks.onBack)
    val palette = LoveBrainTheme.colors
    var focusedSupplementId by rememberSaveable(detail?.summary?.id?.value) { mutableStateOf<String?>(null) }
    LaunchedEffect(tab) {
        if (tab != KnowledgeTab.RECORD) focusedSupplementId = null
    }

    Box(modifier = Modifier.fillMaxSize().background(palette.paper)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .testTag(KnowledgeTags.DETAIL)
        ) {
            DetailCover(summary = detail?.summary, trait = detail?.trait, ratio = detail?.ratio, callbacks = callbacks)

            TabRail(selected = tab, onSelect = { next ->
                focusedSupplementId = null
                callbacks.onSelectTab(next)
            })

            // 让底部悬浮按钮不遮住最后一张卡
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    .padding(bottom = 96.dp)
            ) {
                if (detail == null) {
                    Text(
                        "正在读取人物档案…",
                        style = KnowledgeText.Body,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(Spacing.lg)
                    )
                } else {
                    val tone = LoveBrainDesignTokens.personPalette(detail.summary.paletteIndex)
                    val edits = DetailEditCallbacks(
                        onEditObservation = callbacks.onEditObservation,
                        onEditLife = callbacks.onEditLife,
                        onEditMemories = callbacks.onEditMemories,
                        onEditRecent = callbacks.onEditRecent,
                        onEditInsight = callbacks.onEditInsight,
                        onEditSupplement = callbacks.onEditSupplement,
                        onOpenSupplement = { item ->
                            focusedSupplementId = item.id
                            callbacks.onSelectTab(KnowledgeTab.RECORD)
                        }
                    )
                    when (tab) {
                        KnowledgeTab.PERSON -> PersonTab(detail = detail, tone = tone, edits = edits)
                        KnowledgeTab.RELATE -> RelateTab(detail = detail, tone = tone, edits = edits)
                        KnowledgeTab.RECORD -> RecordTab(
                            detail = detail,
                            tone = tone,
                            query = chatSearchQuery,
                            selectedDay = selectedChatDay,
                            archivedCandidates = archivedCandidates,
                            focusedSupplementId = focusedSupplementId,
                            audio = audio,
                            callbacks = RecordCallbacks(
                                onSearch = callbacks.onSearch,
                                onSelectDay = callbacks.onSelectDay,
                                onEditSupplement = callbacks.onEditSupplement,
                                onDeleteSupplement = callbacks.onDeleteSupplement,
                                onAddSupplement = callbacks.onAddSupplement
                            )
                        )
                    }
                }
            }
        }

        SupplementFloatingButton(
            enabled = detail != null,
            onClick = callbacks.onAddSupplement,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = Spacing.lg)
        )
    }
}

/** 三个 Tab 的胶囊轨道（原型 `.chipTabs`）。 */
@Composable
private fun TabRail(selected: KnowledgeTab, onSelect: (KnowledgeTab) -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.soft)
            .padding(3.dp)
            .testTag(KnowledgeTags.TAB_RAIL),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        listOf(
            KnowledgeTab.PERSON to "人物",
            KnowledgeTab.RELATE to "相处",
            KnowledgeTab.RECORD to "纪事"
        ).forEach { (tab, label) ->
            val isSelected = tab == selected
            PressScaleBox(
                onClick = { onSelect(tab) },
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) palette.card else Color.Transparent)
                    .testTag("${KnowledgeTags.TAB_CHIP}${tab.name}"),
                centerContent = {
                    Text(
                        label,
                        style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium),
                        color = if (isSelected) palette.dark else palette.textSecondary
                    )
                }
            )
        }
    }
}

/** 悬浮「补充互动」按钮（原型 `suppButton`）。 */
@Composable
private fun SupplementFloatingButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(if (enabled) palette.accent else palette.disabledBg)
            .padding(horizontal = Spacing.xl, vertical = Spacing.md)
            .testTag(KnowledgeTags.SUPPLEMENT_OPEN)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("补充互动", style = KnowledgeText.Small.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                Text("见面、电话、聊天之外的故事", style = KnowledgeText.Tiny, color = Color.White.copy(alpha = 0.85f))
            }
        }
    }
}
