package com.lovebrain.app.domain

/**
 * 按需「一键截屏」安全裁决策略（无 App 白名单，默认对系统窗/敏感 App/凭据节点 fail-closed）。
 *
 * 规则（顺序即优先级）：
 * 1. 前台包名为空 → 拒绝（`no_source_package`）。
 * 2. 自己的进程 → 拒绝（`own_process`）。
 * 3. 系统级窗口（通知栏/锁屏/系统弹窗）或系统组件包（systemui / android / settings / keyguard / intentresolver）→ 拒绝（`system_window`）。
 * 4. 凭据节点扫描触顶未走完 → 拒绝（`credential_scan_incomplete`）：未能证明页面无凭据节点，绝不放行。
 * 5. 密码输入节点 → 拒绝（`password_field`）。
 * 6. 验证码输入节点 → 拒绝（`verification_code_field`）。
 * 7. 敏感 App（银行/支付/密码器/验证器/医疗/企业身份）→ 拒绝（`sensitive_app`）。
 * 8. 其余普通聊天应用 → 放行（`Allow`）。
 *
 * 纯 Kotlin 实现，零 Android 依赖，便于完整矩阵单元测试。
 */
object CapturePolicy {

    /** 截屏采集最低支持的 Android API 版本（Android 11 / API 30 起支持 AccessibilityService.takeScreenshot） */
    const val MIN_SCREENSHOT_API = 30

    /**
     * 两次截屏请求之间的最小冷却间隔（毫秒），匹配 Android 11+ 系统 1000ms takeScreenshot 频控，
     * 防止失败/取消后连点撞穿系统 `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT`。
     */
    const val MIN_CAPTURE_INTERVAL_MS = 1_100L

    const val REASON_NO_SOURCE_PACKAGE = "no_source_package"
    const val REASON_OWN_PROCESS = "own_process"
    const val REASON_SYSTEM_WINDOW = "system_window"
    const val REASON_PASSWORD_FIELD = "password_field"
    const val REASON_VERIFICATION_CODE_FIELD = "verification_code_field"
    /** 凭据节点扫描触顶未走完：无法证明页面不含凭据节点，fail-closed 拒绝 */
    const val REASON_CREDENTIAL_SCAN_INCOMPLETE = "credential_scan_incomplete"
    const val REASON_SENSITIVE_APP = "sensitive_app"
    const val REASON_SERVICE_NOT_RUNNING = "service_not_running"
    const val REASON_SWITCH_OFF = "switch_off"
    const val REASON_CONSENT_PENDING = "consent_pending"
    const val REASON_UNSUPPORTED_OS = "unsupported_os_version"
    const val REASON_RATE_LIMITED = "rate_limited"
    const val REASON_SECURE_WINDOW = "secure_window_blocked"
    const val REASON_CAPTURE_IN_PROGRESS = "capture_in_progress"
    const val REASON_CAPTURE_FAILED = "capture_failed"
    const val REASON_STORAGE_FAILED = "storage_failed"

    /** 单条裁决结果，仅携带原因标签（绝不包含任何正文或聊天内容） */
    sealed interface Decision {
        data object Allow : Decision
        data class Deny(val reason: String) : Decision {
            fun toUserMessage(): String = denyReasonToUserMessage(reason)
        }
    }

    /** 按需截屏时能够观察到的最小活动窗口事实 */
    data class Observation(
        val sourcePackage: String,
        val ownPackage: String,
        val windowIsSystemLevel: Boolean = false,
        val hasPasswordNode: Boolean = false,
        val hasVerificationCodeNode: Boolean = false,
        /** 凭据节点扫描触顶未走完（仍有未访问节点）：页面凭据状态未知，等价于「无法证明安全」 */
        val credentialScanIncomplete: Boolean = false
    )

    /**
     * 敏感 App 关键词：按包名「段」做前缀匹配，拒绝银行/支付/密码管理器/验证器/医疗/企业身份类应用。
     *
     * 不收 3~4 字母泛化词（pay / otp / abc / cmb / boc …），避免误伤普通聊天应用。
     */
    private val SECOND_REJECT_KEYWORDS = listOf(
        // 支付 / 银行 / 证券 / 加密资产
        "bank", "banking", "wallet", "finance", "financial", "securities", "trading", "brokerage",
        "alipay", "wechatpay", "unionpay", "paypal", "stripe", "payment", "payments",
        "tenpay", "icbc", "ccb", "cmbchina", "spdb", "cib", "ceb", "citicbank", "hsbc", "citibank", "chase",
        "fintech", "crypto", "binance", "coinbase", "okx", "huobi",
        // 凭据 / 密码管理器 / 验证器
        "password", "passbook", "passwd", "passkey",
        "1password", "onepassword", "lastpass", "bitwarden", "keepass", "keeper",
        "dashlane", "nordpass", "protonpass", "enpass", "roboform",
        "authenticator", "authy", "totp", "2fas", "aegis",
        // 医疗与企业身份
        "medical", "hospital", "clinic", "healthcare", "patient", "pharmacy", "psychiatry", "therapy",
        "okta", "adfs", "keycloak", "pingid", "duo"
    )

    /** 系统组件包——精确前缀匹配，归入系统窗口拒绝 */
    private val SYSTEM_EXACT_PREFIXES = listOf(
        "com.android.settings",
        "com.android.systemui",
        "com.android.keyguard",
        "com.android.intentresolver"
    )

    private val VERIFICATION_CODE_HINTS = listOf(
        "验证码", "驗證碼", "校验码", "校驗碼", "认证码", "認證碼",
        "动态密码", "動態密碼", "短信密码", "短訊密碼",
        "verification code", "verify code", "one-time code", "one time code",
        "security code", "passcode"
    )

    private val ENGLISH_OTP_HINT = Regex("""\botp\b""", RegexOption.IGNORE_CASE)

    fun decide(obs: Observation): Decision {
        val pkg = obs.sourcePackage.trim()
        if (pkg.isEmpty()) return Decision.Deny(REASON_NO_SOURCE_PACKAGE)
        if (pkg == obs.ownPackage) return Decision.Deny(REASON_OWN_PROCESS)
        if (obs.windowIsSystemLevel || isSystemPackage(pkg)) return Decision.Deny(REASON_SYSTEM_WINDOW)
        if (obs.credentialScanIncomplete) return Decision.Deny(REASON_CREDENTIAL_SCAN_INCOMPLETE)
        if (obs.hasPasswordNode) return Decision.Deny(REASON_PASSWORD_FIELD)
        if (obs.hasVerificationCodeNode) return Decision.Deny(REASON_VERIFICATION_CODE_FIELD)
        if (isSecondRejectApp(pkg)) return Decision.Deny(REASON_SENSITIVE_APP)

        return Decision.Allow
    }

    /** 系统级包名判定（含裸 `android` 与系统设置/锁屏/状态栏/分享选择器，含其子包）。 */
    fun isSystemPackage(pkg: String): Boolean {
        val lower = pkg.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower == "android" || SYSTEM_EXACT_PREFIXES.any { lower == it || lower.startsWith("$it.") }
    }

    /** 敏感 App / 系统组件判定：仅按包名分段前缀匹配（及微信/支付宝明确多段支付包名），绝不误杀普通聊天包名。 */
    fun isSecondRejectApp(pkg: String): Boolean {
        val lower = pkg.trim().lowercase()
        if (lower.isEmpty()) return false
        if (SYSTEM_EXACT_PREFIXES.any { lower == it || lower.startsWith("$it.") }) return true
        if (lower == "com.tencent.wx.pay" ||
            lower.startsWith("com.tencent.wx.pay.") ||
            lower == "com.tencent.wechat.pay" ||
            lower.startsWith("com.tencent.wechat.pay.") ||
            lower == "com.tencent.weixin.pay" ||
            lower.startsWith("com.tencent.weixin.pay.")
        ) {
            return true
        }
        val segments = lower.split('.').filter { it.isNotEmpty() }
        return segments.any { seg -> SECOND_REJECT_KEYWORDS.any { seg == it || seg.startsWith(it) } }
    }

    /**
     * 判定节点是否为疑似密码输入节点。
     * 仅依赖 `isPassword`、`className` 与密码类 `inputType` 变体标志，绝不读取节点正文。
     */
    fun looksLikeCredentialNode(
        className: String?,
        isPassword: Boolean,
        textHintsPasswordInputType: Boolean
    ): Boolean {
        if (isPassword) return true
        if (!textHintsPasswordInputType) return false
        val cn = className?.lowercase().orEmpty()
        return cn.contains("edittext") || cn.contains("textfield")
    }

    /**
     * 判定节点是否为疑似验证码输入节点。
     * 仅当 `hintText` 明确命中验证码关键词或独立词 `otp` 时返回 true，绝不读取用户已输入正文，
     * 也不凭普通数字输入类型（如发红包、转账、搜索数字框）误杀。
     */
    fun looksLikeVerificationCodeHint(hintText: String?): Boolean {
        val hint = hintText?.trim()?.lowercase().orEmpty()
        if (hint.isEmpty()) return false
        return VERIFICATION_CODE_HINTS.any { hint.contains(it) } ||
            ENGLISH_OTP_HINT.containsMatchIn(hint)
    }

    /**
     * 计算截屏冷却剩余毫秒数；返回 0 表示允许本次截屏。
     * 基于最近一次发起截屏请求的时刻计算（失败/取消路径亦计入）；
     * 时钟回拨（`nowMs < lastCaptureAttemptAtMs`）时安全归零，不永久锁死。
     */
    fun rateLimitRemainingMs(
        nowMs: Long,
        lastCaptureAttemptAtMs: Long,
        minIntervalMs: Long = MIN_CAPTURE_INTERVAL_MS
    ): Long {
        if (lastCaptureAttemptAtMs <= 0L || minIntervalMs <= 0L) return 0L
        val elapsed = nowMs - lastCaptureAttemptAtMs
        if (elapsed < 0L || elapsed >= minIntervalMs) return 0L
        return minIntervalMs - elapsed
    }

    /** 将稳定拒绝原因标签映射为面向用户的明确中文提示。 */
    fun denyReasonToUserMessage(reason: String): String = when (reason) {
        REASON_SERVICE_NOT_RUNNING -> "无障碍服务未运行，请先在系统设置开启 LoveBrain 无障碍服务"
        REASON_SWITCH_OFF -> "截屏采集已关闭，请先在主应用开启"
        REASON_CONSENT_PENDING -> "请先在主应用阅读并同意最新截屏隐私说明"
        REASON_UNSUPPORTED_OS -> "截屏采集需要 Android 11 及以上系统"
        REASON_RATE_LIMITED -> "截屏过于频繁，请稍后再试"
        REASON_CAPTURE_IN_PROGRESS -> "正在截屏，请稍候"
        REASON_SECURE_WINDOW -> "当前页面受系统安全保护，无法截屏"
        REASON_OWN_PROCESS -> "无法截取 LoveBrain 自身界面"
        REASON_NO_SOURCE_PACKAGE -> "未识别到当前前台应用，请切回聊天页面后重试"
        REASON_SYSTEM_WINDOW -> "当前为系统界面，暂不支持截屏采集"
        REASON_PASSWORD_FIELD, REASON_VERIFICATION_CODE_FIELD -> "当前页面包含密码或验证码输入，已跳过截屏"
        REASON_CREDENTIAL_SCAN_INCOMPLETE -> "当前页面内容过多，无法确认是否包含密码输入，已跳过截屏"
        REASON_SENSITIVE_APP -> "当前为敏感应用，暂不支持截屏采集"
        else -> "截屏失败，请稍后重试"
    }
}
