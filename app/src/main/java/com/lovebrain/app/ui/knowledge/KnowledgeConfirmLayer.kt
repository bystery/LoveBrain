package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 居中确认层（原型 `confirmUI` / `.confirmbox`）：280 宽的纸色小卡，标题 + 说明 + 两枚等宽按钮。
 *
 * 叠在当前抽屉**之上**而不是替换它——「继续编辑」只撤掉这一层，底下的编辑器与草稿原样还在。
 * 自绘而不用 AlertDialog：它需要 Activity token，且是工程明令禁止的内弹窗形态。
 *
 * @param confirmTag 落在卡片可点节点上，语义测试靠它判断这一层在不在。
 * @param danger 为真时确认钮用危险色（原型 `confirmUI(..., danger = true)`）。
 */
@Composable
internal fun ConfirmLayer(
    title: String,
    body: String,
    cancelText: String,
    confirmText: String,
    danger: Boolean,
    confirmTag: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    BackHandler(enabled = true, onBack = onCancel)
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(KnowledgeSpec.CONFIRM_RADIUS)
    // 遮罩通顶、接住触摸但不自动关闭：误触遮罩不该被当成「确认」或「取消」
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KnowledgeSpec.SCRIM)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(KnowledgeSpec.CONFIRM_WIDTH)
                .shadow(KnowledgeSpec.CONFIRM_ELEVATION, shape, clip = false, ambientColor = KnowledgeSpec.CONFIRM_SHADOW, spotColor = KnowledgeSpec.CONFIRM_SHADOW)
                .clip(shape)
                .background(palette.paper)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .testTag(confirmTag)
                .padding(horizontal = KnowledgeSpec.CONFIRM_PADDING_H, vertical = KnowledgeSpec.CONFIRM_PADDING_V),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = KnowledgeText.ConfirmTitle, color = palette.dark, textAlign = TextAlign.Center)
            Text(
                text = body,
                style = KnowledgeText.ConfirmBody,
                color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = KnowledgeSpec.CONFIRM_TITLE_BOTTOM, bottom = KnowledgeSpec.CONFIRM_BODY_BOTTOM)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.CONFIRM_ACTIONS_GAP)
            ) {
                SecondaryButton(text = cancelText, onClick = onCancel, modifier = Modifier.weight(1f))
                if (danger) {
                    DangerButton(text = confirmText, onClick = onConfirm, modifier = Modifier.weight(1f))
                } else {
                    PrimaryButton(text = confirmText, onClick = onConfirm, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
