package com.lovebrain.app.ui.knowledge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 补充互动语音的文件命名规则：每次写入一个唯一名。
 *
 * Why 必须是**单段扁平名**：[Context.openFileOutput]、[Context.openFileInput] 与 [Context.deleteFile]
 * 只接受不含路径分隔符的名字，带 `/` 会直接抛 `IllegalArgumentException`。
 *
 * Why 不按「人物 + 互动」定名：编辑已有互动时重录或换音频，会直接覆盖库里正被引用的那份——
 * 用户录完点取消，引用还在，内容却已经被换掉。唯一名让草稿文件与已持久文件互不相干，
 * 保存成功后成为引用的只是最终那一份，其余的按引用关系清掉。
 *
 * Why 用 `lb_audio_` 前缀：前缀即归属。任务 E 的私有媒体存储落地后按前缀就能识别并接管这批文件，
 * 不必知道它们属于哪个人物；本层的清理也只凭前缀判断「是不是自己写的」。
 */
object SupplementAudioFiles {
    /** 本层写入的语音文件统一前缀（任务 E 的孤儿清理以此为识别依据）。 */
    const val PREFIX: String = "lb_audio_"

    /** 录音（AAC in MP4）的文件名。 */
    fun newRecordedName(): String = "$PREFIX${UUID.randomUUID()}.m4a"

    /** 上传的音频：扩展名跟随来源 MIME；回放端只认 fd 不认扩展名。 */
    fun newUploadedName(extension: String): String = "$PREFIX${UUID.randomUUID()}.$extension"
}

/** 允许上传的音频 MIME 与对应扩展名；表驱动，新增格式只加一行。 */
val ACCEPTED_AUDIO_MIME: Map<String, String> = mapOf(
    "audio/mpeg" to "mp3",
    "audio/mp4" to "m4a",
    "audio/x-m4a" to "m4a",
    "audio/aac" to "aac",
    "audio/wav" to "wav",
    "audio/x-wav" to "wav",
    "audio/webm" to "webm",
    "audio/ogg" to "ogg",
    "audio/3gpp" to "3gpp"
)

/** 录音（AAC in MP4）落盘后的 MIME。 */
const val RECORDED_AUDIO_MIME: String = "audio/mp4"

/** 单条语音上限：60 秒 64kbps AAC 约 480 KB，留足余量同时挡住误选的超大文件。 */
const val AUDIO_MAX_BYTES: Long = 2_900_000L

/** 录音时长上限（毫秒）。 */
const val RECORD_MAX_MILLIS: Int = 60_000

/** 语音相关的失败原因；作为异常抛出，调用方转成面向用户的内联提示。 */
sealed class AudioFailure(override val message: String) : Exception(message) {
    data object PermissionDenied : AudioFailure("未获得麦克风权限，可以继续用文字记录，或选择已有录音。")
    data object TooLarge : AudioFailure("录音需小于 2.9 MB，请缩短录音或选择较小的文件。")
    data object UnsupportedType : AudioFailure("不支持此录音格式，请选择 MP3、M4A、WAV 或 WebM。")
    data object RecordingFailed : AudioFailure("录音失败，请重试，或选择已有录音。")
}

/** 把上传音频的 MIME 归一到扩展名；不在白名单返回 null。 */
fun audioExtensionFor(mime: String?): String? =
    mime?.substringBefore(';')?.trim()?.lowercase()?.let { ACCEPTED_AUDIO_MIME[it] }

/** 录音会话结束的原因。 */
sealed interface RecordingOutcome {
    /** 录音文件已完整落盘。 */
    data object Saved : RecordingOutcome
    data class Failed(val reason: AudioFailure) : RecordingOutcome
}

/**
 * 一段录音的会话：从 [start] 到 [stop]，期间独占麦克风并持有输出流。
 *
 * 单独成类是为了让「停录必释放、关会话必释放」这两条不变量能被直接断言，而不是散在 Composable 的各个回调里。
 *
 * 60 秒上限由 [MediaRecorder.setMaxDuration] 兜底：UI 的倒计时只是给用户看的进度，
 * 真正截止录音的是系统的 `OnInfoListener`，二者谁先到都经同一把 [stop] 落地，且只落一次。
 *
 * 目标文件在每次开录前由 [target] 指定：每次录音一个唯一文件名，编辑已有互动时重录不会覆盖库里那份。
 *
 * @param onFinished 在 [stop] 或 [abort] 之后**同步**回调一次；[abort] 不回调（那是丢弃，不是结果）。
 */
class RecordingSession(
    private val context: Context,
    private val onFinished: (RecordingOutcome) -> Unit
) {
    private var recorder: MediaRecorder? = null
    // 只持有「需要关闭的东西」：fd 在 start() 里局部取用，之后只需 close()
    private var stream: Closeable? = null
    private var fileName: String? = null

    /**
     * 是否正在录音。这是录音态的**唯一真源**，且可被 Compose 观察：
     * 界面上的「录音中」只能从这里读。若界面自己另存一个布尔值，配置变更重建后它会被恢复成 true，
     * 而新会话里其实没有录音——所有输入被锁死、点「结束录音」又空返回，抽屉就永久卡死。
     */
    var isRecording: Boolean by mutableStateOf(false)
        private set

    /**
     * 指定下一段录音写入的文件。
     *
     * @throws IllegalArgumentException 名字带路径分隔符：[Context.openFileOutput] 只接受单段扁平名，
     * 在这里先拦，比等系统在录音中途抛出来得干净
     */
    fun target(name: String) {
        check(recorder == null) { "录音进行中不能更换目标文件" }
        require(!name.contains('/')) { "录音文件名必须是单段扁平名：$name" }
        fileName = name
    }

    /**
     * 开始录音。
     *
     * @throws IOException 打开输出流失败
     * @throws RuntimeException `prepare`/`start` 失败（麦克风被占用、硬件不可用等），调用方转成 [AudioFailure.RecordingFailed]
     */
    fun start() {
        check(recorder == null) { "录音已在进行中" }
        val target = checkNotNull(fileName) { "开录前必须先指定目标文件" }
        val opened = context.openFileOutput(target, Context.MODE_PRIVATE)
        val next = newRecorder()
        try {
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioEncodingBitRate(64_000)
            next.setAudioSamplingRate(44_100)
            next.setMaxDuration(RECORD_MAX_MILLIS)
            next.setMaxFileSize(AUDIO_MAX_BYTES)
            next.setOutputFile(opened.fd)
            next.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                    what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
                ) {
                    stop()
                }
            }
            next.setOnErrorListener { _, _, _ -> stop(AudioFailure.RecordingFailed) }
            next.prepare()
            next.start()
        } catch (e: Exception) {
            // 还没进入录音态：本会话不产出文件，两样资源立即归零后把原异常抛给调用方
            next.release()
            opened.close()
            context.deleteFile(target)
            throw e
        }
        recorder = next
        stream = opened
        isRecording = true
    }

    /**
     * 结束录音并结算。[failure] 非空表示这段录音作废。
     *
     * 成功时保留文件；任何失败路径都删掉半成品，绝不把坏文件留给回放。
     */
    fun stop(failure: AudioFailure? = null) {
        val current = recorder ?: return
        finish(current, failure)
    }

    /** 丢弃这段录音（抽屉关闭、离开组合）：释放资源、删文件、不回调。 */
    fun abort() {
        val current = recorder ?: return
        finish(current, AudioFailure.RecordingFailed, notify = false)
    }

    private fun finish(current: MediaRecorder, failure: AudioFailure?, notify: Boolean = true) {
        val opened = stream
        // 开录后 fileName 必非空：start() 是唯一进入录音态的入口，而它以 checkNotNull 取到了目标名
        val name = checkNotNull(fileName) { "录音进行中却没有目标文件" }
        recorder = null
        stream = null
        fileName = null
        isRecording = false
        var reason: AudioFailure? = failure
        try {
            current.stop()
        } catch (e: IllegalStateException) {
            // 有效音频为零时 stop 抛异常：这不是取消，是一段空录音
            reason = AudioFailure.RecordingFailed
        } catch (e: RuntimeException) {
            reason = AudioFailure.RecordingFailed
        } finally {
            current.release()
            opened?.close()
        }
        if (!notify) {
            context.deleteFile(name)
            return
        }
        if (reason == null) {
            onFinished(RecordingOutcome.Saved)
        } else {
            context.deleteFile(name)
            onFinished(RecordingOutcome.Failed(reason))
        }
    }

    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
}

/** 是否已持有录音权限。 */
fun hasRecordAudioPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/**
 * 启动一次录音。失败一律转成 [AudioFailure.RecordingFailed] 交回，不向上抛——
 * 麦克风被占用、硬件不可用都是用户可恢复的状况，应当内联提示而不是让抽屉崩掉。
 */
fun startRecording(
    session: RecordingSession,
    onStarted: () -> Unit,
    onFailed: (AudioFailure) -> Unit
) {
    try {
        session.start()
        onStarted()
    } catch (e: RuntimeException) {
        onFailed(AudioFailure.RecordingFailed)
    } catch (e: IOException) {
        onFailed(AudioFailure.RecordingFailed)
    }
}

/**
 * 把系统选择器返回的一段音频拷成本应用的私有文件，返回 (文件名, MIME)。
 *
 * 裁定要求按流式拷贝并校验：MIME 白名单挡格式，[readBounded] 挡超大文件。
 * 任何一步失败都删掉刚建的文件，不留半成品。
 */
suspend fun importPickedAudio(context: Context, uri: Uri): Pair<String, String> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mime: String = resolver.getType(uri)?.substringBefore(';')?.trim()?.lowercase()
        ?: throw AudioFailure.UnsupportedType
    val extension = audioExtensionFor(mime) ?: throw AudioFailure.UnsupportedType
    val bytes = try {
        resolver.openInputStream(uri)?.use { readBounded(it, AUDIO_MAX_BYTES) }
    } catch (e: StreamTooLargeException) {
        throw AudioFailure.TooLarge
    } ?: throw AudioFailure.RecordingFailed

    val name = SupplementAudioFiles.newUploadedName(extension)
    try {
        context.openFileOutput(name, Context.MODE_PRIVATE).use { it.write(bytes) }
    } catch (e: CancellationException) {
        context.deleteFile(name)
        throw e
    } catch (e: IOException) {
        context.deleteFile(name)
        throw AudioFailure.RecordingFailed
    }
    name to mime
}
