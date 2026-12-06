package com.lovebrain.app.ui.knowledge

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
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonId
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate
import com.lovebrain.app.viewmodel.KnowledgeViewModel

fun exportFileName(personOnly: Boolean, today: String): String =
    "persona-album-${if (personOnly) "person" else "all"}-$today.zip"

private data class BackupPreview(val source: String, val envelope: KnowledgeExportEnvelope)

@Composable
fun TransferSheet(
    viewModel: KnowledgeViewModel,
    onlyPersonId: PersonId?,
    peopleCount: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LoveBrainTheme.colors

    var pendingExportUri by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var importRequestId by remember { mutableIntStateOf(0) }

    LaunchedEffect(viewModel, pendingExportUri) {
        val target = pendingExportUri ?: return@LaunchedEffect
        val message = try {
            viewModel.exportBackup(target, onlyPersonId)
            "已导出"
        } catch (e: IOException) {
            error = e.message ?: "导出失败，请换个位置重试。"
            null
        }
        pendingExportUri = null
        exporting = false
        if (message != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        pendingExportUri = uri?.toString()
        if (uri == null) exporting = false
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            importing = false
            return@rememberLauncherForActivityResult
        }
        val requestId = importRequestId
        val source = uri.toString()
        scope.launch {
            try {
                val envelope = viewModel.previewBackup(source)
                if (requestId == importRequestId) preview = BackupPreview(source, envelope)
            } catch (e: IOException) {
                if (requestId == importRequestId) error = e.message ?: "无法读取备份。"
            } finally {
                if (requestId == importRequestId) importing = false
            }
        }
    }

    KnowledgeSheet(
        title = if (onlyPersonId != null) "导出人物" else "导入与导出",
        subtitle = null,
        closeLabel = "关闭",
        onDismiss = { if (!applying) onDismiss() },
        tag = KnowledgeTags.TRANSFER_SHEET
    ) {
        val current = preview
        if (current != null) {
            // —— 导入预览：人数 + 姓名/阶段列表，确认后才派发 ——
            Text("已识别 ${current.envelope.records.size} 位人物", style = KnowledgeText.PageTitle, color = palette.dark)
            Spacer(Modifier.height(Spacing.sm))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(palette.card)
                    .padding(Spacing.md)
                    .testTag(KnowledgeTags.IMPORT_PREVIEW)
            ) {
                current.envelope.records.forEach { record ->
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
                text = "导入 ${current.envelope.records.size} 位人物",
                enabled = !applying,
                onClick = {
                    applying = true
                    error = null
                    scope.launch {
                        try {
                            when (val result = viewModel.importBackup(current.source, current.envelope)) {
                                CommitResult.Success -> {
                                    Toast.makeText(context, "增量导入成功", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                                is CommitResult.Failure -> error = result.message
                            }
                        } catch (e: IOException) {
                            error = e.message ?: "导入失败。"
                        } finally {
                            applying = false
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.CONFIRM_IMPORT)
            )
            Spacer(Modifier.height(Spacing.sm))
            TransferError(error)
            SecondaryButton(text = "取消", enabled = !applying, onClick = { preview = null }, modifier = Modifier.fillMaxWidth())
            return@KnowledgeSheet
        }

        // —— 默认态 ——
        TransferAction(
            title = "导入知识库",
            note = "选择备份文件",
            enabled = !importing && !exporting,
            tag = KnowledgeTags.IMPORT_ACTION,
            onClick = {
                error = null
                preview = null
                importing = true
                importRequestId++
                importLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "application/octet-stream"))
            }
        )
        TransferAction(
            title = if (onlyPersonId != null) "导出这位人物" else "导出全部人物",
            note = if (onlyPersonId != null) null else "$peopleCount 位人物",
            enabled = (onlyPersonId != null || peopleCount > 0) && !exporting && !importing,
            tag = KnowledgeTags.EXPORT_ALL,
            onClick = {
                error = null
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

        TransferError(error)
        Spacer(Modifier.height(Spacing.sm))
        SecondaryButton(text = "取消", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TransferError(error: String?) {
    if (error == null) return
    Spacer(Modifier.height(Spacing.sm))
    Text(
        error,
        style = KnowledgeText.Small,
        color = LoveBrainTheme.colors.error,
        modifier = Modifier.testTag(KnowledgeTags.TRANSFER_ERROR)
    )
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
