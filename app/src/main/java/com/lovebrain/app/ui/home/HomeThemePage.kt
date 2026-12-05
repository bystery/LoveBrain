package com.lovebrain.app.ui.home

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.ThemeId

/**
 * 更改主题页：五个主题各一张可点卡。选择经 [HomeIntent.SelectTheme] 落库，高亮只认回流的 state.themeId，本页不自持选中态。
 */
@Composable
fun HomeThemePage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    HomeSubPage(
        title = stringResource(R.string.home7_page_theme),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_theme_en)
    ) {
        HeroPanel(
            eyebrow = stringResource(R.string.home7_theme_hero_eyebrow),
            title = stringResource(R.string.home7_theme_hero_title),
            body = stringResource(R.string.home7_theme_hero_body),
            artPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS)
        )
        Spacer(Modifier.height(Spacing.md))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            ThemeId.entries.forEach { theme ->
                ThemeOption(theme = theme, isCurrent = theme == state.themeId, onIntent = onIntent)
            }
        }
    }
}

/**
 * 单个主题选项。色板预览的是「这个选项主题」的调色板，卡片底与普通边框取当前应用主题，两者不是同一个 palette，
 * 所以预览色只能从 [LoveBrainDesignTokens.palette] 取。
 */
@Composable
private fun ThemeOption(theme: ThemeId, isCurrent: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val preview = LoveBrainDesignTokens.palette(theme)
    val shape = RoundedCornerShape(12.dp)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.SelectTheme(theme)) },
        role = Role.RadioButton,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(if (isCurrent) 1.5.dp else 1.dp, if (isCurrent) preview.accent else palette.line, shape)
            .testTag(HomeTags.THEME_OPTION)
            .semantics { this[SemanticsProperties.Selected] = isCurrent }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp, 46.dp)
                    .clip(RoundedCornerShape(9.dp))
            ) {
                AssetImage(assetPath = themeArtPath(theme, ThemeArtSlot.ROOM), modifier = Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(preview.accent.copy(alpha = 0.55f), preview.paper.copy(alpha = 0.25f))
                            )
                        )
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = theme.displayName,
                    style = HomeText.Small.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(theme.descriptionRes()),
                    style = HomeText.Caption,
                    color = palette.textSecondary
                )
            }
            if (isCurrent) {
                Spacer(Modifier.width(Spacing.sm))
                Pill(text = stringResource(R.string.home7_theme_current), tone = TagTone.ACTIVE)
            }
        }
    }
}

/** Why: 文案只走资源，主题到描述资源的映射全仓只许有这一处。 */
private fun ThemeId.descriptionRes(): Int =
    when (this) {
        ThemeId.ROSE -> R.string.home7_theme_desc_rose
        ThemeId.CHAMPAGNE -> R.string.home7_theme_desc_champagne
        ThemeId.LILAC -> R.string.home7_theme_desc_lilac
        ThemeId.BLUE -> R.string.home7_theme_desc_blue
        ThemeId.GREEN -> R.string.home7_theme_desc_green
    }
