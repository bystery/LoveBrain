package com.lovebrain.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainElevation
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
    val shape = RoundedCornerShape(18.dp)
    var entered by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        if (entered) 1f else 0f, tween(LoveBrainMotion.SELECTION_MS), label = "profile discard scrim"
    )
    LaunchedEffect(Unit) { entered = true }

    BoxWithConstraints(
        Modifier.fillMaxSize().testTag("profile_discard_confirm")
            .graphicsLayer { this.alpha = alpha }
            .background(palette.dusk.copy(alpha = 0.54f))
            // 遮罩吃掉点击但不做任何事：误触遮罩正是这一层要挡的事
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
        contentAlignment = Alignment.Center
    ) {
        Column(
            // 最小宽度不得超过可用宽度：分屏 / 折叠态下 maxWidth 可能比 240dp 还窄
            Modifier.widthIn(min = minOf(240.dp, maxWidth - 48.dp), max = minOf(maxWidth - 48.dp, 340.dp))
                .shadow(LoveBrainElevation.Modal, shape)
                .clip(shape).background(palette.paper)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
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
                ProfileSheetAction("放弃修改", true, Modifier.weight(1f).testTag("profile_discard_ok"), onClick = onDiscard)
            }
        }
    }
}
