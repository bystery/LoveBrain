package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.ui.profile.ProfilePicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 结构守卫：《我的》页与人物详情封面的 MBTI / 星座展牌必须是**同一个** [CatalogSymbol]。
 *
 * 页面各自再写一份展牌时照样能跑，只有这里会红——这正是两页曾出现 11 项视觉差异的成因。
 * 按形状认：掩掉注释后数调用、认签名，不依赖文案。
 */
class CatalogSymbolAuditTest {

    private fun src(path: String): String {
        val file = File("src/main/java/com/lovebrain/app/$path").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/$path")
        assertTrue("找不到源码：$path", file.isFile)
        return SourceScan.maskComments(file.readText(Charsets.UTF_8))
    }

    private val profile = "ui/profile/ProfilePanelsSection.kt"
    private val cover = "ui/knowledge/KnowledgeDetailCover.kt"
    private val symbol = "ui/knowledge/CatalogSymbol.kt"
    private val picker = "ui/profile/ProfileAssetPickerSheet.kt"

    /**
     * `Name(` 形式的调用点数。[name] 不带括号。
     * 名字前不能是单词字符或点（排除成员访问 `foo.Name(`）；名字后必须紧跟 `(`（排除以它为前缀的更长名字，
     * 例如数 `CatalogSymbol` 时不能把 `CatalogSymbolSkin(` 算进来）。
     */
    private fun calls(source: String, name: String): Int =
        Regex("""(?<![\w.])${name}[(]""").findAll(source).count()

    // ———————————————— 两页都走共享组件 ————————————————

    @Test
    fun `both pages render mbti and zodiac through the one shared symbol`() {
        // 详情封面写了两处调用点；《我的》页在 ProfilePicker.entries 上循环，只有一处调用点，
        // 但枚举恰好两个值，所以同样是两枚展牌。
        val profileSource = src(profile)
        assertEquals("详情封面必须经 CatalogSymbol 画两枚展牌", 2, calls(src(cover), "CatalogSymbol"))
        assertEquals("《我的》页只允许一处展牌调用点", 1, calls(profileSource, "CatalogSymbol"))
        assertEquals(2, ProfilePicker.entries.size)
        // forEach 的 lambda 体里有嵌套的花括号（onClick = { … }），所以只要求「调用点出现在 forEach 之后」
        val forEachAt = profileSource.indexOf("ProfilePicker.entries.forEach")
        val callAt = profileSource.indexOf("CatalogSymbol(")
        assertTrue("《我的》页必须遍历全部 ProfilePicker", forEachAt >= 0)
        assertTrue("展牌调用点必须在 forEach 的循环体里", callAt > forEachAt)
    }

    @Test
    fun `both pages render both kinds`() {
        // 封面逐枚写明种类；《我的》页的种类取自 ProfilePicker.kind，而 ProfilePicker 恰好覆盖两个种类
        val coverSource = src(cover)
        assertTrue("封面必须画 MBTI", Regex("""CatalogKind\.MBTI""").containsMatchIn(coverSource))
        assertTrue("封面必须画星座", Regex("""CatalogKind\.ZODIAC""").containsMatchIn(coverSource))
        val profileSource = src(profile)
        assertTrue("《我的》页必须把种类交给 ProfilePicker", Regex("""kind\s*=\s*picker\.kind""").containsMatchIn(profileSource))
        assertEquals(CatalogKind.entries.toSet(), ProfilePicker.entries.map { it.kind }.toSet())
    }

    @Test
    fun `the old split implementations are gone`() {
        assertFalse(src(profile).contains("fun ProfileIdentityArt"))
        assertFalse(src(cover).contains("fun CompactCatalogCapsule"))
        assertFalse("全仓不得再有第二处展牌实现", src(symbol).contains("fun CompactCatalogCapsule"))
    }

    @Test
    fun `neither page draws the catalogue artwork around the shared symbol`() {
        // 绕过共享组件直接画图鉴图，缩放方式与圆角就会各走各的
        assertFalse("《我的》页不得绕过共享组件直接画图鉴图", src(profile).contains("KnowledgeAssetImage("))
        // 封面仍用 KnowledgeAssetImage 画房间底图与立绘，那是封面图不是图鉴展牌
        val coverSource = src(cover)
        assertFalse("封面不得再用 ContentScale.Crop 裁图鉴图", Regex("""KnowledgeCatalog\.find""").containsMatchIn(coverSource))
    }

    @Test
    fun `the shared symbol is the only thing that resolves catalogue entries for display`() {
        listOf(profile, cover).forEach { page ->
            assertFalse("$page 不得自己查图鉴目录再拼文案", Regex("""KnowledgeCatalog\.""").containsMatchIn(src(page)))
        }
    }

    // ———————————————— 两页保留各自的 testTag ————————————————

    @Test
    fun `the existing test tags survive the shared symbol`() {
        val profileSource = src(profile)
        assertTrue(profileSource.contains("\"profile_picker_\${picker.name.lowercase()}\""))
        val coverSource = src(cover)
        assertTrue(coverSource.contains("KnowledgeTags.MBTI_BADGE"))
        assertTrue(coverSource.contains("KnowledgeTags.ZODIAC_BADGE"))
    }

    // ———————————————— 规格只有一个定义点 ————————————————

    @Test
    fun `the shared symbol always draws the subtitle line`() {
        val source = src(symbol)
        assertTrue(source.contains("\"未填写\""))
        assertTrue(source.contains("entry.title"))
        assertTrue(source.contains("entry.note"))
        assertTrue(source.contains("text.subtitle"))
        assertEquals("主标题与副标题各画一行，恰好两个 Text", 2, calls(source, "Text"))
    }

    @Test
    fun `artwork scaling is fit everywhere and never fill-bounds or crop for catalogue art`() {
        val source = src(symbol)
        assertTrue("展牌图必须等比适配", source.contains("CatalogSymbolSpec.ART_CONTENT_SCALE"))
        assertTrue(source.contains("ContentScale.Fit"))
        assertFalse("FillBounds 会把非正方形的图鉴图拉变形", source.contains("FillBounds"))
        // 选择器瓦片里的图鉴图同样是 Fit
        assertTrue(src(picker).contains("ContentScale.Fit"))
    }

    @Test
    fun `skins carry colour only so neither page can restyle the symbol`() {
        listOf(profile, cover).forEach { page ->
            val source = src(page)
            assertFalse("$page 不得自定展牌字阶", Regex("""TextStyle\(""").containsMatchIn(source))
            assertFalse("$page 不得自定展牌图圆角", Regex("""RoundedCornerShape\(percent""").containsMatchIn(source))
            assertFalse("$page 不得自定金边色值", source.contains("0xE6D8B98B"))
        }
        // 两页的皮肤都无底板：暖白字直接压在各自的底上
        listOf("ProfileSymbolSkin" to profile, "CoverSymbolSkin" to cover).forEach { (name, page) ->
            val source = src(page)
            val open = source.indexOf("val $name = CatalogSymbolSkin(")
            assertTrue("$page 必须定义皮肤 $name", open >= 0)
            val close = SourceScan.closeIndexOf(source, source.indexOf('(', open))
            val skin = source.substring(open, close)
            assertTrue("$name 必须无底板：plate = null", Regex("""plate\s*=\s*null""").containsMatchIn(skin))
            assertTrue("$name 必须无描边：plateBorder = null", Regex("""plateBorder\s*=\s*null""").containsMatchIn(skin))
        }
    }

    @Test
    fun `the profile picker takes its artwork shape from the shared spec`() {
        assertEquals("选择器瓦片的图圆角必须与展牌图同源", "CatalogSymbolSpec.ART_SHAPE", src(picker)
            .substringAfter("ProfileArtworkShape = ").substringBefore('\n').trim())
    }

    // ———————————————— 封面不会挤出内容 ————————————————

    @Test
    fun `the cover pins the symbol row into the leftover height of the left column`() {
        val source = src(cover)
        // 展牌行必须占满上块之外的剩余高度并贴底：这样它拿到的高度上限就是「剩余高度」本身
        assertTrue("展牌行必须吃掉剩余高度", Regex("""\.weight\(1f\)""").containsMatchIn(source))
        assertFalse("展牌行不得只包住内容（那样钉不到底）", Regex("""weight\(1f,\s*fill\s*=\s*false""").containsMatchIn(source))
        assertTrue("展牌必须贴着左栏底边", Regex("""verticalAlignment\s*=\s*Alignment\.Bottom""").containsMatchIn(source))
    }

    @Test
    fun `the shared symbol reads the height cap it is given and never forces its own height`() {
        val source = src(symbol)
        assertTrue("必须按调用方给的最大高度给图分配空间", source.contains("catalogArtHeight(artSize, maxHeight, textHeight)"))
        assertFalse("展牌不得写死高度，否则封面塞不下时会溢出", Regex("""\.height\(""").containsMatchIn(source))
        // 图的格子高度来自 catalogArtHeight，而不是 weight：展牌在《我的》页的滚动容器里父高度无界，weight 拿不到剩余空间
        assertFalse("不得用 weight 给图分高度（无界父下失效）", Regex("""\.weight\(""").containsMatchIn(source))
    }

    @Test
    fun `the text height budget follows the live font scale so enlarged fonts never push the symbol out`() {
        val source = src(symbol)
        // 文字高必须经 LocalDensity 把 sp 换算成 dp：直接把 lineHeight 当 dp 用会在系统字体放大时算矮
        assertTrue(source.contains("LocalDensity.current"))
        assertEquals("两行字阶都要按字体缩放换算", 2, Regex("""lineHeight\.toDp\(\)""").findAll(source).count())
        assertFalse("不得把 lineHeight 的数值直接当 dp", Regex("""lineHeight\.value\.dp""").containsMatchIn(source))
    }

    @Test
    fun `the cover symbol art size comes from the spec token`() {
        assertEquals("封面两枚展牌必须用同一个规格图高", 2, Regex("""KnowledgeSpec\.COVER_SYMBOL_ART""").findAll(src(cover)).count())
    }
}
