package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing

/**
 * 原型 `ease-snappy` 按压的唯一实现：`scale(0.975)` 110ms，不叠涟漪；禁用时整体降透明且不吃点击。
 *
 * 与首页 `PressScaleBox` 同形但独立成一份：`ui/home` 不在任务 B 写域内，跨任务包 import 会制造
 * home 与 knowledge 的横向耦合，破坏写域隔离矩阵。
 */
@Composable
fun PressScaleBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role? = null,
    contentAlignment: Alignment = Alignment.Center,
    centerContent: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) MotionTokens.SCALE_PRESS else 1f,
        animationSpec = tween(MotionTokens.MOTION_PRESS_MS),
        label = "pressScale"
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = role, onClick = onClick),
        contentAlignment = contentAlignment
    ) {
        centerContent()
    }
}

/** 主按钮（原型 `.primary`）。 */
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
        Text(text, style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 次按钮（原型 `.secondary`）。 */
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
        Text(text, style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 危险动作按钮：红字，用于「放弃修改」「确认删除」。 */
@Composable
fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .heightIn(min = 34.dp)
            .padding(horizontal = Spacing.sm)
    ) {
        Text(text, style = KnowledgeText.Small.copy(fontWeight = FontWeight.Medium), color = LoveBrainTheme.colors.error)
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

/** 胶囊标签：[selected] 时用主题色描边强调，否则是柔和底色。 */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) palette.accent.copy(alpha = 0.16f) else palette.soft)
            .border(1.dp, if (selected) palette.accent else palette.line, RoundedCornerShape(20.dp))
            .padding(horizontal = Spacing.md, vertical = 6.dp)
    ) {
        Text(
            text,
            style = KnowledgeText.Small,
            color = if (selected) palette.accent else palette.textSecondary,
            maxLines = 1
        )
    }
}
