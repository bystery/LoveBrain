package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary

/** 列表页对外的事件：全部由路由层翻译成 `KnowledgeIntent` 或抽屉开关。 */
data class KnowledgeListCallbacks(
    val onAddPerson: () -> Unit,
    val onOpenTransfer: () -> Unit,
    val onOpenPerson: (PersonId) -> Unit,
    val onManagePerson: (PersonId) -> Unit
)

/**
 * 知识库自己需要补的顶部安全区，口径与首页的 `homeTopInset` 一致。
 */
@Composable
internal fun knowledgeTopInset(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/**
 * 人物列表：
 * 顶栏恒在 → 置顶「特别关注（01）」沉浸大卡（无置顶自动隐藏）→「人物收藏」双列网格；空态给引导。
 * 支持大屏宽度约束、长按 500ms 触觉反馈管理及卡片右上角显式管理入口。
 */
@Composable
fun KnowledgeListScreen(
    snapshot: KnowledgeSnapshot,
    callbacks: KnowledgeListCallbacks
) {
    val palette = LoveBrainTheme.colors
    val hero = snapshot.people.firstOrNull { it.id == snapshot.pinnedId }
    val others = snapshot.people.filterNot { it.id == snapshot.pinnedId }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
            .testTag(KnowledgeTags.ROOT),
        contentAlignment = Alignment.TopCenter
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
            modifier = Modifier
                .widthIn(max = KnowledgeSpec.CONTENT_MAX_WIDTH)
                .fillMaxSize()
                .padding(top = knowledgeTopInset() + KnowledgeSpec.PAGE_TOP)
        ) {
            LibraryHeader(
                onAddPerson = callbacks.onAddPerson,
                onOpenTransfer = callbacks.onOpenTransfer,
                modifier = Modifier.padding(horizontal = KnowledgeSpec.PAGE_HORIZONTAL)
            )
            if (snapshot.people.isEmpty()) {
                EmptyLibrary(modifier = Modifier.weight(1f), onAddPerson = callbacks.onAddPerson)
                return@Column
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f).testTag(KnowledgeTags.LIST),
                contentPadding = PaddingValues(
                    start = KnowledgeSpec.PAGE_HORIZONTAL,
                    end = KnowledgeSpec.PAGE_HORIZONTAL,
                    bottom = KnowledgeSpec.PAGE_BOTTOM
                ),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.GRID_GAP),
                verticalArrangement = Arrangement.spacedBy(KnowledgeSpec.GRID_GAP)
            ) {
                if (hero != null) {
                    item(span = { GridItemSpan(2) }, key = "hero-section") { SectionLabel(title = "特别关注", count = "01") }
                    item(span = { GridItemSpan(2) }, key = "hero-${hero.id.value}") {
                        PersonCardSlot(summary = hero, size = PersonCardSize.HERO, pinned = true, callbacks = callbacks)
                    }
                }
                if (others.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }, key = "others-section") {
                        val top = if (hero != null) KnowledgeSpec.SECTION_OTHER_TOP else 0.dp
                        SectionLabel(title = "人物收藏", count = others.size.toString().padStart(2, '0'), modifier = Modifier.padding(top = top))
                    }
                    items(others, key = { "person-${it.id.value}" }) { person ->
                        PersonCardSlot(summary = person, size = PersonCardSize.GRID, pinned = false, callbacks = callbacks)
                    }
                }
            }
        }
    }
}

/** 一张卡片 + 它的手势。短按进详情、长按或点右上角管理钮出管理。 */
@Composable
private fun PersonCardSlot(
    summary: PersonSummary,
    size: PersonCardSize,
    pinned: Boolean,
    callbacks: KnowledgeListCallbacks
) {
    PersonCard(
        summary = summary,
        size = size,
        pinned = pinned,
        onManage = { callbacks.onManagePerson(summary.id) },
        modifier = Modifier
            .longPressCard(
                key = summary.id,
                onClick = { callbacks.onOpenPerson(summary.id) },
                onLongPress = { callbacks.onManagePerson(summary.id) }
            )
            .semantics { contentDescription = "${summary.name}，点击查看，长按管理" }
    )
}
