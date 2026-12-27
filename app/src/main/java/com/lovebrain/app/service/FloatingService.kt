package com.lovebrain.app.service

import android.app.Service
import android.content.ClipDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PersistableBundle
import android.provider.Settings
import android.view.Choreographer
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.lovebrain.app.AppConfig
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.OverlayTextToolbarHost
import com.lovebrain.app.core.designsystem.rememberOverlayTextToolbar
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ScreenshotCapturePort
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.koin.android.ext.android.inject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * 把一条助手回复写进剪贴板，并标成敏感内容（抑制系统自己的剪贴板预览提示）。
 *
 * 这里**不弹 Toast**：悬浮窗内的复制按钮会就地变成对勾，系统 Toast 出现在屏幕底部、
 * 离视线焦点很远，两者叠加是重复反馈。
 */
internal fun copyReplyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("助手回复", text)
    val extras = PersistableBundle()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
    } else {
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    clip.description.extras = extras
    cm.setPrimaryClip(clip)
}

/**
 * 判定当前点击「截屏」是否走无障碍快速截屏通道；否则走官方 `MediaProjection` 单次请示截屏通道。
 */
internal fun shouldUseAccessibilityFastScreenshot(
    captureEnabled: Boolean,
    captureConsentVersion: Int,
    supportsAccessibilityScreenshot: Boolean,
    accessibilityServiceRunning: Boolean
): Boolean =
    captureEnabled &&
        captureConsentVersion >= AppConfig.CAPTURE_DISCLOSURE_VERSION &&
        supportsAccessibilityScreenshot &&
        accessibilityServiceRunning

/**
 * 悬浮窗宿主服务。
 *
 * 通过端口与外围协作，避免与 ui/viewmodel/data 循环依赖：
 * - 偏好读写走 [SettingsStorePort]
 * - 无障碍快速截屏走 [ScreenshotCapturePort]（仅在开启无障碍且服务存活时使用）
 * - 未开启无障碍时走官方 `MediaProjection` 按需单次请示截屏（[ScreenCaptureConsentActivity] + [MediaProjectionCaptureService]）
 * - Compose 渲染与事件分发走 [OverlayContentRenderer]（由 DI 装配注入）
 */
class FloatingService : Service(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {

    enum class WindowState {
        STOPPED,
        VISIBLE_BUBBLE,
        VISIBLE_PANEL,
        TEMP_HIDDEN
    }

    companion object {
        const val ACTION_STOP = "com.lovebrain.app.action.STOP_FLOATING"
        const val ACTION_TEMP_HIDE = "com.lovebrain.app.action.TEMP_HIDE"
        const val ACTION_RESTORE = "com.lovebrain.app.action.RESTORE"

        /** 截屏前悬浮窗瞬隐并等待 Choreographer 提交 2 帧后，留给 SurfaceFlinger 合成落帧的缓冲时长 */
        private const val SCREENSHOT_HIDE_SETTLE_MS = 180L

        /** 官方 MediaProjection 弹窗授权后，等待系统授权框淡出与悬浮窗瞬隐完全落帧的缓冲时长 */
        private const val MEDIA_PROJECTION_DIALOG_SETTLE_MS = 280L

        /** 短生命周期 MediaProjection 前台服务回传结果的超时上限（ms） */
        private const val MEDIA_PROJECTION_RESULT_TIMEOUT_MS = 8_000L

        /** 系统授权弹窗总等待上限（ms）：严格小于 ScreenCaptureConsentRegistry.ENTRY_TTL_MS（10 分钟），防止过期后永锁 */
        private const val SCREEN_CONSENT_MAX_WAIT_MS = 5L * 60_000L

        /** 透明跳板拉起守护窗口（ms）：防止国产 ROM 静默丢弃 startActivity 导致永久挂死 */
        private const val IMAGE_PICKER_LAUNCH_GUARD_MS = 10_000L
        private const val SCREEN_CONSENT_LAUNCH_GUARD_MS = 10_000L

        @Volatile
        var instance: FloatingService? = null
            private set

        @Volatile
        var windowState: WindowState = WindowState.STOPPED
            private set

        private val _windowStateFlow = MutableStateFlow(WindowState.STOPPED)
        val windowStateFlow: StateFlow<WindowState> = _windowStateFlow.asStateFlow()

        @Volatile
        var preHiddenState: WindowState = WindowState.VISIBLE_BUBBLE
            private set

        @Volatile
        var stopActionCount: Int = 0
            private set

        fun isAssistantOn(state: WindowState): Boolean = state != WindowState.STOPPED

        fun resetStopActionCount() {
            stopActionCount = 0
        }

        fun setWindowState(state: WindowState) {
            val previous = windowState
            if (previous == state) return
            windowState = state
            L.w("windowState: $previous -> $state")
            if (state == WindowState.STOPPED) {
                stopActionCount++
            }
            _windowStateFlow.value = state
        }
    }

    private val settings: SettingsStorePort by inject()
    private val captureRuntime: CaptureRuntimePort by inject()
    private val screenshotCapture: ScreenshotCapturePort by inject()
    private val privateMediaStore: PrivateMediaStorePort by inject()
    private val renderer: OverlayContentRenderer by inject()

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    /** 服务生命周期内唯一协程账本（协作者一律不自建 scope/Job） */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var host: OverlayWindowHost
    private lateinit var bubble: OverlayBubbleWindow
    private lateinit var panel: OverlayPanelWindow

    private var idleJob: Job? = null
    /** 在途的那一次截屏；非空即「截屏进行中」，同时是防重入闸与取消句柄 */
    private var screenshotJob: Job? = null
    /** 在途的那一次相册选图；与 [screenshotJob] 互斥，防止双隐藏/双恢复踩踏窗口状态 */
    private var imagePickerJob: Job? = null
    /** 面板内 OverlayTextToolbar 隐藏句柄：截屏与临时隐藏前主动隐藏选区工具栏，防止残影入画 */
    private var hideOverlayTextToolbar: (() -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TEMP_HIDE -> {
                tempHide()
                return START_NOT_STICKY
            }
            ACTION_RESTORE -> {
                restoreFromTempHidden()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        runCatching { stopSelf() }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        L.init(this)
        L.w("=== FloatingService onCreate ===")

        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        host = OverlayWindowHost(this, this)

        val savedW = settings.panelWidth
        val savedH = settings.panelHeight
        panel = OverlayPanelWindow(
            host = host,
            bubbleOrigin = { bubble.origin() },
            initialWidth = if (savedW > 0) savedW else host.dp(AppConfig.PANEL_DEFAULT_W),
            initialHeight = if (savedH > 0) savedH else 0,
            persistSize = { w, h ->
                settings.panelWidth = w
                settings.panelHeight = h
            },
            content = { PanelContent() },
            bubbleSizeDp = { settings.bubbleSizeDp },
            autoCollapseOutside = { settings.autoCollapseOutside },
            onAutoCollapseOutside = {
                if (screenshotJob?.isActive != true && imagePickerJob?.isActive != true) {
                    dismissPanelToBubble("outside_auto_collapse")
                }
            }
        )

        bubble = OverlayBubbleWindow(
            host = host,
            onTogglePanel = {
                if (panel.isShowing) dismissPanelToBubble("bubble_tap") else showPanel()
            },
            isPanelShowing = { panel.isShowing },
            onUserInteraction = { resetIdleTimer() },
            bubbleSizeDp = { settings.bubbleSizeDp },
            backdropOpacityPercent = { settings.panelBackdropOpacityPercent },
            renderBubble = { state, onClick, onDrag, onDragEnd ->
                renderer.BubbleContent(state, onClick, onDrag, onDragEnd)
            }
        )

        showBubble()
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    fun refreshOverlayDisplaySettings() {
        bubble.refreshDisplaySettings()
    }

    override fun onDestroy() {
        L.w("=== FloatingService onDestroy ===")
        instance = null
        setWindowState(WindowState.STOPPED)
        // 截屏在途时服务被销毁：取消在途任务。窗口状态已置 STOPPED，协程稍后在 finally 里据此跳过恢复
        screenshotJob?.cancel()
        screenshotJob = null
        // 选图在途时服务被销毁：同步撤销待决回调，确保透明跳板若稍后返回立刻自毁，绝不残留孤儿任务
        imagePickerJob?.cancel()
        imagePickerJob = null
        bubble.cancelAnimation()
        panel.cancelExitAnimation()
        hideOverlayTextToolbar = null
        bubble.remove()
        panel.destroy()
        renderer.onServiceDestroyed()
        scope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        super.onDestroy()
    }

    private fun showBubble() {
        when (bubble.attach()) {
            OverlayAttach.ATTACHED -> {
                resetIdleTimer()
                setWindowState(WindowState.VISIBLE_BUBBLE)
            }
            OverlayAttach.PERMISSION_REVOKED, OverlayAttach.FAILED -> stopSelf()
            OverlayAttach.ALREADY_ATTACHED -> Unit
        }
    }

    private fun canStartMediaCapture(action: String): Boolean {
        if (windowState != WindowState.VISIBLE_PANEL || !panel.isShowing || panel.isHiding) {
            L.w("$action ignored: panel not visible (state=$windowState showing=${panel.isShowing} hiding=${panel.isHiding})")
            return false
        }
        if (screenshotJob?.isActive == true || imagePickerJob?.isActive == true) {
            L.w("$action ignored: another media capture is in flight")
            return false
        }
        return true
    }

    /** 拉起系统跳板（相册选图 / 截屏授权）前先释放面板侧输入：隐藏选区工具栏、撤销灯箱探针、交还焦点，避免宿主输入法悬空。 */
    private fun releasePanelInputs(reason: String) {
        hideOverlayTextToolbar?.invoke()
        panel.registerLightboxShowingProbe(null)
        panel.releaseInput(reason)
    }

    private fun cancelActiveScreenshot(reason: String) {
        val job = screenshotJob ?: return
        screenshotJob = null
        L.w("screenshot cancelled by service: reason=$reason")
        job.cancel()
    }

    private fun prepareTransientHide(reason: String): Boolean {
        if (windowState != WindowState.VISIBLE_PANEL || !panel.isShowing || panel.isHiding) {
            L.w("transient hide aborted ($reason): panel no longer visible")
            return false
        }
        // 先隐藏选区工具栏 Popup、灯箱探针、面板与悬浮球并释放输入，防止残影入画或宿主输入法悬空
        hideOverlayTextToolbar?.invoke()
        panel.registerLightboxShowingProbe(null)
        panel.releaseInput(reason)
        panel.hideForScreenshot()
        bubble.hideForScreenshot()
        return panel.isHiddenForScreenshotState
    }

    /**
     * 一键截屏编排（双通道自动分流）：
     * - 无障碍服务已开启且满足隐私披露/API 30+/存活条件 → 走无障碍快速截屏（瞬隐 → 等 2 帧 → 180ms → `takeScreenshot`）；
     * - 否则 → 走官方 `MediaProjection` 按需单次请示截屏（先保可见悬浮窗满足 BAL 豁免拉起透明授权跳板 →
     *   同意后瞬隐 → 等 2 帧 → 280ms 避开系统弹窗淡出残影 → 启动短命前台服务取 1 帧后立即释放）。
     *
     * 无论成败、取消、超时或异常，均在 `NonCancellable` `finally` 中恢复窗口并解除状态锁；
     * `CancellationException` 必须原样重抛。
     */
    private fun captureScreenshot() {
        if (!canStartMediaCapture("screenshot")) return
        val useFastAccessibility = shouldUseAccessibilityFastScreenshot(
            captureEnabled = settings.captureEnabled,
            captureConsentVersion = settings.accessibilityDisclosureVersion,
            supportsAccessibilityScreenshot = captureRuntime.supportsScreenshotCapture(),
            accessibilityServiceRunning = captureRuntime.diagnostics().isServiceRunning
        )
        if (useFastAccessibility) {
            captureScreenshotViaAccessibility()
        } else {
            captureScreenshotViaMediaProjection()
        }
    }

    private fun captureScreenshotViaAccessibility() {
        var captureLockNotified = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job]
            val panelTransientHidden: Boolean
            var unlockDeferred = false
            try {
                panelTransientHidden = prepareTransientHide("screenshot")
                // 挂起等待 Choreographer 提交 2 帧渲染，再等待 180ms 确保 SurfaceFlinger 合成完全落帧无残影
                awaitScreenshotHideFrames(frameCount = 2)
                if (windowState == WindowState.STOPPED) return@launch
                if (panelTransientHidden) {
                    delay(SCREENSHOT_HIDE_SETTLE_MS)
                }
                when (val result = screenshotCapture.captureScreen()) {
                    is ScreenshotCaptureResult.Success -> renderer.onCapturedScreenshot(result.mediaKey)
                    is ScreenshotCaptureResult.Failure -> {
                        L.w("screenshot failed: reason=${result.reason}")
                        renderer.onScreenshotCaptureFailed(result.userMessage)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                L.w("screenshot capture threw: ${e::class.simpleName}")
                renderer.onScreenshotCaptureFailed(getString(R.string.floating_screenshot_failed))
            } finally {
                withContext(NonCancellable) {
                    val unlock: () -> Unit = {
                        if (captureLockNotified) {
                            captureLockNotified = false
                            renderer.onScreenshotCaptureStateChanged(false)
                        }
                    }
                    try {
                        val needsRestore = panel.isHiddenForScreenshotState || bubble.isHiddenForScreenshotState
                        if (windowState == WindowState.STOPPED) {
                            // 服务已销毁：仅复位两窗参数，不替用户把窗亮回来
                            panel.restoreFromScreenshot(restoreShowing = false)
                            bubble.restoreAfterScreenshot(restoreVisible = false)
                        } else if (needsRestore) {
                            unlockDeferred = restoreAfterScreenshot(unlockCaptureState = unlock)
                        } else {
                            unlock()
                        }
                    } finally {
                        if (screenshotJob === selfJob) {
                            screenshotJob = null
                        }
                        if (!unlockDeferred) {
                            unlock()
                        }
                    }
                }
            }
        }
        screenshotJob = job
        captureLockNotified = true
        try {
            renderer.onScreenshotCaptureStateChanged(true)
            job.start()
        } catch (e: Throwable) {
            screenshotJob = null
            job.cancel()
            if (captureLockNotified) {
                captureLockNotified = false
                renderer.onScreenshotCaptureStateChanged(false)
            }
            throw e
        }
    }

    private fun captureScreenshotViaMediaProjection() {
        var captureLockNotified = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job]
            var consentToken: String? = null
            val captureTokenRef = AtomicReference<String?>(null)
            // 已被本协程认领、尚未交给渲染层的私密图：resume 后若协程在进入 Success 分支前被取消，finally 凭它回收
            var receivedMediaKey: String? = null
            var forwardedMediaKeyToRenderer = false
            var unlockDeferred = false
            try {
                releasePanelInputs(reason = "screenshot")
                if (windowState != WindowState.VISIBLE_PANEL || !panel.isShowing || panel.isHiding) return@launch

                val token = UUID.randomUUID().toString()
                consentToken = token
                var launchGuardJob: Job? = null
                val consentResult = withTimeoutOrNull(SCREEN_CONSENT_MAX_WAIT_MS) {
                    suspendCancellableCoroutine<ScreenCaptureConsentResult> { cont ->
                        val deliver = ScreenCaptureConsentActivity.consentRegistry.register(
                            requestToken = token,
                            onLaunched = { launchGuardJob?.cancel() }
                        ) { result ->
                            launchGuardJob?.cancel()
                            // tempHide / hidePanel / onDestroy 可能抢在协程恢复前把 cont 取消：此时 FGS 已经被跳板拉起，
                            // 必须在回调内当场撤销；即便 cont.isActive 为真，也要在 resume 前先登记 captureToken，
                            // 防止 resume 后尚未切回协程就被取消导致 finally 拿不到 token 而白等 5 秒闸门超时
                            if (cont.isActive) {
                                if (result is ScreenCaptureConsentResult.Granted) {
                                    captureTokenRef.set(result.captureToken)
                                }
                                cont.resume(result)
                                true
                            } else {
                                if (result is ScreenCaptureConsentResult.Granted) {
                                    MediaProjectionCaptureService.cancelCapture(result.captureToken)
                                }
                                false
                            }
                        }
                        cont.invokeOnCancellation {
                            launchGuardJob?.cancel()
                            ScreenCaptureConsentActivity.consentRegistry.cancel(token)
                        }
                        launchGuardJob = scope.launch {
                            delay(SCREEN_CONSENT_LAUNCH_GUARD_MS)
                            L.w("screen capture consent trampoline launch timed out")
                            deliver(
                                ScreenCaptureConsentResult.Failed(
                                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                                    userMessage = getString(R.string.screen_capture_consent_unavailable)
                                )
                            )
                        }
                        try {
                            startActivity(ScreenCaptureConsentActivity.buildLaunchIntent(this@FloatingService, token))
                        } catch (e: Exception) {
                            launchGuardJob?.cancel()
                            L.e("screen capture consent start failed: ${e.javaClass.simpleName}")
                            deliver(
                                ScreenCaptureConsentResult.Failed(
                                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                                    userMessage = getString(R.string.screen_capture_consent_unavailable)
                                )
                            )
                        }
                    }
                } ?: ScreenCaptureConsentResult.Cancelled

                when (consentResult) {
                    ScreenCaptureConsentResult.Cancelled -> Unit
                    is ScreenCaptureConsentResult.Failed -> {
                        L.w("screen capture consent failed: reason=${consentResult.reason}")
                        renderer.onScreenshotCaptureFailed(consentResult.userMessage)
                    }
                    is ScreenCaptureConsentResult.Granted -> {
                        val mpToken = consentResult.captureToken
                        captureTokenRef.set(mpToken)
                        // 授权期间若用户已收起成球/临时隐藏/停止服务，立即撤销 FGS 槽位，绝不误拍
                        if (windowState != WindowState.VISIBLE_PANEL || !panel.isShowing || panel.isHiding) {
                            L.w("media projection aborted: panel no longer visible after consent")
                            MediaProjectionCaptureService.cancelCapture(mpToken)
                            return@launch
                        }
                        val panelTransientHidden = prepareTransientHide("screenshot")
                        if (!panelTransientHidden) {
                            L.w("media projection aborted: transient hide failed")
                            MediaProjectionCaptureService.cancelCapture(mpToken)
                            return@launch
                        }
                        awaitScreenshotHideFrames(frameCount = 2)
                        if (windowState != WindowState.VISIBLE_PANEL || !panel.isHiddenForScreenshotState) {
                            L.w("media projection aborted: state changed during hide frames")
                            MediaProjectionCaptureService.cancelCapture(mpToken)
                            return@launch
                        }
                        delay(MEDIA_PROJECTION_DIALOG_SETTLE_MS)
                        if (windowState != WindowState.VISIBLE_PANEL || !panel.isHiddenForScreenshotState) {
                            L.w("media projection aborted: state changed during settle delay")
                            MediaProjectionCaptureService.cancelCapture(mpToken)
                            return@launch
                        }
                        val captureResult = withTimeoutOrNull(MEDIA_PROJECTION_RESULT_TIMEOUT_MS) {
                            suspendCancellableCoroutine<ScreenshotCaptureResult> { cont ->
                                MediaProjectionCaptureService.resultRegistry.register(mpToken) { res ->
                                    // 认领契约：只有 cont 仍活跃才接管（返回 true）；已超时/销毁/取消则返回 false，
                                    // 由 FGS 立刻回收刚落盘的图，不让它在「resume 无人接」的缝隙里变成孤儿
                                    if (!cont.isActive) {
                                        false
                                    } else {
                                        if (res is ScreenshotCaptureResult.Success) {
                                            receivedMediaKey = res.mediaKey
                                        }
                                        cont.resume(res)
                                        true
                                    }
                                }
                                cont.invokeOnCancellation {
                                    MediaProjectionCaptureService.cancelCapture(mpToken)
                                }
                                if (!MediaProjectionCaptureService.resultRegistry.releaseStartGate(mpToken)) {
                                    // 槽位在挂载回调前已失效（撤销 / 过期 / 服务早退）：上面 register 未回放早到终态，
                                    // 这里显式以失败收口，保证挂起的 cont 一定被结束
                                    if (cont.isActive) {
                                        cont.resume(
                                            ScreenshotCaptureResult.Failure(
                                                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                                                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                                            )
                                        )
                                    }
                                }
                            }
                        } ?: run {
                            MediaProjectionCaptureService.cancelCapture(mpToken)
                            ScreenshotCaptureResult.Failure(
                                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                            )
                        }
                        when (captureResult) {
                            is ScreenshotCaptureResult.Success -> {
                                // 图的所有权从这一刻起交给 ViewModel：它被拒绝时会自行回收，这里不再管
                                forwardedMediaKeyToRenderer = true
                                renderer.onCapturedScreenshot(captureResult.mediaKey)
                            }
                            is ScreenshotCaptureResult.Failure -> {
                                L.w("media projection screenshot failed: reason=${captureResult.reason}")
                                renderer.onScreenshotCaptureFailed(captureResult.userMessage)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                L.w("media projection capture flow threw: ${e::class.simpleName}")
                renderer.onScreenshotCaptureFailed(getString(R.string.floating_screenshot_failed))
            } finally {
                consentToken?.let { ScreenCaptureConsentActivity.consentRegistry.cancel(it) }
                captureTokenRef.get()?.let { MediaProjectionCaptureService.cancelCapture(it) }
                // 双重保险：已认领却没走到渲染层（resume 后协程在 Success 分支前被取消）的图必须回收。
                // FGS 端凭认领返回值已回收过「未被认领」的图，这里只兜「认领成功但没收下」的另一半窗口
                receivedMediaKey
                    ?.takeIf { !forwardedMediaKeyToRenderer }
                    ?.let { orphanKey ->
                        withContext(NonCancellable) {
                            runCatching { privateMediaStore.discardUnreferenced(listOf(orphanKey)) }
                        }
                    }
                withContext(NonCancellable) {
                    val unlock: () -> Unit = {
                        if (captureLockNotified) {
                            captureLockNotified = false
                            renderer.onScreenshotCaptureStateChanged(false)
                        }
                    }
                    try {
                        val needsRestore = panel.isHiddenForScreenshotState || bubble.isHiddenForScreenshotState
                        if (windowState != WindowState.STOPPED) {
                            if (needsRestore) {
                                unlockDeferred = restoreAfterScreenshot(unlockCaptureState = unlock)
                            } else {
                                unlock()
                            }
                        } else {
                            panel.restoreFromScreenshot(restoreShowing = false)
                            bubble.restoreAfterScreenshot(restoreVisible = false)
                            unlock()
                        }
                    } finally {
                        if (screenshotJob === selfJob) {
                            screenshotJob = null
                        }
                        if (!unlockDeferred) {
                            unlock()
                        }
                    }
                }
            }
        }
        screenshotJob = job
        captureLockNotified = true
        try {
            renderer.onScreenshotCaptureStateChanged(true)
            job.start()
        } catch (e: Throwable) {
            screenshotJob = null
            job.cancel()
            if (captureLockNotified) {
                captureLockNotified = false
                renderer.onScreenshotCaptureStateChanged(false)
            }
            throw e
        }
    }

    /**
     * 通过 Choreographer 挂起等待指定帧数的渲染提交，确保隐藏面板/悬浮球/工具栏的变更已提交至渲染管线。
     * 每次挂起均注册 FrameCallback 并在取消时移除回调，绝不吞掉 CancellationException。
     */
    private suspend fun awaitScreenshotHideFrames(frameCount: Int) {
        val choreographer = Choreographer.getInstance()
        repeat(frameCount) {
            if (windowState == WindowState.STOPPED) return
            suspendCancellableCoroutine<Unit> { cont ->
                val callback = Choreographer.FrameCallback {
                    if (cont.isActive) cont.resume(Unit)
                }
                choreographer.postFrameCallback(callback)
                cont.invokeOnCancellation {
                    choreographer.removeFrameCallback(callback)
                }
            }
        }
    }

    /**
     * 截屏与相册选图共用的恢复收尾：把瞬隐掉的面板还回去，并按需在恢复完成后解除媒体捕获状态锁。
     * 以当下的窗口状态为准：取屏/选图期间用户若已把面板收起成球、或临时隐藏，就尊重那个结果。
     * 若在 `VISIBLE_BUBBLE` 走 `panel.fadeOut` 路径，则在 `fadeOut` 完成回调并亮回悬浮球后再解除状态锁，
     * 避免淡出尚未结束时提前解锁引发二次点击竞态。
     */
    private suspend fun restoreAfterScreenshot(unlockCaptureState: () -> Unit = {}): Boolean {
        var deferredUnlock = false
        when (windowState) {
            // 截屏瞬隐保留原窗口与布局：无动画原位恢复，失败时安全回落恢复悬浮球，避免两窗同时消失卡死
            WindowState.VISIBLE_PANEL -> {
                if (!panel.restoreFromScreenshot(restoreShowing = true)) {
                    fallbackToBubbleAfterPanelRestoreFailure("screenshot_restore")
                }
                unlockCaptureState()
            }
            WindowState.VISIBLE_BUBBLE -> {
                val panelNeedsFadeOut = panel.isOnScreen
                panel.restoreFromScreenshot(restoreShowing = false)
                val bubbleWasHiddenForScreenshot = bubble.isHiddenForScreenshotState
                if (bubbleWasHiddenForScreenshot && bubble.isPresent) {
                    bubble.restoreAfterScreenshot(restoreVisible = true)
                    unlockCaptureState()
                } else if (panelNeedsFadeOut) {
                    deferredUnlock = panel.fadeOut(revealBubble = {
                        if (windowState == WindowState.VISIBLE_BUBBLE) {
                            bubble.makeVisible()
                            bubble.announcePanelClosed()
                        }
                        unlockCaptureState()
                    })
                    if (!deferredUnlock) {
                        unlockCaptureState()
                    }
                } else {
                    if (!bubble.isVisible) {
                        if (bubble.isPresent) {
                            bubble.makeVisible()
                        } else {
                            showBubble()
                        }
                    }
                    unlockCaptureState()
                }
            }
            // 用户已临时隐藏 / 服务已停：仅复位窗口参数，不替用户把窗亮回来
            WindowState.TEMP_HIDDEN, WindowState.STOPPED -> {
                panel.restoreFromScreenshot(restoreShowing = false)
                bubble.restoreAfterScreenshot(restoreVisible = false)
                unlockCaptureState()
            }
        }
        if (windowState != WindowState.STOPPED) {
            resetIdleTimer()
        }
        return deferredUnlock
    }

    private fun cancelActiveImagePicker(reason: String) {
        val job = imagePickerJob ?: return
        imagePickerJob = null
        L.w("image picker cancelled by service: reason=$reason")
        job.cancel()
    }

    /**
     * 从悬浮窗 Service 拉起系统相册选图：
     * 1. 入口门禁校验面板处于可见态且未在淡出，并与 [screenshotJob] 互斥防重入；
     * 2. 先释放输入焦点、关闭选区工具栏与灯箱探针，但**保持悬浮窗仍为 `View.VISIBLE` 直到跳板拉起**：
     *    未开启无障碍截屏且位于微信等外部 App 上方时，Android 14/15 与国产 ROM 依赖可见
     *    `TYPE_APPLICATION_OVERLAY` 窗口豁免后台拉起限制；先隐藏再 `startActivity` 会触发拦截或闪消失；
     * 3. 经单次 [PickerCallbackRegistry] 拉起独立透明跳板 [FloatingImagePickerActivity]，
     *    跳板进入 `onCreate` 回调 `onLaunched` 后立即解除 10s 拉起守护并瞬隐面板与悬浮球；
     * 4. 收到 `cacheDir` 临时 JPEG 路径后，于 [Dispatchers.IO] 读字节交 [PrivateMediaStorePort.saveChatImageBytes]
     *    落入私有目录，并在 `finally` 中删除临时缓存文件；
     * 5. 无论成功、用户取消、失败、拉起超时还是服务销毁，均保证恢复窗口（未隐藏过则保持原面板不误降级为球）
     *    并在出口调用 `renderer.onImagePickerStateChanged(false)`，彻底杜绝取消后消息屏永久锁死。
     */
    private fun pickImageFromGallery() {
        if (!canStartMediaCapture("image_picker")) return
        var pickerLockNotified = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job]
            var pickerResult: ImagePickerResult = ImagePickerResult.Cancelled
            var requestToken: String? = null
            var trampolineLaunched = false
            var unlockPickerLock: () -> Unit = {
                if (pickerLockNotified) {
                    pickerLockNotified = false
                    renderer.onImagePickerStateChanged(false)
                }
            }
            try {
                releasePanelInputs(reason = "image_picker")
                if (windowState == WindowState.STOPPED) return@launch

                val token = UUID.randomUUID().toString()
                requestToken = token
                val coroutineJob = currentCoroutineContext()
                var launchGuardJob: Job? = null
                pickerResult = suspendCancellableCoroutine { cont ->
                    val deliver = FloatingImagePickerActivity.callbackRegistry.register(
                        requestToken = token,
                        onLaunched = {
                            launchGuardJob?.cancel()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                if (windowState != WindowState.STOPPED && imagePickerJob === selfJob) {
                                    prepareTransientHide("image_picker")
                                }
                            }
                        }
                    ) { result ->
                        launchGuardJob?.cancel()
                        if (cont.isActive) {
                            try {
                                cont.resume(result)
                            } catch (_: IllegalStateException) {
                                if (result is ImagePickerResult.Selected) {
                                    runCatching { File(result.tempFilePath).delete() }
                                }
                            }
                        } else if (result is ImagePickerResult.Selected) {
                            runCatching { File(result.tempFilePath).delete() }
                        }
                    }
                    cont.invokeOnCancellation {
                        launchGuardJob?.cancel()
                        FloatingImagePickerActivity.callbackRegistry.cancel(token)
                    }
                    // 仅守护跳板 Activity 拉起阶段（防国产 ROM 静默丢弃 startActivity）；跳板 onCreate 后即取消，不限制用户选图耗时
                    launchGuardJob = scope.launch {
                        delay(IMAGE_PICKER_LAUNCH_GUARD_MS)
                        trampolineLaunched = false
                        L.w("image picker trampoline launch timed out")
                        deliver(
                            ImagePickerResult.Failed(
                                message = "无法打开系统相册，请重试。",
                                reason = "trampoline_launch_timeout"
                            )
                        )
                    }
                    try {
                        val launchIntent = FloatingImagePickerActivity.buildLaunchIntent(this@FloatingService, token)
                        startActivity(launchIntent)
                        trampolineLaunched = true
                    } catch (e: Exception) {
                        launchGuardJob?.cancel()
                        L.e("image picker activity start failed: ${e.javaClass.simpleName}")
                        deliver(
                            ImagePickerResult.Failed(
                                message = "无法打开系统相册，请重试。",
                                reason = "activity_start_failed"
                            )
                        )
                    }
                }

                when (val result = pickerResult) {
                    is ImagePickerResult.Selected -> {
                        val outcome = withContext(Dispatchers.IO) {
                            importStagedPickerFile(
                                tempFilePath = result.tempFilePath,
                                cacheDir = applicationContext.cacheDir,
                                mediaStore = privateMediaStore,
                                isCancelled = { !coroutineJob.isActive }
                            )
                        }
                        when (outcome) {
                            is PickerImportOutcome.Saved -> renderer.onUploadedImage(outcome.mediaKey)
                            is PickerImportOutcome.Failed -> {
                                L.w("image picker import failed: reason=${outcome.reason}")
                                renderer.onImagePickerFailed(outcome.userMessage)
                            }
                        }
                    }
                    ImagePickerResult.Cancelled -> Unit
                    is ImagePickerResult.Failed -> {
                        L.w("image picker failed: reason=${result.reason}")
                        renderer.onImagePickerFailed(result.message)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                L.e("image picker flow threw: ${e.javaClass.simpleName}")
                renderer.onImagePickerFailed("图片导入失败，请重试")
            } finally {
                val tokenToCancel = requestToken
                if (tokenToCancel != null) {
                    FloatingImagePickerActivity.callbackRegistry.cancel(tokenToCancel)
                }
                withContext(NonCancellable) {
                    val unlock = unlockPickerLock
                    val pending = pickerResult
                    val tempFilePath = (pending as? ImagePickerResult.Selected)?.tempFilePath
                    var unlockDeferred = false
                    try {
                        val deleted = tempFilePath == null ||
                            runCatching { File(tempFilePath).delete() }.getOrDefault(false)
                        withContext(Dispatchers.Main.immediate) {
                            if (!deleted && tempFilePath != null) {
                                runCatching { File(tempFilePath).delete() }
                            }
                            val needsRestore = panel.isHiddenForScreenshotState || bubble.isHiddenForScreenshotState
                            if (windowState != WindowState.STOPPED) {
                                if (needsRestore) {
                                    unlockDeferred = restoreAfterScreenshot(unlockCaptureState = unlock)
                                } else {
                                    unlock()
                                }
                            } else {
                                panel.restoreFromScreenshot(restoreShowing = false)
                                bubble.restoreAfterScreenshot(restoreVisible = false)
                                unlock()
                            }
                        }
                    } finally {
                        withContext(Dispatchers.Main.immediate) {
                            if (imagePickerJob === selfJob) {
                                imagePickerJob = null
                            }
                            if (!trampolineLaunched && windowState == WindowState.STOPPED && tokenToCancel != null) {
                                FloatingImagePickerActivity.callbackRegistry.cancel(tokenToCancel)
                            }
                            if (!unlockDeferred) {
                                unlock()
                            }
                        }
                    }
                }
            }
        }
        imagePickerJob = job
        pickerLockNotified = true
        try {
            renderer.onImagePickerStateChanged(true)
            job.start()
        } catch (e: Throwable) {
            imagePickerJob = null
            job.cancel()
            if (pickerLockNotified) {
                pickerLockNotified = false
                renderer.onImagePickerStateChanged(false)
            }
            throw e
        }
    }

    private fun tempHide() {
        if (windowState == WindowState.TEMP_HIDDEN) return
        cancelActiveScreenshot("temp_hide")
        cancelActiveImagePicker("temp_hide")
        // 截屏/选图瞬隐期间 panel.isShowing 已置 false 但 isHiddenForScreenshotState 仍为 true，
        // 判定两者避免把原本打开的面板误降级成悬浮球。
        preHiddenState = if (panel.isShowing || panel.isHiddenForScreenshotState) {
            WindowState.VISIBLE_PANEL
        } else {
            WindowState.VISIBLE_BUBBLE
        }
        hideOverlayTextToolbar?.invoke()
        panel.registerLightboxShowingProbe(null)
        panel.releaseInput("temp_hide")
        setWindowState(WindowState.TEMP_HIDDEN)
        panel.hideInstantly()
        bubble.hideForTempHidden()
        idleJob?.cancel()
    }

    private fun restoreFromTempHidden() {
        if (windowState != WindowState.TEMP_HIDDEN) return
        if (preHiddenState == WindowState.VISIBLE_PANEL) {
            if (showPanel(restorePosition = true, fallbackToBubbleOnPresentFailure = false)) return
            if (windowState != WindowState.TEMP_HIDDEN) return
            L.w("panel restore from temp_hidden failed, falling back to bubble")
            fallbackToBubbleAfterPanelRestoreFailure("temp_hidden_restore")
            return
        }
        if (bubble.isPresent) {
            bubble.restoreAfterTempHidden()
            resetIdleTimer()
            setWindowState(WindowState.VISIBLE_BUBBLE)
        } else {
            showBubble()
        }
    }

    private fun showPanel(
        restorePosition: Boolean = false,
        fallbackToBubbleOnPresentFailure: Boolean = true
    ): Boolean {
        val attached = panel.ensureCreated()
        if (attached == OverlayAttach.PERMISSION_REVOKED || attached == OverlayAttach.FAILED) {
            stopSelf()
            return false
        }
        if (!panel.present(restorePosition)) {
            L.w("panel present failed (restorePosition=$restorePosition)")
            if (fallbackToBubbleOnPresentFailure) {
                fallbackToBubbleAfterPanelRestoreFailure("panel_present")
            }
            return false
        }
        bubble.clearBadge()
        bubble.hideForPanel()
        setWindowState(WindowState.VISIBLE_PANEL)
        renderer.onPanelOpened()
        return true
    }

    private fun fallbackToBubbleAfterPanelRestoreFailure(reason: String) {
        if (windowState == WindowState.STOPPED) return
        if (!Settings.canDrawOverlays(this)) {
            L.w("overlay permission revoked during $reason, stopping service")
            stopSelf()
            return
        }
        if (bubble.isPresent) {
            if (reason == "temp_hidden_restore" || bubble.isHiddenForScreenshotState) {
                bubble.restoreAfterTempHidden()
            } else {
                bubble.restoreAfterScreenshot(restoreVisible = false)
                bubble.makeVisible()
            }
            setWindowState(WindowState.VISIBLE_BUBBLE)
            if (windowState != WindowState.STOPPED) {
                resetIdleTimer()
            }
        } else {
            showBubble()
        }
    }

    private fun hidePanel() {
        cancelActiveScreenshot("hide_panel")
        cancelActiveImagePicker("hide_panel")
        panel.fadeOut(revealBubble = {
            if (windowState != WindowState.TEMP_HIDDEN) {
                bubble.makeVisible()
                setWindowState(WindowState.VISIBLE_BUBBLE)
                bubble.announcePanelClosed()
            }
        })
    }

    private fun dismissPanelToBubble(reason: String) {
        L.w("panel dismiss reason=$reason")
        panel.releaseInput("dismiss_$reason")
        hidePanel()
    }

    @Composable
    private fun PanelContent() {
        val overlayToolbar = rememberOverlayTextToolbar()
        val latestToolbarState = rememberUpdatedState(overlayToolbar)
        // 注册工具栏显示/隐藏桥接：ACTION_OUTSIDE 豁免正在显示的选区菜单，截屏/临隐前主动隐藏防残影
        DisposableEffect(panel) {
            panel.registerTextToolbarShowingProbe { latestToolbarState.value.isShowing }
            hideOverlayTextToolbar = { latestToolbarState.value.hide() }
            onDispose {
                panel.registerTextToolbarShowingProbe(null)
                hideOverlayTextToolbar = null
            }
        }
        OverlayTextToolbarHost(toolbar = overlayToolbar) {
            renderer.PanelContent(
                OverlayPanelCallbacks(
                    onInputFocusChange = { inputId, focused -> panel.onInputFocusChanged(inputId, focused) },
                    onInputIntent = { inputId -> panel.onInputIntent(inputId) },
                    onClearComposeFocus = { callback -> panel.registerClearFocusCallback(callback) },
                    onResize = { newW, newH -> panel.resize(newW, newH) },
                    onResizeEnd = { panel.commitSize() },
                    onMove = { dx, dy -> panel.move(dx, dy) },
                    onGeometryGestureStart = { panel.beginGeometryGesture() },
                    onGeometryGestureEnd = { panel.endGeometryGesture() },
                    onCopy = { text ->
                        panel.releaseInput("copy")
                        if (text.isNotEmpty()) copyReplyToClipboard(this, text)
                    },
                    onReleaseInput = { panel.releaseInput("panel_action") },
                    onOpenAppPage = ::openProviderSettings,
                    onCollapse = { dismissPanelToBubble("collapse_button") },
                    onTemporarilyHide = ::tempHide,
                    onCloseWindow = {
                        panel.releaseInput("close_window")
                        stopSelf()
                    },
                    onCaptureScreenshot = {
                        panel.registerLightboxShowingProbe(null)
                        captureScreenshot()
                    },
                    onUploadImage = {
                        panel.registerLightboxShowingProbe(null)
                        pickImageFromGallery()
                    },
                    maxHeightCapPx = { panel.currentMaxHeightCapPx },
                    onPreviewMediaChange = { mediaKey ->
                        if (mediaKey != null) {
                            panel.registerLightboxShowingProbe { true }
                        } else {
                            panel.registerLightboxShowingProbe(null)
                        }
                    }
                )
            )
        }
    }

    private fun openProviderSettings() {
        panel.releaseInput("open_settings")
        try {
            startActivity(
                renderer.providerSettingsIntent(this)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            dismissPanelToBubble("provider_settings")
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "无法打开供应商设置。", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetIdleTimer() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(AppConfig.BUBBLE_IDLE_DIM_MS)
            bubble.onIdleElapsed()
        }
    }
}
