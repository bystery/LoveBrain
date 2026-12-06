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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainElevation
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.KnowledgeAssetImage

// 09-lb-plan-a.css 的 #d8b98be6 细金边。
private val ProfileArtworkBorder = Color(0xE6D8B98B)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileIdentity(profile: UserProfile, onIntent: (ProfileIntent) -> Unit) {
    val bio = listOfNotNull(
        profile.ageText.takeIf(String::isNotBlank)?.let { "${it}岁" },
        profile.city.takeIf(String::isNotBlank),
        profile.job.takeIf(String::isNotBlank)
    ).joinToString(" · ")

    Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 15.dp, top = 10.dp, bottom = 16.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(bottom = 7.dp)
        ) {
            Text(
                profile.name.ifBlank { "我的资料" },
                modifier = Modifier.alignByBaseline(),
                color = Color.White,
                style = LoveBrainType.Body13.copy(
                    fontFamily = LoveBrainType.DisplaySerif, fontWeight = FontWeight.Medium,
                    fontSize = 33.sp, lineHeight = 38.sp, letterSpacing = 1.9.sp,
                    shadow = LoveBrainShadows.CoverText
                )
            )
            if (bio.isNotEmpty()) {
                Text(
                    bio, Modifier.alignByBaseline(), color = Color.White.copy(alpha = 0.9f),
                    style = LoveBrainType.Body13.copy(fontSize = 12.sp, letterSpacing = 0.55.sp)
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProfileIdentityCopy(profile, Modifier.weight(1f))
            Row(Modifier.width(120.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ProfileIdentityArt(ProfilePicker.MBTI, profile.mbti, Modifier.weight(1f)) {
                    onIntent(ProfileIntent.OpenMbtiPicker)
                }
                ProfileIdentityArt(ProfilePicker.ZODIAC, profile.zodiac, Modifier.weight(1f)) {
                    onIntent(ProfileIntent.OpenZodiacPicker)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileIdentityCopy(profile: UserProfile, modifier: Modifier) {
    val tags = profile.selectedChoices(ProfileCategory.TAGS).take(5)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                tags.forEach {
                    Text(
                        it, Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        color = Color.White, style = LoveBrainType.NavLabel
                    )
                }
            }
        }
        if (profile.intro.isNotBlank()) {
            Box {
                Text(
                    "“", color = Color.White.copy(alpha = 0.68f),
                    style = LoveBrainType.Body13.copy(fontFamily = LoveBrainType.DisplaySerif, fontSize = 19.sp)
                )
                Text(
                    profile.intro, Modifier.padding(start = 12.dp), color = Color.White.copy(alpha = 0.91f),
                    style = LoveBrainType.Body13.copy(
                        fontFamily = LoveBrainType.DisplaySerif, lineHeight = 24.sp, letterSpacing = 0.65.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun ProfileIdentityArt(picker: ProfilePicker, value: String?, modifier: Modifier, onClick: () -> Unit) {
    val entry = picker.find(value)
    Column(
        modifier.clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = "选择${picker.label}", onClick = onClick)
            .testTag("profile_picker_${picker.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
            if (entry == null) {
                Icon(
                    if (picker == ProfilePicker.MBTI) LbIcons.BadgeBook else LbIcons.Sun,
                    contentDescription = null, modifier = Modifier.size(34.dp),
                    tint = Color.White.copy(alpha = 0.73f)
                )
            } else {
                KnowledgeAssetImage(
                    entry.assetPath,
                    Modifier.size(56.dp).clip(ProfileArtworkShape)
                        .border(1.dp, ProfileArtworkBorder, ProfileArtworkShape),
                    ContentScale.FillBounds
                )
            }
        }
        Text(
            entry?.title?.takeIf { picker == ProfilePicker.ZODIAC } ?: entry?.value ?: picker.label,
            style = LoveBrainType.NavLabelActive, color = Color.White, textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun ProfilePanelsSection(profile: UserProfile, onEdit: (ProfileCategory) -> Unit) {
    val palette = LoveBrainTheme.colors
    val fadeDepth = with(LocalDensity.current) { 158.dp.toPx() }
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(
            0f to palette.dusk, 0.55f to palette.wall, 1f to palette.paper, endY = fadeDepth
        )).padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        val categories = ProfileCategory.entries.filterNot { it == ProfileCategory.TAGS }
        listOf(categories.take(3), categories.drop(3)).forEach { group ->
            Column(
                Modifier.fillMaxWidth().shadow(LoveBrainElevation.Card, shape)
                    .clip(shape).background(palette.card).border(1.dp, palette.line, shape)
            ) {
                group.forEachIndexed { index, category ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
                    ProfilePanelRow(category, profile.selectedChoices(category)) { onEdit(category) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfilePanelRow(category: ProfileCategory, choices: List<String>, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val icon = when (category) {
        ProfileCategory.INTERESTS -> LbIcons.Heart
        ProfileCategory.FAMILY -> LbIcons.Family
        ProfileCategory.EXPERIENCE -> LbIcons.OpenBook
        ProfileCategory.VALUES -> LbIcons.Compass
        ProfileCategory.HABITS -> LbIcons.Sun
        ProfileCategory.TAGS -> LbIcons.Tag
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .testTag("profile_category_${category.wireKey}")
            .heightIn(min = 57.dp).padding(horizontal = 11.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(33.dp).background(palette.soft, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, Modifier.size(19.dp), tint = palette.action)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                category.title, color = palette.dark,
                style = LoveBrainType.Body13.copy(fontSize = 14.sp, fontWeight = FontWeight(650))
            )
            if (choices.isEmpty()) {
                Text("点击选择", style = LoveBrainType.Button.copy(fontWeight = FontWeight.Normal), color = palette.textSecondary)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val summary = choices.take(3) + if (choices.size > 3) listOf("+${choices.size - 3}") else emptyList()
                    summary.forEach {
                        Text(
                            it, Modifier.clip(CircleShape).background(palette.soft)
                                .border(1.dp, palette.line, CircleShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            color = palette.action, style = LoveBrainType.NavLabel
                        )
                    }
                }
            }
        }
        Icon(LbIcons.ChevronRight, contentDescription = null, Modifier.size(15.dp), tint = palette.accent)
    }
}

internal fun UserProfile.selectedChoices(category: ProfileCategory): List<String> {
    val selected = choices[category.wireKey].orEmpty()
    return ProfileCatalog.groups(category).flatMap { selected[it.id].orEmpty() }.distinct()
}
