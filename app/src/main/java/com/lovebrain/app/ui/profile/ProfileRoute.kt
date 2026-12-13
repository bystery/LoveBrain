package com.lovebrain.app.ui.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.profile.ProfileEffect
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.feature.profile.ProfileUiState
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import com.lovebrain.app.viewmodel.ProfileViewModel

/** Reports the icon contrast for the visible profile top surface. True requests dark icons. */
@Composable
fun ProfileRoute(
    viewModel: ProfileViewModel,
    onStatusBarDarkIconsChange: (Boolean) -> Unit = {}
) {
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
        ProfileScreen(state, viewModel::dispatch, onStatusBarDarkIconsChange)
        // 「放弃修改？」确认层叠在抽屉之上时，抽屉整棵子树对读屏让位：只能触达确认层的两个动作，
        // 不能先点到被遮住的「保存修改」。清除挂在 AnimatedContent（抽屉的祖先）上才盖得住；
        // 与 confirmDiscard 同步开关，「继续编辑」后抽屉没换页，立刻恢复可触达。底页由 ProfileScreen 的 hasOpenModal 分支负责。
        AnimatedContent(
            targetState = state.sheet,
            contentKey = { it::class },
            modifier = if (state.confirmDiscard) Modifier.clearAndSetSemantics { } else Modifier,
            transitionSpec = {
                (EnterTransition.None togetherWith fadeOut(tween(LoveBrainMotion.EXIT_MS))).using(null)
            },
            label = "profile sheet"
        ) { sheet ->
            val disabled = state.saving || sheet::class != state.sheet::class
            when (sheet) {
                ProfileSheetMode.Closed -> Unit
                is ProfileSheetMode.BaseEditor -> ProfileBaseEditorSheet(
                    editor = sheet,
                    saving = disabled,
                    error = state.error,
                    photos = photos,
                    onChangeDraft = { transform -> viewModel.updateDraft(transform) },
                    onIntent = viewModel::dispatch
                )
                is ProfileSheetMode.CategoryEditor -> ProfileCategorySheet(
                    editor = sheet,
                    saving = disabled,
                    error = state.error,
                    onIntent = viewModel::dispatch
                )
                ProfileSheetMode.MbtiPicker -> ProfileAssetPickerSheet(
                    picker = ProfilePicker.MBTI,
                    selected = state.profile.mbti,
                    saving = disabled,
                    onDismiss = { viewModel.dispatch(ProfileIntent.CloseSheet) },
                    onSelect = { viewModel.dispatch(ProfileIntent.SelectMbti(it)) }
                )
                ProfileSheetMode.ZodiacPicker -> ProfileAssetPickerSheet(
                    picker = ProfilePicker.ZODIAC,
                    selected = state.profile.zodiac,
                    saving = disabled,
                    onDismiss = { viewModel.dispatch(ProfileIntent.CloseSheet) },
                    onSelect = { viewModel.dispatch(ProfileIntent.SelectZodiac(it)) }
                )
            }
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).padding(Spacing.md))
        if (state.confirmDiscard) {
            ProfileDiscardConfirm(
                title = if (state.sheet is ProfileSheetMode.CategoryEditor) "放弃未保存的选择？" else "放弃未保存的修改？",
                body = "关闭后刚才的修改不会保留。",
                onKeepEditing = { viewModel.dispatch(ProfileIntent.KeepEditing) },
                // 明确放弃才取消在途的选图请求；已选进草稿的暂存头像由 ProfilePhotoPicker 按引用关系自行结算
                onDiscard = {
                    photos.invalidate()
                    viewModel.dispatch(ProfileIntent.DiscardEdits)
                }
            )
        }
    }
}

internal fun ProfileViewModel.updateDraft(transform: (ProfileDraft) -> ProfileDraft) {
    val editor = uiState.value.sheet as? ProfileSheetMode.BaseEditor ?: return
    dispatch(ProfileIntent.UpdateBaseDraft(transform(editor.draft)))
}

@Composable
internal fun ProfileScreen(
    state: ProfileUiState,
    onIntent: (ProfileIntent) -> Unit,
    onStatusBarDarkIconsChange: (Boolean) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val topInset = profileTopInset()
    val portrait = rememberPrivateAvatar(state.profile.photoPath)
    val canReveal = !state.profile.photoPath.isNullOrBlank()
    val reportStatusIcons by rememberUpdatedState(onStatusBarDarkIconsChange)
    DisposableEffect(Unit) { onDispose { reportStatusIcons(false) } }
    val screenSemantics = if (state.hasOpenModal) Modifier.clearAndSetSemantics { } else Modifier

    BoxWithConstraints(Modifier.fillMaxSize().background(palette.paper).then(screenSemantics)) {
        val scroll = rememberScrollState()
        val cover = key(state.profile.photoPath) {
            rememberProfileCoverReveal(canReveal && state.coverExpanded) {
                onIntent(ProfileIntent.SetCoverExpanded(it))
            }
        }
        val contentWidth = minOf(maxWidth, 680.dp)
        val scrollViewportHeight = (maxHeight - topInset).coerceAtLeast(0.dp)
        val full = minOf(contentWidth * 1.33f, maxHeight - 38.dp).coerceAtLeast(topInset)
        val compact = minOf(topInset + 66.dp, maxHeight.coerceAtLeast(topInset))
        val rest = minOf(contentWidth * 0.86f, full - 65.dp)
            .coerceAtLeast(minOf(compact, full))
        val coverHeight = if (canReveal) rest + (full - rest) * cover.fraction else compact
        val coverAction = if (canReveal && full > rest && !state.hasOpenModal) {
            Modifier.clickable(
                role = Role.Button,
                onClickLabel = if (state.coverExpanded) "收起封面" else "展开封面"
            ) { onIntent(ProfileIntent.SetCoverExpanded(!state.coverExpanded)) }
        } else Modifier
        val density = LocalDensity.current
        val scrollDistance = with(density) { scroll.value.toDp() }
        var identityHeight by remember { mutableIntStateOf(0) }
        val identityDepth = with(density) { identityHeight.toDp() }
        val panelScroll = scrollDistance - (coverHeight - topInset) - identityDepth
        val topColor = if (panelScroll <= 0.dp) palette.dusk else {
            val progress = (panelScroll / ProfilePanelFadeDepth).coerceAtMost(1f)
            if (progress <= 0.55f) lerp(palette.dusk, palette.wall, progress / 0.55f)
            else lerp(palette.wall, palette.paper, (progress - 0.55f) / 0.45f)
        }
        val darkIcons = topColor.luminance() > 0.179f
        LaunchedEffect(darkIcons) { reportStatusIcons(darkIcons) }

        Box(Modifier.align(Alignment.TopCenter).widthIn(max = contentWidth).fillMaxSize().clipToBounds()) {
            ProfileWallpaper(portrait, seam = coverHeight - scrollDistance, coverHeight = coverHeight, topInset = topInset)
            Column(
                Modifier.fillMaxSize().padding(top = topInset)
                    .then(if (canReveal && full > rest && !state.hasOpenModal) {
                        Modifier.nestedScroll(cover.connection)
                    } else Modifier)
                    .verticalScroll(scroll, enabled = !state.hasOpenModal)
                    .heightIn(min = scrollViewportHeight)
            ) {
                Spacer(
                    Modifier.fillMaxWidth().height(coverHeight - topInset).testTag("profile_cover")
                        .then(coverAction)
                )
                Box(Modifier.fillMaxWidth().onSizeChanged { identityHeight = it.height }) {
                    ProfileIdentity(state.profile, onIntent)
                }
                ProfilePanelsSection(state.profile) { onIntent(ProfileIntent.OpenCategoryEditor(it)) }
                Spacer(
                    Modifier.weight(1f).fillMaxWidth().background(palette.paper)
                        .testTag("profile_paper_tail")
                )
            }

            if (scrollDistance < 60.dp && !state.hasOpenModal) {
                ProfileEditPill(
                    Modifier.align(Alignment.TopEnd).padding(top = topInset + 9.dp, end = 15.dp)
                ) { onIntent(ProfileIntent.OpenBaseEditor) }
            }
        }
        Spacer(Modifier.fillMaxWidth().height(topInset).background(topColor))
    }
}

// 顶色覆盖状态栏区域，滚动内容从状态栏下方开始。
@Composable
internal fun profileTopInset(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
