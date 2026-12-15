package com.lovebrain.app.ui.profile

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.ui.knowledge.CatalogEntry
import com.lovebrain.app.ui.knowledge.CatalogSymbolSpec
import com.lovebrain.app.ui.knowledge.KnowledgeAssetImage
import com.lovebrain.app.ui.knowledge.KnowledgeCatalog
import com.lovebrain.app.ui.knowledge.catalogEmptyLabel

/** 选择器瓦片里的图鉴图圆角：与展牌图同一个共享规格，不在《我的》页另写一份。 */
internal val ProfileArtworkShape = CatalogSymbolSpec.ART_SHAPE

internal enum class ProfilePicker(val kind: CatalogKind) {
    MBTI(CatalogKind.MBTI), ZODIAC(CatalogKind.ZODIAC);

    /** 选择器标题、无障碍标签与展牌未选占位共用的名字，与图鉴键的空位文案同源。 */
    val label: String
        get() = catalogEmptyLabel(kind)

    val options: List<CatalogEntry>
        get() = KnowledgeCatalog.entries(kind)

    fun find(value: String?): CatalogEntry? = options.firstOrNull { it.value == value }
}

private val mbtiGroups = listOf(
    "分析家" to listOf("INTJ", "INTP", "ENTJ", "ENTP"),
    "外交家" to listOf("INFJ", "INFP", "ENFJ", "ENFP"),
    "守护者" to listOf("ISTJ", "ISFJ", "ESTJ", "ESFJ"),
    "探险家" to listOf("ISTP", "ISFP", "ESTP", "ESFP")
)

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun ProfileAssetPickerSheet(
    picker: ProfilePicker,
    selected: String?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
    dismissLabel: String = "关闭"
) {
    val haptics = rememberProfileHaptics()
    val sheetModifier = LocalProfileSheetMotionScope.current?.profileSheetMotion() ?: Modifier
    ProfileSheet(
        title = "选择${picker.label}",
        tag = "profile_asset_sheet",
        enabled = !saving,
        onDismiss = onDismiss,
        modifier = sheetModifier,
        dismissLabel = dismissLabel,
        footer = {
            ProfileSheetAction(
                label = "清空${picker.label}",
                enabled = !saving && selected != null,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            ) {
                if (selected != null) profileSelectionHaptic(haptics)
                onSelect(null)
            }
        }
    ) {
        val groups = when (picker) {
            ProfilePicker.MBTI -> mbtiGroups.map { (title, values) ->
                title to values.map { value -> checkNotNull(picker.find(value)) { "图鉴缺少 MBTI $value" } }
            }
            ProfilePicker.ZODIAC -> listOf(null to picker.options)
        }
        groups.forEach { (title, options) ->
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                title?.let { ProfileFieldTitle(it) }
                options.chunked(3).forEach { entries ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        entries.forEach { entry ->
                            val isSelected = entry.value == selected
                            ProfileAssetOption(
                                entry = entry,
                                selected = isSelected,
                                enabled = !saving,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (!isSelected) profileSelectionHaptic(haptics)
                                    onSelect(entry.value)
                                }
                            )
                        }
                        repeat(3 - entries.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileAssetOption(
    entry: CatalogEntry,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape).background(if (selected) palette.soft else palette.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) palette.action else palette.line, shape)
            .profileSelectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .testTag("profile_asset_${entry.value}").padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
            KnowledgeAssetImage(entry.assetPath, Modifier.clip(ProfileArtworkShape), ContentScale.Fit)
        }
        Text(entry.value, style = LoveBrainType.NavLabelActive, color = palette.dark, maxLines = 1)
        Text(
            if (entry.title == entry.value) entry.note else entry.title,
            style = LoveBrainType.NavLabel,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
