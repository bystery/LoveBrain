package com.lovebrain.app.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.feature.profile.ProfileUiState
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.viewmodel.ProfileViewModel
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal data class ProfilePhotoPicker(
    val busy: Boolean,
    val error: String?,
    val launch: () -> Unit,
    val invalidate: () -> Unit
)

@Composable
internal fun rememberProfilePhotoPicker(viewModel: ProfileViewModel, state: ProfileUiState): ProfilePhotoPicker {
    val editor = state.sheet as? ProfileSheetMode.BaseEditor
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    var sourceUri by rememberSaveable { mutableStateOf<String?>(null) }
    var stagedKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val store = if (editor != null || stagedKeys.isNotEmpty()) LocalPrivateMediaStore.current else null

    fun invalidate() {
        pendingId = null
        sourceUri = null
        error = null
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (pendingId == null || viewModel.uiState.value.sheet !is ProfileSheetMode.BaseEditor) {
            invalidate()
        } else if (uri == null) {
            invalidate()
        } else {
            sourceUri = uri.toString()
        }
    }

    LaunchedEffect(editor == null) {
        if (editor == null) invalidate()
    }

    LaunchedEffect(store, pendingId, sourceUri) {
        val requestId = pendingId ?: return@LaunchedEffect
        val source = sourceUri ?: return@LaunchedEffect
        if (viewModel.uiState.value.sheet !is ProfileSheetMode.BaseEditor) {
            invalidate()
            return@LaunchedEffect
        }
        val media = checkNotNull(store)
        try {
            val key = media.saveAvatar(source)
            if (pendingId == requestId && viewModel.uiState.value.sheet is ProfileSheetMode.BaseEditor) {
                stagedKeys = ArrayList(stagedKeys + key)
                viewModel.updateDraft { it.copy(photoPath = key) }
            } else {
                withContext(NonCancellable) { media.discardUnreferenced(listOf(key)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MediaImportException) {
            if (pendingId != requestId) throw e
            error = e.message ?: "所选图片无法导入，请重试。"
        } catch (e: IOException) {
            if (pendingId != requestId) throw e
            error = "图片文件读写失败，请重试。"
        } catch (e: SecurityException) {
            if (pendingId != requestId) throw e
            error = "没有权限读取所选图片，请重新选择。"
        } catch (e: IllegalArgumentException) {
            if (pendingId != requestId) throw e
            error = "所选图片地址无效，请重新选择。"
        } finally {
            if (pendingId == requestId) {
                pendingId = null
                sourceUri = null
            }
        }
    }

    val draftKey = editor?.draft?.photoPath
    LaunchedEffect(store, draftKey, stagedKeys) {
        // StateFlow 到 Compose 的回流可晚一帧，用编辑器当前值判断暂存文件是否仍在使用。
        val activeDraftKey = (viewModel.uiState.value.sheet as? ProfileSheetMode.BaseEditor)?.draft?.photoPath
        val orphans = stagedKeys.filterNot { it == activeDraftKey }
        if (orphans.isEmpty()) return@LaunchedEffect
        // 关闭后立刻切页时也得结算，是否仍被引用由库内事务判定。
        withContext(NonCancellable) { checkNotNull(store).discardUnreferenced(orphans) }
        stagedKeys = ArrayList(stagedKeys - orphans.toSet())
    }

    return ProfilePhotoPicker(
        busy = pendingId != null,
        error = error,
        launch = {
            check(pendingId == null) { "已有图片选择请求正在处理" }
            pendingId = UUID.randomUUID().toString()
            sourceUri = null
            error = null
            launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        invalidate = ::invalidate
    )
}
