package com.lovebrain.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.lovebrain.app.R
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 进程内单次 `MediaProjection` 截屏会话注册表。
 *
 * 合并了「取帧启动闸门（授权 Activity 启动 FGS 后等待悬浮窗瞬隐完成）」「结果回调（支持早到终态缓存）」
 * 与「撤销/取消联动（取消后立即拒绝落盘与迟到结果）」，保证每条请求恰好投递一次终态。
 *
 * 结果回调是显式**认领**契约 `(ScreenshotCaptureResult) -> Boolean`：返回 `true` 表示接收方确实接管了终态；
 * 返回 `false` 表示接收方已取消/超时/销毁、无法接管，[deliver] 据此返回 `false`，由投递方立刻回收已落盘的私密图片，
 * 不让任何一张图在「已交付但无人接收」的缝隙里变成孤儿。
 */
internal class MediaProjectionResultRegistry(
    private val clockMs: () -> Long = { SystemClock.uptimeMillis() }
) {
    private data class Entry(
        val createdAtMs: Long,
        val startGate: CompletableDeferred<Boolean> = CompletableDeferred(),
        var cancelled: Boolean = false,
        var callback: ((ScreenshotCaptureResult) -> Boolean)? = null,
        var earlyResult: ScreenshotCaptureResult? = null,
        var onCancel: (() -> Unit)? = null
    )

    private val lock = Any()
    private val pending = HashMap<String, Entry>()

    /** 在透明授权跳板拉起 FGS 前创建槽位；返回可等待的启动闸门。 */
    fun prepareSlot(requestToken: String): CompletableDeferred<Boolean> {
        val token = requestToken.trim()
        require(token.isNotEmpty()) { "requestToken must not be blank" }
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            val entry = Entry(createdAtMs = now)
            pending[token] = entry
            entry.startGate
        }
    }

    /**
     * 为已由 [prepareSlot] 建好的槽位挂载结果回调：
     * - 槽位已有早到终态（例如 `startForeground` 瞬时失败早于 [FloatingService] 接收 `Granted`）时立即回放并移除槽位；
     * - 槽位不存在或已被撤销时不做任何事（由调用方随后 [releaseStartGate] 返回 false 感知并兜底退出）。
     *
     * 早到终态只可能是 `Failure`（取帧尚未开始就失败），没有图片需要回收，因此回放时不校验认领结果。
     */
    fun register(
        requestToken: String,
        callback: (ScreenshotCaptureResult) -> Boolean
    ): Unit {
        val token = requestToken.trim()
        require(token.isNotEmpty()) { "requestToken must not be blank" }
        val earlyResult: ScreenshotCaptureResult?
        synchronized(lock) {
            pruneExpiredLocked(clockMs())
            val entry = pending[token]
            earlyResult = when {
                entry == null || entry.cancelled -> null
                entry.earlyResult != null -> {
                    pending.remove(token)
                    entry.earlyResult
                }
                else -> {
                    entry.callback = callback
                    null
                }
            }
        }
        if (earlyResult != null) {
            callback(earlyResult)
        }
    }

    /** 绑定服务侧取消动作（用于超时/销毁/收起时立刻取消在途任务）。若槽位已被撤销，返回 false 并立刻触发 [onCancel]。 */
    fun bindCancelHandler(requestToken: String, onCancel: () -> Unit): Boolean {
        val token = requestToken.trim()
        if (token.isEmpty()) return false
        val active = synchronized(lock) {
            pruneExpiredLocked(clockMs())
            val entry = pending[token] ?: return@synchronized false
            if (entry.cancelled) return@synchronized false
            entry.onCancel = onCancel
            true
        }
        if (!active) onCancel()
        return active
    }

    fun getStartGate(requestToken: String?): CompletableDeferred<Boolean>? {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return synchronized(lock) {
            pruneExpiredLocked(clockMs())
            val entry = pending[token] ?: return@synchronized null
            if (entry.cancelled) null else entry.startGate
        }
    }

    /** 释放取帧闸门（悬浮窗已瞬隐并等待系统框淡出完毕）。 */
    fun releaseStartGate(requestToken: String?): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val gate = synchronized(lock) {
            pruneExpiredLocked(clockMs())
            val entry = pending[token] ?: return@synchronized null
            if (entry.cancelled) null else entry.startGate
        } ?: return false
        return gate.complete(true)
    }

    fun isActive(requestToken: String?): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            val entry = pending[token]
            entry != null && !entry.cancelled
        }
    }

    /**
     * 投递终态结果。
     * - 若槽位已取消或不存在，返回 `false`（调用方据此清理刚落盘但无人接收的私密图片）；
     * - 若槽位存在且回调已挂载，由回调显式认领：返回 `true` 才算交付成功；返回 `false` 表示接收方已取消/超时/销毁，
     *   槽位同样移除（避免随后 [cancel] 再回调一次），且 [deliver] 返回 `false` 供投递方立刻回收孤儿图；
     * - 若槽位存在但回调尚未挂载（例如 `startForeground` 瞬时失败早于 `FloatingService` 接收 `Granted`），
     *   暂存为 `earlyResult` 并返回 `true`，等 [register] 挂载时立刻回放。
     */
    fun deliver(requestToken: String?, result: ScreenshotCaptureResult): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val callbackToInvoke: ((ScreenshotCaptureResult) -> Boolean)?
        var accepted: Boolean
        synchronized(lock) {
            pruneExpiredLocked(clockMs())
            val entry = pending[token]
            if (entry == null || entry.cancelled) {
                callbackToInvoke = null
                accepted = false
            } else if (entry.callback != null) {
                pending.remove(token)
                callbackToInvoke = entry.callback
                accepted = true
            } else if (entry.earlyResult == null) {
                entry.earlyResult = result
                entry.startGate.complete(false)
                callbackToInvoke = null
                accepted = true
            } else {
                callbackToInvoke = null
                accepted = false
            }
        }
        if (callbackToInvoke != null) {
            accepted = callbackToInvoke(result)
        }
        return accepted
    }

    /**
     * 取消并移除请求槽位；同步关闭启动闸门、触发服务侧取消回调，并向已挂载的结果回调投递取消失败。
     */
    fun cancel(requestToken: String): Boolean {
        val token = requestToken.trim()
        if (token.isEmpty()) return false
        val entry = synchronized(lock) {
            val removed = pending.remove(token) ?: return@synchronized null
            removed.cancelled = true
            removed
        } ?: return false
        entry.startGate.complete(false)
        entry.onCancel?.invoke()
        entry.callback?.invoke(
            ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        )
        return true
    }

    internal fun pendingCount(): Int {
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            pending.size
        }
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val expiredKeys = pending.entries
            .filter { (_, entry) ->
                entry.createdAtMs > 0L && nowMs - entry.createdAtMs > ENTRY_TTL_MS
            }
            .map { it.key }
        expiredKeys.forEach { key ->
            pending.remove(key)?.let { entry ->
                entry.cancelled = true
                entry.startGate.complete(false)
            }
        }
    }

    companion object {
        private const val ENTRY_TTL_MS = 2L * 60_000L
    }
}

/**
 * 短生命周期 `MediaProjection` 单次截屏前台服务（不保活、不常驻）。
 *
 * 合规约束：
 * - 透明授权跳板在仍可见时启动本服务，服务立即以 `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` 进入前台；
 * - 等悬浮窗瞬隐与系统框淡出后释放闸门，再调用 `getMediaProjection()` → `registerCallback()` → `createVirtualDisplay()`；
 * - 所有 `ImageReader` / `Image` / `plane.buffer` / `VirtualDisplay` / `MediaProjection` 关闭与回收动作
 *   严格串行运行在同一个 `HandlerThread`，彻底消除超时/取消竞态；
 * - 统一用 `latestStartId` 管理重叠启动后的收尾，确保拒绝重入或完成时均 `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf(latestStartId)`。
 */
class MediaProjectionCaptureService : Service() {

    private val privateMediaStore: PrivateMediaStorePort by inject()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val stateLock = Any()
    private var activeToken: String? = null
    private var activeJob: Job? = null
    private var latestStartId: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startMs = SystemClock.uptimeMillis()
        synchronized(stateLock) {
            latestStartId = startId
        }

        val token = intent?.getStringExtra(EXTRA_REQUEST_TOKEN)?.trim()?.takeIf { it.isNotEmpty() }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData = intent?.let(::extractResultData)

        // Android 10+ 要求任何 MediaProjection FGS 启动后必须立即调用 startForeground，失败时必须优雅回传并退出
        val foregroundOk = enterForegroundSafely()
        if (!foregroundOk) {
            if (token != null) {
                resultRegistry.deliver(
                    token,
                    ScreenshotCaptureResult.Failure(
                        reason = CapturePolicy.REASON_CAPTURE_FAILED,
                        userMessage = getString(R.string.media_projection_capture_start_failed)
                    )
                )
            }
            stopIfIdleOrLatest(startId)
            return START_NOT_STICKY
        }

        if (token == null || resultCode != Activity.RESULT_OK || resultData == null) {
            if (token != null) {
                resultRegistry.deliver(
                    token,
                    ScreenshotCaptureResult.Failure(
                        reason = CapturePolicy.REASON_CAPTURE_FAILED,
                        userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                    )
                )
            }
            stopIfIdleOrLatest(startId)
            return START_NOT_STICKY
        }

        if (!resultRegistry.isActive(token)) {
            L.w("media projection capture cancelled before service start")
            stopIfIdleOrLatest(startId)
            return START_NOT_STICKY
        }

        val alreadyBusy = synchronized(stateLock) {
            if (activeToken != null || activeJob?.isActive == true) {
                true
            } else {
                activeToken = token
                false
            }
        }
        if (alreadyBusy) {
            L.w("media projection capture already running, rejecting duplicate start")
            resultRegistry.deliver(
                token,
                ScreenshotCaptureResult.Failure(
                    reason = CapturePolicy.REASON_CAPTURE_IN_PROGRESS,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_IN_PROGRESS)
                )
            )
            // 不立即停掉正在运行的前台任务；latestStartId 已更新，待当前任务结束时一并 stopSelf(latestStartId)
            return START_NOT_STICKY
        }

        val job = serviceScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var outcome: ScreenshotCaptureResult? = ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
            try {
                val gate = resultRegistry.getStartGate(token)
                val ready = if (gate != null) {
                    withTimeoutOrNull(START_GATE_TIMEOUT_MS) { gate.await() } == true
                } else {
                    false
                }
                if (!ready) {
                    // 闸门超时/被撤销：显式结束槽位（关闭闸门、解除取消绑定、向接收方投递失败），
                    // 不留到后续 TTL 才清理；cancel 会回调本 job 的 onCancel 自取消，故置 null 后直接返回
                    outcome = null
                    if (resultRegistry.isActive(token)) {
                        resultRegistry.cancel(token)
                    }
                    return@launch
                }
                if (!resultRegistry.isActive(token)) {
                    outcome = null
                    return@launch
                }
                outcome = runSingleFrameCapture(
                    token = token,
                    resultCode = resultCode,
                    resultData = resultData,
                    startMs = startMs
                )
            } catch (e: CancellationException) {
                outcome = null
                throw e
            } catch (e: Exception) {
                L.e("media projection capture threw (${e.javaClass.simpleName})")
                outcome = ScreenshotCaptureResult.Failure(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                )
            } finally {
                withContext(NonCancellable) {
                    if (outcome != null) {
                        val delivered = resultRegistry.deliver(token, outcome)
                        if (!delivered && outcome is ScreenshotCaptureResult.Success) {
                            runCatching {
                                privateMediaStore.discardUnreferenced(listOf(outcome.mediaKey))
                            }
                        }
                    }
                    val stopId = synchronized(stateLock) {
                        if (activeToken == token) {
                            activeToken = null
                            activeJob = null
                        }
                        if (activeJob == null) latestStartId else null
                    }
                    if (stopId != null) {
                        stopForegroundAndSelf(stopId)
                    }
                }
            }
        }
        synchronized(stateLock) {
            activeJob = job
        }
        resultRegistry.bindCancelHandler(token) {
            job.cancel()
        }
        job.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val pendingToken: String?
        val pendingJob: Job?
        synchronized(stateLock) {
            pendingToken = activeToken
            pendingJob = activeJob
            activeToken = null
            activeJob = null
        }
        pendingJob?.cancel()
        if (pendingToken != null) {
            resultRegistry.deliver(
                pendingToken,
                ScreenshotCaptureResult.Failure(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                )
            )
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun runSingleFrameCapture(
        token: String,
        resultCode: Int,
        resultData: Intent,
        startMs: Long
    ): ScreenshotCaptureResult? {
        if (!resultRegistry.isActive(token)) return null

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )

        val projection = try {
            manager.getMediaProjection(resultCode, resultData)
        } catch (e: SecurityException) {
            L.e("getMediaProjection denied (${e.javaClass.simpleName})")
            return ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = getString(R.string.media_projection_permission_denied)
            )
        } catch (e: IllegalStateException) {
            L.e("getMediaProjection illegal state (${e.javaClass.simpleName})")
            return ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        } ?: return ScreenshotCaptureResult.Failure(
            reason = CapturePolicy.REASON_CAPTURE_FAILED,
            userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
        )

        val metrics = readRealDisplayMetrics()
        val width = metrics.first
        val height = metrics.second
        val densityDpi = metrics.third
        if (width <= 0 || height <= 0 || densityDpi <= 0) {
            runCatching { projection.stop() }
            return ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        }
        // 按真实分辨率建 VirtualDisplay 会让 2K/4K 屏在 ImageReader(maxImages=2) 与 packed ByteArray 上
        // 瞬时占用约 70MB，OutOfMemoryError 逃逸出 HandlerThread 直接崩进程。让系统投影层按目标长边
        // 同比降采样，ImageReader / VirtualDisplay / packed 副本从源头一起缩小。
        val (captureWidth, captureHeight, captureDensityDpi) = fitCaptureSize(width, height, densityDpi)
        val frameBitmap = captureFirstFrameAndRelease(
            projection = projection,
            width = captureWidth,
            height = captureHeight,
            densityDpi = captureDensityDpi
        ) ?: return if (resultRegistry.isActive(token)) {
            ScreenshotCaptureResult.Failure(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        } else {
            null
        }

        // 取帧尺寸已在 fitCaptureSize 收敛到聊天图长边上限，这里不再二次下采样，直接编码
        val encodedBytes = try {
            withContext(Dispatchers.Default) {
                val job = currentCoroutineContext()
                if (!job.isActive || !resultRegistry.isActive(token)) {
                    throw CancellationException("MediaProjection screenshot cancelled before JPEG encode")
                }
                ScreenshotBitmapEncoder.encodeSoftwareBitmapToJpeg(frameBitmap) {
                    !job.isActive || !resultRegistry.isActive(token)
                }
            }
        } finally {
            runCatching { frameBitmap.recycle() }
        }

        return when (encodedBytes) {
            is ScreenshotBitmapEncoder.JpegResult.Failed -> ScreenshotCaptureResult.Failure(
                reason = encodedBytes.reason,
                userMessage = encodedBytes.userMessage
            )
            is ScreenshotBitmapEncoder.JpegResult.Encoded -> {
                val job = currentCoroutineContext()
                if (!job.isActive || !resultRegistry.isActive(token)) {
                    throw CancellationException("MediaProjection screenshot cancelled before media save")
                }
                // 图一旦落盘就由本变量认账：无论后续因取消/超时/销毁从哪一步退出，finally 都能凭它回收。
                // 赋值必须发生在 withContext(IO) 块**内部**——文件写完到切回主线程之间存在取消窗口，
                // 在块外赋值会因 CancellationException 直接跳过，拿不到 key 也就永远回收不了这张私密图。
                var savedMediaKey: String? = null
                // 正常返回 Success 时置 true：此后图片的所有权交给 onStartCommand 的 finally 按认领结果处置
                var handedOffToCaller = false
                try {
                    val mediaKey = withContext(Dispatchers.IO) {
                        privateMediaStore.saveChatImageBytes(encodedBytes.bytes).also { savedMediaKey = it }
                    }
                    if (!job.isActive || !resultRegistry.isActive(token)) {
                        throw CancellationException("MediaProjection screenshot cancelled after media save")
                    }
                    val elapsedMs = SystemClock.uptimeMillis() - startMs
                    L.w("media projection screenshot captured bytes=${encodedBytes.bytes.size} elapsedMs=$elapsedMs")
                    handedOffToCaller = true
                    ScreenshotCaptureResult.Success(mediaKey)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: MediaImportException) {
                    L.w("media projection screenshot save rejected (${e.javaClass.simpleName})")
                    ScreenshotCaptureResult.Failure(
                        reason = CapturePolicy.REASON_CAPTURE_FAILED,
                        userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                    )
                } catch (e: Exception) {
                    L.e("media projection screenshot save failed (${e.javaClass.simpleName})")
                    ScreenshotCaptureResult.Failure(
                        reason = CapturePolicy.REASON_CAPTURE_FAILED,
                        userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                    )
                } finally {
                    val orphanKey = savedMediaKey
                    if (orphanKey != null && !handedOffToCaller) {
                        withContext(NonCancellable) {
                            runCatching { privateMediaStore.discardUnreferenced(listOf(orphanKey)) }
                        }
                    }
                }
            }
        }
    }

    /**
     * 所有 `ImageReader` / `Image` / `plane.buffer` / `VirtualDisplay` / `MediaProjection` 生命周期
     * 均串行运行于同一个 [HandlerThread]；超时/取消后通过 `handler.post(cleanup)` 与 `handedOff` 原子交接，
     * 绝不会在像素拷贝过程中关闭 reader 或遗留未回收 Bitmap。
     */
    private suspend fun captureFirstFrameAndRelease(
        projection: MediaProjection,
        width: Int,
        height: Int,
        densityDpi: Int
    ): Bitmap? {
        val thread = HandlerThread("lb-mp-capture")
        thread.start()
        val handler = Handler(thread.looper)
        val frameResult = CompletableDeferred<Bitmap?>()
        val consumed = AtomicBoolean(false)
        val abandoned = AtomicBoolean(false)
        val handedOff = AtomicBoolean(false)
        val cleanedUp = CompletableDeferred<Unit>()
        var capturedBitmap: Bitmap? = null
        var imageReader: ImageReader? = null
        var virtualDisplay: VirtualDisplay? = null

        val projectionCallback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (!frameResult.isCompleted) {
                    frameResult.complete(null)
                }
            }
        }

        val cleanupOnHandler = Runnable {
            abandoned.set(true)
            runCatching { imageReader?.setOnImageAvailableListener(null, null) }
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { imageReader?.close() }
            imageReader = null
            runCatching { projection.unregisterCallback(projectionCallback) }
            runCatching { projection.stop() }
            val leftover = capturedBitmap
            if (leftover != null && handedOff.compareAndSet(false, true)) {
                runCatching { leftover.recycle() }
                capturedBitmap = null
            }
            if (!frameResult.isCompleted) {
                frameResult.complete(null)
            }
            cleanedUp.complete(Unit)
            runCatching { thread.quitSafely() }
        }

        return try {
            // Android 14+ (API 34+) 强制要求在 createVirtualDisplay 前先 registerCallback
            projection.registerCallback(projectionCallback, handler)
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ activeReader ->
                if (consumed.get() || abandoned.get()) {
                    runCatching { activeReader.acquireLatestImage()?.close() }
                    return@setOnImageAvailableListener
                }
                val image = try {
                    activeReader.acquireLatestImage()
                } catch (e: IllegalStateException) {
                    L.w("image reader acquire failed (${e.javaClass.simpleName})")
                    null
                } ?: return@setOnImageAvailableListener
                if (!consumed.compareAndSet(false, true)) {
                    image.close()
                    return@setOnImageAvailableListener
                }
                val bitmap = try {
                    val plane = image.planes.firstOrNull()
                    if (plane == null) {
                        null
                    } else {
                        ScreenshotBitmapEncoder.copyRgbaBufferToBitmap(
                            buffer = plane.buffer,
                            width = image.width,
                            height = image.height,
                            pixelStride = plane.pixelStride,
                            rowStride = plane.rowStride
                        )
                    }
                } catch (e: Exception) {
                    L.e("media projection frame copy failed (${e.javaClass.simpleName})")
                    null
                } finally {
                    image.close()
                }
                if (abandoned.get()) {
                    runCatching { bitmap?.recycle() }
                } else {
                    capturedBitmap = bitmap
                    frameResult.complete(bitmap)
                }
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "LoveBrainSingleShot",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
            if (virtualDisplay == null) {
                // 不会有任何帧到来，白等 5 秒只会拖慢失败回传
                L.w("media projection createVirtualDisplay returned null")
                return null
            }

            val bitmap = withTimeoutOrNull(CAPTURE_FRAME_TIMEOUT_MS) {
                frameResult.await()
            }
            if (bitmap == null) {
                L.w("media projection frame capture timed out or stopped")
                null
            } else if (handedOff.compareAndSet(false, true)) {
                bitmap
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.e("media projection virtual display failed (${e.javaClass.simpleName})")
            null
        } finally {
            withContext(NonCancellable) {
                val posted = runCatching { handler.post(cleanupOnHandler) }.getOrDefault(false)
                if (posted) {
                    withTimeoutOrNull(CLEANUP_WAIT_TIMEOUT_MS) {
                        cleanedUp.await()
                    }
                } else {
                    cleanupOnHandler.run()
                }
            }
        }
    }

    private fun readRealDisplayMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            ?: return Triple(0, 0, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            val densityDpi = resources.configuration.densityDpi
            Triple(bounds.width(), bounds.height(), densityDpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay?.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun enterForegroundSafely(): Boolean = try {
        ensureNotificationChannel()
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.media_projection_notification_text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (e: Exception) {
        L.e("media projection startForeground failed (${e.javaClass.simpleName})")
        false
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.media_projection_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.media_projection_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            enableLights(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopIfIdleOrLatest(fallbackStartId: Int) {
        val stopId = synchronized(stateLock) {
            resolveStopStartId(
                isActiveJobRunning = activeJob != null,
                latestStartId = latestStartId,
                fallbackStartId = fallbackStartId
            )
        }
        if (stopId != null) {
            stopForegroundAndSelf(stopId)
        }
    }

    private fun stopForegroundAndSelf(startId: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf(startId)
    }

    private fun extractResultData(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

    companion object {
        internal const val EXTRA_REQUEST_TOKEN = "extra_mp_capture_token"
        internal const val EXTRA_RESULT_CODE = "extra_mp_result_code"
        internal const val EXTRA_RESULT_DATA = "extra_mp_result_data"

        private const val CHANNEL_ID = "lb_single_shot_capture"
        private const val NOTIFICATION_ID = 0x4C42
        private const val START_GATE_TIMEOUT_MS = 5_000L
        private const val CAPTURE_FRAME_TIMEOUT_MS = 5_000L
        private const val CLEANUP_WAIT_TIMEOUT_MS = 1_500L

        internal val resultRegistry = MediaProjectionResultRegistry()

        internal fun cancelCapture(captureToken: String) {
            resultRegistry.cancel(captureToken)
        }

        /**
         * 决定本次 `onStartCommand` 提前退出时是否要 `stopSelf` 及用哪个 startId：
         * - 有在途取帧任务：返回 `null`（不打断正在跑的任务，由其结束时统一收尾）；
         * - 空闲：取 `maxOf(latestStartId, fallbackStartId)`，确保拒绝重入后的最新一次启动也能把服务收掉。
         */
        internal fun resolveStopStartId(
            isActiveJobRunning: Boolean,
            latestStartId: Int,
            fallbackStartId: Int
        ): Int? = if (isActiveJobRunning) null else maxOf(latestStartId, fallbackStartId)

        /**
         * 把真实屏幕尺寸同比收敛到 [ScreenshotBitmapEncoder.MAX_LONG_EDGE_PX]（与聊天图落盘规格一致）：
         * `scale = min(1, 目标长边 / 长边)`，宽高与 dpi 一律向上取整，保证长边恰好落在上限而不会因截断少 1px；
         * 长边本就不超上限时原样返回（scale = 1，不改像素）。
         */
        internal fun fitCaptureSize(width: Int, height: Int, densityDpi: Int): Triple<Int, Int, Int> {
            require(width > 0 && height > 0 && densityDpi > 0) { "display metrics must be positive" }
            val longEdge = maxOf(width, height)
            val maxEdge = ScreenshotBitmapEncoder.MAX_LONG_EDGE_PX
            if (longEdge <= maxEdge) return Triple(width, height, densityDpi)
            fun scaled(value: Int): Int {
                val numerator = value.toLong() * maxEdge
                val scaledValue = ((numerator + longEdge - 1L) / longEdge).toInt()
                return scaledValue.coerceIn(1, value)
            }
            return Triple(scaled(width), scaled(height), scaled(densityDpi))
        }

        internal fun buildStartIntent(
            context: Context,
            requestToken: String,
            resultCode: Int,
            resultData: Intent
        ): Intent = Intent(context, MediaProjectionCaptureService::class.java).apply {
            putExtra(EXTRA_REQUEST_TOKEN, requestToken)
            putExtra(EXTRA_RESULT_CODE, resultCode)
            putExtra(EXTRA_RESULT_DATA, resultData)
        }
    }
}
