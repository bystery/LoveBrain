package com.lovebrain.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing

/** 首页字阶：原型封面、启动卡、引语与金额走衬线/Georgia，其余沿用 sans。 */
object HomeText {
    private val Serif = FontFamily.Serif

    val CoverTitle = TextStyle(fontFamily = Serif, fontSize = 24.sp, lineHeight = 33.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp)
    val BrandName = TextStyle(fontFamily = Serif, fontSize = 23.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
    val LaunchTitle = TextStyle(fontFamily = Serif, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
    val PageTitle = TextStyle(fontFamily = Serif, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val SectionTitle = TextStyle(fontFamily = Serif, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val UtilityTitle = TextStyle(fontFamily = Serif, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
    val CardTitle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    val StatNumber = TextStyle(fontFamily = Serif, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium)
    val BigAmount = TextStyle(fontFamily = Serif, fontSize = 35.sp, lineHeight = 40.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.6).sp)
    val EntryAmount = TextStyle(fontFamily = Serif, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val Eyebrow = TextStyle(fontFamily = Serif, fontSize = 9.sp, lineHeight = 12.sp, letterSpacing = 1.4.sp)
    val Quote = TextStyle(fontFamily = Serif, fontSize = 24.sp, lineHeight = 39.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp)
    val Body = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    val Small = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    val Caption = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    val Tiny = TextStyle(fontSize = 9.sp, lineHeight = 12.sp)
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
 * 二级页容器：盖满内容区的自绘浮层，正文可滚动。
 * 不借用 AppShell 的弹窗通道（AppShellScreen 在锁定清单内），返回键由本层 [BackHandler] 接住。
 */
@Composable
fun HomeSubPage(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    footer: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp)
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(HomeTags.SUBPAGE)
            .clip(shape)
            .background(palette.paper)
            .border(1.dp, palette.card, shape)
    ) {
        SubPageHeader(title = title, eyebrow = eyebrow, backLabel = backLabel, onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.md, vertical = Spacing.sm)
        ) {
            content()
            Spacer(Modifier.height(Spacing.lg))
        }
        Box(Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm)) { footer() }
    }
}

@Composable
private fun SubPageHeader(
    title: String,
    eyebrow: String?,
    backLabel: String,
    onBack: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(57.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .size(width = 34.dp, height = 3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.line)
        )
        IconButton(
            label = backLabel,
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterStart),
            icon = { BackGlyph() }
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = HomeText.PageTitle, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            eyebrow?.let { Text(it, style = HomeText.Eyebrow, color = palette.textSecondary) }
        }
    }
}

/** 分段 Tab（原型 `.dseg`）：无内部状态，选中项由调用方持有。 */
@Composable
fun <T> HomeSegmentTabs(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.soft)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            PressScaleBox(
                onClick = { onSelect(option) },
                modifier = Modifier
                    .weight(1f)
                    .height(31.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) palette.card else Color.Transparent)
                    .semantics { this[SemanticsProperties.Selected] = isSelected },
                centerContent = {
                    Text(
                        label(option),
                        style = HomeText.Small,
                        color = if (isSelected) palette.dark else palette.textSecondary,
                        maxLines = 1
                    )
                }
            )
        }
    }
}

/** 原型 `ease-snappy` 按压：`scale(0.975)` 110ms，不叠涟漪。禁用时整体降透明且不吃点击。 */
@Composable
fun PressScaleBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role? = null,
    centerContent: @Composable () -> Unit
) {
    Box(
        modifier = modifier.pressScale(enabled, role, onClick),
        contentAlignment = Alignment.Center
    ) {
        centerContent()
    }
}

/** 同一颗按压件，但内容拿到 [BoxScope]：装饰图要绝对定位、文字又要居中的卡（启动卡、工具条）用它。 */
@Composable
fun PressScaleBoxScope(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.pressScale(enabled, role, onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/** 原型 `ease-snappy` 按压的唯一实现：`scale(0.975)` 110ms，不叠涟漪；禁用时整体降透明且不吃点击。 */
@Composable
private fun Modifier.pressScale(enabled: Boolean, role: Role?, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) MotionTokens.SCALE_PRESS else 1f,
        animationSpec = tween(MotionTokens.MOTION_PRESS_MS),
        label = "pressScale"
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else 0.45f
        }
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/** 状态灯：读数不是按钮，不带 clickable。 */
@Composable
fun StatusLamp(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
    )
}

/** 节标题（原型 `.dsec`）：左标题 + 右侧小注。 */
@Composable
fun SectionTitle(title: String, note: String? = null, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = HomeText.SectionTitle, color = palette.dark)
        note?.let { Text(it, style = HomeText.Caption, color = palette.textSecondary) }
    }
}

/** 页头大区（原型 `.dhero`）：眉题 + 标题 + 副标题 + 右侧装饰图。 */
@Composable
fun HeroPanel(
    eyebrow: String,
    title: String,
    body: String,
    artPath: String,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 100.dp)
            .clip(RoundedCornerShape(MotionTokens.RadiusLg))
            .background(palette.soft)
    ) {
        AssetImage(
            assetPath = artPath,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.46f)
                .height(100.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .padding(horizontal = 15.dp, vertical = 18.dp)
        ) {
            Text(eyebrow, style = HomeText.Eyebrow, color = palette.accent)
            Spacer(Modifier.height(Spacing.sm))
            Text(title, style = HomeText.LaunchTitle, color = palette.dark)
            Spacer(Modifier.height(Spacing.xs))
            Text(body, style = HomeText.Small, color = palette.textSecondary)
        }
    }
}

/** 主按钮（原型 `.dprimary`）。 */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) palette.accent else palette.disabledBg)
            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
    ) {
        Text(text, style = HomeText.Small.copy(fontWeight = FontWeight.Medium), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 次按钮（原型 `.dsecondary`）。 */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(10.dp))
            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
    ) {
        Text(text, style = HomeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 危险动作链接（原型 `.dangerlink`）。 */
@Composable
fun DangerLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .heightIn(min = 34.dp)
            .padding(horizontal = Spacing.sm)
    ) {
        Text(text, style = HomeText.Small.copy(fontWeight = FontWeight.Medium), color = LoveBrainTheme.colors.error)
    }
}

/** 圆形图标钮（原型 37×37）：[label] 进 contentDescription，供读屏与语义测试定位。 */
@Composable
fun IconButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: @Composable () -> Unit
) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .size(37.dp)
            .clip(CircleShape)
            .background(LoveBrainTheme.colors.soft)
            .semantics { contentDescription = label }
    ) { icon() }
}

/** 关闭「✕」字形。 */
@Composable
fun CloseGlyph(modifier: Modifier = Modifier, color: Color = LoveBrainTheme.colors.dark) {
    Canvas(modifier.size(14.dp)) {
        drawLine(color, Offset(2f, 2f), Offset(size.width - 2f, size.height - 2f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        drawLine(color, Offset(size.width - 2f, 2f), Offset(2f, size.height - 2f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
}

/** 返回「‹」字形。 */
@Composable
fun BackGlyph(modifier: Modifier = Modifier, color: Color = LoveBrainTheme.colors.dark) {
    Canvas(modifier.size(16.dp)) {
        drawLine(color, Offset(size.width * 0.62f, 2f), Offset(size.width * 0.3f, size.height / 2f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(color, Offset(size.width * 0.3f, size.height / 2f), Offset(size.width * 0.62f, size.height - 2f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}

/** 胶囊标签（原型 `.dtag`）：[tone] 三档对应 good / warn / active。 */
enum class TagTone { GOOD, WARN, ACTIVE }

@Composable
fun Pill(text: String, tone: TagTone, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val (bg, fg) = when (tone) {
        TagTone.GOOD -> palette.soft to palette.success
        TagTone.WARN -> palette.warning.copy(alpha = 0.14f) to palette.warning
        TagTone.ACTIVE -> palette.accent.copy(alpha = 0.16f) to palette.accent
    }
    Text(
        text = text,
        style = HomeText.Caption,
        color = fg,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 4.dp)
    )
}
