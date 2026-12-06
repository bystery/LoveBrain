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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing
import kotlinx.coroutines.delay

internal data class PanelInputEvents(
    val request: (String) -> Unit,
    val focusChanged: (String, Boolean) -> Unit
)

internal object FloatingTags {
    const val BADGE = "floating_badge"
    const val GRAB = "floating_grab"
    const val MESSAGE = "floating_message_"
    const val PROVIDERS = "floating_providers"
    const val FEEDBACK = "floating_feedback_"
    const val TONE = "floating_tone_"
    const val REPLY_PAGE = "floating_reply_page_"
    const val OPACITY = "floating_opacity"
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
    maxLines: Int = 1
) {
    LbFieldInput(
        value = value,
        onValueChange = onChange,
        placeholder = placeholder,
        modifier = modifier,
        enabled = enabled,
        maxLines = maxLines,
        onInputIntent = { inputEvents.request(inputId) },
        onFocusChange = { inputEvents.focusChanged(inputId, it) }
    )
}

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
    actionEnabled: Boolean = enabled
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        PanelField(inputId, value, placeholder, inputEvents, onChange, Modifier.weight(1f), enabled)
        PanelAction(
            "＋", onClick = onAction, primary = true, enabled = actionEnabled,
            accessibilityLabel = actionLabel
        )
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
    accessibilityLabel: String? = null
) {
    val palette = LoveBrainTheme.colors
    val filled = primary || selected == true
    val shape = RoundedCornerShape(MotionTokens.RadiusSm)
    val click = if (selected == null) {
        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(selected = selected, enabled = enabled, role = Role.Button, onClick = onClick)
    }
    val description = accessibilityLabel?.let { label ->
        Modifier.semantics { contentDescription = label }
    } ?: Modifier
    Box(
        modifier.clip(shape).then(click).then(description)
            .heightIn(min = 40.dp)
            .background(
                when {
                    !enabled -> palette.disabledBg
                    filled -> palette.accent
                    else -> palette.soft
                }
            )
            .padding(horizontal = Spacing.sm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = LoveBrainText.Caption,
            color = when {
                !enabled -> palette.textHint
                filled -> palette.card
                else -> palette.textPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun PanelCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    Column(
        modifier.clip(shape).background(palette.card).border(1.dp, palette.line, shape)
            .padding(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        content = content
    )
}

@Composable
internal fun ProviderMissing(onOpenAppPage: () -> Unit) {
    PanelCard(Modifier.fillMaxWidth()) {
        Text("尚未配置可用的模型供应商", style = LoveBrainText.Body, color = LoveBrainTheme.colors.textPrimary)
        PanelAction(
            "去主应用配置供应商",
            onClick = onOpenAppPage,
            modifier = Modifier.testTag(FloatingTags.PROVIDERS),
            primary = true
        )
    }
}

@Composable
internal fun PanelCopy(text: String, onCopy: (String) -> Unit, accessibilityLabel: String) {
    var request by remember(text) { mutableIntStateOf(0) }
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(request) {
        if (request > 0) {
            delay(1_200)
            copied = false
        }
    }
    PanelAction(
        if (copied) "✓" else "复制",
        onClick = {
            onCopy(text)
            copied = true
            request++
        },
        accessibilityLabel = if (copied) "已复制" else accessibilityLabel
    )
}
