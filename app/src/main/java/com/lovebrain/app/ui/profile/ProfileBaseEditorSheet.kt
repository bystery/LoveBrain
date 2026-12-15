package com.lovebrain.app.ui.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.ui.knowledge.KnowledgeAssetImage
import com.lovebrain.app.ui.knowledge.RoleAvatar

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun ProfileBaseEditorSheet(
    editor: ProfileSheetMode.BaseEditor,
    saving: Boolean,
    error: String?,
    photos: ProfilePhotoPicker,
    onChangeDraft: ((ProfileDraft) -> ProfileDraft) -> Unit,
    onIntent: (ProfileIntent) -> Unit
) {
    var picker by rememberSaveable { mutableStateOf<ProfilePicker?>(null) }
    // 滚动状态留在子页切换之外：从内嵌 MBTI/星座选择器返回时停留在原位，不回顶。
    val baseScroll = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val sheetModifier = LocalProfileSheetMotionScope.current?.profileSheetMotion() ?: Modifier

    AnimatedContent(
        targetState = picker,
        modifier = sheetModifier,
        transitionSpec = {
            val forward = targetState != null
            val enter = fadeIn(
                tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)
            ) + slideInVertically(
                tween(LoveBrainMotion.COMPONENT_MS, easing = LoveBrainMotion.StandardEasing)
            ) { height -> if (forward) height / 10 else -height / 12 }
            val exit = fadeOut(
                tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)
            ) + slideOutVertically(
                tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)
            ) { height -> if (forward) -height / 12 else height / 10 }
            (enter togetherWith exit).using(null)
        },
        label = "profile base subpage"
    ) { localPicker ->
        if (localPicker != null) {
            CompositionLocalProvider(LocalProfileSheetMotionScope provides this) {
                ProfileAssetPickerSheet(
                    picker = localPicker,
                    selected = if (localPicker == ProfilePicker.MBTI) editor.draft.mbti else editor.draft.zodiac,
                    saving = saving,
                    onDismiss = { picker = null },
                    onSelect = { value ->
                        onChangeDraft {
                            if (localPicker == ProfilePicker.MBTI) it.copy(mbti = value) else it.copy(zodiac = value)
                        }
                        picker = null
                    },
                    dismissLabel = "返回资料"
                )
            }
        } else {
            // 只发关闭意图：有未保存修改时 VM 会先弹「放弃修改？」确认层，此刻不能提前作废在途的选图请求；
            // 暂存头像的清理由 ProfilePhotoPicker 按草稿引用关系结算，不靠这里。
            val dismiss = { onIntent(ProfileIntent.CloseSheet) }
            val ageInvalid = error != null && editor.draft.ageText.isNotBlank()
            ProfileSheet(
                title = "编辑资料",
                tag = "profile_base_sheet",
                enabled = !saving,
                onDismiss = dismiss,
                modifier = Modifier,
                scrollState = baseScroll,
                footer = {
                    ProfileSaveActions(saving, !saving && !photos.busy, error, dismiss) {
                        onIntent(ProfileIntent.SaveBaseDraft)
                    }
                }
            ) {
                val nameFocus = remember { FocusRequester() }
                val ageFocus = remember { FocusRequester() }
                val cityFocus = remember { FocusRequester() }
                val jobFocus = remember { FocusRequester() }
                ProfileDraftPreview(editor.draft)
                ProfileEditorField(
                    label = "昵称",
                    value = editor.draft.name,
                    enabled = !saving,
                    focusRequester = nameFocus,
                    onImeDone = { ageFocus.requestFocus() }
                ) { value -> onChangeDraft { it.copy(name = value.take(20)) } }
                ProfileAvatarRail(editor.draft, photos, !saving, onChangeDraft)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileEditorField(
                        label = "年龄",
                        value = editor.draft.ageText,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        tag = "profile_age",
                        hasError = ageInvalid,
                        focusRequester = ageFocus,
                        onImeDone = { cityFocus.requestFocus() }
                    ) { value ->
                        onChangeDraft { it.copy(ageText = value.take(3)) }
                    }
                    ProfileEditorField(
                        label = "城市",
                        value = editor.draft.city,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        focusRequester = cityFocus,
                        onImeDone = { jobFocus.requestFocus() }
                    ) { value ->
                        onChangeDraft { it.copy(city = value.take(20)) }
                    }
                }
                ProfileEditorField(
                    label = "职业 / 身份",
                    value = editor.draft.job,
                    enabled = !saving,
                    focusRequester = jobFocus,
                    onImeDone = { focusManager.clearFocus() }
                ) { value -> onChangeDraft { it.copy(job = value.take(30)) } }
                ProfileFieldTitle("人格与星座", "选填")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfilePicker.entries.forEach { option ->
                        val value = if (option == ProfilePicker.MBTI) editor.draft.mbti else editor.draft.zodiac
                        ProfileDraftAsset(option, value, !saving, Modifier.weight(1f)) {
                            focusManager.clearFocus()
                            picker = option
                        }
                    }
                }
                ProfileFieldTitle("个人标签", "选填")
                ProfileCatalog.groups(ProfileCategory.TAGS).forEach { group ->
                    ProfileChoiceGroupEditor(
                        group,
                        editor.tags[group.id].orEmpty(),
                        editor.customTags[group.id].orEmpty(),
                        !saving,
                        ProfileCategory.TAGS,
                        onIntent
                    )
                }
                ProfileIntroEditor(editor.draft.intro, !saving) { value -> onChangeDraft { it.copy(intro = value) } }
            }
        }
    }
}

@Composable
private fun ProfileDraftPreview(draft: ProfileDraft) {
    val palette = LoveBrainTheme.colors
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(140.dp, 100.dp).clip(RoundedCornerShape(11.dp)).background(palette.dusk)) {
            ProfilePortrait(draft.avatarIndex, draft.photoPath, Modifier.fillMaxSize())
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0.4f to Color.Transparent, 1f to palette.dusk.copy(alpha = 0.68f)
                    )
                )
            )
            Text(
                draft.name.ifBlank { "我的名字" },
                Modifier.align(Alignment.BottomStart).padding(9.dp),
                style = LoveBrainType.Body13.copy(
                    fontFamily = LoveBrainType.DisplaySerif, fontSize = 18.sp,
                    shadow = LoveBrainShadows.CoverText
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProfileDraftAsset(
    picker: ProfilePicker,
    value: String?,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val entry = picker.find(value)
    val shape = RoundedCornerShape(10.dp)
    ProfilePressButton(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        modifier = modifier
            .clip(shape)
            .background(if (enabled) palette.card else palette.disabledBg)
            .border(1.dp, if (enabled) palette.line else palette.line.copy(alpha = 0.6f), shape)
            .heightIn(min = 59.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(40.dp, 44.dp), contentAlignment = Alignment.Center) {
                if (entry == null) {
                    Icon(
                        if (picker == ProfilePicker.MBTI) LbIcons.BadgeBook else LbIcons.Sun,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (enabled) palette.action else palette.textHint
                    )
                } else {
                    KnowledgeAssetImage(entry.assetPath, Modifier.clip(ProfileArtworkShape), ContentScale.Fit)
                }
            }
            Text(
                entry?.value ?: "选择${picker.label}",
                Modifier.weight(1f),
                color = if (enabled) palette.dark else palette.textHint,
                style = LoveBrainType.Button,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                LbIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = if (enabled) palette.accent else palette.textHint
            )
        }
    }
}

@Composable
private fun ProfileEditorField(
    label: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    tag: String = "profile_field_$label",
    hasError: Boolean = false,
    focusRequester: FocusRequester? = null,
    onImeDone: (() -> Unit)? = null,
    onChange: (String) -> Unit
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ProfileFieldTitle(label)
        LbFieldInput(
            value = value,
            onValueChange = onChange,
            placeholder = label,
            modifier = Modifier.fillMaxWidth().testTag(tag),
            enabled = enabled,
            hasError = hasError,
            focusRequester = focusRequester,
            onImeDone = onImeDone,
            useCardSurface = true
        )
    }
}

@Composable
private fun ProfileAvatarRail(
    draft: ProfileDraft,
    photos: ProfilePhotoPicker,
    enabled: Boolean,
    onChangeDraft: ((ProfileDraft) -> ProfileDraft) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val lastAvatar = AssetRegistry.ROLE_AVATAR_PATHS.lastIndex
    val initialAvatar = if (draft.photoPath != null) lastAvatar else draft.avatarIndex.coerceIn(0, lastAvatar)
    ProfileFieldTitle("人物头像", "左右滑动")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val avatarWidth = (maxWidth - 21.dp) / 4
        val columnCount = (AssetRegistry.ROLE_AVATAR_PATHS.size + 1) / 2
        val uploadSelected = draft.photoPath != null
        val initialColumn = if (uploadSelected) columnCount else initialAvatar / 2
        LazyRow(
            state = rememberLazyListState(initialFirstVisibleItemIndex = (initialColumn - 3).coerceAtLeast(0)),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.testTag("profile_avatar_rail")
        ) {
            items(columnCount) { column ->
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (index in column * 2..minOf(column * 2 + 1, lastAvatar)) {
                        val isSelected = !uploadSelected && index == draft.avatarIndex
                        ProfileAvatarChoice(
                            "默认头像 ${index + 1}",
                            selected = isSelected,
                            enabled = enabled && !photos.busy,
                            modifier = Modifier.width(avatarWidth),
                            onClick = {
                                if (!isSelected) profileSelectionHaptic(haptics)
                                onChangeDraft { it.copy(avatarIndex = index, photoPath = null) }
                            }
                        ) { RoleAvatar(index, Modifier.fillMaxSize()) }
                    }
                }
            }
            item {
                ProfileAvatarChoice(
                    "上传自定义照片", uploadSelected, enabled && !photos.busy,
                    Modifier.width(avatarWidth), photos.launch
                ) {
                    if (uploadSelected) {
                        ProfilePortrait(draft.avatarIndex, draft.photoPath, Modifier.fillMaxSize())
                    } else {
                        val palette = LoveBrainTheme.colors
                        val uploadShape = RoundedCornerShape(5.dp)
                        Column(
                            Modifier
                                .fillMaxSize()
                                .clip(uploadShape)
                                .background(palette.soft)
                                .border(1.dp, palette.line.copy(alpha = 0.7f), uploadShape)
                                .padding(horizontal = 4.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                LbIcons.Plus, contentDescription = null,
                                modifier = Modifier.size(17.dp), tint = palette.action
                            )
                            Text(
                                if (photos.busy) "读取中" else "上传",
                                style = LoveBrainType.NavLabel,
                                color = palette.action,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
    if (draft.photoPath != null) {
        ProfileOptionPill("清除自定义照片", enabled && !photos.busy, icon = LbIcons.Trash) {
            onChangeDraft { it.copy(photoPath = null) }
        }
    }
    photos.error?.let { message ->
        val palette = LoveBrainTheme.colors
        val shape = RoundedCornerShape(9.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(palette.error.copy(alpha = 0.08f))
                .border(1.dp, palette.error.copy(alpha = 0.24f), shape)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("profile_photo_error"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                LbIcons.Info,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = palette.error
            )
            Text(
                text = message,
                color = palette.error,
                style = LoveBrainType.Body13.copy(fontSize = 12.sp)
            )
        }
    }
}

@Composable
private fun ProfileAvatarChoice(
    description: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier.height(74.dp).clip(shape).background(palette.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) palette.accent else palette.line, shape)
            .profileSelectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(3.dp).clip(RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun ProfileIntroEditor(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    ProfileFieldTitle("一句话简介")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        ProfileCatalog.introPresets.forEachIndexed { index, preset ->
            val isSelected = value == preset
            ProfileOptionPill(
                label = preset.replace('\n', ' '),
                selected = isSelected,
                enabled = enabled,
                modifier = Modifier.testTag("profile_intro_preset_$index")
            ) {
                if (!isSelected) profileSelectionHaptic(haptics)
                onChange(if (isSelected) "" else preset)
            }
        }
    }
    LbFieldInput(
        value = value,
        onValueChange = { onChange(it.take(100)) },
        placeholder = "用自己的话介绍自己",
        modifier = Modifier.fillMaxWidth().testTag("profile_intro"),
        enabled = enabled,
        maxLines = 3,
        useCardSurface = true
    )
}
