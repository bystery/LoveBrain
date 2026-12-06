package com.lovebrain.app.ui.home

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.AppConfig
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.CaptureUiState
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.CaptureTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "HomeCapturePage"
private val CardTitleStyle = HomeText.Small.copy(fontWeight = FontWeight.SemiBold)
private val AppNameStyle = HomeText.Small.copy(fontSize = 13.sp, lineHeight = 18.sp)
private val DisclosureParagraphs = listOf(
    R.string.capture_disclosure_reads_events,
    R.string.capture_disclosure_purpose,
    R.string.capture_disclosure_sends_provider,
    R.string.capture_disclosure_writes_kb,
    R.string.capture_disclosure_no_autoclick
)

/** 包枚举的三格真实状态：读不出 ≠ 整机没有应用，合成一格就会对用户谎报「没有可授权的 App」。 */
private sealed interface AppScan {
    data object Loading : AppScan
    data object Failed : AppScan
    data class Loaded(val list: List<CaptureAppRow>) : AppScan
}

private data class CaptureAppRow(val packageName: String, val label: String)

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
            eyebrow = "YOUR PRIVACY\n/ CONTROL",
            title = stringResource(R.string.home7_capture_hero_title),
            body = stringResource(R.string.home7_capture_hero_body),
            artPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS)
        )
        Gap()
        CardRow {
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
            // 画的是有效态而非用户意愿：缺同意 / 缺无障碍 / 没选应用时意愿可以已是开，但开关必须显示为关。
            Switch(
                checked = state.capture.effectiveEnabled,
                onCheckedChange = { onIntent(HomeIntent.ToggleCapture) },
                modifier = Modifier.padding(start = Spacing.sm).testTag(HomeTags.CAPTURE_SWITCH)
            )
        }
        Gap()
        HomeSegmentTabs(
            options = CaptureTab.entries,
            selected = state.captureTab,
            label = { tab -> stringResource(if (tab == CaptureTab.SCOPE) R.string.home7_tab_scope else R.string.home7_tab_permissions) },
            onSelect = { onIntent(HomeIntent.SelectCaptureTab(it)) }
        )
        Gap()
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

/** 15dp 圆角卡底行（状态面板与权限两行同一档）；[onTap] 为空即整卡不可点，点击挂在裁剪之后涟漪才跟圆角。 */
@Composable
private fun CardRow(modifier: Modifier = Modifier, onTap: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.line, shape)
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(Spacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** 卡片与应用行共用的「标题 + 副文案」列，占满剩余宽度。 */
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
        Text(title, style = titleStyle, color = palette.dark, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(Spacing.xs))
        Text(subtitle, style = subtitleStyle, color = palette.textSecondary, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** 12dp 圆角 soft 底的说明面板（授权披露 / 诊断读数共用）。 */
@Composable
private fun SoftPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LoveBrainTheme.colors.soft).padding(Spacing.md),
        content = content
    )
}

@Composable
private fun ScopeTab(state: HomeUiState, scan: AppScan?, onRetry: () -> Unit, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        LbFieldInput(
            value = state.captureSearch,
            onValueChange = { onIntent(HomeIntent.UpdateCaptureSearch(it)) },
            placeholder = stringResource(R.string.capture_apps_search)
        )
        // null 是 LaunchedEffect 尚未跑到的那一帧，与 Loading 同格，免得首帧空白。
        when (val result = scan) {
            null, AppScan.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = Spacing.xl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
            }
            AppScan.Failed -> Column(Modifier.fillMaxWidth().padding(vertical = Spacing.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.home7_scope_scan_failed), style = HomeText.Small, color = palette.textSecondary)
                Spacer(Modifier.height(Spacing.sm))
                SecondaryButton(text = stringResource(R.string.home7_scope_scan_retry), onClick = onRetry)
            }
            is AppScan.Loaded -> ScopeAppList(apps = result.list, query = state.captureSearch, allowed = state.capture.settings.allowedPackageNames, onIntent = onIntent)
        }
    }
}

@Composable
private fun ScopeAppList(apps: List<CaptureAppRow>, query: String, allowed: Set<String>, onIntent: (HomeIntent) -> Unit) {
    val visible = apps.filter { it.label.contains(query, ignoreCase = true) }
    if (visible.isEmpty()) {
        // 整机没有可启动应用与搜索没命中是两件事，文案必须分开说。
        Text(
            text = stringResource(if (apps.isEmpty()) R.string.home7_scope_no_apps else R.string.capture_apps_no_results),
            style = HomeText.Small,
            color = LoveBrainTheme.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.lg)
        )
        return
    }
    Column {
        visible.forEach { row ->
            // 按包名保序：搜索词变化时行不串位，勾选动画与按压态不会落到别的应用上。
            key(row.packageName) {
                val isAllowed = allowed.contains(row.packageName)
                ScopeAppRow(row = row, allowed = isAllowed, onToggle = { onIntent(HomeIntent.SetCaptureScope(row.packageName, !isAllowed)) })
            }
        }
    }
}

@Composable
private fun ScopeAppRow(row: CaptureAppRow, allowed: Boolean, onToggle: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 7.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.card)
            // 整行承载勾选语义与点击，Checkbox 自身不接点击。
            .toggleable(value = allowed, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(palette.soft), contentAlignment = Alignment.Center) {
            // 取首个码点而非首个 UTF-16 单元：emoji 开头的应用名用 take(1) 会画出半个代理对。
            Text(String(Character.toChars(row.label.codePointAt(0))), style = HomeText.UtilityTitle, color = palette.dark)
        }
        TitleSubtitle(
            title = row.label,
            subtitle = stringResource(if (allowed) R.string.home7_scope_allowed else R.string.home7_scope_blocked),
            titleStyle = AppNameStyle,
            subtitleStyle = HomeText.Small,
            modifier = Modifier.padding(horizontal = 10.dp),
            maxLines = 1
        )
        Checkbox(checked = allowed, onCheckedChange = null)
    }
}

@Composable
private fun PermissionsTab(capture: CaptureUiState, onIntent: (HomeIntent) -> Unit) {
    var showConsent by remember { mutableStateOf(false) }
    val a11yGranted = capture.permissions.accessibilityGranted
    val consentAgreed = capture.consentAgreed
    val toggleConsent: () -> Unit = { showConsent = !showConsent }
    val requestA11y: () -> Unit = { onIntent(HomeIntent.RequestAccessibilityPermission) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PermissionRow(
            title = stringResource(R.string.home7_perm_consent),
            subtitle = stringResource(if (consentAgreed) R.string.home7_perm_consent_agreed else R.string.home7_perm_consent_pending),
            badge = stringResource(if (consentAgreed) R.string.home7_perm_consent_badge_agreed else R.string.home7_perm_consent_badge_pending),
            tone = if (consentAgreed) TagTone.GOOD else TagTone.WARN,
            // 已同意后这一行只是读数，不给点击动作。
            onTap = if (consentAgreed) null else toggleConsent
        )
        if (showConsent) {
            ConsentPanel(
                onCancel = { showConsent = false },
                onAgree = {
                    onIntent(HomeIntent.AcceptCaptureConsent(AppConfig.CAPTURE_DISCLOSURE_VERSION))
                    if (!a11yGranted) onIntent(HomeIntent.RequestAccessibilityPermission)
                    showConsent = false
                }
            )
        }
        PermissionRow(
            title = stringResource(R.string.home7_perm_a11y),
            subtitle = stringResource(if (a11yGranted) R.string.home7_perm_a11y_granted else R.string.home7_perm_a11y_pending),
            badge = stringResource(if (a11yGranted) R.string.home7_perm_a11y_badge_granted else R.string.home7_perm_a11y_badge_go),
            tone = if (a11yGranted) TagTone.GOOD else TagTone.WARN,
            // 锚点只挂在「去授权」这一可点态上。
            modifier = if (a11yGranted) Modifier else Modifier.testTag(HomeTags.A11Y_GO),
            onTap = if (a11yGranted) null else requestA11y
        )
        DiagnosticsPanel(diagnostics = capture.diagnostics)
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    badge: String,
    tone: TagTone,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null
) {
    CardRow(modifier = modifier, onTap = onTap) {
        TitleSubtitle(title = title, subtitle = subtitle, titleStyle = CardTitleStyle, subtitleStyle = HomeText.Caption)
        Pill(text = badge, tone = tone, modifier = Modifier.padding(start = Spacing.sm))
    }
}

/** 自绘内联面板而非 AlertDialog：内弹窗禁用系统对话框是本工程的输入法安全红线。 */
@Composable
private fun ConsentPanel(onCancel: () -> Unit, onAgree: () -> Unit) {
    val palette = LoveBrainTheme.colors
    SoftPanel(Modifier.testTag(HomeTags.CONSENT_PANEL)) {
        Text(stringResource(R.string.capture_disclosure_title), style = HomeText.PageTitle, color = palette.dark)
        DisclosureParagraphs.forEach { textRes ->
            Spacer(Modifier.height(Spacing.sm))
            Text(stringResource(textRes), style = HomeText.Caption, color = palette.textSecondary)
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton(text = stringResource(R.string.a11y_action_cancel), onClick = onCancel, modifier = Modifier.weight(1f))
            PrimaryButton(text = stringResource(R.string.capture_disclosure_agree), onClick = onAgree, modifier = Modifier.weight(1f))
        }
    }
}

/** 只读诊断读数：只有数量与类别标签，绝不展示任何捕获到的消息正文。 */
@Composable
private fun DiagnosticsPanel(diagnostics: CaptureRuntimeDiagnostics) {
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
        readings.forEach { (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                // Why 弹性权重给标签而不是值：带 weight 的子项会先量满剩余宽度，无权重的一侧只剩最小宽度。
                // 之前权重在值那边，四个标签被压成几像素，真机上只能看到右边的数值、看不到标签名
                Text(label, style = HomeText.Small, color = palette.dark, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(Spacing.md))
                // 拒因是英文标识（allowlist_empty / consent_pending …），不许它被折行或截断
                Text(value, style = HomeText.Caption, color = palette.textSecondary, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun Gap() = Spacer(Modifier.height(Spacing.md))

private fun scanLauncherApps(context: Context): AppScan.Loaded {
    val packageManager = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val apps = packageManager.queryIntentActivities(launcherIntent, 0)
        .mapNotNull { info ->
            val packageName = info.activityInfo?.packageName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // loadLabel 契约允许返回 null：不接住会把字面量 "null" 画成应用名，空标签退回包名。
            val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty().ifEmpty { packageName }
            CaptureAppRow(packageName = packageName, label = label)
        }
        .distinctBy { it.packageName }
        .sortedWith(compareBy<CaptureAppRow, String>(String.CASE_INSENSITIVE_ORDER) { it.label })
    return AppScan.Loaded(apps)
}
