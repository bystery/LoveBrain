package com.lovebrain.app.domain

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.CapturePolicy.Decision
import com.lovebrain.app.domain.CapturePolicy.Observation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 按需「一键截屏」安全裁决矩阵（无 App 白名单）：
 * - 普通聊天 App 直接放行；
 * - 空包名 / 自身进程 / 系统窗与系统组件 / 敏感 App（银行支付密码医疗等）/ 密码与验证码节点 / 凭据扫描触顶全部 fail-closed 拒绝；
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
    fun `system component subpackages are classified as system window instead of sensitive app`() {
        val subPackages = listOf(
            "com.android.systemui.shared",
            "com.android.keyguard.wallpaper",
            "com.android.intentresolver.picker",
            "com.android.settings.development"
        )
        for (pkg in subPackages) {
            assertTrue("expected system package check for $pkg", CapturePolicy.isSystemPackage(pkg))
            assertEquals(
                "子包必须归入 system_window，而不是 sensitive_app：$pkg",
                Decision.Deny(CapturePolicy.REASON_SYSTEM_WINDOW),
                CapturePolicy.decide(observe(pkg))
            )
        }
        // 仅点分边界算子包，`com.android.systemuiplugin` 这类同前缀的第三方包不得被误判
        assertFalse(CapturePolicy.isSystemPackage("com.android.systemuiplugin"))
        assertEquals(Decision.Allow, CapturePolicy.decide(observe("com.android.systemuiplugin")))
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
    fun `credential scan hitting node cap is denied fail-closed for normal chat apps`() {
        // 凭据节点 BFS 触顶未走完 → 页面凭据状态未知，普通聊天应用也必须拒绝，绝不放行截屏
        val incomplete = CapturePolicy.decide(
            Observation(
                sourcePackage = "com.tencent.mm",
                ownPackage = "com.lovebrain.app",
                credentialScanIncomplete = true
            )
        )
        assertEquals(Decision.Deny(CapturePolicy.REASON_CREDENTIAL_SCAN_INCOMPLETE), incomplete)

        // 面向用户的提示必须明确且不泄露任何页面内容
        val message = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CREDENTIAL_SCAN_INCOMPLETE)
        assertTrue(message.isNotBlank())
        assertTrue("未知原因不得回落到通用兜底文案", message != CapturePolicy.denyReasonToUserMessage("unknown_reason"))
        assertTrue(message.contains("无法确认"))
    }

    @Test
    fun `credential scan incomplete ranks below system window but above password, otp and sensitive app`() {
        val base = Observation(
            sourcePackage = "com.eg.android.AlipayGphone",
            ownPackage = "com.lovebrain.app",
            hasPasswordNode = true,
            hasVerificationCodeNode = true,
            credentialScanIncomplete = true
        )
        // 系统窗优先级最高
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_SYSTEM_WINDOW),
            CapturePolicy.decide(base.copy(windowIsSystemLevel = true))
        )
        // 自身进程更早
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_OWN_PROCESS),
            CapturePolicy.decide(base.copy(ownPackage = "com.eg.android.AlipayGphone"))
        )
        // 触顶优先于密码/验证码/敏感 App：扫描未走完时无法断言「找到了凭据节点」，必须报真实原因
        assertEquals(Decision.Deny(CapturePolicy.REASON_CREDENTIAL_SCAN_INCOMPLETE), CapturePolicy.decide(base))
    }

    @Test
    fun `credential scan incomplete defaults to false and leaves existing allow decisions untouched`() {
        // 默认值 false：原有 Observation 调用点无需改动，普通聊天应用照旧放行
        assertEquals(Decision.Allow, CapturePolicy.decide(observe("com.tencent.mm")))
        assertEquals(
            Decision.Allow,
            CapturePolicy.decide(
                Observation(
                    sourcePackage = "com.whatsapp",
                    ownPackage = "com.lovebrain.app",
                    credentialScanIncomplete = false
                )
            )
        )
        // 队列清空（未触顶）时即便节点数再多也放行：只有 scanIncomplete 才触发拒绝
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_SENSITIVE_APP),
            CapturePolicy.decide(observe("com.example.wallet", otpNode = false, passwordNode = false))
        )
    }

    @Test
    fun `credential and verification-code detection keys off password variants and explicit hints without blocking normal number inputs`() {
        assertFalse(CapturePolicy.looksLikeCredentialNode("android.widget.TextView", false, false))
        assertTrue(CapturePolicy.looksLikeCredentialNode("android.widget.EditText", false, true))
        assertTrue(CapturePolicy.looksLikeCredentialNode("android.widget.EditText", true, false))

        // 普通数字输入框（如微信发红包/转账/搜索数字 EditText）即使无 hint 或为普通提示，也必须放行
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint(null))
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint(""))
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint("输入金额"))
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint("输入消息"))
        // 独立词 otp 边界匹配：避免误伤 photo / proto 等普通词
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint("photo caption"))
        // 明确命中验证码 hint 或独立词 otp 时准确拦截
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("请输入验证码"))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("请输入6位验证码"))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("Enter OTP"))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint("Verification code"))
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint(null))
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

    @Test
    fun `on-demand screenshot policy enforces api30, v2 disclosure, priority order, and fail-closed messages`() {
        assertEquals(30, CapturePolicy.MIN_SCREENSHOT_API)
        assertEquals(2, AppConfig.CAPTURE_DISCLOSURE_VERSION)
        assertEquals("com.lovebrain.app.service.CopyCaptureService", AppConfig.CAPTURE_SERVICE_COMPONENT)

        val allTriggered = CapturePolicy.decide(
            Observation(
                sourcePackage = "com.eg.android.AlipayGphone",
                ownPackage = "com.eg.android.AlipayGphone",
                windowIsSystemLevel = true,
                hasPasswordNode = true,
                hasVerificationCodeNode = true
            )
        )
        assertEquals(Decision.Deny(CapturePolicy.REASON_OWN_PROCESS), allTriggered)

        val systemOverSensitiveAndCred = CapturePolicy.decide(
            Observation(
                sourcePackage = "com.eg.android.AlipayGphone",
                ownPackage = "com.lovebrain.app",
                windowIsSystemLevel = true,
                hasPasswordNode = true,
                hasVerificationCodeNode = true
            )
        )
        assertEquals(Decision.Deny(CapturePolicy.REASON_SYSTEM_WINDOW), systemOverSensitiveAndCred)

        val passwordOverOtpAndSensitive = CapturePolicy.decide(
            Observation(
                sourcePackage = "com.eg.android.AlipayGphone",
                ownPackage = "com.lovebrain.app",
                hasPasswordNode = true,
                hasVerificationCodeNode = true
            )
        )
        assertEquals(Decision.Deny(CapturePolicy.REASON_PASSWORD_FIELD), passwordOverOtpAndSensitive)

        val otpOverSensitive = CapturePolicy.decide(
            Observation(
                sourcePackage = "com.eg.android.AlipayGphone",
                ownPackage = "com.lovebrain.app",
                hasVerificationCodeNode = true
            )
        )
        assertEquals(Decision.Deny(CapturePolicy.REASON_VERIFICATION_CODE_FIELD), otpOverSensitive)

        assertTrue(CapturePolicy.isSystemPackage("  com.android.settings.sound  "))
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_SYSTEM_WINDOW),
            CapturePolicy.decide(observe("  ANDROID  "))
        )
        assertEquals(Decision.Allow, CapturePolicy.decide(observe("com.tencent.mm")))

        val allReasons = listOf(
            CapturePolicy.REASON_NO_SOURCE_PACKAGE,
            CapturePolicy.REASON_OWN_PROCESS,
            CapturePolicy.REASON_SYSTEM_WINDOW,
            CapturePolicy.REASON_PASSWORD_FIELD,
            CapturePolicy.REASON_VERIFICATION_CODE_FIELD,
            CapturePolicy.REASON_CREDENTIAL_SCAN_INCOMPLETE,
            CapturePolicy.REASON_SENSITIVE_APP,
            CapturePolicy.REASON_SERVICE_NOT_RUNNING,
            CapturePolicy.REASON_SWITCH_OFF,
            CapturePolicy.REASON_CONSENT_PENDING,
            CapturePolicy.REASON_UNSUPPORTED_OS,
            CapturePolicy.REASON_RATE_LIMITED,
            CapturePolicy.REASON_SECURE_WINDOW,
            CapturePolicy.REASON_CAPTURE_IN_PROGRESS,
            CapturePolicy.REASON_CAPTURE_FAILED,
            CapturePolicy.REASON_STORAGE_FAILED
        )
        assertEquals(allReasons.size, allReasons.toSet().size)
        for (reason in allReasons) {
            assertTrue(
                "expected non-blank fail-closed message for $reason",
                CapturePolicy.denyReasonToUserMessage(reason).isNotBlank()
            )
        }
        assertTrue(CapturePolicy.denyReasonToUserMessage("unknown_reason").isNotBlank())
    }

    @Test
    fun `accessibility config and manifest enforce zero-event monitoring and on-demand screenshot boundaries`() {
        val mainDir = File("src/main")
            .takeIf { it.isDirectory }
            ?: File("app/src/main")
        assertTrue("找不到主源码目录：$mainDir", mainDir.isDirectory)

        val configFile = File(mainDir, "res/xml/accessibility_config.xml")
        assertTrue("找不到无障碍配置文件：$configFile", configFile.isFile)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val root = factory.newDocumentBuilder().parse(configFile).documentElement
        assertEquals("accessibility-service", root.tagName)
        assertEquals("true", root.getAttribute("android:canTakeScreenshot"))
        assertEquals("true", root.getAttribute("android:canRetrieveWindowContent"))
        assertEquals("", root.getAttribute("android:accessibilityEventTypes"))
        assertEquals("", root.getAttribute("android:notificationTimeout"))
        assertEquals("", root.getAttribute("android:packageNames"))
        assertEquals("", root.getAttribute("android:canPerformGestures"))
        assertEquals(0, root.getElementsByTagName("accessibility-service").length)

        val manifestFile = File(mainDir, "AndroidManifest.xml")
        assertTrue("找不到 AndroidManifest.xml：$manifestFile", manifestFile.isFile)
        val manifestRoot = factory.newDocumentBuilder().parse(manifestFile).documentElement
        assertEquals("manifest", manifestRoot.tagName)
        assertEquals(0, manifestRoot.getElementsByTagName("receiver").length)

        val serviceNodes = manifestRoot.getElementsByTagName("service")
        var foundCaptureService = false
        for (i in 0 until serviceNodes.length) {
            val node = serviceNodes.item(i) as Element
            if (node.getAttribute("android:name") == ".service.CopyCaptureService") {
                foundCaptureService = true
                assertEquals("false", node.getAttribute("android:exported"))
                assertEquals(
                    "android.permission.BIND_ACCESSIBILITY_SERVICE",
                    node.getAttribute("android:permission")
                )
                val metaNodes = node.getElementsByTagName("meta-data")
                var foundConfigMeta = false
                for (j in 0 until metaNodes.length) {
                    val meta = metaNodes.item(j) as Element
                    if (meta.getAttribute("android:name") == "android.accessibilityservice" &&
                        meta.getAttribute("android:resource") == "@xml/accessibility_config"
                    ) {
                        foundConfigMeta = true
                    }
                }
                assertTrue("CopyCaptureService 必须声明 @xml/accessibility_config", foundConfigMeta)
            }
        }
        assertTrue("AndroidManifest.xml 必须保留 .service.CopyCaptureService 组件名", foundCaptureService)
        val manifestText = manifestFile.readText(Charsets.UTF_8)
        assertFalse("AndroidManifest.xml 不得残留过期的白名单注释", manifestText.contains("白名单"))

        val serviceFile = File(mainDir, "java/com/lovebrain/app/service/CopyCaptureService.kt")
        assertTrue("找不到 CopyCaptureService.kt：$serviceFile", serviceFile.isFile)
        val serviceSrc = serviceFile.readText(Charsets.UTF_8)
        assertTrue(serviceSrc.contains("eventTypes = 0"))
        assertTrue(serviceSrc.contains("notificationTimeout = 0L"))
        val emptyOnEvent = Regex(
            """override\s+fun\s+onAccessibilityEvent\([^)]*\)\s*\{\s*(//[^\n]*\s*)*\}"""
        )
        assertTrue("onAccessibilityEvent 必须保持彻底空实现", emptyOnEvent.containsMatchIn(serviceSrc))
        assertFalse(serviceSrc.contains("onAnyPreferenceChanged"))
        assertFalse(serviceSrc.contains("registerReceiver"))
        assertFalse(serviceSrc.contains("captureAllowedPackages"))
    }

    @Test
    fun `copy capture credential scan allows normal numeric EditText and blocks numeric password and verification code hints`() {
        val mainDir = File("src/main")
            .takeIf { it.isDirectory }
            ?: File("app/src/main")
        val serviceFile = File(mainDir, "java/com/lovebrain/app/service/CopyCaptureService.kt")
        assertTrue("找不到 CopyCaptureService.kt：$serviceFile", serviceFile.isFile)
        val serviceSrc = serviceFile.readText(Charsets.UTF_8)
        assertFalse("已删除的零调用死函数 findActiveWindowPackage 不得残留", serviceSrc.contains("findActiveWindowPackage"))
        assertTrue(
            "密码判定必须识别 TYPE_NUMBER_VARIATION_PASSWORD",
            serviceSrc.contains("InputType.TYPE_NUMBER_VARIATION_PASSWORD")
        )
        assertFalse(
            "严禁将普通 TYPE_CLASS_NUMBER 无条件当作密码或验证码拦截",
            Regex("""isPasswordInput\s*=\s*isNumberInput""").containsMatchIn(serviceSrc)
        )

        // 通过反射直接验证 CopyCaptureService.isPasswordInputType(int) 的真实字节码裁决逻辑
        val serviceClass = Class.forName("com.lovebrain.app.service.CopyCaptureService")
        val companionInstance = serviceClass.getField("Companion").get(null)
        val companionClass = companionInstance.javaClass
        val isPasswordInputType = companionClass.getDeclaredMethod("isPasswordInputType", Int::class.javaPrimitiveType)
        isPasswordInputType.isAccessible = true
        fun checkPwd(inputType: Int): Boolean = isPasswordInputType.invoke(companionInstance, inputType) as Boolean

        // Android InputType 位常量
        val typeNull = 0
        val typeClassNumber = 0x00000002
        val typeClassText = 0x00000001
        val typeClassPhone = 0x00000003
        val numberVariationPassword = 0x00000010
        val textVariationPassword = 0x00000080
        val textVariationVisiblePassword = 0x00000090
        val textVariationWebPassword = 0x000000e0

        // 普通 EditText 文本/聊天框与普通数字输入框（发红包/转账/搜索/电话）必须放行
        assertFalse(checkPwd(typeNull))
        assertFalse(checkPwd(typeClassText))
        assertFalse(checkPwd(typeClassNumber))
        assertFalse(checkPwd(typeClassPhone))

        // 四类密码 inputType 变体必须准确拦截
        assertTrue(checkPwd(typeClassNumber or numberVariationPassword))
        assertTrue(checkPwd(typeClassText or textVariationPassword))
        assertTrue(checkPwd(typeClassText or textVariationVisiblePassword))
        assertTrue(checkPwd(typeClassText or textVariationWebPassword))

        // 结合 CapturePolicy.looksLikeCredentialNode 验证完整节点判定
        assertFalse(
            CapturePolicy.looksLikeCredentialNode(
                className = "android.widget.EditText",
                isPassword = false,
                textHintsPasswordInputType = checkPwd(typeClassNumber)
            )
        )
        assertTrue(
            CapturePolicy.looksLikeCredentialNode(
                className = "android.widget.EditText",
                isPassword = false,
                textHintsPasswordInputType = checkPwd(typeClassNumber or numberVariationPassword)
            )
        )
        assertTrue(
            CapturePolicy.looksLikeCredentialNode(
                className = "android.widget.EditText",
                isPassword = false,
                textHintsPasswordInputType = checkPwd(typeClassText or textVariationPassword)
            )
        )

        // 验证码输入框仅在 hint 明确命中时拦截
        assertFalse(CapturePolicy.looksLikeVerificationCodeHint(hintText = "输入金额"))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint(hintText = "请输入短信验证码"))
        assertTrue(CapturePolicy.looksLikeVerificationCodeHint(hintText = "Enter OTP"))
    }
}
