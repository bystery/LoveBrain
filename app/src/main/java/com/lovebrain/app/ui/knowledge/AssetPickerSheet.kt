package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.knowledge.CatalogKind

/**
 * 图鉴选择器：16 型 MBTI（按四大分组）或 12 星座（按黄道序），带「未填写」清空项。
 *
 * 选值语义是**即时生效**的：点一张即回调 [onPick] 并由调用方决定去留——它只在编辑抽屉内使用，
 * 选中值直接回写草稿，所以不存在「选了没地方落地」的空回调。
 * `LazyVerticalGrid` 自带滚动，不嵌套在抽屉的可滚动正文里（嵌套滚动会抢手势）。
 */
@Composable
fun AssetPickerSheet(
    kind: CatalogKind,
    selected: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val palette = LoveBrainTheme.colors
    val entries = KnowledgeCatalog.entries(kind)

    // 自带遮罩：叠在编辑抽屉之上，点空白处关闭；遮罩自己接住触摸，不穿透到下层抽屉
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
    ) {
    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp))
            .background(palette.paper)
            // 吞掉落在面板自身的点击，绝不下传到遮罩
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .testTag(KnowledgeTags.ASSET_PICKER)
            .navigationBarsPadding()
            .padding(Spacing.lg)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (kind == CatalogKind.MBTI) "选择人格" else "选择星座",
                    style = KnowledgeText.PageTitle,
                    color = palette.dark
                )
                Text("点击图标即刻应用", style = KnowledgeText.Caption, color = palette.textSecondary)
            }
            IconButton(label = "关闭图鉴", onClick = onDismiss) { CloseGlyph() }
        }
        Spacer(Modifier.height(Spacing.sm))

        Chip(text = "未填写", selected = selected == null, onClick = { onPick(null) }, modifier = Modifier.padding(bottom = Spacing.sm))

        // 抽屉正文本身可滚动，这里用固定高度 + 自带滚动的网格，两层滚动区不嵌套
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            items(entries, key = { it.value }) { entry ->
                val isSelected = entry.value == selected
                PressScaleBox(
                    onClick = { onPick(entry.value) },
                    modifier = Modifier
                        .testTag("${KnowledgeTags.ASSET_OPTION}${entry.value}")
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (isSelected) palette.accent.copy(alpha = 0.14f) else palette.card)
                        .border(
                            1.dp,
                            if (isSelected) palette.accent else palette.line,
                            RoundedCornerShape(13.dp)
                        )
                        .padding(Spacing.sm)
                        .semantics { contentDescription = "${entry.title} ${entry.value}" }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        KnowledgeAssetImage(assetPath = entry.assetPath, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(Spacing.xs))
                        Text(
                            if (kind == CatalogKind.MBTI) entry.value else entry.title,
                            style = KnowledgeText.CardTitle,
                            color = if (isSelected) palette.accent else palette.dark,
                            maxLines = 1
                        )
                        Text(
                            entry.title.take(4),
                            style = KnowledgeText.Tiny,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
    }
}
