package com.lovebrain.app.ui.floating

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainCopyMark
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.loveBrainHover
import com.lovebrain.app.core.designsystem.loveBrainPress
import kotlinx.coroutines.delay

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

internal object FloatingTags {
    const val PANEL_ROOT = "floating_panel_root"
    const val BADGE = "floating_badge"
    const val GRAB = "floating_grab"
    const val RESIZE = "floating_resize"
    const val MESSAGE = "floating_message_"
    const val MESSAGE_LIST = "floating_message_list"
    const val NOTICE = "floating_notice"
    const val NOTICE_ERROR = "floating_notice_error"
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
 * 面板里的输入框底色：[LbFieldInput] 的五态底全取自调色板的 `soft` / `card` / `disabledBg`，
 * 这里把这三格预乘上[LocalPanelSurfaceAlpha]再 provide 给它——输入框的大面积底就跟外框一起淡，
 * 主应用那边（不包在这一层里）照旧完全不透明。
 */
@Composable
internal fun panelFieldPalette(base: LoveBrainPalette): LoveBrainPalette {
    val alpha = LocalPanelSurfaceAlpha.current
    return base.copy(soft = base.soft.copy(alpha = alpha), card = base.card.copy(alpha = alpha))
}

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
    @Suppress("UNUSED_PARAMETER") supplement: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null,
    onImeDone: (() -> Unit)? = null
) {
    val palette = LoveBrainTheme.colors
    CompositionLocalProvider(LocalLoveBrainPalette provides panelFieldPalette(palette)) {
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
                onInputIntent = { inputEvents.request(inputId) },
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
    enabled: Boolean = true,
    actionEnabled: Boolean = enabled,
    supplement: Boolean = false,
    actionIcon: ImageVector = LbIcons.FloatingPlus,
    actionPrimary: Boolean = true,
    onImeDone: (() -> Unit)? = null,
    maxLines: Int = 3
) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Bottom) {
        PanelField(
            inputId, value, placeholder, inputEvents, onChange,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            maxLines = maxLines,
            supplement = supplement,
            onImeDone = onImeDone
        )
        PanelIconButton(
            actionIcon, actionLabel, onAction,
            size = PANEL_FIELD_HEIGHT, radius = 10.dp, glyph = 17.dp,
            filled = actionPrimary, enabled = actionEnabled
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
    val view = LocalView.current
    val filled = primary || selected == true
    val fill = when {
        !enabled -> palette.disabledBg
        filled -> palette.action
        outlined -> palette.card
        else -> palette.soft
    }
    val textColor = when {
        !enabled -> palette.textHint
        filled -> Color.White
        outlined -> palette.accentDeep
        else -> palette.textPrimary
    }
    TouchFloor(
        modifier = modifier,
        enabled = enabled,
        selected = selected,
        minHeight = maxOf(height, 34.dp),
        fillWidth = fillWidth,
        onClick = {
            LoveBrainHaptics.threshold(view)
            onClick()
        }
    ) {
        Box(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = height)
                .loveBrainPress(enabled)
                .clip(shape)
                .background(fill.copy(alpha = alpha))
                .border(1.dp, if (filled && enabled) palette.action else if (outlined) palette.ringTrack else palette.line, shape)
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
    val view = LocalView.current
    val shape = RoundedCornerShape(radius)
    val fill = when {
        !enabled -> palette.disabledBg
        filled -> palette.action
        else -> background ?: palette.soft
    }
    val ink = when {
        !enabled -> palette.textHint
        filled -> Color.White
        else -> tint ?: palette.accentDeep
    }
    Box(
        modifier.sizeIn(minWidth = PanelTouch.MIN, minHeight = maxOf(size, 34.dp))
            .then(if (copyState != null) Modifier.semantics { contentDescription = label } else Modifier)
            .panelClick(enabled, selected) {
                if (enabled) {
                    LoveBrainHaptics.threshold(view)
                    onClick()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(size).loveBrainPress(enabled).clip(shape).background(fill.copy(alpha = alpha))
                .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
                .loveBrainHover(ink, enabled),
            contentAlignment = Alignment.Center
        ) {
            if (copyState == null) Icon(icon, label, Modifier.size(glyph), tint = ink)
            else LoveBrainCopyMark(copyState, ink, Modifier.size(glyph))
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
        modifier.clip(shape).background(palette.card.copy(alpha = alpha)).border(1.dp, palette.line, shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content
    )
}

@Composable
internal fun ProviderMissing(onOpenAppPage: () -> Unit) {
    PanelCard(Modifier.fillMaxWidth()) {
        Text("尚未配置可用的模型供应商", style = PanelLabel, color = LoveBrainTheme.colors.textPrimary)
        PanelAction(
            "去主应用配置供应商", onClick = onOpenAppPage,
            modifier = Modifier.testTag(FloatingTags.PROVIDERS), primary = true, height = 28.dp
        )
    }
}

@Composable
internal fun PanelCopy(text: String, onCopy: (String) -> Unit, label: String, size: Dp = 28.dp) {
    val view = LocalView.current
    var request by remember(text) { mutableIntStateOf(0) }
    val copied = request != 0
    LaunchedEffect(request) {
        if (copied) {
            delay(1_200)
            request = 0
        }
    }
    PanelIconButton(
        icon = LbIcons.Copy,
        label = if (copied) "已复制" else label,
        onClick = {
            onCopy(text)
            LoveBrainHaptics.confirm(view)
            request++
        },
        size = size, radius = 7.dp, glyph = 15.dp,
        background = if (copied) FloatingSemantics.SuccessBg else null,
        tint = if (copied) FloatingSemantics.SuccessInk else null,
        copyState = copied
    )
}
