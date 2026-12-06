package com.lovebrain.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.profile.ProfileEffect
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.feature.profile.ProfileUiState
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.viewmodel.ProfileViewModel

@Composable
fun ProfileRoute(viewModel: ProfileViewModel) {
    val state by viewModel.uiState.collectAsState()
    val messages = remember { SnackbarHostState() }
    val photos = rememberProfilePhotoPicker(viewModel, state)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ProfileEffect.ShowMessage -> messages.showSnackbar(effect.message)
            }
        }
    }

    Box(Modifier.fillMaxSize().testTag("profile_route")) {
        ProfileScreen(state, viewModel::dispatch)
        when (val sheet = state.sheet) {
            ProfileSheetMode.Closed -> Unit
            is ProfileSheetMode.BaseEditor -> ProfileBaseEditorSheet(
                editor = sheet,
                saving = state.saving,
                error = state.error,
                photos = photos,
                onChangeDraft = { transform -> viewModel.updateDraft(transform) },
                onIntent = viewModel::dispatch
            )
            is ProfileSheetMode.CategoryEditor -> ProfileCategorySheet(
                editor = sheet,
                saving = state.saving,
                error = state.error,
                onIntent = viewModel::dispatch
            )
            ProfileSheetMode.MbtiPicker -> ProfileAssetPickerSheet(
                picker = ProfilePicker.MBTI,
                selected = state.profile.mbti,
                saving = state.saving,
                onDismiss = { viewModel.dispatch(ProfileIntent.CloseSheet) },
                onSelect = { viewModel.dispatch(ProfileIntent.SelectMbti(it)) }
            )
            ProfileSheetMode.ZodiacPicker -> ProfileAssetPickerSheet(
                picker = ProfilePicker.ZODIAC,
                selected = state.profile.zodiac,
                saving = state.saving,
                onDismiss = { viewModel.dispatch(ProfileIntent.CloseSheet) },
                onSelect = { viewModel.dispatch(ProfileIntent.SelectZodiac(it)) }
            )
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).padding(Spacing.md))
    }
}

internal fun ProfileViewModel.updateDraft(transform: (ProfileDraft) -> ProfileDraft) {
    val editor = uiState.value.sheet as? ProfileSheetMode.BaseEditor ?: return
    dispatch(ProfileIntent.UpdateBaseDraft(transform(editor.draft)))
}

@Composable
internal fun ProfileScreen(state: ProfileUiState, onIntent: (ProfileIntent) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(LoveBrainTheme.colors.paper)) {
        val cover = rememberProfileCoverReveal(state.coverExpanded) {
            onIntent(ProfileIntent.SetCoverExpanded(it))
        }
        val coverHeight = maxHeight * (0.48f + 0.46f * cover.fraction)
        Column(
            Modifier
                .fillMaxSize()
                .nestedScroll(cover.connection)
                .verticalScroll(rememberScrollState())
        ) {
            ProfileCoverHeader(
                profile = state.profile,
                height = coverHeight,
                reveal = cover.fraction,
                expanded = state.coverExpanded,
                onToggle = { onIntent(ProfileIntent.SetCoverExpanded(!state.coverExpanded)) },
                onEdit = { onIntent(ProfileIntent.OpenBaseEditor) }
            )
            ProfileIdentity(state.profile, onIntent)
            ProfilePanelsSection(state.profile) { onIntent(ProfileIntent.OpenCategoryEditor(it)) }
        }
    }
}
