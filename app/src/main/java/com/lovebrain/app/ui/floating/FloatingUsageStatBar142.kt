package com.lovebrain.app.ui.floating

/*
 * 悬浮窗顶部的花费统计行：v1.4.2 `ui/panel/stats/UsageStatBar.kt` + `UsageStatPlan.kt` 的移植。
 *
 * **永远只占一行。** 决策全在下面那组纯函数（分组、要不要轮播、每页摆在哪、什么时候换组），
 * 渲染层只管三件事：
 * 1. 一格 = 完整的「标签＋值」原子项，排成一段 Text（`maxLines = 1`、`softWrap = false`）——
 *    标签与数值之间没有能各自换行的缝隙，挤不出第二行、也不缩字；
 * 2. 量宽：每格按无限宽约束量出自己的自然宽，分组与换组方案全部由这些实测值决定；
 * 3. 摆：一组 = 一页，页与页按 12dp 挨个摆开，只把当前页平移进行里，其余页整页停在行外——
 *    静止态里「半个数字」这个形状不存在。
 *
 * 一行放得下就只有一组：不轮播、不渐隐、一个指针输入都不接（顶部拖动不受影响）。
 * 放不下才整组换（4s 一轮）、淡入淡出（150ms）、允许横向滑到别的组，两侧留 8dp 渐隐表示「那边还有内容」。
 *
 * 手势归属（与 142 同一条约束）：本组件只认领**横向**越过 slop 的那一段，且挂在自己这颗粒子上；
 * 竖向一寸都不抢 ⇒ 同一块矩形里按住上下拖，移动的是悬浮窗（归外层拖动带）。
 * **不许**把这条横向拖拽搬到外层拖动带上、也不许并进带子那一次 `pointerInput`：
 * 两颗 owner 一旦并成一颗，带子左右那几 dp 的横向拖动就跟着变成换组，窗口再也拖不走。
 *
 * ⚠ 待真机验证：横向换组与竖向拖窗在同一矩形里的手势归属（单测的 `performTouchInput` 不等价于真机触摸分发）。
 */

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.floating.FloatingUsageStat
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay

// ══════════════════════ 常量（142 `UsageStatPlan.kt`） ══════════════════════

/** 自动换组的停顿：看得清的几秒级常量。一行放得下时它根本不参与渲染 */
internal const val USAGE_STAT_GROUP_INTERVAL_MS = 4_000L

/** 换组时那一记淡入淡出的时长：只动 alpha，不动位置 */
internal const val USAGE_STAT_CROSSFADE_MS = 150

/** 组内、组间同一档间距（142 `Spacing.lg`） */
internal val USAGE_STAT_GROUP_GAP: Dp = 12.dp

/** 两侧渐隐带的宽度：只有「确实还有内容在那边」且「这一侧留得下这条带」时才画 */
internal val USAGE_STAT_FADE_WIDTH: Dp = 8.dp

/** 还没量到宽度的那一帧用的保底切法：按现有字段顺序、每组最多三格 */
private const val USAGE_STAT_MAX_FIELDS_IN_ONE_GROUP = 3

/** 横向滑到其他组的手势阈值：位移超过视口的这一比例（或甩速过线）才算「要翻过去」 */
private const val USAGE_STAT_SWIPE_FRACTION = 0.34f

/** 甩动翻页的最低速度（px/s）；低于它就只认位移 */
private const val USAGE_STAT_FLING_VELOCITY_PX = 900f

/** 极窄那一行也要能说出「翻一下」：位移阈值最低取这个数（px） */
private const val USAGE_STAT_SWIPE_MIN_PX = 24f

/** 「平移到底了没有」的容差（px） */
private const val USAGE_STAT_PAN_EPSILON_PX = 0.5f

/** 渐隐带底色（`SurfaceBase`）的浓度：淡的是留白，不是数字 */
private const val USAGE_STAT_FADE_EDGE_ALPHA = 0.92f

/** 渐隐带最多吃掉这一行的这一比例：行本身很窄时宁可不淡，也不把字盖住 */
private const val USAGE_STAT_FADE_MAX_FRACTION = 0.5f

/** 语义锚点。页那一档带序号后缀（`usage_stat_page_0`…）：判「整组换、没裁半个数字」要能说出是哪一组 */
internal object UsageStatTags {
    const val BAR = "usage_stat_bar"
    const val STRIP = "usage_stat_strip"
    const val PAGE_PREFIX = "usage_stat_page_"
    const val FADE_LEADING = "usage_stat_fade_leading"
    const val FADE_TRAILING = "usage_stat_fade_trailing"
}

/** 使用统计的一格：**数值**（单位跟着数值一起给）+ **标签**。整串给进来，组件只统一「怎么排」 */
internal data class UsageStatField(
    val label: String,
    val value: String,
    /** 强调档：数值抬到 SemiBold（142 只有「今日」费用是强调格） */
    val highlight: Boolean = false
)

// ══════════════════════ 分组 ══════════════════════

/**
 * 保底切法（还没量到宽度时的那一帧）：按**现有字段的先后**切。
 * 三格以内不切，超过三格切成两到三组、每组最多三格。
 */
internal fun groupUsageStatFields(fields: List<UsageStatField>): List<List<UsageStatField>> {
    if (fields.isEmpty()) return emptyList()
    if (fields.size <= USAGE_STAT_MAX_FIELDS_IN_ONE_GROUP) return listOf(fields)
    val perGroup = ceil(fields.size / 2.0).toInt().coerceAtMost(USAGE_STAT_MAX_FIELDS_IN_ONE_GROUP)
    return fields.chunked(perGroup)
}

/**
 * 一整组的自然宽 = 各格自然宽之和 + 组内间距；任一格还没量到就返回 null（= 维持平铺）。
 * 只用加法 ⇒「组宽」与「格宽」永远是同一把尺。
 */
internal fun usageStatGroupWidthPx(
    items: List<UsageStatField>,
    widthOfItem: (UsageStatField) -> Int?,
    gapPx: Int
): Int? {
    if (items.isEmpty()) return 0
    var total = 0
    items.forEachIndexed { index, item ->
        val width = widthOfItem(item) ?: return null
        total += width + if (index == 0) 0 else gapPx
    }
    return total
}

/**
 * 按**实测宽度**把原子项顺序装进这一行：装得下就只有一组（不轮播），装不下才另起一组。
 *
 * 每组的容量先扣掉两侧渐隐带 ⇒「换组」与「渐隐有地方落」是同一件事：淡掉的永远是留白，不是数字本身。
 * 单格本身就比容量还宽时它独占一组——被拆开的是组，不是数字。
 */
internal fun groupUsageStatFieldsByWidth(
    fields: List<UsageStatField>,
    widthOfItem: (UsageStatField) -> Int?,
    viewportPx: Int,
    gapPx: Int,
    fadeWidthPx: Int
): List<List<UsageStatField>> {
    if (fields.isEmpty()) return emptyList()
    val capacity = viewportPx - fadeWidthPx * 2
    val groups = ArrayList<List<UsageStatField>>()
    var current = ArrayList<UsageStatField>()
    var currentWidth = 0
    fields.forEach { item ->
        val width = widthOfItem(item) ?: return groupUsageStatFields(fields)
        if (current.isEmpty()) {
            current.add(item)
            currentWidth = width
        } else if (currentWidth + gapPx + width <= capacity) {
            current.add(item)
            currentWidth += gapPx + width
        } else {
            groups.add(current.toList())
            current = arrayListOf(item)
            currentWidth = width
        }
    }
    groups.add(current.toList())
    return groups
}

// ══════════════════════ 换组方案 ══════════════════════

/**
 * 一页 = 一次摆出来的**完整一组**。
 * @param width 这一页的自然宽；`null` = 还没量到（首帧按「放得下」处理，不轮播也不渐隐）
 * @param fitsViewport 整页摆进这一行要多宽；`false` = 连一整格都放不下这一行，
 *   组件仍然只画一行、仍然整页换，但**诚实**地把这个事实报出去，由渲染层给这一页开横向平移
 */
internal data class UsageStatPage(
    val fields: List<UsageStatField>,
    val width: Dp?,
    val fitsViewport: Boolean,
    val fadeLeading: Boolean,
    val fadeTrailing: Boolean
)

/** @param rotates 要不要整组轮播：`false` 时各页同时摆在这一行里 */
internal data class UsageStatLayout(
    val pages: List<UsageStatPage>,
    val rotates: Boolean,
    val gap: Dp
) {
    val pageCount: Int get() = pages.size
}

/** 放得下就不轮播——这条判据只有这一个所有者 */
internal fun planUsageStatLayout(
    groups: List<List<UsageStatField>>,
    measuredWidth: (List<UsageStatField>) -> Dp?,
    availableWidth: Dp,
    gap: Dp = USAGE_STAT_GROUP_GAP,
    fadeWidth: Dp = USAGE_STAT_FADE_WIDTH
): UsageStatLayout {
    if (groups.isEmpty()) return UsageStatLayout(pages = emptyList(), rotates = false, gap = gap)

    val groupWidths = groups.map { measuredWidth(it) }
    if (groupWidths.any { it == null }) {
        // 还没量到：不轮播、不渐隐（这一帧的居中由渲染层保底）
        return UsageStatLayout(groups.map { UsageStatPage(it, null, true, false, false) }, false, gap)
    }

    val totalWidth = groupWidths.fold(0f) { acc, width -> acc + width!!.value } + gap.value * (groups.size - 1)
    if (totalWidth <= availableWidth.value) {
        // 一行放得下 ⇒ 全部同时摆出来，不做任何切换
        val pages = groups.map { UsageStatPage(it, measuredWidth(it), true, false, false) }
        return UsageStatLayout(pages, rotates = false, gap = gap)
    }

    val pageFields = groups.flatMap { group ->
        if ((measuredWidth(group)?.value ?: 0f) <= availableWidth.value) listOf(group) else group.map { listOf(it) }
    }
    val last = pageFields.lastIndex
    val pages = pageFields.mapIndexed { index, fields ->
        val width = measuredWidth(fields)
        // 渐隐要落在**留白**里：页宽吃掉整行时不画，否则淡掉的就是数字本身
        val margin = (availableWidth.value - (width?.value ?: availableWidth.value)) / 2f
        val roomForFade = width != null && margin >= fadeWidth.value
        UsageStatPage(
            fields = fields,
            width = width,
            fitsViewport = width == null || width.value <= availableWidth.value,
            fadeLeading = roomForFade && index > 0,
            fadeTrailing = roomForFade && index < last
        )
    }
    return UsageStatLayout(pages, rotates = pages.size > 1, gap = gap)
}

// ══════════════════════ 几何 ══════════════════════

/** 组在自然排布里各自的左缘 */
internal fun usageStatNaturalStartsPx(widthsPx: List<Int>, gapPx: Int): List<Float> {
    val starts = ArrayList<Float>(widthsPx.size)
    var cursor = 0f
    widthsPx.forEach { width ->
        starts.add(cursor)
        cursor += width + gapPx
    }
    return starts
}

/**
 * 每一页该往哪走（相对自然位置的位移，px）。
 *
 * 静止态的不变式：当前页整页落在视口里，其余页整页停在视口外。
 * 整行放得下（不轮播、不超宽）时按实测宽相对视口**居中**；宽还没量到时不猜，返回全 0，
 * 那一帧的居中交给渲染层 Box 的 `contentAlignment` 保底。
 * 当前页本身比这一行还宽时它**不居中**（居中会把标签和金额头几位一起裁掉），保持行首对齐 + `panPx` 横向平移。
 */
internal fun usageStatPageTranslationsPx(
    widthsPx: List<Int>,
    gapPx: Int,
    viewportPx: Int,
    page: Int,
    dragPx: Float,
    rotates: Boolean,
    panPx: Float = 0f,
    oversizedPage: Boolean = false
): List<Float> {
    if (widthsPx.isEmpty()) return emptyList()
    if (!rotates && !oversizedPage) {
        val totalRowWidthPx = widthsPx.sum() + gapPx * (widthsPx.size - 1)
        val canCenter = viewportPx > 0 && widthsPx.all { it > 0 } && totalRowWidthPx <= viewportPx
        return if (canCenter) List(widthsPx.size) { (viewportPx - totalRowWidthPx) / 2f } else List(widthsPx.size) { 0f }
    }
    val starts = usageStatNaturalStartsPx(widthsPx, gapPx)
    val current = page.coerceIn(0, widthsPx.lastIndex)
    val clamped = dragPx.coerceIn(-viewportPx.toFloat(), viewportPx.toFloat())
    val outside = (viewportPx + gapPx).toFloat()
    val lefts = widthsPx.indices.map { index ->
        when {
            index == current -> {
                val rest = if (oversizedPage) 0f else (viewportPx - widthsPx[index]) / 2f
                rest + panPx + clamped
            }
            index == current + 1 && clamped < 0f -> viewportPx + clamped
            index == current - 1 && clamped > 0f -> -widthsPx[index] + clamped
            index > current -> outside + (index - current - 1) * outside
            else -> -(widthsPx[index] + outside + (current - index - 1) * outside)
        }
    }
    return lefts.indices.map { lefts[it] - starts[it] }
}

/** 这一格比这一行还宽时能横向平移的距离（px）；0 = 放得下 */
internal fun usageStatItemPanRangePx(pageWidthPx: Int, viewportPx: Int): Int =
    if (viewportPx <= 0) 0 else (pageWidthPx - viewportPx).coerceAtLeast(0)

/** 平移落点：先看完这一格（行首 ↔ 行尾），撞到底之后剩下的位移才归翻页 */
internal fun usageStatPanAfterDrag(panPx: Float, delta: Float, rangePx: Int): Float =
    (panPx + delta).coerceIn(-rangePx.toFloat(), 0f)

/** 哪一侧要画渐隐：整组摆得下时看分组方案给的那两侧；当前页超宽被平移时，看那一侧还有没有没看完的内容 */
internal fun usageStatFadeSides(
    fadeLeading: Boolean,
    fadeTrailing: Boolean,
    panPx: Float,
    panRangePx: Int
): Pair<Boolean, Boolean> {
    if (panRangePx <= 0) return fadeLeading to fadeTrailing
    val moreLeft = panPx < -USAGE_STAT_PAN_EPSILON_PX
    val moreRight = -panPx < panRangePx - USAGE_STAT_PAN_EPSILON_PX
    return (fadeLeading || moreLeft) to (fadeTrailing || moreRight)
}

// ══════════════════════ 换组 ══════════════════════

/** 到点就换下一组；**用户正在滑的时候一律不跳** */
internal fun usageStatPageAfterTick(page: Int, pageCount: Int, dragging: Boolean): Int =
    if (dragging || pageCount < 2) page else (page + 1) % pageCount

/** 手动滑完之后的落点：位移或甩速过线才换组，轻一下不跳；两端不越过 */
internal fun usageStatPageAfterDrag(page: Int, pageCount: Int, dragPx: Float, velocityPx: Float, viewportPx: Int): Int {
    if (pageCount < 2) return page.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val threshold = max(viewportPx * USAGE_STAT_SWIPE_FRACTION, USAGE_STAT_SWIPE_MIN_PX)
    val forward = dragPx < 0f || (dragPx == 0f && velocityPx < 0f)
    val moved = abs(dragPx) >= threshold || abs(velocityPx) >= USAGE_STAT_FLING_VELOCITY_PX
    val target = when {
        !moved -> page
        forward -> page + 1
        else -> page - 1
    }
    return target.coerceIn(0, pageCount - 1)
}

/** 换组方案变了要不要校正页号：只在分组结构变了的时候动，数值后台更新不动 */
internal fun usageStatPageAfterStructureChange(page: Int, pageCount: Int): Int =
    if (pageCount <= 0) 0 else page.coerceIn(0, pageCount - 1)

// ══════════════════════ 渲染 ══════════════════════

/** 把 UI 模型念成五格（顺序即摆出来的顺序）；账本未加载或没有可念的格时返回空，调用方不画这一行 */
internal fun FloatingUsageStat?.toUsageStatFields(): List<UsageStatField> {
    val stat = this ?: return emptyList()
    return buildList {
        add(UsageStatField("今日", stat.todayCost, highlight = true))
        add(UsageStatField("本次", stat.lastCost))
        stat.firstTokenSeconds?.let { add(UsageStatField("首字", it)) }
        add(UsageStatField("累计", "${stat.generateCount}次"))
        add(UsageStatField("已统计", stat.totalCost))
    }
}

/**
 * 顶部那一行花费统计。
 *
 * 挂法沿用 142：它是外层拖动带（`FloatingTags.GRAB`）的**子层**，自己按一行的高度居中溢出绘制
 * （`wrapContentHeight(unbounded = true)`），所以外层那只 4dp 槽位既挤不出第二行、也裁不掉这一行。
 * 横向换组手势长在本组件自己那颗粒子上，竖向留给外层拖动带——见文件头「手势归属」。
 *
 * @param fields 已经格式化好的格子；一行放得下时只居中平铺，放不下时按 [planUsageStatLayout] 整组轮播
 * @param onDragStarted 换组手势起手/松手时通知宿主（拖动期间宿主不应触发「窗外收起」）；
 *   一行放得下时本组件不装手势，这两个回调不会被调用
 */
@Composable
internal fun FloatingUsageStatBar142(
    fields: List<UsageStatField>,
    modifier: Modifier = Modifier,
    onGestureStart: () -> Unit = {},
    onGestureEnd: () -> Unit = {}
) {
    val density = LocalDensity.current
    val gap = USAGE_STAT_GROUP_GAP
    val gapPx = with(density) { gap.roundToPx() }
    val fadePx = with(density) { USAGE_STAT_FADE_WIDTH.roundToPx() }

    /** 这一行的行宽（= 视口）：由外层给 */
    var viewportPx by remember { mutableIntStateOf(0) }
    /** 格子**所在位置**的实测自然宽（px）。位置是稳定的键：数值改了只重量这一格，不清表 */
    val slotWidthPx = remember { mutableStateMapOf<Int, Int>() }
    var page by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    /** 单格超宽时这一格自己的横向位移（≤ 0）：先把它看完，剩下的位移才用于翻页 */
    var panPx by remember { mutableFloatStateOf(0f) }

    val slotOf = HashMap<UsageStatField, Int>(fields.size)
    fields.forEachIndexed { index, item -> slotOf[item] = index }
    val widthOf: (UsageStatField) -> Int? = { item -> slotOf[item]?.let { slotWidthPx[it] } }

    // 还没量到的那一帧：按保底切法 + 空宽度开出不轮播/不渐隐的方案，摆位由 Box 的 contentAlignment 居中保底
    val measuredEverything = viewportPx > 0 && fields.isNotEmpty() && fields.all { widthOf(it) != null }
    val availableWidth = with(density) { viewportPx.toDp() }

    val groups = if (measuredEverything) {
        groupUsageStatFieldsByWidth(fields, widthOf, viewportPx, gapPx, fadePx)
    } else {
        groupUsageStatFields(fields)
    }
    val layout = planUsageStatLayout(
        groups = groups,
        measuredWidth = { items ->
            if (!measuredEverything) null
            else usageStatGroupWidthPx(items, widthOf, gapPx)?.let { with(density) { it.toDp() } }
        },
        availableWidth = availableWidth,
        gap = gap
    )
    val pages = layout.pages
    val pageCount = layout.pageCount
    val current = usageStatPageAfterStructureChange(page, pageCount)
    val widthsPx = pages.map { usageStatGroupWidthPx(it.fields, widthOf, gapPx) ?: 0 }
    val panRangePx = usageStatItemPanRangePx(widthsPx.getOrElse(current) { 0 }, viewportPx)
    val oversizedPage = panRangePx > 0
    val translations = usageStatPageTranslationsPx(
        widthsPx = widthsPx,
        gapPx = gapPx,
        viewportPx = viewportPx,
        page = current,
        dragPx = dragPx,
        rotates = layout.rotates,
        panPx = if (oversizedPage) panPx else 0f,
        oversizedPage = oversizedPage
    )

    /** 分组结构（有哪几组、每组是哪些标签）：数值后台更新不动它，所以定时器与页号都不重置 */
    val structureKey = pages.joinToString("/") { statPage -> statPage.fields.joinToString(",") { it.label } }
    val gestureEnabled = layout.rotates || oversizedPage

    val latest by rememberUpdatedState(
        SwipeSnapshot(gestureEnabled, pageCount, current, viewportPx, panRangePx)
    )

    // 定时与手势写的是**同一个** page，且定时器在拖动期间整个被拆掉
    LaunchedEffect(structureKey, layout.rotates, dragging, pageCount) {
        if (!layout.rotates || dragging || pageCount < 2) return@LaunchedEffect
        while (true) {
            delay(USAGE_STAT_GROUP_INTERVAL_MS)
            page = usageStatPageAfterTick(page, pageCount, dragging)
        }
    }
    // 只有分组结构变了才校正页号（越界就退回还剩的那一组）；只剩一组时上面的定时器自己就不跑了
    LaunchedEffect(structureKey, pageCount) {
        page = usageStatPageAfterStructureChange(page, pageCount)
    }
    // 换组之后上一格的平移归零：新的一组从头看起
    LaunchedEffect(structureKey, current) {
        panPx = 0f
    }
    // 格子少了就把落在后面的旧读数清掉（不牵连页号与定时器）
    LaunchedEffect(fields.size) {
        slotWidthPx.keys.filter { it >= fields.size }.forEach { slotWidthPx.remove(it) }
    }

    val dragState = rememberDraggableState { delta ->
        if (latest.gestureEnabled) {
            dragging = true
            val limit = latest.viewportPx.toFloat()
            if (latest.panRangePx > 0) {
                // 先把这一格横向看完：撞到行尾之后剩下的位移才是「翻页意图」
                val before = panPx
                val after = usageStatPanAfterDrag(before, delta, latest.panRangePx)
                panPx = after
                val leftover = delta - (after - before)
                dragPx = if (leftover == 0f) 0f else (dragPx + leftover).coerceIn(-limit, limit)
            } else {
                dragPx = (dragPx + delta).coerceIn(-limit, limit)
            }
        }
    }
    // 只在「真的放不下」时装横向手势：一行放得下时这个组件不接任何指针输入
    val swipe = if (gestureEnabled) {
        Modifier.draggable(
            state = dragState,
            orientation = Orientation.Horizontal,
            onDragStarted = { dragging = true; onGestureStart() },
            onDragStopped = { velocity ->
                val target = usageStatPageAfterDrag(latest.page, latest.pageCount, dragPx, velocity, latest.viewportPx)
                dragPx = 0f
                dragging = false
                if (latest.pageCount > 0) page = target
                onGestureEnd()
            }
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .testTag(UsageStatTags.BAR)
            .fillMaxWidth()
            // 高度按自己一行量：外层那只槽位既挤不出第二行，也裁不掉这一行
            .wrapContentHeight(unbounded = true)
            .onSizeChanged { viewportPx = it.width }
            .clipToBounds()
            .then(swipe),
        // 首帧「先按居中布局」保底：未测量那一帧不默认左贴边。Box 的水平位置由 fillMaxWidth 的
        // 量算约束决定，早于 onSizeChanged 把 viewportPx 灌进换组方案 ⇒ 这一帧已按真实视口居中。
        // 测量完成后回到 TopStart，改由 usageStatPageTranslationsPx 用实测宽相对视口居中。
        contentAlignment = if (!measuredEverything) Alignment.TopCenter else Alignment.TopStart
    ) {
        Row(
            modifier = Modifier
                .wrapContentWidth(unbounded = true, align = Alignment.Start)
                .testTag(UsageStatTags.STRIP),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.Start)
        ) {
            pages.forEachIndexed { index, statPage ->
                // 页与页都按「这一组排成一行要多宽」来量与摆（外层 unbounded ⇒ 无限宽约束）
                val isCurrent = index == current
                val pullingIn = dragging && layout.rotates &&
                    ((index == current + 1 && dragPx < 0f) || (index == current - 1 && dragPx > 0f))
                val onScreen = !layout.rotates || isCurrent || pullingIn
                // 淡入淡出只改 alpha；位置在换组那一帧就落定（不飘几何）
                val pageAlpha = usageStatPageAlpha(if (onScreen) 1f else 0f)
                Row(
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true, align = Alignment.Start)
                        .testTag(UsageStatTags.PAGE_PREFIX + index)
                        .graphicsLayer {
                            alpha = pageAlpha
                            translationX = translations.getOrElse(index) { 0f }
                        },
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.Start)
                ) {
                    statPage.fields.forEach { item ->
                        UsageStatFieldText(
                            item = item,
                            modifier = Modifier.measureNaturalWidth { width ->
                                val slot = slotOf[item] ?: return@measureNaturalWidth
                                if (slotWidthPx[slot] != width) slotWidthPx[slot] = width
                            }
                        )
                    }
                }
            }
        }

        val shownPage = pages.getOrNull(current)
        if (shownPage != null && viewportPx > 0) {
            // 渐隐带淡的是留白，不是数字；底色跟外框同一路透明度——外框多透，遮罩就多透，
            // 不再是一块固定的浅灰实心渐变（Phase 7：无浅灰不透明渐隐遮罩）。
            val surfaceFade = LoveBrainTheme.colors.paper.copy(
                alpha = LocalPanelSurfaceAlpha.current * USAGE_STAT_FADE_EDGE_ALPHA
            )
            val (fadeLeft, fadeRight) = usageStatFadeSides(
                fadeLeading = shownPage.fadeLeading,
                fadeTrailing = shownPage.fadeTrailing,
                panPx = if (oversizedPage) panPx else 0f,
                panRangePx = panRangePx
            )
            val fraction = min(
                USAGE_STAT_FADE_MAX_FRACTION,
                USAGE_STAT_FADE_WIDTH.value / max(1f, availableWidth.value)
            )
            if (fadeLeft) {
                Box(
                    Modifier
                        .matchParentSize()
                        .testTag(UsageStatTags.FADE_LEADING)
                        .background(
                            Brush.horizontalGradient(
                                0f to surfaceFade,
                                fraction to Color.Transparent
                            )
                        )
                )
            }
            if (fadeRight) {
                Box(
                    Modifier
                        .matchParentSize()
                        .testTag(UsageStatTags.FADE_TRAILING)
                        .background(
                            Brush.horizontalGradient(
                                (1f - fraction) to Color.Transparent,
                                1f to surfaceFade
                            )
                        )
                )
            }
        }
    }
}

/**
 * 让这一格**按自己的自然宽**去量：外层槽位、这一行的行宽都不许被当成这一格该有的宽度——
 * 被约束挤瘦过的金额末几位就是用户看到的「半个数字」，分组再拿这个假宽度去算会连着错下去。
 * 量到的自然宽一边回灌给 [onMeasured]（分组与摆位用的是同一把尺），一边就是这一格摆出来的宽度。
 */
private fun Modifier.measureNaturalWidth(onMeasured: (Int) -> Unit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(
            constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        )
        onMeasured(placeable.width)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

/**
 * 一格的原子项：标签在前、数值在后，**一段 Text**、一行、不换行、不缩字。
 * 颜色跟主题走（Phase 7：主题 100% 跟随主 App）：标签 `textHint` / 数值 `textPrimary`，
 * 强调格（今日费用）抬到 SemiBold 并用 `accentDeep` 点睛。
 */
@Composable
private fun UsageStatFieldText(item: UsageStatField, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val text = remember(item.label, item.value, item.highlight, palette) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = palette.textHint)) {
                append(item.label)
                append(' ')
            }
            withStyle(
                if (item.highlight) {
                    SpanStyle(color = palette.accentDeep, fontWeight = FontWeight.SemiBold)
                } else {
                    SpanStyle(color = palette.textPrimary)
                }
            ) {
                append(item.value)
            }
        }
    }
    Text(
        text = text,
        modifier = modifier,
        style = PanelLabel.copy(fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
        color = palette.textHint,
        maxLines = 1,
        softWrap = false
    )
}

/** 换组那一记淡入淡出：只动 alpha，位置在切换那一帧就落定 */
@Composable
private fun usageStatPageAlpha(target: Float): Float =
    animateFloatAsState(
        targetValue = target,
        animationSpec = tween(USAGE_STAT_CROSSFADE_MS),
        label = "usageStatGroupFade"
    ).value

/** 手势回调要读的只有这几样：打包进 [rememberUpdatedState]，拖动期间不会读到旧值 */
private data class SwipeSnapshot(
    val gestureEnabled: Boolean,
    val pageCount: Int,
    val page: Int,
    val viewportPx: Int,
    val panRangePx: Int
)
