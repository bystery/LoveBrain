package com.lovebrain.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.ui.home.HomeSpec as Spec
import com.lovebrain.app.ui.shell.SHELL_CONSUMES_STATUS_BAR
/** 首页字阶：封面、启动卡、金额与引语走衬线，正文与按钮走无衬线；数值一律等宽数字。 */
object HomeText {
    private val Serif = LoveBrainType.DisplaySerif
    private val Sans = LoveBrainType.BodySans

    /** 封面主标题：原型 `.headcopy h2` 29px/500/1.36、字距 1px。 */
    val CoverTitle = TextStyle(fontFamily = Serif, fontSize = 29.sp, lineHeight = 39.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)
    /** 品牌名：`.brandname` 23px/600 italic、字距 -0.7px；「Brain.」为 400 正体。 */
    val BrandName = TextStyle(fontFamily = Serif, fontSize = 23.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.7).sp, fontStyle = FontStyle.Italic)
    /** 字标第二段（原型 `.brandname i{font-weight:400}`）：`Brain.` 细正体。 */
    val BrandNameLight = BrandName.copy(fontWeight = FontWeight.Normal, fontStyle = FontStyle.Normal)
    /** `.brandcap` 8px Georgia、字距 1.75px。 */
    val BrandCaption = TextStyle(fontFamily = Serif, fontSize = 8.sp, lineHeight = 11.sp, letterSpacing = 1.75.sp)
    /** `.headcopy p` 10px、字距 2px。 */
    val CoverSubtitle = TextStyle(fontFamily = Sans, fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 2.sp)
    /** `.issue-no` italic 10px Georgia、字距 1px。 */
    val IssueNo = TextStyle(fontFamily = Serif, fontSize = 10.sp, lineHeight = 14.sp, fontStyle = FontStyle.Italic, letterSpacing = 1.sp)

    /** `.launch h3` 22px/600 衬线、字距 0.65px（08-A）。 */
    val LaunchTitle = TextStyle(fontFamily = Serif, fontSize = 22.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.65.sp)
    /** 状态行：`.state{font-size:10px;font-weight:500}`。 */
    val State = TextStyle(fontFamily = Sans, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)

    /** 二级页顶栏标题（原型 `.dtitle strong` 15px/550 衬线）与英文眉标（9px Georgia、字距 1.4px）。 */
    val PageTitle = Spec.SUBPAGE_TITLE
    val PageEyebrow = Spec.SUBPAGE_EYEBROW
    val SectionTitle = Spec.SECTION_TITLE
    /** 页头眉标与副文：`.dtiny` 10px Georgia、字距 1.8px；`.dsub` 11px/1.6。 */
    val Eyebrow = Spec.HERO_EYEBROW
    val HeroBody = Spec.HERO_BODY

    /** `.fh`：卡头 12px/600 无衬线（`lb-v32` 把 `.fh` 字族钉为 sans）。 */
    val CardTitle = TextStyle(fontFamily = Sans, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    /** 统计数字：`.nums b` 19px/500 Georgia + tabular-nums。 */
    val StatNumber = LoveBrainType.Stat.copy(lineHeight = 21.sp)
    /** `.r2-cost-ring b` 12px 与 `.r2-cost-legend b` 10px。 */
    val RingAmount = TextStyle(fontFamily = Serif, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = LoveBrainType.TABULAR_NUMS)
    val LegendValue = TextStyle(fontFamily = Serif, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = LoveBrainType.TABULAR_NUMS)
    /** `.ledger-hero>strong` 35px/500 Georgia、字距 -0.7px。 */
    val BigAmount = Spec.LEDGER_AMOUNT
    /** `.expense-box b` 24px/500 Georgia。 */
    val BoxAmount = Spec.EXPENSE_BOX_AMOUNT
    /** `.expense-row>strong` 16px/500 Georgia。 */
    val EntryAmount = TextStyle(fontFamily = Serif, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = LoveBrainType.TABULAR_NUMS)
    /** `.dquote blockquote` 24px/500/1.65 衬线、字距 0.4px。 */
    val Quote = Spec.QUOTE_TEXT
    /** `.dquote .qmark` 65px Georgia。 */
    val QuoteMark = Spec.QUOTE_MARK
    /** `.dnumber` 27px/500 Georgia + tabular-nums。 */
    val MetricNumber = Spec.METRIC_NUMBER

    /** 杂志正文（原型 `html,body` 13px）。 */
    val Body = LoveBrainType.Body13
    val Small = TextStyle(fontFamily = Sans, fontSize = 11.sp, lineHeight = 15.sp)
    val Caption = TextStyle(fontFamily = Sans, fontSize = 10.sp, lineHeight = 14.sp)
    val Tiny = TextStyle(fontFamily = Sans, fontSize = 9.sp, lineHeight = 12.sp)
}

/** 自动化锚点：结构判据靠 tag 而非文案，改一句文案不会把结构守卫弄红。 */
object HomeTags {
    const val OVERVIEW = "home7_overview"
    const val LAUNCH_CARD = "home7_launch_card"
    const val PERSON_PILL = "home7_person_pill"
    const val THEME_BUTTON = "home7_theme_button"
    const val HINT_OVERLAY = "home7_hint_overlay"
    const val HINT_PROVIDER = "home7_hint_provider"
    const val UTIL_PROVIDERS = "home7_util_providers"
    const val UTIL_CAPTURE = "home7_util_capture"
    const val CARD_INSPIRATION = "home7_card_inspiration"
    const val CARD_RECENT = "home7_card_recent"
    const val CARD_WEEK = "home7_card_week"
    const val CARD_USAGE = "home7_card_usage"
    const val SUBPAGE = "home7_subpage"
    const val PERMISSION_SHEET = "home7_permission_sheet"
    const val PROVIDER_FORM = "home7_provider_form"
    const val DELETE_CONFIRM = "home7_delete_confirm"
    const val CAPTURE_SWITCH = "home7_capture_switch"
    const val CONSENT_PANEL = "home7_consent_panel"
    const val A11Y_GO = "home7_a11y_go"
    const val TIMEOUT_OPTIONS = "home7_timeout_options"
    const val USAGE_AMOUNT = "home7_usage_amount"
    const val USAGE_LIST = "home7_usage_list"
    const val PEOPLE_LIST = "home7_people_list"
    const val THEME_OPTION = "home7_theme_option"
}

/**
 * 首页自身需要补的顶部安全区。
 *
 * 壳层让出状态栏期间（[SHELL_CONSUMES_STATUS_BAR] 为 true）恒为 0——此时再补会与壳层的 `statusBarsPadding()` 叠成双重留白；
 * 包 3 把常量置 false、壳层撤掉那一步后，这里自动变成真实状态栏高度，封面品牌栏/标题与二级页面板随之下移。
 * 概览封面本身不吃它：画报图通顶，只有封面内的文字与二级页面板需要避开状态栏。
 */
@Composable
internal fun homeTopInset(): Dp =
    if (SHELL_CONSUMES_STATUS_BAR) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/**
 * 二级页容器（原型 `.dpage.d5.polish`）：盖满内容区的自绘纸色面板，上沿让出 [HomeSpec.SUBPAGE_TOP] 露出下层封面，
 * 正文可滚动；有页脚时页脚钉在滚动区下方，末尾是 15dp 把手条。
 *
 * 不借用 AppShell 的弹窗通道（AppShellScreen 在锁定清单内），返回键由本层 [BackHandler] 接住。
 * 顶栏高度被 `HomeRouteOverlayGestureTest` 以 57dp 硬定位，改动须同步测试。
 */
@Composable
fun HomeSubPage(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = Spec.SUBPAGE_RADIUS, topEnd = Spec.SUBPAGE_RADIUS)
    Column(
        modifier = modifier
            .fillMaxSize()
            // Why padding 在 testTag 之前：带 tag 的语义节点应当就是用户看得见的那块纸色面板，
            // 断言「面板在屏内 / 露出下层封面」时量的才是面板而不是连留白一起算。
            // 代价是它的原点比根下移 SUBPAGE_TOP：对该节点 performTouchInput 时必须先减去 boundsInRoot.topLeft
            .padding(top = Spec.SUBPAGE_TOP + homeTopInset())
            .testTag(HomeTags.SUBPAGE)
            .clip(shape)
            .background(palette.paper)
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
    ) {
        SubPageHeader(title = title, eyebrow = eyebrow, backLabel = backLabel, onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = Spec.SUBPAGE_SCROLL_HORIZONTAL,
                    end = Spec.SUBPAGE_SCROLL_HORIZONTAL,
                    top = Spec.SUBPAGE_SCROLL_TOP,
                    bottom = Spec.SUBPAGE_SCROLL_BOTTOM
                ),
            content = content
        )
        if (footer != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawLine(palette.line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
                    }
                    .background(palette.soft.copy(alpha = Spec.SUBPAGE_FOOTER_BG_ALPHA))
                    .padding(
                        start = Spec.SUBPAGE_FOOTER_PADDING_H,
                        end = Spec.SUBPAGE_FOOTER_PADDING_H,
                        top = Spec.SUBPAGE_FOOTER_PADDING_TOP,
                        bottom = Spec.SUBPAGE_FOOTER_PADDING_BOTTOM
                    )
            ) { footer() }
        }
        Box(modifier = Modifier.fillMaxWidth().height(Spec.SUBPAGE_FOOT_HEIGHT), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(Spec.SUBPAGE_FOOT_GRIP_WIDTH, Spec.SUBPAGE_FOOT_GRIP_HEIGHT)
                    .clip(CircleShape)
                    .background(palette.line)
            )
        }
    }
}

/** 顶栏（原型 `.polish .dtop`）：57dp，顶部 34×3dp 把手，左侧 37dp 线框圆钮，中部衬线标题 + 英文眉标，底部细分割线。 */
@Composable
private fun SubPageHeader(title: String, eyebrow: String?, backLabel: String, onBack: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Spec.SUBPAGE_HEADER_HEIGHT)
            .drawBehind {
                drawLine(palette.line, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = Spec.SUBPAGE_GRIP_TOP)
                .size(Spec.SUBPAGE_GRIP_WIDTH, Spec.SUBPAGE_GRIP_HEIGHT)
                .clip(CircleShape)
                .background(palette.line)
        )
        IconButton(
            label = backLabel,
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = Spec.SUBPAGE_HEADER_HORIZONTAL),
            icon = LbIcons.Close,
            iconSize = Spec.SUBPAGE_HEADER_ICON
        )
        Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = HomeText.PageTitle, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            eyebrow?.let { Text(it, style = HomeText.PageEyebrow, color = palette.textSecondary, maxLines = 1) }
        }
    }
}

/** 分段 Tab（原型 `.dseg`）：无内部状态，选中项由调用方持有。 */
@Composable
fun <T> HomeSegmentTabs(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Spec.SEG_RADIUS))
            .background(palette.soft)
            .border(1.dp, palette.line, RoundedCornerShape(Spec.SEG_RADIUS))
            .padding(Spec.SEG_PADDING),
        horizontalArrangement = Arrangement.spacedBy(Spec.SEG_GAP)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            PressScaleBox(
                onClick = { onSelect(option) },
                modifier = Modifier
                    .weight(1f)
                    .height(Spec.SEG_BUTTON_HEIGHT)
                    .clip(RoundedCornerShape(Spec.SEG_BUTTON_RADIUS))
                    .background(if (isSelected) palette.card else Color.Transparent)
                    .semantics { this[SemanticsProperties.Selected] = isSelected }
            ) {
                Text(
                    label(option),
                    style = HomeText.Small,
                    color = if (isSelected) palette.dark else palette.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

/** 状态灯（原型 `.state .dot`）。读数不是按钮，不带 clickable。 */
@Composable
fun StatusLamp(color: Color, modifier: Modifier = Modifier, size: Dp = 6.dp) {
    Box(modifier = modifier.size(size).clip(CircleShape).background(color))
}

/** 节标题（原型 `.dsec`）：左衬线标题 + 右侧小注。 */
@Composable
fun SectionTitle(title: String, note: String? = null, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = Spec.SECTION_TOP, bottom = Spec.SECTION_BOTTOM, start = Spec.SECTION_HORIZONTAL, end = Spec.SECTION_HORIZONTAL),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = HomeText.SectionTitle, color = palette.dark)
        note?.let { Text(it, style = HomeText.Caption, color = palette.textSecondary) }
    }
}

/**
 * 把内容按 [mask] 的透明度羽化（原型 `mask-image`）：先画进离屏图层，再用 DstIn 只保留蒙版内的像素。
 * Why 必须离屏：否则 DstIn 会连同下层已画好的底色一起抠掉。
 */
internal fun Modifier.feather(mask: DrawScope.(Size) -> Brush): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(brush = mask(size), blendMode = BlendMode.DstIn)
    }

/** 页头大区（原型 `.dhero`）：眉题 + 衬线标题 + 副标题 + 右侧羽化装饰图。 */
@Composable
fun HeroPanel(
    eyebrow: String,
    title: String,
    body: String,
    artPath: String,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spec.HERO_MIN_HEIGHT)
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
    ) {
        // Why 外面再包一层 matchParentSize 的 Box：直接把 fillMaxWidth(比例) 与 matchParentSize 串在一起，
        // 后者会把宽约束重新钉回父宽，比例失效、花枝被拉满整卡。容器先定大小，图片才能在容器里按比例铺
        Box(modifier = Modifier.matchParentSize()) {
            AssetImage(
                assetPath = artPath,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(Spec.HERO_FLOWER_WIDTH)
                    .fillMaxHeight()
                    .feather { size ->
                        Brush.radialGradient(
                            0.10f to Color.Black,
                            0.72f to Color.Transparent,
                            center = Offset(size.width * 0.80f, size.height * 0.60f),
                            radius = size.maxDimension * 0.72f
                        )
                    }
                    .alpha(Spec.HERO_FLOWER_ALPHA)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth(Spec.HERO_COPY_MAX_WIDTH)
                .padding(horizontal = Spec.HERO_PADDING_H, vertical = Spec.HERO_PADDING_V)
        ) {
            Text(eyebrow, style = HomeText.Eyebrow, color = palette.accent)
            Spacer(Modifier.height(Spec.HERO_EYEBROW_BOTTOM))
            Text(title, style = Spec.HERO_TITLE, color = palette.dark)
            Spacer(Modifier.height(Spec.HERO_BODY_TOP))
            Text(body, style = HomeText.HeroBody, color = Spec.subText(palette))
        }
    }
}

/** 二级页卡片（原型 `.dcard` / `.dpanel`）：15dp 圆角纸色底 + 细边框。 */
@Composable
fun SubCard(
    modifier: Modifier = Modifier,
    padding: Dp = Spec.CARD_INNER_PADDING,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.line, shape)
            .padding(padding),
        content = content
    )
}

/**
 * 胶囊标签（原型 `.dtag`）：[tone] 四档对应默认 / good / warn / active。
 * good / warn 是「浅彩底 + 深字」：原型把 alpha 给的是浅粉彩底色（`#e2ead7a8` / `#f5e0c6b3`），
 * 前景则是独立的深色（`#55734e` / `#8a603e`）——不能把同一个饱和色既当底又当字。
 * 具体取值由 [pillColours] 给出，四档在五套主题下文字对比度均 ≥ 4.5:1（HomePresentationTest 逐一实算锁定）。
 */
enum class TagTone { NEUTRAL, GOOD, WARN, ACTIVE }

/** 胶囊三色：底 / 字 / 边。纯函数，便于对五套主题逐一算对比度。 */
internal data class PillColours(val background: Color, val foreground: Color, val border: Color)

internal fun pillColours(tone: TagTone, palette: LoveBrainPalette): PillColours = when (tone) {
    // `.dtag{background:#fff7ee88;border:1px solid #fffaf2aa;color:#8b5a60}`
    // 原型字色是独立的玫瑰褐；`action`（accent 82% + dark）当字在绿主题只有 4.30:1，再向 dark 调 20% 才稳过 4.5:1
    TagTone.NEUTRAL -> {
        val ink = lerp(palette.action, palette.dark, 0.20f)
        PillColours(palette.soft.copy(alpha = 0.53f), ink, LoveBrainGlass.BorderGlass.copy(alpha = 0.67f))
    }
    // `.dtag.good{background:#e2ead7a8;color:#55734e;border-color:#f3f5e7}`
    // `success(#3E7A55)` 本身偏浅，直接当字在白底上只有约 3.8:1；向主题 dark 调深 40% 才稳过 4.5:1
    TagTone.GOOD -> {
        val ink = lerp(palette.success, palette.dark, 0.40f)
        PillColours(palette.success.copy(alpha = 0.16f), ink, palette.success.copy(alpha = 0.24f))
    }
    // `.dtag.warn{background:#f5e0c6b3;color:#8a603e;border-color:#fff1df}`
    // 保留暖褐调：向主题 dark 调深 75%（45% 只有 3.79:1）
    TagTone.WARN -> {
        val ink = lerp(palette.warning, palette.dark, 0.75f)
        PillColours(palette.warning.copy(alpha = 0.18f), ink, palette.warning.copy(alpha = 0.30f))
    }
    // `.dtag.active{background:#aa6979;color:#fff9f2;border-color:#d9aab0}`
    TagTone.ACTIVE -> PillColours(palette.action, Spec.ON_ACTION, palette.accent.copy(alpha = 0.85f))
}

@Composable
fun Pill(text: String, tone: TagTone, modifier: Modifier = Modifier) {
    val colours = pillColours(tone, LoveBrainTheme.colors)
    Text(
        text = text,
        style = HomeText.Caption,
        color = colours.foreground,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(Spec.TAG_RADIUS))
            .background(colours.background)
            .border(1.dp, colours.border, RoundedCornerShape(Spec.TAG_RADIUS))
            .padding(horizontal = Spec.TAG_HORIZONTAL, vertical = Spec.TAG_VERTICAL)
    )
}

/** 图标底座（原型 `.dicon`）：34dp 圆角方块，内嵌 19dp 线框图标。 */
@Composable
fun IconBox(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = Spec.ICON_BOX) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(Spec.ICON_BOX_RADIUS))
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.soft.copy(alpha = 0.40f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, RoundedCornerShape(Spec.ICON_BOX_RADIUS)),
        contentAlignment = Alignment.Center
    ) {
        HomeIcon(icon, tint = palette.action, modifier = Modifier.size(Spec.ICON_BOX_ICON))
    }
}

/** 统一的线框图标出口：颜色一律由调用方 tint，图标自身不带语义。 */
@Composable
fun HomeIcon(imageVector: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    Icon(imageVector = imageVector, contentDescription = null, tint = tint, modifier = modifier)
}

/** 自绘紧凑开关（原型 `.dswitch` 37×22，滑块 16dp、行程 15dp）：`toggleable` 挂在轨道上，读屏与测试落在同一节点。 */
@Composable
fun HomeSwitch(
    checked: Boolean,
    onCheckedChange: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LoveBrainTheme.colors
    val track by animateColorAsState(if (checked) palette.action else palette.line, tween(MotionTokens.MOTION_SELECTION_MS), label = "switchTrack")
    val travel by animateDpAsState(if (checked) Spec.SWITCH_TRAVEL else 0.dp, tween(MotionTokens.MOTION_SELECTION_MS), label = "switchTravel")
    Box(
        modifier = modifier
            .size(Spec.SWITCH_WIDTH, Spec.SWITCH_HEIGHT)
            .clip(CircleShape)
            .background(track)
            .border(1.dp, LoveBrainGlass.BorderGlass, CircleShape)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onCheckedChange() }),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .padding(start = Spec.SWITCH_THUMB_INSET)
                .offset(x = travel)
                .size(Spec.SWITCH_THUMB)
                .clip(CircleShape)
                .background(Spec.ON_ACTION)
        )
    }
}

/** 自绘单选圈（原型 `.dcheck input` 17px）：选中为主题色描边 + 实心内点。 */
@Composable
fun HomeRadio(selected: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    val tint = if (selected) palette.action else palette.line
    Box(
        modifier = modifier
            .size(Spec.CHECK_SIZE)
            .clip(CircleShape)
            .border(1.5.dp, tint, CircleShape)
            .then(if (onClick != null) Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Box(Modifier.size(7.dp).clip(CircleShape).background(tint))
    }
}

/** 自绘复选框（原型 `.dcheck input` 17px）：选中为主题色底 + 白勾。 */
@Composable
fun HomeCheckBox(checked: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = modifier
            .size(Spec.CHECK_SIZE)
            .clip(RoundedCornerShape(5.dp))
            .background(if (checked) palette.action else palette.card)
            .border(1.dp, if (checked) palette.action else palette.line, RoundedCornerShape(5.dp))
            .then(if (onClick != null) Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick?.invoke() }) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (checked) HomeIcon(LbIcons.Check, tint = Spec.ON_ACTION, modifier = Modifier.size(11.dp))
    }
}
