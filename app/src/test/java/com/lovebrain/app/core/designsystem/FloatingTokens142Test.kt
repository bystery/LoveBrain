package com.lovebrain.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.pow

/**
 * v1.4.2 悬浮窗令牌逐位核对：期望值取自 142 源码（`git show v1.4.2:<path>`），
 * 颜色按 `Color.hsl` 的 ARGB 结果写成字面量，防手抄漂移。纯 JVM，不需要 Robolectric。
 */
class FloatingTokens142Test {

    private fun assertColor(name: String, expected: Long, actual: Color) {
        assertEquals("$name 的 ARGB 必须与 v1.4.2 逐位一致", expected.toInt(), actual.toArgb())
    }

    private fun assertStyle(name: String, style: TextStyle, sizeSp: Float, lineSp: Float, weight: FontWeight) {
        assertEquals("$name 字号", sizeSp, style.fontSize.value, 0f)
        assertEquals("$name 行高", lineSp, style.lineHeight.value, 0f)
        assertEquals("$name 字重", weight, style.fontWeight)
    }

    /** WCAG 相对亮度，按 sRGB 8 位通道计算。 */
    private fun luminance(color: Color): Double {
        fun channel(bits: Int): Double {
            val c = bits / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        val argb = color.toArgb()
        return 0.2126 * channel(argb shr 16 and 0xFF) +
            0.7152 * channel(argb shr 8 and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (light, dark) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    @Test
    fun `brand and surface colors match v142 bit for bit`() {
        val t = FloatingTokens142
        assertColor("Primary", 0xFF5068E2, t.Primary)
        assertColor("PrimaryDark", 0xFF2842C3, t.PrimaryDark)
        assertColor("PrimaryLight", 0xFFDEE3FC, t.PrimaryLight)
        assertColor("PrimarySubtle", 0xFFB6BFED, t.PrimarySubtle)
        assertColor("SurfaceBase", 0xFFF4F4F6, t.SurfaceBase)
        assertColor("SurfaceCard", 0xFFFCFCFD, t.SurfaceCard)
        assertColor("SurfaceInset", 0xFFEAE9EC, t.SurfaceInset)
    }

    @Test
    fun `text and border colors match v142 bit for bit`() {
        val t = FloatingTokens142
        assertColor("TextPrimary", 0xFF1D1C22, t.TextPrimary)
        assertColor("TextSecondary", 0xFF4D4B58, t.TextSecondary)
        assertColor("TextHint", 0xFF676572, t.TextHint)
        assertColor("Border", 0xFFCFCED4, t.Border)
        assertColor("BorderLight", 0xFFDFDFE2, t.BorderLight)
        assertColor("Neutral300", 0xFF807D8C, t.Neutral300)
        assertColor("White", 0xFFFFFFFF, t.White)
        assertColor("Transparent", 0x00000000, t.Transparent)
    }

    @Test
    fun `status and bubble colors match v142 bit for bit`() {
        val t = FloatingTokens142
        assertColor("Success", 0xFF22774F, t.Success)
        assertColor("SuccessBg", 0xFFDEEDE6, t.SuccessBg)
        assertColor("Warning", 0xFF8A5D0F, t.Warning)
        assertColor("WarningBg", 0xFFF2E9D9, t.WarningBg)
        assertColor("Error", 0xFFD02525, t.Error)
        assertColor("ErrorBg", 0xFFF1E4E4, t.ErrorBg)
        assertColor("ChatOutgoingBg", 0xFF95EC69, t.ChatOutgoingBg)
    }

    @Test
    fun `vector colors match v142 bit for bit`() {
        val t = FloatingTokens142
        assertColor("VectorIntimacy", 0xFF2241A0, t.VectorIntimacy)
        assertColor("VectorTrust", 0xFF267359, t.VectorTrust)
        assertColor("VectorCommitment", 0xFF4B3479, t.VectorCommitment)
        assertColor("VectorPassion", 0xFF9C6016, t.VectorPassion)
        assertColor("VectorSecurity", 0xFF9C1C20, t.VectorSecurity)
    }

    @Test
    fun `green and white bubbles keep the 142 contrast against body ink`() {
        assertEquals(11.66, contrast(FloatingTokens142.ChatOutgoingBg, FloatingTokens142.TextPrimary), 0.01)
        assertEquals(16.50, contrast(FloatingTokens142.SurfaceCard, FloatingTokens142.TextPrimary), 0.01)
    }

    @Test
    fun `corner radii match the 142 shape scale`() {
        val t = FloatingTokens142
        assertEquals(24f, t.RadiusXl.value, 0f)
        assertEquals(16f, t.RadiusLg.value, 0f)
        assertEquals(10f, t.RadiusMd.value, 0f)
        assertEquals(6f, t.RadiusSm.value, 0f)
        assertEquals(999f, t.RadiusFull.value, 0f)
    }

    @Test
    fun `text styles match the 142 type scale`() {
        val t = FloatingTokens142
        assertStyle("LabelSmall", t.LabelSmall, 10f, 14f, FontWeight.Medium)
        assertStyle("LabelMedium", t.LabelMedium, 11f, 16f, FontWeight.Medium)
        assertStyle("LabelLarge", t.LabelLarge, 12f, 16f, FontWeight.Medium)
        assertStyle("BodyMedium", t.BodyMedium, 13f, 20f, FontWeight.Normal)
        assertStyle("TitleMedium", t.TitleMedium, 15f, 22f, FontWeight.Medium)
    }

    @Test
    fun `panel dimensions match the 142 header and card constants`() {
        val t = FloatingTokens142
        assertEquals(30f, t.HeaderRow.value, 0f)
        assertEquals(20f, t.HeaderControl.value, 0f)
        assertEquals(24f, t.HeaderHotzone.value, 0f)
        assertEquals(16f, t.GearGlyph.value, 0f)
        assertEquals(28f, t.CardActionBox.value, 0f)
        assertEquals(13f, t.CardActionGlyph.value, 0f)
    }
}
