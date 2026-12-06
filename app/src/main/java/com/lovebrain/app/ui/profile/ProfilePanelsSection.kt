package com.lovebrain.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.KnowledgeAssetImage

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileIdentity(profile: UserProfile, onIntent: (ProfileIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val bio = listOf(
        profile.ageText.takeIf(String::isNotBlank)?.let { "${it}岁" }.orEmpty(),
        profile.city,
        profile.job
    ).filter(String::isNotBlank).joinToString(" · ")
    val tags = profile.selectedChoices(ProfileCategory.TAGS).take(5)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.xl, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Text(
            profile.name.ifBlank { "我的资料" },
            color = palette.dark,
            fontSize = 32.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (bio.isNotEmpty()) Text(bio, style = LoveBrainText.Body, color = palette.textSecondary)
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                tags.forEach { ProfileBadge(it) }
            }
        }
        Text(
            profile.intro.ifBlank { "用一句话介绍自己" },
            style = LoveBrainText.Body,
            color = if (profile.intro.isBlank()) palette.textSecondary else palette.dark
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ProfileIdentityCard(ProfilePicker.MBTI, profile.mbti, Modifier.weight(1f)) {
                onIntent(ProfileIntent.OpenMbtiPicker)
            }
            ProfileIdentityCard(ProfilePicker.ZODIAC, profile.zodiac, Modifier.weight(1f)) {
                onIntent(ProfileIntent.OpenZodiacPicker)
            }
        }
    }
}

@Composable
private fun ProfileIdentityCard(picker: ProfilePicker, value: String?, modifier: Modifier, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusLg)
    val entry = picker.find(value)
    Box(
        modifier.height(72.dp).clip(shape).background(palette.card).border(1.dp, palette.line, shape)
            .clickable(onClick = onClick).testTag("profile_picker_${picker.name.lowercase()}")
    ) {
        if (entry != null) {
            KnowledgeAssetImage(
                entry.assetPath,
                Modifier.align(Alignment.CenterEnd).size(66.dp),
                contentScale = ContentScale.Fit
            )
        }
        Column(Modifier.align(Alignment.CenterStart).padding(Spacing.md)) {
            Text(picker.label, style = LoveBrainText.Caption, color = palette.textSecondary)
            Text(entry?.value ?: "待选择", style = LoveBrainText.Subtitle, color = palette.textPrimary)
        }
    }
}

@Composable
internal fun ProfilePanelsSection(profile: UserProfile, onEdit: (ProfileCategory) -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        val categories = ProfileCategory.entries.filterNot { it == ProfileCategory.TAGS }
        val groups = listOf(categories.take(3), categories.drop(3))
        val shape = RoundedCornerShape(MotionTokens.RadiusXl)
        groups.forEach { group ->
            Column(Modifier.fillMaxWidth().clip(shape).background(palette.card).border(1.dp, palette.line, shape)) {
                group.forEach { category ->
                    ProfilePanelRow(category, profile.selectedChoices(category)) { onEdit(category) }
                    if (category != group.last()) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg).height(1.dp).background(palette.line))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfilePanelRow(category: ProfileCategory, choices: List<String>, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(Spacing.lg)
            .testTag("profile_category_${category.wireKey}"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(category.title, style = LoveBrainText.Subtitle, color = palette.dark)
            if (choices.isEmpty()) {
                Text("点击选择", style = LoveBrainText.Caption, color = palette.textSecondary)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    choices.take(3).forEach { ProfileBadge(it) }
                    if (choices.size > 3) ProfileBadge("+${choices.size - 3}")
                }
            }
        }
        Text("›", fontSize = 23.sp, color = palette.accent)
    }
}

@Composable
private fun ProfileBadge(text: String) {
    val palette = LoveBrainTheme.colors
    Text(
        text,
        Modifier.clip(CircleShape).background(palette.soft).padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        color = palette.dark,
        style = LoveBrainText.Caption,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

internal fun UserProfile.selectedChoices(category: ProfileCategory): List<String> {
    val selected = choices[category.wireKey].orEmpty()
    return ProfileCatalog.groups(category).flatMap { selected[it.id].orEmpty() }.distinct()
}
