package com.lovebrain.app.ui.floating

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import kotlinx.coroutines.delay

/** 打字机自己的尺寸（只随这个组件走，不进公共令牌表） */
private object TypewriterDimens {
    const val CURSOR_START_PAD_DP = 1 // 光标与正文左间距
}

/**
 * 流式逐字显示组件：模仿打字机效果，逐字渐显。
 *
 * 变化理由只在于**逐字渲染的节奏**——追赶步长（长文本快进、短文本逐字）、帧间隔与光标呼吸节拍；
 * 与挂它的版面（悬浮窗结果屏的流式候选文本）长什么样无关。
 *
 * 主题化：光标颜色默认跟随当前主题 [LoveBrainTheme.colors.accent]，也可通过 [color] 显式指定正文与光标色。
 * 实现：用 LaunchedEffect 跟踪上一次显示长度，每次新文本到达时逐步增长显示字符数。
 */
@Composable
internal fun StreamingTypewriterText(
    text: String,
    color: Color = LoveBrainTheme.colors.accent,
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE
) {
    var displayedLength by remember { mutableStateOf(0) }

    // 当文本变长时，逐步追赶到最新长度
    LaunchedEffect(text) {
        if (text.length > displayedLength) {
            // 自适应步长：文本越长，每次追赶的字符越多，避免长文本打字太慢
            val remaining = text.length - displayedLength
            val step = when {
                remaining > 200 -> 8 // 长文本：快进
                remaining > 100 -> 5
                remaining > 50 -> 3
                else -> 2 // 短文本：逐字
            }
            val interval = if (remaining > 200) 8L else 16L // 长文本更快，其余 60fps
            while (displayedLength < text.length) {
                displayedLength += minOf(step, text.length - displayedLength)
                delay(interval)
            }
        } else if (text.length < displayedLength) {
            // 文本重置（新的一轮生成）
            displayedLength = 0
        }
    }

    val displayText = if (displayedLength <= text.length) text.take(displayedLength) else text

    // 带平滑呼吸光标的文本（仅在流式吐字期间显示，追赶完成后自然消失）
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = displayText,
            color = color,
            style = style,
            maxLines = maxLines
        )
        if (displayText.length < text.length) {
            val cursorTransition = rememberInfiniteTransition(label = "typewriterCursor")
            val cursorAlpha by cursorTransition.animateFloat(
                initialValue = 1f,
                targetValue = 0.2f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 480, easing = LoveBrainMotion.StandardEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "typewriterCursorAlpha"
            )
            Text(
                text = "▎",
                color = color,
                style = style,
                modifier = Modifier
                    .padding(start = TypewriterDimens.CURSOR_START_PAD_DP.dp)
                    .graphicsLayer { alpha = cursorAlpha }
            )
        }
    }
}
