package com.lovebrain.app.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.ui.home.HomeSpec as Spec

/**
 * 轻按微缩反馈：`scale(0.96)` 物理弹簧，不叠涟漪；禁用时整体降透明且不吃点击。
 * 方案 B 触觉策略：默认 `haptic = false`（普通按钮、入口卡、返回钮仅视觉按压），
 * 仅关键确认/切换/保存/同意动作显式传 `haptic = true` 触发确认档轻震。
 */
@Composable
private fun Modifier.pressScale(
    enabled: Boolean,
    role: Role?,
    haptic: Boolean,
    onClick: () -> Unit
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) LoveBrainMotion.SCALE_PRESS else 1f,
        // 按下无回弹弹簧、抬起微阻尼弹簧，与全局物理动效同一套手感
        animationSpec = LoveBrainMotion.press(pressed && enabled),
        label = "pressScale"
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else 0.45f
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = {
                if (haptic) LoveBrainHaptics.confirm(haptics)
                onClick()
            }
        )
}

@Composable
fun PressScaleBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role? = null,
    haptic: Boolean = false,
    centerContent: @Composable () -> Unit
) {
    Box(
        modifier = modifier.pressScale(enabled, role, haptic, onClick),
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
    haptic: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.pressScale(enabled, role, haptic, onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/** 主按钮：主题 accent 实底 + 暖白文字。 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    small: Boolean = false,
    haptic: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.BUTTON_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        haptic = haptic,
        modifier = modifier
            .heightIn(min = if (small) Spec.SMALL_BUTTON_MIN_HEIGHT else Spec.BUTTON_MIN_HEIGHT)
            .clip(shape)
            .background(if (enabled) palette.action else palette.disabledBg)
            .border(1.dp, if (enabled) palette.action else palette.disabledBg, shape)
            .padding(
                horizontal = if (small) Spec.SMALL_BUTTON_PADDING_H else Spec.BUTTON_PADDING_H,
                vertical = if (small) Spec.SMALL_BUTTON_PADDING_V else Spec.BUTTON_PADDING_V
            )
    ) {
        ActionLabel(text = text, icon = icon, color = if (enabled) Spec.ON_ACTION else palette.textHint, small = small)
    }
}

/** 次按钮：card 底 + line 边 + ink 文字。 */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    small: Boolean = false,
    haptic: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.BUTTON_RADIUS)
    val container = if (enabled) palette.card else palette.disabledBg
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        haptic = haptic,
        modifier = modifier
            .heightIn(min = if (small) Spec.SMALL_BUTTON_MIN_HEIGHT else Spec.BUTTON_MIN_HEIGHT)
            .clip(shape)
            .background(container)
            // 高光画在边框之内，只提亮上沿
            .drawBehind { drawLine(LoveBrainGlass.InnerHighlight.copy(alpha = 0.65f), Offset(Spec.BUTTON_RADIUS.toPx(), 1.dp.toPx()), Offset(size.width - Spec.BUTTON_RADIUS.toPx(), 1.dp.toPx()), strokeWidth = 1.dp.toPx()) }
            .border(1.dp, palette.line, shape)
            .padding(
                horizontal = if (small) Spec.SMALL_BUTTON_PADDING_H else Spec.BUTTON_PADDING_H,
                vertical = if (small) Spec.SMALL_BUTTON_PADDING_V else Spec.BUTTON_PADDING_V
            )
    ) {
        ActionLabel(text = text, icon = icon, color = if (enabled) palette.dark else palette.textHint, small = small)
    }
}

/** 按钮内容：可选线框图标 + 单行文字。 */
@Composable
private fun ActionLabel(text: String, icon: ImageVector?, color: Color, small: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        icon?.let { HomeIcon(it, tint = color, modifier = Modifier.size(Spec.SMALL_BUTTON_ICON)) }
        Text(
            text = text,
            style = LoveBrainType.Button.let { if (small) it.copy(fontSize = 10.sp) else it },
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 危险动作链接：error 色文字 + 底部细线。 */
@Composable
fun DangerLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .heightIn(min = Spec.BUTTON_MIN_HEIGHT)
            .drawBehind { drawLine(palette.error.copy(alpha = 0.62f), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx()) }
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            icon?.let { HomeIcon(it, tint = palette.error, modifier = Modifier.size(Spec.SMALL_BUTTON_ICON)) }
            Text(text, style = HomeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.error, maxLines = 1)
        }
    }
}

/**
 * 圆形/圆角线框图标钮：[label] 进 contentDescription，供读屏与语义测试定位。
 * 默认是二级页顶栏的浅底样式；封面主题钮这类压在深色图上的，由调用方传入暗底 / 白边 / 白图标。
 * 层次一律靠 1dp 描边，全仓已去硬件阴影（[elevation] 仅保留兼容旧调用的空参，不再画影）。
 */
@Composable
fun IconButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector,
    iconSize: Dp = 18.dp,
    shape: Shape = CircleShape,
    size: Dp = Spec.SUBPAGE_HEADER_BUTTON,
    containerColor: Color = LoveBrainTheme.colors.card.copy(alpha = 0.30f),
    borderColor: Color = LoveBrainGlass.BorderGlass.copy(alpha = 0.83f),
    iconTint: Color = LoveBrainTheme.colors.action,
    elevation: Dp = 0.dp,
    iconCrossedOut: Boolean = false
) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .size(maxOf(size, 48.dp))
            .semantics { contentDescription = label }
    ) {
        Box(
            Modifier.size(size)
                .clip(shape)
                .background(containerColor)
                .border(1.dp, borderColor, shape),
            contentAlignment = Alignment.Center
        ) {
            HomeIcon(
                icon,
                tint = iconTint,
                modifier = Modifier.size(iconSize).drawWithContent {
                    drawContent()
                    if (iconCrossedOut) {
                        drawLine(iconTint, Offset(0f, 0f), Offset(this.size.width, this.size.height), 1.5.dp.toPx())
                    }
                }
            )
        }
    }
}
