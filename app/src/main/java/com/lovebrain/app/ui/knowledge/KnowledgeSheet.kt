package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme

/**
 * 知识库底部抽屉的唯一脚手架（原型 `.scrim` + `.sheet`）。
 *
 * 不借用 AppShell 的弹窗通道，也不用 AlertDialog——它需要 Activity token，且与设计系统不符。
 * 遮罩自己接住触摸：没有这一层，抽屉之外的区域在命中测试里是「透明」的，点上去会穿透到下层列表。
 * 遮罩从状态栏一直铺到屏幕底——任务书要求的「暗遮罩通顶」就落在这一个 `fillMaxSize` 上。
 * 原型遮罩另带 2px 背景模糊（`backdrop-filter`）；Compose 没有等价的跨 API 低成本做法，落为纯色遮罩。
 *
 * @param onDismiss 点遮罩、按返回键、点关闭钮的统一出口；调用方自行决定是直接关还是走脏检查。
 * @param footer 固定在底部的动作区，不随正文滚动。
 */
@Composable
fun KnowledgeSheet(
    title: String,
    subtitle: String?,
    closeLabel: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = KnowledgeTags.SHEET,
    dismissEnabled: Boolean = true,
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    BackHandler(enabled = true, onBack = onDismiss)
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = KnowledgeSpec.SHEET_RADIUS, topEnd = KnowledgeSpec.SHEET_RADIUS)

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(KnowledgeTags.SCRIM)
            .background(KnowledgeSpec.SCRIM)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = dismissEnabled,
                onClick = onDismiss
            )
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(KnowledgeSpec.SHEET_MAX_FRACTION)
                .clip(shape)
                .background(palette.paper)
                // Why 吞掉落在抽屉自身的点击：不加这一层，点抽屉留白处会下传到遮罩触发关闭
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .testTag(tag)
                .padding(top = KnowledgeSpec.SHEET_PADDING_TOP, start = KnowledgeSpec.SHEET_PADDING_H, end = KnowledgeSpec.SHEET_PADDING_H)
                .navigationBarsPadding()
        ) {
            SheetHeader(title = title, subtitle = subtitle, closeLabel = closeLabel, onDismiss = onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                content()
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = KnowledgeSpec.FOOTER_TOP, bottom = KnowledgeSpec.SHEET_PADDING_BOTTOM)
            ) {
                footer()
            }
        }
    }
}

/** 握手条 + 标题行（原型 `.grip` / `.sheet-head`）：衬线大标题、可选副标、右侧关闭钮。 */
@Composable
private fun SheetHeader(title: String, subtitle: String?, closeLabel: String, onDismiss: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = KnowledgeSpec.GRIP_WIDTH, height = KnowledgeSpec.GRIP_HEIGHT)
                .clip(RoundedCornerShape(KnowledgeSpec.GRIP_RADIUS))
                .background(palette.line)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = KnowledgeSpec.GRIP_BOTTOM, bottom = KnowledgeSpec.SHEET_HEAD_BOTTOM),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = KnowledgeText.SheetTitle,
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = KnowledgeText.SheetNote,
                        color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                        modifier = Modifier.padding(top = KnowledgeSpec.SHEET_NOTE_TOP)
                    )
                }
            }
            PressScaleBox(
                onClick = onDismiss,
                role = Role.Button,
                contentDescription = closeLabel,
                modifier = Modifier.size(KnowledgeSpec.SHEET_CLOSE_SIZE)
            ) {
                KnowledgeIcon(
                    imageVector = LbIcons.Close,
                    tint = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                    modifier = Modifier.size(KnowledgeSpec.SHEET_CLOSE_ICON)
                )
            }
        }
    }
}
