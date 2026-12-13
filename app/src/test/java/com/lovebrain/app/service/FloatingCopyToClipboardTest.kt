package com.lovebrain.app.service

import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.testing.UiProbeApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * 悬浮窗里点「复制」：剪贴板必须真的写进去、标成敏感，并且**不再弹系统 Toast**——
 * 悬浮窗内的复制按钮会就地变成对勾，Toast 出现在屏幕底部、离视线焦点很远，两者叠加是重复反馈。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35])
class FloatingCopyToClipboardTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `copying a reply writes the clipboard and marks it sensitive`() {
        copyReplyToClipboard(context, "周末吃寿喜烧？")

        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        assertEquals(1, clip?.itemCount)
        assertEquals("周末吃寿喜烧？", clip?.getItemAt(0)?.text.toString())
        assertEquals(true, clip?.description?.extras?.getBoolean("android.content.extra.IS_SENSITIVE"))
    }

    @Test
    fun `copying a reply shows no toast because the panel gives in-place feedback`() {
        copyReplyToClipboard(context, "周末吃寿喜烧？")
        assertNull("复制反馈由面板内的对勾承担，不再叠一条系统 Toast", ShadowToast.getTextOfLatestToast())
    }
}
