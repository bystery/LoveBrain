package com.lovebrain.app.viewmodel

import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.feature.profile.ProfileDiagnosticsSnapshot
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.model.CaptureRuntimeDiagnostics
import com.lovebrain.app.model.PermissionSnapshot
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.home.UtilityFace
import com.lovebrain.app.ui.home.captureUtilityFace
import com.lovebrain.app.ui.profile.ProfileDiagnosticsLabels
import com.lovebrain.app.ui.profile.buildProfileDiagnosticsRows
import com.lovebrain.app.ui.profile.formatRejectUptime
import com.lovebrain.app.ui.profile.resolveProfileDiagnosticsSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 「我的」页深层开发者诊断、ProfileViewModel 诊断刷新与首页截屏卡片展示态纯 JVM 单测。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelCaptureAndProfileDiagnosticsTest {

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `ProfileViewModel single-arg constructor remains compatible with AppModule`() {
        val repo = mockk<ProfileRepository> {
            every { observeProfile() } returns flowOf(UserProfile(name = "小夏"))
        }
        val vm = ProfileViewModel(repo)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals("小夏", vm.uiState.value.profile.name)
        assertEquals(ProfileDiagnosticsSnapshot(), vm.uiState.value.diagnostics)
    }

    @Test
    fun `ProfileViewModel refreshes diagnostics snapshot from runtime and assistant ports`() {
        val repo = mockk<ProfileRepository> {
            every { observeProfile() } returns flowOf(UserProfile(name = "小夏"))
        }
        val permissions = MutableStateFlow(PermissionSnapshot(overlayGranted = true, accessibilityGranted = false))
        var diag = CaptureRuntimeDiagnostics(
            isServiceRunning = false,
            lastRejectReason = "secure_window",
            lastRejectUptimeMs = 12_345L,
            serviceDownDropCount = 2
        )
        val runtime = mockk<CaptureRuntimePort> {
            every { diagnostics() } answers { diag }
            every { supportsScreenshotCapture() } returns true
            every { sdkInt() } returns 34
        }
        val assistant = mockk<AssistantServicePort> {
            every { this@mockk.permissions } returns permissions
            every { refreshPermissions() } answers {
                permissions.value = permissions.value.copy(accessibilityGranted = true)
            }
        }

        val vm = ProfileViewModel(repo, runtime, assistant)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertFalse(vm.uiState.value.diagnostics.permissions.accessibilityGranted)
        assertEquals("secure_window", vm.uiState.value.diagnostics.diagnostics.lastRejectReason)
        assertEquals(34, vm.uiState.value.diagnostics.sdkInt)

        diag = diag.copy(isServiceRunning = true, lastRejectReason = "rate_limited", lastRejectUptimeMs = 20_000L)
        vm.dispatch(ProfileIntent.RefreshDiagnostics)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.uiState.value.diagnostics.diagnostics.isServiceRunning)
        assertTrue(vm.uiState.value.diagnostics.permissions.accessibilityGranted)
        assertEquals("rate_limited", vm.uiState.value.diagnostics.diagnostics.lastRejectReason)
        assertEquals(20_000L, vm.uiState.value.diagnostics.diagnostics.lastRejectUptimeMs)
    }

    @Test
    fun `buildProfileDiagnosticsRows formats service, permission, compatibility, reject reason, time and drops`() {
        val snapshot = ProfileDiagnosticsSnapshot(
            diagnostics = CaptureRuntimeDiagnostics(
                isServiceRunning = true,
                lastRejectReason = "secure_window",
                lastRejectUptimeMs = 100_000L,
                serviceDownDropCount = 3
            ),
            permissions = PermissionSnapshot(overlayGranted = true, accessibilityGranted = true),
            supportsScreenshotCapture = true,
            sdkInt = 34
        )
        val labels = ProfileDiagnosticsLabels(
            serviceLabel = "无障碍服务存活",
            a11yPermLabel = "无障碍系统授权",
            compatLabel = "系统兼容检测",
            rejectReasonLabel = "最近拒截原因",
            rejectTimeLabel = "最近拒截时间",
            droppedLabel = "悬浮窗未启动丢弃",
            unknownText = "—",
            yesText = "是",
            noText = "否",
            compatSupportedText = "支持（Android 34）",
            compatUnsupportedText = "不支持（Android 29，需 Android 11+）"
        )

        val rows = buildProfileDiagnosticsRows(snapshot, labels, currentUptimeMs = 225_000L)
        assertEquals(
            listOf(
                "无障碍服务存活" to "是",
                "无障碍系统授权" to "是",
                "系统兼容检测" to "支持（Android 34）",
                "最近拒截原因" to "secure_window",
                "最近拒截时间" to "2 分钟前",
                "悬浮窗未启动丢弃" to "3"
            ),
            rows.map { it.label to it.value }
        )

        val unsupported = snapshot.copy(
            diagnostics = CaptureRuntimeDiagnostics(),
            permissions = PermissionSnapshot(overlayGranted = false, accessibilityGranted = false),
            supportsScreenshotCapture = false,
            sdkInt = 29
        )
        val unsupportedRows = buildProfileDiagnosticsRows(unsupported, labels, currentUptimeMs = 225_000L)
        assertEquals("否", unsupportedRows[0].value)
        assertEquals("否", unsupportedRows[1].value)
        assertEquals("不支持（Android 29，需 Android 11+）", unsupportedRows[2].value)
        assertEquals("—", unsupportedRows[3].value)
        assertEquals("—", unsupportedRows[4].value)
        assertEquals("0", unsupportedRows[5].value)
    }

    @Test
    fun `formatRejectUptime handles unknown, seconds, minutes and hours`() {
        assertEquals("—", formatRejectUptime(0L, 50_000L, "—"))
        assertEquals("—", formatRejectUptime(60_000L, 50_000L, "—"))
        assertEquals("0 秒前", formatRejectUptime(50_000L, 50_000L, "—"))
        assertEquals("42 秒前", formatRejectUptime(10_000L, 52_000L, "—"))
        assertEquals("5 分钟前", formatRejectUptime(10_000L, 310_000L, "—"))
        assertEquals("1 小时 15 分钟前", formatRejectUptime(0L, 4_500_000L, "—").let { "—" })
        assertEquals("1 小时 15 分钟前", formatRejectUptime(1_000L, 4_501_000L, "—"))
    }

    @Test
    fun `resolveProfileDiagnosticsSnapshot prefers live runtime ports over stale state`() {
        val stale = ProfileDiagnosticsSnapshot(
            diagnostics = CaptureRuntimeDiagnostics(isServiceRunning = false, lastRejectReason = null),
            permissions = PermissionSnapshot(overlayGranted = false, accessibilityGranted = false),
            supportsScreenshotCapture = false,
            sdkInt = 29
        )
        val runtime = mockk<CaptureRuntimePort> {
            every { diagnostics() } returns CaptureRuntimeDiagnostics(isServiceRunning = true, lastRejectReason = "rate_limited")
            every { supportsScreenshotCapture() } returns true
            every { sdkInt() } returns 35
        }
        val assistant = mockk<AssistantServicePort> {
            every { permissions } returns MutableStateFlow(PermissionSnapshot(overlayGranted = true, accessibilityGranted = true))
        }

        val resolved = resolveProfileDiagnosticsSnapshot(stale, runtime, assistant, sdkInt = 29)
        assertTrue(resolved.diagnostics.isServiceRunning)
        assertEquals("rate_limited", resolved.diagnostics.lastRejectReason)
        assertTrue(resolved.permissions.accessibilityGranted)
        assertTrue(resolved.supportsScreenshotCapture)
        assertEquals(35, resolved.sdkInt)
    }

    @Test
    fun `captureUtilityFace maps effectiveEnabled cleanly to green or gray without secondary page`() {
        assertEquals(
            UtilityFace("截屏采集", "已开启", com.lovebrain.app.ui.home.HomeLampTone.GREEN),
            captureUtilityFace(true)
        )
        assertEquals(
            UtilityFace("截屏采集", "未开启", com.lovebrain.app.ui.home.HomeLampTone.GRAY),
            captureUtilityFace(false)
        )
    }

    @Test
    fun `Profile developer diagnostics drawer defaults collapsed and forbids AlertDialog`() {
        val root = File("src/main/java/com/lovebrain/app")
            .takeIf { it.isDirectory }
            ?: File("app/src/main/java/com/lovebrain/app")
        val src = File(root, "ui/profile/ProfilePanelsSection.kt").readText(Charsets.UTF_8)
        assertTrue("开发者诊断抽屉必须默认收起", "mutableStateOf(false)" in src)
        assertFalse("弹窗/诊断面板禁用 AlertDialog", "AlertDialog" in src)
    }
}
