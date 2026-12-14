package com.lovebrain.app.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.ThemeId

@Composable
internal fun AppShellTheme(theme: ThemeId, content: @Composable () -> Unit) {
    // 动画读数必须留在 LoveBrainTheme 的 content 之外：content lambda 会被主题提供者跳过，
    // 放在里面会让 animateColorAsState 与内层调色板订阅一起停更。
    val target = LoveBrainDesignTokens.palette(theme)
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
    LoveBrainTheme(theme) {
        // MaterialTheme 由 LoveBrainTheme 固定提供目标主题；动画只更新动态调色板，
        // 避免每帧更换 MaterialTheme.colorScheme 把整段 content 都拉去重组。
        CompositionLocalProvider(LocalLoveBrainPalette provides palette) {
            content()
        }
    }
}

@Composable
private fun animatedThemeColor(target: Color): Color {
    val color by animateColorAsState(target, tween(LoveBrainMotion.COMPONENT_MS), label = "theme color")
    return color
}
