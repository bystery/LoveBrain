package com.lovebrain.app.service

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.ScreenshotCaptureResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.util.Random
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.w3c.dom.Element

// getCompleted() 用于断言闸门终值，属 ExperimentalCoroutinesApi
@OptIn(ExperimentalCoroutinesApi::class)
class MediaProjectionCaptureTest {

    // ── 双通道分流：无障碍快速截屏需四条件同时满足，且披露版本只有下界没有上界 ─────────

    @Test
    fun `shouldUseAccessibilityFastScreenshot requires all four conditions`() {
        val v = AppConfig.CAPTURE_DISCLOSURE_VERSION
        assertTrue(
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = true,
                captureConsentVersion = v,
                supportsAccessibilityScreenshot = true,
                accessibilityServiceRunning = true
            )
        )
        assertFalse(
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = false,
                captureConsentVersion = v,
                supportsAccessibilityScreenshot = true,
                accessibilityServiceRunning = true
            )
        )
        assertFalse(
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = true,
                captureConsentVersion = v - 1,
                supportsAccessibilityScreenshot = true,
                accessibilityServiceRunning = true
            )
        )
        assertFalse(
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = true,
                captureConsentVersion = v,
                supportsAccessibilityScreenshot = false,
                accessibilityServiceRunning = true
            )
        )
        assertFalse(
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = true,
                captureConsentVersion = v,
                supportsAccessibilityScreenshot = true,
                accessibilityServiceRunning = false
            )
        )
    }

    @Test
    fun `shouldUseAccessibilityFastScreenshot accepts consent versions newer than the required disclosure`() {
        val v = AppConfig.CAPTURE_DISCLOSURE_VERSION
        assertTrue(
            "已同意更新版隐私披露的用户必须照常走快速截屏，不能因版本大于当前值被误降到弹窗授权",
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = true,
                captureConsentVersion = v + 1,
                supportsAccessibilityScreenshot = true,
                accessibilityServiceRunning = true
            )
        )
        assertTrue(
            shouldUseAccessibilityFastScreenshot(
                captureEnabled = true,
                captureConsentVersion = v + 100,
                supportsAccessibilityScreenshot = true,
                accessibilityServiceRunning = true
            )
        )
    }

    // ── ScreenCaptureConsentRegistry：过期 / 取消后原 deliver 句柄必须返回 false 且不回调 ──────

    @Test
    fun `ScreenCaptureConsentRegistry delivers once, fires markLaunched once, supports cancel and expiry`() {
        var now = 1_000L
        val registry = ScreenCaptureConsentRegistry(clockMs = { now })

        val results = mutableListOf<ScreenCaptureConsentResult>()
        var launchedCount = 0
        val deliver = registry.register("tok-1", onLaunched = { launchedCount++ }) {
            results.add(it)
        }
        assertTrue(registry.hasPending("tok-1"))
        assertTrue(registry.markLaunched("tok-1"))
        assertFalse(registry.markLaunched("tok-1"))
        assertEquals(1, launchedCount)

        assertTrue(deliver(ScreenCaptureConsentResult.Granted("cap-1")))
        assertFalse(deliver(ScreenCaptureConsentResult.Cancelled))
        assertFalse(registry.cancel("tok-1"))
        assertEquals(listOf(ScreenCaptureConsentResult.Granted("cap-1")), results)
        assertFalse(registry.hasPending("tok-1"))

        val cancelledResults = mutableListOf<ScreenCaptureConsentResult>()
        registry.register("tok-2") { cancelledResults.add(it) }
        assertTrue(registry.cancel("tok-2"))
        assertFalse(registry.deliver("tok-2", ScreenCaptureConsentResult.Cancelled))
        assertEquals(listOf(ScreenCaptureConsentResult.Cancelled), cancelledResults)

        // 过期记录被清理后，再次 deliver 返回 false 且不抛出
        registry.register("tok-expired") { true }
        assertEquals(1, registry.pendingCount())
        now += ScreenCaptureConsentRegistry.ENTRY_TTL_MS + 1L
        assertFalse(registry.hasPending("tok-expired"))
        assertFalse(registry.deliver("tok-expired", ScreenCaptureConsentResult.Cancelled))
        assertEquals(0, registry.pendingCount())
    }

    @Test
    fun `ScreenCaptureConsentRegistry markLaunched returns false and never fires onLaunched after expiry or cancel`() {
        var now = 10_000L
        val registry = ScreenCaptureConsentRegistry(clockMs = { now })

        // 过期：markLaunched 找不到槽位，返回 false 且绝不触发 onLaunched（否则会误解除拉起守护）
        var launchedAfterExpiry = 0
        registry.register("tok-expire", onLaunched = { launchedAfterExpiry++ }) { true }
        now += ScreenCaptureConsentRegistry.ENTRY_TTL_MS + 1L
        assertFalse(registry.markLaunched("tok-expire"))
        assertEquals("过期槽位不得触发 onLaunched", 0, launchedAfterExpiry)
        assertEquals(0, registry.pendingCount())

        // 取消：同理不得再触发 onLaunched
        var launchedAfterCancel = 0
        registry.register("tok-cancel", onLaunched = { launchedAfterCancel++ }) { true }
        assertTrue(registry.cancel("tok-cancel"))
        assertFalse(registry.markLaunched("tok-cancel"))
        assertEquals("已取消槽位不得触发 onLaunched", 0, launchedAfterCancel)
    }

    @Test
    fun `ScreenCaptureConsentRegistry single-shot handle returns false and never calls back after cancel or expiry`() {
        var now = 20_000L
        val registry = ScreenCaptureConsentRegistry(clockMs = { now })

        // 被动取消（例如 FloatingService 侧撤销）：原 deliver 句柄必须返回 false 且不回调
        val cancelledResults = mutableListOf<ScreenCaptureConsentResult>()
        val handle = registry.register("tok-handle") { cancelledResults.add(it) }
        assertTrue(registry.cancel("tok-handle"))
        assertFalse(handle(ScreenCaptureConsentResult.Granted("cap-late")))
        assertEquals("取消后迟到句柄不得二次回调", listOf<ScreenCaptureConsentResult>(ScreenCaptureConsentResult.Cancelled), cancelledResults)

        // 过期：原 deliver 句柄同样失效
        val expiredResults = mutableListOf<ScreenCaptureConsentResult>()
        val staleHandle = registry.register("tok-stale") { expiredResults.add(it) }
        now += ScreenCaptureConsentRegistry.ENTRY_TTL_MS + 1L
        assertFalse(staleHandle(ScreenCaptureConsentResult.Granted("cap-stale")))
        assertTrue("过期后原句柄投递不得触发回调", expiredResults.isEmpty())
    }

    // ── MediaProjectionResultRegistry：早到终态 / 闸门 / 取消联动 / TTL ─────────────────

    @Test
    fun `MediaProjectionResultRegistry handles early delivery, gate release, and cancel before late delivery`() {
        var now = 5_000L
        val registry = MediaProjectionResultRegistry(clockMs = { now })

        // 1. 早到终态（例如 FGS 启动即失败，早于 FloatingService 挂载结果回调）会被缓存并在 register 时立即回放
        val earlyGate = registry.prepareSlot("mp-early")
        val earlyFailure = ScreenshotCaptureResult.Failure(
            reason = CapturePolicy.REASON_CAPTURE_FAILED,
            userMessage = "无法启动单次截屏服务，请重试"
        )
        assertTrue(registry.deliver("mp-early", earlyFailure))
        assertTrue(earlyGate.isCompleted)
        assertFalse(earlyGate.getCompleted())
        val replayed = mutableListOf<ScreenshotCaptureResult>()
        registry.register("mp-early") { replayed.add(it) }
        assertEquals(listOf(earlyFailure), replayed)
        assertFalse(registry.isActive("mp-early"))

        // 2. 正常路径：prepareSlot -> releaseStartGate -> register -> deliver 仅投递一次
        val gate = registry.prepareSlot("mp-1")
        assertTrue(registry.isActive("mp-1"))
        assertTrue(registry.releaseStartGate("mp-1"))
        assertTrue(gate.isCompleted)
        assertTrue(gate.getCompleted())

        val results = mutableListOf<ScreenshotCaptureResult>()
        registry.register("mp-1") { results.add(it) }
        assertTrue(registry.deliver("mp-1", ScreenshotCaptureResult.Success("chat/abc.jpg")))
        assertFalse("同一槽位第二次投递必须被拒绝", registry.deliver("mp-1", ScreenshotCaptureResult.Success("chat/def.jpg")))
        assertFalse(registry.cancel("mp-1"))
        assertEquals(listOf(ScreenshotCaptureResult.Success("chat/abc.jpg")), results)

        // 3. 取消联动：cancel 关闭启动闸门、触发 onCancel，且拒绝后续迟到 deliver（返回 false 供清理孤儿图）
        val cancelGate = registry.prepareSlot("mp-cancel")
        var onCancelCount = 0
        assertTrue(registry.bindCancelHandler("mp-cancel") { onCancelCount++ })
        val cancelled = mutableListOf<ScreenshotCaptureResult>()
        registry.register("mp-cancel") { cancelled.add(it) }
        assertTrue(registry.cancel("mp-cancel"))
        assertEquals(1, onCancelCount)
        assertTrue(cancelGate.isCompleted)
        assertFalse(cancelGate.getCompleted())
        assertEquals(1, cancelled.size)
        assertEquals(
            CapturePolicy.REASON_CAPTURE_FAILED,
            (cancelled.first() as ScreenshotCaptureResult.Failure).reason
        )
        assertFalse(registry.deliver("mp-cancel", ScreenshotCaptureResult.Success("chat/orphan.jpg")))

        // 4. 过期自动清理并关闭闸门
        val expGate = registry.prepareSlot("mp-expired")
        now += 2L * 60_000L + 1L
        assertEquals(0, registry.pendingCount())
        assertTrue(expGate.isCompleted)
        assertFalse(expGate.getCompleted())
    }

    @Test
    fun `MediaProjectionResultRegistry register on prepared slot delivers success directly and clears pending`() {
        var now = 30_000L
        val registry = MediaProjectionResultRegistry(clockMs = { now })

        registry.prepareSlot("mp-direct")
        assertTrue(registry.releaseStartGate("mp-direct"))
        val results = mutableListOf<ScreenshotCaptureResult>()
        registry.register("mp-direct") { results.add(it) }
        assertTrue("挂载回调后槽位必须仍在等待终态", registry.isActive("mp-direct"))
        assertEquals(1, registry.pendingCount())

        val success = ScreenshotCaptureResult.Success("chat/direct.jpg")
        assertTrue(registry.deliver("mp-direct", success))
        assertEquals(listOf<ScreenshotCaptureResult>(success), results)
        assertFalse("投递完成后槽位必须被移除", registry.isActive("mp-direct"))
        assertEquals("投递完成后不得残留 pending 槽位", 0, registry.pendingCount())
    }

    @Test
    fun `MediaProjectionResultRegistry register on missing or cancelled slot is a no-op and never creates a slot`() {
        var now = 40_000L
        val registry = MediaProjectionResultRegistry(clockMs = { now })

        // 槽位不存在：register 不得静默建槽（兼容壳已删除），也不得回调
        var calledOnMissing = 0
        registry.register("mp-missing") { calledOnMissing++; true }
        assertEquals("不存在槽位不得触发回调", 0, calledOnMissing)
        assertFalse("register 不得自动创建槽位", registry.isActive("mp-missing"))
        assertEquals(0, registry.pendingCount())

        // 已取消槽位：同样不挂载、不回调
        registry.prepareSlot("mp-gone")
        assertTrue(registry.cancel("mp-gone"))
        var calledOnCancelled = 0
        registry.register("mp-gone") { calledOnCancelled++; true }
        assertEquals("已取消槽位不得触发回调", 0, calledOnCancelled)
        assertFalse(registry.isActive("mp-gone"))
        assertEquals(0, registry.pendingCount())
    }

    @Test
    fun `MediaProjectionResultRegistry bindCancelHandler on cancelled or missing slot fires onCancel immediately and returns false`() {
        var now = 50_000L
        val registry = MediaProjectionResultRegistry(clockMs = { now })

        // 不存在的槽位：立即触发 onCancel 并返回 false（服务侧据此得知自己启动前已被撤销）
        var missingCancelCount = 0
        assertFalse(registry.bindCancelHandler("mp-absent") { missingCancelCount++ })
        assertEquals("不存在槽位必须立即触发 onCancel", 1, missingCancelCount)

        // 已取消槽位：同上
        registry.prepareSlot("mp-revoked")
        assertTrue(registry.cancel("mp-revoked"))
        var revokedCancelCount = 0
        assertFalse(registry.bindCancelHandler("mp-revoked") { revokedCancelCount++ })
        assertEquals("已取消槽位必须立即触发 onCancel", 1, revokedCancelCount)

        // 对照：活跃槽位正常绑定，返回 true 且不触发
        registry.prepareSlot("mp-live")
        var liveCancelCount = 0
        assertTrue(registry.bindCancelHandler("mp-live") { liveCancelCount++ })
        assertEquals("活跃槽位绑定时不得触发 onCancel", 0, liveCancelCount)

        // 之后 cancel 才触发已绑定的 onCancel
        assertTrue(registry.cancel("mp-live"))
        assertEquals(1, liveCancelCount)
    }

    @Test
    fun `MediaProjectionResultRegistry bindCancelHandler on TTL-expired slot fires onCancel immediately and returns false`() {
        var now = 60_000L
        val registry = MediaProjectionResultRegistry(clockMs = { now })

        registry.prepareSlot("mp-ttl")
        now += 2L * 60_000L + 1L
        var expiredCancelCount = 0
        assertFalse(registry.bindCancelHandler("mp-ttl") { expiredCancelCount++ })
        assertEquals("TTL 过期槽位视为已失效：必须立即触发 onCancel 并返回 false", 1, expiredCancelCount)
        assertEquals(0, registry.pendingCount())
    }

    @Test
    fun `MediaProjectionResultRegistry TTL expiry locks gate closed and rejects late delivery without invoking callback`() {
        var now = 70_000L
        val registry = MediaProjectionResultRegistry(clockMs = { now })

        val gate = registry.prepareSlot("mp-late")
        val results = mutableListOf<ScreenshotCaptureResult>()
        registry.register("mp-late") { results.add(it) }
        now += 2L * 60_000L + 1L

        assertFalse(registry.isActive("mp-late"))
        assertFalse(registry.releaseStartGate("mp-late"))
        assertTrue("过期必须同步关闭启动闸门", gate.isCompleted)
        assertFalse(gate.getCompleted())
        assertFalse(registry.deliver("mp-late", ScreenshotCaptureResult.Success("chat/late.jpg")))
        assertTrue("过期后的迟到终态不得回调", results.isEmpty())
        assertFalse(registry.cancel("mp-late"))
        assertEquals(0, registry.pendingCount())
    }

    // ── 认领契约：接收方已取消/超时/销毁时 deliver 返回 false，投递方据此回收已落盘的孤儿图 ───────

    @Test
    fun `MediaProjectionResultRegistry deliver returns false and clears the slot when the receiver does not claim the result`() {
        val registry = MediaProjectionResultRegistry()
        registry.prepareSlot("mp-unclaimed")
        assertTrue(registry.releaseStartGate("mp-unclaimed"))

        // 接收方（FloatingService）的 cont 已因超时/销毁/取消而不再活跃：回调返回 false 表示拒绝认领
        var callbackCount = 0
        registry.register("mp-unclaimed") {
            callbackCount++
            false
        }
        val success = ScreenshotCaptureResult.Success("chat/orphan.jpg")
        assertFalse(
            "未被认领的终态必须让 deliver 返回 false，投递方才会回收刚落盘的图",
            registry.deliver("mp-unclaimed", success)
        )
        assertEquals(1, callbackCount)

        // 槽位必须随投递一并结束：随后 cancel 不得返回 true，也不得再回调第二次
        assertFalse("未认领投递后槽位必须被移除", registry.isActive("mp-unclaimed"))
        assertFalse(registry.cancel("mp-unclaimed"))
        assertEquals("未认领投递后不得二次回调", 1, callbackCount)
        assertEquals(0, registry.pendingCount())

        // 对照：接收方认领（返回 true）时 deliver 返回 true，这是正常路径
        registry.prepareSlot("mp-claimed")
        registry.register("mp-claimed") { true }
        assertTrue(registry.deliver("mp-claimed", ScreenshotCaptureResult.Success("chat/claimed.jpg")))
        assertFalse(registry.isActive("mp-claimed"))
    }

    @Test
    fun `MediaProjectionResultRegistry cancel surfaces a failure to the mounted receiver regardless of its claim`() {
        // 闸门超时 / 面板收起 / 服务销毁走 cancel：接收方必须收到一条 Failure 用于提示用户，
        // 它此时返回的认领值不应影响 cancel 自身的 true 返回（槽位确实被结束了）
        val registry = MediaProjectionResultRegistry()
        registry.prepareSlot("mp-abort")
        val received = mutableListOf<ScreenshotCaptureResult>()
        registry.register("mp-abort") {
            received.add(it)
            false
        }
        assertTrue(registry.cancel("mp-abort"))
        assertEquals(1, received.size)
        assertEquals(
            CapturePolicy.REASON_CAPTURE_FAILED,
            (received.single() as ScreenshotCaptureResult.Failure).reason
        )
        assertFalse(registry.isActive("mp-abort"))
    }

    @Test
    fun `ScreenCaptureConsentRegistry propagates the receiver's claim result through both the handle and direct deliver`() {
        val registry = ScreenCaptureConsentRegistry()

        // 接收方已取消（cont 不活跃）：它在回调内自行撤销 Granted 携带的 FGS 槽位，并返回 false
        val revokedCaptureTokens = mutableListOf<String>()
        val unclaimedHandle = registry.register("consent-unclaimed") { result ->
            if (result is ScreenCaptureConsentResult.Granted) {
                revokedCaptureTokens.add(result.captureToken)
            }
            false
        }
        assertFalse(
            "接收方未认领时句柄必须返回 false，跳板据此兜底 cancelCapture",
            unclaimedHandle(ScreenCaptureConsentResult.Granted("cap-unclaimed"))
        )
        assertEquals(listOf("cap-unclaimed"), revokedCaptureTokens)
        assertFalse(registry.hasPending("consent-unclaimed"))

        // 正常认领：返回 true，跳板不再重复撤销
        val claimedHandle = registry.register("consent-claimed") { true }
        assertTrue(claimedHandle(ScreenCaptureConsentResult.Granted("cap-claimed")))

        // 直接 deliver 同样透传认领结果
        registry.register("consent-direct") { false }
        assertFalse(registry.deliver("consent-direct", ScreenCaptureConsentResult.Granted("cap-direct")))
        registry.register("consent-direct-ok") { true }
        assertTrue(registry.deliver("consent-direct-ok", ScreenCaptureConsentResult.Cancelled))

        // 槽位不存在（已被取消 / 过期）：仍返回 false，且不触发任何回调
        val staleCallbacks = mutableListOf<ScreenCaptureConsentResult>()
        val staleHandle = registry.register("consent-stale") {
            staleCallbacks.add(it)
            true
        }
        assertTrue(registry.cancel("consent-stale"))
        assertEquals(
            "发起方主动撤销时只应收到一次 Cancelled",
            listOf<ScreenCaptureConsentResult>(ScreenCaptureConsentResult.Cancelled),
            staleCallbacks
        )
        assertFalse(staleHandle(ScreenCaptureConsentResult.Granted("cap-stale")))
        assertEquals(
            "槽位已取消后迟到的 Granted 不得再触发回调",
            listOf<ScreenCaptureConsentResult>(ScreenCaptureConsentResult.Cancelled),
            staleCallbacks
        )
    }

    // ── 前台服务收尾决策：活跃不打断、空闲取 max、拒绝重入后用 latestStartId 收尾 ─────────────

    @Test
    fun `resolveStopStartId keeps service alive while a capture job is running`() {
        assertNull(
            "有在途取帧任务时不得 stopSelf，否则会把正在跑的截屏一并杀掉",
            MediaProjectionCaptureService.resolveStopStartId(
                isActiveJobRunning = true,
                latestStartId = 3,
                fallbackStartId = 3
            )
        )
    }

    @Test
    fun `resolveStopStartId stops with maxOf latest and fallback when idle`() {
        assertEquals(
            7,
            MediaProjectionCaptureService.resolveStopStartId(
                isActiveJobRunning = false,
                latestStartId = 7,
                fallbackStartId = 5
            )
        )
        assertEquals(
            9,
            MediaProjectionCaptureService.resolveStopStartId(
                isActiveJobRunning = false,
                latestStartId = 4,
                fallbackStartId = 9
            )
        )
        assertEquals(
            2,
            MediaProjectionCaptureService.resolveStopStartId(
                isActiveJobRunning = false,
                latestStartId = 2,
                fallbackStartId = 2
            )
        )
    }

    @Test
    fun `resolveStopStartId uses latestStartId after a rejected re-entrant start so the running capture can still stop the service`() {
        // 拒绝重入：第 5 次 start 撞上第 4 次在途任务。此时不能 stopSelf（会打断第 4 次），
        // 但 latestStartId 已推进到 5；等第 4 次任务结束走 finally 收尾时，必须用 latestStartId=5 收尾，
        // 否则 stopSelf(4) 会被系统因 startId 过旧而忽略，服务永驻前台。
        assertNull(
            MediaProjectionCaptureService.resolveStopStartId(
                isActiveJobRunning = true,
                latestStartId = 5,
                fallbackStartId = 5
            )
        )
        assertEquals(
            "在途任务结束后的收尾必须用最新的 startId，确保服务能被真正停掉",
            5,
            MediaProjectionCaptureService.resolveStopStartId(
                isActiveJobRunning = false,
                latestStartId = 5,
                fallbackStartId = 4
            )
        )
    }

    // ── fitCaptureSize：VirtualDisplay 层同比降采样，长边收敛到聊天图上限，不再按真实分辨率建 ImageReader ───────

    @Test
    fun `fitCaptureSize downscales 2K and 4K screens proportionally with ceil rounding and keeps long edge at the cap`() {
        val cap = ScreenshotBitmapEncoder.MAX_LONG_EDGE_PX
        assertEquals("service 层截图长边上限必须与聊天图落盘规格一致", 1280, cap)

        // 1440x3200 @ 560dpi（2K / QHD+）：长边 3200 -> 1280，短边与 dpi 同比向上取整，长边恰好等于上限
        val qhd = MediaProjectionCaptureService.fitCaptureSize(width = 1440, height = 3200, densityDpi = 560)
        assertEquals(576, qhd.first)
        assertEquals(cap, qhd.second)
        assertEquals(224, qhd.third)

        // 2160x3840 @ 640dpi（4K）：长边 3840 -> 1280，比例严格 3:1
        val uhd = MediaProjectionCaptureService.fitCaptureSize(width = 2160, height = 3840, densityDpi = 640)
        assertEquals(720, uhd.first)
        assertEquals(cap, uhd.second)
        assertEquals(214, uhd.third)

        // 横屏：长边是 width，height 与 dpi 同比缩放
        val landscape = MediaProjectionCaptureService.fitCaptureSize(width = 3200, height = 1440, densityDpi = 560)
        assertEquals(cap, landscape.first)
        assertEquals(576, landscape.second)
        assertEquals(224, landscape.third)
    }

    @Test
    fun `fitCaptureSize returns the original metrics untouched when the long edge already fits`() {
        val cap = ScreenshotBitmapEncoder.MAX_LONG_EDGE_PX
        // 1080x2400 长边 2400 > 1280 仍需缩放；而 1080x1920、1080x2340 等长边 <= 1280 的机型必须原样返回
        val fits = MediaProjectionCaptureService.fitCaptureSize(width = 720, height = cap, densityDpi = 320)
        assertEquals(Triple(720, cap, 320), fits)

        val small = MediaProjectionCaptureService.fitCaptureSize(width = 1080, height = 720, densityDpi = 213)
        assertEquals(Triple(1080, 720, 213), small)

        val square = MediaProjectionCaptureService.fitCaptureSize(width = 1280, height = 1280, densityDpi = 160)
        assertEquals(Triple(1280, 1280, 160), square)
    }

    @Test
    fun `fitCaptureSize never shrinks a dimension or dpi below 1 and never exceeds the long edge cap`() {
        val cap = ScreenshotBitmapEncoder.MAX_LONG_EDGE_PX
        // 极端细长（折叠屏外屏 / 分屏）与极低 dpi：向上取整后仍不得为 0，也不得越过上限
        val extreme = MediaProjectionCaptureService.fitCaptureSize(width = 1, height = 100_000, densityDpi = 1)
        assertEquals(1, extreme.first)
        assertEquals(cap, extreme.second)
        assertEquals(1, extreme.third)

        // 任意随机尺寸下：长边恰好等于上限（或本就不超上限时原样）、短边 >= 1、dpi 落在 [1, 原 dpi]
        val rnd = java.util.Random(0x4C42L)
        repeat(2_000) {
            val w = 1 + rnd.nextInt(5000)
            val h = 1 + rnd.nextInt(5000)
            val dpi = 1 + rnd.nextInt(1000)
            val (sw, sh, sdpi) = MediaProjectionCaptureService.fitCaptureSize(w, h, dpi)
            val longEdge = maxOf(w, h)
            if (longEdge <= cap) {
                assertEquals(Triple(w, h, dpi), Triple(sw, sh, sdpi))
            } else {
                assertEquals("w=$w h=$h dpi=$dpi 长边必须恰好落在上限", cap, maxOf(sw, sh))
                assertTrue("w=$w h=$h dpi=$dpi 短边不得为 0", minOf(sw, sh) >= 1)
                assertTrue("w=$w h=$h dpi=$dpi 短边不得超过长边", minOf(sw, sh) <= maxOf(sw, sh))
                assertTrue("w=$w h=$h dpi=$dpi dpi 必须缩放到 (0, 原 dpi]", sdpi in 1..dpi)
                // 宽高比不得翻转：原本宽 > 高的缩放后依然宽 > 高（允许取整带来的 1px 误差）
                if (w > h) assertTrue("w=$w h=$h dpi=$dpi 横屏缩放后不得翻转", sw >= sh)
                if (w < h) assertTrue("w=$w h=$h dpi=$dpi 竖屏缩放后不得翻转", sw <= sh)
            }
        }
    }

    @Test
    fun `fitCaptureSize rejects non-positive display metrics`() {
        for (metrics in listOf(Triple(0, 1080, 320), Triple(1080, 0, 320), Triple(1080, 1920, 0), Triple(-1, 1080, 320))) {
            var failed = false
            try {
                MediaProjectionCaptureService.fitCaptureSize(metrics.first, metrics.second, metrics.third)
            } catch (_: IllegalArgumentException) {
                failed = true
            }
            assertTrue("metrics=$metrics 必须显式拒绝", failed)
        }
    }

    // ── Manifest 契约：授权跳板配置变化不重建；悬浮窗服务不挂无效主题 ─────────────────────────────────

    private fun mainDir(): File =
        File("src/main").takeIf { it.isDirectory } ?: File("app/src/main")

    private fun manifestElement(tag: String, name: String): Element {
        val manifestFile = File(mainDir(), "AndroidManifest.xml")
        assertTrue("找不到 AndroidManifest.xml：$manifestFile", manifestFile.isFile)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val root = factory.newDocumentBuilder().parse(manifestFile).documentElement
        val nodes = root.getElementsByTagName(tag)
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            if (el.getAttribute("android:name") == name) return el
        }
        throw AssertionError("AndroidManifest.xml 必须注册 $name")
    }

    @Test
    fun `manifest keeps ScreenCaptureConsentActivity alive across uiMode locale layoutDirection fontScale density and colorMode changes`() {
        val activity = manifestElement("activity", ".service.ScreenCaptureConsentActivity")
        assertEquals("exported 必须为 false", "false", activity.getAttribute("android:exported"))
        assertEquals("taskAffinity 必须为空串", "", activity.getAttribute("android:taskAffinity"))
        assertEquals("excludeFromRecents 必须为 true", "true", activity.getAttribute("android:excludeFromRecents"))

        // 授权框期间切深色模式 / 改语言 / 改字体大小 / 切显示密度 / 切色彩模式都不得重建跳板：
        // 重建后 onCreate 会走 savedInstanceState != null 分支，把一次正常授权误判为 Cancelled
        val configChanges = activity.getAttribute("android:configChanges")
            .split('|')
            .filter { it.isNotEmpty() }
            .toSet()
        val required = setOf(
            "orientation", "screenSize", "screenLayout", "smallestScreenSize", "keyboardHidden",
            "uiMode", "locale", "layoutDirection", "fontScale", "density", "colorMode"
        )
        assertEquals("授权跳板 configChanges 必须恰好覆盖以下项：$required", required, configChanges)
        assertEquals(
            "必须使用透明无标题主题",
            "@android:style/Theme.Translucent.NoTitleBar",
            activity.getAttribute("android:theme")
        )
    }

    @Test
    fun `manifest does not attach a theme to FloatingService because it has no effect on overlay windows`() {
        val service = manifestElement("service", ".service.FloatingService")
        assertEquals("exported 必须为 false", "false", service.getAttribute("android:exported"))
        assertEquals(
            "Service 的 android:theme 对 WindowManager 挂载的悬浮窗无效，不得残留",
            "",
            service.getAttribute("android:theme")
        )
    }

    // ── packRgbaRows 边界：单行 / 零尺寸 / 非整像素 stride / 长 buffer ───────────────

    @Test
    fun `packRgbaRows crops rowStride padding even when last row has no trailing padding`() {
        // width=3, height=2, pixelStride=4 (12 valid bytes/row), rowStride=16 (4 bytes padding after row 0 only)
        // 总长度 28 字节（末尾无填充）
        val raw = byteArrayOf(
            // row 0 valid (12 bytes)
            1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
            // row 0 padding (4 bytes)
            99, 98, 97, 96,
            // row 1 valid (12 bytes, no trailing padding)
            21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32
        )
        val packed = ScreenshotBitmapEncoder.packRgbaRows(
            buffer = ByteBuffer.wrap(raw),
            width = 3,
            height = 2,
            pixelStride = 4,
            rowStride = 16
        )
        val expected = byteArrayOf(
            1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
            21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32
        )
        assertArrayEquals(expected, packed)
    }

    @Test
    fun `packRgbaRows supports tight rows and rejects invalid pixelStride or short buffer`() {
        val tight = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        assertArrayEquals(
            tight,
            ScreenshotBitmapEncoder.packRgbaRows(
                buffer = ByteBuffer.wrap(tight),
                width = 2,
                height = 1,
                pixelStride = 4,
                rowStride = 8
            )
        )

        var badStrideFailed = false
        try {
            ScreenshotBitmapEncoder.packRgbaRows(ByteBuffer.wrap(tight), 2, 1, pixelStride = 3, rowStride = 8)
        } catch (_: IllegalArgumentException) {
            badStrideFailed = true
        }
        assertTrue(badStrideFailed)

        var shortBufFailed = false
        try {
            ScreenshotBitmapEncoder.packRgbaRows(ByteBuffer.wrap(ByteArray(27)), 3, 2, pixelStride = 4, rowStride = 16)
        } catch (_: IllegalArgumentException) {
            shortBufFailed = true
        }
        assertTrue(shortBufFailed)
    }

    @Test
    fun `packRgbaRows single row with padded rowStride takes only the valid bytes`() {
        // height=1 且 rowStride=16：requiredBytes = 0 * 16 + 12 = 12，buffer 恰为 12 字节有效像素、无尾部填充。
        // 末行不要求携带 rowPadding，必须正常裁出 12 字节而非越界。
        val valid = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
        assertArrayEquals(
            valid,
            ScreenshotBitmapEncoder.packRgbaRows(
                buffer = ByteBuffer.wrap(valid),
                width = 3,
                height = 1,
                pixelStride = 4,
                rowStride = 16
            )
        )
    }

    @Test
    fun `packRgbaRows rejects zero width or height`() {
        for (dims in listOf(0 to 1, 1 to 0, 0 to 0)) {
            val (w, h) = dims
            var failed = false
            try {
                ScreenshotBitmapEncoder.packRgbaRows(
                    buffer = ByteBuffer.wrap(ByteArray(16)),
                    width = w,
                    height = h,
                    pixelStride = 4,
                    rowStride = 16
                )
            } catch (_: IllegalArgumentException) {
                failed = true
            }
            assertTrue("width=$w height=$h 必须显式拒绝", failed)
        }
    }

    @Test
    fun `packRgbaRows rejects rowStride that is not a whole pixel multiple`() {
        // rowStride=11 < rowBytes=12（width=3）：连一整行像素都放不下，必须显式拒绝
        var tooSmallFailed = false
        try {
            ScreenshotBitmapEncoder.packRgbaRows(
                buffer = ByteBuffer.wrap(ByteArray(32)),
                width = 3,
                height = 2,
                pixelStride = 4,
                rowStride = 11
            )
        } catch (_: IllegalArgumentException) {
            tooSmallFailed = true
        }
        assertTrue("rowStride 小于 rowBytes 时必须显式拒绝", tooSmallFailed)
    }

    @Test
    fun `packRgbaRows crops a non-pixel-aligned rowStride correctly`() {
        // width=2（rowBytes=8）、rowStride=11：能放下整行但不是 4 的倍数（非整像素对齐）。
        // 必须严格按 rowStride=11 逐行偏移取 8 字节，3 字节填充不得混入结果。
        val raw = byteArrayOf(
            1, 2, 3, 4, 5, 6, 7, 8, 90, 91, 92,        // row 0: 8 valid + 3 padding
            11, 12, 13, 14, 15, 16, 17, 18, 93, 94, 95 // row 1: 8 valid + 3 padding
        )
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 11, 12, 13, 14, 15, 16, 17, 18),
            ScreenshotBitmapEncoder.packRgbaRows(
                buffer = ByteBuffer.wrap(raw),
                width = 2,
                height = 2,
                pixelStride = 4,
                rowStride = 11
            )
        )
    }

    @Test
    fun `packRgbaRows takes only valid rows when buffer is longer than requiredBytes`() {
        // width=2, height=2, rowStride=8：requiredBytes = 8 + 8 = 16。
        // ImageReader 按 maxImages 预分配，buffer 往往远长于单帧所需；多余字节绝不能混进结果。
        val raw = byteArrayOf(
            1, 2, 3, 4, 5, 6, 7, 8,      // row 0
            9, 10, 11, 12, 13, 14, 15, 16, // row 1
            99, 99, 99, 99, 99, 99, 99, 99 // 下一帧 / 预分配余量（必须被忽略）
        )
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16),
            ScreenshotBitmapEncoder.packRgbaRows(
                buffer = ByteBuffer.wrap(raw),
                width = 2,
                height = 2,
                pixelStride = 4,
                rowStride = 8
            )
        )
    }
}
