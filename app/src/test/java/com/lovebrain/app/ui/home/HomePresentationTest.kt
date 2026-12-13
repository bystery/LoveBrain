package com.lovebrain.app.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.home.HomeSpec as Spec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePresentationTest {
    @Test
    fun `capture brings known chat packages forward then orders other labels alphabetically`() {
        val telegram = CaptureAppRow("org.telegram.messenger", "Telegram")
        val wechat = CaptureAppRow("com.tencent.mm", "微信")
        val qq = CaptureAppRow("com.tencent.mobileqq", "QQ")
        val whatsapp = CaptureAppRow("com.whatsapp.w4b", "WhatsApp Business")
        val messages = CaptureAppRow("com.google.android.apps.messaging", "短信")
        val alpha = CaptureAppRow("test.alpha", "alpha")
        val beta = CaptureAppRow("test.beta", "Beta")
        val sameLabel = CaptureAppRow("test.chat.clone", "微信")

        assertEquals(
            listOf(wechat, qq, whatsapp, telegram, messages, alpha, beta, sameLabel),
            orderCaptureApps(listOf(beta, telegram, sameLabel, messages, whatsapp, alpha, qq, wechat))
        )
    }

    @Test
    fun `only registered MBTI codes resolve to a packaged image`() {
        val loader = checkNotNull(javaClass.classLoader)
        assertEquals(16, AssetRegistry.MBTI_TYPES.size)
        AssetRegistry.MBTI_TYPES.zip(AssetRegistry.MBTI_IMAGE_PATHS).forEach { (type, registered) ->
            assertEquals(registered, mbtiArtPath(type))
            assertNotNull(loader.getResource(registered))
        }
        assertEquals("images/mbti-INFJ.webp", mbtiArtPath(" infj "))
        for (invalid in listOf(null, "", "INFJ.webp", "../INFJ", "XXXX")) {
            assertNull(mbtiArtPath(invalid))
        }
    }

    @Test
    fun `each theme has three distinct assets for the remaining overview cards`() {
        val loader = checkNotNull(javaClass.classLoader)
        val slots = listOf(ThemeArtSlot.FLOWERS, ThemeArtSlot.MOTIF, ThemeArtSlot.CHESS)
        ThemeId.entries.forEach { theme ->
            val paths = slots.map { themeArtPath(theme, it) }
            assertEquals(slots.size, paths.distinct().size)
            paths.forEach { path -> assertNotNull(loader.getResource(path)) }
        }
    }

    @Test
    fun `zodiac resolves only the twelve schema names stored on a person`() {
        val loader = checkNotNull(javaClass.classLoader)
        // 库里存的是 schema 枚举的中文名；每中文名都要落到一张真实打包的图，且 12 张互不相同
        val chineseNames = listOf(
            "白羊座", "金牛座", "双子座", "巨蟹座", "狮子座", "处女座",
            "天秤座", "天蝎座", "射手座", "摩羯座", "水瓶座", "双鱼座"
        )
        val paths = chineseNames.map { name ->
            val path = zodiacArtPath(name)
            assertNotNull("「$name」应能解析到星座图", path)
            assertNotNull("星座图须真实打包：$path", loader.getResource(checkNotNull(path)))
            path
        }
        assertEquals(chineseNames.size, paths.distinct().size)
        assertEquals("images/zodiac-aries.webp", zodiacArtPath(" 白羊座 "))
        // 英文键、路径片段、空值与未知名都不是合法输入：一律 null，不猜、不画
        for (invalid in listOf(null, "", "  ", "aries", "INFJ", "../aries", "双鱼座.webp", "蛇夫座")) {
            assertNull("「$invalid」不得解析出星座图", zodiacArtPath(invalid))
        }
    }

    @Test
    fun `every pill tone keeps its label readable on all five themes`() {
        // 胶囊底是半透明彩底，实际承托在 paper 或 card 之上：两种都要算。
        // Why 4.5:1：WCAG AA 对正文字号的要求；回归前 good / warn 只有 1.9 / 2.0（同一个饱和色既当底又当字）
        val failures = mutableListOf<String>()
        ThemeId.entries.forEach { theme ->
            val palette = LoveBrainDesignTokens.palette(theme)
            TagTone.entries.forEach { tone ->
                val colours = pillColours(tone, palette)
                listOf(palette.paper, palette.card).forEach { surface ->
                    val ratio = contrastRatio(colours.foreground, colours.background over surface)
                    if (ratio < 4.5f) {
                        failures += "$theme/${tone.name} on #${surface.toArgb().toUInt().toString(16)}: " +
                            String.format(java.util.Locale.ROOT, "%.2f", ratio)
                    }
                }
            }
        }
        assertTrue("胶囊文字对比度不足 4.5:1：\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun `warm hint text stays readable on its own tinted background across all five themes`() {
        // 缺项提示条（「去配置供应商 / 去授权」）是首页最关键的引导文字，10~13sp 小字。
        // warning 原色在暖底上只有 2.10~2.27:1；回归前这里实算就是红。
        // 承托色取真实底色：提示条没有自己的不透明底，warning@14% 直接叠在首页整页底色上
        // （Spec.pageBackground = wall）。wall 比 paper/card 深，只拿 paper/card 算会假绿——
        // 0.60 的比例在 paper 上 4.53~4.90、在 wall 上只有 3.91~4.13。
        val failures = mutableListOf<String>()
        ThemeId.entries.forEach { theme ->
            val palette = LoveBrainDesignTokens.palette(theme)
            val colours = hintColours(palette)
            // 第一项就是真实承托，直接引用 pageBackground 而不是写死 wall，避免底色再漂移
            listOf(Spec.pageBackground(palette), palette.paper, palette.card).forEach { surface ->
                val ratio = contrastRatio(colours.ink, colours.background over surface)
                if (ratio < 4.5f) {
                    failures += "$theme on #${surface.toArgb().toUInt().toString(16)}: " +
                        String.format(java.util.Locale.ROOT, "%.2f", ratio)
                }
            }
            // 同一支字也直接落在卡面上（启动卡的「去配置」引导，无暖底）
            val onCard = contrastRatio(colours.ink, palette.card)
            if (onCard < 4.5f) failures += "$theme bare on card: " + String.format(java.util.Locale.ROOT, "%.2f", onCard)
        }
        assertTrue("暖色提示文字对比度不足 4.5:1：\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    /** How it breaks red：把 [hintColours] 的调深比例改回 0.60（或更低）⇒ 最差主题在 wall 上 3.91，本用例红。 */
    @Test
    fun `warm hint text clears AA on the real overview page background with margin`() {
        // 页面底色是最深的承托，也是最容易失守的那个：单独钉住它，并留出一点余量。
        // 0.76 实算 4.59~4.95；0.72 实算 4.42~4.73（ROSE / GREEN 不达标）。
        ThemeId.entries.forEach { theme ->
            val palette = LoveBrainDesignTokens.palette(theme)
            val colours = hintColours(palette)
            val onPage = contrastRatio(colours.ink, colours.background over Spec.pageBackground(palette))
            assertTrue("$theme 暖色提示字在整页底色上只有 $onPage:1，应 ≥ 4.5:1", onPage >= 4.5f)
        }
    }

    @Test
    fun `the raw warning colour is not used as hint text because it cannot reach AA`() {
        // 这条钉住「为什么要调深」：若有人把 hintColours 的字色改回 palette.warning，本用例说明它为什么不行。
        // warning 原色在五套主题的纸面上都到不了 4.5:1（在真实承托 wall 的暖底上更是只有 2.1~2.3:1）——
        // 所以提示字色必须经过向 dark 的调深。
        val worst = ThemeId.entries.minOf { theme ->
            contrastRatio(LoveBrainDesignTokens.palette(theme).warning, LoveBrainDesignTokens.palette(theme).paper)
        }
        assertTrue("warning 原色对比度前提变了，hintColours 的调深比例可以重新评估：$worst", worst < 4.5f)
    }

    /**
     * 加密存储降级警示横幅：`error@8%` 叠在二级页纸色 `paper` 上（HomeSubPage 的背景）。
     *
     * How it breaks red：把标题改回 `palette.error` ⇒ 五套主题 4.23~4.32 全红；
     * 把正文改回 `Spec.subText` ⇒ 五套主题 3.08~3.38 全红。
     */
    @Test
    fun `the storage degraded banner keeps both lines readable on all five themes`() {
        // 这是 11sp 小字，却是「API Key 重启即丢」这条关键信息的唯一载体，所以按 AA 正文（4.5:1）要求，
        // 而不是按大字号的 3:1。
        // 承托 = HomeSubPage 面板底色（HomeComponents.kt 中内联的 palette.paper，横幅只出现在二级页里）。
        // 这里没有可引用的 Spec 函数，是手写的：若改了 HomeSubPage 的底色，必须同步这一行。
        val failures = mutableListOf<String>()
        ThemeId.entries.forEach { theme ->
            val palette = LoveBrainDesignTokens.palette(theme)
            val colours = storageDegradedColours(palette)
            val surface = colours.background over palette.paper
            listOf("title" to colours.title, "body" to colours.body).forEach { (line, ink) ->
                val ratio = contrastRatio(ink, surface)
                if (ratio < 4.5f) {
                    failures += "$theme $line on #${surface.toArgb().toUInt().toString(16)}: " +
                        String.format(java.util.Locale.ROOT, "%.2f", ratio)
                }
            }
        }
        assertTrue("存储降级警示文字对比度不足 4.5:1：\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    /** WCAG 相对亮度。 */
    private fun linear(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f else Math.pow(((channel + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

    private fun luminance(color: Color): Float =
        0.2126f * linear(color.red) + 0.7152f * linear(color.green) + 0.0722f * linear(color.blue)

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    /** 半透明色盖在不透明承托色上的实际颜色。 */
    private infix fun Color.over(surface: Color): Color = Color(
        red = red * alpha + surface.red * (1f - alpha),
        green = green * alpha + surface.green * (1f - alpha),
        blue = blue * alpha + surface.blue * (1f - alpha),
        alpha = 1f
    )
}
