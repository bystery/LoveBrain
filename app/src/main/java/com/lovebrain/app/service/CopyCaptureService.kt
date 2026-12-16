package com.lovebrain.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.lovebrain.app.AppConfig
import com.lovebrain.app.BuildConfig
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.port.CaptureMessageBusPort
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import java.io.File

/**
 * 无障碍服务：感知任意 App 里"长按消息"的动作，实现"复制多条 → 自动积累"。
 *
 * - 捕获到的消息经 [CaptureMessageBusPort] 发出，不直接调用 FloatingService 静态方法
 * - 消息捕获总开关（captureEnabled）与披露同意都在事件入口**先于任何节点读取**判断：
 *   关闭/未同意立即早退，不碰 event.text / event.source（不扫节点、不落正文）
 * - 菜单确认词覆盖 简体「复制」/ 繁体「複製」/ 英文「Copy」（大小写不敏感）
 * - 本地诊断文件（capture_diag.log）只记类型/长度/毫秒，不记内容；仅 debug 构建写
 * - 诊断日志进有界 channel，由 IO worker 批量写
 * - pending 状态与送达面声明均加锁；onUnbind/onDestroy 都退订偏好监听（防服务实例泄漏）
 */
class CopyCaptureService : AccessibilityService() {

    companion object {
        /** 当前隐私披露版本，真源在 [AppConfig.CAPTURE_DISCLOSURE_VERSION]（首页同意入口也要读同一个值）。 */
        const val CURRENT_DISCLOSURE_VERSION = AppConfig.CAPTURE_DISCLOSURE_VERSION

        @Volatile
        var instance: CopyCaptureService? = null
            private set

        @Volatile
        var isRunning: Boolean = false

        /** 诊断文件名 */
        private const val DIAG_FILE = "capture_diag.log"
        /** 诊断文件大小上限 */
        private const val DIAG_MAX_BYTES = 200 * 1024L

        /** 凭据节点探测最多访问多少个节点——大页面不无限遍历 */
        private const val CREDENTIAL_SCAN_MAX_NODES = 120

        internal data class CredentialNodeFlags(
            val hasPassword: Boolean,
            val hasVerificationCode: Boolean
        )

        private val VERIFICATION_CODE_HINTS = listOf(
            "验证码", "驗證碼", "校验码", "校驗碼", "认证码", "認證碼",
            "动态密码", "動態密碼", "短信密码", "短訊密碼",
            "verification code", "verify code", "one-time code", "one time code",
            "security code", "passcode"
        )

        private val ENGLISH_OTP_HINT = Regex("""\botp\b""", RegexOption.IGNORE_CASE)

        private fun looksLikeVerificationCodeNode(
            className: String?,
            hintText: String?,
            isNumberInput: Boolean
        ): Boolean {
            val hint = hintText?.trim()?.lowercase().orEmpty()
            if (VERIFICATION_CODE_HINTS.any { hint.contains(it) } || ENGLISH_OTP_HINT.containsMatchIn(hint)) {
                return true
            }
            val cn = className?.lowercase().orEmpty()
            val isTextInput = cn.contains("edittext") || cn.contains("textfield")
            return isTextInput && isNumberInput
        }

        /**
         * 事件源子树里是否存在凭据输入节点。只看 isPassword、className、hintText 与 inputType，绝不读节点正文。
         *
         * 回收约定与同文件 [traverseBounded] 一致：入参 [root] 的生命周期归系统，这里不碰；
         * 自己 `getChild(i)` 取出的每一个子节点都必须 `recycle()`——出队的当场还，提前命中或预算耗尽时
         * 队列里剩余的由 finally 一并还。无障碍事件是高频回调，漏还的节点会持续占用系统对象池。
         */
        internal fun credentialNodeFlagsIn(root: AccessibilityNodeInfo?): CredentialNodeFlags {
            if (root == null) return CredentialNodeFlags(false, false)
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            try {
                while (queue.isNotEmpty()) {
                    check(visited++ < CREDENTIAL_SCAN_MAX_NODES) { "Credential scan exceeded its node budget" }
                    val node = queue.removeFirst()
                    try {
                        val inputType = node.inputType
                        if (CapturePolicy.looksLikeCredentialNode(
                                className = node.className?.toString(),
                                isPassword = node.isPassword,
                                textHintsPasswordInputType = false
                            )
                        ) {
                            return CredentialNodeFlags(hasPassword = true, hasVerificationCode = false)
                        }
                        if (looksLikeVerificationCodeNode(
                                className = node.className?.toString(),
                                hintText = node.hintText?.toString(),
                                isNumberInput = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER
                            )
                        ) {
                            return CredentialNodeFlags(hasPassword = false, hasVerificationCode = true)
                        }
                        for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
                    } finally {
                        if (node !== root) node.recycle()
                    }
                }
                return CredentialNodeFlags(false, false)
            } finally {
                queue.forEach { it.recycle() }
            }
        }

        // ═══ 拒绝与当场不记的进程内读数 ═══
        //
        // 三颗 @Volatile 读数只记**原因标签与毫秒时刻**，绝不记包名、正文、节点文本。
        // 用途：真机分诊时与 capture_diag.log 互相核对；捕获设置页的状态读的也是这一批判据。
        // 行为：allowlist 空仍然全拒（隐私默认），悬浮窗不在仍然当场不记
        // （不暂存、不补录、不自动拉起）。

        /** 最近一次"事件被拒/被闸住"的原因标签（allowlist_empty / switch_off / consent_pending / …） */
        @Volatile
        var lastRejectReason: String? = null
            private set

        /** 那次拒绝的 uptime 毫秒（0 = 从未发生过） */
        @Volatile
        var lastRejectUptimeMs: Long = 0L
            private set

        /** 长按确认到了内容、却因悬浮窗不在而当场不记的累计次数 */
        @Volatile
        var serviceDownDropCount: Int = 0
            private set

        /** 最近一次当场不记的 uptime 毫秒（0 = 从未发生过） */
        @Volatile
        var lastDropUptimeMs: Long = 0L
            private set

        /**
         * 当前声明到事件送达面（`ServiceInfo.packageNames`）的**包名数量**这一级读数（-1 = 从未设过）。
         * 只记数量，绝不记包名明细、正文、Key——真机分诊时对 `dumpsys accessibility`
         * 的 `packageNames` 行数一眼就能核对。
         */
        @Volatile
        var declaredPackageNameCount: Int = -1
            private set

        /** 记一笔"送达面声明了 N 个包名"读数（数量级，不含明细）。 */
        internal fun recordDeclaredPackageCount(count: Int) {
            declaredPackageNameCount = count
        }

        /** 记一笔拒绝读数。时间参数可注入：JVM 用例不碰 SystemClock。 */
        internal fun recordCaptureReject(reason: String, uptimeMs: Long = SystemClock.uptimeMillis()) {
            lastRejectReason = reason
            lastRejectUptimeMs = uptimeMs
        }

        /** 记一笔"悬浮窗不在 ⇒ 当场不记"读数。 */
        internal fun recordServiceDownDrop(uptimeMs: Long = SystemClock.uptimeMillis()) {
            serviceDownDropCount++
            lastDropUptimeMs = uptimeMs
        }

        /**
         * 菜单里「复制」的英文词：按单词边界匹配，避免把正文里的 "copyright" 之类误认成复制菜单。
         */
        private val ENGLISH_COPY_WORD = Regex("""\bcopy\b""", RegexOption.IGNORE_CASE)

        /**
         * 弹窗菜单是否出现「复制」——简体、繁体、英文三语都认。
         * 只做布尔判定，绝不把传入文本落盘或写日志。
         */
        internal fun isCopyMenuKeyword(text: String?): Boolean {
            if (text.isNullOrEmpty()) return false
            return text.contains("复制") || text.contains("複製") || ENGLISH_COPY_WORD.containsMatchIn(text)
        }

        /** 关闭捕获时主动废弃 pending，无需等下一条 AccessibilityEvent */
        fun discardPendingCapture() {
            instance?.clearPending("capture_toggle_off")
        }
    }

    private var pendingContent: String? = null
    private var pendingTime = 0L
    /** pending 来自哪个 App；窗口事件须同包名才消费（防跨 App 幽灵捕获） */
    private var pendingPkg: String? = null
    /** pending 的代数：每次存/清都 +1，并发消费时用它确认"还是同一次长按" */
    private var pendingGeneration = 0L
    /** 无障碍事件线程与 UI 线程（discardPendingCapture）并发访问 pending 三字段，统一走这把锁 */
    private val pendingLock = Any()

    /** 诊断日志异步写入——有界 channel + IO worker，不阻塞主回调线程 */
    private var diagScope: CoroutineScope? = null
    private var diagChannel: Channel<String>? = null
    private var diagWorkerStarted = false
    /** 诊断 worker 的启动判定锁：appendDiag 会从事件线程与 UI 线程并发进来 */
    private val diagLock = Any()

    /** 一次长按的 pending 快照；只在锁内读写，出了锁就不可变。 */
    private data class PendingCapture(
        val content: String,
        val pkg: String,
        val atUptimeMs: Long,
        val generation: Long
    )

    /** 统一清理 pending 捕获事务，避免多路径手写三字段清理遗漏 */
    internal fun clearPending(reason: String) {
        val hadPending = synchronized(pendingLock) {
            val had = pendingContent != null
            pendingContent = null
            pendingTime = 0L
            pendingPkg = null
            pendingGeneration++
            had
        }

        if (hadPending) {
            appendDiag("PENDING_CLEAR|reason=$reason")
        }
    }

    /** 原子写入一次新的长按结果（覆盖旧 pending，代数 +1）。 */
    private fun storePending(content: String, pkg: String, nowMs: Long) {
        synchronized(pendingLock) {
            pendingContent = content
            pendingTime = nowMs
            pendingPkg = pkg
            pendingGeneration++
        }
    }

    /** 只读快照：保证窗口事件看到的是同一代 pending 的三个字段，不会读到写了一半的中间态。 */
    private fun snapshotPending(): PendingCapture? = synchronized(pendingLock) {
        val content = pendingContent ?: return@synchronized null
        PendingCapture(content, pendingPkg.orEmpty(), pendingTime, pendingGeneration)
    }

    /**
     * 原子摘取：仅当快照之后没有被并发清理/替换（代数未变）时才消费并清空，
     * 避免"开关刚关掉（discardPendingCapture）"与"菜单确认"赛跑时把已废弃的正文投出去。
     */
    private fun takePending(snapshot: PendingCapture): PendingCapture? = synchronized(pendingLock) {
        if (pendingGeneration != snapshot.generation) return@synchronized null
        pendingContent = null
        pendingTime = 0L
        pendingPkg = null
        pendingGeneration++
        snapshot
    }

    /** SettingsStorePort 与消息总线端口（Koin 容器单例，不直认 data 具体类） */
    private val securePrefs: SettingsStorePort by inject()
    private val messageBus: CaptureMessageBusPort by inject()

    /** 上一次真正回写给系统的 allowlist（用来判"内容变了没"，避免每条事件都惊动系统）。 */
    private var lastAppliedPackageNames: Set<String> = emptySet()
    /** 送达面是否已经声明过一次（首次必声明，即使 allowlist 为空也要把"空数组"落出去）。 */
    private var packageScopeApplied = false
    /** 送达面声明的锁：事件线程与偏好监听回调可能并发复检范围 */
    private val scopeLock = Any()

    /**
     * 偏好变更订阅的**取消句柄**。
     *
     * 为什么必须有这一颗：框架是按 `ServiceInfo.packageNames` **在投递之前就滤掉**事件的，
     * 所以"用户刚勾完第二个 App"这个动作**不会有任何事件流进服务**来提醒它复检——
     * 只靠 `onAccessibilityEvent` 里那次复检，新选的那一个永远抓不到，
     * 直到服务被重建（"重新开启才生效"的毛病就是这么来的）。
     * 订阅在偏好上 = 服务不依赖事件也能把送达面跟着范围走。
     */
    private var scopeSubscription: (() -> Unit)? = null

    /**
     * 解绑/销毁共用的退订路径：先把句柄摘下来（不重复退订），再执行取消。
     * 漏退订 = SharedPreferences 持有整颗服务实例，服务死后监听还会回调（内存泄漏 + 幽灵声明）。
     */
    private fun unsubscribeScope() {
        val cancel = synchronized(scopeLock) {
            val current = scopeSubscription
            scopeSubscription = null
            current
        }
        cancel?.invoke()
    }

    /**
     * 把用户勾选的 allowlist 声明到事件送达面 `ServiceInfo.packageNames`。
     *
     * - 唯一真源 = `securePrefs.captureAllowedPackages`，一律经 [CapturePolicy.packageNamesFor] 换算，
     *   绝不把微信/QQ 之类样例包名写死。
     * - 只在内容变化时才回写，减少无谓的系统调用。
     * - 空 allowlist：仍把"空数组"声明出去（＝事件仍全投），但采集边界由 `CapturePolicy.decide`
     *   的 fail-closed 兜住（allowlist 空 → 每条 `allowlist_empty` 全拒）——所以"设了包名"绝不变成"收全部开抓"。
     *
     * **为什么末尾必须 `serviceInfo = info` 回写**：`serviceInfo` 的 getter 返回的是系统侧配置的一份
     * 可读副本；只改副本上的 `packageNames` 字段而不整颗调 setter 交还给系统，改动就留在一个没人看的
     * 对象上，框架的事件过滤条件一个字都没变——范围页保存后不生效，正是漏了这一步。回写才让新范围真正接管投递面。
     */
    private fun syncDeclaredPackageScope(allowed: Set<String>) {
        synchronized(scopeLock) {
            if (packageScopeApplied && allowed == lastAppliedPackageNames) return
            val info = serviceInfo ?: run {
                appendDiag("PACKAGE_SCOPE|noInfo")
                return
            }
            val names = CapturePolicy.packageNamesFor(allowed)
            info.packageNames = names
            serviceInfo = info // ← 回写：没有这一行，上面两行等于没做
            lastAppliedPackageNames = allowed
            packageScopeApplied = true
            recordDeclaredPackageCount(allowed.size)
            appendDiag("PACKAGE_SCOPE|count=${allowed.size}")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        unsubscribeScope()
        clearPending("service_connected_reset")
        instance = this
        isRunning = true
        L.init(this)
        L.w("CopyCaptureService connected v4 (EventBus, long-press capture)")
        // 服务一连上就把当前范围声明出去（此后 allowlist 变更由 onAccessibilityEvent 里的复检接管，
        // 无需重启服务）。
        syncDeclaredPackageScope(securePrefs.captureAllowedPackages)
        // ⚠ 光靠事件里的复检不够：新勾的那一个 App 在**送达面还没跟上之前根本不会有事件进来**
        //（框架按 packageNames 先滤）。所以订阅偏好变更，让范围页一保存就重声明。
        // 幂等由 `syncDeclaredPackageScope` 自己兜（值没变就早退），这里不必再比一次。
        val subscription = securePrefs.onAnyPreferenceChanged {
            syncDeclaredPackageScope(securePrefs.captureAllowedPackages)
        }
        synchronized(scopeLock) { scopeSubscription = subscription }
        appendDiag("SERVICE_CONNECTED")
    }

    override fun onDestroy() {
        clearPending("service_destroy")
        // 先退订：`SharedPreferences` 若还持着这颗监听器，就等于持着整个服务实例（漏 + 服务死后还会回调）
        unsubscribeScope()
        instance = null
        isRunning = false
        // 取消诊断 IO scope
        stopDiagnostics()
        super.onDestroy()
    }

    /**
     * 追加诊断记录——异步写入，不阻塞主回调线程。
     * 格式 `uptimeMs|TAG|detail`，仅记类型/布尔/长度/毫秒，不记内容。
     * 与 [L] 的文件落盘同一红线：release 不写诊断文件，常驻写盘协程也不该在 release 包里存在。
     */
    private fun appendDiag(line: String) {
        if (!BuildConfig.DEBUG) return
        val ts = SystemClock.uptimeMillis()
        val entry = "$ts|$line\n"
        val (scope, channel, startWorker) = synchronized(diagLock) {
            val scope = diagScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO).also { diagScope = it }
            val channel = diagChannel ?: Channel<String>(
                capacity = 64,
                onBufferOverflow = BufferOverflow.DROP_OLDEST
            ).also { diagChannel = it }
            val startWorker = !diagWorkerStarted
            diagWorkerStarted = true
            Triple(scope, channel, startWorker)
        }
        if (startWorker) {
            scope.launch {
                val file = File(filesDir, DIAG_FILE)
                while (true) {
                    val data = channel.receive()
                    try {
                        if (file.exists() && file.length() > DIAG_MAX_BYTES) {
                            file.writeText("")
                        }
                        file.appendText(data)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        L.e("appendDiag async write failed", e)
                    }
                }
            }
        }
        channel.trySend(entry)
    }

    private fun stopDiagnostics() {
        synchronized(diagLock) {
            diagWorkerStarted = false
            diagScope?.cancel()
            diagScope = null
            diagChannel?.cancel()
            diagChannel = null
        }
    }

    /**
     * 有界前序遍历无障碍节点树：共享深度（4 层）、节点预算（256）与截止时间（100ms），
     * 并统一回收自己通过 `getChild(i)` 取出的子节点（入参 [node] 归系统管理，不在此回收）。
     */
    private fun traverseBounded(
        node: AccessibilityNodeInfo?,
        depth: Int = 0,
        maxDepth: Int = 4,
        remainingNodes: IntArray = intArrayOf(256),
        deadlineMs: Long = SystemClock.uptimeMillis() + 100L,
        onNode: (AccessibilityNodeInfo) -> Unit
    ) {
        if (node == null || depth > maxDepth) return
        if (remainingNodes[0] <= 0 || SystemClock.uptimeMillis() > deadlineMs) return
        remainingNodes[0]--
        onNode(node)
        for (i in 0 until node.childCount) {
            if (remainingNodes[0] <= 0 || SystemClock.uptimeMillis() > deadlineMs) break
            val child = node.getChild(i) ?: continue
            try {
                traverseBounded(child, depth + 1, maxDepth, remainingNodes, deadlineMs, onNode)
            } finally {
                child.recycle()
            }
        }
    }

    /**
     * 递归遍历无障碍节点树，收集所有非空文本并取最长的一条（适配文本挂在子节点的消息容器）。
     * 与 [collectAllTextFromTree] 不会在同一次事件中同时调用，避免重复回收同一子节点。
     */
    private fun collectTextFromChildren(node: AccessibilityNodeInfo?, maxDepth: Int = 4): String? {
        var best: String? = null
        traverseBounded(node, maxDepth = maxDepth) { current ->
            current.text?.toString()?.trim()?.let { t ->
                if (t.isNotEmpty()) {
                    val currentBest = best
                    if (currentBest == null || t.length > currentBest.length) {
                        best = t
                    }
                }
            }
        }
        return best
    }

    /**
     * 递归收集节点树中所有文本（用于弹窗菜单关键词匹配，以 "|" 拼接供 contains 校验）。
     */
    private fun collectAllTextFromTree(node: AccessibilityNodeInfo?, maxDepth: Int = 4): String {
        val sb = StringBuilder()
        traverseBounded(node, maxDepth = maxDepth) { current ->
            current.text?.toString()?.trim()?.let { if (it.isNotEmpty()) sb.append(it).append("|") }
            current.contentDescription?.toString()?.trim()?.let { if (it.isNotEmpty()) sb.append(it).append("|") }
        }
        return sb.toString()
    }

    private inline fun <T> AccessibilityEvent.readSource(read: (AccessibilityNodeInfo?) -> T): T {
        val node = source
        try {
            return read(node)
        } finally {
            node?.recycle()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
      try {
        if (instance !== this || !isRunning) return
        // 默认 fail-closed 的 allowlist——只有用户明确选过的聊天 App 才进入捕获，
        // 且即使命中 allowlist，密码/验证码节点与系统窗口仍做二次拒绝。
        val pkg = event.packageName?.toString() ?: return
        val type = event.eventType

        // 消息捕获总开关前置检查 —— 每次事件读取最新值。
        // 必须早于任何节点/正文读取：开关关着时连 event.text / event.source 都不碰（不扫节点、不落正文）。
        // "没写过就是关"的 fail-closed 默认由 SecurePrefs 的 getter 持有（偏好实例从容器注入，非空）；
        // 这里绝不能再串一层"默认开"的空值兜底，那会让第一次进来的开关凭空变成开的。
        val capEnabled = securePrefs.captureEnabled
        if (!capEnabled) {
            clearPending("capture_disabled")
            recordCaptureReject("switch_off")
            val typeTag = when (type) {
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "LONGCLICK"
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW"
                else -> "TYPE$type"
            }
            appendDiag("SWITCH_OFF|type=$typeTag")
            return
        }

        // 无 consent 时立即早退，同样不读取任何节点文字/节点树——
        // 旧版本用户已开启无障碍但未确认新披露时也拦截。
        val consentVersion = securePrefs.accessibilityDisclosureVersion
        if (consentVersion < CURRENT_DISCLOSURE_VERSION) {
            clearPending("disclosure_not_confirmed")
            recordCaptureReject("consent_pending")
            appendDiag("CONSENT_PENDING|version=$consentVersion")
            return
        }

        // 每条事件先复检范围——allowlist 变了就重设 serviceInfo.packageNames，
        // 范围页保存后不用重启服务就生效。读一次复用，别再读第二遍。
        val allowed = securePrefs.captureAllowedPackages
        syncDeclaredPackageScope(allowed)
        val source = CapturePolicy.Observation(
            sourcePackage = pkg,
            allowedPackages = allowed,
            ownPackage = packageName,
            windowIsSystemLevel = isSystemLevelWindow(event)
        )
        val packageDecision = CapturePolicy.decide(source)
        val decision = if (packageDecision is CapturePolicy.Decision.Allow) {
            val credential = event.readSource { credentialNodeFlagsIn(it) }
            CapturePolicy.decide(
                source.copy(
                    hasPasswordNode = credential.hasPassword,
                    hasVerificationCodeNode = credential.hasVerificationCode
                )
            )
        } else packageDecision
        if (decision is CapturePolicy.Decision.Deny) {
            // 只记录裁决原因，绝不记录正文或节点文本。
            // 拒绝从此留一份可核对的进程内读数（捕获设置页的状态读的同一批判据）
            clearPending("capture_denied:${decision.reason}")
            recordCaptureReject(decision.reason)
            appendDiag("DENY|pkg=${pkg.takeLast(24)}|reason=${decision.reason}")
            return
        }

        when (type) {
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val content = event.contentDescription?.toString()?.trim()?.takeIf(String::isNotEmpty)
                    ?: event.text.firstOrNull { !it.isNullOrBlank() }?.toString()?.trim()
                    ?: event.readSource { node ->
                        node?.text?.toString()?.trim()?.takeIf(String::isNotEmpty) ?: collectTextFromChildren(node)
                    }
                if (!content.isNullOrEmpty()) {
                    storePending(content, pkg, SystemClock.uptimeMillis())
                    L.w("long-press stored pending: len=${content.length}")
                    appendDiag("LONGCLICK_ARRIVE|len=${content.length}")
                } else {
                    // 提取失败时必须清空 pending，否则旧值残留到下次捕获造成 off-by-one
                    clearPending("longclick_no_text")
                    appendDiag("LONGCLICK_ARRIVE|len=0|noTextFound|pendingCleared")
                }
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val snapshot = snapshotPending() ?: return
                val joined = buildString {
                    event.text.forEach { append(it).append('|') }
                    event.contentDescription?.let { append(it) }
                }
                val isMessageMenu = isCopyMenuKeyword(joined) || event.readSource { node ->
                    val childTexts = collectAllTextFromTree(node)
                    isCopyMenuKeyword(childTexts)
                }
                val now = SystemClock.uptimeMillis()
                val sinceLongClick = now - snapshot.atUptimeMs
                appendDiag("WINDOW_ARRIVE|menuMatch=$isMessageMenu|pkgMatch=${snapshot.pkg == pkg}|sinceLong=${sinceLongClick}ms|pendingLen=${snapshot.content.length}")
                if (isMessageMenu) {
                    val pkgOk = snapshot.pkg == pkg
                    // 超过 30s 的旧 pending 视为过期（惰性校验，无定时器开销）；慢菜单(>3s)不作废
                    val notExpired = sinceLongClick in 0..AppConfig.PENDING_MAX_AGE_MS
                    if (pkgOk && notExpired) {
                        // 原子消费：若开关刚被关掉（discardPendingCapture 已清 pending），
                        // takePending 返回 null——已废弃的正文不会再被投出去。
                        val pending = takePending(snapshot)
                        if (pending == null) {
                            appendDiag("WINDOW_ARRIVE|PENDING_RACED|skipped")
                        } else if (FloatingService.instance == null) {
                            // 悬浮服务没在跑：当场不记 + 读数留账 + 页面说原因。
                            // 不暂存补录（暂存的旧话会自己冒出来），也不自动拉起悬浮窗去"偷偷开始抓"，
                            // 更不新增暂存队列（那会扩大采集面）。恢复抓取的唯一入口是用户自己点悬浮窗/开始。
                            L.w("FloatingService not running, capture dropped (len=${pending.content.length})")
                            recordServiceDownDrop()
                            appendDiag("CAPTURE_OK|serviceDown|dropped")
                            clearPending("capture_finished")
                        } else {
                            L.w(">>> message menu confirmed, capture len=${pending.content.length}")
                            appendDiag("CAPTURE_OK|len=${pending.content.length}")
                            val accepted = messageBus.emitCapturedMessage(pending.content, SystemClock.uptimeMillis())
                            appendDiag("CAPTURE_EVENTBUS|accepted=$accepted|len=${pending.content.length}")
                            if (!accepted) {
                                recordCaptureReject("eventbus_full")
                                L.w("EventBus buffer busy, capture dropped len=${pending.content.length}")
                                clearPending("eventbus_full")
                            } else {
                                clearPending("capture_finished")
                            }
                        }
                    } else if (!pkgOk) {
                        // 跨 App 的复制菜单不是这次长按的确认——不消费，保留 pending 等原 App 的菜单
                        appendDiag("WINDOW_ARRIVE|CROSS_PKG_SKIP|pendingPkg=${snapshot.pkg}|pkg=$pkg")
                    } else {
                        // 过期：这次长按的机会已结束，清掉脏 pending，防止残留到下次捕获造成 off-by-one
                        clearPending("expired")
                        appendDiag("WINDOW_ARRIVE|PENDING_EXPIRED|age=${sinceLongClick}ms|pendingCleared")
                    }
                }
            }
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        clearPending("event_read_failed")
        recordCaptureReject("event_read_failed")
        L.e("capture rejected after event read failed (${e.javaClass.simpleName})")
      }
    }

    override fun onInterrupt() {
        clearPending("service_interrupted")
        L.w("CopyCaptureService interrupted")
    }

    /**
     * 二次拒绝——即使用户把某个 App 加进 allowlist，
     * 系统级窗口（通知栏/锁屏/系统选择器）仍然不采。
     *
     * 只看窗口类型与包名，不读正文。
     */
    private fun isSystemLevelWindow(event: AccessibilityEvent): Boolean {
        val pkg = event.packageName?.toString().orEmpty()
        return pkg == "com.android.systemui" || pkg == "android"
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearPending("service_unbind")
        // 解绑也必须退订：只清 instance 不退订，SharedPreferences 仍持有服务实例并继续回调（泄漏）
        unsubscribeScope()
        isRunning = false
        instance = null
        // 取消诊断 IO scope
        stopDiagnostics()
        L.w("CopyCaptureService unbound")
        return super.onUnbind(intent)
    }
}
