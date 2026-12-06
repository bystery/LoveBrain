package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing

/**
 * 知识库底部抽屉的唯一脚手架。
 *
 * 不借用 AppShell 的弹窗通道（AppShellScreen 在锁定清单内），也不用 AlertDialog——它需要 Activity token，
 * 且与设计系统不符。遮罩自己接住触摸：没有这一层，抽屉之外的区域在命中测试里是「透明」的，
 * 点上去会穿透到下层列表。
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
    val shape = RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp)

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(KnowledgeTags.SCRIM)
            .background(Color.Black.copy(alpha = 0.32f))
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
                .clip(shape)
                .background(palette.paper)
                .border(1.dp, palette.card, shape)
                // Why 吞掉落在抽屉自身的点击：不加这一层，点抽屉留白处会下传到遮罩触发关闭
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .testTag(tag)
                .navigationBarsPadding()
        ) {
            SheetHeader(title = title, subtitle = subtitle, closeLabel = closeLabel, onDismiss = onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            ) {
                content()
                Spacer(Modifier.height(Spacing.md))
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            ) {
                footer()
            }
        }
    }
}

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String?,
    closeLabel: String,
    onDismiss: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    Column {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 6.dp)
                .size(width = 34.dp, height = 3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.line)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Spacing.sm, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = KnowledgeText.PageTitle,
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(text = subtitle, style = KnowledgeText.Caption, color = palette.textSecondary)
                }
            }
            IconButton(label = closeLabel, onClick = onDismiss) { CloseGlyph() }
        }
    }
}
