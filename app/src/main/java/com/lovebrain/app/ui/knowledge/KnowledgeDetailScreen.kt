package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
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
 * 人物详情（原型 `renderDetail`）：纸色顶栏 → 滚动区（封面 → Tab 轨道 → 面板）→ 底部通栏「补充互动」条。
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
    audio: @Composable (String, String?) -> Unit,
    callbacks: DetailCallbacks
) {
    BackHandler(enabled = backEnabled, onBack = callbacks.onBack)
    val palette = LoveBrainTheme.colors
    var focusedSupplementId by rememberSaveable(detail?.summary?.id?.value) { mutableStateOf<String?>(null) }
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

    // 纵向三段：顶栏固定、中间滚动（`weight(1f)`）、底部补充条固定——不需要叠放，底部条也就遮不住最后一张卡
    val scrollState = rememberScrollState()
    Column(modifier = Modifier.fillMaxSize().background(palette.paper)) {
        DetailTopBar(onBack = callbacks.onBack, onManage = callbacks.onManage)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scrollState)
                .testTag(KnowledgeTags.DETAIL)
        ) {
            DetailCover(summary = detail?.summary, trait = detail?.trait, ratio = detail?.ratio, callbacks = callbacks)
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
                    focusedSupplementId = focusedSupplementId,
                    audio = audio,
                    callbacks = callbacks,
                    edits = edits
                )
            }
        }
        SupplementBar(enabled = detail != null, onClick = callbacks.onAddSupplement)
    }
}

/**
 * 当前 Tab 的面板：三张面板都收同一组编辑回调；纪事另收筛选状态与定位目标。
 *
 * 卡与卡之间由这里的 [KnowledgeSpec.CARD_GAP] 分隔（原型 `.sectionWrap{gap:11px}`），
 * 所以「人物」「相处」直接把卡片作为本容器的直接子节点发射；「纪事」的段落间距各不相同
 * （工具栏下 12、日期头上下 12/10……），它把自己收成唯一的一个子节点，间距在它内部按原型给。
 */
@Composable
private fun DetailPanel(
    detail: PersonDetail,
    tab: KnowledgeTab,
    chatSearchQuery: String,
    selectedChatDay: String?,
    archivedCandidates: List<ReplyCandidate>,
    focusedSupplementId: String?,
    audio: @Composable (String, String?) -> Unit,
    callbacks: DetailCallbacks,
    edits: DetailEditCallbacks
) {
    val tone = LoveBrainDesignTokens.personPalette(detail.summary.paletteIndex)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = KnowledgeSpec.DETAIL_HORIZONTAL,
                end = KnowledgeSpec.DETAIL_HORIZONTAL,
                top = KnowledgeSpec.CONTENT_TOP,
                bottom = KnowledgeSpec.CONTENT_BOTTOM
            ),
        verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.CARD_GAP)
    ) {
        when (tab) {
            KnowledgeTab.PERSON -> PersonTab(detail = detail, tone = tone, edits = edits)
            KnowledgeTab.RELATE -> RelateTab(detail = detail, edits = edits)
            KnowledgeTab.RECORD -> Column {
                RecordTab(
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

/**
 * 底部通栏「补充互动」条（原型 `.suppbar` / `#supp-open`）：纸色底 + 1dp 顶线，按钮是白卡底，
 * 里头是 27dp 图标框 + 标题副标 + 麦克风 + 右箭头。整条固定在底部，不随内容滚动。
 */
@Composable
private fun SupplementBar(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.SUPP_BUTTON_RADIUS)
    val iconBox = RoundedCornerShape(KnowledgeSpec.SUPP_ICON_BOX_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.paper)
    ) {
        // 原型 `.suppbar{border-top:1px solid #ede2e2}`：条与上方滚动区之间的一根分隔线
        HorizontalRule()
        PressScaleBox(
            onClick = onClick,
            enabled = enabled,
            role = Role.Button,
            contentDescription = "补充互动",
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = KnowledgeSpec.SUPP_BAR_TOP, bottom = KnowledgeSpec.SUPP_BAR_BOTTOM, start = KnowledgeSpec.SUPP_BAR_HORIZONTAL, end = KnowledgeSpec.SUPP_BAR_HORIZONTAL)
                .clip(shape)
                .background(palette.card)
                .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
                .padding(horizontal = KnowledgeSpec.SUPP_BUTTON_PADDING_H, vertical = KnowledgeSpec.SUPP_BUTTON_PADDING_V)
                .testTag(KnowledgeTags.SUPPLEMENT_OPEN)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.SUPP_BUTTON_GAP)) {
                Box(
                    modifier = Modifier
                        .size(KnowledgeSpec.SUPP_ICON_BOX)
                        .clip(iconBox)
                        .background(palette.paper),
                    contentAlignment = Alignment.Center
                ) {
                    KnowledgeIcon(imageVector = LbIcons.Plus, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.SUPP_ICON))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("补充互动", style = KnowledgeText.SuppTitle, color = palette.dark, maxLines = 1)
                    Text(
                        text = "见面、电话、聊天之外的故事",
                        style = KnowledgeText.SuppNote,
                        color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = KnowledgeSpec.SUPP_NOTE_TOP)
                    )
                }
                KnowledgeIcon(imageVector = LbIcons.Mic, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.SUPP_TRAILING_ICON))
                KnowledgeIcon(imageVector = LbIcons.ChevronRight, tint = palette.accent, modifier = Modifier.size(KnowledgeSpec.SUPP_TRAILING_ICON))
            }
        }
    }
}
