package com.lovebrain.app.ui.home

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.ui.home.HomeSpec as Spec

private val AppNameStyle = HomeText.Body.copy(fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)

/** 包枚举的三格真实状态：读不出 ≠ 整机没有应用，合成一格就会对用户谎报「没有可授权的 App」。 */
internal sealed interface AppScan {
    data object Loading : AppScan
    data object Failed : AppScan
    data class Loaded(val list: List<CaptureAppRow>) : AppScan
}

internal data class CaptureAppRow(val packageName: String, val label: String)

private val CaptureChatPriority = listOf(
    listOf("com.tencent.mm"),
    listOf("com.tencent.mobileqq", "com.tencent.tim"),
    listOf("com.whatsapp", "com.whatsapp.w4b"),
    listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"),
    listOf("com.google.android.apps.messaging", "com.android.messaging", "com.samsung.android.messaging")
).flatMapIndexed { priority, packages -> packages.map { it to priority } }.toMap()

internal fun orderCaptureApps(apps: List<CaptureAppRow>): List<CaptureAppRow> = apps.sortedWith(
    compareBy<CaptureAppRow> { CaptureChatPriority[it.packageName] ?: Int.MAX_VALUE }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        .thenBy { it.packageName }
)

@Composable
internal fun ScopeTab(state: HomeUiState, scan: AppScan?, onRetry: () -> Unit, onIntent: (HomeIntent) -> Unit) {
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
    // LazyColumn 按需组合：整机装了几百个应用时也不会一次性画完所有行。
    // Why 必须给有界高度：父级在 verticalScroll 里给的是无限高，LazyColumn 直接继承会测量失败。
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = Spec.LIST_MAX_HEIGHT)) {
        items(items = visible, key = { it.packageName }) { row ->
            val isAllowed = allowed.contains(row.packageName)
            ScopeAppRow(row = row, allowed = isAllowed, onToggle = { onIntent(HomeIntent.SetCaptureScope(row.packageName, !isAllowed)) })
        }
    }
}

/**
 * 应用行：应用名首字底座 + 名称/状态 + 右端复选框。
 * 整行承载勾选语义与点击；[HomeCheckBox] 不接点击，只画状态——语义只挂一处，读屏与测试落在行节点上。
 */
@Composable
private fun ScopeAppRow(row: CaptureAppRow, allowed: Boolean, onToggle: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val markShape = RoundedCornerShape(Spec.APP_MARK_RADIUS)
    val rowShape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spec.ROW_BOTTOM)
            .clip(rowShape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.70f), palette.card.copy(alpha = 0.32f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, rowShape)
            .loveBrainPress(true)
            .toggleable(
                value = allowed,
                role = Role.Checkbox,
                onValueChange = {
                    LoveBrainHaptics.threshold(haptics)
                    onToggle()
                }
            )
            .padding(Spec.PANEL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spec.ROW_GAP)
    ) {
        // 底色取主题 action，避免为各第三方应用硬编码固定品牌色。
        Box(
            modifier = Modifier
                .size(Spec.APP_MARK)
                .clip(markShape)
                .background(palette.action)
                .border(1.dp, LoveBrainGlass.BorderGlass, markShape),
            contentAlignment = Alignment.Center
        ) {
            // 取首个码点而非首个 UTF-16 单元：emoji 开头的应用名用 take(1) 会画出半个代理对。
            val safeLabel = row.label.ifEmpty { row.packageName }
            Text(
                text = String(Character.toChars(safeLabel.codePointAt(0))),
                style = HomeText.Body.copy(fontWeight = FontWeight(650), fontSize = 14.sp, lineHeight = 18.sp),
                color = Spec.ON_ACTION,
                maxLines = 1
            )
        }
        TitleSubtitle(
            title = row.label,
            subtitle = stringResource(if (allowed) R.string.home7_scope_allowed else R.string.home7_scope_blocked),
            titleStyle = AppNameStyle,
            subtitleStyle = HomeText.Caption,
            maxLines = 1
        )
        HomeCheckBox(checked = allowed)
    }
}

internal fun scanLauncherApps(context: Context): AppScan.Loaded {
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
    return AppScan.Loaded(orderCaptureApps(apps))
}
