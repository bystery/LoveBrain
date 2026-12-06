package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.Closeable
import java.io.IOException

/**
 * 补充互动语音的唯一文件命名规则：一名人物一条互动一个文件，互不覆盖。
 *
 * 存的是 `openFileOutput` 的相对名（不是绝对路径）——绝对路径随安装位置变，
 * 且 `ui/` 禁引 `java.io.File`，读取时一律经 [Context.openFileInput] 按名取。
 */
object SupplementAudioFiles {
    private const val DIR = "supplement-audio"

    fun name(personId: String, supplementId: String): String = "$DIR/$personId-$supplementId.m4a"

    /** 上传的音频沿用同一命名，扩展名跟随来源 MIME；回放端只认 fd 不认扩展名。 */
    fun uploadedName(personId: String, supplementId: String, extension: String): String =
        "$DIR/$personId-$supplementId.$extension"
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

/** 语音相关的失败原因，文案直接面向用户。 */
sealed class AudioFailure(val message: String) {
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
 * @param onFinished 在 [stop] 或 [abort] 之后**同步**回调一次；[abort] 不回调（那是丢弃，不是结果）。
 */
class RecordingSession(
    private val context: Context,
    private val fileName: String,
    private val onFinished: (RecordingOutcome) -> Unit
) {
    private var recorder: MediaRecorder? = null
    // 只持有「需要关闭的东西」：fd 在 start() 里局部取用，之后只需 close()
    private var stream: Closeable? = null

    val isRecording: Boolean get() = recorder != null

    /**
     * 开始录音。
     *
     * @throws IOException 打开输出流失败
     * @throws RuntimeException `prepare`/`start` 失败（麦克风被占用、硬件不可用等），调用方转成 [AudioFailure.RecordingFailed]
     */
    fun start() {
        check(recorder == null) { "录音已在进行中" }
        val opened = context.openFileOutput(fileName, Context.MODE_PRIVATE)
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
            context.deleteFile(fileName)
            throw e
        }
        recorder = next
        stream = opened
    }

    /**
     * 结束录音并结算。[failure] 非空表示这段录音作废。
     *
     * 成功时保留文件；任何失败路径都删掉半成品，绝不把坏文件留给回放。
     */
    fun stop(failure: AudioFailure? = null) {
        val current = recorder ?: return
        val opened = stream
        recorder = null
        stream = null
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
        val outcome = if (reason == null) {
            RecordingOutcome.Saved
        } else {
            context.deleteFile(fileName)
            RecordingOutcome.Failed(reason)
        }
        onFinished(outcome)
    }

    /** 丢弃这段录音（抽屉关闭、离开组合）：释放资源、删文件、不回调。 */
    fun abort() {
        val current = recorder ?: return
        val opened = stream
        recorder = null
        stream = null
        try {
            current.stop()
        } catch (e: RuntimeException) {
            // 丢弃路径：文件马上删，stop 失败与否无关紧要
        } finally {
            current.release()
            opened?.close()
        }
        context.deleteFile(fileName)
    }

    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
}
