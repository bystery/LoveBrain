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
 * 首页视觉规格单一事实源：几何逐值转录自 Phase 7.8 `home.html` 的最终级联
 * （`01-original` → `lb-v32` → `lb-r2` → `e3-refinement` → `home-legacy-base` → `08` 微调，CSS px 1:1 落为 dp）。
 * Why 顺序要紧：`home-legacy-base` 由 `12-theme-view.js` 运行时注入，排在 `e3-refinement` **之后**，
 * 末尾又带一串 `!important`（封面暖白字、启动卡居中、工具条衬线标题）——把它当成较早的一层，这些值就会被算反。
 * 颜色只取 [LoveBrainPalette] 八色槽，不在 UI 侧散落魔法数。
 */
internal object HomeSpec {
    // ───────────── 画报封面 `.scene` ─────────────
    /** `.phone .scene{height:255px!important}`。 */
    val COVER_HEIGHT = 255.dp
    /** 原型 46px 的 padding-top 含 32px 模拟状态栏；Android 上状态栏由壳层让开，故只落 14dp。 */
    val COVER_BRAND_TOP = 14.dp
    val COVER_HORIZONTAL = 17.dp
    /** `.headcopy{top:105px!important}` 减去 32px 状态栏。 */
    val COVER_HEADLINE_TOP = 73.dp
    /** `.headcopy{max-width:54%}`。 */
    const val COVER_HEADLINE_MAX_WIDTH = 0.54f
    /** `.issue-no{right:15px;bottom:40px}`。 */
    val COVER_ISSUE_END = 15.dp
    val COVER_ISSUE_BOTTOM = 40.dp
    /** 封面背景层底部羽化 mask：`#000 73% → transparent 100%`。 */
    const val COVER_FEATHER_START = 0.73f
    /** `.layer{margin-top:-22px}`：启动卡上压封面。 */
    val LAYER_OVERLAP = 22.dp
    /** `.layer{padding:0 11px}`。 */
    val LAYER_HORIZONTAL = 11.dp

    // ───────────── 品牌栏 `.brandbar` ─────────────
    /** `.brandbtn{width:31px;height:31px}`、`.brandbtn .ic{width:17px}`。 */
    val BRAND_BUTTON_SIZE = 31.dp
    /**
     * 主题钮配色取最终级联（`home-legacy-base.css` 末条，均带 !important）：
     * `.phone .scene .brandbtn{background:rgba(48,30,43,.48);border:1px solid #fff9;box-shadow:0 2px 6px #0002}`。
     * 较早的浅底深字版（`#fff5ee44` / `#623b42`）已被它覆盖。
     */
    val COVER_BUTTON_BG: Color = Color(0xFF301B2B).copy(alpha = 0.48f)
    const val COVER_BUTTON_BORDER_ALPHA = 0.60f
    val COVER_BUTTON_ELEVATION = 2.dp
    val BRAND_ICON = 17.dp
    val BRAND_CAPTION_TOP = 6.dp
    /**
     * 封面文字固定暖白 `#fffaf6`：`home-legacy-base.css` 用 !important 把
     * `.phone .scene` 下的 `.headcopy p` / `.brandname` / `.brandcap` / `.brandbtn` / `.issue-no` 统一钉成这一个值。
     * Why 不走色槽：这些字压在 B8 铺的左侧 `dark@94%` 压暗层上，原型在五套主题下都是固定值。
     */
    val COVER_INK = Color(0xFFFFFAF6)

    /**
     * 实底（`action` 等 `dark` 调）之上的前景：原型 `.dtag.active{color:#fff9f2}`、`.dswitch:after{background:#fff9f3}`。
     * 原型在五套主题下都画这一个固定暖白，这里照搬同一值。
     */
    val ON_ACTION = Color(0xFFFFF9F2)

    // ───────────── 人物胶囊 `.lb-name` ─────────────
    val NAME_PILL_GAP = 7.dp
    /** `.lb-name span{max-width:180px}`。 */
    val NAME_PILL_TEXT_MAX_WIDTH = 180.dp
    /** `.lb-name svg{width:23px;height:23px;border:1px solid #fff8;padding:5px;stroke-width:1.8}`。 */
    val NAME_PILL_CHEVRON_SIZE = 23.dp
    const val NAME_PILL_CHEVRON_BORDER_ALPHA = 0.53f
    val NAME_PILL_CHEVRON_INNER = 13.dp

    // ───────────── 启动卡 `.launch.glass` ─────────────
    val LAUNCH_RADIUS = 37.dp
    val LAUNCH_MIN_HEIGHT = 90.dp
    val LAUNCH_BORDER = 1.5.dp
    /** 原型 1.5px 边框外再套 2px 柔光环 `0 0 0 2px`。 */
    val LAUNCH_HALO = 2.dp
    /**
     * `.launch{padding:12px 12px 12px 90px}` 被 B6 末条覆盖：`.launch-copy` 改为绝对居中于整卡
     * （`left/top:50%;transform:translate(-50%,-50%)`），`padding:0`——文案块只留上下 12dp，不再左右让位给饰物。
     */
    val LAUNCH_PADDING_VERTICAL = 12.dp
    /** `.launch .ornament{width:80px!important;left:2px!important}` 与末条 `left:10px!important`。 */
    val LAUNCH_ORNAMENT_SIZE = 80.dp
    val LAUNCH_ORNAMENT_LEFT = 10.dp
    /** `.launch .ornament{mask-image:radial-gradient(ellipse,#000 27%,transparent 75%)}`。 */
    const val LAUNCH_ORNAMENT_ALPHA = 0.86f
    /** `.launch .sprig{right:0!important}`、`width:105px;height:73px`。 */
    val LAUNCH_SPRIG_WIDTH = 105.dp
    val LAUNCH_SPRIG_HEIGHT = 73.dp
    const val LAUNCH_SPRIG_ALPHA = 0.61f
    /** `h3{gap:7px}`、`.roundarr{width:22px;height:22px}`。 */
    val LAUNCH_TITLE_GAP = 7.dp
    val LAUNCH_ARROW_SIZE = 22.dp
    val LAUNCH_ARROW_ICON = 14.dp
    /** `.launch-status{margin-top:5px;min-height:15px}`、`.state{gap:5px;font-size:10px}`。 */
    val LAUNCH_STATUS_TOP = 5.dp
    val LAUNCH_STATUS_GAP = 5.dp

    // ───────────── 缺项提示条 `.hint` ─────────────
    val HINT_RADIUS = 9.dp
    val HINT_HORIZONTAL = 10.dp
    val HINT_VERTICAL = 4.dp

    // ───────────── 双工具条 `.utility.glass` ─────────────
    val UTILITY_RADIUS = 20.dp
    val UTILITY_PADDING = 4.dp
    val UTILITY_BUTTON_HEIGHT = 66.dp
    val UTILITY_DIVIDER_HEIGHT = 40.dp
    /** `.refine .function .ic{width:25px}`，窄屏再收成 21px；取窄屏值适配 360dp。 */
    val UTILITY_ICON = 21.dp
    val UTILITY_GAP = 6.dp
    /** `.refine .function{padding:9px 5px}`。 */
    val UTILITY_BUTTON_PADDING_H = 5.dp
    val UTILITY_BUTTON_PADDING_V = 9.dp
    val UTILITY_STATE_GAP = 6.dp
    /** `.refine .function .dot{width:6px;height:6px;box-shadow:none}`。 */
    val UTILITY_LAMP = 6.dp
    /** B8：`.utility.glass{box-shadow:inset 0 1px 1px #fff9,0 3px 9px color-mix(dark 8%)}`——内高光 + 微投影。 */
    const val UTILITY_SHADOW_ALPHA = 0.08f
    const val UTILITY_HIGHLIGHT_ALPHA = 0.60f
    /** B6 末条：`.function strong{font:600 serif;letter-spacing:.1px}`（衬线标题，覆盖 lb-v32 的 sans 钉值）。 */
    val UTILITY_TITLE = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp
    )

    // ───────────── 2×2 宫格 `.maggrid` ─────────────
    /** `.phone .maggrid{gap:var(--r2-gap)=10px;margin-top:10px}`。 */
    val GRID_GAP = 10.dp
    val GRID_TOP = 10.dp
    /** `--r2-radius:22px`，08 微调再钉 `border-radius:22px!important`。 */
    val CARD_RADIUS = 22.dp
    /** `--r2-feature-h:140px`。 */
    val CARD_MIN_HEIGHT = 140.dp
    val CARD_PADDING = 10.dp
    /** `.fh{height:20px;margin:0 0 7px;font-size:12px}`。 */
    val CARD_HEAD_HEIGHT = 20.dp
    val CARD_HEAD_BOTTOM = 7.dp
    val CARD_HEAD_GAP = 5.dp
    val CARD_HEAD_ICON = 14.dp
    val CARD_HEAD_ARROW = 14.dp
    /** 08：`.arr{opacity:.78}`。 */
    const val CARD_HEAD_ARROW_ALPHA = 0.78f

    // ───────────── 灵感卡 `.feature.quoteCard` ─────────────
    /** `--r2-quote-h:60px`，`object-position:50% 55%`。 */
    val QUOTE_ART_HEIGHT = 60.dp
    /** `.quoteCard h4{font-size:12px;line-height:1.55}`。 */
    val QUOTE_LINE_HEIGHT = 18.6.sp
    /** 四张宫格卡等高：引语区留足约 3 行，饰图才不会因引语长短而上下跳。 */
    val QUOTE_TEXT_MIN_HEIGHT = 56.dp
    val QUOTE_ART_GAP = 4.dp

    // ───────────── 最近人物卡 `.recent-person` ─────────────
    /** `--r2-avatar:53px;--r2-avatar-h:74px`，末条 `border-radius:24px!important`。 */
    val PERSON_PHOTO_WIDTH = 53.dp
    val PERSON_PHOTO_HEIGHT = 74.dp
    val PERSON_PHOTO_RADIUS = 24.dp
    val PERSON_ROW_GAP = 6.dp
    /** `.person-meta strong{font-size:14px;font-weight:650;line-height:1.25}`。 */
    const val PERSON_NAME_WEIGHT = 650
    val PERSON_NAME_SIZE = 14.sp
    val PERSON_NAME_LINE_HEIGHT = 17.5.sp
    /** `.person-meta small{font-size:9px;margin:3px 0;white-space:nowrap}`。 */
    val PERSON_BIO_MARGIN_VERTICAL = 3.dp
    /** `--r2-mini:32px`。 */
    /** `.lb-mini-arts .lb-art{width:var(--r2-mini)!important;height:var(--r2-mini)!important;aspect-ratio:1}`。 */
    val PERSON_MINI_ART = 32.dp
    /** `border-radius:22%!important`：32dp 的 22%，四角约 7dp。 */
    val PERSON_MINI_ART_RADIUS = 7.dp
    /** `border:1px solid #d8b98be6!important`：图鉴小图的细金边，原型固定值（不随主题）。 */
    val PERSON_MINI_ART_BORDER = Color(0xFFD8B98B).copy(alpha = 0.90f)
    /** `.lb-mini-arts{gap:3px;margin:2px 0 0}`。 */
    val PERSON_MINI_GAP = 3.dp
    val PERSON_MINI_TOP = 2.dp
    /** `.person-tags{gap:3px;margin:7px 0 0}`、`span{padding:3px 5px;border-radius:7px;font-size:9px}`。 */
    val PERSON_TAG_GAP = 3.dp
    val PERSON_TAG_TOP = 7.dp
    val PERSON_TAG_HORIZONTAL = 5.dp
    val PERSON_TAG_VERTICAL = 3.dp
    val PERSON_TAG_RADIUS = 7.dp

    // ───────────── 本周回顾卡 `.weekCard` ─────────────
    /** `.weekCard p{font-size:10px}`。 */
    val WEEK_MOTTO_SIZE = 10.sp
    /** 05：`.nums{left:-6px;top:8px}`。 */
    val WEEK_NUMS_TOP = 8.dp
    /** `.nums b{font-size:19px;line-height:1.1;margin-bottom:2px}`。 */
    val WEEK_NUM_SIZE = 19.sp
    val WEEK_NUM_BOTTOM = 2.dp
    /** `.nums small{font-size:9px;line-height:1.35}`。 */
    val WEEK_LABEL_SIZE = 9.sp
    val WEEK_LABEL_LINE_HEIGHT = 12.15.sp
    /** `.nums>div+div{border-left:1px solid color-mix(accent 24%)}`。 */
    const val WEEK_DIVIDER_ALPHA = 0.24f
    /** `.weekCard .wave{height:36px!important}`，`viewBox 0 0 160 42`。 */
    val WEEK_WAVE_HEIGHT = 36.dp

    // ───────────── 累计使用卡 `.r2-usage` ─────────────
    /** 05：`.r2-cost-ring{width:78px!important;height:78px!important}`，`viewBox 0 0 88 88`、`r=38.5`、`stroke-width=11`。 */
    val USAGE_RING_SIZE = 78.dp
    /** 环心到描边中心的半径占环宽的比例：38.5 / 88。 */
    const val USAGE_RING_RADIUS_RATIO = 38.5f / 88f
    /** 描边宽占环宽的比例：11 / 88。 */
    const val USAGE_RING_STROKE_RATIO = 11f / 88f
    /** `.r2-cost-ring b{font-size:12px;line-height:1.2}`。 */
    val USAGE_AMOUNT_SIZE = 12.sp
    /** B8：`.r2-cost-ring small{opacity:.9}`——环下「累计使用」小字比主值略淡。 */
    const val USAGE_CAPTION_ALPHA = 0.90f
    /** `.r2-cost-legend{gap:3px;font-size:9px}`、`b{font-size:10px}`。 */
    val USAGE_LEGEND_GAP = 3.dp
    val USAGE_LEGEND_DOT = 6.dp
    val USAGE_LEGEND_GAP_INNER = 4.dp
    val USAGE_SECTION_GAP = 5.dp

    // ───────────── 二级页 `.dpage.d5.polish` ─────────────
    /**
     * 浮层上沿露出下层封面的高度，不含状态栏：原型 `.dsurface{inset:40px 0 0}` 的 40px 里含 26px 状态栏，
     * 这里只取余下的 14dp。状态栏部分由 [homeTopInset] 在壳层不再代让时补上。
     */
    val SUBPAGE_TOP = 14.dp
    val SUBPAGE_RADIUS = 25.dp
    /** 原型 `.dveil{background:#21191f30}`（`lb-v32` 用 !important 盖掉了最初的毛玻璃版）：主题 dark 的 19%。 */
    const val VEIL_ALPHA = 0.19f
    /** `.polish .dtop{height:57px}`——[HomeRouteOverlayGestureTest] 以此值定位标题栏留白，改动须同步测试。 */
    val SUBPAGE_HEADER_HEIGHT = 57.dp
    /** `.dtop:before{width:34px;height:3px;top:5px;border-radius:5px}`。 */
    val SUBPAGE_GRIP_WIDTH = 34.dp
    val SUBPAGE_GRIP_HEIGHT = 3.dp
    val SUBPAGE_GRIP_TOP = 5.dp
    /** `.dtop button{width:37px;height:37px}`、`.ic{width:18px}`。 */
    val SUBPAGE_HEADER_BUTTON = 37.dp
    val SUBPAGE_HEADER_ICON = 18.dp
    val SUBPAGE_HEADER_HORIZONTAL = 12.dp
    /** `.polish .dscroll{padding:13px 13px 20px}`。 */
    val SUBPAGE_SCROLL_HORIZONTAL = 13.dp
    val SUBPAGE_SCROLL_TOP = 13.dp
    val SUBPAGE_SCROLL_BOTTOM = 20.dp
    /** `.dfoot{height:15px}`、`i{width:84px;height:3px}`。 */
    val SUBPAGE_FOOT_HEIGHT = 15.dp
    val SUBPAGE_FOOT_GRIP_WIDTH = 84.dp
    val SUBPAGE_FOOT_GRIP_HEIGHT = 3.dp
    /** `.cfg-footer{padding:10px 13px 5px;background:#fff1e9aa;border-top:1px solid}`。 */
    val SUBPAGE_FOOTER_PADDING_H = 13.dp
    val SUBPAGE_FOOTER_PADDING_TOP = 10.dp
    val SUBPAGE_FOOTER_PADDING_BOTTOM = 5.dp
    const val SUBPAGE_FOOTER_BG_ALPHA = 0.67f

    // ───────────── 二级页构件 ─────────────
    /** `.dtop .dtitle strong{font:550 15px var(--serif)}`、`small{font:9px Georgia;letter-spacing:1.4px}`。 */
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

    /** `.dseg{gap:3px;padding:3px;border-radius:12px;margin:0 0 12px}`、`button{padding:8px 3px;border-radius:8px;font-size:11px}`。 */
    val SEG_RADIUS = 12.dp
    val SEG_PADDING = 3.dp
    val SEG_GAP = 3.dp
    val SEG_BUTTON_HEIGHT = 30.dp
    val SEG_BUTTON_RADIUS = 8.dp
    val SEG_BUTTON_BOTTOM = 12.dp

    /** `.dhero{padding:18px 15px;min-height:115px;margin-bottom:12px;border-radius:15px}`。 */
    val HERO_PADDING_H = 15.dp
    val HERO_PADDING_V = 18.dp
    val HERO_MIN_HEIGHT = 115.dp
    val HERO_BOTTOM = 12.dp
    /** `.dhero .heroart{width:46%;opacity:.7;mask:linear-gradient(90deg,transparent,#000 38%)}`。 */
    const val HERO_ART_WIDTH = 0.46f
    const val HERO_ART_ALPHA = 0.7f
    /** `.dhero.flower .heroart{width:50%;opacity:.48;mask:radial-gradient(...)}`。 */
    const val HERO_FLOWER_WIDTH = 0.50f
    const val HERO_FLOWER_ALPHA = 0.48f
    /** `.dhero.hasart h2,.dhero.hasart p{max-width:74%}`。 */
    const val HERO_COPY_MAX_WIDTH = 0.74f
    /** `.dpage h2{font-size:22px;line-height:1.35}`（`.d5 .dhero h2` 为 21px）。 */
    val HERO_TITLE = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 21.sp,
        fontWeight = FontWeight(550),
        lineHeight = 28.35.sp
    )
    /** `.dtiny{font:10px/1.4 Georgia;letter-spacing:1.8px;text-transform:uppercase}`。 */
    val HERO_EYEBROW = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 10.sp,
        letterSpacing = 1.8.sp,
        lineHeight = 14.sp
    )
    /** `.dsub{font-size:11px;line-height:1.6}`。 */
    val HERO_BODY = TextStyle(fontFamily = LoveBrainType.BodySans, fontSize = 11.sp, lineHeight = 17.6.sp)
    val HERO_EYEBROW_BOTTOM = 7.dp
    val HERO_BODY_TOP = 7.dp

    /** 卡片 `.dcard/.dpanel/.drow`：`border-radius:15px`（`--rad`），`.dcard{padding:13px;margin-bottom:9px}`。 */
    val CARD_INNER_RADIUS = 15.dp
    val CARD_INNER_PADDING = 13.dp
    val CARD_INNER_BOTTOM = 9.dp
    /** `.dpanel{padding:12px;margin-bottom:10px}`。 */
    val PANEL_PADDING = 12.dp
    val PANEL_BOTTOM = 10.dp

    /** `.drow{gap:10px;padding:11px 10px;margin-bottom:7px}`、`.dpanel.flush .drow{padding:12px 10px}`。 */
    val ROW_GAP = 10.dp
    val ROW_PADDING_H = 10.dp
    val ROW_PADDING_V = 11.dp
    val ROW_FLUSH_PADDING_V = 12.dp
    val ROW_BOTTOM = 7.dp
    /** `.dface{border-radius:12px;border:1px solid #fffaf3}`（窄屏收成 47×52）。 */
    val PERSON_FACE_WIDTH = 47.dp
    val PERSON_FACE_HEIGHT = 52.dp
    val PERSON_FACE_RADIUS = 12.dp
    val PERSON_FACE_GAP = 11.dp
    /** `.drow .arr{margin-left:auto;display:flex}`、`.dperson{gap:11px}`。 */
    val ROW_TRAILING_GAP = 8.dp
    val ROW_ARROW = 16.dp

    /** `.dicon{width:34px;height:34px;border-radius:10px}`、`.ic{width:19px}`。 */
    val ICON_BOX = 34.dp
    val ICON_BOX_RADIUS = 10.dp
    val ICON_BOX_ICON = 19.dp

    /** `.dsec{margin:17px 2px 8px}`、`strong{font:550 15px var(--serif)}`、`small{font-size:10px}`。 */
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

    /** `.dtag{padding:4px 7px;border-radius:20px;font-size:10px;line-height:1.25;border:1px solid}`。 */
    val TAG_HORIZONTAL = 7.dp
    val TAG_VERTICAL = 4.dp
    val TAG_RADIUS = 20.dp

    /** `.dprimary/.dsecondary{border-radius:10px;padding:11px 12px;min-height:40px;font-size:12px}`。 */
    val BUTTON_RADIUS = 10.dp
    val BUTTON_PADDING_H = 12.dp
    val BUTTON_PADDING_V = 11.dp
    val BUTTON_MIN_HEIGHT = 40.dp
    /** `.dsecondary{background:#fff9f1a0;border:1px solid #fffaf3;box-shadow:inset 0 1px 0}`。 */
    const val SECONDARY_BG_ALPHA = 0.63f
    /** `.dsmallbtn{font-size:10px;min-height:30px;padding:5px 9px}`、`.ic{width:13px}`。 */
    val SMALL_BUTTON_MIN_HEIGHT = 30.dp
    val SMALL_BUTTON_PADDING_H = 9.dp
    val SMALL_BUTTON_PADDING_V = 5.dp
    val SMALL_BUTTON_ICON = 13.dp

    /** `.dswitch{width:37px;height:22px;border-radius:18px}`、`:after{width:16px;top:2px;left:2px}`、`.on:after{translateX(15px)}`。 */
    val SWITCH_WIDTH = 37.dp
    val SWITCH_HEIGHT = 22.dp
    val SWITCH_THUMB = 16.dp
    val SWITCH_THUMB_INSET = 2.dp
    val SWITCH_TRAVEL = 15.dp

    /** `.dcheck input{width:17px;height:17px}`。 */
    val CHECK_SIZE = 17.dp
    /** `.dappmark{width:34px;height:34px;border-radius:10px;font-size:14px;font-weight:650}`。 */
    val APP_MARK = 34.dp
    val APP_MARK_RADIUS = 10.dp

    /** `.exp-icon{width:29px;height:29px;border-radius:9px}`。 */
    val EXPENSE_ICON = 29.dp
    val EXPENSE_ICON_RADIUS = 9.dp
    /** `.expense-row{min-height:62px;padding:9px 1px;gap:8px}`。 */
    val EXPENSE_ROW_MIN_HEIGHT = 62.dp
    val EXPENSE_ROW_PADDING_V = 9.dp
    /** `.ledger-hero{padding:17px 15px;border-radius:16px;margin-bottom:10px}`。 */
    val LEDGER_PADDING_H = 15.dp
    val LEDGER_PADDING_V = 17.dp
    val LEDGER_RADIUS = 16.dp
    val LEDGER_BOTTOM = 10.dp
    /** `.ledger-hero img{width:45%;opacity:.45}`。 */
    const val LEDGER_ART_WIDTH = 0.45f
    const val LEDGER_ART_ALPHA = 0.45f
    /** `.ledger-hero>strong{font:500 35px/1.25 Georgia;letter-spacing:-.7px;margin:4px 0 10px}`。 */
    val LEDGER_AMOUNT = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 35.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.7).sp,
        lineHeight = 43.75.sp,
        fontFeatureSettings = LoveBrainType.TABULAR_NUMS
    )
    /** `.expense-box{padding:12px 10px;border-radius:12px;gap:5px}`、`b{font:500 24px Georgia}`。 */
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

    /** `.dnumber{font:500 27px/1.2 Georgia}`。 */
    val METRIC_NUMBER = TextStyle(
        fontFamily = LoveBrainType.DisplaySerif,
        fontSize = 27.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 32.4.sp,
        fontFeatureSettings = LoveBrainType.TABULAR_NUMS
    )
    /** `.dmetric{gap:4px}`、`.dsub{font-size:10px}`。 */
    val METRIC_GAP = 4.dp
    val METRIC_LABEL = TextStyle(fontFamily = LoveBrainType.BodySans, fontSize = 10.sp, lineHeight = 14.sp)
    /** `.dgrid{gap:6px}`。 */
    val METRIC_GRID_GAP = 6.dp
    /** `.dcard{padding:10px}`。 */
    val METRIC_PADDING = 10.dp

    /** `.dtimeline{border-left:1px solid;margin:10px 4px 0 8px;padding-left:14px}`、`.devent{margin:0 0 15px}`。 */
    val TIMELINE_LEFT = 8.dp
    val TIMELINE_RIGHT = 4.dp
    val TIMELINE_TOP = 10.dp
    val TIMELINE_PADDING_LEFT = 14.dp
    val TIMELINE_EVENT_BOTTOM = 15.dp
    val TIMELINE_DOT = 7.dp
    /** 轨道列宽：圆点 7dp 居于 x=3.5dp，与竖线同心。 */
    val TIMELINE_TRACK = 7.dp

    /** `.dquote{min-height:236px;padding:18px 17px 72px}`、`blockquote{font:500 24px/1.65 var(--serif)}`、`.qmark{font:65px/0.75 Georgia}`。 */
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

    /** `.theme-option{gap:11px;padding:10px;border-radius:12px}`、`.swatch{width:64px;height:46px;border-radius:9px}`。 */
    val THEME_OPTION_GAP = 11.dp
    val THEME_OPTION_PADDING = 10.dp
    val THEME_OPTION_RADIUS = 12.dp
    val THEME_SWATCH_WIDTH = 64.dp
    val THEME_SWATCH_HEIGHT = 46.dp
    val THEME_SWATCH_RADIUS = 9.dp
    /** `.swatch i{width:34px;height:23px;border-radius:7px;top:8px;left:7px}` 与 `i+i{top:18px;left:23px}`。 */
    val THEME_SWATCH_TILE_WIDTH = 34.dp
    val THEME_SWATCH_TILE_HEIGHT = 23.dp
    val THEME_SWATCH_TILE_RADIUS = 7.dp
    val THEME_SWATCH_TILE_FIRST = 7.dp to 8.dp
    val THEME_SWATCH_TILE_SECOND = 23.dp to 18.dp

    /** `.cfg-group{padding:13px;border-radius:13px}`、`.cfg-heading>span{font-size:13px;font-weight:650;gap:6px}`。 */
    val FORM_GROUP_PADDING = 13.dp
    val FORM_GROUP_RADIUS = 13.dp
    val FORM_GROUP_BOTTOM = 9.dp
    val FORM_HEADING = TextStyle(fontFamily = LoveBrainType.BodySans, fontSize = 13.sp, fontWeight = FontWeight(650), lineHeight = 18.sp)
    /** `.modelunit{border-radius:11px;padding:10px;margin:9px 0}`。 */
    val MODEL_UNIT_RADIUS = 11.dp
    val MODEL_UNIT_PADDING = 10.dp
    val MODEL_UNIT_TOP = 9.dp
    /** `.modelopts{gap:12px;margin:5px 0 2px;flex-wrap:wrap}`。 */
    val MODEL_OPTS_TOP = 5.dp
    val MODEL_OPTS_GAP = 12.dp
    /** `.dfgroup h3{font-size:15px;margin:0 0 9px}`、`.df{gap:5px;margin:9px 0;font-size:11px}`。 */
    val FIELD_GAP = 5.dp
    val FIELD_MARGIN = 9.dp

    // ═══════════════ 颜色派生（全部由 palette 计算） ═══════════════

    /** 首页整页底色：原型 `.phone:has(>.main .scene){background:var(--app-wall)}`——封面底部渐变正是融进 wall。 */
    fun pageBackground(palette: LoveBrainPalette): Color = palette.wall

    /**
     * 封面纵向遮罩（08-B 的第二层）：`linear-gradient(0deg, var(--app-wall) 0%, transparent 23%)`。
     * 0deg 指向上方，故底为 wall、23% 处已透明——封面底缘由此无缝融进 [pageBackground]。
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
     * 玻璃卡面（`home-legacy-base` 的 `.feature.glass`，特异性高于 `lb-r2` 的纯色渐变）：
     * `linear-gradient(135deg, --glass2, --glass 52%, card@34%)`，其中 `--glass2 = card@85%`、`--glass = card@58%`。
     * 卡片叠在 wall 底色之上，半透的 card 才透出墙色形成玻璃感。
     */
    fun glassFill(palette: LoveBrainPalette): Brush = Brush.linearGradient(
        0f to palette.card.copy(alpha = 0.85f),
        0.52f to palette.card.copy(alpha = 0.58f),
        1f to palette.card.copy(alpha = 0.34f)
    )

    /** 08-C：卡片边框 `color-mix(card 89%, line)`。 */
    fun cardBorder(palette: LoveBrainPalette): Color = lerp(palette.line, palette.card, 0.89f)

    /** `--edge:rgba(255,255,255,.82)`：启动卡与工具条的玻璃白边。 */
    val GLASS_EDGE: Color = Color.White.copy(alpha = 0.82f)

    /** `.launch{border:1.5px solid #fffdf4e6}`。 */
    val LAUNCH_BORDER_COLOR: Color = Color(0xFFFFFDF4).copy(alpha = 0.90f)

    /** `.launch` 柔光环 `0 0 0 2px #e7bfb83b`，用 accent 低透明近似。 */
    const val LAUNCH_HALO_ALPHA = 0.23f

    /** 状态灯三色（原型 `.dot.green/.amber/.gray`），由 palette 语义色给出。 */
    object Lamp {
        val GREEN: Color = Color(0xFF78956C)
        val AMBER: Color = Color(0xFFC19A5F)
        val GRAY: Color = Color(0xFFA18D96)
    }

    /** 状态词颜色：08-D `color-mix(dark 85%, paper)`。 */
    fun stateText(palette: LoveBrainPalette): Color = lerp(palette.dark, palette.paper, 0.15f)

    /** 正文次级色：`--sub: color-mix(ink 68%, paper)`。 */
    fun subText(palette: LoveBrainPalette): Color = lerp(palette.dark, palette.paper, 0.32f)

    /** 08-D：卡片内说明文字 `color-mix(dark 82%, paper)`。 */
    fun cardSubText(palette: LoveBrainPalette): Color = lerp(palette.dark, palette.paper, 0.18f)

    /** 启动卡状态灯 6dp。 */
    val LAUNCH_LAMP = 6.dp
}
