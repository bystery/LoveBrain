package com.lovebrain.app.service

import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.core.testing.UiProbeApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * N19：复制菜单识别（简体/繁体/英文）、开关与披露的早退顺序、onUnbind 退订与 pending 线程安全。
 *
 * 钉四件事：
 * 1. 菜单确认词不只认简体「复制」——繁体「複製」与英文「Copy」（大小写不敏感、按单词边界）
 *    也要命中；正文里的 "copyright" 不算复制菜单。
 * 2. 开关关闭 / 披露未同意时**立即早退**：这两条闸必须排在任何 event.text / event.source
 *    读取（含凭据节点扫描与子树遍历）之前，"关了还扫节点"在这里红。
 * 3. onUnbind 也退订偏好监听——只清 instance 不退订，SharedPreferences 会继续持有服务实例
 *    并在服务死后回调（泄漏 + 幽灵 packageNames 声明）；onDestroy 走同一条 `unsubscribeScope()`。
 * 4. pending 三字段与诊断 worker 启动判定都在锁内；diag 只许写长度，不许落正文。
 */
@RunWith(RobolectricTestRunner::class)
// 本族只拨纯函数 + 读源码文件，不依赖 Koin 容器；走不 startKoin 的空壳 App。
@Config(application = UiProbeApplication::class)
class CopyCaptureServiceCopyMenuTest {

    // ═══════════ 1. 菜单确认词：简体 / 繁体 / 英文 ═══════════

    @Test
    fun `simplified chinese copy is a menu match`() {
        assertTrue(CopyCaptureService.isCopyMenuKeyword("转发|复制|删除"))
        assertTrue(CopyCaptureService.isCopyMenuKeyword("复制"))
    }

    @Test
    fun `traditional chinese copy is a menu match`() {
        assertTrue("繁体「複製」必须与简体一样能确认菜单", CopyCaptureService.isCopyMenuKeyword("轉發|複製|刪除"))
        assertTrue(CopyCaptureService.isCopyMenuKeyword("複製"))
    }

    @Test
    fun `english copy matches case insensitively`() {
        assertTrue(CopyCaptureService.isCopyMenuKeyword("Copy"))
        assertTrue(CopyCaptureService.isCopyMenuKeyword("copy"))
        assertTrue(CopyCaptureService.isCopyMenuKeyword("COPY"))
        assertTrue(CopyCaptureService.isCopyMenuKeyword("Copy text"))
    }

    @Test
    fun `non-copy menu text does not match`() {
        assertFalse(CopyCaptureService.isCopyMenuKeyword("转发|删除|多选"))
        assertFalse(CopyCaptureService.isCopyMenuKeyword("轉發|刪除"))
        assertFalse(CopyCaptureService.isCopyMenuKeyword(null))
        assertFalse(CopyCaptureService.isCopyMenuKeyword(""))
    }

    @Test
    fun `the english keyword respects word boundaries`() {
        // 正文里只是出现 copy 前缀的普通单词，不构成"复制菜单"
        assertFalse(CopyCaptureService.isCopyMenuKeyword("copyright notice"))
        assertFalse(CopyCaptureService.isCopyMenuKeyword("copywriting tips"))
    }

    // ═══════════ 2. 源码形状 ═══════════

    private fun serviceSourceMasked(): String {
        val f = File("src/main/java/com/lovebrain/app/service/CopyCaptureService.kt")
        assertTrue("尺接错了文件，找不到 $f —— 宁可红也不许空转", f.isFile)
        return SourceScan.maskComments(f.readText(Charsets.UTF_8))
    }

    /** 取一个函数头 `{` 之后、配对 `}` 之前的函数体（maskComments 后注释已是空格，不影响配对）。 */
    private fun functionBody(masked: String, header: String): String {
        val at = masked.indexOf(header)
        assertTrue("尺读不到函数头「$header」", at >= 0)
        var i = at + header.length
        val start = i
        var depth = 1
        while (i < masked.length && depth > 0) {
            when (masked[i]) {
                '{' -> depth++
                '}' -> depth--
            }
            i++
        }
        assertTrue("函数「$header」括号没闭合，尺读歪了", depth == 0)
        return masked.substring(start, i - 1)
    }

    @Test
    fun `the source keeps the traditional chinese keyword`() {
        // 验收红线：繁体「複製」必须在源码里真实存在（而不仅是测试夹具）
        assertTrue("CopyCaptureService.kt 缺少繁体「複製」", serviceSourceMasked().contains("複製"))
    }

    @Test
    fun `both menu match sites go through the shared keyword helper`() {
        val src = serviceSourceMasked()
        // 直取事件文本与补查子树两处都必须用同一把尺
        assertTrue("窗口事件没有用 isCopyMenuKeyword(joined)", src.contains("isCopyMenuKeyword(joined)"))
        assertTrue("子树补查没有用 isCopyMenuKeyword(childTexts)", src.contains("isCopyMenuKeyword(childTexts)"))
        // 简体关键词只许出现在 helper 内部一处；别处再写 contains("复制") 就是把繁体/英文漏在门外
        assertEquals("简体关键词只许在 helper 内出现一次",
            1, Regex(Regex.escape("contains(\"复制\")")).findAll(src).count())
        assertEquals("繁体关键词只许在 helper 内出现一次",
            1, Regex(Regex.escape("contains(\"複製\")")).findAll(src).count())
    }

    @Test
    fun `switch and consent gates run before any node read`() {
        val body = functionBody(serviceSourceMasked(),
            "override fun onAccessibilityEvent(event: AccessibilityEvent) {")
        val switchAt = body.indexOf("if (!capEnabled) {")
        val consentAt = body.indexOf("if (consentVersion < CURRENT_DISCLOSURE_VERSION) {")
        val scanAt = body.indexOf("event.readSource { credentialNodeFlagsIn(it) }")
        val eventTextAt = body.indexOf("event.text.")
        val treeAt = body.indexOf("collectAllTextFromTree(node)")
        val decideAt = body.indexOf("CapturePolicy.decide(")

        assertTrue("读不到开关闸", switchAt >= 0)
        assertTrue("开关闸必须在披露闸之前", consentAt > switchAt)
        assertTrue("读不到披露闸", consentAt >= 0)
        assertTrue("凭据节点扫描早于披露闸 = 关了开关还在扫节点", scanAt > consentAt)
        assertTrue("事件文本读取早于披露闸 = 未同意还在读正文", eventTextAt > consentAt)
        assertTrue("子树遍历早于披露闸 = 未同意还在扫节点", treeAt > consentAt)
        assertTrue("裁决（含凭据扫描）必须排在两道闸之后", decideAt > consentAt)

        // 反向：两道闸之间（开关 → 披露 → 裁决前）不许出现任何节点/正文读取
        val gateSpan = body.substring(switchAt, decideAt)
        assertFalse("闸口区出现 event.source: ${gateSpan.take(200)}", gateSpan.contains("event.source"))
        assertFalse("闸口区出现 event.text: ${gateSpan.take(200)}", gateSpan.contains("event.text"))
        assertFalse("闸口区出现子树遍历: ${gateSpan.take(200)}", gateSpan.contains("collectAllTextFromTree("))
    }

    @Test
    fun `credential scan feeds both sensitive input flags into policy`() {
        val body = functionBody(serviceSourceMasked(),
            "override fun onAccessibilityEvent(event: AccessibilityEvent) {")
        assertTrue("密码节点标记没有进入裁决", body.contains("hasPasswordNode = credential.hasPassword"))
        assertTrue("验证码节点标记没有进入裁决", body.contains("hasVerificationCodeNode = credential.hasVerificationCode"))
    }

    @Test
    fun `unbind and destroy both unsubscribe the preference listener`() {
        val src = serviceSourceMasked()
        val unbind = functionBody(src, "override fun onUnbind(intent: Intent?): Boolean {")
        assertTrue("onUnbind 没有退订偏好监听（服务实例泄漏）", unbind.contains("unsubscribeScope()"))

        val destroy = functionBody(src, "override fun onDestroy() {")
        assertTrue("onDestroy 没有退订偏好监听", destroy.contains("unsubscribeScope()"))

        val helper = functionBody(src, "private fun unsubscribeScope() {")
        assertTrue("退订没有把句柄置空（可能重复退订）", helper.contains("scopeSubscription = null"))
        assertTrue("退订没有真正调用取消句柄", helper.contains("cancel?.invoke()"))
    }

    @Test
    fun `pending state and diag worker start are guarded by locks`() {
        val src = serviceSourceMasked()

        val clear = functionBody(src, "internal fun clearPending(reason: String) {")
        assertTrue("clearPending 未加锁", clear.contains("synchronized(pendingLock)"))
        val store = functionBody(src, "private fun storePending(content: String, pkg: String, nowMs: Long) {")
        assertTrue("storePending 未加锁", store.contains("synchronized(pendingLock)"))
        val snapshot = functionBody(src,
            "private fun snapshotPending(): PendingCapture? = synchronized(pendingLock) {")
        assertTrue("snapshotPending 未加锁", snapshot.contains("PendingCapture("))
        val take = functionBody(src,
            "private fun takePending(snapshot: PendingCapture): PendingCapture? = synchronized(pendingLock) {")
        assertTrue("takePending 未校验代数", take.contains("pendingGeneration != snapshot.generation"))

        // 反向：pendingContent 的裸写只许出现在这三个加锁函数里（clear/store/take），别处直写就是竞态
        assertEquals("pendingContent 裸写点数量不对（可能又在锁外直接赋值）",
            3, Regex("pendingContent =").findAll(src).count())

        val diag = functionBody(src, "private fun appendDiag(line: String) {")
        assertTrue("诊断 worker 启动判定未加锁", diag.contains("synchronized(diagLock)"))

        val scope = functionBody(src,
            "private fun syncDeclaredPackageScope(allowed: Set<String>) {")
        assertTrue("送达面声明未加锁", scope.contains("synchronized(scopeLock)"))

        val connected = functionBody(src, "override fun onServiceConnected() {")
        assertTrue("订阅句柄写入未加锁", connected.contains("synchronized(scopeLock)"))
    }

    @Test
    fun `diagnostics never write message bodies to disk`() {
        val src = serviceSourceMasked()
        // diag 行只许出现长度/布尔/标签；把 content / pending.content 原样塞进 appendDiag 就红
        assertFalse("appendDiag 不允许落正文（\${content}）",
            Regex("""appendDiag\([^\n]*\$\{(?:pending\.)?content\}""").containsMatchIn(src))
        assertFalse("appendDiag 不允许落正文（\$content 裸插值）",
            Regex("""appendDiag\([^\n]*\${'$'}content(?![.\w])""").containsMatchIn(src))
        assertFalse("appendDiag 不允许落正文（\${pending.content}）",
            Regex("""appendDiag\([^\n]*\$\{pending\.content\}""").containsMatchIn(src))
    }
}
