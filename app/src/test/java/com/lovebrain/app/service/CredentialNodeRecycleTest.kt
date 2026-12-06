package com.lovebrain.app.service

import android.view.accessibility.AccessibilityNodeInfo
import com.lovebrain.app.core.testing.UiProbeApplication
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAccessibilityNodeInfo

/**
 * 凭据探测的节点回收账。
 *
 * 无障碍事件是高频回调：遍历里自己 `getChild(i)` 取出的每个子节点都必须 `recycle()` 还回系统对象池。
 * 入参 root 归系统管，这里回收它反而是越权。
 *
 * 判法与真机同一语义：Robolectric 的 `getChild(i)` 和真机一样返回 `obtain` 出来的新副本并登记在册，
 * `recycle()` 时销账。所以测试先把自造的原件（root 与挂在树上的节点）全部还掉，之后
 * `areThereUnrecycledNodes` 若还报有残留，只可能是遍历取出却没还的副本。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class CredentialNodeRecycleTest {

    /** 测试自己造的节点：归测试所有，断言前统一还回去 */
    private val owned = ArrayList<AccessibilityNodeInfo>()

    @Before
    fun reset() {
        ShadowAccessibilityNodeInfo.resetObtainedInstances()
    }

    @After
    fun tearDown() {
        ShadowAccessibilityNodeInfo.resetObtainedInstances()
    }

    private fun node(isPassword: Boolean = false): AccessibilityNodeInfo =
        AccessibilityNodeInfo.obtain().apply {
            this.isPassword = isPassword
            owned.add(this)
        }

    // The real framework class only exposes addChild(View); the node overload lives on the shadow.
    private fun link(parent: AccessibilityNodeInfo, child: AccessibilityNodeInfo) {
        Shadows.shadowOf(parent).addChild(child)
    }

    // 先还掉测试自造的原件（含归系统管的 root），剩下的未回收项只可能来自被测遍历
    private fun assertAllRecycled() {
        owned.forEach { it.recycle() }
        assertFalse(
            "遍历取出的子节点没有全部还回对象池",
            ShadowAccessibilityNodeInfo.areThereUnrecycledNodes(false)
        )
    }

    @Test
    fun `a password node deep in the tree is found and every child is recycled`() {
        val root = node()
        val mid = node()
        val leaf = node(isPassword = true)
        link(root, mid)
        link(mid, leaf)

        assertTrue(CopyCaptureService.hasCredentialNodeIn(root))

        assertAllRecycled()
    }

    @Test
    fun `an early hit leaves no queued sibling unrecycled`() {
        // The matching branch hides the password two levels down; the other branch
        // is still sitting in the queue when the scan stops, so it must be recycled too.
        val root = node()
        val hitBranch = node()
        link(hitBranch, node())
        link(hitBranch, node(isPassword = true))
        link(root, hitBranch)
        val idleBranch = node()
        link(idleBranch, node())
        link(idleBranch, node())
        link(root, idleBranch)

        assertTrue(CopyCaptureService.hasCredentialNodeIn(root))

        assertAllRecycled()
    }

    @Test
    fun `no credential in the tree returns false and still recycles every child`() {
        val root = node()
        val mid = node()
        link(mid, node())
        link(mid, node())
        link(root, mid)
        link(root, node())

        assertFalse(CopyCaptureService.hasCredentialNodeIn(root))

        assertAllRecycled()
    }

    @Test
    fun `running out of the node budget recycles what is still queued`() {
        // Wider than the scan budget: the walk stops with most of the level still queued,
        // and those obtained copies must go back to the pool as well.
        val root = node()
        repeat(200) { link(root, node()) }

        assertFalse(CopyCaptureService.hasCredentialNodeIn(root))

        assertAllRecycled()
    }

    @Test
    fun `a null root is a clean false`() {
        assertFalse(CopyCaptureService.hasCredentialNodeIn(null))
        assertFalse(ShadowAccessibilityNodeInfo.areThereUnrecycledNodes(false))
    }
}
