package com.lovebrain.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.lovebrain.app.AppConfig
import com.lovebrain.app.BuildConfig
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/**
 * 按需「一键截屏」无障碍服务。
 *
 * - 保留类名与组件名 `com.lovebrain.app.service.CopyCaptureService`，避免老版本升级后系统无障碍授权失效。
 * - 彻底移除旧长按/窗口事件监听、复制菜单词匹配、`pendingContent` 锁、App 白名单与 `EventBus`。
 * - 仅在用户主动点击「截屏」并经 `ScreenshotCapturePort` 调用时：
 *   1. 校验总开关、披露版本 v2、Android 11+（API 30+）与频控冷却；
 *   2. 通过 [CapturePolicy] 校验当前活动窗口（拒绝自身、系统窗口/组件、密码与验证码节点、敏感 App）；
 *   3. 调用 API 30+ `AccessibilityService.takeScreenshot` 安全拷贝 `HardwareBuffer` 为软件位图并立即关闭缓冲，
 *      编码为 JPEG 后交由 [PrivateMediaStorePort.saveChatImageBytes] 落盘至私有目录。
 * - 日志与本地诊断文件（仅 debug）严禁落盘正文、聊天内容或图片 base64，只记录原因标签、字节数与耗时。
 */
class CopyCaptureService : AccessibilityService() {

    companion object {
        /** 当前隐私披露版本，真源在 [AppConfig.CAPTURE_DISCLOSURE_VERSION]。 */
        const val CURRENT_DISCLOSURE_VERSION = AppConfig.CAPTURE_DISCLOSURE_VERSION

        @Volatile
        var instance: CopyCaptureService? = null
            private set

        @Volatile
        var isRunning: Boolean = false

        private const val DIAG_FILE = "capture_diag.log"
        private const val DIAG_MAX_BYTES = 200 * 1024L

        /** 凭据节点探测最多访问节点数，防止超大页面无限遍历；触顶时正常早退不抛异常 */
        private const val CREDENTIAL_SCAN_MAX_NODES = 600

        /** JPEG 初始压缩质量；若超过 3.5MB 则逐档压缩以稳定落在 4MB 聊天图上限内 */
        private const val SCREENSHOT_JPEG_QUALITY_PRIMARY = 85
        private val SCREENSHOT_JPEG_QUALITY_FALLBACKS = intArrayOf(75, 65, 55)
        private const val SCREENSHOT_SAFE_MAX_BYTES = 3_500_000

        internal data class CredentialNodeFlags(
            val hasPassword: Boolean,
            val hasVerificationCode: Boolean
        )

        internal sealed interface RawScreenshotOutcome {
            data class EncodedJpeg(val jpegBytes: ByteArray, val byteCount: Int) : RawScreenshotOutcome
            data class Error(val reason: String, val userMessage: String) : RawScreenshotOutcome
        }

        private sealed interface RawJpegResult {
            data class Encoded(val bytes: ByteArray) : RawJpegResult
            data class Failed(val reason: String, val userMessage: String) : RawJpegResult
        }

        private sealed interface OsScreenshotCallbackResult {
            class Captured(val hardwareBuffer: HardwareBuffer, val colorSpace: ColorSpace) : OsScreenshotCallbackResult
            data class Error(val reason: String, val userMessage: String) : OsScreenshotCallbackResult
        }

        /** 最近一次截屏被拒绝或失败的原因标签（绝不记录包名明细、正文或图片内容） */
        @Volatile
        var lastRejectReason: String? = null
            private set

        /** 最近一次拒绝的 uptime 毫秒（0 = 从未发生过） */
        @Volatile
        var lastRejectUptimeMs: Long = 0L
            private set

        /** 记录拒绝原因与时刻（允许单测注入时钟） */
        internal fun recordCaptureReject(reason: String, uptimeMs: Long = SystemClock.uptimeMillis()) {
            lastRejectReason = reason
            lastRejectUptimeMs = uptimeMs
        }

        internal fun resetForTest() {
            instance?.lastCaptureAttemptUptimeMs?.set(0L)
            instance = null
            isRunning = false
            lastRejectReason = null
            lastRejectUptimeMs = 0L
        }

        /**
         * 有界 BFS 检查活动窗口子树中是否存在密码或验证码输入节点。
         * 仅读取 `isPassword`、`className`、`hintText` 与 `inputType`，绝不读取节点正文；
         * 仅回收自身通过 `getChild(i)` 获取的子节点，不触碰系统持有的 [root]。
         */
        internal fun credentialNodeFlagsIn(root: AccessibilityNodeInfo?): CredentialNodeFlags {
            if (root == null) return CredentialNodeFlags(hasPassword = false, hasVerificationCode = false)
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            try {
                while (queue.isNotEmpty() && visited < CREDENTIAL_SCAN_MAX_NODES) {
                    visited++
                    val node = queue.removeFirst()
                    try {
                        val inputType = node.inputType
                        val className = node.className?.toString()
                        val isNumberInput = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER
                        val isPasswordInput = isNumberInput ||
                            (inputType and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                            (inputType and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                            (inputType and InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        if (CapturePolicy.looksLikeCredentialNode(
                                className = className,
                                isPassword = node.isPassword,
                                textHintsPasswordInputType = isPasswordInput
                            )
                        ) {
                            return CredentialNodeFlags(hasPassword = true, hasVerificationCode = false)
                        }
                        if (CapturePolicy.looksLikeVerificationCodeHint(
                                className = className,
                                hintText = node.hintText?.toString(),
                                isNumberInput = isNumberInput
                            )
                        ) {
                            return CredentialNodeFlags(hasPassword = false, hasVerificationCode = true)
                        }
                        for (i in 0 until node.childCount) {
                            node.getChild(i)?.let { queue.add(it) }
                        }
                    } finally {
                        if (node !== root) node.recycle()
                    }
                }
                return CredentialNodeFlags(hasPassword = false, hasVerificationCode = false)
            } finally {
                while (queue.isNotEmpty()) {
                    val node = queue.removeFirst()
                    if (node !== root) node.recycle()
                }
            }
        }
    }

    private val securePrefs: SettingsStorePort by inject()
    private val privateMediaStore: PrivateMediaStorePort by inject()

    private val captureInFlight = AtomicBoolean(false)

    /** 最近一次发起 OS 截屏请求的 uptime 毫秒（含失败/取消路径，防止连点撞穿系统 1000ms 频控） */
    private val lastCaptureAttemptUptimeMs = AtomicLong(0L)

    /** 诊断日志异步写入——有界 channel + IO worker，不阻塞主线程，仅 debug 生效 */
    private var diagScope: CoroutineScope? = null
    private var diagChannel: Channel<String>? = null
    private var diagWorkerStarted = false
    private val diagLock = Any()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isRunning = true
        L.init(this)
        L.w("CopyCaptureService connected v5 (on-demand screenshot)")
        appendDiag("SERVICE_CONNECTED|mode=screenshot")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 已停用被动长按/窗口事件监听；仅在用户主动点击「截屏」时按需工作。
    }

    override fun onInterrupt() {
        L.w("CopyCaptureService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isRunning = false
        instance = null
        stopDiagnostics()
        L.w("CopyCaptureService unbound")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isRunning = false
        instance = null
        stopDiagnostics()
        super.onDestroy()
    }

    /**
     * 执行一次按需截屏并落盘到私有聊天媒体目录。
     */
    suspend fun captureScreenshot(): ScreenshotCaptureResult = captureScreenshot(
        settings = securePrefs,
        mediaStore = privateMediaStore
    )

    internal suspend fun captureScreenshot(
        settings: SettingsStorePort,
        mediaStore: PrivateMediaStorePort,
        apiLevel: Int = Build.VERSION.SDK_INT,
        clock: () -> Long = { SystemClock.uptimeMillis() },
        platformCapture: (suspend () -> RawScreenshotOutcome)? = null
    ): ScreenshotCaptureResult {
        if (!settings.captureEnabled) {
            return deny(CapturePolicy.REASON_SWITCH_OFF, clock)
        }
        if (settings.accessibilityDisclosureVersion < CURRENT_DISCLOSURE_VERSION) {
            return deny(CapturePolicy.REASON_CONSENT_PENDING, clock)
        }
        if (apiLevel < CapturePolicy.MIN_SCREENSHOT_API) {
            return deny(CapturePolicy.REASON_UNSUPPORTED_OS, clock)
        }

        val nowMs = clock()
        val remainingMs = CapturePolicy.rateLimitRemainingMs(
            nowMs = nowMs,
            lastCaptureAttemptAtMs = lastCaptureAttemptUptimeMs.get()
        )
        if (remainingMs > 0L) {
            return deny(CapturePolicy.REASON_RATE_LIMITED, clock)
        }

        val windowDenyReason = try {
            inspectActiveWindowDenyReason()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.e("active window inspection failed (${e.javaClass.simpleName})")
            CapturePolicy.REASON_NO_SOURCE_PACKAGE
        }
        if (windowDenyReason != null) {
            return deny(windowDenyReason, clock)
        }

        if (!captureInFlight.compareAndSet(false, true)) {
            return deny(CapturePolicy.REASON_CAPTURE_IN_PROGRESS, clock)
        }

        return try {
            val attemptNowMs = clock()
            // 发起截屏前二次核验冷却窗口，避免窗口检查期间并发/时钟推进绕过频控
            val recheckRemainingMs = CapturePolicy.rateLimitRemainingMs(
                nowMs = attemptNowMs,
                lastCaptureAttemptAtMs = lastCaptureAttemptUptimeMs.get()
            )
            if (recheckRemainingMs > 0L) {
                return deny(CapturePolicy.REASON_RATE_LIMITED, clock)
            }
            val startMs = clock()
            val rawOutcome = platformCapture?.invoke() ?: run {
                // 发起 OS takeScreenshot() 前即记录冷却时间戳（失败/取消亦计入），
                // CAS 避免拒绝路径顺延已有冷却窗口
                while (true) {
                    val prev = lastCaptureAttemptUptimeMs.get()
                    val next = if (prev > 0L && attemptNowMs < prev) 0L else attemptNowMs.coerceAtLeast(1L)
                    if (lastCaptureAttemptUptimeMs.compareAndSet(prev, next)) break
                }
                takeScreenshotViaOsApi(startMs)
            }
            when (rawOutcome) {
                is RawScreenshotOutcome.Error -> {
                    recordCaptureReject(rawOutcome.reason, clock())
                    appendDiag("SCREENSHOT_FAIL|reason=${rawOutcome.reason}")
                    ScreenshotCaptureResult.Failure(
                        reason = rawOutcome.reason,
                        userMessage = rawOutcome.userMessage
                    )
                }
                is RawScreenshotOutcome.EncodedJpeg -> {
                    val mediaKey = try {
                        withContext(Dispatchers.IO) {
                            mediaStore.saveChatImageBytes(rawOutcome.jpegBytes)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        L.e("screenshot save failed bytes=${rawOutcome.byteCount} (${e.javaClass.simpleName})")
                        return deny(CapturePolicy.REASON_STORAGE_FAILED, clock)
                    }
                    val elapsedMs = (clock() - startMs).coerceAtLeast(0L)
                    appendDiag("SCREENSHOT_OK|bytes=${rawOutcome.byteCount}|elapsedMs=$elapsedMs")
                    ScreenshotCaptureResult.Success(mediaKey = mediaKey)
                }
            }
        } finally {
            captureInFlight.set(false)
        }
    }

    private fun deny(reason: String, clock: () -> Long): ScreenshotCaptureResult.Failure {
        recordCaptureReject(reason, clock())
        appendDiag("SCREENSHOT_DENY|reason=$reason")
        return ScreenshotCaptureResult.Failure(
            reason = reason,
            userMessage = CapturePolicy.denyReasonToUserMessage(reason)
        )
    }

    /**
     * 截屏前检查当前活动窗口：必须存在非空包名，并通过 [CapturePolicy.decide]。
     * 无法识别前台窗口时 fail-closed 拒绝，绝不放行未知页面。
     */
    private fun inspectActiveWindowDenyReason(): String? {
        val activeRoot = rootInActiveWindow
        if (activeRoot == null) {
            val activeWindowPkg = findActiveWindowPackage()
            val isSystemOrOwn = activeWindowPkg != null &&
                (activeWindowPkg == packageName || CapturePolicy.isSystemPackage(activeWindowPkg))
            return if (isSystemOrOwn) {
                CapturePolicy.REASON_SYSTEM_WINDOW
            } else {
                CapturePolicy.REASON_NO_SOURCE_PACKAGE
            }
        }
        val pkg = activeRoot.packageName?.toString()?.trim().orEmpty()
        val preDecision = CapturePolicy.decide(
            CapturePolicy.Observation(
                sourcePackage = pkg,
                ownPackage = packageName
            )
        )
        if (preDecision is CapturePolicy.Decision.Deny) {
            return preDecision.reason
        }
        val credentialFlags = credentialNodeFlagsIn(activeRoot)
        val finalDecision = CapturePolicy.decide(
            CapturePolicy.Observation(
                sourcePackage = pkg,
                ownPackage = packageName,
                hasPasswordNode = credentialFlags.hasPassword,
                hasVerificationCodeNode = credentialFlags.hasVerificationCode
            )
        )
        return (finalDecision as? CapturePolicy.Decision.Deny)?.reason
    }

    private fun findActiveWindowPackage(): String? {
        return try {
            val activeWindow = windows.firstOrNull { it.isActive } ?: return null
            val root = activeWindow.root ?: return null
            try {
                root.packageName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            } finally {
                root.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun takeScreenshotViaOsApi(startMs: Long): RawScreenshotOutcome {
        if (Build.VERSION.SDK_INT < CapturePolicy.MIN_SCREENSHOT_API) {
            return RawScreenshotOutcome.Error(
                reason = CapturePolicy.REASON_UNSUPPORTED_OS,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_UNSUPPORTED_OS)
            )
        }
        val remainingBudgetMs = (5_000L - (SystemClock.uptimeMillis() - startMs)).coerceAtLeast(1_000L)
        val callbackResult: OsScreenshotCallbackResult = withTimeoutOrNull(remainingBudgetMs) {
            suspendCancellableCoroutine<OsScreenshotCallbackResult> { cont ->
                val callback = object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        if (!cont.isActive) {
                            // 超时边界竞态下若 onSuccess 仍送达，交由同一次恢复的 onCancellation 统一关闭避免双关
                            cont.resume(
                                OsScreenshotCallbackResult.Captured(buffer, colorSpace)
                            ) { _ ->
                                runCatching { buffer.close() }
                            }
                            return
                        }
                        cont.resume(
                            OsScreenshotCallbackResult.Captured(buffer, colorSpace)
                        ) { _ ->
                            runCatching { buffer.close() }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        val reason = mapScreenshotErrorCodeToReason(errorCode)
                        val result = OsScreenshotCallbackResult.Error(
                            reason = reason,
                            userMessage = mapScreenshotErrorCodeToMessage(errorCode, reason)
                        )
                        if (cont.isActive) {
                            cont.resume(result) { _ -> }
                        }
                    }
                }
                try {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    L.e("takeScreenshot invocation failed (${e.javaClass.simpleName})")
                    if (cont.isActive) {
                        cont.resume(
                            OsScreenshotCallbackResult.Error(
                                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                            )
                        ) { _ -> }
                    }
                }
            }
        } ?: run {
            L.w("takeScreenshot callback timed out")
            return RawScreenshotOutcome.Error(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        }

        return when (callbackResult) {
            is OsScreenshotCallbackResult.Error -> RawScreenshotOutcome.Error(
                reason = callbackResult.reason,
                userMessage = callbackResult.userMessage
            )
            is OsScreenshotCallbackResult.Captured -> withContext(Dispatchers.Default) {
                convertHardwareBufferToJpeg(
                    hardwareBuffer = callbackResult.hardwareBuffer,
                    colorSpace = callbackResult.colorSpace
                )
            }
        }
    }

    /**
     * 在后台线程安全拷贝 [HardwareBuffer] 至软件 `ARGB_8888` 位图并编码为 JPEG，
     * 绝不阻塞主线程悬浮窗恢复；无论成败、取消或线程中断，均在 `finally` 中回收位图并关闭缓冲。
     */
    private fun convertHardwareBufferToJpeg(
        hardwareBuffer: HardwareBuffer,
        colorSpace: ColorSpace
    ): RawScreenshotOutcome {
        var hardwareBitmap: Bitmap? = null
        var softwareBitmap: Bitmap? = null
        var bufferClosed = false
        return try {
            val wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
            hardwareBitmap = wrapped
            val copied = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
            softwareBitmap = copied
            // 底层缓冲已拷贝完成，立即释放硬件位图与 HardwareBuffer，避免长时间占用 BufferQueue 槽位
            runCatching { hardwareBitmap?.recycle() }
            hardwareBitmap = null
            bufferClosed = true
            hardwareBuffer.close()

            if (copied == null) {
                return RawScreenshotOutcome.Error(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                )
            }

            when (val encoded = encodeSoftwareBitmapToJpeg(copied)) {
                is RawJpegResult.Encoded -> RawScreenshotOutcome.EncodedJpeg(
                    jpegBytes = encoded.bytes,
                    byteCount = encoded.bytes.size
                )
                is RawJpegResult.Failed -> RawScreenshotOutcome.Error(
                    reason = encoded.reason,
                    userMessage = encoded.userMessage
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.e("screenshot hardware buffer convert failed (${e.javaClass.simpleName})")
            RawScreenshotOutcome.Error(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        } finally {
            runCatching { softwareBitmap?.recycle() }
            runCatching { hardwareBitmap?.recycle() }
            if (!bufferClosed) {
                runCatching { hardwareBuffer.close() }
            }
        }
    }

    private fun encodeSoftwareBitmapToJpeg(bitmap: Bitmap): RawJpegResult {
        val primary = compressJpeg(bitmap, SCREENSHOT_JPEG_QUALITY_PRIMARY)
        if (primary.isNotEmpty() && primary.size <= SCREENSHOT_SAFE_MAX_BYTES) {
            return RawJpegResult.Encoded(primary)
        }
        var encoded = primary
        for (quality in SCREENSHOT_JPEG_QUALITY_FALLBACKS) {
            val candidate = compressJpeg(bitmap, quality)
            if (candidate.isEmpty()) {
                return RawJpegResult.Failed(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                )
            }
            encoded = candidate
            if (candidate.size <= SCREENSHOT_SAFE_MAX_BYTES) {
                return RawJpegResult.Encoded(candidate)
            }
        }
        return RawJpegResult.Encoded(encoded)
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().use { out ->
            val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (ok) out.toByteArray() else ByteArray(0)
        }

    private fun mapScreenshotErrorCodeToReason(errorCode: Int): String = when (errorCode) {
        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> CapturePolicy.REASON_SECURE_WINDOW
        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> CapturePolicy.REASON_RATE_LIMITED
        else -> CapturePolicy.REASON_CAPTURE_FAILED
    }

    private fun mapScreenshotErrorCodeToMessage(errorCode: Int, reason: String): String = when (errorCode) {
        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
            CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_SECURE_WINDOW)
        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
            CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_RATE_LIMITED)
        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
            "无障碍截屏权限未就绪，请在系统设置重新开启 LoveBrain 无障碍服务"
        ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY, ERROR_TAKE_SCREENSHOT_INVALID_WINDOW ->
            "当前窗口状态暂不支持截屏，请切回聊天页面后重试"
        else ->
            CapturePolicy.denyReasonToUserMessage(reason)
    }

    /** 仅 debug 构建异步写诊断文件，仅记原因标签/字节数/耗时，绝不落盘正文或图片内容。 */
    private fun appendDiag(line: String) {
        if (!BuildConfig.DEBUG) return
        val ts = SystemClock.uptimeMillis()
        val entry = "$ts|$line\n"
        val (scope, channel, startWorker) = synchronized(diagLock) {
            val scope = diagScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO).also { diagScope = it }
            val channel = diagChannel ?: Channel<String>(
                capacity = 64,
                onBufferOverflow = BufferOverflow.DROP_OLDEST
            ).also { diagChannel = it }
            val startWorker = !diagWorkerStarted
            diagWorkerStarted = true
            Triple(scope, channel, startWorker)
        }
        if (startWorker) {
            scope.launch {
                val file = File(filesDir, DIAG_FILE)
                while (true) {
                    val data = channel.receive()
                    try {
                        if (file.exists() && file.length() > DIAG_MAX_BYTES) {
                            file.writeText("")
                        }
                        file.appendText(data)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        L.e("appendDiag async write failed (${e.javaClass.simpleName})")
                    }
                }
            }
        }
        channel.trySend(entry)
    }

    private fun stopDiagnostics() {
        synchronized(diagLock) {
            diagWorkerStarted = false
            diagScope?.cancel()
            diagScope = null
            diagChannel?.cancel()
            diagChannel = null
        }
    }
}
