package com.lovebrain.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * 五套主题 + 六套人物配色的 WCAG 2.x 对比度守卫（纯 JVM，直接调用真实令牌与 Compose `lerp`）。
 *
 * 两档断言，避免「死板阈值假红」与「私自放水」两种失真：
 * - **A 档**：已达 WCAG AA（4.5:1）的正文 / 主按钮配对，锁定 `>= 4.5`，任何回归立即失败。
 * - **B 档**：实测低于 4.5:1 的已知欠账，只做**棘轮**守卫——下限钉在实测值，保证不继续恶化。
 *   下限一律由实测值**向下取整到 0.01** 得到（不是四舍五入），构造上不会高于真实值，不存在假红；
 *   精确数值与最小微调建议见 `summaries/t7_audit_detail.md`。
 *   欠账修好后应把对应行升到 A 档，而不是下调下限。
 *
 * 半透明前景按 WCAG 的 alpha compositing 落到不透明背景后再算。Compose `Color` 的通道与
 * alpha 均以 8bit 量化存储（如 `dark.copy(alpha = 0.72f)` 实为 184/255），所以这里一律用
 * 真实 `Color` 对象计算，而不是拿源码字面量复算。
 */
class ThemeContrastAndDesignAuditTest {

    companion object {
        /**
         * 棘轮容差。实测依据：跨 JVM 浮点抖动 < 0.001；单通道动 1 个色阶 ≈ 0.007–0.010（视觉不可感知，放过无妨）；
         * 任意参数级改动（alpha / lerp 混合比动 0.01）≈ 0.058–0.062，远大于本容差，必然被拦下。
         */
        private const val RATCHET_SLACK = 0.02
    }

    private fun linearChannel(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linearChannel(color.red) +
            0.7152 * linearChannel(color.green) +
            0.0722 * linearChannel(color.blue)

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    /** 半透明前景落到不透明背景上的真实呈现色（前景本身不透明时原样返回）。 */
    private fun on(foreground: Color, background: Color): Color = foreground.compositeOver(background)

    private fun assertAa(label: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(on(foreground, background), background)
        assertTrue("$label must satisfy WCAG AA >= 4.5, actual=$ratio", ratio >= 4.5)
    }

    private fun assertRatchet(label: String, foreground: Color, background: Color, measuredFloor: Double) {
        val ratio = contrastRatio(on(foreground, background), background)
        assertTrue(
            "$label regressed below its measured floor (floor=$measuredFloor, actual=$ratio). " +
                "Fix the debt and promote this row to the AA tier instead of lowering the floor.",
            ratio >= measuredFloor - RATCHET_SLACK
        )
    }

    /** 主按钮文字色：`HomeSpec.ON_ACTION`。 */
    private val onActionInk = Color(0xFFFFF9F2)

    // ═══════════════════════ A 档：已达 AA，锁定 >= 4.5 ═══════════════════════

    @Test
    fun `textPrimary meets AA on every themed surface`() {
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertAa("$theme textPrimary on paper", p.textPrimary, p.paper)
            assertAa("$theme textPrimary on card", p.textPrimary, p.card)
            assertAa("$theme textPrimary on soft", p.textPrimary, p.soft)
            assertAa("$theme textPrimary on bg", p.textPrimary, p.bg)
            assertAa("$theme textPrimary on wall", p.textPrimary, p.wall)
            assertAa("$theme textPrimary on navBarSurface", p.textPrimary, p.navBarSurface)
        }
    }

    @Test
    fun `primary button fills meet AA with their real label ink`() {
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            // HomeButtons.PrimaryButton：palette.action 实底 + ON_ACTION 文字（4.67–5.21）
            assertAa("$theme ON_ACTION on action", onActionInk, p.action)
            // FloatingComponents.PanelAction / PanelIconButton 选中态：White on action（4.88–5.45）
            assertAa("$theme White on action", Color.White, p.action)
            assertAa("$theme White on accentDeep", Color.White, p.accentDeep)
        }
    }

    @Test
    fun `accentDeep used as ink meets AA on light surfaces`() {
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            // FloatingComponents.PanelIconButton 描边钮文字 / 图标色（4.68–5.50）
            assertAa("$theme accentDeep on paper", p.accentDeep, p.paper)
            assertAa("$theme accentDeep on card", p.accentDeep, p.card)
        }
    }

    @Test
    fun `status ink meets AA on paper`() {
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertAa("$theme error on paper", p.error, p.paper)
            assertAa("$theme success on paper", p.success, p.paper)
        }
    }

    @Test
    fun `chat outgoing bubble meets AA in every theme`() {
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertAa("$theme chatOutgoingInk on chatOutgoingBg", p.chatOutgoingInk, p.chatOutgoingBg)
        }
    }

    @Test
    fun `floating 142 text and primary fills meet AA`() {
        val t = FloatingTokens142
        assertAa("142 TextPrimary on SurfaceBase", t.TextPrimary, t.SurfaceBase)
        assertAa("142 TextPrimary on SurfaceCard", t.TextPrimary, t.SurfaceCard)
        assertAa("142 TextSecondary on SurfaceBase", t.TextSecondary, t.SurfaceBase)
        assertAa("142 TextSecondary on SurfaceCard", t.TextSecondary, t.SurfaceCard)
        assertAa("142 TextHint on SurfaceBase", t.TextHint, t.SurfaceBase)
        assertAa("142 White on Primary", Color.White, t.Primary)
        assertAa("142 White on PrimaryDark", Color.White, t.PrimaryDark)
        assertAa("142 TextPrimary on ChatOutgoingBg", t.TextPrimary, t.ChatOutgoingBg)
    }

    @Test
    fun `floating outgoing bubble ink meets AA`() {
        assertAa("FloatingSemantics.OutgoingInk on Outgoing", FloatingSemantics.OutgoingInk, FloatingSemantics.Outgoing)
    }

    // ═══════════════════ B 档：已知欠账，只防继续恶化 ═══════════════════

    @Test
    fun `textSecondary keeps its measured floor on every surface`() {
        // alpha .72 → 实为 184/255；paper 3.77–4.18 / card 3.89–4.29 / soft 3.55–3.91 / bg 3.44–3.82
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertRatchet("$theme textSecondary on paper", p.textSecondary, p.paper, 3.77)
            assertRatchet("$theme textSecondary on card", p.textSecondary, p.card, 3.89)
            assertRatchet("$theme textSecondary on soft", p.textSecondary, p.soft, 3.54)
            assertRatchet("$theme textSecondary on bg", p.textSecondary, p.bg, 3.44)
        }
    }

    @Test
    fun `textHint and muted keep their measured floors`() {
        // textHint：占位 / 禁用态，paper 2.13–2.25；muted：悬浮窗次要文字，paper 4.31–4.83
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertRatchet("$theme textHint on paper", p.textHint, p.paper, 2.12)
            assertRatchet("$theme textHint on card", p.textHint, p.card, 2.15)
            assertRatchet("$theme textHint on soft", p.textHint, p.soft, 2.06)
            assertRatchet("$theme muted on paper", p.muted, p.paper, 4.30)
            assertRatchet("$theme muted on card", p.muted, p.card, 4.50)
        }
    }

    @Test
    fun `accent used as text keeps its measured floor`() {
        // 眉标 / 「编辑 · 展开」链接 / 选中 Tab 文字：paper 4.09–4.61，card 4.28–4.80，soft 3.65–4.11
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertRatchet("$theme accent on paper", p.accent, p.paper, 4.08)
            assertRatchet("$theme accent on card", p.accent, p.card, 4.28)
            assertRatchet("$theme accent on soft", p.accent, p.soft, 3.65)
            assertRatchet("$theme accent on accentSoft", p.accent, p.accentSoft, 3.09)
            assertRatchet("$theme accent on selected", p.accent, p.selected, 2.91)
        }
    }

    @Test
    fun `white on accent keeps its measured floor`() {
        // 香槟 4.56 / 雾紫 4.59 / 海盐 4.68 / 玫瑰 4.87 过 AA，仅鼠尾草绿 4.38 差 0.12
        val floors = mapOf(
            ThemeId.GREEN to 4.37,
            ThemeId.CHAMPAGNE to 4.56,
            ThemeId.LILAC to 4.58,
            ThemeId.BLUE to 4.68,
            ThemeId.ROSE to 4.86
        )
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertRatchet("$theme White on accent", Color.White, p.accent, floors.getValue(theme))
        }
    }

    @Test
    fun `bottom nav label keeps its measured floor`() {
        // navBarLabel on navBarSurface：3.61–4.03；选中态 accent on (accent@.22 over navBarSurface)：3.18–3.51
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertRatchet("$theme navBarLabel on navBarSurface", p.navBarLabel, p.navBarSurface, 3.61)
            val selectedBg = p.accent.copy(alpha = 0.22f).compositeOver(p.navBarSurface)
            assertRatchet("$theme selected nav ink on selection overlay", p.accent, selectedBg, 3.17)
        }
    }

    @Test
    fun `warning ink keeps its measured floor`() {
        // 纯 warning 文字压 paper 仅 2.95–3.02；Home 内实际先 lerp(warning, dark, .75) 加深再用
        for (theme in ThemeId.entries) {
            val p = LoveBrainDesignTokens.palette(theme)
            assertRatchet("$theme warning on paper", p.warning, p.paper, 2.94)
        }
    }

    @Test
    fun `floating success and error ink keep their measured floors`() {
        assertRatchet("FloatingSemantics.SuccessInk on SuccessBg", FloatingSemantics.SuccessInk, FloatingSemantics.SuccessBg, 4.42)
        val t = FloatingTokens142
        assertRatchet("142 Success on SuccessBg", t.Success, t.SuccessBg, 4.54)
        assertRatchet("142 Warning on WarningBg", t.Warning, t.WarningBg, 4.77)
        assertRatchet("142 Error on ErrorBg", t.Error, t.ErrorBg, 4.26)
        assertRatchet("142 Primary on SurfaceBase", t.Primary, t.SurfaceBase, 4.32)
        assertRatchet("142 Primary on PrimaryLight", t.Primary, t.PrimaryLight, 3.73)
    }

    @Test
    fun `person palette swatch check keeps its measured floor`() {
        // 编辑器色板对勾 tone.ink 压在 bg2→tone 渐变的浅端 bg2 上：1.58–4.21，仅石墨灰过 3:1
        val floors = listOf(3.59, 2.20, 3.12, 1.58, 1.62, 4.20)
        LoveBrainDesignTokens.personPalettes.forEachIndexed { index, pp ->
            assertRatchet("person ${pp.index} ${pp.name} ink on bg2", pp.ink, pp.bg2, floors[index])
        }
        assertEquals(6, LoveBrainDesignTokens.personPalettes.size)
    }

    @Test
    fun `person phase badge ink keeps its measured floor on its plate`() {
        // 阶段徽章：tone.ink 压在 KnowledgeSpec.PHASE_BACKGROUND(#FFF9F3 @ .93) 叠 tone.bg 上：1.62–4.73
        val plate = Color(0xFFFFF9F3).copy(alpha = 0xED / 255f)
        val floors = listOf(4.05, 2.34, 3.44, 1.62, 1.66, 4.73)
        LoveBrainDesignTokens.personPalettes.forEachIndexed { index, pp ->
            assertRatchet("person ${pp.index} ${pp.name} ink on phase plate", pp.ink, plate.compositeOver(pp.bg), floors[index])
        }
    }
}
