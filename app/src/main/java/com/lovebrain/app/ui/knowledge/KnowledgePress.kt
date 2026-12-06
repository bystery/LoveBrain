package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens

/**
 * 原型 `ease-snappy` 按压的唯一实现：`scale(0.975)` 110ms，不叠涟漪；禁用时只摘掉点击与语义，不改外观——
 * 禁用长什么样（换底色、降透明度）由各调用方按原型自己声明，这里不替它们决定。
 *
 * 与首页 `PressScaleBox` 同形但独立成一份：跨任务包 import 会制造 home 与 knowledge 的横向耦合。
 * [contentDescription] 落在可点节点自身上，读屏与语义测试定位的都是这块可点区域。
 */
@Composable
fun PressScaleBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role? = null,
    contentDescription: String? = null,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable () -> Unit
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
            }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = role, onClick = onClick)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        contentAlignment = contentAlignment
    ) {
        content()
    }
}

/**
 * 方形图标钮（原型 `.topline .iconbtn` / `.header-actions .add` / `.sheet .x`）：无底色、无描边、无涟漪，
 * [label] 进 contentDescription 供读屏与语义测试定位。尺寸、图标大小与笔触全部由 [KnowledgeSpec] 给出。
 */
@Composable
fun IconButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    side: Dp = KnowledgeSpec.TOP_BAR_SIDE,
    iconSize: Dp = KnowledgeSpec.TOP_BAR_ICON,
    tint: Color = LoveBrainTheme.colors.accent
) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentDescription = label,
        modifier = modifier.size(side)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}
