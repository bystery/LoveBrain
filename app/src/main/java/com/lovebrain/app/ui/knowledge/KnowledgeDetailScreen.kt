package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.UserProfile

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
 * 人物详情：纸色顶栏 → 滚动区（封面 → Tab 轨道 → 面板）；
 * 仅在「纪事」Tab 右下角悬浮紧凑「补充互动」FAB，移除全 Tab 底部通栏与接缝。
 *
 * [detail] 为 null（仓库还没吐出第一帧）时只画封面骨架，不画任何数据——绝不拿空对象冒充「还没有数据」。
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
    selfProfile: UserProfile?,
    callbacks: DetailCallbacks
) {
    BackHandler(enabled = backEnabled, onBack = callbacks.onBack)
    val palette = LoveBrainTheme.colors
    val personKey = detail?.summary?.id?.value
    var focusedSupplementId by rememberSaveable(personKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(tab) {
        if (tab != KnowledgeTab.RECORD) focusedSupplementId = null
    }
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

    val scrollState = rememberScrollState()
    LaunchedEffect(personKey) {
        scrollState.scrollTo(0)
    }
    LaunchedEffect(tab) {
        if (focusedSupplementId == null) {
            scrollState.scrollTo(0)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
    ) {
        // 底部柔和过渡到主壳底栏条顶色，消除硬接缝
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(24.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to palette.navStripTop
                    )
                )
        )
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DetailTopBar(onBack = callbacks.onBack, onManage = callbacks.onManage)
            Box(
                modifier = Modifier
                    .widthIn(max = KnowledgeSpec.CONTENT_MAX_WIDTH)
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .testTag(KnowledgeTags.DETAIL)
                ) {
                    DetailCover(detail = detail, callbacks = callbacks)
                    DetailTabRail(
                        selected = tab,
                        onSelect = { next ->
                            focusedSupplementId = null
                            callbacks.onSelectTab(next)
                        },
                        scrollState = scrollState
                    )
                    if (detail == null) {
                        Text(
                            text = "正在读取人物档案…",
                            style = KnowledgeText.Body,
                            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                            modifier = Modifier.padding(KnowledgeSpec.CONTENT_TOP)
                        )
                    } else {
                        DetailPanel(
                            detail = detail,
                            tab = tab,
                            chatSearchQuery = chatSearchQuery,
                            selectedChatDay = selectedChatDay,
                            archivedCandidates = archivedCandidates,
                            selfProfile = selfProfile,
                            focusedSupplementId = focusedSupplementId,
                            callbacks = callbacks,
                            edits = edits
                        )
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = tab == KnowledgeTab.RECORD && detail != null,
                    enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS)) + scaleIn(
                        initialScale = 0.9f,
                        animationSpec = tween(LoveBrainMotion.COMPONENT_MS)
                    ),
                    exit = fadeOut(tween(LoveBrainMotion.EXIT_MS)) + scaleOut(
                        targetScale = 0.9f,
                        animationSpec = tween(LoveBrainMotion.EXIT_MS)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = KnowledgeSpec.FAB_END, bottom = KnowledgeSpec.FAB_BOTTOM)
                ) {
                    RecordSupplementFab(
                        enabled = tab == KnowledgeTab.RECORD && detail != null,
                        onClick = callbacks.onAddSupplement
                    )
                }
            }
        }
    }
}

/**
 * 当前 Tab 的面板：三张面板都收同一组编辑回调；纪事另收筛选状态与定位目标。
 */
@Composable
private fun DetailPanel(
    detail: PersonDetail,
    tab: KnowledgeTab,
    chatSearchQuery: String,
    selectedChatDay: String?,
    archivedCandidates: List<ReplyCandidate>,
    selfProfile: UserProfile?,
    focusedSupplementId: String?,
    callbacks: DetailCallbacks,
    edits: DetailEditCallbacks
) {
    val tone = LoveBrainDesignTokens.personPalette(detail.summary.paletteIndex)
    val bottomPad = if (tab == KnowledgeTab.RECORD) KnowledgeSpec.RECORD_FAB_CLEARANCE else KnowledgeSpec.CONTENT_BOTTOM
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = KnowledgeSpec.DETAIL_HORIZONTAL,
                end = KnowledgeSpec.DETAIL_HORIZONTAL,
                top = KnowledgeSpec.CONTENT_TOP,
                bottom = bottomPad
            ),
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.CARD_GAP)
    ) {
        when (tab) {
            KnowledgeTab.PERSON -> PersonTab(detail = detail, tone = tone, edits = edits)
            KnowledgeTab.RELATE -> RelateTab(detail = detail, tone = tone, edits = edits)
            KnowledgeTab.RECORD -> Column {
                RecordTab(
                    detail = detail,
                    tone = tone,
                    self = selfProfile,
                    query = chatSearchQuery,
                    selectedDay = selectedChatDay,
                    archivedCandidates = archivedCandidates,
                    focusedSupplementId = focusedSupplementId,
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

/** 纪事 Tab 右下角紧凑「补充互动」悬浮按钮（48dp 最小触控高度）。 */
@Composable
private fun RecordSupplementFab(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(24.dp)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentDescription = "补充互动",
        modifier = modifier
            .heightIn(min = KnowledgeSpec.FAB_HEIGHT)
            .clip(shape)
            .background(palette.paper)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.accent, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(KnowledgeTags.SUPPLEMENT_OPEN)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KnowledgeIcon(
                imageVector = LbIcons.Plus,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "补充互动",
                style = KnowledgeText.Button,
                color = palette.accent,
                maxLines = 1
            )
        }
    }
}
