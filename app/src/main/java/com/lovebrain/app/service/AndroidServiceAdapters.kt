package com.lovebrain.app.service

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ScreenshotCapturePort
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.AssistantWindowState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.PermissionSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * [AssistantServicePort] 的 Android Service 适配器：把悬浮窗启停/隐藏/刷新与权限检测收拢在 service 层。
 */
class AndroidAssistantServicePort(
    private val context: Context,
    appScope: CoroutineScope
) : AssistantServicePort {

    override val windowState: StateFlow<AssistantWindowState> =
        FloatingService.windowStateFlow
            .map { it.toDomainState() }
            .stateIn(appScope, SharingStarted.Eagerly, FloatingService.windowState.toDomainState())

    private val _permissions = MutableStateFlow(readPermissions())
    override val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    override fun refreshPermissions() {
        _permissions.value = readPermissions()
    }

    override fun start(): Boolean {
        refreshPermissions()
        if (!_permissions.value.overlayGranted) return false
        return runCatching {
            context.startService(Intent(context, FloatingService::class.java))
            true
        }.getOrDefault(false)
    }

    override fun stop() {
        val running = FloatingService.instance
        if (running != null) {
            running.stopSelf()
        } else {
            runCatching { context.stopService(Intent(context, FloatingService::class.java)) }
        }
    }

    override fun tempHide() {
        if (FloatingService.instance == null) return
        runCatching {
            context.startService(
                Intent(context, FloatingService::class.java).setAction(FloatingService.ACTION_TEMP_HIDE)
            )
        }
    }

    override fun restore() {
        if (FloatingService.instance == null) return
        runCatching {
            context.startService(
                Intent(context, FloatingService::class.java).setAction(FloatingService.ACTION_RESTORE)
            )
        }
    }

    override fun refreshOverlayDisplaySettings() {
        FloatingService.instance?.refreshOverlayDisplaySettings()
    }

    override fun disableCaptureServiceIfRunning(): Boolean {
        val stopped = CopyCaptureService.disableServiceIfRunning()
        refreshPermissions()
        return stopped
    }

    private fun readPermissions(): PermissionSnapshot {
        val overlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        val accessibility = runCatching {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return@runCatching false
            val component = com.lovebrain.app.AppConfig.CAPTURE_SERVICE_COMPONENT
            val fullSelf = "${context.packageName}/$component"
            val shortSelf = if (component.startsWith("${context.packageName}.")) {
                "${context.packageName}/${component.removePrefix(context.packageName)}"
            } else {
                fullSelf
            }
            enabled.split(':').any { entry ->
                val trimmed = entry.trim()
                trimmed == fullSelf || trimmed == shortSelf
            }
        }.getOrDefault(false)
        return PermissionSnapshot(overlayGranted = overlay, accessibilityGranted = accessibility)
    }

    private fun FloatingService.WindowState.toDomainState(): AssistantWindowState = when (this) {
        FloatingService.WindowState.STOPPED -> AssistantWindowState.STOPPED
        FloatingService.WindowState.VISIBLE_BUBBLE -> AssistantWindowState.VISIBLE_BUBBLE
        FloatingService.WindowState.VISIBLE_PANEL -> AssistantWindowState.VISIBLE_PANEL
        FloatingService.WindowState.TEMP_HIDDEN -> AssistantWindowState.TEMP_HIDDEN
    }
}

/**
 * [CaptureRuntimePort] 的 Android 无障碍服务适配器。
 */
class AndroidCaptureRuntimePort(
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }
) : CaptureRuntimePort {
    override fun diagnostics(): CaptureRuntimeDiagnostics = CaptureRuntimeDiagnostics(
        isServiceRunning = CopyCaptureService.isRunning,
        lastRejectReason = CopyCaptureService.lastRejectReason,
        lastRejectUptimeMs = CopyCaptureService.lastRejectUptimeMs
    )

    override fun supportsScreenshotCapture(): Boolean =
        sdkIntProvider() >= Build.VERSION_CODES.R

    override fun sdkInt(): Int = sdkIntProvider()
}

/**
 * [ScreenshotCapturePort] 的 Android 适配器：经 [CopyCaptureService] 执行按需截屏并写入私有媒体库。
 */
class AndroidScreenshotCapturePort(
    private val privateMediaStore: PrivateMediaStorePort,
    private val settings: SettingsStorePort,
    private val serviceRunningProvider: () -> Boolean = { CopyCaptureService.isRunning }
) : ScreenshotCapturePort {

    override suspend fun captureScreen(): ScreenshotCaptureResult {
        if (!serviceRunningProvider()) {
            CopyCaptureService.recordCaptureReject(CapturePolicy.REASON_SERVICE_NOT_RUNNING)
            return ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_SERVICE_NOT_RUNNING,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_SERVICE_NOT_RUNNING)
            )
        }
        val service = CopyCaptureService.instance
        if (service == null) {
            CopyCaptureService.recordCaptureReject(CapturePolicy.REASON_SERVICE_NOT_RUNNING)
            return ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_SERVICE_NOT_RUNNING,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_SERVICE_NOT_RUNNING)
            )
        }
        return service.captureScreenshot(
            settings = settings,
            mediaStore = privateMediaStore
        )
    }
}
