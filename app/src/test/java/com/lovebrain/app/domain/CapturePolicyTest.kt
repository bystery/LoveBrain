package com.lovebrain.app.domain

import com.lovebrain.app.domain.CapturePolicy.Decision
import com.lovebrain.app.domain.CapturePolicy.Observation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按需「一键截屏」安全裁决矩阵（无 App 白名单）：
 * - 普通聊天 App 直接放行；
 * - 空包名 / 自身进程 / 系统窗与系统组件 / 敏感 App（银行支付密码医疗等）/ 密码与验证码节点全部 fail-closed 拒绝；
 * - 频控冷却与拒绝提示映射完整覆盖。
 */
class CapturePolicyTest {

    private fun observe(
        pkg: String,
        systemWindow: Boolean = false,
        passwordNode: Boolean = false,
        otpNode: Boolean = false
    ) = Observation(
        sourcePackage = pkg,
        ownPackage = "com.lovebrain.app",
        windowIsSystemLevel = systemWindow,
        hasPasswordNode = passwordNode,
        hasVerificationCodeNode = otpNode
    )

    @Test
    fun `blank source package is denied`() {
        val decision = CapturePolicy.decide(observe("   "))
        assertEquals(Decision.Deny(CapturePolicy.REASON_NO_SOURCE_PACKAGE), decision)
        assertTrue((decision as Decision.Deny).toUserMessage().isNotBlank())
    }

    @Test
    fun `own process is always denied`() {
        val decision = CapturePolicy.decide(observe("com.lovebrain.app"))
        assertEquals(Decision.Deny(CapturePolicy.REASON_OWN_PROCESS), decision)
        assertTrue((decision as Decision.Deny).toUserMessage().contains("LoveBrain"))
    }

    @Test
    fun `regular chat apps are allowed without any allowlist`() {
        val chatApps = listOf(
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.whatsapp",
            "org.telegram.messenger",
            "com.sina.weibo",
            "com.payne.chatapp",
            "com.example.payne.chat"
        )
        for (pkg in chatApps) {
            assertEquals("expected Allow for $pkg", Decision.Allow, CapturePolicy.decide(observe(pkg)))
        }
    }

    @Test
    fun `system windows and system component packages are denied`() {
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_SYSTEM_WINDOW),
            CapturePolicy.decide(observe("com.tencent.mm", systemWindow = true))
        )
        val systemPackages = listOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.settings.intelligence",
            "com.android.keyguard",
            "com.android.intentresolver"
        )
        for (pkg in systemPackages) {
            assertTrue("expected system package check for $pkg", CapturePolicy.isSystemPackage(pkg))
            assertEquals(
                "expected system_window deny for $pkg",
                Decision.Deny(CapturePolicy.REASON_SYSTEM_WINDOW),
                CapturePolicy.decide(observe(pkg))
            )
        }
        assertFalse(CapturePolicy.isSystemPackage("com.android.settings_fake"))
    }

    @Test
    fun `sensitive banking payment password medical and enterprise auth apps are denied`() {
        val sensitiveApps = listOf(
            "com.eg.android.AlipayGphone",
            "com.tencent.wx.pay",
            "com.bankofchina.app",
            "com.example.paymentstore",
            "com.example.wallet",
            "com.bitwarden.android",
            "com.onepassword.android",
            "com.google.android.apps.authenticator2",
            "com.example.medical",
            "com.example.hospital",
            "com.example.healthcare",
            "com.okta.android"
        )
        for (pkg in sensitiveApps) {
            assertTrue("expected sensitive reject for $pkg", CapturePolicy.isSecondRejectApp(pkg))
            assertEquals(
                "expected sensitive_app deny for $pkg",
                Decision.Deny(CapturePolicy.REASON_SENSITIVE_APP),
                CapturePolicy.decide(observe(pkg))
            )
        }
    }

    @Test
    fun `password and verification code nodes are denied even inside normal chat apps`() {
        val pwdDecision = CapturePolicy.decide(observe("com.tencent.mm", passwordNode = true))
        assertEquals(Decision.Deny(CapturePolicy.REASON_PASSWORD_FIELD), pwdDecision)

        val otpDecision = CapturePolicy.decide(observe("com.tencent.mm", otpNode = true))
        assertEquals(Decision.Deny(CapturePolicy.REASON_VERIFICATION_CODE_FIELD), otpDecision)
    }

    @Test
    fun `credential and verification-code detection keys off flags and hints not body text`() {
        assertFalse(CapturePolicy.looksLikeCredentialNode("android.widget.TextView", false, false))
        assertTrue(CapturePolicy.looksLikeCredentialNode("android.widget.EditText", false, true))
        assertTrue(CapturePolicy.looksLikeCredentialNode("android.widget.EditText", true, false))

        assertFalse(CapturePolicy.looksLikeVerificationCodeHint("android.widget.EditText", "输入消息", false))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("android.widget.EditText", "请输入验证码", false))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("android.widget.EditText", "Enter OTP", false))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("android.widget.EditText", "Verification code", false))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("android.widget.EditText", null, isNumberInput = true))
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint("android.widget.TextView", null, isNumberInput = true))
    }

    @Test
    fun `rate limit enforces cooldown window and recovers after clock rollback`() {
        assertEquals(1_100L, CapturePolicy.MIN_CAPTURE_INTERVAL_MS)
        assertEquals(0L, CapturePolicy.rateLimitRemainingMs(nowMs = 1_000L, lastCaptureAttemptAtMs = 0L))
        assertEquals(1_100L, CapturePolicy.rateLimitRemainingMs(nowMs = 1_000L, lastCaptureAttemptAtMs = 1_000L))
        assertEquals(800L, CapturePolicy.rateLimitRemainingMs(nowMs = 1_300L, lastCaptureAttemptAtMs = 1_000L))
        assertEquals(100L, CapturePolicy.rateLimitRemainingMs(nowMs = 2_000L, lastCaptureAttemptAtMs = 1_000L))
        assertEquals(0L, CapturePolicy.rateLimitRemainingMs(nowMs = 2_100L, lastCaptureAttemptAtMs = 1_000L))
        assertEquals(0L, CapturePolicy.rateLimitRemainingMs(nowMs = 900L, lastCaptureAttemptAtMs = 1_000L))
    }

    @Test
    fun `explicit user messages cover os version, secure window, rate limit, and privacy blocks`() {
        assertTrue(CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_UNSUPPORTED_OS).contains("Android 11"))
        assertTrue(CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_SECURE_WINDOW).contains("安全保护"))
        assertTrue(CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_RATE_LIMITED).contains("频繁"))
        assertTrue(CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_SENSITIVE_APP).contains("敏感"))
    }
}
