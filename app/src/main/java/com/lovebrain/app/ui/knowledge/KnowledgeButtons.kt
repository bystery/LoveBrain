package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 三种整宽按钮共用的壳：圆角 10、最小高 48dp、内边距 10×12。
 * 禁用态保留 `Disabled` 语义而非摘掉点击——语义测试靠它判断「保存钮是否可按」，
 * 并由 [PressScaleBox] 统一施加降透明度、不可点与无震动反馈。
 */
@Composable
private fun SolidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    container: Color,
    content: Color,
    outline: Color,
    haptic: Boolean = false
) {
    val shape = RoundedCornerShape(KnowledgeSpec.BUTTON_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        haptic = haptic,
        modifier = modifier
            .heightIn(min = KnowledgeSpec.BUTTON_MIN_HEIGHT)
            .clip(shape)
            .background(container)
            .border(KnowledgeSpec.BUTTON_BORDER_WIDTH, outline, shape)
            .padding(horizontal = KnowledgeSpec.BUTTON_PADDING_H, vertical = KnowledgeSpec.BUTTON_PADDING_V),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = KnowledgeText.Button,
            color = content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 主按钮：实心强调色；禁用时切柔灰底与可读弱墨色，并统一施加禁用透明度。 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    haptic: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    SolidButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        haptic = haptic,
        container = if (enabled) palette.accent else KnowledgeSpec.buttonDisabled(palette),
        content = if (enabled) KnowledgeSpec.BUTTON_INK else KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
        outline = if (enabled) palette.accent else KnowledgeSpec.buttonDisabled(palette)
    )
}

/** 次按钮：卡片底 + 细描边 + 墨色字。 */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    haptic: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    SolidButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        haptic = haptic,
        container = palette.card,
        content = palette.dark,
        outline = palette.line
    )
}

/** 危险动作按钮：与首页 `DangerLink` 同用 [LoveBrainPalette.error]。 */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    haptic: Boolean = false
) {
    SolidButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        haptic = haptic,
        container = LoveBrainTheme.colors.error,
        content = Color.White,
        outline = LoveBrainTheme.colors.error
    )
}
