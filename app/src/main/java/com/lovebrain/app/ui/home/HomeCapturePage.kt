package com.lovebrain.app.ui.home

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.AppConfig
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.ui.home.HomeSpec as Spec

private const val CAPTURE_COMPAT_TAG = "home7_capture_compat"
private val CardTitleStyle = HomeText.Small.copy(fontWeight = FontWeight.SemiBold)

private val DisclosureParagraphs = listOf(
    R.string.capture_disclosure_reads_events,
    R.string.capture_disclosure_rejects_sensitive,
    R.string.capture_disclosure_sends_provider,
    R.string.capture_disclosure_writes_kb,
    R.string.capture_disclosure_no_autoclick
)

/** 首页「截屏采集」二级页：单页直出总开关、v2 零后台监控隐私披露、无障碍权限与 Android 11+ 环境检测。 */
@Composable
fun HomeCapturePage(
    state: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    supportsScreenshotCapture: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
) {
    HomeSubPage(
        title = stringResource(R.string.home7_page_capture),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_capture_en)
    ) {
        HeroPanel(
            // 资源串里带换行，Hero 眉标只画单行，避免多占一行高度
            eyebrow = stringResource(R.string.home7_capture_hero_eyebrow).replace('\n', ' '),
            title = stringResource(R.string.home7_capture_hero_title),
            body = stringResource(R.string.home7_capture_hero_body),
            artPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
            modifier = Modifier.padding(bottom = Spec.HERO_BOTTOM)
        )
        val effectiveCapture = if (supportsScreenshotCapture == state.capture.supportsScreenshotCapture) {
            state.capture
        } else {
            state.capture.copy(supportsScreenshotCapture = supportsScreenshotCapture)
        }
        CaptureStatusPanel(
            capture = effectiveCapture,
            onIntent = onIntent
        )
        CapturePermissionsSection(
            capture = effectiveCapture,
            supportsScreenshotCapture = supportsScreenshotCapture,
            onIntent = onIntent
        )
    }
}

/** 只报「离可用还差的第一件」；有效开启优先于任何缺口，否则开着时还会显示「待授权」。 */
@Composable
private fun captureStateWord(
    capture: CaptureUiState,
    supportsScreenshotCapture: Boolean
): String = stringResource(
    when {
        !supportsScreenshotCapture -> R.string.home7_capture_state_unsupported
        capture.effectiveEnabled -> R.string.home7_capture_state_on
        !capture.consentAgreed -> R.string.home7_capture_state_consent
        !capture.permissions.accessibilityGranted -> R.string.home7_capture_state_a11y
        else -> R.string.home7_capture_state_off
    }
)

/** 15dp 圆角卡底行；[onTap] 为空即整卡不可点，可点态挂统一 `loveBrainPress` 物理按压，不叠波纹。 */
@Composable
private fun CardRow(
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .then(
                if (onTap != null) {
                    Modifier
                        .loveBrainPress(true)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = onTap
                        )
                } else {
                    Modifier
                }
            )
            .padding(Spec.PANEL_PADDING),
        horizontalArrangement = Arrangement.spacedBy(Spec.ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/**
 * 截屏采集开关面板：图标底座 + 「截屏采集」状态读数 + 右端紧凑开关。
 * 开关画的是有效态而非用户意愿：缺披露同意 / 缺无障碍 / 低于 Android 11 时开关必须显示为关。
 */
@Composable
private fun CaptureStatusPanel(capture: CaptureUiState, onIntent: (HomeIntent) -> Unit) {
    CardRow(modifier = Modifier.padding(bottom = Spec.PANEL_BOTTOM)) {
        IconBox(LbIcons.Capture)
        TitleSubtitle(
            title = stringResource(R.string.home7_capture_allow),
            subtitle = captureStateWord(capture, capture.supportsScreenshotCapture),
            titleStyle = CardTitleStyle,
            subtitleStyle = HomeText.Caption
        )
        // `toggleable` 落在轨道自身，读屏与测试是同一个节点
        HomeSwitch(
            checked = capture.effectiveEnabled,
            onCheckedChange = { onIntent(HomeIntent.ToggleCapture) },
            enabled = capture.supportsScreenshotCapture,
            modifier = Modifier.testTag(HomeTags.CAPTURE_SWITCH)
        )
    }
}

/** 卡片行共用的「标题 + 副文案」列，占满剩余宽度。 */
@Composable
private fun RowScope.TitleSubtitle(
    title: String,
    subtitle: String,
    titleStyle: TextStyle,
    subtitleStyle: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE
) {
    val palette = LoveBrainTheme.colors
    Column(modifier.weight(1f)) {
        Text(title, style = titleStyle, color = Spec.stateText(palette), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = subtitleStyle, color = Spec.subText(palette), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** 13dp 圆角 soft 底的说明面板（授权披露 / 诊断读数共用）。 */
@Composable
private fun SoftPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.FORM_GROUP_RADIUS)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.soft)
            .border(1.dp, palette.line, shape)
            .padding(Spec.CARD_INNER_PADDING),
        content = content
    )
}

@Composable
private fun CapturePermissionsSection(
    capture: CaptureUiState,
    supportsScreenshotCapture: Boolean,
    onIntent: (HomeIntent) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var showConsent by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val a11yGranted = capture.permissions.accessibilityGranted
    val consentAgreed = capture.consentAgreed
    val toggleConsent: () -> Unit = { showConsent = !showConsent }
    val requestA11y: () -> Unit = { onIntent(HomeIntent.RequestAccessibilityPermission) }
    Column {
        if (!supportsScreenshotCapture) {
            PermissionRow(
                icon = LbIcons.Info,
                title = stringResource(R.string.home7_capture_compat_title),
                subtitle = stringResource(R.string.home7_capture_compat_desc),
                badge = stringResource(R.string.home7_capture_compat_badge),
                tone = TagTone.WARN,
                modifier = Modifier.testTag(CAPTURE_COMPAT_TAG)
            )
        }
        PermissionRow(
            icon = LbIcons.ShieldCheck,
            title = stringResource(R.string.home7_perm_consent),
            subtitle = stringResource(if (consentAgreed) R.string.home7_perm_consent_agreed else R.string.home7_perm_consent_pending),
            badge = stringResource(if (consentAgreed) R.string.home7_perm_consent_badge_agreed else R.string.home7_perm_consent_badge_pending),
            tone = if (consentAgreed) TagTone.GOOD else TagTone.WARN,
            // 已同意后仍可点开回看，只是不再重新征求同意
            modifier = Modifier.testTag(HomeTags.CONSENT_REVIEW),
            onTap = toggleConsent
        )
        if (showConsent) {
            ConsentPanel(
                agreed = consentAgreed,
                onCancel = { showConsent = false },
                onAgree = {
                    LoveBrainHaptics.confirm(haptics)
                    onIntent(HomeIntent.AcceptCaptureConsent(AppConfig.CAPTURE_DISCLOSURE_VERSION))
                    if (supportsScreenshotCapture && !a11yGranted) {
                        onIntent(HomeIntent.RequestAccessibilityPermission)
                    }
                    showConsent = false
                },
                // 披露面板展开时与上下两行各留一行的间距
                modifier = Modifier.padding(bottom = Spec.ROW_BOTTOM)
            )
        }
        PermissionRow(
            icon = LbIcons.ShieldCheck,
            title = stringResource(R.string.home7_perm_a11y),
            subtitle = stringResource(if (a11yGranted) R.string.home7_perm_a11y_granted else R.string.home7_perm_a11y_pending),
            badge = stringResource(if (a11yGranted) R.string.home7_perm_a11y_badge_granted else R.string.home7_perm_a11y_badge_go),
            tone = if (a11yGranted) TagTone.GOOD else TagTone.WARN,
            // 锚点只挂在「去授权」这一可点态上；行距由 PermissionRow 自己的 ROW_BOTTOM 收口，这里不再叠
            modifier = if (a11yGranted) Modifier else Modifier.testTag(HomeTags.A11Y_GO),
            onTap = if (a11yGranted) null else requestA11y
        )
        DiagnosticsPanel(
            diagnostics = capture.diagnostics,
            expanded = showDiagnostics,
            onToggle = { showDiagnostics = !showDiagnostics }
        )
    }
}

@Composable
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    badge: String,
    tone: TagTone,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null
) {
    // 行距由行自带，省掉外层统一间隔
    CardRow(modifier = modifier.padding(bottom = Spec.ROW_BOTTOM), onTap = onTap) {
        IconBox(icon)
        TitleSubtitle(title = title, subtitle = subtitle, titleStyle = CardTitleStyle, subtitleStyle = HomeText.Caption)
        Pill(text = badge, tone = tone)
    }
}

/** 自绘内联面板而非 AlertDialog：内弹窗禁用系统对话框是本工程的输入法安全红线。 */
@Composable
private fun ConsentPanel(agreed: Boolean, onCancel: () -> Unit, onAgree: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    SoftPanel(Modifier.testTag(HomeTags.CONSENT_PANEL).then(modifier)) {
        Text(stringResource(R.string.capture_disclosure_title), style = HomeText.PageTitle, color = palette.dark)
        DisclosureParagraphs.forEach { textRes ->
            Spacer(Modifier.height(Spacing.sm))
            Text(stringResource(textRes), style = HomeText.Small.copy(lineHeight = 18.sp), color = Spec.subText(palette))
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (agreed) {
                // 回看态：已经同意过，不再二次征求，只让关掉面板
                Text(
                    stringResource(R.string.home7_perm_consent_agreed),
                    style = HomeText.Small,
                    color = Spec.subText(palette),
                    modifier = Modifier.weight(1f)
                )
                SecondaryButton(text = stringResource(R.string.home7_page_close), onClick = onCancel, modifier = Modifier.weight(1f))
            } else {
                SecondaryButton(text = stringResource(R.string.a11y_action_cancel), onClick = onCancel, modifier = Modifier.weight(1f))
                PrimaryButton(text = stringResource(R.string.capture_disclosure_agree), onClick = onAgree, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** 只读诊断读数：只有服务存活、拒因与未启动丢弃计数，绝不展示任何截屏内容或聊天正文。 */
@Composable
private fun DiagnosticsPanel(diagnostics: CaptureRuntimeDiagnostics, expanded: Boolean, onToggle: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val unknown = stringResource(R.string.cost_unknown)
    val yes = stringResource(R.string.home7_capture_diag_yes)
    val no = stringResource(R.string.home7_capture_diag_no)
    val readings = listOf(
        stringResource(R.string.home7_capture_diag_service) to if (diagnostics.isServiceRunning) yes else no,
        stringResource(R.string.home7_capture_diag_reject) to (diagnostics.lastRejectReason ?: unknown),
        stringResource(R.string.home7_capture_diag_dropped) to diagnostics.serviceDownDropCount.toString()
    )
    SoftPanel {
        PressScaleBox(
            onClick = onToggle,
            role = androidx.compose.ui.semantics.Role.Button,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.DIAGNOSTICS_TOGGLE)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home7_capture_diagnostics),
                    style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold),
                    color = Spec.stateText(palette),
                    modifier = Modifier.weight(1f)
                )
                Text(if (expanded) "−" else "+", style = HomeText.Body, color = Spec.subText(palette))
            }
        }
        if (expanded) {
            readings.forEach { (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    // Why 弹性权重给标签而不是值：带 weight 的子项会先量满剩余宽度，无权重的一侧只剩最小宽度。
                    Text(label, style = HomeText.Small, color = Spec.stateText(palette), modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Spacing.md))
                    // 拒因是英文标识（consent_pending / secure_window …），不许它被折行或截断
                    Text(value, style = HomeText.Caption, color = Spec.subText(palette), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
