package com.lovebrain.app.ui.knowledge

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme

internal data class KnowledgeDrawerMotion(
    val scope: AnimatedVisibilityScope,
    val active: Boolean,
    val enabled: Boolean
)

internal val LocalKnowledgeDrawerMotion = staticCompositionLocalOf<KnowledgeDrawerMotion?> { null }

@Composable
internal fun <T : Any> KnowledgeDrawerLayer(
    transition: Transition<T?>,
    contentKey: (T) -> Any,
    content: @Composable (T, Boolean) -> Unit
) {
    val animationsEnabled = LoveBrainMotion.durationScale(LocalContext.current) > 0f
    if (!animationsEnabled) {
        val drawer = transition.targetState
        if (drawer != null) content(drawer, true)
        return
    }
    transition.AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        contentKey = { it?.let(contentKey) },
        transitionSpec = { (EnterTransition.None togetherWith ExitTransition.None).using(null) }
    ) { drawer ->
        if (drawer != null) {
            val active = contentKey(drawer) == transition.targetState?.let(contentKey)
            val input = if (active) Modifier else Modifier
                .clearAndSetSemantics { }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            CompositionLocalProvider(LocalKnowledgeDrawerMotion provides KnowledgeDrawerMotion(this, active, animationsEnabled)) {
                Box(Modifier.fillMaxSize().then(input)) { content(drawer, active) }
            }
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun Modifier.knowledgeScrimMotion(): Modifier {
    val motion = LocalKnowledgeDrawerMotion.current ?: return this
    if (!motion.enabled) return this
    return with(motion.scope) {
        animateEnterExit(
            enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS)),
            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS))
        )
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun Modifier.knowledgePanelMotion(): Modifier {
    val motion = LocalKnowledgeDrawerMotion.current ?: return this
    if (!motion.enabled) return this
    val offset = with(LocalDensity.current) { 24.dp.roundToPx() }
    return with(motion.scope) {
        animateEnterExit(
            enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS)) +
                slideInVertically(tween(LoveBrainMotion.COMPONENT_MS)) { offset },
            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS)) +
                slideOutVertically(tween(LoveBrainMotion.EXIT_MS)) { offset }
        )
    }
}

/**
 * 知识库底部抽屉的唯一脚手架（遮罩 + 面板）。
 * 支持大屏宽度约束、48dp 关闭触控热区和双向过渡。
 *
 * [error] 是表单级的校验错误：画在**页脚**（保存钮正上方）而不是正文末尾——正文会滚动，
 * 长表单把错误排在最后一项时用户按了保存却看不到任何反馈。
 *
 * [contentLocked] 为真时正文不可点、不可滚、对读屏隐藏，但**保持组合**：保存期间表单原样留在原地。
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
    error: String? = null,
    errorTag: String? = null,
    contentLocked: Boolean = false,
    footer: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val drawerActive = LocalKnowledgeDrawerMotion.current?.active != false
    val canDismiss = drawerActive && dismissEnabled
    BackHandler(enabled = drawerActive) { if (canDismiss) onDismiss() }
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(topStart = KnowledgeSpec.SHEET_RADIUS, topEnd = KnowledgeSpec.SHEET_RADIUS)

    Box(
        modifier.fillMaxSize()
            .testTag(KnowledgeTags.SCRIM)
            .then(if (drawerActive) Modifier else Modifier.clearAndSetSemantics { })
    ) {
        Box(
            Modifier.matchParentSize().knowledgeScrimMotion().background(KnowledgeSpec.SCRIM)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (canDismiss) onDismiss() }
                )
        )
        BoxWithConstraints(modifier = Modifier.fillMaxSize().imePadding()) {
            val sheetMaxHeight = minOf(
                maxHeight * KnowledgeSpec.SHEET_MAX_FRACTION,
                (maxHeight - knowledgeTopInset()).coerceAtLeast(0.dp)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = KnowledgeSpec.SHEET_MAX_WIDTH)
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .knowledgePanelMotion()
                    .shadow(KnowledgeSpec.SHEET_SHADOW_ELEVATION, shape, clip = false, ambientColor = KnowledgeSpec.SHEET_SHADOW, spotColor = KnowledgeSpec.SHEET_SHADOW)
                    .clip(shape)
                    .background(palette.paper)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .testTag(tag)
                    .padding(top = KnowledgeSpec.SHEET_PADDING_TOP, start = KnowledgeSpec.SHEET_PADDING_H, end = KnowledgeSpec.SHEET_PADDING_H)
            ) {
                SheetHeader(
                    title = title,
                    subtitle = subtitle,
                    closeLabel = closeLabel,
                    dismissEnabled = canDismiss,
                    onDismiss = onDismiss,
                    headBottom = headBottom
                )
                // 正文是「滚动列 + 可选的锁定层」叠放：锁定时表单保持组合，只是摸不到——
                // 把它从组合里拿走来禁用会让滚动区塌成 0 高，抽屉在保存的一瞬间缩一下
                Box(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        content()
                    }
                    if (contentLocked) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clearAndSetSemantics { }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                    }
                                }
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = footerTop, bottom = KnowledgeSpec.SHEET_PADDING_BOTTOM)
                ) {
                    // 错误在保存钮之上：先看到「为什么没保存成」，再看到保存钮
                    if (error != null) SheetError(error, errorTag)
                    footer()
                }
            }
        }
    }
}

/** 表单级错误行：页脚里的单行起、可换行的红字；空错误不占位（由调用方传 null）。 */
@Composable
private fun SheetError(message: String, tag: String?) {
    Text(
        text = message,
        style = KnowledgeText.Error,
        color = LoveBrainTheme.colors.error,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = KnowledgeSpec.FOOTER_NOTE_TOP)
            .then(if (tag == null) Modifier else Modifier.testTag(tag))
    )
}

/** 握手条 + 标题行：大标题、可选副标、右侧 48dp 触控热区关闭钮。 */
@Composable
private fun SheetHeader(
    title: String,
    subtitle: String?,
    closeLabel: String,
    dismissEnabled: Boolean,
    onDismiss: () -> Unit,
    headBottom: Dp
) {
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
                enabled = dismissEnabled,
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
