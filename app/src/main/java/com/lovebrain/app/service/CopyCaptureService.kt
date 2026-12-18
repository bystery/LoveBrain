package com.lovebrain.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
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
import android.view.accessibility.AccessibilityWindowInfo
import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 按需「一键截屏」无障碍服务（零后台监控）。
 *
 * - 保留类名与组件名 `com.lovebrain.app.service.CopyCaptureService`，避免老版本升级后系统无障碍授权失效。
 * - 零事件监听：`accessibility_config.xml` 不声明 `accessibilityEventTypes`，且 [onServiceConnected]
 *   显式将 `serviceInfo.eventTypes = 0` 回写系统，平时系统层零事件投递；[onAccessibilityEvent] 保持彻底空实现。
 * - 平时零后台协程、定时器或窗口轮询；100% 窗口检查、节点扫描与 `takeScreenshot()` 仅在主动调用 [takeScreenshotNow] 时触发：
 *   1. 校验总开关、披露版本 v2、Android 11+（API 30+）与频控冷却；
 *   2. 通过 [CapturePolicy] 校验当前活动窗口（拒绝自身、系统窗口/组件、密码与验证码节点、敏感 App）；
 *   3. 调用 API 30+ `AccessibilityService.takeScreenshot` 安全拷贝 `HardwareBuffer` 为软件位图并立即关闭缓冲，
 *      编码为 JPEG 后交由 [PrivateMediaStorePort.saveChatImageBytes] 落盘至私有目录。
 * - 日志严禁落盘正文、聊天内容或图片 base64，只记录原因标签、字节数与耗时。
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

        /** 凭据节点探测最多访问节点数，防止超大页面无限遍历；触顶时正常早退不抛异常 */
        private const val CREDENTIAL_SCAN_MAX_NODES = 600

        /** 下采样后截图长边上限（匹配 PrivateMediaStore 聊天图规格，消除 2K/4K 屏双解码峰值与超 4MB 失败） */
        private const val SCREENSHOT_MAX_LONG_EDGE_PX = 1280

        /** JPEG 主压缩质量；若极端高分画面仍超过 3.5MB 则逐档压缩以稳定落在 4MB 聊天图上限内 */
        private const val SCREENSHOT_JPEG_QUALITY_PRIMARY = 82
        private val SCREENSHOT_JPEG_QUALITY_FALLBACKS = intArrayOf(72, 62, 52)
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
         * 若按需截屏无障碍服务仍在运行，调用 [disableSelf] 真正停用服务；未存活时返回 false。
         */
        fun disableServiceIfRunning(): Boolean {
            val svc = instance ?: return false
            isRunning = false
            instance = null
            svc.disableSelf()
            return true
        }

        private fun isEditableInputNode(className: String?): Boolean {
            val cn = className?.lowercase().orEmpty()
            return cn.contains("edittext") || cn.contains("textfield")
        }

        /**
         * 仅将明确的密码类 `inputType` 变体识别为密码输入，严禁把普通 `TYPE_CLASS_NUMBER` 当作密码框
         * （否则微信发红包、转账、搜索等普通数字输入框会被 100% 误杀）。
         */
        private fun isPasswordInputType(inputType: Int): Boolean {
            if (inputType == InputType.TYPE_NULL) return false
            val inputClass = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputClass) {
                InputType.TYPE_CLASS_NUMBER ->
                    variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                InputType.TYPE_CLASS_TEXT ->
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else -> false
            }
        }

        /**
         * 有界 BFS 检查活动窗口子树中是否存在密码或验证码输入节点。
         * 仅读取 `isPassword`、`className`、`hintText`、`contentDescription` 与 `inputType`，绝不读取节点正文；
         * 仅在 API < 33 上回收自身通过 `getChild(i)` 获取的子节点，不触碰系统持有的 [root]。
         */
        internal fun credentialNodeFlagsIn(root: AccessibilityNodeInfo?): CredentialNodeFlags {
            if (root == null) return CredentialNodeFlags(hasPassword = false, hasVerificationCode = false)
            val shouldRecycleChildren = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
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
                        val isPasswordInput = isPasswordInputType(inputType)
                        if (CapturePolicy.looksLikeCredentialNode(
                                className = className,
                                isPassword = node.isPassword,
                                textHintsPasswordInputType = isPasswordInput
                            )
                        ) {
                            return CredentialNodeFlags(hasPassword = true, hasVerificationCode = false)
                        }
                        val rawHint = if (isEditableInputNode(className)) {
                            node.hintText?.toString()
                        } else {
                            null
                        }
                        val hintCandidates = listOfNotNull(
                            rawHint,
                            node.contentDescription?.toString()
                        )
                        if (hintCandidates.any { hint ->
                                CapturePolicy.looksLikeVerificationCodeHint(
                                    className = className,
                                    hintText = hint
                                )
                            }
                        ) {
                            return CredentialNodeFlags(hasPassword = false, hasVerificationCode = true)
                        }
                        for (i in 0 until node.childCount) {
                            node.getChild(i)?.let { queue.add(it) }
                        }
                    } finally {
                        if (shouldRecycleChildren && node !== root) node.recycle()
                    }
                }
                return CredentialNodeFlags(hasPassword = false, hasVerificationCode = false)
            } finally {
                while (queue.isNotEmpty()) {
                    val node = queue.removeFirst()
                    if (shouldRecycleChildren && node !== root) node.recycle()
                }
            }
        }
    }

    private val securePrefs: SettingsStorePort by inject()
    private val privateMediaStore: PrivateMediaStorePort by inject()

    private val captureInFlight = AtomicBoolean(false)

    /** 最近一次发起 OS 截屏请求的 uptime 毫秒（含失败/取消路径，防止连点撞穿系统 1000ms 频控） */
    private val lastCaptureAttemptUptimeMs = AtomicLong(0L)

    override fun onServiceConnected() {
        super.onServiceConnected()
        // 系统层显式清零事件订阅：平时零事件投递，绝不触发 onAccessibilityEvent；
        // 同时显式保留 FLAG_RETRIEVE_INTERACTIVE_WINDOWS，适配 Android 11–13 回写 serviceInfo 不丢多窗能力。
        serviceInfo = (serviceInfo ?: AccessibilityServiceInfo()).apply {
            eventTypes = 0
            notificationTimeout = 0L
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        instance = this
        isRunning = true
        L.init(this)
        L.w("CopyCaptureService connected v5 (on-demand screenshot, eventTypes=0)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 彻底空实现：不读取 event、不写日志、不触碰节点，保持零后台事件处理。
    }

    override fun onInterrupt() {
        L.w("CopyCaptureService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isRunning = false
        instance = null
        L.w("CopyCaptureService unbound")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isRunning = false
        instance = null
        super.onDestroy()
    }

    /**
     * 按需主动截屏唯一入口：窗口检查、节点扫描与 `takeScreenshot()` 100% 仅在此处触发。
     */
    suspend fun takeScreenshotNow(): ScreenshotCaptureResult = takeScreenshotNow(
        settings = securePrefs,
        mediaStore = privateMediaStore
    )

    /** 兼容 [com.lovebrain.app.service.AndroidScreenshotCapturePort] 既有调用名。 */
    suspend fun captureScreenshot(): ScreenshotCaptureResult = takeScreenshotNow()

    internal suspend fun captureScreenshot(
        settings: SettingsStorePort,
        mediaStore: PrivateMediaStorePort,
        apiLevel: Int = Build.VERSION.SDK_INT,
        clock: () -> Long = { SystemClock.uptimeMillis() },
        platformCapture: (suspend () -> RawScreenshotOutcome)? = null
    ): ScreenshotCaptureResult = takeScreenshotNow(
        settings = settings,
        mediaStore = mediaStore,
        apiLevel = apiLevel,
        clock = clock,
        platformCapture = platformCapture
    )

    internal suspend fun takeScreenshotNow(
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
            return deny(CapturePolicy.REASON_RATE_LIMITED, clock, cooldownRemainingMs = remainingMs)
        }

        currentCoroutineContext().ensureActive()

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
                return deny(CapturePolicy.REASON_RATE_LIMITED, clock, cooldownRemainingMs = recheckRemainingMs)
            }
            val startMs = clock()
            val rawOutcome = platformCapture?.invoke() ?: run {
                // 发起 OS takeScreenshot() 前即记录冷却时间戳（失败/取消亦计入），
                // CAS 避免拒绝路径顺延已有冷却窗口
                recordCaptureAttemptUptime(attemptNowMs)
                takeScreenshotViaOsApi(startMs)
            }
            when (rawOutcome) {
                is RawScreenshotOutcome.Error -> {
                    val errorNowMs = clock()
                    if (rawOutcome.reason == CapturePolicy.REASON_RATE_LIMITED) {
                        // 系统返回 ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT 时顺延本地冷却戳，
                        // 防止用户连点继续撞穿系统 1000ms takeScreenshot 频控。
                        val deferredMs = recordCaptureAttemptUptime(errorNowMs)
                        recordCaptureReject(rawOutcome.reason, errorNowMs)
                        ScreenshotCaptureResult.Failure(
                            reason = rawOutcome.reason,
                            userMessage = rawOutcome.userMessage,
                            cooldownRemainingMs = deferredMs
                        )
                    } else {
                        recordCaptureReject(rawOutcome.reason, errorNowMs)
                        ScreenshotCaptureResult.Failure(
                            reason = rawOutcome.reason,
                            userMessage = rawOutcome.userMessage
                        )
                    }
                }
                is RawScreenshotOutcome.EncodedJpeg -> {
                    currentCoroutineContext().ensureActive()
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
                    ScreenshotCaptureResult.Success(mediaKey = mediaKey)
                }
            }
        } finally {
            captureInFlight.set(false)
        }
    }

    private fun recordCaptureAttemptUptime(attemptMs: Long): Long {
        var deferredRemainingMs = 0L
        while (true) {
            val prev = lastCaptureAttemptUptimeMs.get()
            val next = if (prev > 0L && attemptMs < prev) 0L else attemptMs.coerceAtLeast(1L)
            if (lastCaptureAttemptUptimeMs.compareAndSet(prev, next)) {
                if (next > 0L) {
                    deferredRemainingMs = CapturePolicy.rateLimitRemainingMs(
                        nowMs = attemptMs,
                        lastCaptureAttemptAtMs = next
                    )
                }
                break
            }
        }
        return deferredRemainingMs
    }

    private fun deny(
        reason: String,
        clock: () -> Long,
        cooldownRemainingMs: Long = 0L
    ): ScreenshotCaptureResult.Failure {
        recordCaptureReject(reason, clock())
        return ScreenshotCaptureResult.Failure(
            reason = reason,
            userMessage = CapturePolicy.denyReasonToUserMessage(reason),
            cooldownRemainingMs = cooldownRemainingMs
        )
    }

    /**
     * 截屏前检查当前活动窗口：优先从 [AccessibilityWindowInfo.TYPE_APPLICATION] 活动窗识别前台应用
     * （排除软键盘 `TYPE_INPUT_METHOD`、无障碍/悬浮窗 `TYPE_ACCESSIBILITY_OVERLAY` 与系统窗 `TYPE_SYSTEM`），
     * 再校验非空包名与 [CapturePolicy.decide]。无法识别前台窗口时 fail-closed 拒绝，绝不放行未知页面。
     */
    private fun inspectActiveWindowDenyReason(): String? {
        val activeWindow = findActiveApplicationWindow()
        if (activeWindow != null) {
            return try {
                inspectWindowRootDenyReason(activeWindow.root)
            } finally {
                activeWindow.recycle()
            }
        }
        // Android 11–13 若系统尚未投递首个交互窗事件导致 windows 为空，回退 rootInActiveWindow（不读 IME 窗口）
        return inspectWindowRootDenyReason(rootInActiveWindow)
    }

    private fun inspectWindowRootDenyReason(root: AccessibilityNodeInfo?): String? {
        if (root == null) {
            return CapturePolicy.REASON_NO_SOURCE_PACKAGE
        }
        return try {
            val pkg = root.packageName?.toString()?.trim().orEmpty()
            val preDecision = CapturePolicy.decide(
                CapturePolicy.Observation(
                    sourcePackage = pkg,
                    ownPackage = packageName
                )
            )
            if (preDecision is CapturePolicy.Decision.Deny) {
                return preDecision.reason
            }
            val credentialFlags = credentialNodeFlagsIn(root)
            val finalDecision = CapturePolicy.decide(
                CapturePolicy.Observation(
                    sourcePackage = pkg,
                    ownPackage = packageName,
                    hasPasswordNode = credentialFlags.hasPassword,
                    hasVerificationCodeNode = credentialFlags.hasVerificationCode
                )
            )
            (finalDecision as? CapturePolicy.Decision.Deny)?.reason
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                root.recycle()
            }
        }
    }

    /**
     * 在所有交互窗口中定位前台应用窗口（`TYPE_APPLICATION`），显式排除输入法与悬浮窗，
     * 避免微信等聊天应用弹出软键盘时误抓输入法窗口。调用方负责回收返回的窗口对象。
     */
    private fun findActiveApplicationWindow(): AccessibilityWindowInfo? {
        val snapshot = try {
            windows
        } catch (_: Exception) {
            null
        } ?: return null
        if (snapshot.isEmpty()) return null

        var activeApp: AccessibilityWindowInfo? = null
        var topFocusedApp: AccessibilityWindowInfo? = null
        var topFocusedAppLayer = Int.MIN_VALUE
        var anyActiveWindow: AccessibilityWindowInfo? = null
        try {
            for (window in snapshot) {
                if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    if (window.isActive) {
                        if (activeApp == null) {
                            activeApp = window
                            continue
                        }
                    } else if (window.isFocused) {
                        val layer = window.layer
                        if (topFocusedApp == null || layer > topFocusedAppLayer) {
                            topFocusedApp?.recycle()
                            topFocusedApp = window
                            topFocusedAppLayer = layer
                            continue
                        }
                    }
                } else if (window.isActive && anyActiveWindow == null) {
                    anyActiveWindow = window
                    continue
                }
                window.recycle()
            }
            if (activeApp != null) {
                topFocusedApp?.recycle()
                anyActiveWindow?.recycle()
                return activeApp
            }
            if (topFocusedApp != null) {
                anyActiveWindow?.recycle()
                return topFocusedApp
            }
            // 无任何 TYPE_APPLICATION 窗口时，仅返回非输入法/非悬浮窗的活动窗口供上层按系统/自身策略拒绝
            return if (anyActiveWindow != null && !isIgnoredNonAppWindowType(anyActiveWindow.type)) {
                anyActiveWindow
            } else {
                anyActiveWindow?.recycle()
                null
            }
        } catch (t: Throwable) {
            activeApp?.recycle()
            topFocusedApp?.recycle()
            anyActiveWindow?.recycle()
            throw t
        }
    }

    private fun isIgnoredNonAppWindowType(windowType: Int): Boolean =
        windowType == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY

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
                    override fun onSuccess(result: ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        val colorSpace = result.colorSpace
                        // 超时或外部取消竞态下若 onSuccess 仍送达，交由同一次恢复的 onCancellation 统一关闭避免双关
                        cont.resume(
                            OsScreenshotCallbackResult.Captured(buffer, colorSpace)
                        ) { _ ->
                            runCatching { buffer.close() }
                        }
                    }

                    override fun onFailure(error: Int) {
                        val reason = mapScreenshotErrorCodeToReason(error)
                        val result = OsScreenshotCallbackResult.Error(
                            reason = reason,
                            userMessage = mapScreenshotErrorCodeToMessage(error, reason)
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

        return try {
            when (callbackResult) {
                is OsScreenshotCallbackResult.Error -> RawScreenshotOutcome.Error(
                    reason = callbackResult.reason,
                    userMessage = callbackResult.userMessage
                )
                is OsScreenshotCallbackResult.Captured -> withContext(Dispatchers.Default) {
                    val job = currentCoroutineContext()
                    convertHardwareBufferToJpeg(
                        hardwareBuffer = callbackResult.hardwareBuffer,
                        colorSpace = callbackResult.colorSpace,
                        isCancelled = { !job.isActive }
                    )
                }
            }
        } catch (t: Throwable) {
            // 若 withTimeoutOrNull 已返回 Captured，但切入 Dispatchers.Default 前协程被取消或抛出异常，
            // convertHardwareBufferToJpeg 的 finally 尚未接管所有权，必须立刻关闭以防原生 HardwareBuffer 泄漏。
            if (callbackResult is OsScreenshotCallbackResult.Captured) {
                runCatching { callbackResult.hardwareBuffer.close() }
            }
            throw t
        }
    }

    /**
     * 在后台线程安全拷贝 [HardwareBuffer] 至软件位图，若长边超过 [SCREENSHOT_MAX_LONG_EDGE_PX]（1280px）
     * 直接就地按比例单次下采样并立刻回收原大图，再以 JPEG quality=82 编码，消除 2K/4K 屏高内存峰值与超 4MB 失败；
     * 绝不阻塞主线程悬浮窗恢复；编码前校验协程取消态防写孤儿字节；无论成败、取消或线程中断，
     * 均在 `finally` 中回收全部位图并关闭缓冲。
     */
    private fun convertHardwareBufferToJpeg(
        hardwareBuffer: HardwareBuffer,
        colorSpace: ColorSpace,
        isCancelled: () -> Boolean
    ): RawScreenshotOutcome {
        var hardwareBitmap: Bitmap? = null
        var ownedBitmap: Bitmap? = null
        var bufferClosed = false
        return try {
            if (isCancelled()) {
                throw CancellationException("Screenshot cancelled before buffer wrap")
            }
            val wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
            hardwareBitmap = wrapped
            val copied = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
            ownedBitmap = copied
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

            val prepared = downscaleSoftwareBitmapIfNeeded(copied)
            ownedBitmap = prepared
            if (prepared !== copied) {
                runCatching { copied.recycle() }
            }

            if (isCancelled()) {
                throw CancellationException("Screenshot cancelled before JPEG encode")
            }

            when (val encoded = encodeSoftwareBitmapToJpeg(prepared, isCancelled)) {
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
            runCatching { ownedBitmap?.recycle() }
            runCatching { hardwareBitmap?.recycle() }
            if (!bufferClosed) {
                runCatching { hardwareBuffer.close() }
            }
        }
    }

    /** 若软件位图长边 > [SCREENSHOT_MAX_LONG_EDGE_PX]，按比例下采样至 <= 1280px 并返回新图（由调用方回收原图）。 */
    private fun downscaleSoftwareBitmapIfNeeded(source: Bitmap): Bitmap {
        val longEdge = maxOf(source.width, source.height)
        if (longEdge <= SCREENSHOT_MAX_LONG_EDGE_PX) return source
        val scale = SCREENSHOT_MAX_LONG_EDGE_PX.toDouble() / longEdge.toDouble()
        val targetWidth = (source.width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    private fun encodeSoftwareBitmapToJpeg(
        bitmap: Bitmap,
        isCancelled: () -> Boolean
    ): RawJpegResult {
        if (isCancelled()) {
            throw CancellationException("Screenshot cancelled before primary JPEG encode")
        }
        val primary = compressJpeg(bitmap, SCREENSHOT_JPEG_QUALITY_PRIMARY)
        if (primary.isNotEmpty() && primary.size <= SCREENSHOT_SAFE_MAX_BYTES) {
            return RawJpegResult.Encoded(primary)
        }
        var encoded = primary
        for (quality in SCREENSHOT_JPEG_QUALITY_FALLBACKS) {
            if (isCancelled()) {
                throw CancellationException("Screenshot cancelled during JPEG fallback encode")
            }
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

    private fun mapScreenshotErrorCodeToMessage(error: Int, reason: String): String = when (error) {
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
}
