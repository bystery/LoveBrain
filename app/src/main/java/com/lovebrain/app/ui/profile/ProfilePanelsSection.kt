package com.lovebrain.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.CatalogSymbol
import com.lovebrain.app.ui.knowledge.CatalogSymbolSkin

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileIdentity(profile: UserProfile, onIntent: (ProfileIntent) -> Unit) {
    val haptics = rememberProfileHaptics()
    val bio = listOfNotNull(
        profile.ageText.takeIf(String::isNotBlank)?.let { "${it}岁" },
        profile.city.takeIf(String::isNotBlank),
        profile.job.takeIf(String::isNotBlank)
    ).joinToString(" · ")

    Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 15.dp, top = 10.dp, bottom = 16.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfilePicker.entries.forEach { picker ->
                CatalogSymbol(
                    kind = picker.kind,
                    value = if (picker == ProfilePicker.MBTI) profile.mbti else profile.zodiac,
                    skin = ProfileSymbolSkin,
                    artSize = 56.dp,
                    onClick = {
                        profileSelectionHaptic(haptics)
                        onIntent(if (picker == ProfilePicker.MBTI) ProfileIntent.OpenMbtiPicker else ProfileIntent.OpenZodiacPicker)
                    },
                    modifier = Modifier
                        .width(72.dp)
                        .loveBrainPress()
                        .testTag("profile_picker_${picker.name.lowercase()}")
                )
            }
        }
        if (profile.intro.isNotBlank()) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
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

/**
 * 《我的》页展牌皮肤：暮色底上的白字，无底板无描边。
 * 结构、字阶、图的圆角与金边全部在共享的 [CatalogSymbol] 与 [CatalogSymbolSpec] 里，这里只给颜色。
 */
internal val ProfileSymbolSkin = CatalogSymbolSkin(
    ink = Color.White,
    subInk = Color.White.copy(alpha = 0.73f),
    plate = null,
    plateBorder = null
)

internal val ProfilePanelFadeDepth = 158.dp

@Composable
internal fun ProfilePanelsSection(profile: UserProfile, onEdit: (ProfileCategory) -> Unit) {
    val palette = LoveBrainTheme.colors
    val fadeDepth = with(LocalDensity.current) { ProfilePanelFadeDepth.toPx() }
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(
            0f to palette.dusk, 0.55f to palette.wall, 1f to palette.paper, endY = fadeDepth
        )).padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        val categories = listOf(ProfileCategory.TAGS) + ProfileCategory.entries.filter { it != ProfileCategory.TAGS }
        listOf(categories.take(3), categories.drop(3)).forEach { group ->
            Column(
                Modifier.fillMaxWidth()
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
    val interaction = remember { MutableInteractionSource() }
    val icon = when (category) {
        ProfileCategory.INTERESTS -> LbIcons.Heart
        ProfileCategory.FAMILY -> LbIcons.Family
        ProfileCategory.EXPERIENCE -> LbIcons.OpenBook
        ProfileCategory.VALUES -> LbIcons.Compass
        ProfileCategory.HABITS -> LbIcons.Sun
        ProfileCategory.TAGS -> LbIcons.Tag
    }
    Row(
        Modifier.fillMaxWidth()
            .profileSelectablePress(enabled = true, interactionSource = interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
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
                style = LoveBrainType.Body13.copy(fontSize = 14.sp, fontWeight = FontWeight(650)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (choices.isEmpty()) {
                Text(
                    "点击选择",
                    style = LoveBrainType.Button.copy(fontWeight = FontWeight.Normal),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
