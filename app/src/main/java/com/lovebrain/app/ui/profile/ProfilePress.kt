package com.lovebrain.app.ui.profile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationInstance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainMotion

/**
 * 个人资料页「方案 B」触觉策略：
 * - 仅在保存成功、放弃修改确认、切换选中项（MBTI / 星座 / 分类标签 / 简介预设 / 头像）等关键状态变更给 1 次离散触感；
 * - 普通点开编辑、关闭、取消、继续编辑、展开封面、打开自定义输入框均不震动。
 */
internal fun profileSelectionHaptic(haptics: HapticFeedback) {
    LoveBrainHaptics.threshold(haptics)
}

internal fun profileConfirmHaptic(haptics: HapticFeedback) {
    LoveBrainHaptics.confirm(haptics)
}

internal fun profileSuccessHaptic(haptics: HapticFeedback) {
    LoveBrainHaptics.success(haptics)
}

/**
 * 仅画内容、不画波纹的 indication：给 `selectable` 传入以共享 [MutableInteractionSource]，
 * 既遵守全局无波纹约束，又保证按压交互在所有可选项上稳定驱动 `0.96f` 弹簧微缩。
 */
@Immutable
private object ProfileNoRippleIndication : Indication {
    private object NoRippleInstance : IndicationInstance {
        override fun ContentDrawScope.drawIndication() {
            drawContent()
        }
    }

    @Composable
    override fun rememberUpdatedInstance(interactionSource: InteractionSource): IndicationInstance =
        NoRippleInstance
}

/**
 * 与 `Modifier.selectable` 配对的视觉按压反馈（仅 `0.96f` 弹簧缩放，不自带震动）。
 * 调用方将同一个 [interactionSource] 与 [ProfileNoRippleIndication] 传给 `selectable`。
 */
internal fun Modifier.profileSelectablePress(
    enabled: Boolean,
    interactionSource: MutableInteractionSource
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed && enabled),
        label = "profileSelectablePress"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .hoverable(interactionSource = interactionSource, enabled = enabled)
}

/** 无自带震动的 `clickable` 封装：0.96f 弹簧按压 + 无波纹，触感由关键事件调用点按方案 B 显式决定。 */
internal fun Modifier.profileClickable(
    enabled: Boolean,
    role: Role? = null,
    onClickLabel: String? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    this
        .profileSelectablePress(enabled = enabled, interactionSource = interaction)
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = onClick
        )
}

/** 无自带震动的 `selectable` 封装：视觉微缩 + 无波纹，触感由关键事件调用点按方案 B 显式决定。 */
internal fun Modifier.profileSelectable(
    selected: Boolean,
    enabled: Boolean,
    role: Role,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    this
        .profileSelectablePress(enabled = enabled, interactionSource = interaction)
        .selectable(
            selected = selected,
            interactionSource = interaction,
            indication = ProfileNoRippleIndication,
            enabled = enabled,
            role = role,
            onClick = onClick
        )
}

/** 无自带震动的点击按钮封装：0.96f 弹簧按压 + 无波纹，严格不绑定默认震动。 */
@Composable
internal fun ProfilePressButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role = Role.Button,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) LoveBrainMotion.SCALE_PRESS else 1f,
        animationSpec = LoveBrainMotion.press(pressed && enabled),
        label = "profileButtonPress"
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = role,
                onClick = onClick
            ),
        propagateMinConstraints = true
    ) {
        content()
    }
}

/** 供需要纯触觉句柄的调用点复用。 */
@Composable
internal fun rememberProfileHaptics(): HapticFeedback = LocalHapticFeedback.current
