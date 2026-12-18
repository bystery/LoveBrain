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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.home.HomeSpec as Spec

/**
 * 更改主题页：五个主题各一张可点卡 + 底部「聊天风格」设置区（日常/暧昧，仅切换 01_reply Prompt）。
 * 选择经 [HomeIntent.SelectTheme] / [HomeIntent.SelectChatStyle] 落库，高亮只认回流的
 * state.themeId / state.chatStyle，本页不自持选中态。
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
        Spacer(Modifier.height(Spacing.md))
        ChatStyleSection(current = state.chatStyle, onIntent = onIntent)
    }
}

/**
 * 聊天风格设置区：两枚互斥可点卡（日常为默认）。 Why 放本页：聊天风格是全局生成偏好，
 * 与主题同为「外观与个性化」设置，不新增二级页；高亮只认回流的 [current]，卡片不自持选中态。
 */
@Composable
private fun ChatStyleSection(current: ChatStyle, onIntent: (HomeIntent) -> Unit) {
    val currentLabel = stringResource(R.string.home7_theme_current)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text(
            text = stringResource(R.string.home7_chat_style_title),
            style = HomeText.Body.copy(fontWeight = FontWeight.SemiBold),
            color = LoveBrainTheme.colors.dark,
            modifier = Modifier.padding(top = Spec.THEME_OPTION_GAP)
        )
        Text(
            text = stringResource(R.string.home7_chat_style_desc),
            style = HomeText.Caption,
            color = Spec.cardSubText(LoveBrainTheme.colors),
            modifier = Modifier.padding(top = 2.dp)
        )
        ChatStyle.entries.forEach { style ->
            ChatStyleOption(
                style = style,
                isCurrent = style == current,
                currentLabel = currentLabel,
                onIntent = onIntent
            )
        }
    }
}

/** 单个聊天风格选项：与主题卡同一视觉语言（`.theme-option` 卡底 + 选中边框 + 「当前」胶囊）。 */
@Composable
private fun ChatStyleOption(
    style: ChatStyle,
    isCurrent: Boolean,
    currentLabel: String,
    onIntent: (HomeIntent) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.THEME_OPTION_RADIUS)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.SelectChatStyle(style)) },
        role = Role.RadioButton,
        haptic = !isCurrent,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = if (isCurrent) 0.73f else 0.64f))
            .border(1.dp, if (isCurrent) palette.accentDeep else LoveBrainGlass.BorderGlass, shape)
            .testTag(HomeTags.CHAT_STYLE_OPTION)
            .semantics {
                this[SemanticsProperties.Selected] = isCurrent
                if (isCurrent) this.contentDescription = "${style.displayName}，$currentLabel"
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spec.THEME_OPTION_PADDING),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spec.THEME_OPTION_GAP)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = style.displayName,
                    style = HomeText.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        if (style == ChatStyle.DAILY) R.string.home7_chat_style_daily
                        else R.string.home7_chat_style_flirt
                    ),
                    style = HomeText.Caption,
                    color = Spec.cardSubText(palette),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (isCurrent) {
                Pill(text = currentLabel, tone = TagTone.ACTIVE, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
    }
}

/**
 * 单个主题选项：`.swatch` 房间图色板 + 名称/描述 + 当前标签。
 * 色板图只回答「这个主题长什么样」，卡片底与选中边框取当前应用主题，所以本页不做任何调色板预览。
 */
@Composable
private fun ThemeOption(theme: ThemeId, isCurrent: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val currentLabel = stringResource(R.string.home7_theme_current)
    val shape = RoundedCornerShape(Spec.THEME_OPTION_RADIUS)
    val swatchShape = RoundedCornerShape(Spec.THEME_SWATCH_RADIUS)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.SelectTheme(theme)) },
        role = Role.RadioButton,
        // 切换到新主题时触发确认档轻震，重复点击当前主题不震动
        haptic = !isCurrent,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            // `.theme-option{background:#fff8f0a3;border:1px solid #fffcf4}`；`.selected{border-color:#b7848b;background:#fffaf4ba}`
            .background(palette.card.copy(alpha = if (isCurrent) 0.73f else 0.64f))
            .border(1.dp, if (isCurrent) palette.accentDeep else LoveBrainGlass.BorderGlass, shape)
            .testTag(HomeTags.THEME_OPTION)
            .semantics {
                this[SemanticsProperties.Selected] = isCurrent
                if (isCurrent) this.contentDescription = "${theme.displayName}，$currentLabel"
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spec.THEME_OPTION_PADDING),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spec.THEME_OPTION_GAP)
        ) {
            // `.swatch`：房间图 cover（`lb-v32` 用 !important 盖掉了原渐变），上面叠两枚半透明白瓦片
            Box(
                modifier = Modifier
                    .size(Spec.THEME_SWATCH_WIDTH, Spec.THEME_SWATCH_HEIGHT)
                    .clip(swatchShape)
                    .border(1.dp, LoveBrainGlass.BorderGlass, swatchShape)
            ) {
                AssetImage(assetPath = themeArtPath(theme, ThemeArtSlot.ROOM), modifier = Modifier.fillMaxSize())
                SwatchTile(offset = Spec.THEME_SWATCH_TILE_FIRST)
                SwatchTile(offset = Spec.THEME_SWATCH_TILE_SECOND)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = theme.displayName,
                    // `.theme-option b{font-size:13px}`
                    style = HomeText.Body.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(theme.descriptionRes()),
                    // `.theme-option small{font-size:10px;color:#9b7a79}`
                    style = HomeText.Caption,
                    color = Spec.cardSubText(palette),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (isCurrent) {
                Pill(text = currentLabel, tone = TagTone.ACTIVE, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }
    }
}

/** `.swatch i{width:34px;height:23px;border:1px solid #fff9;border-radius:7px;background:#ffffff45}`。 */
@Composable
private fun SwatchTile(offset: Pair<Dp, Dp>) {
    val shape = RoundedCornerShape(Spec.THEME_SWATCH_TILE_RADIUS)
    Box(
        modifier = Modifier
            .offset(x = offset.first, y = offset.second)
            .size(Spec.THEME_SWATCH_TILE_WIDTH, Spec.THEME_SWATCH_TILE_HEIGHT)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.27f))
            .border(1.dp, Color.White.copy(alpha = 0.60f), shape)
    )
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
