package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import kotlinx.coroutines.CoroutineScope

/** 列表页对外的事件：全部由路由层翻译成 `KnowledgeIntent` 或抽屉开关。 */
data class KnowledgeListCallbacks(
    val onAddPerson: () -> Unit,
    val onOpenTransfer: () -> Unit,
    val onOpenPerson: (PersonId) -> Unit,
    val onManagePerson: (PersonId) -> Unit
)

/**
 * 人物列表（对齐原型 `02-list-view.js` 的 `render`）：
 * 顶栏恒在 → 置顶「特别关注（01）」沉浸大卡（无置顶自动隐藏）→「人物收藏」双列网格；空态给引导卡。
 *
 * 长按 500ms 出人物管理，短按进详情。手势作用域由 [gestureScope] 传入（见 [longPressCard] 的说明）。
 *
 * Why 顶栏放在网格之外：空态下「导入与导出」是唯一入口——首次装机、或人物全删之后的用户只能靠它恢复备份。
 * 顶栏若跟着网格一起不渲染，这批用户就没有任何办法导入。
 */
@Composable
fun KnowledgeListScreen(
    snapshot: KnowledgeSnapshot,
    gestureScope: CoroutineScope,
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
            .padding(horizontal = Spacing.md)
    ) {
        LibraryHeader(onAddPerson = callbacks.onAddPerson, onOpenTransfer = callbacks.onOpenTransfer)
        if (snapshot.people.isEmpty()) {
            EmptyLibrary(modifier = Modifier.weight(1f), onAddPerson = callbacks.onAddPerson)
            return
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(KnowledgeTags.LIST),
            contentPadding = PaddingValues(top = Spacing.sm, bottom = Spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            if (hero != null) {
                item(span = { GridItemSpan(2) }, key = "hero-section") { SectionLabel(title = "特别关注", count = "01") }
                item(span = { GridItemSpan(2) }, key = "hero") {
                    PersonCardSlot(summary = hero, size = PersonCardSize.HERO, pinned = true, gestureScope = gestureScope, callbacks = callbacks)
                }
            }
            if (others.isNotEmpty()) {
                item(span = { GridItemSpan(2) }, key = "others-section") { SectionLabel(title = "人物收藏", count = others.size.toString().padStart(2, '0')) }
                items(others, key = { "person-${it.id.value}" }) { person ->
                    PersonCardSlot(summary = person, size = PersonCardSize.GRID, pinned = false, gestureScope = gestureScope, callbacks = callbacks)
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
    gestureScope: CoroutineScope,
    callbacks: KnowledgeListCallbacks
) {
    PersonCard(
        summary = summary,
        size = size,
        pinned = pinned,
        modifier = Modifier
            .longPressCard(
                gestureScope = gestureScope,
                onClick = { callbacks.onOpenPerson(summary.id) },
                onLongPress = { callbacks.onManagePerson(summary.id) }
            )
            .semantics { contentDescription = "${summary.name}，点击查看，长按管理" }
    )
}

@Composable
private fun LibraryHeader(onAddPerson: () -> Unit, onOpenTransfer: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "MY PRIVATE ALBUM", style = KnowledgeText.Eyebrow, color = palette.accent)
            Text(text = "我的人物志", style = KnowledgeText.Heading, color = palette.dark)
        }
        HeaderIconButton(label = "导入与导出", tag = KnowledgeTags.OPEN_TRANSFER, onClick = onOpenTransfer) { TransferGlyph() }
        Spacer(Modifier.size(Spacing.sm))
        HeaderIconButton(label = "新建人物", tag = KnowledgeTags.ADD_PERSON, onClick = onAddPerson) { PlusGlyph() }
    }
}

/** 圆形页头钮（原型 `.header-actions .add`）。 */
@Composable
private fun HeaderIconButton(label: String, tag: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = Modifier
            .size(37.dp)
            .clip(CircleShape)
            .background(palette.soft)
            .testTag(tag)
            .semantics { contentDescription = label }
    ) { icon() }
}

@Composable
private fun SectionLabel(title: String, count: String) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = KnowledgeText.SectionTitle, color = palette.dark)
        Text(count, style = KnowledgeText.Eyebrow, color = palette.textSecondary)
    }
}

/** 空态引导卡（原型 `.empty-state`）。 */
@Composable
private fun EmptyLibrary(modifier: Modifier = Modifier, onAddPerson: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(KnowledgeTags.EMPTY_STATE)
            .padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(palette.soft),
            contentAlignment = Alignment.Center
        ) { PersonGlyph() }
        Spacer(Modifier.height(Spacing.lg))
        Text("从认识一个人开始", style = KnowledgeText.HeroName, color = palette.dark)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            "把想了解的人收藏在这里。\n每一次聊天，都让档案慢慢丰富。",
            style = KnowledgeText.Body,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(Spacing.xl))
        PrimaryButton(
            text = "添加第一个人物",
            onClick = onAddPerson,
            modifier = Modifier.testTag(KnowledgeTags.EMPTY_ADD_PERSON)
        )
    }
}

@Composable
private fun PlusGlyph() {
    val c = LoveBrainTheme.colors.dark
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        drawLine(c, Offset(w * 0.2f, h * 0.5f), Offset(w * 0.8f, h * 0.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(c, Offset(w * 0.5f, h * 0.2f), Offset(w * 0.5f, h * 0.8f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}

@Composable
private fun TransferGlyph() {
    val c = LoveBrainTheme.colors.dark
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        // 上箭头（导出）
        drawLine(c, Offset(w * 0.35f, h * 0.78f), Offset(w * 0.35f, h * 0.22f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(c, Offset(w * 0.18f, h * 0.4f), Offset(w * 0.35f, h * 0.22f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(c, Offset(w * 0.52f, h * 0.4f), Offset(w * 0.35f, h * 0.22f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        // 下箭头（导入）
        drawLine(c, Offset(w * 0.65f, h * 0.22f), Offset(w * 0.65f, h * 0.78f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(c, Offset(w * 0.48f, h * 0.6f), Offset(w * 0.65f, h * 0.78f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(c, Offset(w * 0.82f, h * 0.6f), Offset(w * 0.65f, h * 0.78f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}

@Composable
private fun PersonGlyph() {
    val c = LoveBrainTheme.colors.accent
    Canvas(Modifier.size(40.dp)) {
        val w = size.width
        val h = size.height
        drawCircle(c, radius = w * 0.17f, center = Offset(w * 0.5f, h * 0.33f), style = Stroke(2f))
        drawArc(
            color = c,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            style = Stroke(2f),
            topLeft = Offset(w * 0.2f, h * 0.55f),
            size = Size(w * 0.6f, h * 0.7f)
        )
    }
}
