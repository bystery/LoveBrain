package com.lovebrain.app.ui.home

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonSummary

@Composable
internal fun CoverSection(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(255.dp)
    ) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.ROOM),
            modifier = Modifier.fillMaxSize()
        )
        // 左侧压暗层：封面图随主题换，白字可读性不能依赖图片本身
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to palette.dark.copy(alpha = 0.85f),
                        0.34f to palette.dark.copy(alpha = 0.6f),
                        0.78f to Color.Transparent
                    )
                )
        )
        CoverBrandRow(onIntent = onIntent)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = Spacing.lg, top = 105.dp)
        ) {
            PersonPill(person = ResolveContext.person(state.knowledge, state.personId), onIntent = onIntent)
            Spacer(Modifier.height(9.dp))
            Text(
                text = stringResource(R.string.home7_cover_subtitle),
                style = HomeText.Caption.copy(letterSpacing = 2.sp),
                color = Color.White.copy(alpha = 0.85f)
            )
        }
        Text(
            text = "Vol. 01 / DEC.",
            style = HomeText.Tiny.copy(fontFamily = HomeText.Eyebrow.fontFamily, fontStyle = FontStyle.Italic),
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 15.dp, bottom = 40.dp)
        )
    }
}

@Composable
private fun CoverBrandRow(onIntent: (HomeIntent) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, top = 46.dp, end = Spacing.lg),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Love", style = HomeText.BrandName.copy(fontStyle = FontStyle.Italic), color = Color.White)
            Text("Brain.", style = HomeText.BrandName, color = Color.White)
        }
        IconButton(
            label = stringResource(R.string.home7_change_theme),
            onClick = { onIntent(HomeIntent.Open(HomePage.THEME)) },
            modifier = Modifier
                .testTag(HomeTags.THEME_BUTTON)
                .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
            icon = { PaletteGlyph() }
        )
    }
}

@Composable
private fun PersonPill(person: PersonSummary?, onIntent: (HomeIntent) -> Unit) {
    val personLabel = person?.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home7_no_person)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.Open(HomePage.RECENT_PEOPLE)) },
        role = Role.Button,
        modifier = Modifier
            .testTag(HomeTags.PERSON_PILL)
            .clip(RoundedCornerShape(20.dp))
            .background(LoveBrainTheme.colors.dark.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .height(37.dp)
            .padding(start = 7.dp, end = 14.dp)
            .semantics { contentDescription = personLabel }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(23.dp)
                    .clip(CircleShape)
                    .border(1.8.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                DownChevronGlyph()
            }
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = personLabel,
                style = HomeText.Small.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp)
            )
        }
    }
}

// ───────────────────────── 自绘字形 ─────────────────────────

/** 主题按钮的调色图标：四色小方块。 */
@Composable
private fun PaletteGlyph() {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = Modifier.size(17.dp)) {
        val cell = (size.width - 1.5f) / 2f
        val tint = listOf(palette.accent, palette.wall, palette.soft, palette.dark)
        tint.forEachIndexed { index, color ->
            val x = (index % 2) * (cell + 1.5f)
            val y = (index / 2) * (cell + 1.5f)
            drawRoundRect(color, topLeft = Offset(x, y), size = Size(cell, cell), cornerRadius = CornerRadius(2.5f, 2.5f))
        }
    }
}

@Composable
private fun DownChevronGlyph() {
    Canvas(modifier = Modifier.size(10.dp)) {
        val mid = size.height - 3.5f
        drawLine(Color.White, Offset(2f, 3.5f), Offset(size.width / 2f, mid), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(size.width / 2f, mid), Offset(size.width - 2f, 3.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}
