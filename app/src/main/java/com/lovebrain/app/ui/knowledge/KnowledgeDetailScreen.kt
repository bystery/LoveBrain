package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonSummary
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

    Box(modifier = Modifier.fillMaxSize().background(palette.paper)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .testTag(KnowledgeTags.DETAIL)
        ) {
            DetailCover(summary = detail?.summary, trait = detail?.trait, ratio = detail?.ratio, callbacks = callbacks)

            TabRail(selected = tab, onSelect = callbacks.onSelectTab)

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
                        onAddSupplement = callbacks.onAddSupplement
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

/** 沉浸封面：立绘或照片铺底 + 渐变 + 阶段胶囊 + 姓名与摘要 + 能量环 + 双展牌。 */
@Composable
private fun DetailCover(
    summary: PersonSummary?,
    trait: String?,
    ratio: Int?,
    callbacks: DetailCallbacks
) {
    val palette = LoveBrainTheme.colors
    val tone: PersonPalette = LoveBrainDesignTokens.personPalette(summary?.paletteIndex ?: 0)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .background(tone.bg)
            .testTag(KnowledgeTags.COVER)
    ) {
        if (summary != null) {
            PersonPortrait(
                avatarIndex = summary.avatarIndex,
                photoFileName = summary.photoPath,
                modifier = Modifier.fillMaxSize(),
                maxEdgePx = 1080
            )
        }
        // 自下而上的暗渐变，保证白字在任何立绘上都可读
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f)
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(label = "返回知识库", onClick = callbacks.onBack) { BackGlyph(color = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("人物志", style = KnowledgeText.Small, color = Color.White.copy(alpha = 0.9f))
            Spacer(Modifier.weight(1f))
            IconButton(label = "人物管理", onClick = callbacks.onManage) { MoreGlyph() }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        summary?.name ?: "人物详情",
                        style = KnowledgeText.HeroName,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        trait?.takeIf { it.isNotBlank() } ?: "慢慢认识 TA",
                        style = KnowledgeText.Caption,
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // ratio 为 null 时环内自己显「待积累」，页面层不重复判断
                EnergyRing(ratio = ratio, tint = tone.light)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        summary?.phase?.wireValue ?: "待了解",
                        style = KnowledgeText.Caption,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.2f))
                            .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    // scores 为 null 时雷达自己显「待分析」，不用 0 假装有值
                    RadarChart(
                        scores = summary?.scores,
                        tint = tone.light,
                        modifier = Modifier.size(116.dp),
                        showLabels = true,
                        labelColor = Color.White
                    )
                }
                AssetBadge(kindText = "MBTI", value = summary?.mbti, detailText = summary?.mbti?.let { KnowledgeCatalog.find(CatalogKind.MBTI, it)?.title }, onClick = callbacks.onPickMbti, tag = KnowledgeTags.MBTI_BADGE)
                AssetBadge(kindText = "星座", value = summary?.zodiac, detailText = summary?.zodiac?.let { KnowledgeCatalog.find(CatalogKind.ZODIAC, it)?.note }, onClick = callbacks.onPickZodiac, tag = KnowledgeTags.ZODIAC_BADGE)
            }
        }
    }
}

/** MBTI / 星座展牌：图 + 值 + 一行小注，点击打开图鉴选择器。 */
@Composable
private fun AssetBadge(kindText: String, value: String?, detailText: String?, onClick: () -> Unit, tag: String) {
    PressScaleBox(
        onClick = onClick,
        modifier = Modifier
            .width(96.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(Spacing.sm)
            .testTag(tag)
            .semantics { contentDescription = "选择$kindText" }
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val entry = if (value == null) null else KnowledgeCatalog.entries(
                if (kindText == "MBTI") CatalogKind.MBTI else CatalogKind.ZODIAC
            ).firstOrNull { it.value == value }
            if (entry != null) {
                KnowledgeAssetImage(assetPath = entry.assetPath, modifier = Modifier.size(44.dp))
            }
            Text(value ?: kindText, style = KnowledgeText.CardTitle, color = Color.White, maxLines = 1)
            Text(detailText ?: "待填写", style = KnowledgeText.Tiny, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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

/** 右上角「⋯」字形。 */
@Composable
private fun MoreGlyph() {
    Canvas(Modifier.size(16.dp)) {
        val c = Color.White
        listOf(0.2f, 0.5f, 0.8f).forEach { fraction ->
            drawCircle(c, radius = 1.6f, center = Offset(size.width * fraction, size.height / 2f))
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
