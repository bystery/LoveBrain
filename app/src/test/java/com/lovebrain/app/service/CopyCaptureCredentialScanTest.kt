package com.lovebrain.app.service

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.lovebrain.app.domain.CapturePolicy
import com.lovebrain.app.domain.CapturePolicy.Decision
import com.lovebrain.app.domain.CapturePolicy.Observation
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 凭据节点有界 BFS 扫描的 fail-closed 守卫：
 * - 访问节点数触顶（队列仍有未访问节点）时必须返回 `scanIncomplete = true`，由 [CapturePolicy.decide] 拒绝；
 * - 队列清空（整棵子树完整走完）时必须返回可信阴性，恰好触顶但已走完不得误拒；
 * - 未触顶时密码节点 / 验证码 hint 的既有识别行为保持不变。
 */
class CopyCaptureCredentialScanTest {

    @Before
    fun stubAndroidLog() {
        mockkStatic(Log::class)
    }

    @After
    fun unstubAndroidLog() {
        unmockkStatic(Log::class)
    }

    /** 普通容器节点：无密码标志、无验证码 hint、不读正文 */
    private fun plainNode(): AccessibilityNodeInfo = mockk<AccessibilityNodeInfo>(relaxed = true).apply {
        every { childCount } returns 0
        every { inputType } returns 0
        every { className } returns "android.widget.LinearLayout"
        every { isPassword } returns false
        every { hintText } returns null
        every { contentDescription } returns null
    }

    /**
     * 构造一棵共 [totalNodes] 个节点的二叉树（BFS 顺序即创建顺序），
     * 使「第 N 个被访问的节点」可预测，便于把凭据节点精确摆在触顶边界之后。
     */
    private fun buildTree(totalNodes: Int): Pair<AccessibilityNodeInfo, List<AccessibilityNodeInfo>> {
        val nodes = (0 until totalNodes).map { plainNode() }
        for (i in nodes.indices) {
            val left = 2 * i + 1
            val right = 2 * i + 2
            every { nodes[i].childCount } returns listOfNotNull(
                left.takeIf { it < totalNodes },
                right.takeIf { it < totalNodes }
            ).size
            if (left < totalNodes) every { nodes[i].getChild(0) } returns nodes[left]
            if (right < totalNodes) every { nodes[i].getChild(1) } returns nodes[right]
        }
        return nodes.first() to nodes
    }

    @Test
    fun `scan hitting node cap returns scanIncomplete instead of a trusted negative`() {
        // 601 个节点：BFS 访问到第 600 个时队列仍剩 1 个未访问节点 → 必须标记 scanIncomplete，不得返回可信阴性
        val (root, _) = buildTree(totalNodes = 601)
        val flags = CopyCaptureService.credentialNodeFlagsIn(root)
        assertFalse("触顶时不得伪造「已找到密码节点」", flags.hasPassword)
        assertFalse("触顶时不得伪造「已找到验证码节点」", flags.hasVerificationCode)
        assertTrue("触顶未走完必须标记 scanIncomplete", flags.scanIncomplete)
    }

    @Test
    fun `scan completing exactly at node cap is a trusted negative and must not be rejected`() {
        // 恰好 600 个节点：第 600 个访问完队列已清空 → 扫描完整走完，必须返回可信阴性而非误拒
        val (root, _) = buildTree(totalNodes = 600)
        val flags = CopyCaptureService.credentialNodeFlagsIn(root)
        assertEquals(
            CopyCaptureService.Companion.CredentialNodeFlags(hasPassword = false, hasVerificationCode = false),
            flags
        )
        assertFalse(flags.scanIncomplete)
    }

    @Test
    fun `scan well below node cap returns trusted negative`() {
        val (root, _) = buildTree(totalNodes = 40)
        assertEquals(
            CopyCaptureService.Companion.CredentialNodeFlags(hasPassword = false, hasVerificationCode = false),
            CopyCaptureService.credentialNodeFlagsIn(root)
        )
    }

    @Test
    fun `null root returns trusted negative without scanning`() {
        assertEquals(
            CopyCaptureService.Companion.CredentialNodeFlags(hasPassword = false, hasVerificationCode = false),
            CopyCaptureService.credentialNodeFlagsIn(null)
        )
    }

    @Test
    fun `password node placed beyond the node cap is denied via scanIncomplete instead of allowed`() {
        // 密码节点是 BFS 第 601 个被访问的节点（排在触顶边界之后）：旧实现触顶放行，新实现必须 fail-closed
        val (root, nodes) = buildTree(totalNodes = 601)
        every { nodes[600].className } returns "android.widget.EditText"
        every { nodes[600].isPassword } returns true

        val flags = CopyCaptureService.credentialNodeFlagsIn(root)
        assertTrue(flags.scanIncomplete)
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_CREDENTIAL_SCAN_INCOMPLETE),
            CapturePolicy.decide(
                Observation(
                    sourcePackage = "com.tencent.mm",
                    ownPackage = "com.lovebrain.app",
                    hasPasswordNode = flags.hasPassword,
                    hasVerificationCodeNode = flags.hasVerificationCode,
                    credentialScanIncomplete = flags.scanIncomplete
                )
            )
        )
    }

    @Test
    fun `password node placed within the node cap is still detected and scan is not marked incomplete`() {
        // 同一颗密码节点若排在 BFS 第 600 个（边界内），必须照常命中并提前返回 hasPassword = true
        val (root, nodes) = buildTree(totalNodes = 601)
        every { nodes[599].className } returns "android.widget.EditText"
        every { nodes[599].isPassword } returns true

        val flags = CopyCaptureService.credentialNodeFlagsIn(root)
        assertTrue(flags.hasPassword)
        assertFalse(flags.hasVerificationCode)
        assertFalse(flags.scanIncomplete)
        assertEquals(
            Decision.Deny(CapturePolicy.REASON_PASSWORD_FIELD),
            CapturePolicy.decide(
                Observation(
                    sourcePackage = "com.tencent.mm",
                    ownPackage = "com.lovebrain.app",
                    hasPasswordNode = flags.hasPassword,
                    hasVerificationCodeNode = flags.hasVerificationCode,
                    credentialScanIncomplete = flags.scanIncomplete
                )
            )
        )
    }

    @Test
    fun `verification code hint within the node cap is still detected and scan is not marked incomplete`() {
        val (root, nodes) = buildTree(totalNodes = 20)
        every { nodes[7].className } returns "android.widget.EditText"
        every { nodes[7].hintText } returns "请输入短信验证码"

        val flags = CopyCaptureService.credentialNodeFlagsIn(root)
        assertFalse(flags.hasPassword)
        assertTrue(flags.hasVerificationCode)
        assertFalse(flags.scanIncomplete)
    }
}
