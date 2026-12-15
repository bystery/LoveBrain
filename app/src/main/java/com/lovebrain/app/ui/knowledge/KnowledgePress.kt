package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 轻快缩放按压的唯一实现：按下缩至 [LoveBrainMotion.SCALE_PRESS]（0.96f）并弹簧回弹，不叠涟漪；
 * 方案 B 触觉收敛：默认 [haptic] 为 false，普通按钮/返回/列表点击仅做物理视觉按压不震动，
 * 仅关键状态切换按需显式开启或由业务回调触发离散触觉（threshold / confirm / success）。
 * 禁用态统一降到 [KnowledgeSpec.DISABLED_ALPHA]（0.45f）且不吃点击、不缩放、不震动。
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
    selected: Boolean? = null,
    contentDescription: String? = null,
    contentAlignment: Alignment = Alignment.Center,
    haptic: Boolean = false,
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val activePress = enabled && pressed
    val scale by animateFloatAsState(
        targetValue = if (activePress) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = if (activePress) LoveBrainMotion.snappySpring() else LoveBrainMotion.pressReleaseSpring(),
        label = "pressScale"
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else KnowledgeSpec.DISABLED_ALPHA
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = role,
                onClick = {
                    if (haptic) LoveBrainHaptics.threshold(view)
                    onClick()
                }
            )
            .semantics {
                if (contentDescription != null) this.contentDescription = contentDescription
                if (selected != null) this.selected = selected
            },
        contentAlignment = contentAlignment
    ) {
        content()
    }
}

/**
 * 方形图标钮（顶栏与抽屉关闭按钮共用）：无底色、无描边、无涟漪，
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
