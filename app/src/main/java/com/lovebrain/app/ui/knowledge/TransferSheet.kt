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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.viewmodel.KnowledgeViewModel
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
 * 导出或导入落盘期间严禁关闭抽屉（防残留态）；仅在等待系统文件选择器结果期间允许关闭，
 * 关闭即复位待导出态，避免重开抽屉后被迟到的文件选择器回调静默写盘或卡在「正在导出…」。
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

/**
 * 导入与导出抽屉：默认态两行动作（导入 / 导出）+ 柔色提示；
 * 选中备份后切到「确认导入」预览（人数 + 姓名/阶段名单），确认后才派发导入。
 *
 * 导出/预览/导入协程统一由 [KnowledgeViewModel.viewModelScope] 承载，本组件仅观察
 * [KnowledgeViewModel.transferState] 并派发用户意图，屏幕旋转或配置变更不中断写盘、不丢进度与报错。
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
    val palette = LoveBrainTheme.colors
    val transfer by viewModel.transferState.collectAsStateWithLifecycle()

    var pendingImportPick by remember { mutableStateOf(false) }

    DisposableEffect(viewModel, onlyPersonId) {
        onDispose { viewModel.cancelPendingExport() }
    }

    val currentPreview = transfer.preview?.takeIf { onlyPersonId == null && it.personId == null }
    val importing = pendingImportPick || transfer.stage == TransferStage.READING
    val exporting = transfer.stage == TransferStage.EXPORTING
    val applying = transfer.stage == TransferStage.IMPORTING
    val pendingExport = transfer.exportPending && transfer.stage == TransferStage.EXPORTING

    val stage = transferStage(exporting = exporting, importing = importing, applying = applying)
    val dismissState = transferSheetDismissState(
        pendingExport = pendingExport,
        exporting = transfer.stage == TransferStage.EXPORTING && !transfer.exportPending,
        applying = applying
    )

    LaunchedEffect(viewModel, transfer.completedExport, transfer.completedImport) {
        if (transfer.completedImport) {
            LoveBrainHaptics.success(haptics)
            Toast.makeText(context, "增量导入成功", Toast.LENGTH_SHORT).show()
            viewModel.resetTransferState()
            onDismiss()
        } else if (transfer.completedExport) {
            LoveBrainHaptics.success(haptics)
            Toast.makeText(context, "已导出", Toast.LENGTH_SHORT).show()
            viewModel.resetTransferState()
            onDismiss()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (!viewModel.transferState.value.exportPending) return@rememberLauncherForActivityResult
        val target = uri?.toString()
        if (target == null) {
            viewModel.cancelPendingExport()
        } else {
            viewModel.startExportBackup(target, onlyPersonId)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingImportPick = false
        val source = uri?.toString() ?: run {
            viewModel.cancelPendingImport()
            return@rememberLauncherForActivityResult
        }
        viewModel.startPreviewBackup(source, onlyPersonId)
    }

    KnowledgeSheet(
        title = when {
            onlyPersonId != null -> "导出人物"
            currentPreview != null -> "确认导入"
            else -> "导入与导出"
        },
        subtitle = null,
        closeLabel = "关闭",
        onDismiss = {
            if (dismissState.dismissEnabled) {
                pendingImportPick = false
                viewModel.resetTransferState()
                onDismiss()
            }
        },
        dismissEnabled = dismissState.dismissEnabled,
        contentLocked = dismissState.contentLocked,
        tag = KnowledgeTags.TRANSFER_SHEET
    ) {
        if (currentPreview != null) {
            // —— 导入预览：人数 + 姓名/阶段列表，确认后才派发 ——
            Text(
                text = "已识别 ${currentPreview.envelope.records.size} 位人物",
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
                currentPreview.envelope.records.forEach { record ->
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
                text = transferRowTitle("导入 ${currentPreview.envelope.records.size} 位人物", stage, TransferStage.IMPORTING),
                enabled = !applying,
                onClick = { viewModel.startImportBackup() },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.CONFIRM_IMPORT)
            )
            TransferError(transfer.error)
            SecondaryButton(
                text = "取消",
                enabled = !applying,
                onClick = {
                    if (dismissState.dismissEnabled) {
                        viewModel.clearTransferPreview()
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
                    pendingImportPick = true
                    viewModel.beginImportPicker()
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
                viewModel.beginExportPicker()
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
        TransferError(transfer.error)
        Spacer(modifier = Modifier.height(KnowledgeSpec.TRANSFER_ACTIONS_GAP))
        SecondaryButton(
            text = "取消",
            onClick = {
                if (dismissState.dismissEnabled) {
                    pendingImportPick = false
                    viewModel.resetTransferState()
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
