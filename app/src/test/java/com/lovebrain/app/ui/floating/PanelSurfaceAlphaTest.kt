package com.lovebrain.app.ui.floating

import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.core.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 7 悬浮窗壳层的两条形状判据（纯 JVM，扫源码）：
 *
 * 1. **全窗统一透明体系（方案 A）**：[LocalPanelSurfaceAlpha] 必须由 [FloatingPanel] 根部经
 *    `CompositionLocalProvider` 供进全树，且面板内的大面积底（按钮 / 卡片 / 建议窗 / 提示条 /
 *    渐隐带）都要读这一颗跟外框一起淡——否则"外框透到底、内部按钮还是 100% 实心块"的撕裂感
 *    会随着下一次有人新画一个组件悄悄回来。
 * 2. **主题 100% 跟随主 App**：壳层四个文件（面板 / 顶栏 / 统计条 / 公共组件）不许再引用
 *    `FloatingTokens142` 的固定蓝灰色，全部走 `LoveBrainTheme.colors`——
 *    否则切了主题的人悬浮窗仍是旧版蓝灰，主题跟随这一句就是假的。
 */
class PanelSurfaceAlphaTest {

    /** 单测的工作目录可能是模块目录也可能是仓库根（与 [PanelBackdropOpacityTest] 同一写法）。 */
    private fun mainSource(relative: String): File =
        File("src/main/java/com/lovebrain/app/$relative").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/$relative")

    private fun source(relative: String): String =
        SourceScan.maskComments(mainSource(relative).readText(Charsets.UTF_8))

    private val alphaFiles = listOf(
        "ui/floating/FloatingPanel.kt",
        "ui/floating/FloatingPanelHeader142.kt",
        "ui/floating/FloatingUsageStatBar142.kt",
        "ui/floating/FloatingComponents.kt",
        "ui/floating/FloatingInitialScreen.kt"
    )

    // ═══ 1. 全窗统一透明体系 ═══

    @Test
    fun `the panel root provides the surface alpha and big surfaces read it`() {
        val panel = source("ui/floating/FloatingPanel.kt")
        assertTrue(
            "面板根部必须经 CompositionLocalProvider 把 LocalPanelSurfaceAlpha 供进全树",
            Regex("""CompositionLocalProvider\(LocalPanelSurfaceAlpha provides opacity\)""").containsMatchIn(panel)
        )
        // 外框自己的底色也要走同一颗 opacity（paper × 透明度，不再是固定 SurfaceBase）
        assertTrue(
            "面板外壳底色必须是 palette.paper.copy(alpha = …) 跟着用户档位淡",
            Regex("""palette\.paper\.copy\(alpha = opacity\)""").containsMatchIn(panel)
        )

        val components = source("ui/floating/FloatingComponents.kt")
        assertTrue(
            "PanelAction 的大面积底必须乘上 LocalPanelSurfaceAlpha",
            components.contains("background(fill.copy(alpha = alpha))")
        )
        assertTrue(
            "PanelIconButton 的大面积底必须乘上 LocalPanelSurfaceAlpha",
            Regex("""background\(fill\.copy\(alpha = alpha\)\)""").containsMatchIn(components)
        )
        assertTrue(
            "PanelCard 的卡底必须乘上 LocalPanelSurfaceAlpha",
            components.contains("background(palette.card.copy(alpha = alpha))")
        )

        val initial = source("ui/floating/FloatingInitialScreen.kt")
        assertTrue(
            "AdvicePane 的建议窗底必须乘上 LocalPanelSurfaceAlpha",
            initial.contains("background(palette.card.copy(alpha = surfaceAlpha)")
        )

        val usage = source("ui/floating/FloatingUsageStatBar142.kt")
        assertTrue(
            "统计条渐隐带必须读 LocalPanelSurfaceAlpha（外框多透遮罩就多透）",
            usage.contains("LocalPanelSurfaceAlpha.current")
        )
    }

    @Test
    fun `the surface alpha default is declared fully opaque`() {
        // `compositionLocalOf { 1f }` 的默认值只在 Composition 内未提供时生效；
        // 纯 JVM 里读 `.current` 会抛 "not present"，所以这里按源码形状钉默认值——
        // 真正"未提供 ⇒ 不透明"的行为由 Robolectric 组件单测（单独 mount 组件）背书。
        val components = source("ui/floating/FloatingComponents.kt")
        assertTrue(
            "LocalPanelSurfaceAlpha 的默认值必须是 1f（未提供时按完全不透明画）",
            components.contains("compositionLocalOf { 1f }")
        )
    }

    @Test
    fun `the opacity scale reaches transparency ninety percent`() {
        // Phase 7：界面显示透明度 0%～90%（不透明度 100%～10%），刻度 5%
        assertEquals(10, PanelBackdropOpacity.MIN_PERCENT)
        assertEquals(100, PanelBackdropOpacity.MAX_PERCENT)
        assertEquals((10..100 step 5).toList(), PanelBackdropOpacity.steps)
        assertEquals("屏上最大透明度 90% 画出去就是 0.10", 0.10f, PanelBackdropOpacity.alphaOf(10), 0f)
    }

    // ═══ 2. 主题 100% 跟随主 App ═══

    @Test
    fun `the shell files never reference fixed 142 tokens anymore`() {
        val offenders = alphaFiles.filter {
            source(it).contains("FloatingTokens142")
        }
        assertTrue("壳层文件不许再引用 FloatingTokens142 固定蓝灰色，实到：$offenders", offenders.isEmpty())
    }

    @Test
    fun `the shell surfaces read the theme palette`() {
        val header = source("ui/floating/FloatingPanelHeader142.kt")
        assertTrue("顶栏按钮软底必须是 palette.soft × 透明度",
            header.contains("palette.soft.copy(alpha = alpha)"))
        assertTrue("顶栏按钮字色/内容必须是 palette.accentDeep",
            header.contains("palette.accentDeep"))
        assertFalse("顶栏不许再保留人物胶囊（切换移到设置页）",
            header.contains("PersonSwitchPill"))
        assertFalse("顶栏不许再显示人物名或选择人物占位",
            header.contains("选择人物"))

        val usage = source("ui/floating/FloatingUsageStatBar142.kt")
        assertTrue("统计条数字必须走主题 textPrimary / accentDeep",
            usage.contains("palette.textPrimary") && usage.contains("palette.accentDeep"))
    }

    @Test
    fun `the phase seven compact geometry keeps the single row header`() {
        val header = source("ui/floating/FloatingPanelHeader142.kt")
        assertTrue("顶栏行高必须是 36dp（Phase 7 单行紧凑）",
            header.contains("PanelHeaderRowHeight = 36.dp"))
        assertTrue("头部按钮可视盒必须是 30dp",
            header.contains("PanelHeadButtonSize = 30.dp"))

        val panel = source("ui/floating/FloatingPanel.kt")
        assertTrue("拖动手柄热区必须是 10dp 极细条",
            panel.contains("val height: Dp = 10.dp"))
        assertTrue("外壳内边距必须收紧到左右 10 / 底 8",
            panel.contains("padding(start = 10.dp, end = 10.dp, bottom = 8.dp)"))
        // 三态 pager 骨架必须在非 SETTINGS 分支里挂 HorizontalPager
        assertTrue("非 SETTINGS 分支必须用 HorizontalPager 承载三屏",
            panel.contains("HorizontalPager("))
        assertEquals(
            "pager 页号映射：INITIAL=0 / MESSAGES=1 / RESULTS=2 / SETTINGS 落 0（调用侧已分流）",
            listOf(0, 1, 2, 0), listOf(
                panelScreenToPagerPage(com.lovebrain.app.feature.floating.PanelScreen.INITIAL),
                panelScreenToPagerPage(com.lovebrain.app.feature.floating.PanelScreen.MESSAGES),
                panelScreenToPagerPage(com.lovebrain.app.feature.floating.PanelScreen.RESULTS),
                panelScreenToPagerPage(com.lovebrain.app.feature.floating.PanelScreen.SETTINGS)
            )
        )
    }
}
