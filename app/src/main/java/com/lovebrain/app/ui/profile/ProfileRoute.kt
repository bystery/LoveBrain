package com.lovebrain.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.profile.ProfileEffect
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.feature.profile.ProfileUiState
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.ui.shell.SHELL_CONSUMES_STATUS_BAR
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
    val screenSemantics = if (state.hasOpenModal) Modifier.clearAndSetSemantics { } else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().then(screenSemantics)) {
        val topInset = profileTopInset()
        val scroll = rememberScrollState()
        val cover = rememberProfileCoverReveal(state.coverExpanded) {
            onIntent(ProfileIntent.SetCoverExpanded(it))
        }
        val full = (maxHeight - 38.dp).coerceAtLeast(topInset)
        val rest = minOf(maxHeight * 0.48f, full - 65.dp).coerceAtLeast(topInset)
        val coverHeight = rest + (full - rest) * cover.fraction
        val scrollDistance = with(LocalDensity.current) { scroll.value.toDp() }

        ProfileWallpaper(state.profile, seam = coverHeight - scrollDistance, topInset = topInset)
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = topInset)
                .nestedScroll(cover.connection)
                .verticalScroll(scroll, enabled = !state.hasOpenModal)
                .heightIn(min = (maxHeight - topInset).coerceAtLeast(0.dp))
        ) {
            Spacer(
                Modifier.fillMaxWidth().height(coverHeight - topInset).testTag("profile_cover")
                    .clickable(
                        enabled = !state.hasOpenModal,
                        role = Role.Button,
                        onClickLabel = if (state.coverExpanded) "收起封面" else "展开封面"
                    ) { onIntent(ProfileIntent.SetCoverExpanded(!state.coverExpanded)) }
            )
            ProfileIdentity(state.profile, onIntent)
            ProfilePanelsSection(state.profile) { onIntent(ProfileIntent.OpenCategoryEditor(it)) }
            Spacer(
                Modifier.weight(1f).fillMaxWidth().background(LoveBrainTheme.colors.paper)
                    .testTag("profile_paper_tail")
            )
        }

        if (scrollDistance < 60.dp && !state.hasOpenModal) {
            ProfileEditPill(
                Modifier.align(Alignment.TopEnd).padding(top = topInset + 15.dp, end = 15.dp)
            ) { onIntent(ProfileIntent.OpenBaseEditor) }
        }
    }
}

// 壳层交还安全区后，壁纸与遮罩继续全出血，只有前景控件避开状态栏。
@Composable
internal fun profileTopInset(): Dp =
    if (SHELL_CONSUMES_STATUS_BAR) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
