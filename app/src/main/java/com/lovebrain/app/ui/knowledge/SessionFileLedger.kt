package com.lovebrain.app.ui.knowledge

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.FormSaveState
import com.lovebrain.app.feature.knowledge.KnowledgeUiState
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.viewmodel.KnowledgeViewModel

internal data class SessionFileLedger(val written: Set<String> = emptySet()) {
    fun record(key: String) = copy(written = written + key)

    fun settled(batch: Set<String>) = copy(written = written - batch)

    companion object {
        val Saver = listSaver<SessionFileLedger, String>(
            save = { it.written.toList() },
            restore = { SessionFileLedger(it.toSet()) }
        )
    }
}

@Composable
internal fun rememberStagedMedia(
    viewModel: KnowledgeViewModel,
    state: KnowledgeUiState,
    hasLocalSheet: Boolean
): (String) -> Unit {
    var ledger by rememberSaveable(stateSaver = SessionFileLedger.Saver) { mutableStateOf(SessionFileLedger()) }
    val media = if (ledger.written.isNotEmpty()) LocalPrivateMediaStore.current else null
    val settle = !hasLocalSheet && state.canSettleDraftMedia()
    LaunchedEffect(settle, ledger) {
        if (!settle || media == null || !viewModel.uiState.value.canSettleDraftMedia()) return@LaunchedEffect
        val batch = ledger.written
        // Room checks all owners even when Compose has not observed the save or the person is offscreen.
        media.discardUnreferenced(batch)
        ledger = ledger.settled(batch)
    }
    return { ledger = ledger.record(it) }
}

private fun KnowledgeUiState.canSettleDraftMedia() =
    editor == EditorState.Closed && save != SaveStatus.Saving && formSave !is FormSaveState.Saving
