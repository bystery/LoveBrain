package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.shell.SHELL_CONSUMES_STATUS_BAR

/** 列表页对外的事件：全部由路由层翻译成 `KnowledgeIntent` 或抽屉开关。 */
data class KnowledgeListCallbacks(
    val onAddPerson: () -> Unit,
    val onOpenTransfer: () -> Unit,
    val onOpenPerson: (PersonId) -> Unit,
    val onManagePerson: (PersonId) -> Unit
)

/**
 * 知识库自己需要补的顶部安全区，口径与首页的 `homeTopInset`（`ui/home/HomeComponents.kt`）一致：
 * 壳层代吃状态栏期间恒为 0（否则叠成双重留白）；壳层撤掉那一步后自动变成真实状态栏高度。
 * 列表顶栏与详情顶栏都是纸色实底通顶，状态栏区域由页面自己的纸色底填充，图标用深色。
 */
@Composable
internal fun knowledgeTopInset(): Dp =
    if (SHELL_CONSUMES_STATUS_BAR) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/**
 * 人物列表（对齐原型 `02-list-view.js` 的 `render`）：
 * 顶栏恒在 → 置顶「特别关注（01）」沉浸大卡（无置顶自动隐藏）→「人物收藏」双列网格；空态给引导。
 *
 * 长按 500ms 出人物管理，短按进详情（见 [longPressCard]）。
 *
 * Why 顶栏放在网格之外：空态下「导入与导出」是唯一入口——首次装机、或人物全删之后的用户只能靠它恢复备份。
 * 顶栏若跟着网格一起不渲染，这批用户就没有任何办法导入。
 */
@Composable
fun KnowledgeListScreen(
    snapshot: KnowledgeSnapshot,
    callbacks: KnowledgeListCallbacks
) {
    val palette = LoveBrainTheme.colors
    val hero = snapshot.people.firstOrNull { it.id == snapshot.pinnedId }
    val others = snapshot.people.filterNot { it.id == snapshot.pinnedId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
            .testTag(KnowledgeTags.ROOT)
            // 状态栏安全区之下再留原型 `.main{padding:10px 13px 20px}` 的 10dp 顶距
            .padding(top = knowledgeTopInset() + KnowledgeSpec.PAGE_TOP)
    ) {
        LibraryHeader(
            onAddPerson = callbacks.onAddPerson,
            onOpenTransfer = callbacks.onOpenTransfer,
            modifier = Modifier.padding(horizontal = KnowledgeSpec.PAGE_HORIZONTAL)
        )
        if (snapshot.people.isEmpty()) {
            EmptyLibrary(modifier = Modifier.weight(1f), onAddPerson = callbacks.onAddPerson)
            return
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().testTag(KnowledgeTags.LIST),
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
                // key 带上人物 id：换置顶后这是一张新卡，而不是被复用的旧卡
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

/** 一张卡片 + 它的手势。短按进详情、长按出管理。 */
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
        modifier = Modifier
            .longPressCard(
                key = summary.id,
                onClick = { callbacks.onOpenPerson(summary.id) },
                onLongPress = { callbacks.onManagePerson(summary.id) }
            )
            .semantics { contentDescription = "${summary.name}，点击查看，长按管理" }
    )
}
