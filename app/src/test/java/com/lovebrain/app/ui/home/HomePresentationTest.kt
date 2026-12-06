package com.lovebrain.app.ui.home

import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}
