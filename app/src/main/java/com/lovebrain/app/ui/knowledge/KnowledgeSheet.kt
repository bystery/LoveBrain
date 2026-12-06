package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
 * 面板高度是**上限**而不是定高（原型 `max-height:96%`）：内容少的抽屉（如人物管理）按内容收，
 * 不在底部空出一大片。上限同时扣掉状态栏安全区，面板顶边不会顶进状态栏 / 挖孔区。
 * 底部导航栏不再额外让位：抽屉画在壳层 `Scaffold` 的内容区里，那块区域已经避开了底栏；
 * 输入法则由 [imePadding] 避让。
 *
 * @param onDismiss 点遮罩、按返回键、点关闭钮的统一出口；调用方自行决定是直接关还是走脏检查。
 * @param footer 固定在底部的动作区，不随正文滚动。
 * @param headBottom 标题行的下间距（原型 `.sheet-head{margin-bottom:12px}`；补充抽屉覆写为 7）。
 * @param footerTop 页脚的上间距（原型 `.sheet-footer{padding-top:12px}`；补充抽屉覆写为 10）。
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
    headBottom: Dp = KnowledgeSpec.SHEET_HEAD_BOTTOM,
    footerTop: Dp = KnowledgeSpec.FOOTER_TOP,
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
        BoxWithConstraints(modifier = Modifier.fillMaxSize().imePadding()) {
            val sheetMaxHeight = minOf(
                maxHeight * KnowledgeSpec.SHEET_MAX_FRACTION,
                (maxHeight - knowledgeTopInset()).coerceAtLeast(0.dp)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    // 原型 `.sheet{box-shadow:0 -9px 35px #30233322}`：抽屉向上投在遮罩上的柔和阴影
                    .shadow(KnowledgeSpec.SHEET_SHADOW_ELEVATION, shape, clip = false, ambientColor = KnowledgeSpec.SHEET_SHADOW, spotColor = KnowledgeSpec.SHEET_SHADOW)
                    .clip(shape)
                    .background(palette.paper)
                    // Why 吞掉落在抽屉自身的点击：不加这一层，点抽屉留白处会下传到遮罩触发关闭
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .testTag(tag)
                    .padding(top = KnowledgeSpec.SHEET_PADDING_TOP, start = KnowledgeSpec.SHEET_PADDING_H, end = KnowledgeSpec.SHEET_PADDING_H)
            ) {
                SheetHeader(title = title, subtitle = subtitle, closeLabel = closeLabel, onDismiss = onDismiss, headBottom = headBottom)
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
                        .padding(top = footerTop, bottom = KnowledgeSpec.SHEET_PADDING_BOTTOM)
                ) {
                    footer()
                }
            }
        }
    }
}

/** 握手条 + 标题行（原型 `.grip` / `.sheet-head`）：衬线大标题、可选副标、右侧关闭钮。 */
@Composable
private fun SheetHeader(title: String, subtitle: String?, closeLabel: String, onDismiss: () -> Unit, headBottom: Dp) {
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
                .padding(top = KnowledgeSpec.GRIP_BOTTOM, bottom = headBottom),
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
