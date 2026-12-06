package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.PersonPalette

/**
 * 知识库视觉规格单一事实源：几何逐值转录自 Phase 7.8 `knowledge.html` 的最终级联，CSS px 1:1 落为 dp。
 *
 * 级联顺序（决定谁覆盖谁）：
 * `01-original`（人物海报卡、列表顶栏、抽屉基础层——这三块自此再未被覆盖）→ `03-lb-v32`（字面色槽化、详情 Tab 卡片）
 * → `04-lb-r2`（详情封面一度全出血 270px）→ `05-cover-alignment`（**详情终态**：纸色顶栏 + 177px 圆角封面）
 * → `06-plan-a`（图鉴去底板）→ `07-ring-position`（能量环并入名字块、图鉴收为 2 枚）→ `08-avatar-rail`。
 * Why 顺序要紧：`03`/`04` 里详情封面的 210px / 270px 都已被 `05` 的 `177px!important` 覆盖，照中间层写就会做错。
 *
 * 颜色只取 [LoveBrainPalette] 八色槽、[PersonPalette] 与 [KnowledgeInk] 的弱化墨色。压在照片与立绘上的遮罩墨色是
 * 中性深色、五主题恒定，按原型字面值保留。换算：CSS px = dp，font-size px = sp。
 */
internal object KnowledgeSpec {
    // ───────────── 页面留白与安全区 ─────────────
    /** 列表 `.main{padding:10px 13px 20px}` 的上内边距。 */
    val PAGE_TOP: Dp = 10.dp
    /** 列表 `.main` 的左右内边距。 */
    val PAGE_HORIZONTAL: Dp = 13.dp
    /** 列表 `.main` 的下内边距。 */
    val PAGE_BOTTOM: Dp = 20.dp
    /** 详情内容区 `.content{padding:12px 12px 19px}` 的左右内边距。 */
    val DETAIL_HORIZONTAL: Dp = 12.dp

    // ───────────── 列表顶栏 `.header` ─────────────
    /** `.header{margin:9px 0 23px}` 的上边距。 */
    val HEADER_TOP: Dp = 9.dp
    /** `03-lb-v32` 把下边距收到 `margin-bottom:20px!important`。 */
    val HEADER_BOTTOM: Dp = 20.dp
    /** `.header-actions .add{width:38px;height:38px;border:0;border-radius:12px;background:transparent}`。 */
    val HEADER_BUTTON: Dp = 38.dp
    /** `.header-actions .add{border-radius:12px}`（无边框无底色，圆角只在按压反馈时可见）。 */
    val HEADER_BUTTON_RADIUS: Dp = 12.dp
    /** `.header-actions.naked{gap:2px}`。 */
    val HEADER_BUTTON_GAP: Dp = 2.dp
    /** `.header-actions.naked .add svg{width:23px;height:23px}`。 */
    val HEADER_ICON: Dp = 23.dp
    /** `stroke-width:1.55`。 */
    const val HEADER_ICON_STROKE: Float = 1.55f
    /** `.eyebrow{font-size:8px;letter-spacing:2px;margin-bottom:5px}`：未声明字族，继承 sans。 */
    val EYEBROW: TextStyle = TextStyle(fontSize = 8.sp, lineHeight = 11.sp, letterSpacing = 2.sp)
    /** `.eyebrow{margin-bottom:5px}`。 */
    val EYEBROW_BOTTOM: Dp = 5.dp
    /** `.heading{font:27px/1.3 Georgia}`；`03` 把 `.heading` 的字重钉为 500、字距收到 `.5px`（`.phone :is(...)` 特异性更高）。 */
    val HEADING: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 27.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp, lineHeight = 35.sp)

    // ───────────── 分区标 `.section` ─────────────
    /** `.section{margin:0 2px 10px}`。 */
    val SECTION_HORIZONTAL: Dp = 2.dp
    /** `.section` 的下边距。 */
    val SECTION_BOTTOM: Dp = 10.dp
    /** `.otherhead{margin-top:22px}`：「人物收藏」分区标与上方大卡的间距。 */
    val SECTION_OTHER_TOP: Dp = 22.dp
    /** `.section{font-size:10px;letter-spacing:.7px}`。 */
    val SECTION: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 0.7.sp)
    /** `.count{font-size:9px;letter-spacing:1.2px;font-family:Georgia,serif}`。 */
    val SECTION_COUNT: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 9.sp, lineHeight = 12.sp, letterSpacing = 1.2.sp)

    // ───────────── 人物海报卡 `.card` ─────────────
    /** `.hero{height:232px}`（置顶大卡）。 */
    val HERO_HEIGHT: Dp = 232.dp
    /** `.hero{border-radius:17px}`。 */
    val HERO_RADIUS: Dp = 17.dp
    /** `.grid .card{height:190px}`（双列小卡）（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：180px。 */
    val GRID_HEIGHT: Dp = 190.dp
    /** `.card{border-radius:13px}`。 */
    val GRID_RADIUS: Dp = 13.dp
    /** `.grid{gap:10px}`（双列小卡的行列间距）。 */
    val GRID_GAP: Dp = 10.dp
    /** `.card{box-shadow:0 3px 9px #4f344915}`：y 偏移落为 elevation。 */
    val CARD_ELEVATION: Dp = 3.dp
    /** `.card` 投影色。 */
    val CARD_SHADOW: Color = Color(0xFF4F3449).copy(alpha = 0x15 / 255f)
    /** `.hero .portrait{right:25%}`：大卡立绘只铺左侧 75%，右侧露出人物主色底。 */
    const val HERO_PORTRAIT_END: Float = 0.75f
    /** `.hero .portrait{mask:linear-gradient(90deg,#000 65%,#000b 82%,transparent 100%)}` 的实心段终点。 */
    const val HERO_PORTRAIT_MASK_SOLID: Float = 0.65f
    /** 同上羽化中点（不透明度 0x0b）。 */
    const val HERO_PORTRAIT_MASK_MID: Float = 0.82f
    /** 同上羽化中点的不透明度。 */
    const val HERO_PORTRAIT_MASK_MID_ALPHA: Float = 0x0B / 255f
    /** `.card:before{linear-gradient(90deg,transparent 25%,#4a304c12 47%,#38283f9c 75%,#362639b8)}` 的 75% 处。 */
    const val SHADE_RIGHT_1: Float = 0x9C / 255f
    /** 同上 100% 处。 */
    const val SHADE_RIGHT_2: Float = 0xB8 / 255f
    /** 卡上叠印文字的暖白（`.card{color:#fffaf6}`）。 */
    val CARD_INK: Color = Color(0xFFFFFAF6)
    /** `.bio{color:#fff7f1dc}`。 */
    val CARD_INK_SOFT: Color = Color(0xFFFFF7F1).copy(alpha = 0xDC / 255f)
    /** `.pinned{color:#fff7f0ed}`。 */
    val PINNED_INK: Color = Color(0xFFFFF7F0).copy(alpha = 0xED / 255f)
    /** 雷达网格环 `stroke:#fff6f1;stroke-opacity:.28`。 */
    val RADAR_GRID: Color = Color(0xFFFFF6F1).copy(alpha = 0.28f)
    /** 雷达轴线 `stroke-opacity:.23`。 */
    val RADAR_AXIS: Color = Color(0xFFFFF6F1).copy(alpha = 0.23f)
    /** 雷达维度标签 `fill:#fff9f3;opacity:.95`。 */
    val RADAR_LABEL: Color = Color(0xFFFFF9F3).copy(alpha = 0.95f)
    /** 「待分析」外五边形 `stroke-opacity:.45;stroke-dasharray:3 3`。 */
    val RADAR_PENDING: Color = Color(0xFFFFF6F1).copy(alpha = 0.45f)
    /** 「待分析」内五边形 `stroke-opacity:.2`。 */
    val RADAR_PENDING_INNER: Color = Color(0xFFFFF6F1).copy(alpha = 0.20f)
    /** `.pending-radar{color:#fff4edc4;font-size:9px}`。 */
    val RADAR_PENDING_TEXT: Color = Color(0xFFFFF4ED).copy(alpha = 0xC4 / 255f)
    /** `.pending-radar{color:#fff4edc4;font-size:9px}`（「待分析」文字）。 */
    val RADAR_PENDING_STYLE: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 11.sp, color = RADAR_PENDING_TEXT)
    /** `.phase{top:10px;left:10px}`。 */
    val PHASE_OFFSET: Dp = 10.dp
    /** `.phase{padding:5px 7px}`。 */
    val PHASE_PADDING_H: Dp = 7.dp
    /** `.phase{padding:5px 7px}`。 */
    val PHASE_PADDING_V: Dp = 5.dp
    /** `.phase{border-radius:5px}`。 */
    val PHASE_RADIUS: Dp = 5.dp
    /** `.phase{background:#fff9f3ed}`（米白底）。 */
    val PHASE_BACKGROUND: Color = Color(0xFFFFF9F3).copy(alpha = 0xED / 255f)
    /** `.phase:before{height:5px;width:5px;border-radius:50%}`，颜色同文字取人物 ink。 */
    val PHASE_DOT: Dp = 5.dp
    /** `.phase:before{opacity:.65}`，颜色取人物 `--ink`。 */
    const val PHASE_DOT_ALPHA: Float = 0.65f
    /** `.phase{gap:4px}`。 */
    val PHASE_DOT_GAP: Dp = 4.dp
    /** `.phase{font-size:9px;font-weight:650;letter-spacing:.5px;color:var(--ink)}`——卡片内联了 `--ink:${p.ink}`，取**人物** ink 而非主题 dark。 */
    val PHASE: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    /** `.pinned{right:11px;top:12px}`。 */
    val PINNED_END: Dp = 11.dp
    /** `.pinned{top:12px}`。 */
    val PINNED_TOP: Dp = 12.dp
    /** `.pinned svg{height:11px;width:11px;stroke-width:1.4}`。 */
    val PINNED_ICON: Dp = 11.dp
    /** `.pinned svg{stroke-width:1.4}`。 */
    const val PINNED_ICON_STROKE: Float = 1.4f
    /** `.pinned{gap:3px}`。 */
    val PINNED_GAP: Dp = 3.dp
    /** 置顶图钉 `viewBox 0 0 16 16` 的 path（逐字取自 `card()`）。 */
    const val PINNED_PATH: String = "M5 2h6l-1 5 3 3H3l3-3-1-5M8 10v5"
    /** `.pinned{text-shadow:0 1px 5px #392b3d55}`。 */
    val PINNED_SHADOW: Color = Color(0xFF392B3D).copy(alpha = 0x55 / 255f)
    /** `.pinned{font-size:9px;letter-spacing:.5px;text-shadow:0 1px 5px #392b3d55}`。 */
    val PINNED_STYLE: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 11.sp, letterSpacing = 0.5.sp, color = PINNED_INK, shadow = Shadow(color = PINNED_SHADOW, offset = Offset(0f, 1f), blurRadius = 5f))
    /** `.identity{bottom:13px;left:10px;right:7px}`。 */
    val IDENTITY_BOTTOM: Dp = 13.dp
    /** `.identity{left:10px}`。 */
    val IDENTITY_START: Dp = 10.dp
    /** `.grid .identity{right:48px}`：小卡名字块给右下 48px 雷达让位（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：42px。 */
    val GRID_IDENTITY_END: Dp = 48.dp
    /** `.hero .identity{left:15px;bottom:19px;right:43%}`。 */
    val HERO_IDENTITY_START: Dp = 15.dp
    /** `.hero .identity{bottom:19px}`。 */
    val HERO_IDENTITY_BOTTOM: Dp = 19.dp
    /** `.hero .identity{right:43%}`。 */
    const val HERO_IDENTITY_END_FRACTION: Float = 0.43f
    /** `.name{font:19px/1.25 Georgia;letter-spacing:1px;font-weight:500}`；`03` 的 `.phone :is(.name,…){letter-spacing:.5px}` 覆盖了大小卡的 1px / 1.6px。 */
    val CARD_NAME: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 19.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp, lineHeight = 24.sp)
    /** `.hero .name{font-size:28px}`；字距同被 `03` 收为 `.5px`。 */
    val HERO_NAME: TextStyle = CARD_NAME.copy(fontSize = 28.sp, lineHeight = 35.sp)
    /** `.bio{font-size:9px;line-height:1.5}`。 */
    val CARD_BIO: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 14.sp)
    /** `.hero .bio{font-size:10px}`（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：9px。 */
    val HERO_BIO: TextStyle = CARD_BIO.copy(fontSize = 10.sp, lineHeight = 15.sp)
    /** `.bio{margin-top:5px}`。 */
    val BIO_TOP: Dp = 5.dp
    /** `.tags{margin-top:7px;gap:3px}`。 */
    val TAGS_TOP: Dp = 7.dp
    /** `.tags{gap:3px}`。 */
    val TAG_GAP: Dp = 3.dp
    /** `.tag{padding:3px 5px}`（小卡与预览卡；大卡另见 HERO_TAG_PADDING_*）。 */
    val TAG_PADDING_H: Dp = 5.dp
    /** `.tag{padding:3px 5px}`。 */
    val TAG_PADDING_V: Dp = 3.dp
    /** `.tag{border-radius:4px}`。 */
    val TAG_RADIUS: Dp = 4.dp
    /** `.tag{border:1px solid #fff9f43e}`。 */
    val TAG_BORDER: Color = Color(0xFFFFF9F4).copy(alpha = 0x3E / 255f)
    /** `.tag{border:1px solid #fff9f43e}`。 */
    val TAG_BORDER_WIDTH: Dp = 1.dp
    /** `.tag{color:#fff9f4}`。 */
    val TAG_INK: Color = Color(0xFFFFF9F4)
    /** `.tag{background:#ffffff13}`。 */
    val TAG_BACKGROUND: Color = Color.White.copy(alpha = 0x13 / 255f)
    /** `.tag{font-size:8px;line-height:1.25}`（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：7px / padding 3px。 */
    val TAG: TextStyle = TextStyle(fontSize = 8.sp, lineHeight = 10.sp)
    /** `.hero .tag{font-size:9px;padding:4px 6px}`（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：8px。 */
    val HERO_TAG: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 11.sp)
    /** `.hero .tag{padding:4px 6px}`。 */
    val HERO_TAG_PADDING_H: Dp = 6.dp
    /** `.hero .tag{padding:4px 6px}`。 */
    val HERO_TAG_PADDING_V: Dp = 4.dp
    /** `.radarbox{right:5px;bottom:11px;width:48px;height:48px}`（小卡紧凑雷达）（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：42px。 */
    val RADAR_SIZE: Dp = 48.dp
    /** `.radarbox{right:5px}`。 */
    val RADAR_END: Dp = 5.dp
    /** `.radarbox{bottom:11px}`。 */
    val RADAR_BOTTOM: Dp = 11.dp
    /** `.hero .radarbox{right:8px;bottom:12px;width:111px;height:111px}`（大卡带标签雷达）（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：98px。 */
    val RADAR_HERO_SIZE: Dp = 111.dp
    /** `.hero .radarbox{right:8px}`（`01` 末尾的 `@media(max-width:340px)` 把它改成了窄屏值，App 以 ≥360dp 的常规屏为准，取媒体查询之外的首次声明）：6px。 */
    val RADAR_HERO_END: Dp = 8.dp
    /** `.hero .radarbox{bottom:12px}`。 */
    val RADAR_HERO_BOTTOM: Dp = 12.dp
    /** `.preview .card{width:143px;height:158px}`（编辑抽屉里的实时预览卡）。 */
    val PREVIEW_WIDTH: Dp = 143.dp
    /** `.preview .card{height:158px}`。 */
    val PREVIEW_HEIGHT: Dp = 158.dp
    /** `.preview{justify-content:center;margin:0 0 10px}`。 */
    val PREVIEW_BOTTOM: Dp = 10.dp
    /** `.preview .card .identity{right:45px}`。 */
    val PREVIEW_IDENTITY_END: Dp = 45.dp
    /** `.preview .radarbox{width:44px;height:44px}`。 */
    val PREVIEW_RADAR_SIZE: Dp = 44.dp
    /** `.preview .name{font-size:18px}`（行高 1.25×18≈23）。 */
    val PREVIEW_NAME: TextStyle = CARD_NAME.copy(fontSize = 18.sp, lineHeight = 23.sp)
    /** 预览卡不带 `.hero` / `.grid` 类，标签沿用基础 `.tag{font-size:8px;padding:3px 5px}`。 */
    val PREVIEW_TAG: TextStyle = TextStyle(fontSize = 8.sp, lineHeight = 10.sp)
    /** 雷达维度标签 `font-size:9.5`（`viewBox 0 0 140 130` 的用户单位）。 */
    const val RADAR_LABEL_SIZE: Float = 9.5f
    /** 小卡数据多边形 `stroke-width:2.5`；大卡为 1.7。 */
    const val RADAR_STROKE: Float = 2.5f
    /** 大卡数据多边形 `stroke-width:1.7`。 */
    const val RADAR_HERO_STROKE: Float = 1.7f
    /** 数据多边形 `fill-opacity:.28`。 */
    const val RADAR_FILL_ALPHA: Float = 0.28f
    /** 大卡同值（`v=1` 时两者都是 .28）。 */
    const val RADAR_FILL_ALPHA_HERO: Float = 0.28f
    /** 数据点半径（小卡 2.7、大卡 2）。 */
    const val RADAR_DOT: Float = 2.7f
    /** 大卡数据点半径。 */
    const val RADAR_DOT_HERO: Float = 2f
    /** 雷达 `viewBox 0 0 140 130`。 */
    const val RADAR_VIEW_W: Float = 140f
    /** 雷达 `viewBox` 高。 */
    const val RADAR_VIEW_H: Float = 130f
    /** 雷达圆心。 */
    const val RADAR_VIEW_CX: Float = 70f
    /** 雷达圆心。 */
    const val RADAR_VIEW_CY: Float = 65f
    /** 小卡数据区半径；大卡 35（标签环 54）。 */
    const val RADAR_VIEW_R: Float = 53f
    /** 大卡数据区半径。 */
    const val RADAR_VIEW_R_HERO: Float = 35f
    /** 大卡标签半径。 */
    const val RADAR_VIEW_LABEL_R: Float = 54f

    // ───────────── 空态 `.empty-state` ─────────────
    /** `.empty-state{min-height:470px}`。 */
    val EMPTY_MIN_HEIGHT: Dp = 470.dp
    /** `.empty-state{gap:12px}`。 */
    val EMPTY_GAP: Dp = 12.dp
    /** `.empty-state{padding:15px}`。 */
    val EMPTY_PADDING: Dp = 15.dp
    /** `.empty-state h2{font:23px Georgia;font-weight:500}`。 */
    val EMPTY_TITLE: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 23.sp, fontWeight = FontWeight.Medium, lineHeight = 30.sp)
    /** `.empty-state p{font-size:12px;line-height:1.65}`。 */
    val EMPTY_BODY: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 20.sp)
    /** `.empty-state p{margin:0 0 10px}`。 */
    val EMPTY_BODY_BOTTOM: Dp = 10.dp
    /** `.empty-art{width:132px;height:112px}`。 */
    val EMPTY_ART_WIDTH: Dp = 132.dp
    /** `.empty-art{height:112px}`。 */
    val EMPTY_ART_HEIGHT: Dp = 112.dp
    /** `.empty-art{margin:0 0 12px}`。 */
    val EMPTY_ART_BOTTOM: Dp = 12.dp
    /** `.empty-art .paper{width:74px;height:98px;border-radius:11px}`。 */
    val EMPTY_PAPER_WIDTH: Dp = 74.dp
    /** `.empty-art .paper{height:98px}`。 */
    val EMPTY_PAPER_HEIGHT: Dp = 98.dp
    /** `.empty-art .paper{border-radius:11px}`。 */
    val EMPTY_PAPER_RADIUS: Dp = 11.dp
    /** 后一张纸片 `transform:rotate(-12deg)`。 */
    const val EMPTY_PAPER_BACK_ROTATION: Float = -12f
    /** 前一张纸片 `transform:rotate(11deg)`。 */
    const val EMPTY_PAPER_FRONT_ROTATION: Float = 11f
    /** `.empty-art .paper:last-child svg{width:34px;height:34px;stroke-width:1.3}`。 */
    val EMPTY_ART_ICON: Dp = 34.dp
    /** `#ead4e0` 拟合为 accent 82% + paper，五主题最大通道误差 9/255。 */
    const val EMPTY_PAPER_BACK_ACCENT_FRACTION: Float = 0.82f
    /** `#e2cbd8` 拟合为 accent 76% + paper，最大通道误差 9/255。 */
    const val EMPTY_PAPER_EDGE_ACCENT_FRACTION: Float = 0.76f
    /** `#b590a5` 拟合为 accent 37% + paper，最大通道误差 13/255。 */
    const val EMPTY_PAPER_ICON_ACCENT_FRACTION: Float = 0.37f
    /** `.empty-art .paper{left:15px;top:3px}`。 */
    val EMPTY_PAPER_BACK_START: Dp = 15.dp
    /** `.empty-art .paper{top:3px}`。 */
    val EMPTY_PAPER_BACK_TOP: Dp = 3.dp
    /** `.empty-art .paper:last-child{left:44px;top:5px}`。 */
    val EMPTY_PAPER_FRONT_START: Dp = 44.dp
    /** `.empty-art .paper:last-child{top:5px}`。 */
    val EMPTY_PAPER_FRONT_TOP: Dp = 5.dp
    /** `.empty-art .paper{border:1px solid #e2cbd8}`。 */
    val EMPTY_PAPER_BORDER_WIDTH: Dp = 1.dp
    /** `.empty-art svg{stroke-width:1.3}`。 */
    const val EMPTY_PAPER_ICON_STROKE: Float = 1.3f

    // ───────────── 详情顶栏 `.topline`（`05-cover-alignment` 终态） ─────────────
    /** `.phone.detail-system>.topline{display:grid;grid-template-columns:36px 1fr 36px;height:39px;padding:0 12px;border-bottom:1px solid var(--app-line)}`。 */
    val TOP_BAR_HEIGHT: Dp = 39.dp
    /** `.topline{border-bottom:1px solid var(--app-line)}`；Tab 轨道与补充条的上沿线同为此值。 */
    val TOP_BAR_LINE_HEIGHT: Dp = 1.dp
    /** `.topline{grid-template-columns:36px 1fr 36px}`：两侧按钮槽宽。 */
    val TOP_BAR_SIDE: Dp = 36.dp
    /** `.topline{padding:0 12px}`。 */
    val TOP_BAR_HORIZONTAL: Dp = 12.dp
    /** `.topline .iconbtn{width:36px;height:32px;padding:7px;border-radius:0;background:transparent;border:0;box-shadow:none}`。 */
    val TOP_BAR_BUTTON_HEIGHT: Dp = 32.dp
    /** `.topline .iconbtn .icon{width:18px;height:18px}`。 */
    val TOP_BAR_ICON: Dp = 18.dp
    /** `.detail-system .icon{stroke-width:1.7}`。 */
    const val TOP_BAR_ICON_STROKE: Float = 1.7f
    /** `.topline span{font-size:13px;color:var(--app-accent);font-weight:400}`（标题「人物志」）。 */
    val TOP_BAR_TITLE: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)

    // ───────────── 详情封面 `.coverblock` / `.cover-art`（`05` 终态） ─────────────
    /** `.coverblock{padding:10px 12px 0;background:var(--app-paper)}`。 */
    val COVER_TOP: Dp = 10.dp
    /** `.coverblock{padding:10px 12px 0}`：封面卡左右内嵌 12px。 */
    val COVER_HORIZONTAL: Dp = 12.dp
    /** `.cover-art{height:177px!important}`。 */
    val COVER_HEIGHT: Dp = 177.dp
    /** `.cover-art{border-radius:14px!important;overflow:hidden}`。 */
    val COVER_RADIUS: Dp = 14.dp
    /** `.cover-art{padding:17px}`。 */
    val COVER_PADDING: Dp = 17.dp
    /** `.cover-art .artimg{inset:0 0 0 35%!important}`：立绘从 35% 起铺到右缘。 */
    const val COVER_ART_START: Float = 0.35f
    /** `.artimg{mask-image:linear-gradient(90deg,transparent 0,#000 36%)}`：立绘左缘向左羽化融进房间底图。 */
    const val COVER_ART_MASK_SOLID: Float = 0.36f
    /** `.artimg img{object-position:center 25%!important}`。 */
    const val COVER_ART_ALIGNMENT_Y: Float = 0.25f
    /** `.cover-art:after{linear-gradient(90deg,var(--app-dark) 0%,transparent 73%),linear-gradient(0deg,#24192355,transparent 75%)}`。 */
    const val COVER_SHADE_END: Float = 0.73f
    /** `.cover-art:after` 第二层的墨色。 */
    val COVER_BOTTOM_SHADE: Color = Color(0xFF241923).copy(alpha = 0x55 / 255f)
    /** `linear-gradient(0deg,#24192355,transparent 75%)`：自底起 25% 内由墨色渐透明。 */
    const val COVER_BOTTOM_SHADE_START: Float = 0.25f
    /** 花枝装饰 `.decor g{stroke:#fff6ef;stroke-width:.7;opacity:.5}`。 */
    val DECOR_INK: Color = Color(0xFFFFF6EF).copy(alpha = 0.50f)
    /** `.decor g{stroke-width:.7}`。 */
    const val DECOR_STROKE: Float = 0.7f
    /** `.decor{viewBox 0 0 340 170;preserveAspectRatio:none}`。 */
    const val DECOR_VIEW_W: Float = 340f
    /** `.decor` 的 viewBox 高。 */
    const val DECOR_VIEW_H: Float = 170f
    /** `.cover-art .phase{top:10px;right:10px}`。 */
    val COVER_PHASE_OFFSET: Dp = 10.dp
    /** `.cover-art .phase{padding:5px 8px}`。 */
    val COVER_PHASE_PADDING_H: Dp = 8.dp
    /** `.cover-art .phase{padding:5px 8px}`。 */
    val COVER_PHASE_PADDING_V: Dp = 5.dp
    /** `.cover-art .phase{border-radius:6px;border:0}`。 */
    val COVER_PHASE_RADIUS: Dp = 6.dp
    /** `.cover-art .phase{background:#fffaf4!important}`（米白底）。 */
    val COVER_PHASE_BACKGROUND: Color = Color(0xFFFFFAF4)
    /** `.cover-art .phase{font-size:10px!important;color:var(--app-accent)!important}`，字重 650。 */
    val COVER_PHASE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    /** `.cover-art .phase:before{display:inline-block;background:currentColor}`：5px 圆点，颜色随文字（accent）。 */
    val COVER_PHASE_DOT: Dp = 5.dp
    /** `.cover-art .nameblock{left:16px;top:17px}`（最后一条 `05` 规则）。 */
    val NAMEBLOCK_START: Dp = 16.dp
    /** `.cover-art .nameblock{top:17px}`。 */
    val NAMEBLOCK_TOP: Dp = 17.dp
    /** `.nameblock{max-width:65%!important}`。 */
    const val NAMEBLOCK_MAX_FRACTION: Float = 0.65f
    /** `07`：`.kb-name-with-ring{max-width:min(65%,calc(100% - 112px))!important}`——给右上角阶段标让位。 */
    val NAMEBLOCK_RESERVE_END: Dp = 112.dp
    /** `.nameblock h2{font-size:28px;font-weight:500;line-height:1.15;margin-bottom:5px}` + `.nameblock{text-shadow:0 2px 6px #0005}`。 */
    val COVER_NAME: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 28.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp, lineHeight = 32.sp, shadow = Shadow(color = Color.Black.copy(alpha = 0x33 / 255f), offset = Offset(0f, 2f), blurRadius = 6f))
    /** `.kb-name-copy p{font-size:11px;white-space:nowrap}`（副签名，与名字块共用 `text-shadow`）。 */
    val COVER_TRAIT: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, shadow = Shadow(color = Color.Black.copy(alpha = 0x33 / 255f), offset = Offset(0f, 2f), blurRadius = 6f))
    /** `.nameblock p{opacity:.92}`：签名的整体不透明度。 */
    const val COVER_TRAIT_ALPHA: Float = 0.92f
    /** `.nameblock h2{margin:0 0 5px}`。 */
    val NAMEBLOCK_TRAIT_TOP: Dp = 5.dp
    /** `.nameblock{color:#fffaf6}`：封面白字固定暖白。 */
    val COVER_INK: Color = Color(0xFFFFFAF6)
    /** `07`：`.kb-name-with-ring{--kb-ring-size:60px}`。 */
    val RING_SIZE: Dp = 60.dp
    /** `07`：`--kb-ring-gap:16px`（名字块与能量环的间距）。 */
    val NAME_RING_GAP: Dp = 16.dp
    /** `.kb-cover-ring::before{-webkit-mask:radial-gradient(circle closest-side,transparent 82.5%,#000 83.5%)}`：环带内沿。 */
    const val RING_INNER_FRACTION: Float = 0.835f
    /** `.kb-ring-text b{font:500 17px/1 Georgia}` 被 `07` 收为 `clamp(13px,3.8vw,16px)`（原型 365 宽视口 ≈ 14.8px）；`text-shadow:0 1px 3px #0009`。 */
    val RING_VALUE: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 15.sp, shadow = Shadow(color = Color.Black.copy(alpha = 0x60 / 255f), offset = Offset(0f, 1f), blurRadius = 3f))
    /** `.kb-ring-text small{font-size:9px;line-height:1.1}`；`text-shadow:0 1px 3px #0009`。 */
    val RING_NOTE: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 10.sp, shadow = Shadow(color = Color.Black.copy(alpha = 0x60 / 255f), offset = Offset(0f, 1f), blurRadius = 3f))
    /** `.kb-ring-text{gap:2px}`（数值与结论的行距）。 */
    val RING_TEXT_GAP: Dp = 2.dp
    /** `07`：`.kb-ring-text b,small{color:#fffaf6}`。 */
    val RING_INK: Color = Color(0xFFFFFAF6)
    /** `.kb-in-cover{left:13px;bottom:13px}`（封面左下角图鉴）。 */
    val EXHIBIT_START: Dp = 13.dp
    /** `.kb-in-cover{bottom:13px}`。 */
    val EXHIBIT_BOTTOM: Dp = 13.dp
    /** `06`：`--a-size:clamp(50px,18vw,68px)` 的下限。 */
    val EXHIBIT_SIZE_MIN: Dp = 50.dp
    /** `06`：`--a-size:clamp(50px,18vw,68px)` 的上限；实际取屏宽 18%。 */
    val EXHIBIT_SIZE_MAX: Dp = 68.dp
    /** `06`：`18vw`（App 内 `.phone` 占满屏宽，vw 即屏宽）。 */
    const val EXHIBIT_SIZE_WIDTH_FRACTION: Float = 0.18f
    /** `06`：`.kb-in-cover{gap:5px}`。 */
    val EXHIBIT_GAP: Dp = 5.dp
    /** `06`：`.lb-art{border-radius:22%!important}`。 */
    const val EXHIBIT_CORNER_FRACTION: Float = 0.22f
    /** `06`：`.lb-art{border:1px solid #d8b98be6!important}`（细金边）。 */
    val EXHIBIT_BORDER: Color = Color(0xFFD8B98B).copy(alpha = 0xE6 / 255f)
    /** `06`：`.lb-art{border:1px solid …}`。 */
    val EXHIBIT_BORDER_WIDTH: Dp = 1.dp
    /** 原型 `unknownArt()`：`<circle r=23 fill=#bba0b52a>`。 */
    val EXHIBIT_UNKNOWN_PLATE: Color = Color(0xFFBBA0B5).copy(alpha = 0x2A / 255f)
    /** 原型 `unknownArt()`：虚线圆与问号的描边色 `#bda6b6`。 */
    val EXHIBIT_UNKNOWN_INK: Color = Color(0xFFBDA6B6)
    /** 原型 `unknownArt()`：`stroke-dasharray` 的实段 3（80×66 viewBox 单位）。 */
    const val EXHIBIT_UNKNOWN_DASH_ON: Float = 3f
    /** 同上虚段。 */
    const val EXHIBIT_UNKNOWN_DASH_OFF: Float = 4f
    /** 原型 `unknownArt()`：问号路径 `stroke-width` 为 3。 */
    const val EXHIBIT_UNKNOWN_STROKE: Float = 3f
    /** 封面花枝 `<g>` 的 `opacity` 为 .5。 */
    const val DECOR_GROUP_OPACITY: Float = 0.50f

    // ───────────── Tab 轨道 `.tabrail` ─────────────
    /** `.tabrail{margin-top:4px!important}`（`05`）。 */
    val TAB_RAIL_TOP: Dp = 4.dp
    /** `05`：`.phone.detail-system .tabrail{padding:11px 12px 9px!important}`——它比 `04` 的 `padding-top:5px` 更晚加载，终态是 11 而不是 5。 */
    val TAB_RAIL_PADDING_TOP: Dp = 11.dp
    /** `.tabrail{padding:11px 12px 9px}`。 */
    val TAB_RAIL_HORIZONTAL: Dp = 12.dp
    /** `.tabrail{padding-bottom:9px;border-bottom:1px solid var(--app-line)}`。 */
    val TAB_RAIL_BOTTOM: Dp = 9.dp
    /** `.tabrail .chipTabs{grid-template-columns:repeat(3,minmax(0,1fr));gap:7px}`。 */
    val TAB_GAP: Dp = 7.dp
    /** `.tabrail .tabChip{height:35px!important}`。 */
    val TAB_HEIGHT: Dp = 35.dp
    /** `.tabrail .tabChip{padding:0 5px}`。 */
    val TAB_PADDING_H: Dp = 5.dp
    /** `.tabrail .tabChip .icon{width:15px;height:15px}`。 */
    val TAB_ICON: Dp = 15.dp
    /** `.tabrail .tabChip{gap:5px}`。 */
    val TAB_LABEL_GAP: Dp = 5.dp
    /** `.tabChip{font-size:12px!important}`；`03` 的 `.phone :is(…,.tabChip,…){font-weight:550}` 特异性高于基础层的 600。 */
    val TAB_LABEL: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    /** `.detail-system .icon{stroke-width:1.7}`。 */
    const val TAB_ICON_STROKE: Float = 1.7f
    /** `.tabChip.active{color:white!important}`（`05`），落为与卡片叠印同款暖白。 */
    val TAB_ACTIVE_INK: Color = Color(0xFFFFFAF6)

    // ───────────── 详情内容卡 `.content .card` ─────────────
    /** `.content{padding:12px 12px 19px!important}`（`03`）。 */
    val CONTENT_TOP: Dp = 12.dp
    /** `.content{padding-bottom:19px}`。 */
    val CONTENT_BOTTOM: Dp = 19.dp
    /** `.sectionWrap{display:flex;flex-direction:column;gap:11px}`（`03`）。 */
    val CARD_GAP: Dp = 11.dp
    /** `.content .card{padding:13px!important}`。 */
    val CARD_PADDING: Dp = 13.dp
    /** `.content .card{border-radius:var(--rad)!important}`，`--rad:15px`。 */
    val CARD_RADIUS: Dp = 15.dp
    /** `.content .card{border:1px solid var(--line)}`。 */
    val CARD_BORDER_WIDTH: Dp = 1.dp
    /** `.content .card{box-shadow:0 2px 6px #30233306}` 的 y 偏移。 */
    val CARD_ELEVATION_DETAIL: Dp = 2.dp
    /** `.content .card{box-shadow:0 2px 6px #30233306!important}`。 */
    val CARD_LINE_SHADOW: Color = Color(0xFF302333).copy(alpha = 0x06 / 255f)
    /** `.cardHead{margin-bottom:11px!important}`。 */
    val CARD_HEAD_BOTTOM: Dp = 11.dp
    /** `.cardTitle h3{font-size:14px!important}`；`03` 把 `.cardTitle h3` 字重钉为 550。 */
    val CARD_TITLE: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    /** `.content .cardTitle .icon{width:15px;height:15px}`。 */
    val CARD_TITLE_ICON: Dp = 15.dp
    /** `.cardTitle{gap:6px}`。 */
    val CARD_TITLE_GAP: Dp = 6.dp
    /** `.cardSub{font-size:10px}`，可点时为 accent。 */
    val CARD_NOTE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.brief,.insightshort,.lifevalue{font-size:12px;line-height:1.75}`（`03`）。 */
    val BODY: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 21.sp)
    /** `.inline-more{font-size:11px;color:var(--accent)}`。 */
    val INLINE_MORE: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 19.sp)
    /** 原型 `.inline-more` 是行内元素、与正文同行；Compose 里另起一行时留的最小行距（非原型字面值，属落地适配）。 */
    val INLINE_MORE_TOP: Dp = 4.dp
    /** `.card .emptyblock{padding:15px 3px}`。 */
    val EMPTY_BLOCK_PADDING_V: Dp = 15.dp
    /** `.card .emptyblock{padding:15px 3px}`。 */
    val EMPTY_BLOCK_PADDING_H: Dp = 3.dp
    /** `.emptyblock svg{width:31px;height:31px}`。 */
    val EMPTY_BLOCK_ICON: Dp = 31.dp
    /** `.emptyblock svg{opacity:.6}`。 */
    const val EMPTY_BLOCK_ICON_ALPHA: Float = 0.60f
    /** `.emptyblock svg{margin:0 auto 8px}`：图标与文案的间距。 */
    val EMPTY_BLOCK_TEXT_TOP: Dp = 8.dp
    /** `.emptyblock{font-size:12px;line-height:1.8;text-align:center}`（12×1.8≈22）。 */
    val EMPTY_BLOCK_BODY: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 22.sp)
    /** `.emptyblock button{margin-top:8px}`。 */
    val EMPTY_BLOCK_ACTION_TOP: Dp = 8.dp
    /** `.emptyblock button{border-radius:8px}`。 */
    val EMPTY_BLOCK_ACTION_RADIUS: Dp = 8.dp
    /** `.emptyblock button{padding:8px 10px}`。 */
    val EMPTY_BLOCK_ACTION_PADDING_H: Dp = 10.dp
    /** `.emptyblock button{padding:8px 10px}`。 */
    val EMPTY_BLOCK_ACTION_PADDING_V: Dp = 8.dp
    /** `.emptyblock button{border:1px solid #e6d9df}`。 */
    val EMPTY_BLOCK_ACTION_BORDER_WIDTH: Dp = 1.dp

    // ───────────── 人格观察 `.personaHero` ─────────────
    /** `.personaHero .personaValue{font-size:20px;margin:6px 0}`（更晚的规则胜出于通用 `.personaValue{19px/1.45}`）。 */
    val PERSONA_TITLE: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 20.sp, lineHeight = 29.sp, fontWeight = FontWeight.Medium)
    /** `.personaHero .personaValue{margin:6px 0}`。 */
    val PERSONA_TITLE_TOP: Dp = 6.dp
    /** 同上。 */
    val PERSONA_TITLE_BOTTOM: Dp = 6.dp
    /** `.persona-inline{font:500 10px/1.8 var(--sans);padding:3px 6px;border-radius:6px;border:1px solid var(--line);background:var(--soft)}`。 */
    val PERSONA_INLINE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    /** `.persona-inline{padding:3px 6px}`。 */
    val PERSONA_INLINE_PADDING_H: Dp = 6.dp
    /** `.persona-inline{padding:3px 6px}`。 */
    val PERSONA_INLINE_PADDING_V: Dp = 3.dp
    /** `.persona-inline{border-radius:6px}`。 */
    val PERSONA_INLINE_RADIUS: Dp = 6.dp
    /** `.persona-inline{margin-left:6px}`。 */
    val PERSONA_INLINE_START: Dp = 6.dp
    /** `.personaHero .infoGrid{gap:7px;margin:10px 0}`。 */
    val INFO_GRID_GAP: Dp = 7.dp
    /** `.personaHero .infoGrid{margin:10px 0}`。 */
    val INFO_GRID_MARGIN: Dp = 10.dp
    /** `.infoPill{gap:7px!important;padding:10px!important}`。 */
    val INFO_PILL_PADDING: Dp = 10.dp
    /** `.infoPill{border-radius:10px!important}`。 */
    val INFO_PILL_RADIUS: Dp = 10.dp
    /** `.infoPill{gap:7px}`。 */
    val INFO_PILL_GAP: Dp = 7.dp
    /** `.traitglyph{width:25px;height:25px}`。 */
    val TRAIT_GLYPH: Dp = 25.dp
    /** `.traitglyph{border-radius:8px}`。 */
    val TRAIT_GLYPH_RADIUS: Dp = 8.dp
    /** `.traitglyph .icon{width:15px;height:15px}`。 */
    val TRAIT_GLYPH_ICON: Dp = 15.dp
    /** `.traitcopy small{font-size:10px;color:var(--sub)}`。 */
    val TRAIT_LABEL: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.traitcopy strong{font-size:12px;color:var(--ink)}`。 */
    val TRAIT_VALUE: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    /** `.guide{padding:11px!important}`。 */
    val GUIDE_PADDING: Dp = 11.dp
    /** `.guide{border-radius:10px!important}`。 */
    val GUIDE_RADIUS: Dp = 10.dp
    /** `.guide{margin-top:10px}`。 */
    val GUIDE_TOP: Dp = 10.dp
    /** `.guidetitle{font-size:12px;font-weight:650;color:var(--accent)}`。 */
    val GUIDE_TITLE: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
    /** `.guidetitle .icon{width:14px;height:14px}`。 */
    val GUIDE_ICON: Dp = 14.dp
    /** `.guidetitle{gap:5px}`。 */
    val GUIDE_TITLE_GAP: Dp = 5.dp
    /** `.guidetitle{margin-bottom:5px}`。 */
    val GUIDE_TITLE_BOTTOM: Dp = 5.dp

    // ───────────── 生活切片 `.lifegrid`（`04-lb-r2` 终态） ─────────────
    /** `.lifegrid{gap:8px!important}`。 */
    val LIFE_GRID_GAP: Dp = 8.dp
    /** `.lifetile{height:112px!important}` / `grid-auto-rows:112px`。 */
    val LIFE_TILE_HEIGHT: Dp = 112.dp
    /** `.lifetile{padding:10px!important}`。 */
    val LIFE_TILE_PADDING: Dp = 10.dp
    /** `.lifetile{border-radius:14px!important}`。 */
    val LIFE_TILE_RADIUS: Dp = 14.dp
    /** `.lifetile .lifekey{font-size:10px}`，颜色 `var(--sub)`。 */
    val LIFE_KEY: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.lifekey .icon{width:17px;height:17px;color:var(--accent)}`。 */
    val LIFE_KEY_ICON: Dp = 17.dp
    /** `.lifetile .lifekey{gap:5px}`。 */
    val LIFE_KEY_GAP: Dp = 5.dp
    /** `.lifetile .lifekey{margin-bottom:6px}`。 */
    val LIFE_KEY_BOTTOM: Dp = 6.dp
    /** `.lifetile .lifevalue{font-size:11px;line-height:1.5}`。 */
    val LIFE_VALUE: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 17.sp)

    // ───────────── 共同记忆 `.memoryItem` ─────────────
    /** `.memoryItem{grid-template-columns:42px minmax(0,1fr)}`（`03`）。 */
    val MEMORY_DATE_WIDTH: Dp = 42.dp
    /** `.memoryItem{gap:8px}`。 */
    val MEMORY_GAP: Dp = 8.dp
    /** `03`：`.memoryItem{border-left:1px solid var(--app-line);padding-left:9px}`。 */
    val MEMORY_LEAD: Dp = 9.dp
    /** `.memoryList{display:grid;gap:10px}`。 */
    val MEMORY_LIST_GAP: Dp = 10.dp
    /** `.card .memoryDate{font-size:10px}`，颜色 `var(--sub)`。 */
    val MEMORY_DATE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.memoryList .memoryDate{padding-top:10px!important}`。 */
    val MEMORY_DATE_TOP: Dp = 10.dp
    /** `.memoryCard{padding:9px 10px}`。 */
    val MEMORY_CARD_PADDING_H: Dp = 10.dp
    /** `.memoryCard{padding:9px 10px}`。 */
    val MEMORY_CARD_PADDING_V: Dp = 9.dp
    /** `.memoryCard{border-radius:9px}`。 */
    val MEMORY_CARD_RADIUS: Dp = 9.dp
    /** `.memoryCard details summary strong{font-size:12px;line-height:1.4}`。 */
    val MEMORY_TITLE: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    /** `.card .memoryCard p{font-size:11px;line-height:1.7}`。 */
    val MEMORY_BODY: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 19.sp)
    /** `.memoryCard details p{margin:6px 0 0!important}`。 */
    val MEMORY_BODY_TOP: Dp = 6.dp
    /** `.memoryCard details summary .icon{width:13px;height:13px;color:var(--accent)}`，展开时 `rotate(90deg)`。 */
    val MEMORY_CHEVRON: Dp = 13.dp
    /** `.memoryCard details summary{gap:4px}`：标题、状态、箭头之间的间距。 */
    val MEMORY_SUMMARY_GAP: Dp = 4.dp
    /** 共同记忆卡里「补充互动」小节标题的内联 `style="margin-top:12px"`。 */
    val SUPP_SECTION_TOP: Dp = 12.dp

    // ───────────── 相处 Tab：趋势卡 `.trendCombined` ─────────────
    /** `.trendCombined{border-radius:15px;overflow:hidden}`；内边距不是 `01` 的 0——`03` 的 `.phone.detail-system .content .card{padding:13px!important}` 特异度更高而胜出，所以沿用通用卡壳 [CARD_PADDING]。 */
    val TREND_CARD_RADIUS: Dp = 15.dp
    /** 折线与数据点 `stroke=#9678bf`（JS 内联字面色，全主题相同）。 */
    val TREND_LINE: Color = Color(0xFF9678BF)
    /** 折线下方的面积渐变 `#b5a0ce`，不透明度自上 0.32 渐到 0.04。 */
    val TREND_AREA: Color = Color(0xFFB5A0CE)
    /** `<stop offset=0 stop-opacity=.32>`。 */
    const val TREND_AREA_TOP_ALPHA: Float = 0.32f
    /** `<stop offset=1 stop-opacity=.04>`。 */
    const val TREND_AREA_BOTTOM_ALPHA: Float = 0.04f
    /** 四条水平虚线 `stroke=#ece3ee; dasharray 3 4`。 */
    val TREND_GRID: Color = Color(0xFFECE3EE)
    /** 网格虚线实段（viewBox 单位）。 */
    const val TREND_GRID_DASH_ON: Float = 3f
    /** 网格虚线虚段。 */
    const val TREND_GRID_DASH_OFF: Float = 4f
    /** x 轴日期标签 `fill=#9a859f`，9.5px。 */
    val TREND_AXIS_LABEL: Color = Color(0xFF9A859F)
    /** `font-size:9.5`。 */
    const val TREND_AXIS_LABEL_SIZE: Float = 9.5f
    /** 选中点光晕 `fill:#bda4d4; fill-opacity:.28`。 */
    val TREND_HALO: Color = Color(0xFFBDA4D4)
    /** 选中点光晕的不透明度。 */
    const val TREND_HALO_ALPHA: Float = 0.28f
    /** 每个数据点的命中圆半径；选中时才显形。 */
    const val TREND_HALO_RADIUS: Float = 10f
    /** 普通数据点半径。 */
    const val TREND_DOT: Float = 3.2f
    /** 最新数据点半径。 */
    const val TREND_DOT_LAST: Float = 4.5f
    /** 数据点的白描边宽度。 */
    const val TREND_DOT_RING: Float = 1.3f
    /** 折线线宽。 */
    const val TREND_STROKE_WIDTH: Float = 2.7f
    /** 焦点行数值 `color:#795d9b`，14px Georgia。 */
    val TREND_FOCUS_INK: Color = Color(0xFF795D9B)
    /** 焦点行日期 `color:#89758e`。 */
    val TREND_FOCUS_LABEL: Color = Color(0xFF89758E)
    /** 焦点行日期前的小圆点 `#a288be`。 */
    val TREND_FOCUS_DOT: Color = Color(0xFFA288BE)
    /** 焦点行右侧「聊天活跃度」`color:#917e97`，10px。 */
    val TREND_FOCUS_RIGHT: Color = Color(0xFF917E97)
    /** `font:600 14px Georgia,serif`。 */
    val TREND_FOCUS_VALUE: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    /** `.trendFocus .quietdate{font-size:10px}`。 */
    val TREND_FOCUS_RIGHT_STYLE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 13.sp)
    /** 翻页钮箭头 `color:#8e74ac`。 */
    val TREND_STEP_INK: Color = Color(0xFF8E74AC)
    /** 翻页钮描边 `#e6dce9`。 */
    val TREND_STEP_EDGE: Color = Color(0xFFE6DCE9)
    /** 翻页钮底 `#f7f1f8`。 */
    val TREND_STEP_PLATE: Color = Color(0xFFF7F1F8)
    /** 日期范围文案 `color:#8f7a94`。 */
    val TREND_RANGE_INK: Color = Color(0xFF8F7A94)
    /** `.trendEmpty{color:#967f99}`。 */
    val TREND_EMPTY_INK: Color = Color(0xFF967F99)
    /** 画布左右留白 `pad=19`（viewBox 单位）。 */
    val TREND_PAD: Dp = 19.dp
    /** y 轴基线与网格最低线 `y=112`。 */
    const val TREND_BASELINE: Float = 112f
    /** `y = 112 − value×0.91`：分值 0–100 映射到像素高。 */
    const val TREND_VALUE_SCALE: Float = 0.91f
    /** 一屏显示 7 个点（6 段步距）。 */
    const val TREND_WINDOW: Int = 7
    /** x 轴标签基线 `y=130`。 */
    const val TREND_AXIS_Y: Float = 130f
    /** 标题行趋势图标 `color:#9477b8`。 */
    val TREND_TITLE_INK: Color = Color(0xFF9477B8)
    /** `.trendControls{gap:5px}`：翻页钮与日期范围之间。 */
    val TREND_STEP_GAP: Dp = 5.dp
    /** 翻页钮内的箭头：25px 钮减去内边距后的可视区（落地适配值）。 */
    val TREND_STEP_ICON: Dp = 14.dp
    /** `.trendFocus span{gap:5px}`：圆点、日期、数值之间。 */
    val TREND_FOCUS_DOT_GAP: Dp = 5.dp
    /** `.trendFocus i{width:6px;height:6px}`。 */
    val TREND_FOCUS_DOT_SIZE: Dp = 6.dp
    /** 原型 `initTrend`：横向位移 `abs(dx) > 5` 才算拖拽。 */
    val TREND_DRAG_SLOP: Dp = 5.dp
    /** `.trendHeading{margin-bottom:8px;gap:4px}`。 */
    val TREND_HEADING_BOTTOM: Dp = 8.dp
    /** `.trendHeading h3{font:600 14px var(--sans)}`。 */
    val TREND_TITLE: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    /** `.trendHeading h3 .icon{width:16px;height:16px}`。 */
    val TREND_TITLE_ICON: Dp = 16.dp
    /** `.trendHeading h3{gap:5px}`。 */
    val TREND_TITLE_GAP: Dp = 5.dp
    /** `.r2-trend-title{font-size:17px;font-weight:650}` 被**最晚的** `05` 收为 `13px / 400`、居中。 */
    val TREND_INSIGHT_TITLE: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    /** `.r2-trend-title{margin:12px 0 8px}`。 */
    val TREND_INSIGHT_TITLE_TOP: Dp = 12.dp
    /** `.r2-trend-title{margin-bottom:8px}`。 */
    val TREND_INSIGHT_TITLE_BOTTOM: Dp = 8.dp
    /** `.trendControls button{width:25px;height:25px;border-radius:7px;border:1px solid #e6dce9;background:#f7f1f8}`。 */
    val TREND_STEP: Dp = 25.dp
    /** `.trendControls button{border-radius:7px}`。 */
    val TREND_STEP_RADIUS: Dp = 7.dp
    /** `.trendControls button:disabled{opacity:.35}`。 */
    const val TREND_STEP_DISABLED_ALPHA: Float = 0.35f
    /** `.trendDate{font:10px var(--sans);white-space:nowrap}`。 */
    val TREND_DATE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 13.sp)
    /** `.trendViewport svg{height:138px}`。 */
    val TREND_PLOT_HEIGHT: Dp = 138.dp
    /** `.trendFocus{padding-top:8px;min-height:23px}`。 */
    val TREND_FOCUS_TOP: Dp = 8.dp
    /** `.trendFocus{min-height:23px}`。 */
    val TREND_FOCUS_MIN_HEIGHT: Dp = 23.dp
    /** `.trendFocus{font-size:11px}`。 */
    val TREND_FOCUS: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    /** `.trendEmpty{padding:22px 4px;text-align:center}`。 */
    val TREND_EMPTY_VERTICAL: Dp = 22.dp
    /** `.trendEmpty{padding:22px 4px}`。 */
    val TREND_EMPTY_HORIZONTAL: Dp = 4.dp
    /** `.trendEmpty{font-size:12px}`。 */
    val TREND_EMPTY: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    /** `.trendIntro{margin:6px 0 0!important;padding:2px 0 0!important;background:transparent}`（`04`）。 */
    val TREND_INTRO_TOP: Dp = 6.dp
    /** `.trendIntro{padding:2px 0 0!important}`：编辑行与上方焦点行的间距。 */
    val TREND_INTRO_PADDING_TOP: Dp = 2.dp
    /** `.stateSummary{font-size:15px;line-height:1.6;margin:0 0 7px}`。 */
    val STATE_SUMMARY: TextStyle = TextStyle(fontSize = 15.sp, lineHeight = 24.sp)
    /** `.stateSummary{margin-bottom:7px}`。 */
    val STATE_SUMMARY_BOTTOM: Dp = 7.dp
    /** `.statechips{gap:5px;flex-wrap:wrap;margin:8px 0 0}`。 */
    val STATE_CHIPS_TOP: Dp = 8.dp
    /** `.statechips{gap:5px}`。 */
    val STATE_CHIP_GAP: Dp = 5.dp
    /** `.statechip .icon{width:12px;height:12px}`。 */
    val STATE_CHIP_ICON: Dp = 12.dp
    /** `.statechip{gap:4px}`：芯片内图标与文字的间距（芯片之间的间距是 [STATE_CHIP_GAP]）。 */
    val STATE_CHIP_ICON_GAP: Dp = 4.dp
    /** `.statechip` 自己写 7，但 `03` 的 `.phone.detail-system :is(…,.statechip){border-radius:10px!important}` 统一压成 10。 */
    val STATE_CHIP_RADIUS: Dp = 10.dp
    /** `.statechip{padding:5px 7px}`。 */
    val STATE_CHIP_PADDING_H: Dp = 7.dp
    /** `.statechip{padding:5px 7px}`。 */
    val STATE_CHIP_PADDING_V: Dp = 5.dp
    /** `.statechip{font-size:10px;line-height:1.4}`。 */
    val STATE_CHIP: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)

    // ───────────── 纪事 Tab ─────────────
    /** `.chatToolbar{gap:7px;margin-bottom:12px}`。 */
    val CHAT_TOOLBAR_BOTTOM: Dp = 12.dp
    /** `.chatToolbar{gap:7px}`（`03` 与末层均为 7）。 */
    val CHAT_TOOLBAR_GAP: Dp = 7.dp
    /** `.chatSearch,.chatSelect{height:38px}`。 */
    val CHAT_FIELD_HEIGHT: Dp = 38.dp
    /** `.chatSearch,.chatSelect{border-radius:9px}`（`03`）。 */
    val CHAT_FIELD_RADIUS: Dp = 9.dp
    /** `.chatSearch{font-size:12px}`。 */
    val CHAT_FIELD_TEXT: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    /** `.chatDay{font-size:11px;color:var(--sub);text-align:center;margin:12px 0 10px}`。 */
    val CHAT_DAY: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    /** `.chatDay{margin-top:12px}`。 */
    val CHAT_DAY_TOP: Dp = 12.dp
    /** `.chatDay{margin-bottom:10px}`。 */
    val CHAT_DAY_BOTTOM: Dp = 10.dp
    /** `.chatDay:before,:after{width:22%;height:1px}`：日期标题两侧的细线。 */
    const val CHAT_DAY_RULE_FRACTION: Float = 0.22f
    /** `.chatDay:before,:after{background:#eee3e3}`。 */
    val CHAT_DAY_RULE: Color = Color(0xFFEEE3E3)
    /** `.chatDay:before,:after{height:1px}`。 */
    val CHAT_DAY_RULE_HEIGHT: Dp = 1.dp
    /** `.meBox{background:#e7d8e0;color:#7a5e6c}`：字块「我」的底色；字色取 accent 档。 */
    val CHAT_ME_PLATE: Color = Color(0xFFE7D8E0)
    /** `.chatList{gap:8px}`。 */
    val CHAT_LIST_GAP: Dp = 8.dp
    /** `.msg{gap:9px;align-items:flex-end}`。 */
    val CHAT_ROW_GAP: Dp = 9.dp
    /** `.avatarMini,.meBox{width:28px;height:28px}`。 */
    val CHAT_AVATAR: Dp = 28.dp
    /** `.avatarMini,.meBox{border-radius:7px}`。 */
    val CHAT_AVATAR_RADIUS: Dp = 7.dp
    /** `.bubbleWrap{max-width:76%}`（`@media(max-width:390px)` 视口；更宽为 72%）。 */
    const val CHAT_BUBBLE_MAX_FRACTION: Float = 0.76f
    /** `.bubble{padding:8px 10px}`。 */
    val CHAT_BUBBLE_PADDING_H: Dp = 10.dp
    /** `.bubble{padding:8px 10px}`。 */
    val CHAT_BUBBLE_PADDING_V: Dp = 8.dp
    /** `.bubble{border-radius:0 10px 10px 10px}`，我方 `10px 0 10px 10px`。 */
    val CHAT_BUBBLE_RADIUS: Dp = 10.dp
    /** `.bubble{font-size:12px;line-height:1.6}`。 */
    val CHAT_BUBBLE: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 19.sp)
    /** `.msgTime{font-size:9px;margin-top:4px}`。 */
    val CHAT_TIME: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 12.sp)
    /** `.msgTime{margin-top:4px}`。 */
    val CHAT_TIME_TOP: Dp = 4.dp
    /** `.chatend{font-size:10px;text-align:center;padding:13px 0}`。 */
    val CHAT_FOOT: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.chatend{padding:13px 0}`。 */
    val CHAT_FOOT_VERTICAL: Dp = 13.dp
    /** `.meBox{font-size:12px;font-weight:700}`（「我」字块）。 */
    val ME_BOX: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    /** 原型按天筛选是 `<select class="chatSelect">`（宽 94、高 38）。Android 无等价原生下拉且既有单测契约是横向日期胶囊轨道，落为胶囊（落地适配）；高度取 Tab 胶囊与输入框之间。 */
    val CHAT_DAY_CHIP_HEIGHT: Dp = 28.dp
    /** 日期胶囊圆角 = 高度的一半（全圆角，与 Tab 胶囊同形）。 */
    val CHAT_DAY_CHIP_RADIUS: Dp = 14.dp
    /** 日期胶囊横向内边距（落地适配值）。 */
    val CHAT_DAY_CHIP_PADDING_H: Dp = 11.dp
    /** 日期胶囊之间的间距（落地适配值）。 */
    val CHAT_DAY_CHIP_GAP: Dp = 6.dp
    /** `.chatSelect{font-size:11px}`：胶囊文字沿用原型下拉的字号。 */
    val CHAT_DAY_CHIP: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    /** `.chatToolbar{margin-bottom:12px}`：工具栏（搜索 + 日期轨道）与聊天列表的间距。 */
    val CHAT_DAY_RAIL_BOTTOM: Dp = 12.dp
    /** 原型无「已归档候选」块（工程独有：AI 生成过的回复存档）。与上一张卡的间距取卡片间距 `.sectionWrap{gap:11px}`。 */
    val ARCHIVED_TOP: Dp = 11.dp
    /** 已归档候选的折叠标题，取卡片标题一档 `.cardTitle{font-size:12px;font-weight:600}`（工程适配值）。 */
    val ARCHIVED_TITLE: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    /** 折叠副标题「AI 生成过的回复存档…」，取卡注一档 `.cardSub{font-size:10px}`（工程适配值）。 */
    val ARCHIVED_NOTE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** 折叠行与展开列表的间距（工程适配值）。 */
    val ARCHIVED_TOGGLE_TOP: Dp = 8.dp
    /** 展开后每条候选之间的间距（工程适配值）。 */
    val ARCHIVED_ITEM_GAP: Dp = 6.dp
    /** 每条候选的内边距（工程适配值）。 */
    val ARCHIVED_ITEM_PADDING: Dp = 10.dp
    /** 每条候选的圆角，取卡内柔色块一档 `.statechip{border-radius:10px}`（工程适配值）。 */
    val ARCHIVED_ITEM_RADIUS: Dp = 10.dp

    // ───────────── 底部「补充互动」条 `.suppbar` ─────────────
    /** `04`：`.suppbar{padding:5px 12px!important}`。 */
    val SUPP_BAR_TOP: Dp = 5.dp
    /** `.suppbar{padding:7px 12px 8px}` 的下内边距（`04` 只改了上内边距）。 */
    val SUPP_BAR_BOTTOM: Dp = 8.dp
    /** `.suppbar{padding-right/left:12px}`。 */
    val SUPP_BAR_HORIZONTAL: Dp = 12.dp
    /** `.suppbutton{padding:8px 11px}`。 */
    val SUPP_BUTTON_PADDING_H: Dp = 11.dp
    /** `.suppbutton{padding:8px 11px;border-radius:11px;gap:9px}`。 */
    val SUPP_BUTTON_PADDING_V: Dp = 8.dp
    /** `.suppbutton{border-radius:11px}`。 */
    val SUPP_BUTTON_RADIUS: Dp = 11.dp
    /** `.suppbutton{gap:9px}`。 */
    val SUPP_BUTTON_GAP: Dp = 9.dp
    /** `.suppicon{width:27px;height:27px;border-radius:8px;background:#fff9f7}`。 */
    val SUPP_ICON_BOX: Dp = 27.dp
    /** `.suppicon{border-radius:8px}`。 */
    val SUPP_ICON_BOX_RADIUS: Dp = 8.dp
    /** `.suppicon .icon{width:16px;height:16px}`。 */
    val SUPP_ICON: Dp = 16.dp
    /** `.suppbutton strong{font-size:12px;line-height:1.3;font-weight:650}`。 */
    val SUPP_TITLE: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
    /** `.suppbutton small{font-size:10px;margin-top:3px}`。 */
    val SUPP_NOTE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.suppbutton small{margin-top:3px}`。 */
    val SUPP_NOTE_TOP: Dp = 3.dp
    /** `.suppbutton>.icon{width:16px;height:16px}`（右侧麦克风与箭头）。 */
    val SUPP_TRAILING_ICON: Dp = 16.dp

    // ───────────── 补充互动条目 `.suppitem` ─────────────
    /** `.suppitems{display:grid;gap:7px}`。 */
    val SUPP_ITEM_GAP: Dp = 7.dp
    /** `.suppitems` 紧跟标题之后；标题行自身有 `margin-bottom:5px`（见 GUIDE_TITLE_BOTTOM），列表再留 6px（落地适配值）。 */
    val SUPP_ITEMS_TOP: Dp = 6.dp
    /** `.suppitem{padding:10px}`。 */
    val SUPP_ITEM_PADDING: Dp = 10.dp
    /** `.suppitem{border-radius:10px!important}`（`03`）。 */
    val SUPP_ITEM_RADIUS: Dp = 10.dp
    /** `.suppitemtop{font-size:10px}`。 */
    val SUPP_ITEM_TOP: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.suppkind{font-size:11px;font-weight:600}`。 */
    val SUPP_KIND: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
    /** `.suppkind .icon{width:15px;height:15px}`。 */
    val SUPP_KIND_ICON: Dp = 15.dp
    /** `.suppkind{gap:5px}`：种类图标与文字的间距。 */
    val SUPP_KIND_ICON_GAP: Dp = 5.dp
    /** `.suppitem audio{margin-top:8px}`：语音条与正文的间距。 */
    val SUPP_AUDIO_TOP: Dp = 8.dp
    /** 定位高亮描边（原型无此态；工程从「人物」Tab 跳入纪事时标出目标条，取卡片描边同宽）。 */
    val SUPP_FOCUS_WIDTH: Dp = 1.dp
    /** 定位滚动时保证露出的正文高度上限（工程既有行为值：长记录滚到正文开头，而非只露瓦片顶边）。 */
    val FOCUS_LEADING_HEIGHT: Dp = 160.dp
    /** 定位滚动在底部预留的空间，避免目标被「补充互动」浮条盖住（工程既有行为值）。 */
    val FOCUS_BOTTOM_RESERVE: Dp = 76.dp
    /** `.suppitem p{font-size:12px;line-height:1.65;margin:6px 0 2px}`。 */
    val SUPP_ITEM_BODY: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 20.sp)
    /** `.suppitem p{margin-top:6px}`。 */
    val SUPP_ITEM_BODY_TOP: Dp = 6.dp
    /** `.suppitem .source{font-size:9px;margin-top:7px}`。 */
    val SUPP_SOURCE: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 12.sp)
    /** `.suppitem .source{margin-top:7px}`。 */
    val SUPP_SOURCE_TOP: Dp = 7.dp
    /** `.suppitem .source button{font-size:10px;color:var(--accent)}`。 */
    val SUPP_EDIT: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.suppitem audio,.voice-preview audio{height:34px}`：原型是浏览器原生 `<audio controls>`，Android 无等价控件，落为同高的自绘播放条（落地适配）。 */
    val SUPP_AUDIO_HEIGHT: Dp = 34.dp
    /** 自绘播放条的圆角，取同卡输入框一档 `.chatSearch{border-radius:9px}`（落地适配值）。 */
    val SUPP_AUDIO_RADIUS: Dp = 9.dp
    /** 自绘播放条的横向内边距，取输入框一档 `.chatSearch{padding:0 9px}`（落地适配值）。 */
    val SUPP_AUDIO_PADDING_H: Dp = 9.dp
    /** 自绘播放条的播放/停止图标，取底部补充钮图标一档 `.suppbutton>.icon{width:16px}`（落地适配值）。 */
    val SUPP_AUDIO_ICON: Dp = 16.dp
    /** 自绘播放条图标与文字的间距（落地适配值）。 */
    val SUPP_AUDIO_GAP: Dp = 7.dp
    /** `.voice-preview button{font-size:11px;color:#95637f}`。 */
    val SUPP_AUDIO: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)

    // ───────────── 抽屉 `.scrim` / `.sheet` ─────────────
    /** `.scrim{background:#30233370;backdrop-filter:blur(2px)}`。 */
    val SCRIM: Color = Color(0xFF302333).copy(alpha = 0x70 / 255f)
    /** `.sheet{max-height:96%}`。 */
    const val SHEET_MAX_FRACTION: Float = 0.96f
    /** `.phone .sheet{border-radius:22px 22px 0 0!important}`（`03` 覆写了基础层的 23）。 */
    val SHEET_RADIUS: Dp = 22.dp
    /** `.sheet{padding:10px 16px 17px}`。 */
    val SHEET_PADDING_TOP: Dp = 10.dp
    /** `.sheet{padding:10px 16px 17px}`。 */
    val SHEET_PADDING_H: Dp = 16.dp
    /** `.sheet{padding-bottom:17px}`。 */
    val SHEET_PADDING_BOTTOM: Dp = 17.dp
    /** `.sheet{box-shadow:0 -9px 35px #30233322}`（向上投影）。 */
    val SHEET_SHADOW: Color = Color(0xFF302333).copy(alpha = 0x22 / 255f)
    /** `.grip{width:33px;height:4px;border-radius:4px;margin:0 auto 13px}`。 */
    val GRIP_WIDTH: Dp = 33.dp
    /** `.grip{height:4px}`。 */
    val GRIP_HEIGHT: Dp = 4.dp
    /** `.grip{margin:0 auto 13px}`。 */
    val GRIP_BOTTOM: Dp = 13.dp
    /** `.grip{border-radius:4px}`。 */
    val GRIP_RADIUS: Dp = 4.dp
    /** `.sheet-head{margin-bottom:12px}`。 */
    val SHEET_HEAD_BOTTOM: Dp = 12.dp
    /** `.sheet-head h2{font:500 22px/1.35 Georgia}` 被 `03` 改为 sans、字重 550、字距 0。 */
    val SHEET_TITLE: TextStyle = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
    /** `.sheet-head p{font-size:10px;margin:4px 0 0}`。 */
    val SHEET_NOTE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.sheet-head p{margin-top:4px}`。 */
    val SHEET_NOTE_TOP: Dp = 4.dp
    /** `.x{font-size:25px;padding:2px 6px;line-height:1}`：关闭钮热区边长。 */
    val SHEET_CLOSE_SIZE: Dp = 25.dp
    /** 关闭「×」字形高 ≈ 25px 字号的 60%。 */
    val SHEET_CLOSE_ICON: Dp = 15.dp

    // ───────────── 表单 `.field` / `.field-input` ─────────────
    /** `.field{font-size:11px;font-weight:600;margin:10px 0 5px}`。 */
    val FIELD_LABEL: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
    /** `.field{margin-top:10px}`。 */
    val FIELD_LABEL_TOP: Dp = 10.dp
    /** `.field{margin-bottom:5px}`。 */
    val FIELD_LABEL_BOTTOM: Dp = 5.dp
    /** `.field small,.sectionlabel small{font-size:9px;font-weight:400}`。 */
    val FIELD_HINT: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 12.sp)
    /** `.field-input{height:37px;border-radius:8px;padding:8px 10px;font-size:13px}`。 */
    val FIELD_INPUT_HEIGHT: Dp = 37.dp
    /** `.field-input{border-radius:8px}`。 */
    val FIELD_INPUT_RADIUS: Dp = 8.dp
    /** `.field-input{font-size:13px}`。 */
    val FIELD_INPUT_TEXT: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    /** `.sectionlabel{font-size:11px;font-weight:600;margin:11px 0 6px}`。 */
    val SECTION_LABEL: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
    /** `.sectionlabel{margin-top:11px}`。 */
    val SECTION_LABEL_TOP: Dp = 11.dp
    /** `.sectionlabel{margin-bottom:6px}`。 */
    val SECTION_LABEL_BOTTOM: Dp = 6.dp
    /** `.inputs{grid-template-columns:1fr 1fr;gap:7px}`（年龄/城市、MBTI/星座两两并排）。 */
    val INPUTS_GAP: Dp = 7.dp
    /** `.sheet:has(#mbti) .inputs{gap:8px}` 之外，相邻字段沿用 `.inputs` 的 7px 行距。 */
    val FIELD_GAP: Dp = 7.dp

    // ───────────── 按钮 `.primary/.secondary/.danger` ─────────────
    /** `.primary,.secondary,.danger{border-radius:10px}`。 */
    val BUTTON_RADIUS: Dp = 10.dp
    /** `.primary,.secondary,.danger{border:1px solid …}`。 */
    val BUTTON_BORDER_WIDTH: Dp = 1.dp
    /** `03`：`.phone .primary{color:#fff!important}` 覆盖了 `01` 的 `#fffaf6`，终态为纯白。 */
    val BUTTON_INK: Color = Color.White
    /** `.primary,.secondary,.danger{min-height:39px}`。 */
    val BUTTON_MIN_HEIGHT: Dp = 39.dp
    /** `.primary,.secondary,.danger{padding:10px 12px}`。 */
    val BUTTON_PADDING_H: Dp = 12.dp
    /** `.primary,.secondary,.danger{padding:10px 12px}`。 */
    val BUTTON_PADDING_V: Dp = 10.dp
    /** `.primary,.secondary,.danger{font-size:12px;font-weight:600}`。 */
    val BUTTON_TEXT: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    /** `.primary:disabled{background:#d9c6d1}` ≈ `color-mix(accent 70%, paper)`（四主题反解 73/65/70/72）。 */
    const val BUTTON_DISABLED_ACCENT_FRACTION: Float = 0.70f
    /** `.sheet-footer{padding-top:12px}`。 */
    val FOOTER_TOP: Dp = 12.dp
    /** `.sheet-footer small{margin-top:6px}`。 */
    val FOOTER_NOTE_TOP: Dp = 6.dp
    /** `.sheet-footer small{font-size:9px;line-height:1.5;text-align:center}`。 */
    val FOOTER_NOTE: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 13.sp)
    /** `.err{font-size:10px;margin:5px 0 0}`。 */
    val ERROR: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.err{margin-top:5px}`。 */
    val ERROR_TOP: Dp = 5.dp

    // ───────────── 抽屉动作行 `.action` ─────────────
    /** `.action{padding:14px 4px;border-bottom:1px solid var(--line)}`。 */
    val ACTION_ROW_PADDING_V: Dp = 14.dp
    /** `.action{padding:14px 4px}`。 */
    val ACTION_ROW_PADDING_H: Dp = 4.dp
    /** `.action svg{width:19px;height:19px;stroke-width:1.5}`。 */
    val ACTION_ROW_ICON: Dp = 19.dp
    /** `.action svg{stroke-width:1.5}`。 */
    const val ACTION_ROW_ICON_STROKE: Float = 1.5f
    /** `.action{gap:10px}`。 */
    val ACTION_ROW_GAP: Dp = 10.dp
    /** `.action{font-size:13px}`。 */
    val ACTION_ROW_TEXT: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    /** `.action small{font-size:10px}`。 */
    val ACTION_ROW_NOTE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.action span` 与 `small` 之间的微间距（原型 `small` 另起一行）。 */
    val ACTION_ROW_NOTE_TOP: Dp = 2.dp
    /** `.action.delete small{color:#b38a90}` 相对危险主色 `#a64e58` 的弱化：按相对亮度反解，压在纸面上约 0.68 不透明度。 */
    const val DANGER_MUTED_ALPHA: Float = 0.68f
    /** `.action:disabled{opacity:.45}`。 */
    const val ACTION_ROW_DISABLED_ALPHA: Float = 0.45f
    /** `.cancel{margin-top:12px}`。 */
    val ACTION_CANCEL_TOP: Dp = 12.dp

    // ───────────── 人物管理头 `.manage-person` ─────────────
    /** `.manage-person .portrait{width:51px;height:51px;border-radius:10px}`。 */
    val MANAGE_AVATAR: Dp = 51.dp
    /** `.manage-person .portrait{border-radius:10px}`。 */
    val MANAGE_AVATAR_RADIUS: Dp = 10.dp
    /** `.manage-person{gap:10px}`。 */
    val MANAGE_HEAD_GAP: Dp = 10.dp
    /** `.manage-person{padding:0 0 12px}`。 */
    val MANAGE_HEAD_BOTTOM: Dp = 12.dp
    /** `.manage-person{margin-bottom:4px}`。 */
    val MANAGE_HEAD_MARGIN_BOTTOM: Dp = 4.dp
    /** `.manage-person strong{font:500 19px Georgia}`。 */
    val MANAGE_NAME: TextStyle = TextStyle(fontFamily = LoveBrainType.DisplaySerif, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium)
    /** `.manage-person small{font-size:10px}`。 */
    val MANAGE_NOTE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.manage-person small{margin-top:4px}`。 */
    val MANAGE_NOTE_TOP: Dp = 4.dp

    // ───────────── 迁移抽屉 `.transfer-*` ─────────────
    /** `.transfer-intro{font-size:11px;line-height:1.7;margin:5px 0 15px}`。 */
    val TRANSFER_INTRO: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 19.sp)
    /** `.transfer-intro{margin-top:5px}`。 */
    val TRANSFER_INTRO_TOP: Dp = 5.dp
    /** `.transfer-intro{margin-bottom:15px}`。 */
    val TRANSFER_INTRO_BOTTOM: Dp = 15.dp
    /** `.transfer-note{padding:12px}`。 */
    val TRANSFER_NOTE_PADDING: Dp = 12.dp
    /** `.transfer-note{border-radius:10px}`。 */
    val TRANSFER_NOTE_RADIUS: Dp = 10.dp
    /** `.transfer-note{font-size:11px;line-height:1.7;color:#775768}`。 */
    val TRANSFER_NOTE: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 19.sp)
    /** `.import-preview{max-height:180px;overflow:auto}`。 */
    val TRANSFER_PREVIEW_MAX_HEIGHT: Dp = 180.dp
    /** `.import-preview{margin:8px 0 14px}` 的上边距。 */
    val TRANSFER_PREVIEW_TOP: Dp = 8.dp
    /** `.import-preview{margin:8px 0 14px}` 的下边距。 */
    val TRANSFER_PREVIEW_BOTTOM: Dp = 14.dp
    /** `.import-preview div{padding:9px 2px}`。 */
    val TRANSFER_PREVIEW_ROW_PADDING_V: Dp = 9.dp
    /** `.import-preview div{padding:9px 2px}`。 */
    val TRANSFER_PREVIEW_ROW_PADDING_H: Dp = 2.dp
    /** `.import-preview div{font-size:12px}`。 */
    val TRANSFER_PREVIEW_ROW: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    /** `.import-preview span{font-size:10px;color:#987f8b}`。 */
    val TRANSFER_PREVIEW_PHASE: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.import-preview div{gap:10px}`。 */
    val TRANSFER_PREVIEW_GAP: Dp = 10.dp
    /** `.transfer-error{font-size:11px;line-height:1.6;margin:8px 0}`。 */
    val TRANSFER_ERROR: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 18.sp)
    /** `.transfer-error{margin:8px 0}`。 */
    val TRANSFER_ERROR_VERTICAL: Dp = 8.dp
    /** `.transfer-actions{margin-top:12px}`。 */
    val TRANSFER_ACTIONS_TOP: Dp = 12.dp
    /** `.transfer-actions{gap:8px}`。 */
    val TRANSFER_ACTIONS_GAP: Dp = 8.dp

    // ───────────── 图鉴选择器 `.assetgrid`（`03` + `04` 终态） ─────────────
    /** `.assetgrid{grid-template-columns:repeat(3,minmax(0,1fr))!important}`。 */
    const val ASSET_GRID_COLUMNS: Int = 3
    /** `.assetgrid{gap:7px!important}`。 */
    val ASSET_GRID_GAP: Dp = 7.dp
    /** `.assetgrid button{min-height:96px!important}`。 */
    val ASSET_OPTION_MIN_HEIGHT: Dp = 96.dp
    /** `.assetgrid button{border-radius:var(--r2-radius)!important}`：`04` 后段的 `:root{--r2-radius:24px}` 胜出。 */
    val ASSET_OPTION_RADIUS: Dp = 24.dp
    /** `.assetgrid button{padding:6px!important}`。 */
    val ASSET_OPTION_PADDING: Dp = 6.dp
    /** `.assetgrid button{background:color-mix(in srgb,var(--app-card) 70%,transparent)!important}`。 */
    const val ASSET_OPTION_ALPHA: Float = 0.70f
    /** `.phone .assetgrid .lb-art{width:64px;height:64px}`。 */
    val ASSET_ART: Dp = 64.dp
    /** `.assetgrid button b,small{font-size:10px}`。 */
    val ASSET_CAPTION: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.assetgrid button.current{outline:2px solid var(--accent);outline-offset:-1px}`。 */
    val ASSET_SELECTED_BORDER: Dp = 2.dp
    /** `.assetgrid .clearasset{grid-column:1/-1}`：「未填写」清空项独占一行。 */
    const val ASSET_CLEAR_SPAN: Boolean = true

    // ───────────── 人物编辑器头像栏 `#avatars`（`08` 终态） ─────────────
    /** `#avatars.avatars{grid-template-rows:repeat(2,74px)}`。 */
    val AVATAR_TILE_HEIGHT: Dp = 74.dp
    /** `#avatars.avatars{gap:7px!important}`。 */
    val AVATAR_TILE_GAP: Dp = 7.dp
    /** `.avatar-choice{border-radius:9px;overflow:hidden}`。 */
    val AVATAR_TILE_RADIUS: Dp = 9.dp
    /** `#avatars.avatars{padding-bottom:5px}`（横滑滚动条位）。 */
    val AVATAR_RAIL_PAD_BOTTOM: Dp = 5.dp
    /** `grid-auto-columns:calc((100% - 21px)/4)`：一屏 4 列 × 2 行。 */
    const val AVATAR_RAIL_COLUMNS: Int = 4
    /** `grid-template-rows:repeat(2,74px)`。 */
    const val AVATAR_RAIL_ROWS: Int = 2
    /** `.avatar-choice.on{border:2px solid #96617f;padding:2px}`（单元尺寸不变）。 */
    val AVATAR_CHOSEN_BORDER: Dp = 2.dp
    /** `.avatar-choice{border:1px solid #e5d7de;padding:3px}`：未选中时 1 边框 + 3 内边距，选中后 2 + 2，单元外尺寸不变。 */
    val AVATAR_TILE_BORDER: Dp = 1.dp
    /** `.avatar-choice.upload{font-size:10px}`：上传格的说明字。 */
    val AVATAR_UPLOAD_TEXT: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    /** `.avatar-choice.upload span{font-size:19px;line-height:1.2}`：上传格的加号。 */
    val AVATAR_UPLOAD_PLUS: TextStyle = TextStyle(fontSize = 19.sp, lineHeight = 23.sp)
    /** `.avatar-choice .portrait{border-radius:5px}`：瓦片里立绘的圆角。 */
    val AVATAR_PORTRAIT_RADIUS: Dp = 5.dp
    /** `.swatches{grid-template-columns:repeat(6,1fr);gap:5px}`。 */
    const val SWATCH_COLUMNS: Int = 6
    /** `.swatches{gap:5px}`：色板圆点之间的间距。 */
    val SWATCH_GAP: Dp = 5.dp
    /** `.swatch i{width:29px;height:29px;border-radius:50%;border:2px solid #fcf8f5;outline:1px solid #ded0d6}`。 */
    val SWATCH_DOT: Dp = 29.dp
    /** `.swatch i{border:2px solid #fcf8f5}`：圆点外圈的纸色环，让它与底色分开。 */
    val SWATCH_DOT_RING: Dp = 2.dp
    /** `.swatch i{outline:1px solid #ded0d6}`：纸色环之外的一圈发丝线。 */
    val SWATCH_DOT_OUTLINE: Dp = 1.dp
    /** `.swatch.on i{outline:2px solid #96617f}`：选中时发丝线加粗为强调色。 */
    val SWATCH_CHOSEN_OUTLINE: Dp = 2.dp
    /** `.swatch{font-size:9px}`：色板名称。 */
    val SWATCH_NAME: TextStyle = TextStyle(fontSize = 9.sp, lineHeight = 13.sp)
    /** `.swatch{gap:4px}`：圆点与名称的间距。 */
    val SWATCH_NAME_TOP: Dp = 4.dp
    /** `.swatch.on i:after{content:'✓';font-size:13px}`：选中圆点里的对勾。 */
    val SWATCH_CHECK: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 17.sp)
    /** 同上：对勾图标取字形字号 13px 为边长。 */
    val SWATCH_CHECK_SIZE: Dp = 13.dp
    /** `.more{margin-top:11px;padding-top:9px;border-top:1px solid #eadfe2}`：折叠分区「补充基本资料」的上边距。 */
    val MORE_TOP: Dp = 11.dp
    /** `.more{padding-top:9px}`。 */
    val MORE_PADDING_TOP: Dp = 9.dp
    /** `.more{font-size:11px;color:#9c828b}`：折叠分区的标题字。 */
    val MORE: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 16.sp)

    // ───────────── 确认框 `.confirmbox` ─────────────
    /** `.confirmbox{width:280px;max-width:calc(100% - 38px)}`。 */
    val CONFIRM_WIDTH: Dp = 280.dp
    /** `.confirmbox{padding:20px 16px}`。 */
    val CONFIRM_PADDING_H: Dp = 16.dp
    /** `.confirmbox{padding:20px 16px}`。 */
    val CONFIRM_PADDING_V: Dp = 20.dp
    /** `.confirmbox{border-radius:18px}`。 */
    val CONFIRM_RADIUS: Dp = 18.dp
    /** `.confirmbox h3{font-size:17px;font-weight:600;margin:0 0 9px}`。 */
    val CONFIRM_TITLE: TextStyle = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
    /** `.confirmbox h3{margin-bottom:9px}`。 */
    val CONFIRM_TITLE_BOTTOM: Dp = 9.dp
    /** `.confirmbox p{font-size:12px;line-height:1.65;margin:0 0 16px}`。 */
    val CONFIRM_BODY: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 20.sp)
    /** `.confirmbox p{margin-bottom:16px}`。 */
    val CONFIRM_BODY_BOTTOM: Dp = 16.dp
    /** `.confirm-actions{display:flex;gap:8px}`。 */
    val CONFIRM_ACTIONS_GAP: Dp = 8.dp
    /** `.confirmbox{box-shadow:0 10px 40px #30233333}` 的纵向偏移。 */
    val CONFIRM_ELEVATION: Dp = 10.dp
    /** `.confirmbox{box-shadow:0 10px 40px #30233333}` 的投影色（30 号暗紫 20% 不透明）。 */
    val CONFIRM_SHADOW: Color = Color(0xFF302333).copy(alpha = 0x33 / 255f)

    // ───────────── 补充互动抽屉 `.suppsheet` ─────────────
    /** `.suppsheet .sheet-head{margin-bottom:7px}`：标题行下间距由 12 收到 7。 */
    val SUPP_SHEET_HEAD_BOTTOM: Dp = 7.dp
    /** `.suppsheet .introline{font-size:11px;line-height:1.65;color:#927685}`。 */
    val INTRO_LINE: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 18.sp)
    /** `.suppsheet .introline{margin:0 0 10px}`。 */
    val INTRO_LINE_BOTTOM: Dp = 10.dp
    /** `.kindgrid{grid-template-columns:repeat(3,minmax(0,1fr));gap:6px}`。 */
    const val KIND_COLUMNS: Int = 3
    /** `.kindgrid{gap:6px}`。 */
    val KIND_GAP: Dp = 6.dp
    /** `.kindgrid button{padding:9px 3px}`。 */
    val KIND_PADDING_V: Dp = 9.dp
    /** `.kindgrid button{padding:9px 3px}`。 */
    val KIND_PADDING_H: Dp = 3.dp
    /** `.kindgrid button{border-radius:8px}`。 */
    val KIND_RADIUS: Dp = 8.dp
    /** `.kindgrid button{padding:9px 3px}` 包住 11px/15px 的文字：9 + 15 + 9。 */
    val KIND_MIN_HEIGHT: Dp = 33.dp
    /** `.kindgrid button .icon{width:14px;height:14px}`。 */
    val KIND_ICON: Dp = 14.dp
    /** `.kindgrid button{gap:4px}`：图标与文字的间距。 */
    val KIND_ICON_GAP: Dp = 4.dp
    /** `.kindgrid button{font-size:11px}`。 */
    val KIND: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    /** `.kindgrid button.on{font-weight:650}`：CSS 650 在 Compose 落为 Bold（700）。 */
    val KIND_CHOSEN: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
    /** `.kindgrid button.on{border-color:#bc94ad}`：选中种类的描边。 */
    val KIND_CHOSEN_EDGE: Color = Color(0xFFBC94AD)
    /** `.sheet textarea.field-input{min-height:62px;line-height:1.6}`：多行输入的最小高。 */
    val TEXTAREA_MIN_HEIGHT: Dp = 62.dp
    /** `.voice-panel{margin-top:9px}`。 */
    val VOICE_PANEL_TOP: Dp = 9.dp
    /** `.voice-panel{padding:10px}`。 */
    val VOICE_PANEL_PADDING: Dp = 10.dp
    /** `.voice-panel{border-radius:11px}`。 */
    val VOICE_PANEL_RADIUS: Dp = 11.dp
    /** `.voice-actions{gap:6px}`。 */
    val VOICE_ACTION_GAP: Dp = 6.dp
    /** `.voice-actions button{padding:8px 9px}`。 */
    val VOICE_ACTION_PADDING_H: Dp = 9.dp
    /** `.voice-actions button{padding:8px 9px}`。 */
    val VOICE_ACTION_PADDING_V: Dp = 8.dp
    /** `.voice-actions button{border-radius:8px}`。 */
    val VOICE_ACTION_RADIUS: Dp = 8.dp
    /** `.voice-actions button .icon{width:15px;height:15px}`。 */
    val VOICE_ACTION_ICON: Dp = 15.dp
    /** `.voice-actions button{font-size:11px}`。 */
    val VOICE_ACTION: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    /** `.voice-actions button.recording{background:#996777;color:white;border-color:#996777}`：录音中按钮的实心底。 */
    val VOICE_RECORDING: Color = Color(0xFF996777)
    /** `.voice-status{margin-top:8px}`。 */
    val VOICE_STATUS_TOP: Dp = 8.dp
    /** `.voice-status{font-size:11px;line-height:1.55}`。 */
    val VOICE_STATUS: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 17.sp)
    /** `.suppsheet .sheet-footer{padding-top:10px}`：保存钮上间距由 12 收到 10。 */
    val SUPP_SHEET_FOOTER_TOP: Dp = 10.dp

    // ───────────── 渐变遮罩与派生色 ─────────────
    /** 置顶大卡立绘的右侧羽化蒙版：`.hero .portrait{mask-image:linear-gradient(90deg,#000 65%,#000b 82%,transparent 100%)}`。 */
    fun heroPortraitMask(): Brush = Brush.horizontalGradient(
        0f to Color.Black,
        HERO_PORTRAIT_MASK_SOLID to Color.Black,
        HERO_PORTRAIT_MASK_MID to Color.Black.copy(alpha = HERO_PORTRAIT_MASK_MID_ALPHA),
        1f to Color.Transparent
    )

    /** 横向压暗 `.hero:before`（只有置顶大卡有横向层，小卡没有）。 */
    fun heroSideShade(): Brush = Brush.horizontalGradient(
        0.25f to Color.Transparent,
        0.47f to Color(0xFF4A304C).copy(alpha = 0x12 / 255f),
        0.75f to Color(0xFF38283F).copy(alpha = SHADE_RIGHT_1),
        1f to Color(0xFF362639).copy(alpha = SHADE_RIGHT_2)
    )

    /** 底部压暗 `.hero:after`（置顶大卡）。 */
    fun heroBottomShade(): Brush = Brush.verticalGradient(
        0.31f to Color.Transparent,
        0.46f to Color(0xFF2C202C).copy(alpha = 0x10 / 255f),
        0.76f to Color(0xFF352536).copy(alpha = 0x96 / 255f),
        1f to Color(0xFF302333).copy(alpha = 0xE8 / 255f)
    )

    /** 底部压暗 `.card:after`（双列小卡）。 */
    fun gridBottomShade(): Brush = Brush.verticalGradient(
        0.29f to Color.Transparent,
        0.43f to Color(0xFF302331).copy(alpha = 0x0A / 255f),
        0.67f to Color(0xFF302333).copy(alpha = 0x96 / 255f),
        1f to Color(0xFF302333).copy(alpha = 0xEB / 255f)
    )

    /** `.empty-art .paper{background:#ead4e0;border:1px solid #e2cbd8}`：后一张纸的底色。 */
    fun emptyPaperBack(palette: LoveBrainPalette): Color = lerp(palette.accent, palette.paper, EMPTY_PAPER_BACK_ACCENT_FRACTION)
    

    /** `.empty-art .paper{border:1px solid #e2cbd8}`：两张纸共用的描边。 */
    fun emptyPaperEdge(palette: LoveBrainPalette): Color = lerp(palette.accent, palette.paper, EMPTY_PAPER_EDGE_ACCENT_FRACTION)
    

    /** `.empty-art .paper:last-child{color:#b590a5}`：前一张纸上的人物图标色。 */
    fun emptyPaperIcon(palette: LoveBrainPalette): Color = lerp(palette.accent, palette.paper, EMPTY_PAPER_ICON_ACCENT_FRACTION)
    

    /** 封面底色第一层 `linear-gradient(90deg,var(--app-dark),transparent)`，叠在主题房间图之上。 */
    fun coverBase(palette: LoveBrainPalette): Brush =
        Brush.horizontalGradient(0f to palette.dark, 1f to palette.dark.copy(alpha = 0f))

    /** 立绘左缘羽化：`mask-image:linear-gradient(90deg,transparent 0,#000 36%)`。 */
    fun coverArtMask(): Brush =
        Brush.horizontalGradient(0f to Color.Transparent, COVER_ART_MASK_SOLID to Color.Black)

    /** `.cover-art:after` 第一层 `linear-gradient(90deg,var(--app-dark) 0%,transparent 73%)`。 */
    fun coverSideShade(palette: LoveBrainPalette): Brush =
        Brush.horizontalGradient(0f to palette.dark, COVER_SHADE_END to palette.dark.copy(alpha = 0f))

    /** `.cover-art:after` 第二层 `linear-gradient(0deg,#24192355,transparent 75%)`：自底向上 25% 内渐透明。 */
    fun coverBottomShade(): Brush = Brush.verticalGradient(
        0f to Color.Transparent,
        (1f - COVER_BOTTOM_SHADE_START) to Color.Transparent,
        1f to COVER_BOTTOM_SHADE
    )

    /** `.personaHero{background:linear-gradient(135deg,#fffaf9,var(--person-soft))}`。原型 `03` 的顶边强调线选择器 `.phone .detail-system .personaHero` 要求两个类是祖先关系，而它们在同一元素上，所以不生效、无顶线。 */
    fun personaHero(palette: LoveBrainPalette, tone: PersonPalette): Brush =
        Brush.linearGradient(listOf(lerp(palette.card, Color.White, 0.6f), tone.bg2))

    /** 卡内柔色块 `color-mix(in srgb,var(--card) 48%,var(--soft))`。 */
    fun tile(palette: LoveBrainPalette): Color = lerp(palette.card, palette.soft, 0.52f)

    /** `.traitglyph{background:#f4e9ef}`：rose 下就是 `--soft` 的原值，其余主题的映射值也都贴近各自 soft，直接取槽位。 */
    fun traitGlyphPlate(palette: LoveBrainPalette): Color = palette.soft

    /** `.primary:disabled{background:#d9c6d1}`。 */
    fun buttonDisabled(palette: LoveBrainPalette): Color =
        lerp(palette.paper, palette.accent, BUTTON_DISABLED_ACCENT_FRACTION)

    /** `.action.delete small{color:#b38a90}`：原型里它是危险主色 `#a64e58` 压在纸面上的弱化档（按相对亮度反解约 0.68 不透明度）。原型的 `#a64e58` 在其余主题会被重映射到强调色族而非红色，工程沿用固定的 [LoveBrainPalette.error]（与 `ui/home` 的 `DangerLink` 一致），弱化档同理。 */
    fun dangerMuted(palette: LoveBrainPalette): Color =
        palette.error.copy(alpha = DANGER_MUTED_ALPHA)

}
