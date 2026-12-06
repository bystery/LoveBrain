package com.lovebrain.app.ui.knowledge

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate

/** 补充互动抽屉对外的事件；路由层转成 `KnowledgeIntent` 或台账登记。 */
class SupplementCallbacks(
    val onSave: (SupplementItem) -> Unit,
    val onDelete: (SupplementItem) -> Unit,
    val onDismiss: () -> Unit,
    /** 抽屉每写出一个音频文件就登记一次；文件的去留由路由层在结算时按引用关系决定。 */
    val onAudioWritten: (String) -> Unit
)

/** 今天，`YYYY-MM-DD`。 */
fun todayIso(): String = LocalDate.now().toString()

/** 用户输入是否是合法日期。 */
fun isValidSupplementDate(raw: String): Boolean =
    runCatching { LocalDate.parse(raw.trim()) }.isSuccess

/**
 * 补充互动抽屉（对齐原型 `openSupplement`）：日期 + 5 类 + 文本 + 60 秒录音 / 上传音频。
 *
 * 生命周期不变量：**离开组合必停录**。录音会话由本抽屉独占，[DisposableEffect] 的 `onDispose` 调
 * [RecordingSession.abort]——释放麦克风、删掉半成品、不回调。
 *
 * 音频文件每次写入都是唯一名：编辑已有互动时重录，不会覆盖库里正被引用的那份。
 *
 * 无 RECORD_AUDIO 权限时：内联提示、不崩溃，仍可纯文本保存。
 *
 * @param supplementId 这条互动的 id，只用于组装保存的 [SupplementItem]；文件名与它无关。
 * @param existing 编辑已有的互动；null 表示新建
 */
@Composable
fun SupplementSheet(
    personId: PersonId,
    supplementId: String,
    existing: SupplementItem?,
    callbacks: SupplementCallbacks
) {
    val context = LocalContext.current
    val media = LocalPrivateMediaStore.current
    val palette = LoveBrainTheme.colors
    val scope = rememberCoroutineScope()

    var date by rememberSaveable { mutableStateOf(existing?.date ?: todayIso()) }
    var kind: SupplementKind by rememberSaveable { mutableStateOf(existing?.kind ?: SupplementKind.MEET) }
    var text by rememberSaveable { mutableStateOf(existing?.text.orEmpty()) }
    var audioPath by rememberSaveable { mutableStateOf(existing?.audioPath) }
    var audioMime by rememberSaveable { mutableStateOf(existing?.audioMime) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var status by rememberSaveable { mutableStateOf("可以文字记录，也可以录下自己的补充说明。") }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    /** 上传请求代次：旧回调晚到不得覆盖之后的选择。 */
    var audioEpoch by remember { mutableIntStateOf(0) }

    /**
     * 正在写入的录音文件；停录后清空。
     *
     * 不进 `rememberSaveable`：它是硬件会话的一部分。配置变更时旧会话被 abort、文件已删，
     * 把文件名带进新组合只会指向一个不存在的文件。录音态的真源是 [RecordingSession.isRecording]
     */
    var recordingFile by remember { mutableStateOf<String?>(null) }

    /** 稳定的录音会话：文件名在每次开录前由 [beginRecording] 指定，所以这里不绑定具体文件。 */
    val session = remember(context.applicationContext, media) {
        RecordingSession(
            context = context.applicationContext,
            media = media,
            onFinished = { outcome ->
                val finished = recordingFile
                recordingFile = null
                when (outcome) {
                    RecordingOutcome.Saved -> {
                        // 停录时组合可能已经离开（如按了返回键）：没地方回写草稿，文件交给路由层按引用关系清理
                        audioPath = finished
                        audioMime = RECORDED_AUDIO_MIME
                        status = "录音已就绪，可以试听后保存。"
                    }
                    is RecordingOutcome.Failed -> {
                        error = outcome.reason.message
                        status = "录音失败，可以重试，或选择已有录音。"
                    }
                }
            }
        )
    }

    /** 录音中与否只问会话：界面上所有「录音中」的禁用与文案都从这里读。 */
    val recording = session.isRecording

    /** 开录：先生成唯一文件名并登记进台账，再让会话写这个文件。 */
    fun beginRecording() {
        val name = PrivateMediaKey.audio("m4a")
        callbacks.onAudioWritten(name)
        recordingFile = name
        session.target(name)
        startRecording(
            session = session,
            onStarted = { status = "录音中 00:00" },
            onFailed = {
                recordingFile = null
                error = it.message
                status = "录音失败，请重试，或选择已有录音。"
            }
        )
    }

    // 离开组合必停录（释放麦克风与半成品）。这里只 abort、不删已录好的草稿文件：
    // 旋转重建同样会走 onDispose，那时用户并没有取消；未保存文件的清理由路由层在结算时做。
    DisposableEffect(session) {
        onDispose { session.abort() }
    }

    // 60 秒倒计时只是给用户看的进度；真正截止录音的是 MediaRecorder.setMaxDuration
    LaunchedEffect(recording) {
        if (!recording) return@LaunchedEffect
        elapsedSeconds = 0
        while (recording && elapsedSeconds < 60) {
            delay(1_000)
            elapsedSeconds += 1
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            error = AudioFailure.PermissionDenied.message
            status = "未获得麦克风权限，可以继续用文字记录，或选择已有录音。"
            return@rememberLauncherForActivityResult
        }
        error = null
        beginRecording()
    }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val epochAtPick = audioEpoch
        scope.launch {
            try {
                val (name, mime) = media.saveAudio(uri.toString())
                if (epochAtPick != audioEpoch) {
                    media.discardUnreferenced(listOf(name))
                    return@launch
                }
                callbacks.onAudioWritten(name)
                audioPath = name
                audioMime = mime
                error = null
                status = "录音已就绪，可以试听后保存。"
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (epochAtPick == audioEpoch) error = e.message ?: "录音读取失败，请重试。"
            }
        }
    }

    /** 录音钮：录着就停；没录就开始，没权限先申请。 */
    fun toggleRecording() {
        if (recording) {
            session.stop()
        } else if (hasRecordAudioPermission(context)) {
            beginRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    KnowledgeSheet(
        title = if (existing != null) "编辑互动" else "补充互动",
        subtitle = null,
        closeLabel = "关闭补充互动",
        onDismiss = callbacks.onDismiss,
        tag = KnowledgeTags.SUPPLEMENT_SHEET,
        // 原型 `.suppsheet .sheet-head{margin-bottom:7px}` 与 `.suppsheet .sheet-footer{padding-top:10px}`：
        // 这张抽屉的头距与页脚顶距比通用值更紧
        headBottom = KnowledgeSpec.SUPP_SHEET_HEAD_BOTTOM,
        footerTop = KnowledgeSpec.SUPP_SHEET_FOOTER_TOP,
        footer = {
            PrimaryButton(
                text = "保存互动",
                onClick = {
                    val trimmedDate = date.trim()
                    val cleanedDate = isValidSupplementDate(trimmedDate).let { if (it) trimmedDate else "" }
                    when {
                        cleanedDate.isEmpty() -> error = "请选择发生日期。"
                        text.isBlank() && audioPath == null -> error = "请输入内容或添加录音。"
                        else -> callbacks.onSave(
                            SupplementItem(
                                id = supplementId,
                                personId = personId,
                                date = cleanedDate,
                                kind = kind,
                                text = text.trim(),
                                audioPath = audioPath,
                                audioMime = audioMime,
                                // 编辑已有互动时保住原创建时间，否则仓库会用 now 覆盖
                                createdAtMillis = existing?.createdAtMillis ?: 0L
                            )
                        )
                    }
                },
                enabled = !recording,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.SUPPLEMENT_SAVE)
            )
            if (existing != null) {
                SecondaryButton(
                    text = "删除这条互动",
                    onClick = { callbacks.onDelete(existing) },
                    enabled = !recording,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = KnowledgeSpec.FIELD_GAP)
                )
            }
        }
    ) {
        // 原型把引言放在标题下方（`.introline`），与通用抽屉的副标不是同一行样式
        Text(
            text = "记下微信聊天之外发生的事。",
            style = KnowledgeSpec.INTRO_LINE,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            modifier = Modifier.padding(bottom = KnowledgeSpec.INTRO_LINE_BOTTOM)
        )

        PersonEditorFieldLabel(text = "发生日期")
        LbFieldInput(
            value = date,
            onValueChange = { date = it.take(10) },
            placeholder = "YYYY-MM-DD",
            enabled = !recording,
            textStyle = KnowledgeText.FieldInput
        )

        PersonEditorFieldLabel(text = "活动类型")
        KindGrid(
            selected = kind,
            enabled = !recording,
            // 切到非语音类时音频仍然保留：语音是补充说明，不是类别约束
            onSelect = { kind = it }
        )

        PersonEditorFieldLabel(text = "发生了什么？")
        LbFieldInput(
            value = text,
            onValueChange = { if (it.length <= 5000) text = it },
            placeholder = "比如：昨天一起吃了晚饭，聊了旅行计划……",
            maxLines = 5,
            enabled = !recording,
            textStyle = KnowledgeText.FieldInput,
            modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
        )

        VoicePanel {
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowledgeSpec.VOICE_ACTION_GAP),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VoiceAction(
                    icon = LbIcons.Mic,
                    text = if (recording) "结束录音 %02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60) else "开始录音",
                    recording = recording,
                    enabled = true,
                    onClick = {
                        error = null
                        toggleRecording()
                    },
                    modifier = Modifier.testTag(KnowledgeTags.RECORD_TOGGLE)
                )
                VoiceAction(
                    icon = LbIcons.Import,
                    text = "选择录音",
                    recording = false,
                    enabled = !recording,
                    onClick = {
                        error = null
                        audioEpoch++
                        uploadLauncher.launch(arrayOf("audio/*"))
                    },
                    modifier = Modifier.testTag(KnowledgeTags.RECORD_UPLOAD)
                )
            }
            Text(
                text = status,
                style = KnowledgeSpec.VOICE_STATUS,
                color = KnowledgeInk.ink(palette, KnowledgeInk.SUB),
                modifier = Modifier
                    .padding(top = KnowledgeSpec.VOICE_STATUS_TOP)
                    .testTag(KnowledgeTags.RECORD_STATUS)
            )

            val currentAudio = audioPath
            if (currentAudio != null) {
                Row(
                    modifier = Modifier.padding(top = KnowledgeSpec.SUPP_AUDIO_TOP),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        AudioBar(audioPath = currentAudio)
                    }
                    PlainDangerButton(
                        text = "移除录音",
                        onClick = {
                            // 只清草稿引用；库里已保存的那份不在这里删
                            audioPath = null
                            audioMime = null
                            status = "录音已移除。"
                        },
                        modifier = Modifier.padding(start = KnowledgeSpec.VOICE_ACTION_GAP)
                    )
                }
            }
        }

        error?.let {
            Text(
                text = it,
                style = KnowledgeText.Error,
                color = palette.error,
                modifier = Modifier
                    .padding(top = KnowledgeSpec.ERROR_TOP)
                    .testTag(KnowledgeTags.SUPPLEMENT_ERROR)
            )
        }
    }
}
