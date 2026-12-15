package com.lovebrain.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PersistableBundle
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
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
import com.lovebrain.app.domain.port.CaptureMessageBusPort
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.util.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** 捕获洪峰去重纯函数：仅拦截 <=300ms 内同一文本的系统连发，不同文本一律放行 */
internal object ClipBurstDedup {
    val windowMs: Long get() = AppConfig.BURST_DEDUP_WINDOW_MS

    fun isBurstDuplicate(
        text: String,
        previousText: String?,
        nowMs: Long,
        previousMs: Long,
        windowMs: Long = AppConfig.BURST_DEDUP_WINDOW_MS
    ): Boolean = text == previousText && nowMs - previousMs <= windowMs
}

/**
 * 把一条军师回复写进剪贴板，并标成敏感内容（抑制系统自己的剪贴板预览提示）。
 *
 * 这里**不弹 Toast**：悬浮窗内的复制按钮会就地变成对勾，系统 Toast 出现在屏幕底部、
 * 离视线焦点很远，两者叠加是重复反馈。
 */
internal fun copyReplyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("军师回复", text)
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
 * 悬浮窗宿主服务。
 *
 * 通过端口与外围协作，避免与 ui/viewmodel/data 循环依赖：
 * - 偏好读写走 [SettingsStorePort]
 * - 消息订阅走 [CaptureMessageBusPort]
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
        private const val OVERLAY_CHANNEL_ID = "lovebrain_overlay"
        private const val OVERLAY_NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.lovebrain.app.action.STOP_FLOATING"
        const val ACTION_TEMP_HIDE = "com.lovebrain.app.action.TEMP_HIDE"
        const val ACTION_RESTORE = "com.lovebrain.app.action.RESTORE"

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
            windowState = state
            if (state == WindowState.STOPPED && previous != WindowState.STOPPED) {
                stopActionCount++
            }
            _windowStateFlow.value = state
        }
    }

    private val settings: SettingsStorePort by inject()
    private val messageBus: CaptureMessageBusPort by inject()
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
    private var lastClipText: String? = null
    private var lastClipTime = 0L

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
        val sessionStart = SystemClock.uptimeMillis()
        instance = this
        L.init(this)
        L.w("=== FloatingService onCreate ===")

        ensureNotificationChannel()
        ServiceCompat.startForeground(
            this,
            OVERLAY_NOTIFICATION_ID,
            buildOverlayNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )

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
            onAutoCollapseOutside = { dismissPanelToBubble("outside_auto_collapse") }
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

        scope.launch {
            messageBus.capturedMessages.collect { event ->
                if (event.uptimeMillis < sessionStart) return@collect
                val stored = addClipIfNew(event.text)
                if (stored && bubble.isPresent) {
                    bubble.markCaptured()
                }
            }
        }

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
        bubble.cancelAnimation()
        panel.cancelExitAnimation()
        bubble.remove()
        panel.destroy()
        renderer.onServiceDestroyed()
        scope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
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

    private fun addClipIfNew(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        val now = SystemClock.uptimeMillis()
        if (ClipBurstDedup.isBurstDuplicate(text, lastClipText, now, lastClipTime)) return false
        val accepted = renderer.onCapturedMessage(text)
        if (accepted) {
            lastClipText = text
            lastClipTime = now
        }
        return accepted
    }

    private fun tempHide() {
        if (windowState == WindowState.TEMP_HIDDEN) return
        // 已开始收起的面板恢复为球。
        preHiddenState = if (panel.isShowing) WindowState.VISIBLE_PANEL else WindowState.VISIBLE_BUBBLE
        panel.releaseInput("temp_hide")
        setWindowState(WindowState.TEMP_HIDDEN)
        panel.hideInstantly()
        bubble.hideForTempHidden()
        idleJob?.cancel()
        updateNotification()
    }

    private fun restoreFromTempHidden() {
        if (windowState != WindowState.TEMP_HIDDEN) return
        if (preHiddenState == WindowState.VISIBLE_PANEL) {
            showPanel(restorePosition = true)
            updateNotification()
            return
        }
        bubble.restoreAfterTempHidden()
        resetIdleTimer()
        setWindowState(WindowState.VISIBLE_BUBBLE)
        updateNotification()
    }

    private fun showPanel(restorePosition: Boolean = false) {
        val attached = panel.ensureCreated()
        if (attached == OverlayAttach.PERMISSION_REVOKED || attached == OverlayAttach.FAILED) {
            stopSelf()
            return
        }
        if (!panel.present(restorePosition)) return
        bubble.clearBadge()
        bubble.hideForPanel()
        setWindowState(WindowState.VISIBLE_PANEL)
        renderer.onPanelOpened()
    }

    private fun hidePanel() {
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
        // 注册工具栏显示探针，防止 ACTION_OUTSIDE 拆掉正在显示的选区菜单
        DisposableEffect(overlayToolbar) {
            panel.registerTextToolbarShowingProbe { overlayToolbar.isShowing }
            onDispose { panel.registerTextToolbarShowingProbe(null) }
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
                    maxHeightCapPx = { panel.currentMaxHeightCapPx }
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

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            OVERLAY_CHANNEL_ID,
            "LoveBrain 悬浮助手",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "悬浮助手运行状态通知"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun buildOverlayNotification(statusText: String? = null): android.app.Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            renderer.mainActivityIntent(this)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, OVERLAY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bubble)
            .setColor(0xFF12434C.toInt())
            .setContentTitle("LoveBrain 悬浮助手正在运行")
            .setContentText(statusText ?: "悬浮球已开启，点此返回设置")
            .setContentIntent(contentIntent)
            .addAction(0, "停止", stopIntent)
            .setOngoing(true)
            .setSilent(true)
        if (windowState == WindowState.TEMP_HIDDEN) {
            val restoreIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, FloatingService::class.java).setAction(ACTION_RESTORE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, "恢复", restoreIntent)
        }
        return builder.build()
    }

    private fun updateNotification() {
        val text = when (windowState) {
            WindowState.TEMP_HIDDEN -> getString(R.string.status_hidden_desc)
            WindowState.VISIBLE_BUBBLE -> "悬浮球已开启，点此返回设置"
            WindowState.VISIBLE_PANEL -> "军师面板已打开，点此返回设置"
            WindowState.STOPPED -> "军师已停止"
        }
        val mgr = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(OVERLAY_NOTIFICATION_ID, buildOverlayNotification(text))
    }
}
