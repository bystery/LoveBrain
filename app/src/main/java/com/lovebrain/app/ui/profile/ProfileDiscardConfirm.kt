package com.lovebrain.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType

/**
 * 「放弃未保存的修改？」确认层：抽屉里有改动却要关时叠在最上面（自绘，不借 AlertDialog）。
 * 返回键 = 留下继续编辑；只有明确的「放弃修改」才真的丢。
 */
@Composable
internal fun ProfileDiscardConfirm(
    title: String,
    body: String,
    onKeepEditing: () -> Unit,
    onDiscard: () -> Unit
) {
    BackHandler(onBack = onKeepEditing)
    val palette = LoveBrainTheme.colors
    val haptics = rememberProfileHaptics()
    val shape = RoundedCornerShape(18.dp)
    var entered by remember { mutableStateOf(false) }
    val scrimAlpha by animateFloatAsState(
        if (entered) 1f else 0f,
        tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "profile discard scrim"
    )
    val cardAlpha by animateFloatAsState(
        if (entered) 1f else 0f,
        tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "profile discard alpha"
    )
    val cardScale by animateFloatAsState(
        if (entered) 1f else 0.94f,
        tween(LoveBrainMotion.COMPONENT_MS, easing = LoveBrainMotion.StandardEasing),
        label = "profile discard scale"
    )
    LaunchedEffect(Unit) { entered = true }

    BoxWithConstraints(
        Modifier.fillMaxSize().testTag("profile_discard_confirm")
            .background(palette.dusk.copy(alpha = 0.54f))
            .graphicsLayer { alpha = scrimAlpha }
            // 遮罩吃掉点击但不做任何事：误触遮罩正是这一层要挡的事（不挂 clickable 避免读屏聚焦到空遮罩）
            .pointerInput(Unit) { detectTapGestures(onTap = {}) },
        contentAlignment = Alignment.Center
    ) {
        Column(
            // 最小宽度不得超过可用宽度：分屏 / 折叠态下 maxWidth 可能比 240dp 还窄
            Modifier.widthIn(min = minOf(240.dp, (maxWidth - 48.dp).coerceAtLeast(0.dp)), max = minOf((maxWidth - 48.dp).coerceAtLeast(0.dp), 340.dp))
                .graphicsLayer {
                    alpha = cardAlpha
                    scaleX = cardScale
                    scaleY = cardScale
                }
                .clip(shape).background(palette.paper).border(1.dp, palette.line.copy(alpha = 0.7f), shape)
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                title,
                style = LoveBrainType.Button.copy(fontSize = 17.sp, lineHeight = 22.sp),
                color = palette.dark,
                textAlign = TextAlign.Center
            )
            Text(
                body,
                Modifier.padding(top = 8.dp, bottom = 16.dp),
                style = LoveBrainType.Body13,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileSheetAction("继续编辑", true, Modifier.weight(1f).testTag("profile_discard_keep"), onClick = onKeepEditing)
                ProfileSheetAction(
                    "放弃修改",
                    true,
                    Modifier.weight(1f).testTag("profile_discard_ok"),
                    onClick = {
                        profileConfirmHaptic(haptics)
                        onDiscard()
                    }
                )
            }
        }
    }
}
