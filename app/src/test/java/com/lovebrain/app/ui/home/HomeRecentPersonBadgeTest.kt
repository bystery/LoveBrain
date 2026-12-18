package com.lovebrain.app.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.knowledge.KnowledgeCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

/**
 * 首页「最近人物」卡片 MBTI / 星座纯文字胶囊的纯 JVM 守卫：
 * 1. 校验归一化、空值不占位、非法值过滤与 [KnowledgeCatalog] 全量覆盖；
 * 2. 校验五套主题下胶囊文字对比度均满足 WCAG AA（>= 4.5:1）；
 * 3. 校验几何规格与 [HomeSpec.PERSON_TAG_*] 对齐，且最近人物卡不再渲染 MiniArts。
 */
class HomeRecentPersonBadgeTest {

    private fun linearChannel(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * linearChannel(color.red) +
            0.7152 * linearChannel(color.green) +
            0.0722 * linearChannel(color.blue)

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val fg = foreground.compositeOver(background)
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(background)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    @Test
    fun `recentPersonBadges returns both normalized MBTI and trimmed zodiac in order`() {
        val badges = recentPersonBadges("  enfj ", " 金牛座 ")
        assertEquals(
            listOf(
                RecentPersonBadge(RecentPersonBadgeKind.MBTI, "ENFJ"),
                RecentPersonBadge(RecentPersonBadgeKind.ZODIAC, "金牛座")
            ),
            badges
        )
    }

    @Test
    fun `recentPersonBadges renders only the present field when the other is missing or blank`() {
        assertEquals(
            listOf(RecentPersonBadge(RecentPersonBadgeKind.MBTI, "INTJ")),
            recentPersonBadges("intj", null)
        )
        assertEquals(
            listOf(RecentPersonBadge(RecentPersonBadgeKind.MBTI, "INFP")),
            recentPersonBadges("INFP", "   ")
        )
        assertEquals(
            listOf(RecentPersonBadge(RecentPersonBadgeKind.ZODIAC, "双鱼座")),
            recentPersonBadges("", "双鱼座")
        )
        assertEquals(
            listOf(RecentPersonBadge(RecentPersonBadgeKind.ZODIAC, "天蝎座")),
            recentPersonBadges(null, " 天蝎座 ")
        )
    }

    @Test
    fun `recentPersonBadges returns empty list when both are empty or outside KnowledgeCatalog`() {
        assertTrue(recentPersonBadges(null, null).isEmpty())
        assertTrue(recentPersonBadges("", "   ").isEmpty())
        assertTrue(recentPersonBadges("未填写", "未填写").isEmpty())
        assertTrue(recentPersonBadges("ABCD", "蛇夫座").isEmpty())
    }

    @Test
    fun `every MBTI and zodiac entry in KnowledgeCatalog produces its badge`() {
        for (entry in KnowledgeCatalog.mbti) {
            val badges = recentPersonBadges(entry.value.lowercase(), null)
            assertEquals(listOf(RecentPersonBadge(RecentPersonBadgeKind.MBTI, entry.value)), badges)
        }
        for (entry in KnowledgeCatalog.zodiac) {
            val badges = recentPersonBadges(null, " ${entry.value} ")
            assertEquals(listOf(RecentPersonBadge(RecentPersonBadgeKind.ZODIAC, entry.value)), badges)
        }
    }

    @Test
    fun `badge colors meet WCAG AA contrast on all five themes`() {
        for (theme in ThemeId.entries) {
            val palette = LoveBrainDesignTokens.palette(theme)
            for (kind in RecentPersonBadgeKind.entries) {
                val bg = recentPersonBadgeBackground(kind, palette)
                val fg = recentPersonBadgeInk(kind, palette)
                val ratioOnCard = contrastRatio(fg, bg)
                val ratioOnWall = contrastRatio(fg, bg.compositeOver(palette.wall))
                assertTrue(
                    "$theme $kind badge contrast on card must meet WCAG AA >= 4.5, actual=$ratioOnCard",
                    ratioOnCard >= 4.5
                )
                assertTrue(
                    "$theme $kind badge contrast over wall must meet WCAG AA >= 4.5, actual=$ratioOnWall",
                    ratioOnWall >= 4.5
                )
            }
        }
    }

    @Test
    fun `badge geometry aligns with PersonTag and recent person card no longer renders MiniArts`() {
        assertEquals(HomeSpec.PERSON_TAG_RADIUS, HomeSpec.PERSON_BADGE_RADIUS)
        assertEquals(HomeSpec.PERSON_TAG_HORIZONTAL, HomeSpec.PERSON_BADGE_HORIZONTAL)
        assertEquals(HomeSpec.PERSON_TAG_VERTICAL, HomeSpec.PERSON_BADGE_VERTICAL)
        assertEquals(HomeSpec.PERSON_TAG_GAP, HomeSpec.PERSON_BADGE_GAP)

        val root = File("src/main/java/com/lovebrain/app")
            .takeIf { it.isDirectory }
            ?: File("app/src/main/java/com/lovebrain/app")
        assertTrue("找不到主源码目录：$root", root.isDirectory)
        val src = File(root, "ui/home/HomeOverviewMagazine.kt")
            .readLines(Charsets.UTF_8)
            .joinToString("\n") { it.substringBefore("//") }
        assertTrue("最近人物卡不应再包含 MiniArts", "MiniArts" !in src)
        assertTrue("最近人物卡不应再调用 mbtiArtPath / zodiacArtPath", "mbtiArtPath" !in src && "zodiacArtPath" !in src)
    }
}
