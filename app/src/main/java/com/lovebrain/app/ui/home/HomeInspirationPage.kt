package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.InspirationItem
import com.lovebrain.app.model.InspirationTab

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
            onSelect = { onIntent(HomeIntent.SelectInspirationTab(it)) }
        )
        Spacer(Modifier.height(Spacing.md))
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
private fun TodayInspiration(
    item: InspirationItem?,
    savedIds: Set<String>,
    artPath: String,
    onIntent: (HomeIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    // 没有当前条目就只留卡壳：不渲染按钮，免得对空气派发「换一条 / 收藏」
    if (item == null) {
        QuoteCard(artPath = null) {
            Text(stringResource(R.string.home7_inspiration_empty), style = HomeText.Body, color = palette.textSecondary)
        }
        return
    }
    QuoteCard(artPath = artPath) {
        // U+201C 是标点而非文案，资源表里没有它的 key；写码位转义，免得被编辑器的智能引号换成形近字符
        Text(
            text = "\u201C",
            style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 48.sp, fontWeight = FontWeight.Medium),
            color = palette.accent.copy(alpha = 0.5f)
        )
        Text(text = item.quote, style = HomeText.Quote, color = palette.dark)
    }
    Spacer(Modifier.height(Spacing.sm))
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        SecondaryButton(
            text = stringResource(R.string.home7_inspiration_next),
            onClick = { onIntent(HomeIntent.NextInspiration) }
        )
        if (item.id in savedIds) {
            SecondaryButton(
                text = stringResource(R.string.home7_inspiration_saved_state),
                onClick = { onIntent(HomeIntent.ToggleInspirationFavorite(item.id)) }
            )
        } else {
            PrimaryButton(
                text = stringResource(R.string.home7_inspiration_save),
                onClick = { onIntent(HomeIntent.ToggleInspirationFavorite(item.id)) }
            )
        }
    }
    Spacer(Modifier.height(Spacing.md))
    SectionTitle(
        title = stringResource(R.string.home7_inspiration_about),
        note = stringResource(R.string.home7_inspiration_about_en)
    )
    Spacer(Modifier.height(Spacing.xs))
    ReflectionCard(note = item.note)
}

/** 引语卡：装饰图先声明并贴死右下角（不进 18dp 内边距），文字层后声明，所以压在图上。 */
@Composable
private fun QuoteCard(artPath: String?, content: @Composable () -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 200.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(palette.soft)
    ) {
        if (artPath != null) {
            AssetImage(
                assetPath = artPath,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(0.76f)
                    .height(105.dp)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun ReflectionCard(note: String) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .padding(13.dp)
    ) {
        Text(stringResource(R.string.home7_inspiration_exercise), style = HomeText.SectionTitle, color = palette.dark)
        Spacer(Modifier.height(Spacing.xs))
        Text(note, style = HomeText.Body, color = palette.dark)
    }
}

@Composable
private fun SavedInspirationList(saved: List<InspirationItem>, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    SectionTitle(
        title = stringResource(R.string.home7_inspiration_mine),
        note = stringResource(R.string.home7_inspiration_mine_count, saved.size)
    )
    Spacer(Modifier.height(Spacing.xs))
    if (saved.isEmpty()) {
        Text(stringResource(R.string.home7_inspiration_empty), style = HomeText.Body, color = palette.textSecondary)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        saved.forEach { item ->
            SavedQuoteCard(
                quote = item.quote,
                // 原型 choose-quote：选中这一条并回到今日页，说明与取消收藏都在那一页
                onClick = { onIntent(HomeIntent.SelectInspiration(item.id)) }
            )
        }
    }
}

/** 收藏夹里的一行（原型 `.drow`）：引语在左、进入箭头在右，整行都是热区。 */
@Composable
private fun SavedQuoteCard(quote: String, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(15.dp)
    // 内边距放在内容上而不是可点链上：整张卡连同边距都是热区
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.line, shape),
        centerContent = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(quote, style = HomeText.SectionTitle, color = palette.dark, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Spacing.sm))
                // BackGlyph 画的是「‹」；水平镜像即「›」，不另写一份字形
                BackGlyph(modifier = Modifier.scale(scaleX = -1f, scaleY = 1f))
            }
        }
    )
}
