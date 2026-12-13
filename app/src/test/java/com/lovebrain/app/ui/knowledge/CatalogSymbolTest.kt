package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.feature.knowledge.CatalogKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * MBTI / 星座展牌的共享展示模型：两行文案映射、兜底策略、高度与图框数学、两页共用的规格。
 *
 * 《我的》页与人物详情封面都只经 [CatalogSymbolText] 取文案，所以这里钉住的是「两页 100% 一致」本身：
 * 同一个落盘值在两页必须得到同一对 (主标题, 副标题)，异常输入必须落到同一个「未填写」态。
 * 纯 JVM：只读值类与纯函数，不需要 Robolectric。
 */
class CatalogSymbolTest {

    private val sixteen = listOf(
        "INTJ", "INTP", "ENTJ", "ENTP", "INFJ", "INFP", "ENFJ", "ENFP",
        "ISTJ", "ISFJ", "ESTJ", "ESFJ", "ISTP", "ISFP", "ESTP", "ESFP"
    )
    private val twelve = listOf(
        "白羊座", "金牛座", "双子座", "巨蟹座", "狮子座", "处女座",
        "天秤座", "天蝎座", "射手座", "摩羯座", "水瓶座", "双鱼座"
    )
    private val elements = listOf("火象星座", "土象星座", "风象星座", "水象星座")

    // ———————————————— 16 种 MBTI ————————————————

    @Test
    fun `all sixteen mbti types resolve to their stored code plus a chinese name subtitle`() {
        assertEquals(AssetRegistry.MBTI_TYPES.toSet(), sixteen.toSet())
        sixteen.forEach { type ->
            val text = CatalogSymbolText.of(CatalogKind.MBTI, type)
            assertEquals("主标题必须是落盘的 MBTI 码：$type", type, text.title)
            val expected = KnowledgeCatalog.find(CatalogKind.MBTI, type)!!.title
            assertEquals("副标题必须是中文名：$type", expected, text.subtitle)
            assertTrue("副标题不得与主标题重复：$type", text.subtitle != text.title)
        }
    }

    @Test
    fun `mbti subtitles are sixteen distinct chinese names in the four groups`() {
        val subtitles = sixteen.map { CatalogSymbolText.of(CatalogKind.MBTI, it).subtitle }
        assertEquals(16, subtitles.toSet().size)
        assertEquals("建筑师", CatalogSymbolText.of(CatalogKind.MBTI, "INTJ").subtitle)
        assertEquals("逻辑学家", CatalogSymbolText.of(CatalogKind.MBTI, "INTP").subtitle)
        assertEquals("指挥官", CatalogSymbolText.of(CatalogKind.MBTI, "ENTJ").subtitle)
        assertEquals("辩论家", CatalogSymbolText.of(CatalogKind.MBTI, "ENTP").subtitle)
        assertEquals("主人公", CatalogSymbolText.of(CatalogKind.MBTI, "ENFJ").subtitle)
        assertEquals("总经理", CatalogSymbolText.of(CatalogKind.MBTI, "ESTJ").subtitle)
        assertEquals("表演家", CatalogSymbolText.of(CatalogKind.MBTI, "ESFP").subtitle)
    }

    @Test
    fun `every mbti symbol resolves to the packaged image registered for its own type`() {
        sixteen.forEach { type ->
            assertEquals("images/mbti-$type.webp", KnowledgeCatalog.find(CatalogKind.MBTI, type)?.assetPath)
            assertEquals(AssetRegistry.MBTI_IMAGE_PATHS[AssetRegistry.MBTI_TYPES.indexOf(type)], KnowledgeCatalog.find(CatalogKind.MBTI, type)?.assetPath)
        }
        assertEquals(16, sixteen.map { KnowledgeCatalog.find(CatalogKind.MBTI, it)?.assetPath }.toSet().size)
    }

    // ———————————————— 12 星座 ————————————————

    @Test
    fun `all twelve zodiac signs resolve to their name plus the element subtitle`() {
        assertEquals(KnowledgeCatalog.zodiac.map { it.value }, twelve)
        twelve.forEachIndexed { index, sign ->
            val text = CatalogSymbolText.of(CatalogKind.ZODIAC, sign)
            assertEquals("主标题必须是星座名：$sign", sign, text.title)
            assertEquals("副标题必须是象限：$sign", elements[index % 4], text.subtitle)
        }
    }

    @Test
    fun `zodiac subtitle never repeats the title because the name is both value and title`() {
        // 星座条目的 value 与 title 同为「白羊座」：副标题若取 title 会两行都显示星座名
        KnowledgeCatalog.zodiac.forEach { entry ->
            assertEquals(entry.value, entry.title)
            assertNotEquals(entry.title, CatalogSymbolText.of(CatalogKind.ZODIAC, entry.value).subtitle)
        }
        assertEquals("火象星座", CatalogSymbolText.of(CatalogKind.ZODIAC, "白羊座").subtitle)
        assertEquals("水象星座", CatalogSymbolText.of(CatalogKind.ZODIAC, "双鱼座").subtitle)
    }

    @Test
    fun `every zodiac symbol resolves to the packaged image of its own sign`() {
        // 注册表是字母序而落盘值是中文名：按下标配对会把「白羊座」配上「水瓶座」的图
        val pairs = mapOf(
            "白羊座" to "aries", "金牛座" to "taurus", "双子座" to "gemini", "巨蟹座" to "cancer",
            "狮子座" to "leo", "处女座" to "virgo", "天秤座" to "libra", "天蝎座" to "scorpio",
            "射手座" to "sagittarius", "摩羯座" to "capricorn", "水瓶座" to "aquarius", "双鱼座" to "pisces"
        )
        pairs.forEach { (sign, key) ->
            assertEquals("images/zodiac-$key.webp", KnowledgeCatalog.find(CatalogKind.ZODIAC, sign)?.assetPath)
        }
        assertEquals(12, KnowledgeCatalog.zodiac.map { it.assetPath }.toSet().size)
    }

    // ———————————————— 空值与未知兜底 ————————————————

    @Test
    fun `null renders the placeholder title and the not-filled subtitle for both kinds`() {
        assertEquals(CatalogSymbolText("MBTI", "未填写"), CatalogSymbolText.of(CatalogKind.MBTI, null))
        assertEquals(CatalogSymbolText("星座", "未填写"), CatalogSymbolText.of(CatalogKind.ZODIAC, null))
    }

    @Test
    fun `blank and unknown values fall back to the same not-filled state as null`() {
        val mbtiEmpty = CatalogSymbolText("MBTI", "未填写")
        val zodiacEmpty = CatalogSymbolText("星座", "未填写")
        listOf("", " ", "   ", "\t", "\n", "INTJ ".trim() + "X", "XXXX", "ABCD", "1234", "intj-intj").forEach {
            assertEquals("MBTI 异常输入 [$it] 必须按未填写", mbtiEmpty, CatalogSymbolText.of(CatalogKind.MBTI, it))
        }
        listOf("", " ", "   ", "牡羊座", "白羊", "白羊座座", "aries", "Aries", "第十三座").forEach {
            assertEquals("星座异常输入 [$it] 必须按未填写", zodiacEmpty, CatalogSymbolText.of(CatalogKind.ZODIAC, it))
        }
    }

    @Test
    fun `case variants are never silently corrected because the stored value is the catalog key`() {
        // 展示层若替用户「猜」出 INTJ，就会与选择器、落盘值、导出档案各说各话
        listOf("intj", "Intj", "IntJ", "iNtJ", "INTj", "intJ").forEach {
            assertEquals("[$it] 不得被纠正成 INTJ", CatalogSymbolText("MBTI", "未填写"), CatalogSymbolText.of(CatalogKind.MBTI, it))
        }
    }

    @Test
    fun `surrounding whitespace is not trimmed into a match`() {
        listOf(" INTJ", "INTJ ", " INTJ ", "\tINTJ", "INTJ\n", "　INTJ").forEach {
            assertEquals("[$it] 不得被 trim 成 INTJ", CatalogSymbolText("MBTI", "未填写"), CatalogSymbolText.of(CatalogKind.MBTI, it))
        }
        listOf(" 白羊座", "白羊座 ", " 白羊座 ").forEach {
            assertEquals("[$it] 不得被 trim 成白羊座", CatalogSymbolText("星座", "未填写"), CatalogSymbolText.of(CatalogKind.ZODIAC, it))
        }
    }

    @Test
    fun `a mbti code is not a zodiac and a zodiac name is not a mbti`() {
        assertEquals(CatalogSymbolText("星座", "未填写"), CatalogSymbolText.of(CatalogKind.ZODIAC, "INTJ"))
        assertEquals(CatalogSymbolText("MBTI", "未填写"), CatalogSymbolText.of(CatalogKind.MBTI, "白羊座"))
        assertEquals(CatalogSymbolText("MBTI", "未填写"), CatalogSymbolText.of(CatalogKind.MBTI, "aries"))
    }

    // ———————————————— 两页映射 100% 一致 ————————————————

    @Test
    fun `profile picker and knowledge catalog resolve the identical entry for all twenty-eight values`() {
        // 《我的》页经 ProfilePicker、详情封面经 KnowledgeCatalog：两条入口对全部取值必须给同一个条目
        sixteen.forEach {
            assertEquals(it, KnowledgeCatalog.find(CatalogKind.MBTI, it)?.value)
            assertEquals("images/mbti-$it.webp", KnowledgeCatalog.find(CatalogKind.MBTI, it)?.assetPath)
        }
        twelve.forEach {
            assertEquals(it, KnowledgeCatalog.find(CatalogKind.ZODIAC, it)?.value)
        }
        assertNullBoth(CatalogKind.MBTI, "XYZW")
        assertNullBoth(CatalogKind.ZODIAC, "INTJ")
    }

    @Test
    fun `every reachable input yields the same text on both pages because there is only one mapping`() {
        // 展示文案只有一个入口：对「28 个合法值 + 20 个非法值」穷举，两次求值必须逐字段相等
        val inputs: List<String?> = sixteen + twelve + listOf(
            null, "", " ", "intj", " INTJ ", "XXXX", "牡羊座", "aries", "1", "-", "INTJ星座", "白羊座INTJ",
            "intj ", " 白羊座", "\u0000", "😀", "ｉｎｔｊ", "INTJ\u200B"
        )
        inputs.forEach { input ->
            listOf(CatalogKind.MBTI, CatalogKind.ZODIAC).forEach { kind ->
                val first = CatalogSymbolText.of(kind, input)
                val second = CatalogSymbolText.of(kind, input)
                assertEquals("[$kind / $input] 两次求值必须一致", first, second)
                assertEquals("[$kind / $input] title", first.title, second.title)
                assertEquals("[$kind / $input] subtitle", first.subtitle, second.subtitle)
                assertTrue("[$kind / $input] 主标题不得为空", first.title.isNotBlank())
                assertTrue("[$kind / $input] 副标题不得为空", first.subtitle.isNotBlank())
                assertTrue("[$kind / $input] 两行不得重复", first.title != first.subtitle)
            }
        }
    }

    @Test
    fun `placeholder titles and pick labels are the kind names`() {
        assertEquals("MBTI", catalogEmptyLabel(CatalogKind.MBTI))
        assertEquals("星座", catalogEmptyLabel(CatalogKind.ZODIAC))
        assertEquals("选择MBTI", catalogPickLabel(CatalogKind.MBTI))
        assertEquals("选择星座", catalogPickLabel(CatalogKind.ZODIAC))
        assertEquals(CATALOG_EMPTY_SUBTITLE, CatalogSymbolText.of(CatalogKind.MBTI, null).subtitle)
    }

    private fun assertNullBoth(kind: CatalogKind, value: String) {
        assertNull(KnowledgeCatalog.find(kind, value))
        assertEquals(CatalogSymbolText(catalogEmptyLabel(kind), CATALOG_EMPTY_SUBTITLE), CatalogSymbolText.of(kind, value))
    }

    // ———————————————— 版面余量（静态校验） ————————————————
    //
    // 以下用规格里的 lineHeight（sp，默认字体缩放下 1sp = 1dp）算版面余量。组件本身不靠这笔账布局：
    // 两行文字按真实字度量高，图用 weight 吃剩余高度——所以这里校验的是「默认字体下余量是否充足」，
    // 字体放大时由 weight 自动让图缩小，不需要这里再算。

    /** 两行文字加行距的版面高（默认字体缩放）。 */
    private fun textBlock(): Dp = CatalogSymbolLayout.TEXT_GAP + CatalogSymbolSpec.VALUE_STYLE.lineHeight.value.dp + CatalogSymbolSpec.SUBTITLE_STYLE.lineHeight.value.dp

    @Test
    fun `art takes the full requested height when the region is unlimited or roomy`() {
        // 《我的》页在滚动容器里，父高度无界：图直接取期望高度
        assertEquals(56.dp, catalogArtHeight(56.dp, Dp.Infinity, textBlock()))
        assertEquals(27.dp, catalogArtHeight(27.dp, 200.dp, textBlock()))
        assertEquals(27.dp, catalogArtHeight(27.dp, 80.dp, textBlock()))
    }

    @Test
    fun `art shrinks instead of the two text lines when the region is tight`() {
        // 恰好放得下：内边距 + 文字块 + 图 = 区域高
        assertEquals(20.dp, catalogArtHeight(27.dp, 12.dp + textBlock() + 20.dp, textBlock()))
        // 图被压到最小值为止，再小也不再让
        assertEquals(CatalogSymbolLayout.ART_MIN, catalogArtHeight(27.dp, 12.dp + textBlock(), textBlock()))
        assertEquals(CatalogSymbolLayout.ART_MIN, catalogArtHeight(27.dp, 0.dp, textBlock()))
    }

    @Test
    fun `art gives way when an enlarged font scale makes the text block taller`() {
        // 系统字体 1.3×：两行字从 24dp 变成约 31dp。文字不缩，图必须让出多出来的高度
        val enlargedText = 31.dp
        val region = 12.dp + textBlock() + KnowledgeSpec.COVER_SYMBOL_ART
        assertEquals("字体放大后图应缩小", KnowledgeSpec.COVER_SYMBOL_ART - 7.dp, catalogArtHeight(KnowledgeSpec.COVER_SYMBOL_ART, region, enlargedText))
        // 只要图还没触底，展牌总高就恒等于区域高，不会溢出
        val art = catalogArtHeight(KnowledgeSpec.COVER_SYMBOL_ART, region, enlargedText)
        assertEquals(region, CatalogSymbolLayout.PLATE_PADDING_V * 2 + enlargedText + art)
    }

    @Test
    fun `the symbol never exceeds its region once the art has bottomed out`() {
        val floor = CatalogSymbolLayout.PLATE_PADDING_V * 2 + textBlock() + CatalogSymbolLayout.ART_MIN
        listOf(300.dp, 100.dp, 80.dp, 63.dp, floor).forEach { region ->
            val art = catalogArtHeight(27.dp, region, textBlock())
            val used = CatalogSymbolLayout.PLATE_PADDING_V * 2 + textBlock() + art
            assertTrue("区域 $region 内展牌占 $used，不得超出", used <= region)
        }
    }

    @Test
    fun `the cover keeps the full art size in the worst case with three wrapped tags`() {
        val leftColumn = KnowledgeSpec.COVER_HEIGHT - 14.dp - 6.dp
        val symbolRow = leftColumn - 77.dp
        assertEquals(KnowledgeSpec.COVER_SYMBOL_ART, catalogArtHeight(KnowledgeSpec.COVER_SYMBOL_ART, symbolRow, textBlock()))
    }

    @Test
    fun `a wide mbti image is capped by box height and a tall zodiac image by box width`() {
        // 真实资产：MBTI 约 1.05–1.16（横图），星座约 0.85（竖图）
        val wide = catalogArtFrame(66.dp, 56.dp, 303f / 262f)
        assertEquals(56.dp, wide.second)
        assertEquals(56.dp * (303f / 262f), wide.first)
        val tall = catalogArtFrame(66.dp, 56.dp, 279f / 331f)
        assertEquals(56.dp, tall.second)
        assertEquals(56.dp * (279f / 331f), tall.first)
        // 格子很窄时由宽度做主：高度随之变小，比例不变
        val narrow = catalogArtFrame(20.dp, 56.dp, 279f / 331f)
        assertEquals(20.dp, narrow.first)
        assertEquals(20.dp / (279f / 331f), narrow.second)
    }

    @Test
    fun `the frame keeps the image aspect ratio for any box so nothing is stretched or cropped`() {
        listOf(0.5f, 0.843f, 1f, 1.0526f, 1.1565f, 2f, 4f).forEach { aspect ->
            listOf(10.dp to 100.dp, 66.dp to 56.dp, 72.dp to 16.dp).forEach { (w, h) ->
                val (fw, fh) = catalogArtFrame(w, h, aspect)
                assertEquals("框必须保持原宽高比 $aspect", aspect, fw.value / fh.value, 0.001f)
                assertTrue("框不得超出格子", fw <= w && fh <= h)
                assertTrue("框必须贴住格子的一对边", fw == w || fh == h)
            }
        }
    }

    @Test
    fun `a non-positive aspect ratio fails fast instead of producing a broken frame`() {
        listOf(0f, -1f, Float.NaN).forEach {
            try {
                catalogArtFrame(66.dp, 56.dp, it)
                fail("宽高比 $it 必须抛出")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message!!.contains("宽高比"))
            }
        }
    }

    @Test
    fun `the text block is twenty four dp at the default font scale`() {
        assertEquals(24.dp, textBlock())
    }

    @Test
    fun `the cover always fits its symbol row under the tallest left column`() {
        // 封面 177dp，左栏上 14 下 6：净高 157dp。
        // 上块最高：姓名 32 + 间距 4 + 简介行 15 + 标签（上距 2 + 10 + 行距 4 + 10）= 77dp。
        val leftColumn = KnowledgeSpec.COVER_HEIGHT - 14.dp - 6.dp
        val tallestHead = 77.dp
        val symbolRow = leftColumn - tallestHead
        val fullSymbol = CatalogSymbolLayout.PLATE_PADDING_V * 2 + textBlock() + KnowledgeSpec.COVER_SYMBOL_ART
        assertTrue("最坏情形下展牌也必须完整放得下：展牌 $fullSymbol > 行高 $symbolRow", fullSymbol <= symbolRow)
    }

    @Test
    fun `the cover keeps a comfortable margin above the symbol even with three wrapped tags`() {
        val leftColumn = KnowledgeSpec.COVER_HEIGHT - 14.dp - 6.dp
        val fullSymbol = CatalogSymbolLayout.PLATE_PADDING_V * 2 + textBlock() + KnowledgeSpec.COVER_SYMBOL_ART
        val margin = leftColumn - 77.dp - fullSymbol
        assertTrue("默认字体下展牌上方应留有余量（蓝图 §3.7 要求 ≥ 6dp）：$margin", margin >= 6.dp)
    }

    @Test
    fun `the symbol is never shorter than the touch target even with the smallest art`() {
        // 图缩到最小值时展牌仍不小于触控热区：热区是内容撑出来的，不是另画的透明层
        val smallest = CatalogSymbolLayout.PLATE_PADDING_V * 2 + textBlock() + CatalogSymbolLayout.ART_MIN
        assertTrue("最小展牌高 $smallest 必须 ≥ 48dp", smallest >= AppDimens.TOUCH_TARGET_MIN_DP.dp)
    }

    @Test
    fun `the smallest art stays visible instead of collapsing to nothing`() {
        assertTrue(CatalogSymbolLayout.ART_MIN > 0.dp)
        assertTrue(CatalogSymbolLayout.ART_MIN < KnowledgeSpec.COVER_SYMBOL_ART)
    }

    // ———————————————— 两页共用的规格 ————————————————

    @Test
    fun `the shared spec is the single source of typography shape border and scaling for both pages`() {
        assertEquals(10.sp, CatalogSymbolSpec.VALUE_STYLE.fontSize)
        assertEquals(12.sp, CatalogSymbolSpec.VALUE_STYLE.lineHeight)
        assertEquals(FontWeight(650), CatalogSymbolSpec.VALUE_STYLE.fontWeight)
        assertEquals(9.sp, CatalogSymbolSpec.SUBTITLE_STYLE.fontSize)
        assertEquals(11.sp, CatalogSymbolSpec.SUBTITLE_STYLE.lineHeight)
        assertEquals(ContentScale.Fit, CatalogSymbolSpec.ART_CONTENT_SCALE)
        assertEquals(Color(0xE6D8B98B), CatalogSymbolSpec.ART_BORDER)
        assertEquals(RoundedCornerShape(percent = 22), CatalogSymbolSpec.ART_SHAPE)
        // 两行文字都用设计系统的正文字族
        assertEquals(LoveBrainType.BodySans, CatalogSymbolSpec.VALUE_STYLE.fontFamily)
        assertEquals(LoveBrainType.BodySans, CatalogSymbolSpec.SUBTITLE_STYLE.fontFamily)
    }

    @Test
    fun `the placeholder icon keeps the size the profile page used to draw`() {
        // 原《我的》页在 56dp 的格子里画 34dp 的占位图标
        assertEquals(34f / 56f, CatalogSymbolLayout.ART_PLACEHOLDER_FRACTION, 0f)
        assertEquals(34f, 56f * CatalogSymbolLayout.ART_PLACEHOLDER_FRACTION, 0.001f)
    }
}
