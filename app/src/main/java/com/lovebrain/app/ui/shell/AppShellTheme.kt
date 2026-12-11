package com.lovebrain.app.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.ThemeId

@Composable
internal fun AppShellTheme(theme: ThemeId, content: @Composable () -> Unit) {
    LoveBrainTheme(theme) {
        val target = LoveBrainTheme.colors
        val palette = LoveBrainPalette(
            accent = animatedThemeColor(target.accent),
            dark = animatedThemeColor(target.dark),
            paper = animatedThemeColor(target.paper),
            soft = animatedThemeColor(target.soft),
            line = animatedThemeColor(target.line),
            wall = animatedThemeColor(target.wall),
            card = animatedThemeColor(target.card),
            bg = animatedThemeColor(target.bg)
        )
        CompositionLocalProvider(LocalLoveBrainPalette provides palette) {
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme.copy(
                    primary = palette.accent,
                    secondary = palette.dark,
                    background = palette.bg,
                    onBackground = palette.dark,
                    surface = palette.paper,
                    onSurface = palette.dark,
                    surfaceVariant = palette.soft,
                    onSurfaceVariant = palette.textSecondary,
                    outline = palette.line
                ),
                content = content
            )
        }
    }
}

@Composable
private fun animatedThemeColor(target: Color): Color {
    val color by animateColorAsState(target, tween(LoveBrainMotion.COMPONENT_MS), label = "theme color")
    return color
}
