package com.lovebrain.app.ui.knowledge

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate

fun exportFileName(personOnly: Boolean, today: String): String =
    "persona-album-${if (personOnly) "person" else "all"}-$today.zip"

/** 导入导出的进行中文案。这三步都在 IO 线程上跑、可能要好几秒，是全 App 最慢的操作，必须有可见反馈。 */
enum class TransferStage(val label: String) {
    EXPORTING("正在导出…"),
    READING("正在读取备份…"),
    IMPORTING("正在导入…")
}

/**
 * 一行动作此刻显示的标题：自己进行中换成进行中文案，否则保留原标题。
 * 被另一行连带禁用时**不换文案**——用户需要知道「灰掉的是哪一项」。
 */
fun transferRowTitle(idleTitle: String, busy: TransferStage?, own: TransferStage): String =
    if (busy == own) busy.label else idleTitle

/**
 * 三个进行中布尔 → 当前阶段。它们在设计上互斥（导入进行中时导出行被禁用，反之亦然）；
 * 同时有两个为真说明状态机被破坏，宁可当场崩掉也不要显示一句骗人的文案。
 */
fun transferStage(exporting: Boolean, importing: Boolean, applying: Boolean): TransferStage? {
    val active = listOfNotNull(
        TransferStage.EXPORTING.takeIf { exporting },
        TransferStage.READING.takeIf { importing },
        TransferStage.IMPORTING.takeIf { applying }
    )
    require(active.size <= 1) { "导入导出同时处于多个阶段：$active" }
    return active.singleOrNull()
}

internal data class TransferSheetDismissState(
    val dismissEnabled: Boolean,
    val contentLocked: Boolean
)

/**
 * 导出或导入落盘期间严禁关闭抽屉（防协程取消或残留态）；仅在等待系统文件选择器结果期间允许关闭，
 * 关闭即复位 `pendingExport`，避免重开抽屉后被迟到的文件选择器回调静默写盘或卡在「正在导出…」。
 */
internal fun transferSheetDismissState(
    pendingExport: Boolean,
    exporting: Boolean,
    applying: Boolean
): TransferSheetDismissState {
    val hardBusy = exporting || applying
    return TransferSheetDismissState(
        dismissEnabled = !hardBusy,
        contentLocked = hardBusy || pendingExport
    )
}

private data class BackupPreview(val source: String, val envelope: KnowledgeExportEnvelope)

/**
 * 导入与导出抽屉：默认态两行动作（导入 / 导出）+ 柔色提示；
 * 选中备份后切到「确认导入」预览（人数 + 姓名/阶段名单），确认后才派发导入。
 *
 * [importRequestId] 是导入的代次号：用户关掉抽屉又重开时它自增，上一次还没跑完的读取结果
 * 因为对不上号而被丢弃，不会把旧预览塞进新一轮。
 */
@Composable
fun TransferSheet(
    viewModel: KnowledgeViewModel,
    onlyPersonId: PersonId?,
    peopleCount: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val palette = LoveBrainTheme.colors

    var pendingExport by remember { mutableStateOf(false) }
    var pendingExportUri by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            error = e.message ?: "导出失败，请换个位置重试。"
            null
        } finally {
            pendingExportUri = null
            exporting = false
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (!pendingExport) return@rememberLauncherForActivityResult
        pendingExport = false
        val target = uri?.toString()
        if (target == null) {
            exporting = false
        } else {
            pendingExportUri = target
        }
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (requestId == importRequestId) error = e.message ?: "无法读取备份。"
            } finally {
                if (requestId == importRequestId) importing = false
            }
        }
    }

    /** 此刻正在跑的那一步；null 表示空闲。 */
    val stage = transferStage(exporting = exporting, importing = importing, applying = applying)
    val dismissState = transferSheetDismissState(
        pendingExport = pendingExport,
        exporting = exporting,
        applying = applying
    )

    KnowledgeSheet(
        title = when {
            onlyPersonId != null -> "导出人物"
            preview != null -> "确认导入"
            else -> "导入与导出"
        },
        subtitle = null,
        closeLabel = "关闭",
        onDismiss = {
            if (dismissState.dismissEnabled) {
                pendingExport = false
                exporting = false
                onDismiss()
            }
        },
        dismissEnabled = dismissState.dismissEnabled,
        contentLocked = dismissState.contentLocked,
        tag = KnowledgeTags.TRANSFER_SHEET
    ) {
        val current = preview
        if (current != null && onlyPersonId == null) {
            // —— 导入预览：人数 + 姓名/阶段列表，确认后才派发 ——
            Text(
                text = "已识别 ${current.envelope.records.size} 位人物",
                style = KnowledgeText.TransferIntro,
                color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                modifier = Modifier.padding(top = KnowledgeSpec.TRANSFER_INTRO_TOP, bottom = KnowledgeSpec.TRANSFER_INTRO_BOTTOM)
            )
            // 导入预览列表上下间距
            PreviewList(
                modifier = Modifier
                    .testTag(KnowledgeTags.IMPORT_PREVIEW)
                    .padding(top = KnowledgeSpec.TRANSFER_PREVIEW_TOP, bottom = KnowledgeSpec.TRANSFER_PREVIEW_BOTTOM)
            ) {
                current.envelope.records.forEach { record ->
                    PreviewRow(
                        name = record.name,
                        phase = RelationPhase.fromWireOrLegacy(record.phase).wireValue
                    )
                }
            }
            NoteBox(modifier = Modifier.padding(bottom = KnowledgeSpec.TRANSFER_ACTIONS_TOP)) {
                Text("作为新人物加入收藏，不覆盖现有档案。同名人物也会独立保留。", style = KnowledgeText.TransferNote, color = palette.dark)
            }
            PrimaryButton(
                text = transferRowTitle("导入 ${current.envelope.records.size} 位人物", stage, TransferStage.IMPORTING),
                enabled = !applying,
                onClick = {
                    applying = true
                    error = null
                    scope.launch {
                        try {
                            when (val result = viewModel.importBackup(current.source, current.envelope)) {
                                CommitResult.Success -> {
                                    LoveBrainHaptics.success(haptics)
                                    Toast.makeText(context, "增量导入成功", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                                is CommitResult.Failure -> error = result.message
                            }
                        } catch (e: CancellationException) {
                            throw e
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
            TransferError(error)
            SecondaryButton(
                text = "取消",
                enabled = !applying,
                onClick = {
                    if (dismissState.dismissEnabled) {
                        pendingExport = false
                        exporting = false
                        preview = null
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            return@KnowledgeSheet
        }

        // —— 默认态：全量迁移含导入与导出；单人迁移仅支持导出 ——
        if (onlyPersonId == null) {
            ActionRow(
                icon = LbIcons.Import,
                title = transferRowTitle("导入知识库", stage, TransferStage.READING),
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
        }
        ActionRow(
            icon = LbIcons.Export,
            title = transferRowTitle(if (onlyPersonId != null) "导出这位人物" else "导出全部人物", stage, TransferStage.EXPORTING),
            note = if (onlyPersonId != null) null else "$peopleCount 位人物",
            enabled = (onlyPersonId != null || peopleCount > 0) && !exporting && !importing,
            tag = if (onlyPersonId != null) KnowledgeTags.EXPORT_PERSON else KnowledgeTags.EXPORT_ALL,
            onClick = {
                error = null
                pendingExport = true
                exporting = true
                exportLauncher.launch(exportFileName(onlyPersonId != null, LocalDate.now().toString()))
            }
        )
        Spacer(modifier = Modifier.height(KnowledgeSpec.TRANSFER_ACTIONS_TOP))
        NoteBox {
            Text(
                text = if (onlyPersonId != null) {
                    "将导出该人物的完整档案与聊天记录。备份可能含私人信息，请妥善保管。"
                } else {
                    "导入将新增人物，不覆盖现有档案。备份可能含私人信息，请妥善保管。"
                },
                style = KnowledgeText.TransferNote,
                color = palette.dark
            )
        }
        TransferError(error)
        Spacer(modifier = Modifier.height(KnowledgeSpec.TRANSFER_ACTIONS_GAP))
        SecondaryButton(
            text = "取消",
            onClick = {
                if (dismissState.dismissEnabled) {
                    pendingExport = false
                    exporting = false
                    onDismiss()
                }
            },
            enabled = dismissState.dismissEnabled,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 迁移抽屉的错误行：空错误不占位。 */
@Composable
private fun TransferError(error: String?) {
    if (error == null) return
    Text(
        text = error,
        style = KnowledgeText.TransferError,
        color = LoveBrainTheme.colors.error,
        modifier = Modifier
            .padding(vertical = KnowledgeSpec.TRANSFER_ERROR_VERTICAL)
            .testTag(KnowledgeTags.TRANSFER_ERROR)
    )
}
