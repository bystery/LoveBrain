package com.lovebrain.app.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.model.ThemeId

/** Phase 7.8 全局 8 色槽（来自 DesignTokens.generated.kt / themes.json，禁止动态取色覆盖） */
@Immutable
data class LoveBrainPalette(
    val accent: Color,
    val dark: Color,
    val paper: Color,
    val soft: Color,
    val line: Color,
    val wall: Color,
    val card: Color,
    val bg: Color
) {
    val textPrimary: Color get() = dark
    val textSecondary: Color get() = dark.copy(alpha = 0.72f)
    val textHint: Color get() = dark.copy(alpha = 0.45f)
    val error: Color get() = Color(0xFFB94A48)
    val success: Color get() = Color(0xFF3E7A55)
    val warning: Color get() = Color(0xFFC08435)
    val disabledBg: Color get() = soft.copy(alpha = 0.55f)
}

/** 6 套人物独立配色（来自 src/core/person-palettes.json） */
@Immutable
data class PersonPalette(
    val index: Int,
    val name: String,
    val tone: Color,
    val light: Color,
    val ink: Color,
    val bg: Color,
    val bg2: Color,
    val shirt: Color
)

object LoveBrainDesignTokens {
    fun palette(theme: ThemeId): LoveBrainPalette = when (theme) {
        ThemeId.ROSE -> LoveBrainPalette(
            accent = Color(0xFF96617F),
            dark = Color(0xFF59404F),
            paper = Color(0xFFFCF8F5),
            soft = Color(0xFFF4E9EE),
            line = Color(0xFFE9DFDD),
            wall = Color(0xFFEFD8D4),
            card = Color(0xFFFFFDFA),
            bg = Color(0xFFEAE6E8)
        )
        ThemeId.CHAMPAGNE -> LoveBrainPalette(
            accent = Color(0xFF90704B),
            dark = Color(0xFF584431),
            paper = Color(0xFFFAF6EB),
            soft = Color(0xFFF0E5D0),
            line = Color(0xFFE7D9C3),
            wall = Color(0xFFEEE0C8),
            card = Color(0xFFFFFDF7),
            bg = Color(0xFFEBE5DB)
        )
        ThemeId.LILAC -> LoveBrainPalette(
            accent = Color(0xFF856B9C),
            dark = Color(0xFF4F405F),
            paper = Color(0xFFF8F5FA),
            soft = Color(0xFFEEE7F5),
            line = Color(0xFFE3D9E9),
            wall = Color(0xFFE8DEEE),
            card = Color(0xFFFEFCFF),
            bg = Color(0xFFE7E2EB)
        )
        ThemeId.BLUE -> LoveBrainPalette(
            accent = Color(0xFF52798E),
            dark = Color(0xFF344F60),
            paper = Color(0xFFF4F8FA),
            soft = Color(0xFFE4EDF1),
            line = Color(0xFFD6E3E8),
            wall = Color(0xFFD9E7ED),
            card = Color(0xFFFBFEFF),
            bg = Color(0xFFDFE8EB)
        )
        ThemeId.GREEN -> LoveBrainPalette(
            accent = Color(0xFF65805D),
            dark = Color(0xFF40563C),
            paper = Color(0xFFF6F8F1),
            soft = Color(0xFFE7EDDF),
            line = Color(0xFFDCE5D2),
            wall = Color(0xFFE1E9D8),
            card = Color(0xFFFCFDF8),
            bg = Color(0xFFE2E8DE)
        )
    }

    val personPalettes: List<PersonPalette> = listOf(
        PersonPalette(0, "石榴红", Color(0xFFB95B59), Color(0xFFE8C9C8), Color(0xFFB95B59), Color(0xFFCF8F8E), Color(0xFFF3E3E3), Color(0xFFC16F6D)),
        PersonPalette(1, "琥珀橙", Color(0xFFCE9853), Color(0xFFEFDDC6), Color(0xFFCE9853), Color(0xFFDEB98A), Color(0xFFF7EDE2), Color(0xFFD4A468)),
        PersonPalette(2, "孔雀青", Color(0xFF438F8C), Color(0xFFC1DAD9), Color(0xFF438F8C), Color(0xFF7FB3B1), Color(0xFFDFECEB), Color(0xFF5A9C9A)),
        PersonPalette(3, "柠檬黄", Color(0xFFD5C66F), Color(0xFFF1ECCF), Color(0xFFD5C66F), Color(0xFFE2D89D), Color(0xFFF8F5E7), Color(0xFFDACD80)),
        PersonPalette(4, "浅银", Color(0xFFBAC4C9), Color(0xFFE8ECED), Color(0xFFBAC4C9), Color(0xFFD0D7DA), Color(0xFFF3F5F6), Color(0xFFC2CBCF)),
        PersonPalette(5, "石墨灰", Color(0xFF686C76), Color(0xFFCDCED2), Color(0xFF686C76), Color(0xFF989BA2), Color(0xFFE5E6E8), Color(0xFF7A7E86))
    )

    fun personPalette(index: Int): PersonPalette =
        personPalettes[index.coerceIn(0, personPalettes.lastIndex)]
}

/** 全局动效与几何 Token（对齐 src/core/floating-tokens.json） */
object MotionTokens {
    val RadiusSm = 8.dp
    val RadiusMd = 13.dp
    val RadiusLg = 18.dp
    val RadiusXl = 24.dp
    const val PANEL_DEFAULT_OPACITY = 0.96f
    const val MOTION_PRESS_MS = 110
    const val MOTION_SELECTION_MS = 150
    const val MOTION_COMPONENT_MS = 240
    const val MOTION_PAGE_MS = 300
    const val MOTION_EXIT_MS = 240
    const val SCALE_PRESS = 0.975f
    const val SCALE_CARD = 0.985f
}

object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

object AppDimens {
    const val TOUCH_TARGET_MIN_DP = 48
    const val INPUT_ROW_HEIGHT_DP = 40
    const val INPUT_TRAILING_SLOT_DP = 40
    const val BORDER_WIDTH_DP = 1f
    const val INPUT_FOCUS_BORDER_WIDTH_DP = 1.5f
}

object LoveBrainText {
    val Title = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
    val Subtitle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
    val Body = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
    val Caption = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp)
    val Micro = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
}

val LocalLoveBrainPalette = staticCompositionLocalOf {
    LoveBrainDesignTokens.palette(ThemeId.DEFAULT)
}

val LocalLoveBrainThemeId = staticCompositionLocalOf {
    ThemeId.DEFAULT
}

object LoveBrainTheme {
    val colors: LoveBrainPalette
        @Composable get() = LocalLoveBrainPalette.current

    val themeId: ThemeId
        @Composable get() = LocalLoveBrainThemeId.current
}

@Composable
fun LoveBrainTheme(
    theme: ThemeId = ThemeId.DEFAULT,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainDesignTokens.palette(theme)
    val colorScheme = lightColorScheme(
        primary = palette.accent,
        onPrimary = Color.White,
        secondary = palette.dark,
        onSecondary = Color.White,
        background = palette.bg,
        onBackground = palette.dark,
        surface = palette.paper,
        onSurface = palette.dark,
        surfaceVariant = palette.soft,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.line,
        error = palette.error
    )
    CompositionLocalProvider(
        LocalLoveBrainPalette provides palette,
        LocalLoveBrainThemeId provides theme
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography(
                titleMedium = LoveBrainText.Title,
                bodyMedium = LoveBrainText.Body,
                bodySmall = LoveBrainText.Caption,
                labelSmall = LoveBrainText.Micro
            ),
            content = content
        )
    }
}
