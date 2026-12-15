package com.lovebrain.app.ui.home

import android.util.Log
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.lovebrain.app.model.CaptureTab
import com.lovebrain.app.ui.home.HomeSpec as Spec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "HomeCapturePage"
private val CardTitleStyle = HomeText.Small.copy(fontWeight = FontWeight.SemiBold)

private val DisclosureParagraphs = listOf(
    R.string.capture_disclosure_reads_events,
    R.string.capture_disclosure_purpose,
    R.string.capture_disclosure_sends_provider,
    R.string.capture_disclosure_writes_kb,
    R.string.capture_disclosure_no_autoclick
)

/** 首页「消息捕获」二级页：只渲染 [state]、把用户动作翻译成 [HomeIntent]，不持有任何业务状态。 */
@Composable
fun HomeCapturePage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val appContext = LocalContext.current.applicationContext
    var retryTick by remember { mutableIntStateOf(0) }
    var scan by remember { mutableStateOf<AppScan?>(null) }

    // 枚举走 binder IPC 且要逐包解码 label：放 IO，组合期不碰系统调用。
    LaunchedEffect(retryTick) {
        scan = AppScan.Loading
        scan = try {
            withContext(Dispatchers.IO) { scanLauncherApps(appContext) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Launcher app enumeration failed", e)
            AppScan.Failed
        }
    }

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
        CaptureStatusPanel(state = state, onIntent = onIntent)
        HomeSegmentTabs(
            options = CaptureTab.entries,
            selected = state.captureTab,
            label = { tab -> stringResource(if (tab == CaptureTab.SCOPE) R.string.home7_tab_scope else R.string.home7_tab_permissions) },
            onSelect = { onIntent(HomeIntent.SelectCaptureTab(it)) },
            modifier = Modifier.padding(bottom = Spec.SEG_BUTTON_BOTTOM)
        )
        when (state.captureTab) {
            CaptureTab.SCOPE -> ScopeTab(state = state, scan = scan, onRetry = { retryTick++ }, onIntent = onIntent)
            CaptureTab.PERMISSIONS -> PermissionsTab(capture = state.capture, onIntent = onIntent)
        }
    }
}

/** 只报「离可用还差的第一件」；有效开启优先于任何缺口，否则开着时还会显示「待授权」。 */
@Composable
private fun captureStateWord(capture: CaptureUiState): String = stringResource(
    when {
        capture.effectiveEnabled -> R.string.home7_capture_state_on
        !capture.consentAgreed -> R.string.home7_capture_state_consent
        !capture.permissions.accessibilityGranted -> R.string.home7_capture_state_a11y
        capture.settings.allowedPackageNames.isEmpty() -> R.string.home7_capture_state_scope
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
 * 捕获开关面板：图标底座 + 「允许捕获」读数 + 右端紧凑开关。
 * 开关画的是有效态而非用户意愿：缺同意 / 缺无障碍 / 没选应用时意愿可以已是开，但开关必须显示为关。
 */
@Composable
private fun CaptureStatusPanel(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    CardRow(modifier = Modifier.padding(bottom = Spec.PANEL_BOTTOM)) {
        IconBox(LbIcons.Capture)
        TitleSubtitle(
            title = stringResource(R.string.home7_capture_allow),
            subtitle = stringResource(
                R.string.home7_capture_scope_count,
                captureStateWord(state.capture),
                state.capture.settings.allowedPackageNames.size
            ),
            titleStyle = CardTitleStyle,
            subtitleStyle = HomeText.Caption
        )
        // `toggleable` 落在轨道自身，读屏与测试是同一个节点
        HomeSwitch(
            checked = state.capture.effectiveEnabled,
            onCheckedChange = { onIntent(HomeIntent.ToggleCapture) },
            modifier = Modifier.testTag(HomeTags.CAPTURE_SWITCH)
        )
    }
}

/** 卡片与应用行共用的「标题 + 副文案」列，占满剩余宽度。 */
@Composable
internal fun RowScope.TitleSubtitle(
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
private fun PermissionsTab(capture: CaptureUiState, onIntent: (HomeIntent) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var showConsent by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val a11yGranted = capture.permissions.accessibilityGranted
    val consentAgreed = capture.consentAgreed
    val toggleConsent: () -> Unit = { showConsent = !showConsent }
    val requestA11y: () -> Unit = { onIntent(HomeIntent.RequestAccessibilityPermission) }
    Column {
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
                    if (!a11yGranted) onIntent(HomeIntent.RequestAccessibilityPermission)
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

/** 只读诊断读数：只有数量与类别标签，绝不展示任何捕获到的消息正文。 */
@Composable
private fun DiagnosticsPanel(diagnostics: CaptureRuntimeDiagnostics, expanded: Boolean, onToggle: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val unknown = stringResource(R.string.cost_unknown)
    val yes = stringResource(R.string.home7_capture_diag_yes)
    val no = stringResource(R.string.home7_capture_diag_no)
    val readings = listOf(
        // 最后一行是「无障碍服务在跑、也确认了长按复制，但悬浮窗助手没启动而当场不记」的次数。
        // Why 措辞必须点明悬浮窗：写成「服务未运行」会与上一行「服务存活：是」自相矛盾，把排障引向重启无障碍
        stringResource(R.string.home7_capture_diag_service) to if (diagnostics.isServiceRunning) yes else no,
        stringResource(R.string.home7_capture_diag_declared) to
            if (diagnostics.declaredPackageNameCount == -1) unknown else diagnostics.declaredPackageNameCount.toString(),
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
                    // 之前权重在值那边，四个标签被压成几像素，真机上只能看到右边的数值、看不到标签名
                    // 标签字号不得低于 11sp：HomeCaptureTruthTest 以它估算「标签显示得下」
                    Text(label, style = HomeText.Small, color = Spec.stateText(palette), modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Spacing.md))
                    // 拒因是英文标识（allowlist_empty / consent_pending …），不许它被折行或截断
                    Text(value, style = HomeText.Caption, color = Spec.subText(palette), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
