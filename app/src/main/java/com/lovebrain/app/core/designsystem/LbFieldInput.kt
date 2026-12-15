package com.lovebrain.app.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 输入框五态：禁用 > 错误 > 聚焦 > 已填 > 静息 */
enum class LbFieldVisualState { Resting, Focused, Filled, Error, Disabled }

internal data class LbFieldVisual(
    val background: Color,
    val borderColor: Color?,
    val borderWidth: Dp,
    val textColor: Color,
    val haloAlpha: Float = 0f
)

internal fun lbFieldVisual(
    state: LbFieldVisualState,
    palette: LoveBrainPalette,
    restingSurface: Color = palette.soft
): LbFieldVisual = when (state) {
    LbFieldVisualState.Resting ->
        LbFieldVisual(restingSurface, palette.line, AppDimens.BORDER_WIDTH_DP.dp, palette.textPrimary)
    LbFieldVisualState.Focused ->
        LbFieldVisual(
            palette.card,
            palette.accent,
            AppDimens.INPUT_FOCUS_BORDER_WIDTH_DP.dp,
            palette.textPrimary,
            haloAlpha = 0.18f
        )
    LbFieldVisualState.Filled ->
        LbFieldVisual(restingSurface, palette.line, AppDimens.BORDER_WIDTH_DP.dp, palette.textPrimary)
    LbFieldVisualState.Error ->
        LbFieldVisual(
            palette.card,
            palette.error,
            AppDimens.BORDER_WIDTH_DP.dp,
            palette.textPrimary,
            haloAlpha = 0.18f
        )
    LbFieldVisualState.Disabled ->
        LbFieldVisual(palette.disabledBg, null, 0.dp, palette.textHint)
}

internal fun lbFieldVisualState(
    enabled: Boolean,
    hasError: Boolean,
    focused: Boolean,
    filled: Boolean
): LbFieldVisualState = when {
    !enabled -> LbFieldVisualState.Disabled
    hasError -> LbFieldVisualState.Error
    focused -> LbFieldVisualState.Focused
    filled -> LbFieldVisualState.Filled
    else -> LbFieldVisualState.Resting
}

/**
 * 通用表单与悬浮窗输入框。
 *
 * - `singleLine` 跟随 `maxLines == 1`：单行框走 Compose 单行分支，节点高恒等于段落高、无纵向滚动，
 *   文字与光标不再随「空 / 中文 / 英文」上下跳，IME 也不会被标成 MULTI_LINE；
 *   多行框保持 `singleLine = false`、`ImeAction.Default`（回车换行不拦截提交），IME 会话带 MULTI_LINE，
 *   粘贴换行不被拍平，且文字贴顶向下撑高至 `maxLines` 后内部滚动；
 * - 行盒走 Compose 默认 `Trim.Both`（与 142 同）：光标高恒等于行盒高、行盒不被撑到 lineHeight，不另加 `LineHeightStyle`；
 * - 编辑态（光标/选区/IME 组合）驻留内部 [TextFieldValue]，仅外部 String 真变化时同步，避免输入卡顿丢字；
 * - `maxLines == 1` 时拦截硬件回车，IME 动作键走 Done；
 * - [useCardSurface] 为 `true` 时静息态底色使用 `palette.card` 而非 `palette.soft`，描边保持 `palette.line`，
 *   聚焦态保持主题主色 `palette.accent` 描边与外发光 `halo`；默认 `false` 兼容主应用表单；
 * - [minTouchHeight] 是外层触控盒的最小高，默认 [AppDimens.TOUCH_TARGET_MIN_DP]（主应用 48dp）；
 *   悬浮面板压到 `34dp`（低于 [AppDimens.INPUT_ROW_HEIGHT_DP]）时，多行框同样以 `minTouchHeight` 为下限
 *   并配对称 `8.dp` 竖向内边距，使空框/单行总高与单行面板框完全一致、首行垂直居中起步，超一行向下平滑撑高；
 * - 悬浮窗在文本框实际获焦后接管输入。已获焦时可以轻点重试平台录入焦点。
 */
@Composable
fun LbFieldInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hasError: Boolean = false,
    maxLines: Int = 1,
    passwordVisible: Boolean = true,
    textStyle: TextStyle = LoveBrainText.Body,
    trailingAction: (@Composable () -> Unit)? = null,
    onInputIntent: (() -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    minTouchHeight: Dp = AppDimens.TOUCH_TARGET_MIN_DP.dp,
    onImeDone: (() -> Unit)? = null,
    useCardSurface: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val isRow = maxLines == 1
    val compactMultiline = !isRow && minTouchHeight < AppDimens.INPUT_ROW_HEIGHT_DP.dp
    val minBoxHeight = minOf(minTouchHeight, AppDimens.INPUT_ROW_HEIGHT_DP.dp)
    var focused by remember { mutableStateOf(false) }
    val editFocusRequester = focusRequester ?: remember { FocusRequester() }

    var fieldValue by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    var lastDelivered by remember { mutableStateOf(value) }
    if (value != lastDelivered) {
        lastDelivered = value
        if (fieldValue.text != value) {
            fieldValue = TextFieldValue(value, TextRange(value.length))
        }
    }

    val state = lbFieldVisualState(
        enabled = enabled,
        hasError = hasError,
        focused = focused,
        filled = value.isNotEmpty()
    )
    val visual = lbFieldVisual(
        state = state,
        palette = palette,
        restingSurface = if (useCardSurface) palette.card else palette.soft
    )
    // 行盒走 Compose 默认（LineHeightStyle.Default = Proportional + Trim.Both），与 142 一致：
    // 单行有字段落裁到字体原生行高，光标（≡ 行盒高，AndroidParagraph.getCursorRect）因此贴着数字。
    // 不许加 Trim.None——那会把行盒和光标撑到整条 lineHeight，比数字高出一截。
    val fieldTextStyle = textStyle
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    val background by animateColorAsState(
        targetValue = visual.background,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "field background"
    )
    val borderColor by animateColorAsState(
        targetValue = visual.borderColor ?: Color.Transparent,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "field border"
    )
    val borderWidth by animateDpAsState(
        targetValue = visual.borderWidth,
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "field stroke"
    )
    val haloColor = if (state == LbFieldVisualState.Error) palette.error else palette.accent
    val halo by animateColorAsState(
        targetValue = haloColor.copy(alpha = if (state == LbFieldVisualState.Disabled) 0f else visual.haloAlpha),
        animationSpec = tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing),
        label = "field halo"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minTouchHeight)
            .then(
                if (enabled) {
                    Modifier.pointerInput(editFocusRequester) {
                        detectTapGestures(onTap = { editFocusRequester.requestFocus() })
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.CenterStart,
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    // 单行框与紧凑面板多行框内框下限均跟随触控下限且不高于标准行高：
                    // 主应用默认 48 时取 40，悬浮面板压到 34 时内外同为 34——空框与单行文字居中起步；
                    // 超过一行时通过内框外层 animateContentSize 向下平滑撑高至 maxLines 后内部滚动。
                    if (isRow || compactMultiline) Modifier.heightIn(min = minBoxHeight)
                    else Modifier.heightIn(min = AppDimens.INPUT_ROW_HEIGHT_DP.dp)
                )
                .loveBrainPress(enabled)
                .drawWithContent {
                    if (halo.alpha > 0f) {
                        drawOutline(shape.createOutline(size, layoutDirection, this), halo, style = Stroke(6.dp.toPx()))
                    }
                    drawContent()
                }
                .clip(shape)
                .background(background)
                .then(if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, shape) else Modifier)
                .then(
                    if (isRow || compactMultiline) {
                        Modifier.animateContentSize(animationSpec = LoveBrainMotion.snappySpring())
                    } else {
                        Modifier
                    }
                )
                .padding(
                    start = Spacing.md,
                    end = if (compactMultiline) Spacing.sm else Spacing.md,
                    top = if (isRow) 0.dp else 8.dp,
                    bottom = if (isRow) 0.dp else 8.dp
                )
        ) {
            val trailingSlot = Modifier.padding(end = if (trailingAction != null) AppDimens.INPUT_TRAILING_SLOT_DP.dp else 0.dp)
            // 占位与可编辑节点叠放在同一个盒子里、共用同一行盒样式、由同一个父统一摆放：
            // 两者段落高一致时基线必然重合。不再各自 align(CenterStart)——那样两套独立居中，
            // 节点高度一变文字与光标就整体上下跳。
            // 单行框整行居中；多行框贴顶：多行框的高度随行数变，若仍垂直居中，首行会悬在
            // 被撑高的框中部，且每敲一个换行文字块就整体上移一次。
            val textAlignment = if (isRow) Alignment.CenterStart else Alignment.TopStart
            Box(
                modifier = Modifier.align(textAlignment).fillMaxWidth(),
                contentAlignment = textAlignment
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = palette.textHint,
                        style = fieldTextStyle,
                        maxLines = if (isRow) 1 else maxLines,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(trailingSlot)
                            // 占位只负责画：定位约定是 contentDescription 挂在可编辑节点上，不暴露第二个文本节点。
                            .clearAndSetSemantics { }
                    )
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { next ->
                        fieldValue = next
                        if (next.text != lastDelivered) {
                            lastDelivered = next.text
                            onValueChange(next.text)
                        }
                    },
                    // 单行框走 Compose 单行分支：节点高恒等于段落高、无纵向滚动，IME 不被标成 MULTI_LINE。
                    // 多行框保持 singleLine = false、ImeAction.Default，回车直接换行不拦截提交。
                    singleLine = isRow,
                    maxLines = maxLines,
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (isRow) ImeAction.Done else ImeAction.Default
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { onImeDone?.invoke() }
                    ),
                    enabled = enabled,
                    textStyle = fieldTextStyle.copy(color = visual.textColor),
                    cursorBrush = SolidColor(palette.accent),
                    visualTransformation = if (passwordVisible) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isRow) Modifier.onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown &&
                                    (e.key == Key.Enter || e.key == Key.NumPadEnter)
                                ) {
                                    onImeDone?.invoke()
                                    true
                                } else {
                                    false
                                }
                            } else Modifier
                        )
                        .onFocusEvent { event ->
                            val now = event.hasFocus
                            if (now != focused) {
                                focused = now
                                onFocusChange?.invoke(now)
                            }
                        }
                        .focusRequester(editFocusRequester)
                        .then(trailingSlot)
                        .overlayInputIntent(if (enabled) onInputIntent else null)
                        .semantics { contentDescription = placeholder }
                        .then(
                            if (enabled) Modifier
                            else Modifier.semantics { this[SemanticsProperties.Disabled] = Unit }
                        )
                )
            }
            trailingAction?.let {
                // matchParentSize 避免 trailingAction 反向撑胖空框或单行高度；多行时贴底对齐末行不压文字
                Box(
                    modifier = if (isRow) {
                        Modifier.align(Alignment.CenterEnd)
                    } else {
                        Modifier
                            .matchParentSize()
                            .align(Alignment.BottomEnd)
                    },
                    contentAlignment = if (isRow) Alignment.CenterEnd else Alignment.BottomEnd
                ) {
                    it()
                }
            }
        }
    }
}
