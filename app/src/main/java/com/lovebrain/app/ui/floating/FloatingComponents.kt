package com.lovebrain.app.ui.floating

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainCopyMark
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.loveBrainHover
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.model.ReplyFailureKind

internal data class PanelInputEvents(
    val request: (String) -> Unit,
    val focusChanged: (String, Boolean) -> Unit
)

/**
 * 面板全树统一透明度读数（0.10–1.0）：由 `FloatingPanel` 根部经 CompositionLocal 供下去，
 * 所有**大面积底**（按钮 / 输入框 / 卡片 / 提示条 / 渐隐带）都读这一颗，跟外框一起淡——
 * 杜绝「外框透到底、内部按钮还是 100% 实心块」的撕裂感。文字与图标不在其列：正文一律满不透明。
 * 默认 1f：没被 provider 包住时（如单测单独 mount 组件）按完全不透明画，观感不变。
 */
internal val LocalPanelSurfaceAlpha = compositionLocalOf { 1f }

/** 悬浮面板复制成功反馈回落时长（统一用于图标复制、分享条复制与回复卡选中态）。 */
internal const val PANEL_COPY_FEEDBACK_MS = 1_200L

/**
 * 悬浮窗统一按压缩放（Compose 1.6.8）：收拢顶栏、设置项、气泡等可点控件的按压缩放，
 * 严格走 [LoveBrainMotion.SCALE_PRESS] 与 [LoveBrainMotion.press]。
 */
@Composable
internal fun panelPressScale(
    interactionSource: MutableInteractionSource
): State<Float> {
    val pressed by interactionSource.collectIsPressedAsState()
    return panelPressScale(pressed)
}

@Composable
internal fun panelPressScale(pressed: Boolean): State<Float> =
    animateFloatAsState(
        targetValue = if (pressed) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed),
        label = "panelPressScale"
    )

/** 面板表面/卡片底色：透明底恒为 [Color.Transparent]（防 RGB=0 变黑），其余统一跟随 [surfaceAlpha]。 */
internal fun panelSurfaceColor(color: Color, surfaceAlpha: Float): Color =
    if (color == Color.Transparent) Color.Transparent
    else color.copy(alpha = color.alpha * surfaceAlpha.coerceIn(0f, 1f))

/** 面板描边/分割线：随 [surfaceAlpha] 同步淡出以维持低透明度下的统一观感与轮廓边界。 */
internal fun panelBorderColor(color: Color, surfaceAlpha: Float): Color =
    panelSurfaceColor(color, surfaceAlpha)

/**
 * 悬浮窗快速连点防抖门（纯逻辑）：
 * - 普通动作（生成 / 换一批 / 下一轮）：冷却窗口内只放行首次；
 * - 即时中断动作（停止生成）：始终立即放行并重置冷却窗口。
 */
internal class FloatingPanelDebouncer(
    private val cooldownMs: Long = ACTION_COOLDOWN_MS
) {
    private var lastActionAtMs: Long? = null

    fun tryAcquire(nowMs: Long, isImmediate: Boolean = false): Boolean {
        if (isImmediate) {
            lastActionAtMs = nowMs
            return true
        }
        val prev = lastActionAtMs
        if (prev != null && nowMs >= prev && nowMs - prev < cooldownMs) {
            return false
        }
        lastActionAtMs = nowMs
        return true
    }

    companion object {
        const val ACTION_COOLDOWN_MS = 320L
    }
}

internal enum class PanelErrorTone {
    CONFIG,
    NETWORK,
    RATE_LIMIT,
    CONTENT,
    GENERIC
}

internal data class PanelErrorPresentation(
    val title: String,
    val hint: String?,
    val tone: PanelErrorTone,
    val expandable: Boolean,
    /** 是否展示「去主应用检查配置」按钮；展示它时不再并排重试按钮。 */
    val offerProviderSettings: Boolean,
    /** 是否展示「重试」按钮（网络 / 超时类；限流只给等待引导，宿主没给出可用重试意图时仍不画）。 */
    val offerRetry: Boolean
)

/**
 * 把失败归入面板错误展示的色调档：配置类走警告色，其余走错误色。
 * 只在 [ReplyFailureKind] 上穷举，[PanelErrorTone] 是纯展示档位。
 */
internal fun panelErrorToneOf(kind: ReplyFailureKind): PanelErrorTone = when (kind) {
    ReplyFailureKind.ProviderMissing,
    ReplyFailureKind.InvalidAddress,
    ReplyFailureKind.Auth,
    ReplyFailureKind.InsufficientBalance,
    ReplyFailureKind.ParamUnsupported,
    ReplyFailureKind.VisionUnsupported -> PanelErrorTone.CONFIG
    ReplyFailureKind.RateLimited -> PanelErrorTone.RATE_LIMIT
    ReplyFailureKind.Network,
    ReplyFailureKind.Timeout -> PanelErrorTone.NETWORK
    ReplyFailureKind.ContentFiltered,
    ReplyFailureKind.ContextTooLong,
    ReplyFailureKind.Parse -> PanelErrorTone.CONTENT
    ReplyFailureKind.ServerBusy,
    ReplyFailureKind.PromptRead,
    ReplyFailureKind.Storage,
    ReplyFailureKind.ProviderChanged,
    is ReplyFailureKind.Unknown -> PanelErrorTone.GENERIC
}

/**
 * 悬浮窗错误展示规格（仅用于 UI 引导与样式，不改业务 / VM 逻辑）。
 *
 * [kind] 非 null 时它是唯一依据：供应商边界已经分好类，这里只按 [ReplyFailureKind] 穷举映射
 * 标题、副标题与 CTA，不做文本匹配——否则 `VisionUnsupported` 会被「模型不支持」吞成普通配置错、
 * `InvalidAddress` / `ParamUnsupported` 的配置跳转按钮会被漏掉、「检查 Key 或地址」会误导余额不足的用户。
 *
 * [kind] 为 null 是 VM 本地校验提示（未附带类型，如「请先添加对话消息」）：走精简文本兜底，
 * 只认各档独有词，不用「解析」这类宽词。
 */
internal fun resolvePanelErrorPresentation(
    rawMessage: String,
    providerReady: Boolean,
    kind: ReplyFailureKind? = null
): PanelErrorPresentation {
    val msg = rawMessage.trim()
    val expandable = msg.length > 36 || msg.contains('\n')
    if (kind != null) {
        val (title, hint, offerSettings) = when (kind) {
            ReplyFailureKind.ProviderMissing -> Triple("供应商尚未配置", "去主应用配置并启用后即可生成", true)
            ReplyFailureKind.InvalidAddress -> Triple("接口地址不可用", "去主应用检查供应商的接口地址", true)
            ReplyFailureKind.Auth -> Triple("API Key 无效", "去主应用检查 API Key 后重试", true)
            ReplyFailureKind.InsufficientBalance -> Triple("账户余额不足", "去供应商官网充值后即可继续", false)
            ReplyFailureKind.ParamUnsupported -> Triple("模型不支持当前参数", "去主应用更换模型或检查参数模式", true)
            ReplyFailureKind.VisionUnsupported -> Triple("当前模型不支持看图", "去主应用切换支持视觉的模型后再试", true)
            ReplyFailureKind.RateLimited -> Triple("请求有点频繁", "稍等几秒后再试", false)
            ReplyFailureKind.Network -> Triple("网络不太顺畅", "检查网络后可点击重试", false)
            ReplyFailureKind.Timeout -> Triple("请求超时", "检查网络后可点击重试", false)
            ReplyFailureKind.ContentFiltered -> Triple("内容未能完整生成", "换个说法再试", false)
            ReplyFailureKind.ContextTooLong -> Triple("内容未能完整生成", "删减几条对话后再试", false)
            ReplyFailureKind.Parse -> Triple("回复未能完整生成", "可点击重试", false)
            ReplyFailureKind.ServerBusy -> Triple("服务有点繁忙", "稍等片刻再试", false)
            ReplyFailureKind.PromptRead -> Triple("读取配置时出错", "可点击重试", false)
            ReplyFailureKind.Storage -> Triple("保存数据时出错", "可点击重试", false)
            ReplyFailureKind.ProviderChanged -> Triple("模型供应商已切换", "重新生成即可", false)
            is ReplyFailureKind.Unknown -> Triple("本次操作未完成", null, false)
        }
        val tone = panelErrorToneOf(kind)
        // 「重试」只给等一等 / 查网络就能过的档：限流要等冷却，余额不足在充值前重试必然再失败，
        // 这两档 [ReplyFailureKind.retryable] 虽为 true（那是给降级链的语义），但都不该摆重试按钮。
        val waitsInsteadOfRetry = tone == PanelErrorTone.RATE_LIMIT || kind == ReplyFailureKind.InsufficientBalance
        return PanelErrorPresentation(
            title = title,
            hint = hint,
            tone = tone,
            expandable = expandable,
            offerProviderSettings = offerSettings,
            offerRetry = kind.retryable && !offerSettings && !waitsInsteadOfRetry
        )
    }
    val lower = msg.lowercase()
    val likelyProviderConfig =
        msg.contains("模型供应商") || msg.contains("API Key") || msg.contains("接口地址") ||
            msg.contains("模型不支持") || lower.contains("invalid_api_key") || lower.contains("unauthorized")
    val likelyNetwork = msg.contains("网络") || msg.contains("超时") || msg.contains("连接失败") ||
        lower.contains("timeout") || lower.contains("failed to connect")
    val likelyRateLimit = msg.contains("频繁") || msg.contains("限流") || lower.contains("429")
    val likelyContent = msg.contains("安全过滤") || msg.contains("超过模型上限") || msg.contains("内容太长")
    return when {
        likelyProviderConfig -> PanelErrorPresentation(
            title = "供应商或配置异常",
            hint = "检查 Key、地址或模型设置后重试",
            tone = PanelErrorTone.CONFIG,
            expandable = expandable,
            offerProviderSettings = true,
            offerRetry = false
        )
        likelyNetwork -> PanelErrorPresentation(
            title = "网络不太顺畅",
            hint = "检查网络后可点击重试",
            tone = PanelErrorTone.NETWORK,
            expandable = expandable,
            offerProviderSettings = false,
            offerRetry = true
        )
        likelyRateLimit -> PanelErrorPresentation(
            title = "请求有点频繁",
            hint = "稍等几秒后再试",
            tone = PanelErrorTone.RATE_LIMIT,
            expandable = expandable,
            offerProviderSettings = false,
            offerRetry = false
        )
        likelyContent -> PanelErrorPresentation(
            title = "内容未能完整生成",
            hint = "可删减对话或换个说法再试",
            tone = PanelErrorTone.CONTENT,
            expandable = expandable,
            offerProviderSettings = false,
            offerRetry = false
        )
        else -> PanelErrorPresentation(
            title = "本次操作未完成",
            hint = null,
            tone = PanelErrorTone.GENERIC,
            expandable = expandable,
            offerProviderSettings = !providerReady,
            offerRetry = providerReady
        )
    }
}

/** 按钮表面底色（纯函数，供单测核验禁用态不叠加双重 soft alpha）。 */
internal fun panelActionFillColor(
    palette: LoveBrainPalette,
    filled: Boolean,
    outlined: Boolean,
    enabled: Boolean,
    surfaceAlpha: Float
): Color {
    val base = when {
        !enabled -> palette.disabledBg
        filled -> palette.action
        outlined -> palette.card
        else -> palette.soft
    }
    return panelSurfaceColor(base, surfaceAlpha)
}

/** 按钮文字/图标色（纯函数：正文与核心图标永远满不透明，禁用态仅适度降对比而不随透明度变淡）。 */
internal fun panelActionInkColor(
    palette: LoveBrainPalette,
    filled: Boolean,
    outlined: Boolean,
    enabled: Boolean,
    tint: Color? = null
): Color = when {
    !enabled -> palette.textSecondary.copy(alpha = 0.68f)
    filled -> Color.White
    outlined -> palette.accentDeep
    else -> tint ?: palette.textPrimary
}

internal object FloatingTags {
    const val PANEL_ROOT = "floating_panel_root"
    const val BADGE = "floating_badge"
    const val GRAB = "floating_grab"
    const val RESIZE = "floating_resize"
    const val MESSAGE = "floating_message_"
    const val MESSAGE_LIST = "floating_message_list"
    const val NOTICE = "floating_notice"
    const val NOTICE_ERROR = "floating_notice_error"
    const val NOTICE_ERROR_DISMISS = "floating_notice_error_dismiss"
    const val NOTICE_RETRY = "floating_notice_retry"
    const val PROVIDERS = "floating_providers"
    const val TONE = "floating_tone_"
    const val OPACITY = "floating_opacity"
    const val ADVICE = "floating_advice"
    const val UNDO_REMOVE = "floating_undo_remove_message"
}

internal val PanelLabel = LoveBrainType.Body13.copy(fontSize = 11.sp, lineHeight = 15.sp)
internal val PanelMicro = PanelLabel.copy(fontSize = 10.sp, lineHeight = 13.sp)
internal val PanelButton = LoveBrainType.Button.copy(fontWeight = FontWeight(650))

/**
 * 面板里的输入框底色：[LbFieldInput] 的五态底取自调色板的 `soft` / `card` / `disabledBg`，
 * 这里把 `soft` 与 `card` 统一乘上 [surfaceAlpha]（`disabledBg` 为 `soft.copy(alpha = 0.55f)` 派生色，随之等比变淡）——
 * 输入框的大面积底（含禁用态）跟外框一起淡，文字与焦点描边仍保持满不透明，主应用那边照旧完全不透明。
 */
internal fun panelFieldPalette(base: LoveBrainPalette, surfaceAlpha: Float): LoveBrainPalette =
    base.copy(
        soft = base.soft.copy(alpha = surfaceAlpha),
        card = base.card.copy(alpha = surfaceAlpha)
    )

@Composable
internal fun panelFieldPalette(base: LoveBrainPalette): LoveBrainPalette =
    panelFieldPalette(base, LocalPanelSurfaceAlpha.current)

@Composable
internal fun PanelField(
    inputId: String,
    value: String,
    placeholder: String,
    inputEvents: PanelInputEvents,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = 1,
    trailingAction: (@Composable () -> Unit)? = null,
    onImeDone: (() -> Unit)? = null
) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val surfaceAlpha = LocalPanelSurfaceAlpha.current
    val fieldPalette = remember(palette, surfaceAlpha) {
        panelFieldPalette(palette, surfaceAlpha)
    }
    CompositionLocalProvider(LocalLoveBrainPalette provides fieldPalette) {
        key(inputId) {
            LbFieldInput(
                value = value,
                onValueChange = onChange,
                placeholder = placeholder,
                modifier = modifier,
                enabled = enabled,
                maxLines = maxLines,
                textStyle = LoveBrainType.Body13,
                trailingAction = trailingAction,
                onInputIntent = {
                    LoveBrainHaptics.threshold(haptics)
                    inputEvents.request(inputId)
                },
                onFocusChange = { inputEvents.focusChanged(inputId, it) },
                // 与并排的 34dp 动作按钮同高（空框/单行内外同为 34，文字与光标垂直居中起步，
                // 多行超一行向下平滑撑高）；主应用的 48dp 触控下限不适用于这块紧凑悬浮面板
                minTouchHeight = PANEL_FIELD_HEIGHT,
                onImeDone = onImeDone,
                useCardSurface = true
            )
        }
    }
}

/** 面板输入框与并排实心按钮的统一可视高。 */
internal val PANEL_FIELD_HEIGHT = 34.dp

@Composable
internal fun PanelComposer(
    inputId: String,
    value: String,
    placeholder: String,
    inputEvents: PanelInputEvents,
    onChange: (String) -> Unit,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    actionEnabled: Boolean = enabled,
    actionIcon: ImageVector = LbIcons.FloatingPlus,
    actionPrimary: Boolean = true,
    actionEmphasized: Boolean = actionEnabled,
    onImeDone: (() -> Unit)? = null,
    maxLines: Int = 3
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Bottom) {
        PanelField(
            inputId, value, placeholder, inputEvents, onChange,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            maxLines = maxLines,
            onImeDone = onImeDone
        )
        PanelIconButton(
            actionIcon, actionLabel, onAction,
            size = PANEL_FIELD_HEIGHT, radius = 10.dp, glyph = 17.dp,
            filled = actionPrimary && actionEmphasized, enabled = actionEnabled,
            tint = if (actionPrimary) LoveBrainTheme.colors.accentDeep else null
        )
    }
}

private fun Modifier.panelClick(enabled: Boolean, selected: Boolean?, onClick: () -> Unit): Modifier =
    if (selected == null) clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    else selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick)

/**
 * 悬浮面板里可点目标的触控宽度下限；垂直冗余由各组件按实际可视高收紧，避免撑胖底栏。
 */
internal object PanelTouch {
    val MIN: Dp = 40.dp
}

/**
 * 触控区与可视区分离：`clickable` 必须挂在**外层**触控容器上；
 * `fillWidth = true` 时内外层同步撑满分配宽度，消除等宽底栏按钮缩团。
 */
@Composable
private fun TouchFloor(
    modifier: Modifier = Modifier,
    enabled: Boolean,
    selected: Boolean?,
    minHeight: Dp = PanelTouch.MIN,
    fillWidth: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = minHeight)
            .panelClick(enabled, selected) { if (enabled) onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
internal fun PanelAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean? = null,
    height: Dp = 36.dp,
    shape: Shape = RoundedCornerShape(11.dp),
    outlined: Boolean = false,
    horizontalPadding: Dp = 10.dp,
    fillWidth: Boolean = false,
    content: (@Composable (Color) -> Unit)? = null
) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val filled = primary || selected == true
    val fill = panelActionFillColor(palette, filled, outlined, enabled, alpha)
    val textColor = panelActionInkColor(palette, filled, outlined, enabled)
    val borderColor = when {
        filled && enabled -> palette.action
        outlined -> palette.ringTrack
        else -> palette.line
    }
    TouchFloor(
        modifier = modifier,
        enabled = enabled,
        selected = selected,
        minHeight = maxOf(height, 34.dp),
        fillWidth = fillWidth,
        onClick = { onClick() }
    ) {
        Box(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = height)
                .loveBrainPress(enabled)
                .clip(shape)
                .background(fill)
                .border(1.dp, panelBorderColor(borderColor, alpha), shape)
                .loveBrainHover(if (filled) Color.White else palette.accent, enabled)
                .padding(horizontal = horizontalPadding, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            if (content != null) {
                content(textColor)
            } else {
                Text(
                    label,
                    style = when {
                        height >= 36.dp -> PanelButton
                        outlined -> PanelLabel.copy(fontWeight = FontWeight(650))
                        else -> PanelLabel
                    },
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun PanelIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    radius: Dp = 9.dp,
    glyph: Dp = 17.dp,
    enabled: Boolean = true,
    selected: Boolean? = null,
    filled: Boolean = selected == true,
    background: Color? = null,
    tint: Color? = null,
    border: Color? = null,
    copyState: Boolean? = null
) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(radius)
    val targetFill = panelActionFillColor(
        palette = palette,
        filled = filled,
        outlined = background == palette.card,
        enabled = enabled,
        surfaceAlpha = alpha
    ).let { if (!filled && enabled && background != null) background.copy(alpha = alpha) else it }
    val ink = panelActionInkColor(
        palette = palette,
        filled = filled,
        outlined = false,
        enabled = enabled,
        tint = tint ?: palette.accentDeep
    )
    val animatedFill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "panelIconFill"
    )
    val animatedInk by animateColorAsState(
        targetValue = ink,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "panelIconInk"
    )
    Box(
        modifier.sizeIn(minWidth = PanelTouch.MIN, minHeight = maxOf(size, 34.dp))
            .then(if (copyState != null) Modifier.semantics { contentDescription = label } else Modifier)
            .panelClick(enabled, selected) {
                if (enabled) onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(size).loveBrainPress(enabled).clip(shape).background(animatedFill)
                .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
                .loveBrainHover(animatedInk, enabled),
            contentAlignment = Alignment.Center
        ) {
            if (copyState == null) Icon(icon, label, Modifier.size(glyph), tint = animatedInk)
            else LoveBrainCopyMark(copyState, animatedInk, Modifier.size(glyph))
        }
    }
}

@Composable
internal fun PanelCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    Column(
        modifier.clip(shape)
            .background(panelSurfaceColor(palette.card, alpha))
            .border(1.dp, panelBorderColor(palette.line, alpha), shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

@Composable
internal fun ProviderMissing(onOpenAppPage: () -> Unit) {
    val palette = LoveBrainTheme.colors
    PanelCard(Modifier.fillMaxWidth()) {
        Text(
            "尚未配置可用的模型供应商",
            style = PanelLabel.copy(fontWeight = FontWeight.SemiBold),
            color = palette.textPrimary
        )
        Text(
            "配置并启用后即可直接生成回复与开场白",
            style = PanelMicro,
            color = palette.textSecondary
        )
        PanelAction(
            "去主应用配置供应商", onClick = onOpenAppPage,
            modifier = Modifier.testTag(FloatingTags.PROVIDERS), primary = true, height = 28.dp
        )
    }
}

/** 三颗交错呼吸圆点（纯视觉等待指示，绝不伪造进度百分比）。 */
@Composable
internal fun PanelThinkingDots(
    color: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 5.dp,
    spacing: Dp = 4.dp
) {
    val transition = rememberInfiniteTransition(label = "panelThinkingDots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val dotAlpha by transition.animateFloat(
                initialValue = 0.30f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 420,
                        delayMillis = index * 130,
                        easing = LoveBrainMotion.StandardEasing
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "panelThinkingDot$index"
            )
            Box(
                Modifier
                    .size(dotSize)
                    .graphicsLayer { alpha = dotAlpha }
                    .background(color, CircleShape)
            )
        }
    }
}

