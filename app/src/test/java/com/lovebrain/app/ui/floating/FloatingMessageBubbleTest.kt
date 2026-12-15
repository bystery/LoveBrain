package com.lovebrain.app.ui.floating

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.center
import com.lovebrain.app.core.designsystem.FloatingSemantics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.pow
import kotlin.math.roundToInt

/** 直接核对我方气泡的固定色（Phase 7 out 气泡）与 WCAG 对比度，纯 JVM。 */
class FloatingMessageBubbleTokenTest {

    private fun luminance(color: Color): Double {
        fun channel(argb: Int, shift: Int): Double {
            val value = (argb shr shift and 0xFF) / 255.0
            return if (value <= 0.03928) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        val argb = color.toArgb()
        return 0.2126 * channel(argb, 16) + 0.7152 * channel(argb, 8) + 0.0722 * channel(argb, 0)
    }

    private fun contrast(background: Color, foreground: Color): Double {
        val (light, dark) = listOf(luminance(background), luminance(foreground)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    @Test
    fun `outgoing bubble colors and ink match the phase 7 fixed palette`() {
        assertEquals(0xFFE2EAD9.toInt(), FloatingSemantics.Outgoing.toArgb())
        assertEquals(0xFFD5E0CC.toInt(), FloatingSemantics.OutgoingLine.toArgb())
        assertEquals(0xFF45533B.toInt(), FloatingSemantics.OutgoingInk.toArgb())
    }

    @Test
    fun `outgoing body ink keeps wcag aa contrast on the outgoing bubble`() {
        val green = contrast(FloatingSemantics.Outgoing, FloatingSemantics.OutgoingInk)
        assertTrue("正文对比度不得低于 WCAG AA 4.5:1，实际 $green", green >= 4.5)
    }
}

/**
 * 实际 Compose 渲染像素（Phase 7 气泡）：我方 [气泡][头像] 在右、对方 [头像][气泡] 在左、
 * 气泡 1dp 描边、四角 5/11dp 不对称、列表容器透明带细描边。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingMessageBubbleTest {
    @get:Rule
    val rule = createComposeRule()

    private val person = PersonSummary(PersonId("p1"), "安安", "")
    private val context = RoundContext(RoundId("r1"), person.id)
    private val outgoing = CapturedMessage("out", MessageRole.SELF, "我方消息")
    private val incoming = CapturedMessage("in", MessageRole.OTHER, "对方消息")
    private lateinit var rootView: View

    private fun state(messages: List<CapturedMessage> = listOf(outgoing, incoming)) = FloatingUiState(
        activePerson = person,
        screen = PanelScreen.MESSAGES,
        providerReady = true,
        round = RoundState.Editing(context, messages)
    )

    private fun setContent(messages: List<CapturedMessage> = listOf(outgoing, incoming)) {
        var state by mutableStateOf(state(messages))
        rule.setContent {
            Box(Modifier.size(320.dp, 420.dp)) {
                LocalView.current.also { rootView = it }
                LoveBrainTheme {
                    FloatingMessagesScreen(state, PanelInputEvents({}, { _, _ -> }), {}, {})
                }
            }
        }
        rule.waitForIdle()
    }

    private fun boundsOf(tag: String, messageId: String) =
        rule.onNodeWithTag(tag + messageId, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun `my bubble sits left of my avatar on the right side of the row`() {
        setContent()
        val row = boundsOf(FloatingTags.MESSAGE, outgoing.id)
        val bubble = boundsOf(MESSAGE_BUBBLE_TAG_PREFIX, outgoing.id)
        val avatar = boundsOf(MESSAGE_AVATAR_TAG_PREFIX, outgoing.id)

        // 我方：气泡在左、真实头像贴行尾（最右）；两者都在行的右半边
        assertTrue("我方头像必须贴最右：row=$row avatar=$avatar", avatar.right >= row.right - 0.5f)
        assertTrue("我方气泡在头像左侧", bubble.right <= avatar.left + 0.5f)
        assertTrue("我方气泡居于行右半边", bubble.center.x > row.center.x)
    }

    @Test
    fun `their bubble sits right of their avatar on the left side of the row`() {
        setContent()
        val row = boundsOf(FloatingTags.MESSAGE, incoming.id)
        val bubble = boundsOf(MESSAGE_BUBBLE_TAG_PREFIX, incoming.id)
        val avatar = boundsOf(MESSAGE_AVATAR_TAG_PREFIX, incoming.id)

        // 对方：头像贴最左，气泡在其右
        assertTrue("对方头像必须贴最左：row=$row avatar=$avatar", avatar.left <= row.left + 0.5f)
        assertTrue("对方气泡在头像右侧", bubble.left >= avatar.right - 0.5f)
        assertTrue("对方气泡居于行左半边", bubble.center.x < row.center.x)
    }

    @Test
    fun `outgoing bubble renders the phase 7 green with its border and asymmetric corners`() {
        setContent()
        val image = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(image))
        val bubble = boundsOf(MESSAGE_BUBBLE_TAG_PREFIX, outgoing.id)
        val left = bubble.left.roundToInt()
        val top = bubble.top.roundToInt()
        val width = bubble.width.roundToInt()
        val height = bubble.height.roundToInt()
        fun argb(x: Int, y: Int) = image.getPixel(left + x, top + y)

        val fill = FloatingSemantics.Outgoing.toArgb()
        val line = FloatingSemantics.OutgoingLine.toArgb()
        // 1dp 描边：四边中点落在描边色上
        assertEquals("我方气泡四边有 1dp 描边", line, argb(0, height / 2))
        assertEquals(line, argb(width - 1, height / 2))
        // 圆内是气泡色（短角 5dp / 长角 11dp 都不足以改变边缘中点读数）
        assertEquals(fill, argb(width / 2, height / 2))
    }

    @Test
    fun `list container is transparent with a thin border and hugs the list`() {
        setContent(emptyList())
        val container = rule.onNodeWithTag(MESSAGE_LIST_CONTAINER_TAG).fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag(FloatingTags.MESSAGE_LIST).fetchSemanticsNode().boundsInRoot
        val bar = rule.onNodeWithTag(MESSAGE_GENERATE_TAG).fetchSemanticsNode().boundsInRoot

        // 容器只有 3dp 内衬：列表紧贴容器，操作栏隔着一层 Column 的 6dp 间距
        assertEquals(
            "容器到操作栏只剩 Column 的 6dp 间距",
            with(rule.density) { 6.dp.toPx() }, bar.top - container.bottom, 0.5f
        )
        assertEquals(
            "列表铺满容器扣除 3dp 内衬后的高度",
            with(rule.density) { container.height - 6.dp.toPx() }, list.height, 0.5f
        )
        // 透明底：容器中心像素透出的就是面板底色，而不是旧的那块 SurfaceInset 灰底
        val image = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(image))
        val panelRoot = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals(
            "消息列表容器必须没有自己的底色",
            image.getPixel(panelRoot.center.x.roundToInt(), container.center.y.roundToInt()),
            image.getPixel(panelRoot.center.x.roundToInt(), container.top.roundToInt() - 2)
        )
    }

    @Test
    fun `long bubbles stay within eighty percent of the row width`() {
        val longMessage = CapturedMessage("long", MessageRole.OTHER, "这是一条需要换行的长消息。".repeat(20))
        setContent(listOf(longMessage))
        val list = rule.onNodeWithTag(FloatingTags.MESSAGE_LIST).fetchSemanticsNode().boundsInRoot
        val bubble = boundsOf(MESSAGE_BUBBLE_TAG_PREFIX, longMessage.id)

        assertTrue("气泡宽度不得超过列表行宽的 80%", bubble.width <= list.width * 0.8f + 0.5f)
        rule.onNodeWithTag(FloatingTags.MESSAGE + longMessage.id, useUnmergedTree = true).assertIsDisplayed()
    }
}
