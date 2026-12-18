package com.lovebrain.app.ui.profile

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.BuildConfig
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileDiagnosticsSnapshot
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.CatalogSymbol
import com.lovebrain.app.ui.knowledge.CatalogSymbolSkin
import org.koin.compose.koinInject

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
                        onIntent(if (picker == ProfilePicker.MBTI) ProfileIntent.OpenMbtiPicker else ProfileIntent.OpenZodiacPicker)
                    },
                    modifier = Modifier
                        .width(72.dp)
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
internal fun ProfilePanelsSection(
    profile: UserProfile,
    diagnostics: ProfileDiagnosticsSnapshot = resolveProfileDiagnosticsSnapshot(
        state = ProfileDiagnosticsSnapshot(),
        captureRuntime = koinInject(),
        assistantService = koinInject()
    ),
    sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    currentUptimeMs: () -> Long = { android.os.SystemClock.uptimeMillis() },
    onEdit: (ProfileCategory) -> Unit
) {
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
        Spacer(Modifier.height(4.dp))
        ProfileDeveloperDiagnosticsDrawer(
            snapshot = diagnostics,
            sdkInt = sdkInt,
            currentUptimeMs = currentUptimeMs
        )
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

internal data class ProfileDiagnosticRow(
    val label: String,
    val value: String,
    val singleLineValue: Boolean = true
)

internal data class ProfileDiagnosticsLabels(
    val serviceLabel: String,
    val a11yPermLabel: String,
    val compatLabel: String,
    val rejectReasonLabel: String,
    val rejectTimeLabel: String,
    val droppedLabel: String,
    val unknownText: String,
    val yesText: String,
    val noText: String,
    val compatSupportedText: String,
    val compatUnsupportedText: String
)

internal fun resolveProfileDiagnosticsSnapshot(
    state: ProfileDiagnosticsSnapshot,
    captureRuntime: CaptureRuntimePort?,
    assistantService: AssistantServicePort?,
    sdkInt: Int = Build.VERSION.SDK_INT
): ProfileDiagnosticsSnapshot {
    val runtimeDiag = captureRuntime?.diagnostics()
    val runtimePerms = assistantService?.permissions?.value
    val runtimeSupports = captureRuntime?.supportsScreenshotCapture()
    val runtimeSdk = captureRuntime?.sdkInt()?.takeIf { it > 0 }
    val hasRuntime = captureRuntime != null || assistantService != null
    return ProfileDiagnosticsSnapshot(
        diagnostics = runtimeDiag ?: state.diagnostics,
        permissions = runtimePerms ?: state.permissions,
        supportsScreenshotCapture = when {
            runtimeSupports != null -> runtimeSupports
            hasRuntime || sdkInt <= 0 -> state.supportsScreenshotCapture
            else -> sdkInt >= 30
        },
        sdkInt = runtimeSdk ?: sdkInt.takeIf { it > 0 } ?: state.sdkInt
    )
}

internal fun formatRejectUptime(
    lastRejectUptimeMs: Long,
    currentUptimeMs: Long,
    unknownText: String
): String {
    if (lastRejectUptimeMs <= 0L) return unknownText
    if (currentUptimeMs <= 0L || currentUptimeMs < lastRejectUptimeMs) return unknownText
    val elapsedSec = (currentUptimeMs - lastRejectUptimeMs) / 1_000L
    return formatElapsedSeconds(elapsedSec)
}

internal fun formatElapsedSeconds(elapsedSec: Long): String {
    val safeSec = elapsedSec.coerceAtLeast(0L)
    return when {
        safeSec < 60L -> "${safeSec} 秒前"
        safeSec < 3_600L -> "${safeSec / 60L} 分钟前"
        else -> "${safeSec / 3_600L} 小时 ${(safeSec % 3_600L) / 60L} 分钟前"
    }
}

internal fun buildProfileDiagnosticsRows(
    snapshot: ProfileDiagnosticsSnapshot,
    labels: ProfileDiagnosticsLabels,
    currentUptimeMs: Long
): List<ProfileDiagnosticRow> = listOf(
    ProfileDiagnosticRow(
        label = labels.serviceLabel,
        value = if (snapshot.diagnostics.isServiceRunning) labels.yesText else labels.noText
    ),
    ProfileDiagnosticRow(
        label = labels.a11yPermLabel,
        value = if (snapshot.permissions.accessibilityGranted) labels.yesText else labels.noText
    ),
    ProfileDiagnosticRow(
        label = labels.compatLabel,
        value = if (snapshot.supportsScreenshotCapture) labels.compatSupportedText else labels.compatUnsupportedText,
        singleLineValue = false
    ),
    ProfileDiagnosticRow(
        label = labels.rejectReasonLabel,
        value = snapshot.diagnostics.lastRejectReason ?: labels.unknownText
    ),
    ProfileDiagnosticRow(
        label = labels.rejectTimeLabel,
        value = formatRejectUptime(snapshot.diagnostics.lastRejectUptimeMs, currentUptimeMs, labels.unknownText)
    ),
    ProfileDiagnosticRow(
        label = labels.droppedLabel,
        value = snapshot.diagnostics.serviceDownDropCount.toString()
    )
)

/**
 * 「我的」页底部深层「开发者诊断」折叠抽屉：默认低调收起，展开后展示无障碍服务存活、
 * 系统授权、系统兼容检测、最近拒截原因/时间与丢弃计数等只读信息，绝不落盘或展示正文。
 */
@Composable
internal fun ProfileDeveloperDiagnosticsDrawer(
    snapshot: ProfileDiagnosticsSnapshot,
    sdkInt: Int = Build.VERSION.SDK_INT,
    currentUptimeMs: () -> Long = { android.os.SystemClock.uptimeMillis() }
) {
    val palette = LoveBrainTheme.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val effectiveSdk = snapshot.sdkInt.takeIf { it > 0 } ?: sdkInt
    val labels = ProfileDiagnosticsLabels(
        serviceLabel = stringResource(R.string.home7_capture_diag_service),
        a11yPermLabel = stringResource(R.string.home7_capture_diag_a11y_perm),
        compatLabel = stringResource(R.string.home7_capture_diag_compat),
        rejectReasonLabel = stringResource(R.string.home7_capture_diag_reject),
        rejectTimeLabel = stringResource(R.string.home7_capture_diag_reject_time),
        droppedLabel = stringResource(R.string.home7_capture_diag_dropped),
        unknownText = stringResource(R.string.cost_unknown),
        yesText = stringResource(R.string.home7_capture_diag_yes),
        noText = stringResource(R.string.home7_capture_diag_no),
        compatSupportedText = stringResource(R.string.home7_capture_diag_compat_supported, effectiveSdk),
        compatUnsupportedText = stringResource(R.string.home7_capture_diag_compat_unsupported, effectiveSdk)
    )
    val rows = buildProfileDiagnosticsRows(
        snapshot = snapshot,
        labels = labels,
        currentUptimeMs = currentUptimeMs()
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.72f))
            .border(1.dp, palette.line.copy(alpha = 0.78f), shape)
            .testTag("profile_diagnostics_drawer")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .profileClickable(enabled = true, role = Role.Button) { expanded = !expanded }
                .testTag("profile_diagnostics_toggle")
                .heightIn(min = 50.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(palette.soft, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(LbIcons.Info, contentDescription = null, Modifier.size(17.dp), tint = palette.action)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.home7_capture_diagnostics),
                    color = palette.dark,
                    style = LoveBrainType.Body13.copy(fontSize = 13.sp, fontWeight = FontWeight(600)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.home7_capture_diagnostics_hint),
                    color = palette.textSecondary,
                    style = LoveBrainType.Body13.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (expanded) "−" else "+",
                color = palette.accent,
                style = LoveBrainType.Body13.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(LoveBrainMotion.SELECTION_MS, easing = LoveBrainMotion.StandardEasing)) + expandVertically(),
            exit = fadeOut(tween(LoveBrainMotion.EXIT_MS, easing = LoveBrainMotion.StandardEasing)) + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_diagnostics_content")
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            ) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
                Spacer(Modifier.height(8.dp))
                rows.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = row.label,
                            style = LoveBrainType.Body13.copy(fontSize = 12.sp),
                            color = palette.dark,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = row.value,
                            style = LoveBrainType.Body13.copy(fontSize = 12.sp),
                            color = palette.textSecondary,
                            maxLines = if (row.singleLineValue) 1 else 2,
                            softWrap = !row.singleLineValue,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHA})",
                    style = LoveBrainType.Body13.copy(fontSize = 10.sp),
                    color = palette.textHint
                )
            }
        }
    }
}
