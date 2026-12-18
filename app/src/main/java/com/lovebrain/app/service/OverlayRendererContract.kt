package com.lovebrain.app.service

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import com.lovebrain.app.model.BubbleUiState

/**
 * 悬浮窗面板向宿主窗口上报焦点、几何与平台动作的回调集合。
 */
data class OverlayPanelCallbacks(
    val onInputFocusChange: (inputId: String, focused: Boolean) -> Unit,
    val onInputIntent: (inputId: String) -> Unit,
    val onClearComposeFocus: (() -> Unit) -> Unit,
    val onResize: (newWpx: Int, newHpx: Int) -> Unit,
    val onResizeEnd: () -> Unit,
    val onMove: (dxPx: Float, dyPx: Float) -> Unit,
    /** 拖动条 / 缩放手柄的手势起止：宿主据此把该手势排除在「窗外点击」之外 */
    val onGeometryGestureStart: () -> Unit = {},
    val onGeometryGestureEnd: () -> Unit = {},
    val onCopy: (text: String) -> Unit,
    val onOpenAppPage: () -> Unit,
    val onCollapse: () -> Unit,
    val onReleaseInput: () -> Unit,
    val onTemporarilyHide: () -> Unit,
    val onCloseWindow: () -> Unit,
    /** 面板「截屏」键：宿主负责瞬隐→截屏→恢复→回传，面板自身不碰无障碍 */
    val onCaptureScreenshot: () -> Unit = {},
    /** 面板「上传图片」键：宿主负责瞬隐→透明跳板选图→私有落盘→恢复→回传 */
    val onUploadImage: () -> Unit = {},
    val maxHeightCapPx: () -> Int = { 0 },
    /** 悬浮窗内图片灯箱显隐回调：非空表示打开对应 mediaKey 预览，null 表示关闭 */
    val onPreviewMediaChange: ((String?) -> Unit)? = null
)

/**
 * 悬浮窗内容渲染与事件桥接契约（由 ui/di 装配层提供实现，避免 service 与 ui/viewmodel 循环依赖）。
 */
interface OverlayContentRenderer {
    @Composable
    fun BubbleContent(
        state: BubbleUiState,
        onBubbleClick: () -> Unit,
        onDragDelta: (dx: Float, dy: Float) -> Unit,
        onDragEnd: () -> Unit
    )

    @Composable
    fun PanelContent(callbacks: OverlayPanelCallbacks)

    fun onCapturedScreenshot(mediaKey: String): Boolean
    fun onScreenshotCaptureStateChanged(capturing: Boolean)
    fun onScreenshotCaptureFailed(message: String)
    fun onUploadedImage(mediaKey: String): Boolean = false
    fun onImagePickerStateChanged(picking: Boolean) = Unit
    fun onImagePickerFailed(message: String) = Unit
    fun onPanelOpened()
    fun onServiceDestroyed()
    fun mainActivityIntent(context: Context): Intent
    fun providerSettingsIntent(context: Context): Intent
}
