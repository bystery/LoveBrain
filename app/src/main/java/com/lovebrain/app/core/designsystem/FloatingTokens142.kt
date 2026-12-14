package com.lovebrain.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * v1.4.2 悬浮窗设计令牌：142 版颜色 / 圆角 / 字阶 / 尺寸的原样搬运，供悬浮窗对齐 142 使用。
 *
 * 全部是固定亮色，与主题无关。数值逐字照抄 `v1.4.2` 的 `Color.kt`（HSL 定义）、`Shapes.kt`、
 * `Type.kt` 与面板尺寸常量，改动任意一个数等于改 142 的视觉规格。
 */
object FloatingTokens142 {
    /** 142 主色色相（DeepSeek 浅蓝），四档主色共用。 */
    private const val THEME_HUE = 230f

    // ═══ 主色 ═══
    val Primary: Color get() = Color.hsl(THEME_HUE, 0.72f, 0.60f)
    val PrimaryDark: Color get() = Color.hsl(THEME_HUE, 0.66f, 0.46f)
    val PrimaryLight: Color get() = Color.hsl(THEME_HUE, 0.85f, 0.93f)
    val PrimarySubtle: Color get() = Color.hsl(THEME_HUE, 0.60f, 0.82f)

    // ═══ 表面色 ═══
    val SurfaceBase: Color get() = Color.hsl(250f, 0.10f, 0.96f)
    val SurfaceCard: Color get() = Color.hsl(250f, 0.06f, 0.99f)
    val SurfaceInset: Color get() = Color.hsl(250f, 0.08f, 0.92f)

    // ═══ 文字层次 ═══
    val TextPrimary: Color get() = Color.hsl(250f, 0.10f, 0.12f)
    val TextSecondary: Color get() = Color.hsl(250f, 0.08f, 0.32f)
    val TextHint: Color get() = Color.hsl(250f, 0.06f, 0.42f)

    // ═══ 边框 ═══
    val Border: Color get() = Color.hsl(250f, 0.06f, 0.82f)
    val BorderLight: Color get() = Color.hsl(250f, 0.05f, 0.88f)
    /** 142 `Neutral300`：设置页开关的关闭轨道色。 */
    val Neutral300: Color get() = Color.hsl(250f, 0.06f, 0.52f)
    /** 开关滑块与分段选中文字。 */
    val White = Color.White
    /** 未选中格、未选中人物与描边动作的透明底/描边。 */
    val Transparent = Color.Transparent

    // ═══ 状态色 ═══
    val Success: Color get() = Color.hsl(152f, 0.55f, 0.30f)
    val SuccessBg: Color get() = Color.hsl(152f, 0.30f, 0.90f)
    val Warning: Color get() = Color.hsl(38f, 0.80f, 0.30f)
    val WarningBg: Color get() = Color.hsl(38f, 0.50f, 0.90f)
    val Error: Color get() = Color.hsl(0f, 0.70f, 0.48f)
    val ErrorBg: Color get() = Color.hsl(0f, 0.30f, 0.92f)

    /** 我方气泡专用绿，只用于我方气泡（142 原写法，小写字面量）。 */
    val ChatOutgoingBg: Color = Color(0xff95ec69)

    // ═══ 五维向量色 ═══
    val VectorIntimacy: Color get() = Color.hsl(225f, 0.65f, 0.38f)
    val VectorTrust: Color get() = Color.hsl(160f, 0.50f, 0.30f)
    val VectorCommitment: Color get() = Color.hsl(260f, 0.40f, 0.34f)
    val VectorPassion: Color get() = Color.hsl(33f, 0.75f, 0.35f)
    val VectorSecurity: Color get() = Color.hsl(358f, 0.70f, 0.36f)

    // ═══ 圆角标尺（142 `LoveBrainShape`），调用处包 `RoundedCornerShape` ═══
    /** 窗口根。 */
    val RadiusXl = 24.dp
    /** 列表容器、回复卡片、设置组框。 */
    val RadiusLg = 16.dp
    /** 气泡、通知位、分段轨道。 */
    val RadiusMd = 10.dp
    /** 卡片动作盒、标签。 */
    val RadiusSm = 6.dp
    /** 胶囊。 */
    val RadiusFull = 999.dp

    // ═══ 字阶（142 `AppTypography` 中悬浮窗用到的 5 档） ═══
    val LabelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp)
    val LabelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val LabelLarge = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val BodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
    /** 设置页标题在调用处 `.copy(fontWeight = FontWeight.SemiBold)`。 */
    val TitleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp)

    // ═══ 尺寸（142 `HeaderDimens` / `SchemeCardDimens`） ═══
    /** 页头行高。 */
    val HeaderRow = 30.dp
    /** 两段胶囊的视觉高度。 */
    val HeaderControl = 20.dp
    /** 齿轮与收起的外包盒：视觉 24dp，触控热区由调用处补足。 */
    val HeaderHotzone = 24.dp
    /** 齿轮字形。 */
    val GearGlyph = 16.dp
    /** 回复卡片内单颗动作的方盒。 */
    val CardActionBox = 28.dp
    /** 回复卡片动作字形。 */
    val CardActionGlyph = 13.dp
}
