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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.FloatingTokens142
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

/** 直接核对 142 气泡的固定色与 WCAG 对比度，纯 JVM。 */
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
    fun `bubble colors and body ink match the 142 fixed palette`() {
        assertEquals(0xFF95EC69.toInt(), FloatingTokens142.ChatOutgoingBg.toArgb())
        assertEquals(0xFFFCFCFD.toInt(), FloatingTokens142.SurfaceCard.toArgb())
        assertEquals(0xFFEAE9EC.toInt(), FloatingTokens142.SurfaceInset.toArgb())
        assertEquals(0xFF1D1C22.toInt(), FloatingTokens142.TextPrimary.toArgb())
        assertEquals(10f, FloatingTokens142.RadiusMd.value, 0f)
        assertEquals(16f, FloatingTokens142.RadiusLg.value, 0f)
        assertEquals(13f, FloatingTokens142.BodyMedium.fontSize.value, 0f)
        assertEquals(20f, FloatingTokens142.BodyMedium.lineHeight.value, 0f)
    }

    @Test
    fun `body text keeps the 142 contrast on both bubble colors`() {
        val green = contrast(FloatingTokens142.ChatOutgoingBg, FloatingTokens142.TextPrimary)
        val white = contrast(FloatingTokens142.SurfaceCard, FloatingTokens142.TextPrimary)
        assertEquals(11.66, green, 0.01)
        assertEquals(16.50, white, 0.01)
        assertTrue("正文对比度不得低于 WCAG AA 4.5:1", green >= 4.5 && white >= 4.5)
    }
}

/**
 * 实际 Compose 渲染像素：颜色、四角 10dp、圆角外透明、四边无描边都由气泡节点作证。
 * 另外钉住 S7 的剩余高度铺满、C12 的 80% 最大宽与既有列表 tag。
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

    private fun assertBubblePixels(message: CapturedMessage, expected: Color) {
        val image = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(image))
        val bounds = rule.onNodeWithTag(MESSAGE_BUBBLE_TAG_PREFIX + message.id, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val left = bounds.left.roundToInt()
        val top = bounds.top.roundToInt()
        val width = bounds.width.roundToInt()
        val height = bounds.height.roundToInt()
        fun argb(x: Int, y: Int) = image.getPixel(left + x, top + y)
        val radius = with(rule.density) { FloatingTokens142.RadiusMd.roundToPx() }
        val expectedArgb = expected.toArgb()
        val outsideArgb = FloatingTokens142.SurfaceInset.toArgb()

        // 四边中点必须是纯气泡色：若还残留 1dp border，这里会读到边框色。
        for (edge in listOf(
            argb(0, height / 2), argb(width - 1, height / 2),
            argb(width / 2, 0), argb(width / 2, height - 1)
        )) {
            assertEquals("气泡四边无描边", expectedArgb, edge)
        }
        // 沿顶边从圆内跨到圆外，圆心的实际像素位置必须是 10dp，而不是 11/5dp 尾巴角。
        assertEquals("10dp 圆内", expectedArgb, argb(radius - 2, 1))
        assertEquals("10dp 圆外必须透出消息区底色", outsideArgb, argb(radius / 2, 1))
        // 四角外侧透出容器底、内侧落在圆内，四角同形。
        for ((sx, sy) in listOf(
            1 to 1, width - 2 to 1, 1 to height - 2, width - 2 to height - 2
        )) {
            assertEquals("圆角外必须透出消息区底色", outsideArgb, argb(sx, sy))
            assertEquals(
                "圆角内必须是气泡色", expectedArgb,
                argb(sx + if (sx == 1) radius / 2 else -radius / 2, sy + if (sy == 1) radius / 2 else -radius / 2)
            )
        }
    }

    @Test
    fun `outgoing bubble renders 142 green with uniform ten dp corners and no border`() {
        setContent()
        assertBubblePixels(outgoing, FloatingTokens142.ChatOutgoingBg)
    }

    @Test
    fun `incoming bubble renders 142 white with uniform ten dp corners and no border`() {
        setContent()
        assertBubblePixels(incoming, FloatingTokens142.SurfaceCard)
    }

    @Test
    fun `list fills the fixed height without a gap below its inset surface`() {
        setContent(emptyList())
        val container = rule.onNodeWithTag(MESSAGE_LIST_CONTAINER_TAG).fetchSemanticsNode().boundsInRoot
        val list = rule.onNodeWithTag(FloatingTags.MESSAGE_LIST).fetchSemanticsNode().boundsInRoot
        val nextAction = rule.onNodeWithText("给军师补充").fetchSemanticsNode().boundsInRoot

        assertEquals("容器到下一动作只剩 Column 的 6dp 间距", with(rule.density) { 6.dp.toPx() }, nextAction.top - container.bottom, 0.5f)
        assertEquals("列表铺满容器扣除 8dp 内衬后的高度", with(rule.density) { container.height - 16.dp.toPx() }, list.height, 0.5f)
    }

    @Test
    fun `long bubbles stay within eighty percent of the row width`() {
        val longMessage = CapturedMessage("long", MessageRole.OTHER, "这是一条需要换行的长消息。".repeat(20))
        setContent(listOf(longMessage))
        val list = rule.onNodeWithTag(FloatingTags.MESSAGE_LIST).fetchSemanticsNode().boundsInRoot
        val bubble = rule.onNodeWithTag(MESSAGE_BUBBLE_TAG_PREFIX + longMessage.id, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue("气泡宽度不得超过列表行宽的 80%", bubble.width <= list.width * 0.8f + 0.5f)
        rule.onNodeWithTag(FloatingTags.MESSAGE + longMessage.id, useUnmergedTree = true).assertIsDisplayed()
    }
}
