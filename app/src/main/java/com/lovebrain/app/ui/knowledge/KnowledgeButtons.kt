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
 * 原型三种整宽按钮共用的壳（`.primary,.secondary,.danger`）：圆角 10、最小高 39、内边距 10×12。
 * 禁用态保留 `Disabled` 语义而非摘掉点击——语义测试靠它判断「保存钮是否可按」。
 */
@Composable
private fun SolidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    container: Color,
    content: Color,
    outline: Color
) {
    val shape = RoundedCornerShape(KnowledgeSpec.BUTTON_RADIUS)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 主按钮（原型 `.primary`）：实心强调色；禁用时是 `#d9c6d1` 档的淡紫灰底。 */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = LoveBrainTheme.colors
    SolidButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        container = if (enabled) palette.accent else KnowledgeSpec.buttonDisabled(palette),
        content = KnowledgeSpec.BUTTON_INK,
        outline = if (enabled) palette.accent else KnowledgeSpec.buttonDisabled(palette)
    )
}

/** 次按钮（原型 `.secondary`）：卡片底 + 细描边 + 墨色字。 */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = LoveBrainTheme.colors
    SolidButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        container = palette.card,
        content = palette.dark,
        outline = palette.line
    )
}

/** 危险动作按钮（原型 `.danger` / 确认框里的 destructive）：与首页 `DangerLink` 同用 [LoveBrainPalette.error]。 */
@Composable
fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = LoveBrainTheme.colors
    SolidButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        container = palette.error,
        content = Color.White,
        outline = palette.error
    )
}

/** 文字型危险动作（原型确认框的「放弃修改」等纯文字钮）：无底，仅 error 色文字。 */
@Composable
fun PlainDangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier.padding(horizontal = KnowledgeSpec.BUTTON_PADDING_H, vertical = KnowledgeSpec.BUTTON_PADDING_V)
    ) {
        Text(text = text, style = KnowledgeText.Button, color = LoveBrainTheme.colors.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
