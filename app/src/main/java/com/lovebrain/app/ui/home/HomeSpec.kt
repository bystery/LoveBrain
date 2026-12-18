package com.lovebrain.app.ui.home

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainType

/**
 * 首页视觉规格单一事实源：几何尺寸按 dp / sp 统一定义。
 * 颜色只取 [LoveBrainPalette] 八色槽，不在 UI 侧散落魔法数。
 */
internal object HomeSpec {
    // ───────────── 画报封面 ─────────────
    val COVER_HEIGHT = 255.dp
    /** 状态栏由 [homeTopInset] 让开，这里仅留品牌栏自身顶距。 */
    val COVER_BRAND_TOP = 14.dp
    val COVER_HORIZONTAL = 17.dp
    val COVER_HEADLINE_TOP = 73.dp
    const val COVER_HEADLINE_MAX_WIDTH = 0.54f
    val COVER_ISSUE_END = 15.dp
    val COVER_ISSUE_BOTTOM = 40.dp
    const val COVER_FEATHER_START = 0.73f
    /** 启动卡上压封面的重叠高度。 */
    val LAYER_OVERLAP = 22.dp
    val LAYER_HORIZONTAL = 11.dp

    // ───────────── 品牌栏 ─────────────
    val BRAND_BUTTON_SIZE = 31.dp
    /** 主题按钮压在封面深色压暗层上，使用半透深底提升对比度。 */
    const val COVER_BUTTON_BORDER_ALPHA = 0.60f
    val BRAND_ICON = 17.dp
    val BRAND_CAPTION_TOP = 6.dp
    /**
     * 封面文字固定暖白：压在左侧 `dark@94%` 压暗层上，在五套主题下恒定使用高对比度浅字。
     */
    val COVER_INK = Color(0xFFFFFAF6)

    /** 实底（`action` 等深色背景）之上的固定暖白前景。 */
    val ON_ACTION = Color(0xFFFFF9F2)

    // ───────────── 人物胶囊 ─────────────
    val NAME_PILL_GAP = 7.dp
    val NAME_PILL_TEXT_MAX_WIDTH = 180.dp
    val NAME_PILL_CHEVRON_SIZE = 23.dp
    const val NAME_PILL_CHEVRON_BORDER_ALPHA = 0.53f
    val NAME_PILL_CHEVRON_INNER = 13.dp

    // ───────────── 启动卡 ─────────────
    val LAUNCH_RADIUS = 37.dp
    val LAUNCH_MIN_HEIGHT = 90.dp
    val LAUNCH_BORDER = 1.5.dp
    val LAUNCH_PADDING_VERTICAL = 12.dp
    val LAUNCH_ORNAMENT_SIZE = 80.dp
    val LAUNCH_ORNAMENT_LEFT = 10.dp
    const val LAUNCH_ORNAMENT_ALPHA = 0.86f
    val LAUNCH_SPRIG_WIDTH = 105.dp
    val LAUNCH_SPRIG_HEIGHT = 73.dp
    const val LAUNCH_SPRIG_ALPHA = 0.61f
    val LAUNCH_TITLE_GAP = 7.dp
    val LAUNCH_ARROW_SIZE = 22.dp
    val LAUNCH_ARROW_ICON = 14.dp
    val LAUNCH_STATUS_TOP = 5.dp
    val LAUNCH_STATUS_GAP = 5.dp

    // ───────────── 缺项提示条 ─────────────
    val HINT_RADIUS = 9.dp
    val HINT_HORIZONTAL = 10.dp
    val HINT_VERTICAL = 4.dp

    // ───────────── 双工具条 ─────────────
    val UTILITY_RADIUS = 20.dp
    val UTILITY_PADDING = 4.dp
    val UTILITY_BUTTON_HEIGHT = 66.dp
    val UTILITY_DIVIDER_HEIGHT = 40.dp
    /** 工具条图标取 21dp 适配 360dp 窄屏。 */
    val UTILITY_ICON = 21.dp
    val UTILITY_GAP = 6.dp
    val UTILITY_BUTTON_PADDING_H = 5.dp
    val UTILITY_BUTTON_PADDING_V = 9.dp
    val UTILITY_STATE_GAP = 6.dp
    val UTILITY_LAMP = 6.dp
    const val UTILITY_HIGHLIGHT_ALPHA = 0.60f
    val UTILITY_TITLE = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp
    )

    // ───────────── 2×2 宫格 ─────────────
    val GRID_GAP = 10.dp
    val GRID_TOP = 10.dp
    val CARD_RADIUS = 22.dp
    val CARD_MIN_HEIGHT = 140.dp
    val CARD_PADDING = 10.dp
    val CARD_HEAD_HEIGHT = 20.dp
    val CARD_HEAD_BOTTOM = 7.dp
    val CARD_HEAD_GAP = 5.dp
    val CARD_HEAD_ICON = 14.dp
    val CARD_HEAD_ARROW = 14.dp
    const val CARD_HEAD_ARROW_ALPHA = 0.78f

    // ───────────── 灵感卡 ─────────────
    val QUOTE_ART_HEIGHT = 60.dp
    val QUOTE_LINE_HEIGHT = 18.6.sp
    /** 四张宫格卡等高：引语区留足约 3 行，饰图才不会因引语长短而上下跳。 */
    val QUOTE_TEXT_MIN_HEIGHT = 56.dp
    val QUOTE_ART_GAP = 4.dp

    // ───────────── 最近人物卡 ─────────────
    val PERSON_PHOTO_WIDTH = 53.dp
    val PERSON_PHOTO_HEIGHT = 74.dp
    val PERSON_PHOTO_RADIUS = 24.dp
    val PERSON_ROW_GAP = 6.dp
    const val PERSON_NAME_WEIGHT = 650
    val PERSON_NAME_SIZE = 14.sp
    val PERSON_NAME_LINE_HEIGHT = 17.5.sp
    val PERSON_BIO_MARGIN_VERTICAL = 3.dp
    val PERSON_TAG_GAP = 3.dp
    val PERSON_TAG_TOP = 7.dp
    val PERSON_TAG_HORIZONTAL = 5.dp
    val PERSON_TAG_VERTICAL = 3.dp
    val PERSON_TAG_RADIUS = 7.dp
    val PERSON_BADGE_TOP = 2.dp
    val PERSON_BADGE_GAP = PERSON_TAG_GAP
    val PERSON_BADGE_RADIUS = PERSON_TAG_RADIUS
    val PERSON_BADGE_HORIZONTAL = PERSON_TAG_HORIZONTAL
    val PERSON_BADGE_VERTICAL = PERSON_TAG_VERTICAL
    /** 胶囊底色叠在玻璃卡面上的不透明度：72% 兼顾玻璃透感与 9sp 小字清晰度（五套主题对比度均 ≥ 4.5:1）。 */
    const val PERSON_BADGE_BG_ALPHA = 0.72f
    const val PERSON_BADGE_ACCENT_BORDER_ALPHA = 0.30f
    val PERSON_BADGE_TEXT = TextStyle(
        fontFamily = LoveBrainType.BodySans,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
    )

    // ───────────── 本周回顾卡 ─────────────
    val WEEK_MOTTO_SIZE = 10.sp
    val WEEK_NUMS_TOP = 8.dp
    val WEEK_NUM_SIZE = 19.sp
    val WEEK_NUM_BOTTOM = 2.dp
    val WEEK_LABEL_SIZE = 9.sp
    val WEEK_LABEL_LINE_HEIGHT = 12.15.sp
    const val WEEK_DIVIDER_ALPHA = 0.24f
    val WEEK_WAVE_HEIGHT = 36.dp

    // ───────────── 累计使用卡 ─────────────
    val USAGE_RING_SIZE = 78.dp
    /** 环心到描边中心的半径占环宽的比例：38.5 / 88。 */
    const val USAGE_RING_RADIUS_RATIO = 38.5f / 88f
    /** 描边宽占环宽的比例：11 / 88。 */
    const val USAGE_RING_STROKE_RATIO = 11f / 88f
    val USAGE_AMOUNT_SIZE = 12.sp
    const val USAGE_CAPTION_ALPHA = 0.90f
    val USAGE_LEGEND_GAP = 3.dp
    val USAGE_LEGEND_DOT = 6.dp
    val USAGE_LEGEND_GAP_INNER = 4.dp
    val USAGE_SECTION_GAP = 5.dp

    // ───────────── 二级页 ─────────────
    /** 浮层上沿露出下层封面的高度（不含状态栏；状态栏部分由 [homeTopInset] 补上）。 */
    val SUBPAGE_TOP = 14.dp
    val SUBPAGE_RADIUS = 25.dp
    const val VEIL_ALPHA = 0.19f
    /** [HomeRouteOverlayGestureTest] 以此值定位标题栏留白，改动须同步测试。 */
    val SUBPAGE_HEADER_HEIGHT = 57.dp
    val SUBPAGE_GRIP_WIDTH = 34.dp
    val SUBPAGE_GRIP_HEIGHT = 3.dp
    val SUBPAGE_GRIP_TOP = 5.dp
    val SUBPAGE_HEADER_BUTTON = 37.dp
    val SUBPAGE_HEADER_ICON = 18.dp
    val SUBPAGE_HEADER_HORIZONTAL = 12.dp
    val SUBPAGE_SCROLL_HORIZONTAL = 13.dp
    val SUBPAGE_SCROLL_TOP = 13.dp
    val SUBPAGE_SCROLL_BOTTOM = 20.dp
    val SUBPAGE_FOOT_HEIGHT = 15.dp
    val SUBPAGE_FOOT_GRIP_WIDTH = 84.dp
    val SUBPAGE_FOOT_GRIP_HEIGHT = 3.dp
    val SUBPAGE_FOOTER_PADDING_H = 13.dp
    val SUBPAGE_FOOTER_PADDING_TOP = 10.dp
    val SUBPAGE_FOOTER_PADDING_BOTTOM = 5.dp
    const val SUBPAGE_FOOTER_BG_ALPHA = 0.67f

    // ───────────── 二级页构件 ─────────────
    val SUBPAGE_TITLE = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 15.sp,
        fontWeight = FontWeight(550),
        lineHeight = 20.sp
    )
    val SUBPAGE_EYEBROW = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 9.sp,
        letterSpacing = 1.4.sp,
        lineHeight = 12.sp
    )

    val SEG_RADIUS = 12.dp
    val SEG_PADDING = 3.dp
    val SEG_GAP = 3.dp
    val SEG_BUTTON_HEIGHT = 30.dp
    val SEG_BUTTON_RADIUS = 8.dp
    val SEG_BUTTON_BOTTOM = 12.dp

    val HERO_PADDING_H = 15.dp
    val HERO_PADDING_V = 18.dp
    val HERO_MIN_HEIGHT = 115.dp
    val HERO_BOTTOM = 12.dp
    const val HERO_ART_WIDTH = 0.46f
    const val HERO_ART_ALPHA = 0.7f
    const val HERO_FLOWER_WIDTH = 0.50f
    const val HERO_FLOWER_ALPHA = 0.48f
    const val HERO_COPY_MAX_WIDTH = 0.74f
    val HERO_TITLE = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 21.sp,
        fontWeight = FontWeight(550),
        lineHeight = 28.35.sp
    )
    val HERO_EYEBROW = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 10.sp,
        letterSpacing = 1.8.sp,
        lineHeight = 14.sp
    )
    val HERO_BODY = TextStyle(fontFamily = LoveBrainType.BodySans, fontSize = 11.sp, lineHeight = 17.6.sp)
    val HERO_EYEBROW_BOTTOM = 7.dp
    val HERO_BODY_TOP = 7.dp

    val CARD_INNER_RADIUS = 15.dp
    val CARD_INNER_PADDING = 13.dp
    val CARD_INNER_BOTTOM = 9.dp
    val PANEL_PADDING = 12.dp
    val PANEL_BOTTOM = 10.dp

    val ROW_GAP = 10.dp
    val ROW_PADDING_H = 10.dp
    val ROW_PADDING_V = 11.dp
    val ROW_FLUSH_PADDING_V = 12.dp
    val ROW_BOTTOM = 7.dp
    val PERSON_FACE_WIDTH = 47.dp
    val PERSON_FACE_HEIGHT = 52.dp
    val PERSON_FACE_RADIUS = 12.dp
    val PERSON_FACE_GAP = 11.dp
    val ROW_TRAILING_GAP = 8.dp
    val ROW_ARROW = 16.dp

    val ICON_BOX = 34.dp
    val ICON_BOX_RADIUS = 10.dp
    val ICON_BOX_ICON = 19.dp

    val SECTION_TOP = 17.dp
    val SECTION_BOTTOM = 8.dp
    val SECTION_HORIZONTAL = 2.dp
    val SECTION_TITLE = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 15.sp,
        fontWeight = FontWeight(550),
        letterSpacing = 0.3.sp,
        lineHeight = 20.sp
    )

    val TAG_HORIZONTAL = 7.dp
    val TAG_VERTICAL = 4.dp
    val TAG_RADIUS = 20.dp

    val BUTTON_RADIUS = 10.dp
    val BUTTON_PADDING_H = 12.dp
    val BUTTON_PADDING_V = 11.dp
    val BUTTON_MIN_HEIGHT = 40.dp
    const val SECONDARY_BG_ALPHA = 0.63f
    val SMALL_BUTTON_MIN_HEIGHT = 30.dp
    val SMALL_BUTTON_PADDING_H = 9.dp
    val SMALL_BUTTON_PADDING_V = 5.dp
    val SMALL_BUTTON_ICON = 13.dp

    val SWITCH_WIDTH = 37.dp
    val SWITCH_HEIGHT = 22.dp
    val SWITCH_THUMB = 16.dp
    val SWITCH_THUMB_INSET = 2.dp
    val SWITCH_TRAVEL = 15.dp

    val CHECK_SIZE = 17.dp
    val APP_MARK = 34.dp
    val APP_MARK_RADIUS = 10.dp

    val EXPENSE_ICON = 29.dp
    val EXPENSE_ICON_RADIUS = 9.dp
    val EXPENSE_ROW_MIN_HEIGHT = 62.dp
    val EXPENSE_ROW_PADDING_V = 9.dp
    val LEDGER_PADDING_H = 15.dp
    val LEDGER_PADDING_V = 17.dp
    val LEDGER_RADIUS = 16.dp
    val LEDGER_BOTTOM = 10.dp
    const val LEDGER_ART_WIDTH = 0.45f
    const val LEDGER_ART_ALPHA = 0.45f
    val LEDGER_AMOUNT = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 35.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.7).sp,
        lineHeight = 43.75.sp,
        fontFeatureSettings = LoveBrainType.TABULAR_NUMS
    )
    val EXPENSE_BOX_PADDING_H = 10.dp
    val EXPENSE_BOX_PADDING_V = 12.dp
    val EXPENSE_BOX_RADIUS = 12.dp
    val EXPENSE_BOX_GAP = 5.dp
    val EXPENSE_BOX_AMOUNT = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 24.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 29.sp,
        fontFeatureSettings = LoveBrainType.TABULAR_NUMS
    )

    val METRIC_NUMBER = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 27.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 32.4.sp,
        fontFeatureSettings = LoveBrainType.TABULAR_NUMS
    )
    val METRIC_GAP = 4.dp
    val METRIC_LABEL = TextStyle(fontFamily = LoveBrainType.BodySans, fontSize = 10.sp, lineHeight = 14.sp)
    val METRIC_GRID_GAP = 6.dp
    val METRIC_PADDING = 10.dp

    val TIMELINE_LEFT = 8.dp
    val TIMELINE_RIGHT = 4.dp
    val TIMELINE_TOP = 10.dp
    val TIMELINE_PADDING_LEFT = 14.dp
    val TIMELINE_EVENT_BOTTOM = 15.dp
    val TIMELINE_DOT = 7.dp
    /** 轨道列宽：圆点 7dp 居于 x=3.5dp，与竖线同心。 */
    val TIMELINE_TRACK = 7.dp

    val QUOTE_PADDING_H = 17.dp
    val QUOTE_PADDING_TOP = 18.dp
    val QUOTE_PADDING_BOTTOM = 72.dp
    val QUOTE_MIN_HEIGHT = 236.dp
    val QUOTE_TEXT = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 24.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp,
        lineHeight = 39.6.sp
    )
    val QUOTE_MARK = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 65.sp, lineHeight = 48.75.sp)

    val THEME_OPTION_GAP = 11.dp
    val THEME_OPTION_PADDING = 10.dp
    val THEME_OPTION_RADIUS = 12.dp
    val THEME_SWATCH_WIDTH = 64.dp
    val THEME_SWATCH_HEIGHT = 46.dp
    val THEME_SWATCH_RADIUS = 9.dp
    val THEME_SWATCH_TILE_WIDTH = 34.dp
    val THEME_SWATCH_TILE_HEIGHT = 23.dp
    val THEME_SWATCH_TILE_RADIUS = 7.dp
    val THEME_SWATCH_TILE_FIRST = 7.dp to 8.dp
    val THEME_SWATCH_TILE_SECOND = 23.dp to 18.dp

    val FORM_GROUP_PADDING = 13.dp
    val FORM_GROUP_RADIUS = 13.dp
    val FORM_GROUP_BOTTOM = 9.dp
    val FORM_HEADING = TextStyle(fontFamily = LoveBrainType.BodySans, fontSize = 13.sp, fontWeight = FontWeight(650), lineHeight = 18.sp)
    val MODEL_UNIT_RADIUS = 11.dp
    val MODEL_UNIT_PADDING = 10.dp
    val MODEL_UNIT_TOP = 9.dp
    val MODEL_OPTS_TOP = 5.dp
    val MODEL_OPTS_GAP = 12.dp
    val FIELD_GAP = 5.dp
    val FIELD_MARGIN = 9.dp

    // ═══════════════ 颜色派生（全部由 palette 计算） ═══════════════

    /** 首页整页底色取 `wall`，与封面底部渐变无缝衔接。 */
    fun pageBackground(palette: LoveBrainPalette): Color = palette.wall

    /**
     * 封面纵向遮罩：底部 23% 由 wall 渐入，使封面底缘无缝融进 [pageBackground]。
     */
    fun coverFeather(palette: LoveBrainPalette): Brush = Brush.verticalGradient(
        0f to Color.Transparent,
        0.77f to Color.Transparent,
        1f to palette.wall
    )

    fun coverSideShade(palette: LoveBrainPalette): Brush = Brush.horizontalGradient(
        0f to palette.dark.copy(alpha = 0.94f),
        0.35f to palette.dark.copy(alpha = 0.57f),
        0.78f to Color.Transparent
    )

    /**
     * 玻璃卡面：叠在 wall 底色之上，半透的 card 透出墙色形成玻璃质感。
     */
    fun glassFill(palette: LoveBrainPalette): Brush = Brush.linearGradient(
        0f to palette.card.copy(alpha = 0.85f),
        0.52f to palette.card.copy(alpha = 0.58f),
        1f to palette.card.copy(alpha = 0.34f)
    )

    fun cardBorder(palette: LoveBrainPalette): Color = lerp(palette.line, palette.card, 0.89f)

    /** 启动卡与工具条的玻璃白边。 */
    val GLASS_EDGE: Color = Color.White.copy(alpha = 0.82f)

    val LAUNCH_BORDER_COLOR: Color = Color(0xFFFFFDF4).copy(alpha = 0.90f)

    /** 状态灯三色（绿色正常 / 琥珀待配置 / 灰色空闲）。 */
    object Lamp {
        val GREEN: Color = Color(0xFF78956C)
        val AMBER: Color = Color(0xFFC19A5F)
        val GRAY: Color = Color(0xFFA18D96)
    }

    fun stateText(palette: LoveBrainPalette): Color = lerp(palette.dark, palette.paper, 0.15f)

    fun subText(palette: LoveBrainPalette): Color = lerp(palette.dark, palette.paper, 0.32f)

    fun cardSubText(palette: LoveBrainPalette): Color = lerp(palette.dark, palette.paper, 0.18f)

    /** 启动卡状态灯 6dp。 */
    val LAUNCH_LAMP = 6.dp

    // ───────────── 大屏适配 / 动效 /  tactile ─────────────
    /** 二级页与大底板的最大宽：平板上居中成窄栏，不再把纸色面板拉成一条巨幅。 */
    val SUBPAGE_MAX_WIDTH = 560.dp
    /** 首页底部权限引导抽屉的最大宽，避免大屏上铺满整行。 */
    val SHEET_MAX_WIDTH = 520.dp
    /** 封面最大宽：超宽屏上保持画报比例，不让房间图横向拉伸。 */
    val COVER_MAX_WIDTH = 640.dp
    /** 嵌在滚动区里的列表高度上限：LazyColumn 必须有界约束，不能从父级继承无限高。 */
    val LIST_MAX_HEIGHT = 360.dp
}
