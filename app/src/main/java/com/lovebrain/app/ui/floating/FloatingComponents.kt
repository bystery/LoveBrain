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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.MotionTokens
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
    const val ADVICE = "floating_advice"
}

internal val PanelLabel = LoveBrainType.Body13.copy(fontSize = 11.sp, lineHeight = 15.sp)
internal val PanelMicro = PanelLabel.copy(fontSize = 10.sp, lineHeight = 13.sp)
internal val PanelButton = LoveBrainType.Button.copy(fontWeight = FontWeight(650))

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
    supplement: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val fieldPalette = when {
        supplement -> palette.copy(card = palette.soft, line = palette.accent)
        maxLines == 1 -> palette.copy(soft = palette.card)
        else -> palette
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
                onInputIntent = { inputEvents.request(inputId) },
                onFocusChange = { inputEvents.focusChanged(inputId, it) }
            )
        }
    }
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
    actionEnabled: Boolean = enabled,
    supplement: Boolean = false
) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        PanelField(
            inputId, value, placeholder, inputEvents, onChange,
            modifier = Modifier.weight(1f).height(36.dp),
            enabled = enabled,
            supplement = supplement
        )
        PanelIconButton(
            LbIcons.FloatingPlus, actionLabel, onAction,
            size = 36.dp, radius = 11.dp, glyph = 19.dp, filled = true, enabled = actionEnabled
        )
    }
}

private fun Modifier.panelClick(enabled: Boolean, selected: Boolean?, onClick: () -> Unit): Modifier =
    if (selected == null) clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    else selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick)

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
    horizontalPadding: Dp = 10.dp
) {
    val palette = LoveBrainTheme.colors
    val filled = primary || selected == true
    val fill = when {
        !enabled -> palette.disabledBg
        filled -> palette.action
        outlined -> palette.card
        else -> palette.soft
    }
    Box(
        modifier.heightIn(min = height).clip(shape).background(fill)
            .border(1.dp, if (filled && enabled) palette.action else if (outlined) palette.ringTrack else palette.line, shape)
            .panelClick(enabled, selected, onClick)
            .padding(horizontal = horizontalPadding, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = when {
                height >= 36.dp -> PanelButton
                outlined -> PanelLabel.copy(fontWeight = FontWeight(650))
                else -> PanelLabel
            },
            color = when {
                !enabled -> palette.textHint
                filled -> Color.White
                else -> palette.accentDeep
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
    border: Color? = null
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(radius)
    val fill = when {
        !enabled -> palette.disabledBg
        filled -> palette.action
        else -> background ?: palette.soft
    }
    Box(
        modifier.size(size).clip(shape).background(fill)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .panelClick(enabled, selected, onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, label, Modifier.size(glyph),
            tint = when {
                !enabled -> palette.textHint
                filled -> Color.White
                else -> tint ?: palette.accentDeep
            }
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
    var request by remember(text) { mutableIntStateOf(0) }
    val copied = request != 0
    LaunchedEffect(request) {
        if (copied) {
            delay(1_200)
            request = 0
        }
    }
    PanelIconButton(
        icon = if (copied) LbIcons.FloatingCheck else LbIcons.Copy,
        label = if (copied) "已复制" else label,
        onClick = {
            onCopy(text)
            request++
        },
        size = size, radius = 7.dp, glyph = 15.dp,
        background = if (copied) FloatingSemantics.SuccessBg else null,
        tint = if (copied) FloatingSemantics.SuccessInk else null
    )
}
