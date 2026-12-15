package com.lovebrain.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.InspirationItem
import com.lovebrain.app.model.InspirationTab
import com.lovebrain.app.ui.home.HomeSpec as Spec

/** 今日灵感：当前条目、收藏集与 Tab 全在 [HomeUiState]，本页只渲染并转发意图。 */
@Composable
fun HomeInspirationPage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val current = state.inspiration.items.firstOrNull { it.id == state.inspiration.currentId }
    HomeSubPage(
        title = stringResource(R.string.home7_page_inspiration),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_inspiration_en)
    ) {
        HomeSegmentTabs(
            options = InspirationTab.entries,
            selected = state.inspirationTab,
            label = { tab ->
                stringResource(
                    when (tab) {
                        InspirationTab.TODAY -> R.string.home7_inspiration_tab_today
                        InspirationTab.SAVED -> R.string.home7_inspiration_tab_saved
                    }
                )
            },
            onSelect = { onIntent(HomeIntent.SelectInspirationTab(it)) },
            modifier = Modifier.padding(bottom = Spec.SEG_BUTTON_BOTTOM)
        )
        when (state.inspirationTab) {
            InspirationTab.TODAY -> TodayInspiration(
                item = current,
                savedIds = state.inspiration.savedIds,
                artPath = themeArtPath(state.themeId, ThemeArtSlot.COFFEE),
                onIntent = onIntent
            )
            InspirationTab.SAVED -> SavedInspirationList(
                saved = state.inspiration.items.filter { it.id in state.inspiration.savedIds },
                onIntent = onIntent
            )
        }
    }
}

@Composable
private fun TodayInspiration(item: InspirationItem?, savedIds: Set<String>, artPath: String, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    // 没有当前条目就只留卡壳：不渲染按钮，免得对空气派发「换一条 / 收藏」
    if (item == null) {
        QuoteCard(artPath = null) {
            Text(stringResource(R.string.home7_inspiration_empty), style = HomeText.Body, color = palette.textSecondary)
        }
        return
    }
    QuoteCard(artPath = artPath) {
        // 阶段2 换一条动效：引语按 id 切换，旧条淡出上移、新条淡入下移，时长取 Motion 的组件/退出档。
        AnimatedContent(
            targetState = item,
            contentKey = { it.id },
            transitionSpec = {
                val enter = fadeIn(tween(LoveBrainMotion.COMPONENT_MS, easing = LoveBrainMotion.StandardEasing)) +
                    slideInVertically(tween(LoveBrainMotion.COMPONENT_MS, easing = LoveBrainMotion.StandardEasing)) { it / 8 }
                val exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) +
                    slideOutVertically(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) { -it / 8 }
                (enter togetherWith exit).using(null)
            },
            label = "inspiration switch"
        ) { shown ->
            Column {
                Text(text = "“", style = HomeText.QuoteMark, color = palette.accent.copy(alpha = 0.47f), modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = shown.quote,
                    style = HomeText.Quote.copy(fontSize = 21.sp, lineHeight = 35.sp),
                    color = Spec.stateText(palette),
                    modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)
                )
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SecondaryButton(
            text = stringResource(R.string.home7_inspiration_next),
            onClick = { onIntent(HomeIntent.NextInspiration) },
            icon = LbIcons.Refresh,
            modifier = Modifier.weight(1f)
        )
        val isSaved = item.id in savedIds
        SecondaryButton(
            text = stringResource(if (isSaved) R.string.home7_inspiration_saved_state else R.string.home7_inspiration_save),
            onClick = { onIntent(HomeIntent.ToggleInspirationFavorite(item.id)) },
            icon = LbIcons.Star,
            haptic = true,
            modifier = Modifier.weight(1f)
        )
    }
    SectionTitle(
        title = stringResource(R.string.home7_inspiration_about),
        note = stringResource(R.string.home7_inspiration_about_en)
    )
    ReflectionCard(note = item.note)
}

/** 引语卡：右下角咖啡图径向羽化垫底，引号与引语压在上层；底部 72dp 留给咖啡图。 */
@Composable
private fun QuoteCard(artPath: String?, content: @Composable ColumnScope.() -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Spec.QUOTE_MIN_HEIGHT)
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
    ) {
        if (artPath != null) {
            AssetImage(
                assetPath = artPath,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 5.dp, y = 5.dp)
                    .fillMaxWidth(0.76f)
                    .height(105.dp)
                    .feather { size ->
                        Brush.radialGradient(
                            0.24f to Color.Black,
                            0.73f to Color.Transparent,
                            center = Offset(size.width * 0.65f, size.height * 0.60f),
                            radius = size.maxDimension * 0.73f
                        )
                    }
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(
                start = Spec.QUOTE_PADDING_H,
                end = Spec.QUOTE_PADDING_H,
                top = Spec.QUOTE_PADDING_TOP,
                bottom = Spec.QUOTE_PADDING_BOTTOM
            ),
            content = content
        )
    }
}

/** 小练习：标题与正文卡片。 */
@Composable
private fun ReflectionCard(note: String) {
    val palette = LoveBrainTheme.colors
    SubCard {
        Text(stringResource(R.string.home7_inspiration_exercise), style = HomeText.CardTitle, color = Spec.stateText(palette))
        Spacer(Modifier.height(6.dp))
        Text(note, style = HomeText.Body, color = Spec.stateText(palette))
    }
}

@Composable
private fun SavedInspirationList(saved: List<InspirationItem>, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    SectionTitle(
        title = stringResource(R.string.home7_inspiration_mine),
        note = stringResource(R.string.home7_inspiration_mine_count, saved.size)
    )
    if (saved.isEmpty()) {
        Text(
            text = stringResource(R.string.home7_inspiration_empty),
            style = HomeText.Small,
            color = Spec.subText(palette),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp)
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spec.ROW_BOTTOM)) {
        saved.forEach { item ->
            SavedQuoteCard(
                quote = item.quote,
                // 选中这一条并回到今日页，说明与取消收藏都在那一页
                onClick = { onIntent(HomeIntent.SelectInspiration(item.id)) }
            )
        }
    }
}

/** 收藏夹里的一行：引语在左、线框箭头在右，整行都是热区。 */
@Composable
private fun SavedQuoteCard(quote: String, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    // 内边距放在内容上而不是可点链上：整张卡连同边距都是热区
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape),
        centerContent = {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spec.ROW_PADDING_H, vertical = Spec.ROW_PADDING_V),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(quote, style = HomeText.PageTitle.copy(fontSize = 15.sp, lineHeight = 24.sp), color = Spec.stateText(palette), modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Spec.ROW_GAP))
                HomeIcon(LbIcons.ChevronRight, tint = palette.action, modifier = Modifier.size(Spec.ROW_ARROW))
            }
        }
    )
}
