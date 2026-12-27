package com.lovebrain.app.service

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.exifinterface.media.ExifInterface
import com.lovebrain.app.domain.backup.StreamTooLargeException
import com.lovebrain.app.domain.backup.readBounded
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** 悬浮窗相册选图回传给 [FloatingService] 的单次结果。 */
internal sealed interface ImagePickerResult {
    /** 已下采样并落盘至 `cacheDir` 的临时 JPEG 文件，由 [FloatingService] 消费并负责删除。 */
    data class Selected(val tempFilePath: String) : ImagePickerResult

    /** 用户主动取消选图（返回键 / 取消按钮），[FloatingService] 应静默恢复面板。 */
    data object Cancelled : ImagePickerResult

    /** 选图读取、解码、压缩、落盘或拉起异常，[FloatingService] 应恢复面板并展示错误提示。 */
    data class Failed(val message: String, val reason: String) : ImagePickerResult
}

/** 选图结果写入 cacheDir 临时 JPEG 文件的阶段结果。 */
internal sealed interface PickerStagingResult {
    data class Success(
        val file: File,
        val byteCount: Int,
        val width: Int,
        val height: Int
    ) : PickerStagingResult

    data class Failure(
        val reason: String,
        val userMessage: String
    ) : PickerStagingResult
}

/** [FloatingService] 消费 `cacheDir` 临时图片并落入私有媒体库的最终结果。 */
internal sealed interface PickerImportOutcome {
    data class Saved(val mediaKey: String) : PickerImportOutcome
    data class Failed(val reason: String, val userMessage: String) : PickerImportOutcome
}

/**
 * 进程内单次相册选图回调注册表。
 *
 * - 每个 `requestToken` 至多绑定一个回调，且在消费时原子摘除，避免重复回调或 Activity 泄漏；
 * - 经 `AtomicBoolean` 保证每条请求（成功 / 取消 / 失败 / 异常销毁 / 启动被回收）**恰好回调一次**；
 * - 进程被系统回收后冷启动残留的透明跳板 Activity 找不到对应 token 时不会误触任何状态。
 */
internal class PickerCallbackRegistry(
    private val clockMs: () -> Long = { SystemClock.uptimeMillis() }
) {
    private data class Entry(
        val createdAtMs: Long,
        val onLaunched: (() -> Unit)? = null,
        var launched: Boolean = false,
        val callback: (ImagePickerResult) -> Unit
    )

    private val lock = Any()
    private val pending = HashMap<String, Entry>()

    /**
     * 注册一次性选图回调。
     * @param onLaunched 跳板 Activity 成功进入 `onCreate` 时触发一次，用于解除拉起看门狗而不干扰用户正常选图耗时。
     * @return 返回基于 `AtomicBoolean` 的单次触发句柄；首次调用返回 `true`，后续调用与 [cancel] 均返回 `false`。
     */
    fun register(
        requestToken: String,
        onLaunched: (() -> Unit)? = null,
        callback: (ImagePickerResult) -> Unit
    ): (ImagePickerResult) -> Boolean {
        val token = requestToken.trim()
        require(token.isNotEmpty()) { "requestToken must not be blank" }
        val delivered = AtomicBoolean(false)
        val now = clockMs()
        synchronized(lock) {
            pruneExpiredLocked(now)
            pending[token] = Entry(createdAtMs = now, onLaunched = onLaunched, callback = callback)
        }
        return deliver@{ result: ImagePickerResult ->
            if (!delivered.compareAndSet(false, true)) {
                return@deliver false
            }
            val entry = synchronized(lock) {
                val removed = pending.remove(token)
                pruneExpiredLocked(clockMs())
                removed
            }
            if (entry != null) {
                entry.callback(result)
                true
            } else {
                false
            }
        }
    }

    /** 标记指定 token 的跳板 Activity 已成功拉起，至多触发一次 `onLaunched` 回调以取消拉起守护超时。 */
    fun markLaunched(requestToken: String?): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val onLaunched = synchronized(lock) {
            val entry = pending[token] ?: return false
            if (entry.launched) return false
            entry.launched = true
            entry.onLaunched
        }
        onLaunched?.invoke()
        return true
    }

    /** 主动撤销指定 token（如启动 Activity 失败或按返回键尚未进入选图即取消）。 */
    fun cancel(requestToken: String): Boolean {
        val token = requestToken.trim()
        if (token.isEmpty()) return false
        val entry = synchronized(lock) { pending.remove(token) } ?: return false
        entry.callback(ImagePickerResult.Cancelled)
        return true
    }

    /** 投递指定 token 的结果；若 token 已被消费、撤销或属于已回收的旧进程，返回 `false`。 */
    fun deliver(requestToken: String?, result: ImagePickerResult): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val entry = synchronized(lock) { pending.remove(token) } ?: return false
        entry.callback(result)
        return true
    }

    fun hasPending(requestToken: String?): Boolean {
        val token = requestToken?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            pending.containsKey(token)
        }
    }

    fun pendingCount(): Int {
        val now = clockMs()
        return synchronized(lock) {
            pruneExpiredLocked(now)
            pending.size
        }
    }

    internal fun clearForTest() {
        synchronized(lock) { pending.clear() }
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val expiredKeys = pending.entries
            .filter { (_, entry) ->
                entry.createdAtMs > 0L && nowMs - entry.createdAtMs > ENTRY_TTL_MS
            }
            .map { it.key }
        expiredKeys.forEach { pending.remove(it) }
    }

    companion object {
        private const val ENTRY_TTL_MS = 30L * 60_000L
    }
}

/**
 * 悬浮窗 Service 拉起系统相册选图的零侵入透明跳板 Activity。
 *
 * 设计约束：
 * - Manifest 声明 `exported="false"`、`taskAffinity=""`、`excludeFromRecents="true"` 与透明无标题主题，
 *   配合 [LAUNCH_FLAGS]（`FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_MULTIPLE_TASK`）独立成微任务，
 *   绝不把 LoveBrain 主任务栈顶到前台盖掉微信等宿主应用；
 * - 承接 [ActivityResultContracts.PickVisualMedia]（仅图片 [ActivityResultContracts.PickVisualMedia.ImageOnly]），
 *   在 Activity 生命周期内立即于 [Dispatchers.IO] 读取 `content://` Uri、按长边 `<= 1280px` 压缩为 JPEG
 *   落盘到 `applicationContext.cacheDir` 下的临时文件（`lb_picker_<uuid>.jpg`），再把**本地路径**回传给 Service，
 *   彻底规避临时 `content://` 跨生命周期授权失效导致的 `SecurityException`；
 * - 成功、取消、失败、启动被系统回收及异常销毁全部收口到同一个 `AtomicBoolean` 闸门，
 *   保证恰好回调一次且必调 `finish()`，让 [FloatingService] 100% 恢复悬浮窗显示。
 */
class FloatingImagePickerActivity : ComponentActivity() {

    private val delivered = AtomicBoolean(false)
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var requestToken: String? = null
    private var pickerLaunched = false

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        handlePickedUri(uri)
    }

    private val fallbackContentLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        handlePickedUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyNoTransitionOverride(overrideType = Activity.OVERRIDE_TRANSITION_OPEN)

        val token = intent?.getStringExtra(EXTRA_REQUEST_TOKEN)?.trim()?.takeIf { it.isNotEmpty() }
        if (token == null || !callbackRegistry.hasPending(token)) {
            L.w("image picker trampoline launched without pending token, finishing")
            delivered.set(true)
            finishSilently()
            return
        }
        requestToken = token

        if (savedInstanceState != null) {
            // 进程或 Activity 在相册界面期间被系统回收重建：原 Service 回调已失效，立刻静默退出
            L.w("image picker trampoline recreated after process death, finishing")
            deliverOnce(ImagePickerResult.Cancelled)
            finishSilently()
            return
        }
        callbackRegistry.markLaunched(token)
    }

    public override fun onResume() {
        super.onResume()
        val token = requestToken
        if (token == null || !callbackRegistry.hasPending(token)) {
            finishSilently()
            return
        }
        if (!pickerLaunched) {
            pickerLaunched = true
            launchSystemPhotoPicker()
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations && !delivered.get()) {
            deliverOnce(ImagePickerResult.Cancelled)
        }
        activityScope.cancel()
        super.onDestroy()
    }

    private fun launchSystemPhotoPicker() {
        try {
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (e: ActivityNotFoundException) {
            L.w("system photo picker unavailable, falling back to GetContent")
            try {
                fallbackContentLauncher.launch("image/*")
            } catch (fallbackError: Exception) {
                L.e("image picker fallback launch failed: ${fallbackError.javaClass.simpleName}")
                deliverOnce(
                    ImagePickerResult.Failed(
                        message = "无法打开系统相册，请重试。",
                        reason = "picker_launch_failed"
                    )
                )
                finishSilently()
            }
        } catch (e: Exception) {
            L.e("image picker launch failed: ${e.javaClass.simpleName}")
            deliverOnce(
                ImagePickerResult.Failed(
                    message = "无法打开系统相册，请重试。",
                    reason = "picker_launch_failed"
                )
            )
            finishSilently()
        }
    }

    internal fun handlePickedUri(uri: Uri?) {
        if (uri == null) {
            L.w("image picker cancelled by user")
            deliverOnce(ImagePickerResult.Cancelled)
            finishSilently()
            return
        }
        val cacheDir = applicationContext.cacheDir
        activityScope.launch {
            val result = try {
                stagePickedUri(applicationContext, uri, cacheDir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                L.w("image picker read denied: SecurityException")
                ImagePickerResult.Failed(
                    message = "没有权限读取所选图片，请重新选择。",
                    reason = "security_denied"
                )
            } catch (e: Exception) {
                L.e("image picker copy threw: ${e.javaClass.simpleName}")
                ImagePickerResult.Failed(
                    message = "图片读取失败，请重试。",
                    reason = "copy_exception"
                )
            }
            deliverStagedResult(
                result = result,
                tryDeliver = { pending ->
                    if (delivered.compareAndSet(false, true)) {
                        callbackRegistry.deliver(requestToken, pending)
                    } else {
                        false
                    }
                },
                deleteTempFile = { path ->
                    runCatching { File(path).delete() }
                }
            )
            finishSilently()
        }
    }

    private fun deliverOnce(result: ImagePickerResult) {
        if (delivered.compareAndSet(false, true)) {
            callbackRegistry.deliver(requestToken, result)
        }
    }

    private fun finishSilently() {
        finish()
        applyNoTransitionOverride(overrideType = Activity.OVERRIDE_TRANSITION_CLOSE)
    }

    @Suppress("DEPRECATION")
    private fun applyNoTransitionOverride(overrideType: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(overrideType, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_REQUEST_TOKEN = "com.lovebrain.app.extra.IMAGE_PICKER_TOKEN"

        /** 独立新任务启动，严禁压入主应用任务栈顶掉微信等宿主应用 */
        const val LAUNCH_FLAGS: Int =
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

        /** 选图落盘长边上限（与 CopyCaptureService / PrivateMediaStore 聊天图规格对齐） */
        const val PICKER_IMAGE_MAX_EDGE = 1280

        /** JPEG 主压缩质量与逐档降质兜底，确保输出稳定落在 4MB 聊天图上限内 */
        const val PICKER_JPEG_QUALITY_PRIMARY = 82
        val PICKER_JPEG_QUALITY_FALLBACKS = intArrayOf(72, 62, 52)

        /** 选图源文件允许的较宽上限（覆盖现代手机 12MP-50MP 相册原图），但仍有界防 OOM */
        const val PICKER_MAX_SOURCE_BYTES = 24L * 1024 * 1024

        /** 落盘与 Service 读取的严格上限（对齐 PrivateMediaFormat.CHAT_IMAGE_LIMIT = 4MB） */
        const val PICKER_MAX_OUTPUT_BYTES = PrivateMediaFormat.CHAT_IMAGE_LIMIT

        private const val EXIF_HEADER_BYTES = 64 * 1024
        private const val CACHE_FILE_PREFIX = "lb_picker_"
        private const val CACHE_FILE_SUFFIX = ".jpg"
        private val HEIF_STILL_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis")

        /** 进程内唯一单次回调注册表 */
        internal val callbackRegistry: PickerCallbackRegistry = PickerCallbackRegistry()

        internal data class LaunchIntentSpec(
            val action: String,
            val componentClassName: String,
            val flags: Int,
            val requestToken: String
        )

        internal const val ACTION_PICK_IMAGE = "com.lovebrain.app.action.FLOATING_IMAGE_PICKER"

        /**
         * 压缩选图并生成单次结果；切至 [Dispatchers.IO] 前采用惰性启动，
         * 便于纯 JVM 单测在不替换 [Dispatchers.IO] 的前提下精确同步 `onStop()` 等生命周期竞态。
         */
        internal suspend fun stagePickedUri(
            context: Context,
            uri: Uri,
            cacheDir: File,
            codec: PickerImageCodec = AndroidPickerImageCodec
        ): ImagePickerResult {
            val staged = withContext(Dispatchers.IO) {
                copyUriToCompressedCacheJpeg(
                    context = context,
                    uri = uri,
                    cacheDir = cacheDir,
                    codec = codec
                )
            }
            return when (staged) {
                is PickerStagingResult.Success -> {
                    L.w("image picker staged ok bytes=${staged.byteCount} size=${staged.width}x${staged.height}")
                    ImagePickerResult.Selected(staged.file.absolutePath)
                }
                is PickerStagingResult.Failure -> {
                    L.w("image picker stage failed: reason=${staged.reason}")
                    ImagePickerResult.Failed(
                        message = staged.userMessage,
                        reason = staged.reason
                    )
                }
            }
        }

        /**
         * 交付选图结果并在未成功交付时立即清理临时文件：
         * - 只要 `tryDeliver` 返回 `false`（例如 Service 已销毁、token 已撤销，或竞态下已被销毁回收），
         *   且结果为 [ImagePickerResult.Selected]，必须立即删除 `tempFilePath` 杜绝缓存残留。
         */
        internal fun deliverStagedResult(
            result: ImagePickerResult,
            tryDeliver: (ImagePickerResult) -> Boolean,
            deleteTempFile: (String) -> Unit = { path -> runCatching { File(path).delete() } }
        ): Boolean {
            val deliveredToService = tryDeliver(result)
            if (!deliveredToService && result is ImagePickerResult.Selected) {
                deleteTempFile(result.tempFilePath)
            }
            return deliveredToService
        }

        internal fun createLaunchIntentSpec(requestToken: String): LaunchIntentSpec {
            require(requestToken.isNotBlank()) { "requestToken must not be blank" }
            return LaunchIntentSpec(
                action = ACTION_PICK_IMAGE,
                componentClassName = FloatingImagePickerActivity::class.java.name,
                flags = LAUNCH_FLAGS,
                requestToken = requestToken
            )
        }

        /** 构造从 Service 拉起透明选图跳板的启动 Intent（必带 NEW_TASK | MULTIPLE_TASK）。 */
        fun buildLaunchIntent(context: Context, requestToken: String): Intent {
            val spec = createLaunchIntentSpec(requestToken)
            return Intent(spec.action)
                .setClass(context, FloatingImagePickerActivity::class.java)
                .addFlags(spec.flags)
                .putExtra(EXTRA_REQUEST_TOKEN, spec.requestToken)
        }

        /** 2 的幂次下采样倍率：保证解码后长边不超过 `maxEdge * 2` 且无除零。 */
        internal fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
            if (maxEdge <= 0 || width <= 0 || height <= 0) return 1
            val longEdge = maxOf(width, height)
            var sample = 1
            while (longEdge / sample > maxEdge * 2) sample *= 2
            return sample
        }

        /** 按长边上限等比计算目标尺寸（不放大，至少 1×1 像素）。 */
        internal fun computeScaledSize(width: Int, height: Int, maxEdge: Int): Pair<Int, Int> {
            if (width <= 0 || height <= 0 || maxEdge <= 0) return 1 to 1
            val longEdge = maxOf(width, height)
            if (longEdge <= maxEdge) return width to height
            val targetW = (width.toLong() * maxEdge / longEdge).toInt().coerceAtLeast(1)
            val targetH = (height.toLong() * maxEdge / longEdge).toInt().coerceAtLeast(1)
            return targetW to targetH
        }

        /** 构造 `cacheDir` 下的唯一临时 JPEG 文件名（`lb_picker_<uuid>.jpg`）。 */
        internal fun newTempCacheFile(cacheDir: File): File =
            File(cacheDir, "$CACHE_FILE_PREFIX${UUID.randomUUID()}$CACHE_FILE_SUFFIX")

        internal suspend fun copyUriToCompressedCacheJpeg(
            context: Context,
            uri: Uri,
            cacheDir: File = context.applicationContext.cacheDir,
            codec: PickerImageCodec = AndroidPickerImageCodec,
            maxLongEdge: Int = PICKER_IMAGE_MAX_EDGE,
            maxSourceBytes: Long = PICKER_MAX_SOURCE_BYTES,
            maxOutputBytes: Long = PICKER_MAX_OUTPUT_BYTES
        ): PickerStagingResult {
            val resolver = context.applicationContext.contentResolver
            val rawMime = try {
                resolver.getType(uri)
            } catch (e: SecurityException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (!PrivateMediaFormat.isSupportedAvatarMime(rawMime)) {
                return PickerStagingResult.Failure(
                    reason = "unsupported_mime",
                    userMessage = "仅支持选择图片文件，请重新选择。"
                )
            }
            val inputStream = try {
                resolver.openInputStream(uri)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                L.w("image picker openInputStream failed: ${e.javaClass.simpleName}")
                return PickerStagingResult.Failure(
                    reason = "open_failed",
                    userMessage = "无法读取所选图片，请重新选择。"
                )
            } ?: return PickerStagingResult.Failure(
                reason = "open_null",
                userMessage = "无法读取所选图片，请重新选择。"
            )

            return inputStream.use { stream ->
                stageStreamToCompressedJpeg(
                    inputStream = stream,
                    cacheDir = cacheDir,
                    rawMime = rawMime,
                    codec = codec,
                    maxLongEdge = maxLongEdge,
                    maxSourceBytes = maxSourceBytes,
                    maxOutputBytes = maxOutputBytes
                )
            }
        }

        internal suspend fun stageStreamToCompressedJpeg(
            inputStream: InputStream,
            cacheDir: File,
            rawMime: String? = null,
            codec: PickerImageCodec = AndroidPickerImageCodec,
            maxLongEdge: Int = PICKER_IMAGE_MAX_EDGE,
            maxSourceBytes: Long = PICKER_MAX_SOURCE_BYTES,
            maxOutputBytes: Long = PICKER_MAX_OUTPUT_BYTES
        ): PickerStagingResult {
            currentCoroutineContext().ensureActive()
            val sourceBytes = try {
                inputStream.use { readBounded(it, maxSourceBytes) }
            } catch (e: StreamTooLargeException) {
                return PickerStagingResult.Failure(
                    reason = "source_too_large",
                    userMessage = "图片文件过大，无法导入。"
                )
            } catch (e: IOException) {
                L.w("image picker stream read failed: ${e.javaClass.simpleName}")
                return PickerStagingResult.Failure(
                    reason = "read_failed",
                    userMessage = "图片读取失败，请重试。"
                )
            }

            if (sourceBytes.isEmpty()) {
                return PickerStagingResult.Failure(
                    reason = "empty_source",
                    userMessage = "无法读取所选图片，请重新选择。"
                )
            }

            val encoded = try {
                compressImageBytesToJpeg(
                    sourceBytes = sourceBytes,
                    rawMime = rawMime,
                    codec = codec,
                    maxLongEdge = maxLongEdge,
                    maxOutputBytes = maxOutputBytes
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: MediaImportException) {
                return PickerStagingResult.Failure(
                    reason = "invalid_image",
                    userMessage = e.message ?: "无法解析图片数据，请重新选择。"
                )
            } catch (e: IOException) {
                L.w("image picker compress failed: ${e.javaClass.simpleName}")
                return PickerStagingResult.Failure(
                    reason = "compress_failed",
                    userMessage = "图片压缩失败，请重试。"
                )
            }
            currentCoroutineContext().ensureActive()

            if (!cacheDir.isDirectory && !cacheDir.mkdirs() && !cacheDir.isDirectory) {
                return PickerStagingResult.Failure(
                    reason = "cache_dir_failed",
                    userMessage = "无法创建图片缓存目录，请重试。"
                )
            }

            val tempFile = newTempCacheFile(cacheDir)
            var completed = false
            try {
                FileOutputStream(tempFile).use { out ->
                    out.write(encoded.jpegBytes)
                    out.flush()
                }
                currentCoroutineContext().ensureActive()
                if (tempFile.length() !in 1..maxOutputBytes) {
                    return PickerStagingResult.Failure(
                        reason = "output_size_invalid",
                        userMessage = "图片压缩后大小超出限制，请重新选择。"
                    )
                }
                completed = true
                return PickerStagingResult.Success(
                    file = tempFile,
                    byteCount = encoded.jpegBytes.size,
                    width = encoded.width,
                    height = encoded.height
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                L.w("image picker cache write failed: ${e.javaClass.simpleName}")
                return PickerStagingResult.Failure(
                    reason = "write_failed",
                    userMessage = "图片缓存写入失败，请重试。"
                )
            } finally {
                if (!completed && tempFile.exists()) {
                    runCatching { tempFile.delete() }
                }
            }
        }

        internal suspend fun compressImageBytesToJpeg(
            sourceBytes: ByteArray,
            rawMime: String? = null,
            codec: PickerImageCodec = AndroidPickerImageCodec,
            maxLongEdge: Int = PICKER_IMAGE_MAX_EDGE,
            maxOutputBytes: Long = PICKER_MAX_OUTPUT_BYTES
        ): EncodedPickerJpeg {
            currentCoroutineContext().ensureActive()
            if (sourceBytes.isEmpty()) {
                throw MediaImportException("图片数据为空，无法保存。")
            }
            val headerSize = minOf(sourceBytes.size, EXIF_HEADER_BYTES)
            val bounds = codec.probeBounds(sourceBytes)
                ?: throw MediaImportException("无法解析图片数据，请重新选择。")
            if (bounds.width <= 0 || bounds.height <= 0) {
                throw MediaImportException("无法解析图片数据，请重新选择。")
            }
            val sample = computeInSampleSize(bounds.width, bounds.height, maxLongEdge)
            var owned = codec.decodeSampled(sourceBytes, sample)
                ?: throw MediaImportException("图片解码失败，请重新选择。")
            try {
                val longEdge = maxOf(owned.width, owned.height)
                if (longEdge > maxLongEdge) {
                    val (targetW, targetH) = computeScaledSize(owned.width, owned.height, maxLongEdge)
                    val scaled = codec.scaleBitmap(owned, targetW, targetH)
                    if (scaled !== owned) {
                        owned.recycle()
                        owned = scaled
                    }
                }
                val rotation = readExifOrientationDegrees(
                    header = sourceBytes,
                    headerSize = headerSize,
                    rawMime = rawMime,
                    width = bounds.width,
                    height = bounds.height
                )
                if (rotation != 0) {
                    val previous = owned
                    owned = codec.rotateBitmap(previous, rotation)
                    if (owned !== previous) previous.recycle()
                }
                if (owned.config == Bitmap.Config.HARDWARE) {
                    val software = codec.copyToSoftware(owned)
                    if (software != null) {
                        owned.recycle()
                        owned = software
                    }
                }
                currentCoroutineContext().ensureActive()
                val jpegBytes = encodeJpegWithFallback(owned, codec, maxOutputBytes)
                if (jpegBytes.isEmpty() || jpegBytes.size.toLong() > maxOutputBytes) {
                    throw MediaImportException("图片超过 4MB 大小限制，无法保存。")
                }
                return EncodedPickerJpeg(
                    jpegBytes = jpegBytes,
                    width = owned.width,
                    height = owned.height
                )
            } finally {
                owned.recycle()
            }
        }

        private suspend fun encodeJpegWithFallback(
            bitmap: Bitmap,
            codec: PickerImageCodec,
            maxOutputBytes: Long
        ): ByteArray {
            currentCoroutineContext().ensureActive()
            val primary = codec.compressJpeg(bitmap, PICKER_JPEG_QUALITY_PRIMARY)
            if (primary.isEmpty() || primary.size.toLong() <= maxOutputBytes) {
                return primary
            }
            var encoded = primary
            for (quality in PICKER_JPEG_QUALITY_FALLBACKS) {
                currentCoroutineContext().ensureActive()
                val candidate = codec.compressJpeg(bitmap, quality)
                if (candidate.isEmpty()) return ByteArray(0)
                encoded = candidate
                if (candidate.size.toLong() <= maxOutputBytes) {
                    return candidate
                }
            }
            return encoded
        }

        private fun readExifOrientationDegrees(
            header: ByteArray,
            headerSize: Int,
            rawMime: String?,
            width: Int,
            height: Int
        ): Int {
            val isHeif = PrivateMediaFormat.isHeifMime(rawMime) || hasHeifBrand(header, headerSize)
            val isJpeg = headerSize >= 2 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte()
            if (!isHeif && !isJpeg) return 0
            val fallback = if (isHeif && height > width) 90 else 0
            return try {
                val exif = ExifInterface(ByteArrayInputStream(header, 0, headerSize))
                val orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    ExifInterface.ORIENTATION_NORMAL -> 0
                    else -> fallback
                }
            } catch (_: IOException) {
                fallback
            }
        }

        private fun hasHeifBrand(header: ByteArray, size: Int): Boolean {
            if (size < 12) return false
            val isFtyp = header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
            if (!isFtyp) return false
            val major = String(header, 8, 4, Charsets.US_ASCII)
            if (major in HEIF_STILL_BRANDS) return true
            val boxSize = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int
            var offset = 16
            while (offset + 4 <= size && (boxSize <= 0 || offset < boxSize)) {
                val brand = String(header, offset, 4, Charsets.US_ASCII)
                if (brand in HEIF_STILL_BRANDS) return true
                offset += 4
            }
            return false
        }
    }
}

internal data class EncodedPickerJpeg(
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int
)

/** 选图解码、缩放、旋转与 JPEG 编解码抽象：生产走 Android BitmapFactory，单测可纯 JVM 覆写全链路。 */
internal interface PickerImageCodec {
    fun probeBounds(bytes: ByteArray): PickerImageDimensions?
    fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap?
    fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap
    fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap
    fun copyToSoftware(source: Bitmap): Bitmap?
    fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray
}

internal data class PickerImageDimensions(val width: Int, val height: Int)

private object AndroidPickerImageCodec : PickerImageCodec {
    override fun probeBounds(bytes: ByteArray): PickerImageDimensions? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return PickerImageDimensions(bounds.outWidth, bounds.outHeight)
    }

    override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    override fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap =
        Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)

    override fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    override fun copyToSoftware(source: Bitmap): Bitmap? =
        source.copy(Bitmap.Config.ARGB_8888, false)

    override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
            throw IOException("JPEG compress returned false")
        }
        return out.toByteArray()
    }
}

/**
 * [FloatingService] 消费跳板落盘的 `cacheDir` 临时图片文件：
 * 读取受限字节 → 交 [PrivateMediaStorePort.saveChatImageBytes] 落入私有目录 →
 * 无论成功、失败或取消，均在 `finally` 中删除临时缓存文件，绝不留垃圾缓存。
 */
internal suspend fun importStagedPickerFile(
    tempFilePath: String,
    cacheDir: File,
    mediaStore: PrivateMediaStorePort,
    maxBytes: Long = FloatingImagePickerActivity.PICKER_MAX_OUTPUT_BYTES,
    isCancelled: () -> Boolean = { false }
): PickerImportOutcome {
    val file = File(tempFilePath)
    val cacheCanonical = cacheDir.canonicalFile
    val targetCanonical = file.canonicalFile
    val insideCacheDir = targetCanonical.parentFile == cacheCanonical
    return try {
        if (isCancelled()) {
            throw CancellationException("Image picker import cancelled before read")
        }
        if (!insideCacheDir || !targetCanonical.isFile) {
            L.w("image picker temp file invalid or missing")
            return PickerImportOutcome.Failed(
                reason = "temp_missing",
                userMessage = "图片临时文件已失效，请重新选择。"
            )
        }
        val bytes = try {
            targetCanonical.inputStream().use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    if (isCancelled()) {
                        throw CancellationException("Image picker import cancelled during read")
                    }
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        L.w("image picker temp file exceeded size limit")
                        return PickerImportOutcome.Failed(
                            reason = "temp_too_large",
                            userMessage = "图片超过 4MB 大小限制，无法保存。"
                        )
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            L.w("image picker temp read failed: ${e.javaClass.simpleName}")
            return PickerImportOutcome.Failed(
                reason = "temp_read_failed",
                userMessage = "图片读取失败，请重试。"
            )
        }

        if (bytes.isEmpty()) {
            return PickerImportOutcome.Failed(
                reason = "temp_empty",
                userMessage = "图片数据为空，请重新选择。"
            )
        }

        val mediaKey = try {
            mediaStore.saveChatImageBytes(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MediaImportException) {
            L.w("image picker private store rejected: cause=${e.javaClass.simpleName}")
            return PickerImportOutcome.Failed(
                reason = "store_rejected",
                userMessage = e.message ?: "图片保存失败，请重试。"
            )
        } catch (e: IOException) {
            L.w("image picker private store io failed: ${e.javaClass.simpleName}")
            return PickerImportOutcome.Failed(
                reason = "store_io_failed",
                userMessage = "图片保存失败，请重试。"
            )
        } catch (e: Exception) {
            L.e("image picker private store threw: ${e.javaClass.simpleName}")
            return PickerImportOutcome.Failed(
                reason = "store_failed",
                userMessage = "图片保存失败，请重试。"
            )
        }

        PickerImportOutcome.Saved(mediaKey = mediaKey)
    } finally {
        if (insideCacheDir && targetCanonical.exists()) {
            runCatching { targetCanonical.delete() }
        }
    }
}
