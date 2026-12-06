package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.knowledge.KnowledgeEffect
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.LocalDate
import com.lovebrain.app.viewmodel.KnowledgeViewModel

/** 导出文件用「先选目标再查库」：URI 存在 `rememberSaveable` 里，挺过系统选择器导致的重建。 */
private val EXPORT_JSON = Json { prettyPrint = true; encodeDefaults = true }

/** 便携备份的导出文件名（原型：`persona-album-{all|person}-YYYY-MM-DD.json`）。 */
fun exportFileName(personOnly: Boolean, today: String): String =
    "persona-album-${if (personOnly) "person" else "all"}-$today.json"

/**
 * 导入与导出抽屉（对齐原型 `04-transfer-view.js`）。
 *
 * 导出：`CreateDocument` 先拿到目标 URI → 暂存 → [KnowledgeViewModel.requestExport] →
 * 收到 [KnowledgeEffect.ExportReady] 后把信封写进该 URI。顺序不能反：先查库再选目标的话，
 * 系统选择器可能让 Activity 重建，手里拿着信封却丢了接收方。
 *
 * 导入：`OpenDocument` → 64 MB 有界读入 → [PortableBackupParser] 校验 → 展示预览 → 用户确认后才派发。
 */
@Composable
fun TransferSheet(
    viewModel: KnowledgeViewModel,
    onlyPersonId: PersonId?,
    peopleCount: Int,
    onDismiss: () -> Unit,
    onImport: (KnowledgeExportEnvelope) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LoveBrainTheme.colors

    /** 待写入导出信封的目标 URI；null 表示没有进行中的导出。 */
    var pendingExportUri by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    /**
     * 导入预览。不进 `rememberSaveable`：解析结果不是可保存类型，塞进 Bundle 会在旋转时直接崩溃，
     * 而且 64 MB 的备份本就不该往 Android 的状态里放。预览是瞬态的，重建后重新选文件即可。
     */
    var importResult by remember { mutableStateOf<ImportParseResult?>(null) }
    var importError by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by rememberSaveable { mutableStateOf(false) }
    /** 导入请求代次：旧回调晚到不得覆盖之后的选择。 */
    var importEpoch by remember { mutableIntStateOf(0) }

    // 导出：先选目标，拿到 URI 后才查库。
    //
    // Why 订阅必须先于请求，且必须在同一个协程里顺序执行：`effects` 是不重放的 SharedFlow。
    // 原先在启动器回调里直接 `requestExport`，收集者要等下一次重组才启动——真实数据库的导出快于下一帧时，
    // ExportReady 会发进空订阅被丢掉，SAF 文件永远 0 字节、`exporting` 永久为真。
    // 这里先用 UNDISPATCHED 把收集协程同步跑到 `collect` 的挂起点（订阅就此生效），然后才发请求
    LaunchedEffect(viewModel, pendingExportUri) {
        val target = pendingExportUri ?: return@LaunchedEffect
        val subscriber = launch(start = CoroutineStart.UNDISPATCHED) {
            viewModel.effects.collect { effect: KnowledgeEffect ->
                if (effect is KnowledgeEffect.ExportReady) {
                    val written = withContext(Dispatchers.IO) { writeExport(context, Uri.parse(target), effect.envelope) }
                    pendingExportUri = null
                    exporting = false
                    Toast.makeText(
                        context,
                        if (written) "已导出" else "导出失败，请换个位置重试",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        try {
            viewModel.requestExport(onlyPersonId?.let { listOf(it) })
            // 写完（URI 被清空）后本效果重启并直接返回，收集协程随效果取消；抽屉关闭、旋转时同理
            subscriber.join()
        } finally {
            subscriber.cancel()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) {
            // 用户取消：不留任何待处理状态
            pendingExportUri = null
            exporting = false
            return@rememberLauncherForActivityResult
        }
        pendingExportUri = uri.toString()
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            importing = false
            return@rememberLauncherForActivityResult
        }
        val epochAtPick = importEpoch
        scope.launch {
            val result = withContext(Dispatchers.IO) { readPortableBackup(context, uri) }
            if (epochAtPick != importEpoch) return@launch
            importing = false
            when (result) {
                is ImportParseResult.Ready -> {
                    importError = null
                    importResult = result
                }
                is ImportParseResult.Rejected -> {
                    importResult = null
                    importError = result.reason.message
                }
            }
        }
    }

    KnowledgeSheet(
        title = if (onlyPersonId != null) "导出人物" else "导入与导出",
        subtitle = null,
        closeLabel = "关闭",
        onDismiss = onDismiss,
        tag = KnowledgeTags.TRANSFER_SHEET
    ) {
        val preview = importResult as? ImportParseResult.Ready
        if (preview != null) {
            // —— 导入预览：人数 + 姓名/阶段列表，确认后才派发 ——
            Text("已识别 ${preview.envelope.records.size} 位人物", style = KnowledgeText.PageTitle, color = palette.dark)
            Spacer(Modifier.height(Spacing.sm))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.card)
                    .padding(Spacing.md)
                    .testTag(KnowledgeTags.IMPORT_PREVIEW)
            ) {
                preview.envelope.records.forEach { record ->
                    Row(modifier = Modifier.padding(vertical = Spacing.xs)) {
                        Text(record.name, style = KnowledgeText.Body, color = palette.dark, modifier = Modifier.weight(1f))
                        Text(record.phase, style = KnowledgeText.Caption, color = palette.textSecondary)
                    }
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "作为新人物加入收藏，不覆盖现有档案。同名人物也会独立保留。",
                style = KnowledgeText.Caption,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(Spacing.md))
            PrimaryButton(
                text = "导入 ${preview.envelope.records.size} 位人物",
                onClick = {
                    val envelope = preview.envelope
                    importResult = null
                    onImport(envelope)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.CONFIRM_IMPORT)
            )
            Spacer(Modifier.height(Spacing.sm))
            SecondaryButton(text = "取消", onClick = { importResult = null }, modifier = Modifier.fillMaxWidth())
            return@KnowledgeSheet
        }

        // —— 默认态 ——
        TransferAction(
            title = "导入知识库",
            note = "选择备份文件",
            enabled = !importing && !exporting,
            tag = KnowledgeTags.IMPORT_ACTION,
            onClick = {
                importError = null
                importResult = null
                importing = true
                importEpoch++
                importLauncher.launch(arrayOf("application/json", "text/plain"))
            }
        )
        TransferAction(
            title = if (onlyPersonId != null) "导出这位人物" else "导出全部人物",
            note = if (onlyPersonId != null) null else "$peopleCount 位人物",
            enabled = (onlyPersonId != null || peopleCount > 0) && !exporting && !importing,
            tag = KnowledgeTags.EXPORT_ALL,
            onClick = {
                exporting = true
                exportLauncher.launch(exportFileName(onlyPersonId != null, LocalDate.now().toString()))
            }
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            "导入将新增人物，不覆盖现有档案。备份可能含私人信息，请妥善保管。",
            style = KnowledgeText.Caption,
            color = palette.textSecondary
        )

        importError?.let {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                it,
                style = KnowledgeText.Small,
                color = palette.error,
                modifier = Modifier.testTag(KnowledgeTags.TRANSFER_ERROR)
            )
        }
        Spacer(Modifier.height(Spacing.sm))
        SecondaryButton(text = "取消", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

/** 读入并解析一份便携备份。读不出与超大都归到 [ImportRejection]。 */
suspend fun readPortableBackup(context: Context, uri: Uri): ImportParseResult {
    val bytes = try {
        context.contentResolver.openInputStream(uri)?.use { readBounded(it, IMPORT_MAX_BYTES) }
    } catch (e: StreamTooLargeException) {
        return ImportParseResult.Rejected(ImportRejection.TooLarge)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        return ImportParseResult.Rejected(ImportRejection.NotJson)
    } ?: return ImportParseResult.Rejected(ImportRejection.NotJson)
    return PortableBackupParser.parse(bytes.toString(Charsets.UTF_8))
}

/** 把信封写进 SAF 打开的输出流。写不进去返回 false（内联提示），不向上抛。 */
fun writeExport(context: Context, uri: Uri, envelope: KnowledgeExportEnvelope): Boolean {
    val stream = try {
        context.contentResolver.openOutputStream(uri, "wt")
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        return false
    } ?: return false
    return try {
        stream.use { writeFully(it, EXPORT_JSON.encodeToString(envelope).toByteArray(Charsets.UTF_8)) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        false
    }
}

@Composable
private fun TransferAction(
    title: String,
    note: String?,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.sm)
            .clip(RoundedCornerShape(13.dp))
            .background(palette.card)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .testTag(tag),
        contentAlignment = Alignment.CenterStart,
        centerContent = {
            Column {
                Text(title, style = KnowledgeText.Body, color = if (enabled) palette.dark else palette.textHint)
                note?.let { Text(it, style = KnowledgeText.Caption, color = palette.textSecondary) }
            }
        }
    )
}
