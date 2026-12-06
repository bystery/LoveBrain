package com.lovebrain.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.ui.knowledge.CatalogEntry
import com.lovebrain.app.ui.knowledge.KnowledgeAssetImage
import com.lovebrain.app.ui.knowledge.KnowledgeCatalog

internal enum class ProfilePicker(val label: String) {
    MBTI("MBTI"), ZODIAC("星座");

    val options: List<CatalogEntry>
        get() = when (this) {
            MBTI -> KnowledgeCatalog.mbti
            ZODIAC -> KnowledgeCatalog.zodiac
        }

    fun find(value: String?): CatalogEntry? = options.firstOrNull { it.value == value }
}

private val mbtiGroups = listOf(
    "分析家" to listOf("INTJ", "INTP", "ENTJ", "ENTP"),
    "外交家" to listOf("INFJ", "INFP", "ENFJ", "ENFP"),
    "守护者" to listOf("ISTJ", "ISFJ", "ESTJ", "ESFJ"),
    "探险家" to listOf("ISTP", "ISFP", "ESTP", "ESFP")
)

@Composable
internal fun ProfileAssetPickerSheet(
    picker: ProfilePicker,
    selected: String?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
    dismissLabel: String = "关闭"
) {
    ProfileSheet(
        title = "选择${picker.label}",
        tag = "profile_asset_sheet",
        enabled = !saving,
        onDismiss = onDismiss,
        dismissLabel = dismissLabel,
        footer = {
            TextButton(
                onClick = { onSelect(null) },
                enabled = !saving && selected != null,
                modifier = Modifier.fillMaxWidth().padding(Spacing.xs)
            ) { Text("清空${picker.label}") }
        }
    ) {
        val groups = when (picker) {
            ProfilePicker.MBTI -> mbtiGroups.map { (title, values) ->
                title to values.map { value -> checkNotNull(picker.find(value)) { "图鉴缺少 MBTI $value" } }
            }
            ProfilePicker.ZODIAC -> listOf(null to picker.options)
        }
        groups.forEach { (title, options) ->
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                title?.let { ProfileFieldTitle(it) }
                options.chunked(4).forEach { entries ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        entries.forEach { entry ->
                            ProfileAssetOption(
                                entry = entry,
                                selected = entry.value == selected,
                                enabled = !saving,
                                modifier = Modifier.weight(1f),
                                onClick = { onSelect(entry.value) }
                            )
                        }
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
    val shape = RoundedCornerShape(MotionTokens.RadiusMd)
    Column(
        modifier.clip(shape).background(if (selected) palette.soft else palette.card)
            .border(1.dp, if (selected) palette.accent else palette.line, shape)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .testTag("profile_asset_${entry.value}").padding(Spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        KnowledgeAssetImage(entry.assetPath, Modifier.fillMaxWidth().height(64.dp), ContentScale.Fit)
        Text(entry.value, style = LoveBrainText.Subtitle, color = palette.dark, maxLines = 1)
        Text(
            if (entry.title == entry.value) entry.note else entry.title,
            style = LoveBrainText.Caption,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
