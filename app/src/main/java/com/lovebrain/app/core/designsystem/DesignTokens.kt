package com.lovebrain.app.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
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

    /** 悬浮窗派生色（原型 floating-window/styles.css :root 的 color-mix 定义，随主题计算）。 */
    val accentDeep: Color get() = lerp(accent, dark, 0.22f)
    val action: Color get() = lerp(accent, dark, 0.18f)
    val accentSoft: Color get() = lerp(soft, accent, 0.15f)
    val selected: Color get() = lerp(soft, accent, 0.20f)
    val ringTrack: Color get() = lerp(line, accent, 0.25f)
    val muted: Color get() = lerp(dark, paper, 0.24f)

    /** 我的页暮色深底：原型 profile `--dusk`，即主题 dark（`profile/styles/03-lb-v32.css` 覆写为 `var(--ink)`）。 */
    val dusk: Color get() = dark

    /** 底栏胶囊底色：原型 `.app-nav` 的 color-mix(card 77%, soft)。 */
    val navBarSurface: Color get() = lerp(card, soft, 0.23f)
    val navBarLabel: Color get() = lerp(dark, paper, 0.32f)

    /** 底栏所在条的顶色：原型 `.app-bottom` 的 linear-gradient(0deg, paper, paper 91% + wall)，向上过渡到 wall 混色。 */
    val navStripTop: Color get() = lerp(paper, wall, 0.09f)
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

/**
 * 底部导航胶囊几何（逐值取自 Phase 7.8 contracts/shell-navigation-tokens.json，CSS px 按 1:1 落为 dp）。
 * 弹窗策略：仅禁用导航点击，绝不隐藏或改变底栏尺寸。
 */
object ShellNavTokens {
    val STRIP_HORIZONTAL_PADDING = 9.dp
    /** `.app-bottom` 高 66 减去胶囊 52 与手势条区 13 后，胶囊距条顶的余量。 */
    val STRIP_TOP_GAP = 1.dp
    val BAR_HEIGHT = 52.dp
    val BAR_PADDING_VERTICAL = 3.dp
    val BAR_PADDING_HORIZONTAL = 8.dp
    val BAR_GAP = 2.dp
    val BAR_RADIUS = 26.dp
    val BUTTON_HEIGHT = 43.dp
    val BUTTON_RADIUS = 21.dp
    val BUTTON_CONTENT_GAP = 3.dp
    val ICON_SIZE = 20.dp
    const val ICON_STROKE_DP = 1.5f
    const val LABEL_FONT_SP = 10
    val INDICATOR_AREA_HEIGHT = 13.dp
    val INDICATOR_WIDTH = 84.dp
    val INDICATOR_THICKNESS = 3.dp
    const val SELECTED_OVERLAY_ALPHA = 0.22f
    /** `.app-nav` box-shadow: 0 3px 12px accent 12%——Compose 无模糊半径，用淡黑近似 y 偏移。 */
    val BAR_SHADOW_ELEVATION = 3.dp
    val BAR_SHADOW_COLOR = Color.Black.copy(alpha = 0.12f)
    val BAR_BORDER_WIDTH = 1.dp
}

object LoveBrainText {
    val Title = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
    val Subtitle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
    val Body = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
    val Caption = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp)
    val Micro = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
}

/** 原型 `--serif`（Songti SC / Noto Serif CJK SC / Georgia）与数字等宽 `tabular-nums` 的原生落点。 */
object LoveBrainType {
    val DisplaySerif = FontFamily.Serif
    val BodySans = FontFamily.SansSerif

    /** 原型 `.phone :is(.nums b,.homecost b,.dnumber,…){font-variant-numeric:tabular-nums}`。 */
    const val TABULAR_NUMS = "tnum"

    /** 封面主标题：原型 `.scene .headcopy h2` 29px/500/1.36，字距 1px。 */
    val CoverTitle = TextStyle(
        fontFamily = DisplaySerif,
        fontSize = 29.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.sp,
        lineHeight = 39.sp
    )

    /** 知识库大标题 / 我的页大名：原型 `.heading` 27px/500 与 `.lb-my-name h1` 33px/500。 */
    val PageTitle = TextStyle(
        fontFamily = DisplaySerif,
        fontSize = 27.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.8.sp,
        lineHeight = 35.sp
    )
    val ProfileName = TextStyle(
        fontFamily = DisplaySerif,
        fontSize = 33.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.9.sp,
        lineHeight = 38.sp
    )

    /** 人物姓名（卡片叠印白名）：原型 `.name` 19px/500 与 `.hero .name` 28px/500。 */
    val CardName = TextStyle(
        fontFamily = DisplaySerif,
        fontSize = 19.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 1.sp,
        lineHeight = 24.sp
    )
    val CardNameLarge = CardName.copy(fontSize = 28.sp, letterSpacing = 1.6.sp, lineHeight = 35.sp)

    /** 英文眉标：原型 `.kicker` 10px Georgia、字距 2–2.6px。 */
    val Eyebrow = TextStyle(
        fontFamily = DisplaySerif,
        fontSize = 10.sp,
        letterSpacing = 2.4.sp,
        lineHeight = 14.sp
    )

    /** 统计数字：原型 `.stats b` 19px/500 Georgia + tabular-nums。 */
    val Stat = TextStyle(
        fontFamily = DisplaySerif,
        fontSize = 19.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = TABULAR_NUMS,
        lineHeight = 22.sp
    )

    /** 杂志正文与按钮：原型 `html,body` 13px 与 `.primary,.secondary` 12px/600。 */
    val Body13 = TextStyle(
        fontFamily = BodySans,
        fontSize = 13.sp,
        lineHeight = 18.sp
    )
    val Button = TextStyle(
        fontFamily = BodySans,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 16.sp
    )

    /** 底栏标签：原型 `.app-nav button` 10px，选中态字重 650（shell-navigation-tokens.json 的 activeFontWeight）。 */
    val NavLabel = TextStyle(
        fontFamily = BodySans,
        fontSize = 10.sp,
        lineHeight = 13.sp
    )
    val NavLabelActive = NavLabel.copy(fontWeight = FontWeight(650))
}

/** 文字投影（原型 text-shadow；Compose 的 `Shadow` 仅可用于 TextStyle，容器投影见 [LoveBrainElevation]）。 */
object LoveBrainShadows {
    /** 封面主标题：`.scene .headcopy h2` 0 1px 6px #0005。 */
    val CoverText = Shadow(color = Color.Black.copy(alpha = 0.33f), offset = Offset(0f, 1f), blurRadius = 6f)

    /** 封面眉标 / 副文：`.scene .headcopy p`、`.brandcap`、`.issue-no` 0 1px 4px #0007。 */
    val CoverTextSoft = Shadow(color = Color.Black.copy(alpha = 0.47f), offset = Offset(0f, 1f), blurRadius = 4f)
}

/** 容器投影档位（原型 box-shadow 的 y 偏移落为 Compose elevation；Compose 无独立模糊半径，偏移即档位）。 */
object LoveBrainElevation {
    /** `.app-nav`：0 3px 12px accent 12%。 */
    val Nav = 3.dp

    /** `.maggrid .feature`：0 4px 16px #2c23330a 与 `.card` 0 3px 9px #4f344915 之间的轻量档。 */
    val Card = 3.dp

    /** 悬浮胶囊按钮 / 毛玻璃钮：`.collapsed-bubble` 0 5px 14px、`.edit-profile` 0 5px 16px。 */
    val FloatingButton = 5.dp

    /** `.float-panel`：0 8px 26px ink 15%。 */
    val FloatingPanel = 8.dp

    /** 底部抽屉上抛：`.sheet` 0 -8px 30px #30233322（向上投影，elevation 取绝对值、方向由调用方按需处理）。 */
    val SheetUpward = 8.dp

    /** 模态确认框 / Toast：`.confirmbox` 0 10px 40px、`.toast` 0 4px 14px。 */
    val Modal = 10.dp
}

/** 玻璃拟态：原型 `backdrop-filter` 元素的白边与内高光。 */
object LoveBrainGlass {
    /** `.app-nav` 1px solid #fff9（白 60%）。 */
    val BorderNav = Color.White.copy(alpha = 0.60f)

    /** `.edit-profile` / `.iconbtn` / `.phase` 1px solid #fffc ~ #fff9（白 80–90%），比 [BorderNav] 更实。 */
    val BorderGlass = Color.White.copy(alpha = 0.80f)

    /** `.maggrid .feature.glass`：inset 0 1px 1px #fffdf9dd。 */
    val InnerHighlight = Color.White.copy(alpha = 0.87f)

    /** 首页玻璃卡底色：`src/core/home-legacy-base.css` 的 `--glass` = card 58% + transparent（非悬浮窗）。 */
    fun homeGlass(palette: LoveBrainPalette): Color = palette.card.copy(alpha = 0.58f)

    /** 悬浮窗底色：`floating-window/styles.css` 的 `.float-panel` = paper × 面板透明度（默认 0.96）。 */
    fun floatingSurface(palette: LoveBrainPalette, opacity: Float = 0.96f): Color =
        palette.paper.copy(alpha = opacity)
}

/** 悬浮窗语义色（原型 `--outgoing*` / `--success-*`，与主题无关的全局字面量）。 */
object FloatingSemantics {
    val Outgoing = Color(0xFFE2EAD9)
    val OutgoingLine = Color(0xFFD5E0CC)
    val OutgoingInk = Color(0xFF45533B)
    val SuccessBg = Color(0xFFE0E8D5)
    val SuccessInk = Color(0xFF537044)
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
