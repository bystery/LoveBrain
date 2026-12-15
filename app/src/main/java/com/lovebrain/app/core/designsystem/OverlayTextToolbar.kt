package com.lovebrain.app.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/**
 * overlay 窗口专用 TextToolbar。
 *
 * 悬浮窗 `TYPE_APPLICATION_OVERLAY` 没有 Activity 窗口 token，系统 ActionMode 挂不上。
 * 这里自绘不抢焦点的 Popup，通过不可变快照与 showGeneration 避免闪跳、下标错位和焦点打架。
 */
class OverlayTextToolbar : TextToolbar {

    private class Menu(
        val rect: Rect,
        val labels: List<String>,
        val actions: List<() -> Unit>
    ) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Menu && rect == other.rect && labels == other.labels)

        override fun hashCode(): Int = 31 * rect.hashCode() + labels.hashCode()
    }

    private val menu = mutableStateOf<Menu?>(null, structuralEqualityPolicy())

    /** showMenu 调用计数（快照相等也递增）：宿主据此豁免手势期间框架重新 showMenu 的收起 */
    internal var showGeneration: Int = 0
        private set

    // 绕开读观察，防止 CoreTextField 重组作用域里读 status 后被 showMenu 打脏形成自激回路
    override val status: TextToolbarStatus
        get() = Snapshot.withoutReadObservation {
            if (menu.value != null) TextToolbarStatus.Shown else TextToolbarStatus.Hidden
        }

    /** 供窗口层在 ACTION_OUTSIDE 判定时读：菜单/手柄显示期间不得释放输入 */
    val isShowing: Boolean
        get() = status == TextToolbarStatus.Shown

    override fun showMenu(
        rect: Rect,
        onCopy: (() -> Unit)?,
        onPaste: (() -> Unit)?,
        onCut: (() -> Unit)?,
        onSelectAll: (() -> Unit)?
    ) {
        val labels = ArrayList<String>(4)
        val callbacks = ArrayList<() -> Unit>(4)
        onCopy?.let { labels.add("复制"); callbacks.add(it) }
        onCut?.let { labels.add("剪切"); callbacks.add(it) }
        onPaste?.let { labels.add("粘贴"); callbacks.add(it) }
        onSelectAll?.let { labels.add("全选"); callbacks.add(it) }
        showGeneration++
        menu.value = Menu(rect, labels, callbacks)
    }

    override fun hide() {
        menu.value = null
    }

    @Composable
    fun Content() {
        val snapshot = menu.value ?: return
        val palette = LoveBrainTheme.colors
        val liftPx = with(LocalDensity.current) { 44.dp.toPx().toInt() }
        Popup(
            alignment = Alignment.TopStart,
            offset = IntOffset(
                snapshot.rect.left.toInt(),
                (snapshot.rect.top - liftPx).toInt()
            ),
            onDismissRequest = { hide() },
            properties = PopupProperties(
                // 抢焦点会丢掉底下输入框选区，复制/剪切/粘贴回调会失去目标
                focusable = false,
                // dismissOnClickOutside 会在打开菜单的长按未结束时误判 OUTSIDE 闪退，收起改由 Host 清焦
                dismissOnClickOutside = false,
                dismissOnBackPress = true
            )
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(MotionTokens.RadiusSm))
                    .background(palette.card)
                    .border(1.dp, palette.line, RoundedCornerShape(MotionTokens.RadiusSm))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                snapshot.labels.forEachIndexed { index, label ->
                    // 将 padding 放在独立内层 Box 上、位于 clickable 之后，确保命中测试穿过 clickable 覆盖完整内边距
                    Box(
                        modifier = Modifier
                            .clickable {
                                snapshot.actions.getOrNull(index)?.invoke()
                                hide()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            color = palette.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun rememberOverlayTextToolbar(): OverlayTextToolbar = remember { OverlayTextToolbar() }

/**
 * 悬浮窗根组合注入工具栏并渲染菜单。
 * 被动观察面板内轻点，在手势期间未重新 showMenu 时松手 force clearFocus，由框架统一收起菜单。
 */
@Composable
fun OverlayTextToolbarHost(
    toolbar: OverlayTextToolbar,
    content: @Composable () -> Unit
) {
    val focusManager = LocalFocusManager.current
    CompositionLocalProvider(LocalTextToolbar provides toolbar) {
        Box(
            modifier = Modifier.pointerInput(toolbar, focusManager) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val showingAtDown = toolbar.isShowing
                    val generationAtDown = toolbar.showGeneration
                    var released = false
                    while (!released) {
                        released = awaitPointerEvent().changes.none { it.pressed }
                    }
                    if (showingAtDown && toolbar.isShowing &&
                        toolbar.showGeneration == generationAtDown
                    ) {
                        focusManager.clearFocus(force = true)
                    }
                }
            }
        ) {
            content()
            toolbar.Content()
        }
    }
}
