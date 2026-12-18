package com.lovebrain.app.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class IncrementalJsonCandidatesTest {

    private suspend fun parseWithChunkSize(
        raw: String,
        chunkSize: Int
    ): Pair<List<StreamedReplyCard>, List<StreamedReplyPartial>> {
        val parser = IncrementalJsonCandidates()
        val cards = mutableListOf<StreamedReplyCard>()
        val partials = mutableListOf<StreamedReplyPartial>()
        raw.chunked(chunkSize).forEach { chunk ->
            parser.feed(
                chunk = chunk,
                onPartial = { partials.add(it) },
                onCandidate = { cards.add(it) }
            )
        }
        return cards to partials
    }

    private suspend fun parseWithRandomSplits(
        raw: String,
        seed: Int
    ): Pair<List<StreamedReplyCard>, List<StreamedReplyPartial>> {
        val parser = IncrementalJsonCandidates()
        val cards = mutableListOf<StreamedReplyCard>()
        val partials = mutableListOf<StreamedReplyPartial>()
        val random = Random(seed)
        var cursor = 0
        while (cursor < raw.length) {
            val step = random.nextInt(1, 8)
            val end = (cursor + step).coerceAtMost(raw.length)
            parser.feed(
                chunk = raw.substring(cursor, end),
                onPartial = { partials.add(it) },
                onCandidate = { cards.add(it) }
            )
            cursor = end
        }
        return cards to partials
    }

    @Test
    fun `streams partial incrementally before quote closes and emits card immediately on close`() = runTest {
        val parser = IncrementalJsonCandidates()
        val events = mutableListOf<String>()
        val cards = mutableListOf<StreamedReplyCard>()
        val partials = mutableListOf<StreamedReplyPartial>()

        parser.feed(
            chunk = """{"recommended":"你好""",
            onPartial = {
                partials.add(it)
                events.add("partial:${it.index}:${it.key}:${it.tag}:${it.text}")
            },
            onCandidate = {
                cards.add(it)
                events.add("card:${it.index}:${it.key}:${it.tag}:${it.text}")
            }
        )

        // 引号与整包均未闭合，chunk 收尾 flush 出合并后的 partial，绝不等待整卡或整包收完
        assertEquals(listOf("你好"), partials.map { it.text })
        assertTrue(partials.all { it == StreamedReplyPartial(0, "recommended", "推荐", it.text) })
        assertTrue(cards.isEmpty())

        // 继续吐完 recommended 并闭合引号，尚未进入 ideas 就必须立刻发射 recommended 卡片
        parser.feed(
            chunk = """呀","ideas":[{"text":"哈哈""",
            onPartial = {
                partials.add(it)
                events.add("partial:${it.index}:${it.key}:${it.tag}:${it.text}")
            },
            onCandidate = {
                cards.add(it)
                events.add("card:${it.index}:${it.key}:${it.tag}:${it.text}")
            }
        )

        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "你好呀")
            ),
            cards
        )
        // 第一条 idea 的 text 尚未闭合，chunk 收尾已 flush 出当前已收正文
        assertEquals(listOf("哈哈"), partials.filter { it.key == "idea_1" }.map { it.text })
        // recommended 卡片发射在 idea_1 任何 partial 之前
        val recCardEventIndex = events.indexOf("card:0:recommended:推荐:你好呀")
        val firstIdeaPartialIndex = events.indexOfFirst { it.startsWith("partial:1:idea_1:") }
        assertTrue(recCardEventIndex in 0 until firstIdeaPartialIndex)
    }

    @Test
    fun `skips leading prose and markdown json fences and ignores trailing text`() = runTest {
        val raw = """
            好的，这是为你生成的回复建议：
            ```json
            {
              "recommended": "周末去逛展挺不错的",
              "ideas": [
                {"text": "你想看哪个展呀？", "tag": "自然接话"}
              ]
            }
            ```
            希望以上建议对你有帮助！{这不是JSON}
        """.trimIndent()

        val expectedCards = listOf(
            StreamedReplyCard(0, "recommended", "推荐", "周末去逛展挺不错的"),
            StreamedReplyCard(1, "idea_1", "自然接话", "你想看哪个展呀？")
        )

        for (step in listOf(1, 2, 5, raw.length)) {
            val (cards, _) = parseWithChunkSize(raw, step)
            assertEquals("chunkSize=$step", expectedCards, cards)
        }
    }

    @Test
    fun `handles text before tag and updates tag immediately on tag completion`() = runTest {
        val parser = IncrementalJsonCandidates()
        val events = mutableListOf<String>()
        val cards = mutableListOf<StreamedReplyCard>()

        val raw = """{"recommended":"主推","ideas":[{"text":"哈哈太真实了","tag":"幽默接梗"}]}"""
        raw.chunked(1).forEach { ch ->
            parser.feed(
                chunk = ch,
                onPartial = { events.add("P:${it.index}:${it.key}:${it.tag}:${it.text}") },
                onCandidate = { cards.add(it) }
            )
        }

        // text 阶段先以 tag = "" 即时吐字（chunk 收尾 flush 合并）；tag 读完后立即补发一次带真实 tag 的 onPartial
        val tagUpdateIdx = events.indexOf("P:1:idea_1:幽默接梗:哈哈太真实了")
        assertTrue("expected partial update when tag completes", tagUpdateIdx >= 0)
        // 逐字符 chunk 下每次 feed 至多 flush 一次 partial，正文逐字符增长
        assertEquals(
            listOf(
                "P:1:idea_1::哈",
                "P:1:idea_1::哈哈",
                "P:1:idea_1::哈哈太",
                "P:1:idea_1::哈哈太真",
                "P:1:idea_1::哈哈太真实",
                "P:1:idea_1::哈哈太真实了",
                "P:1:idea_1:幽默接梗:哈哈太真实了"
            ),
            events.filter { it.startsWith("P:1:idea_1:") }
        )
        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "主推"),
                StreamedReplyCard(1, "idea_1", "幽默接梗", "哈哈太真实了")
            ),
            cards
        )
    }

    @Test
    fun `handles tag before text and mixed field order without duplicate candidates`() = runTest {
        val parser = IncrementalJsonCandidates()
        val partials = mutableListOf<StreamedReplyPartial>()
        val cards = mutableListOf<StreamedReplyCard>()

        val raw = """
            {
              "recommended": "先缓一缓",
              "ideas": [
                {"tag": "暖心共情", "text": "辛苦啦，抱抱"},
                {"text": "周末约顿火锅？", "tag": "推进邀约"},
                {"text": "无标签也照常发"},
                {"tag": "只有标签没有正文"}
              ]
            }
        """.trimIndent()

        raw.chunked(2).forEach { chunk ->
            parser.feed(
                chunk = chunk,
                onPartial = { partials.add(it) },
                onCandidate = { cards.add(it) }
            )
        }

        // 第一条 idea（tag 在前）：所有 partial 从首字起就必须携带真实 tag，且每次 feed 至多 flush 一次
        val idea1Partials = partials.filter { it.key == "idea_1" }
        assertTrue(idea1Partials.isNotEmpty())
        assertTrue(idea1Partials.all { it.tag == "暖心共情" })
        // chunk=2：每次 feed 收尾 flush 一次，正文按 chunk 增量增长
        assertEquals(listOf("辛", "辛苦啦", "辛苦啦，抱", "辛苦啦，抱抱"), idea1Partials.map { it.text })

        // 第二条 idea（text 在前）：先空 tag 吐字，tag 闭合后补发一次带 tag 的 partial
        val idea2Partials = partials.filter { it.key == "idea_2" }
        assertEquals("推进邀约", idea2Partials.last().tag)
        assertEquals("周末约顿火锅？", idea2Partials.last().text)

        // 第三条（无 tag）正常产出；第四条（无 text）不发卡且不乱下标
        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "先缓一缓"),
                StreamedReplyCard(1, "idea_1", "暖心共情", "辛苦啦，抱抱"),
                StreamedReplyCard(2, "idea_2", "推进邀约", "周末约顿火锅？"),
                StreamedReplyCard(3, "idea_3", "", "无标签也照常发")
            ),
            cards
        )
        assertTrue(partials.none { it.key == "idea_4" })
    }

    @Test
    fun `decodes escapes unicode surrogate pairs brackets braces and emoji across 1 2 5 and random chunks`() = runTest {
        val raw = buildString {
            append("""{"recommended":"line1\nline2\t\"quoted\"\\path\/end\b\f\u00e9\u4f60\u597d\uD83D\uDE02"""")
            append(""","ideas":[{"text":"含{花括号}[方括号]}未闭合]和\"引号\"\\反斜杠\n\t\u0041\u007d\uD83D\uDE00😂","tag":"表情\"标签\n{1}"}]}""")
        }

        val expectedCards = listOf(
            StreamedReplyCard(
                0,
                "recommended",
                "推荐",
                "line1\nline2\t\"quoted\"\\path/end\b\u000Cé你好😂"
            ),
            StreamedReplyCard(
                1,
                "idea_1",
                "表情\"标签\n{1}",
                "含{花括号}[方括号]}未闭合]和\"引号\"\\反斜杠\n\tA}😀😂"
            )
        )

        val baseline = parseWithChunkSize(raw, 1)
        assertEquals(expectedCards, baseline.first)
        // 任意 partial 都不得暴露半截转义序列（已完整解码的 \\ 属于合法正文反斜杠，仅禁止残留 \u / \u0 / \uD8 等未闭合转义）
        assertTrue(baseline.second.none { it.text.endsWith("\\u") || it.text.endsWith("\\u0") || it.text.endsWith("\\uD8") || it.text.endsWith("\\n") || it.text.endsWith("\\t") })
        assertEquals(expectedCards[0].text, baseline.second.last { it.key == "recommended" }.text)
        assertEquals(expectedCards[1].text, baseline.second.last { it.key == "idea_1" }.text)

        for (step in listOf(2, 5, raw.length)) {
            val (cards, _) = parseWithChunkSize(raw, step)
            assertEquals("chunkSize=$step", expectedCards, cards)
        }
        for (seed in 1..10) {
            val (cards, _) = parseWithRandomSplits(raw, seed)
            assertEquals("randomSeed=$seed", expectedCards, cards)
        }
    }

    @Test
    fun `handles flexible idea counts 0 1 12 13 14 and 15 without crashing`() = runTest {
        for (count in listOf(0, 1, 12, 13, 14, 15)) {
            val ideasJson = (1..count).joinToString(",") { i ->
                """{"text":"第${i}条建议","tag":"标签$i"}"""
            }
            val raw = """{"recommended":"主推-$count","ideas":[$ideasJson]}"""
            for (step in listOf(1, 5, raw.length)) {
                val (cards, _) = parseWithChunkSize(raw, step)
                assertEquals("count=$count step=$step", count + 1, cards.size)
                assertEquals(StreamedReplyCard(0, "recommended", "推荐", "主推-$count"), cards.first())
                assertEquals(
                    (1..count).map { StreamedReplyCard(it, "idea_$it", "标签$it", "第${it}条建议") },
                    cards.drop(1)
                )
            }
        }
    }

    @Test
    fun `ignores unknown extra fields nested objects arrays primitives and legacy slots without disrupting ideas`() = runTest {
        val raw = """
            {
              "meta": {"version": 2, "ok": true, "empty": null, "ratio": -0.5e+2, "tags": ["a", "b"]},
              "image_summaries": [
                "对方：}",
                "聊天截图：[捂脸\n含\"引号\"和{花括号}\\路径```code```😂"
              ],
              "tones": {"playful": "旧字段不应泄漏", "warm": "也不应打断栈"},
              "recommended": "  真正的主推回复  ",
              "ideas": [
                {
                  "id": 101,
                  "debug": {"nested": [{"text": "嵌套干扰", "tag": "不应触发"}], "flag": false, "nil": null},
                  "text": "第一条有效建议",
                  "score": 0.95,
                  "tag": "幽默接梗",
                  "extra_arr": [1, true, null, {"x": "}}]]"}]
                },
                {
                  "text": "   ",
                  "tag": "空白正文应跳过"
                },
                null,
                42,
                "数组里的非对象字符串{\"text\":\"伪项\"}",
                {
                  "tag": "推进邀约",
                  "text": "第二条有效建议"
                }
              ],
              "trailing_obj": {"recommended": "尾部干扰", "ideas": [{"text": "尾部干扰", "tag": "无"}]}
            }
        """.trimIndent()

        val expectedCards = listOf(
            StreamedReplyCard(0, "recommended", "推荐", "真正的主推回复"),
            StreamedReplyCard(1, "idea_1", "幽默接梗", "第一条有效建议"),
            StreamedReplyCard(6, "idea_6", "推进邀约", "第二条有效建议")
        )

        for (step in listOf(1, 2, 5, raw.length)) {
            val (cards, partials) = parseWithChunkSize(raw, step)
            assertEquals("chunkSize=$step", expectedCards, cards)
            assertTrue(partials.all { it.key in setOf("recommended", "idea_1", "idea_6") })
            assertTrue(partials.none { it.text.contains("旧字段") || it.text.contains("干扰") || it.text.contains("伪项") })
        }
    }

    @Test
    fun `blank recommended and duplicate keys never emit empty or duplicate cards`() = runTest {
        val raw = """
            {
              "recommended": "   ",
              "recommended": "有效主推",
              "recommended": "重复主推不应再发",
              "ideas": [
                {"text": "首次正文", "tag": "标签A", "text": "重复正文", "tag": "标签B"}
              ]
            }
        """.trimIndent()

        val (cards, partials) = parseWithChunkSize(raw, 2)
        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "有效主推"),
                StreamedReplyCard(1, "idea_1", "标签B", "首次正文")
            ),
            cards
        )
        assertTrue(partials.none { it.text.isBlank() })
    }

    @Test
    fun `whitespace only text emits neither partials nor cards`() = runTest {
        val raw = """{"recommended":" \n\t ","ideas":[{"text":"  \r\n ","tag":"空"},{"text":"实在内容","tag":"实"}]}"""
        val (cards, partials) = parseWithChunkSize(raw, 1)
        assertEquals(
            listOf(StreamedReplyCard(2, "idea_2", "实", "实在内容")),
            cards
        )
        assertEquals(listOf("idea_2"), partials.map { it.key }.distinct())
    }

    @Test
    fun `propagates CancellationException from callbacks without swallowing`() = runTest {
        val parser1 = IncrementalJsonCandidates()
        try {
            parser1.feed(
                chunk = """{"recommended":"你好"}""",
                onPartial = { throw CancellationException("cancel-partial") },
                onCandidate = {}
            )
            fail("expected CancellationException from onPartial")
        } catch (e: CancellationException) {
            assertEquals("cancel-partial", e.message)
        }

        val parser2 = IncrementalJsonCandidates()
        try {
            parser2.feed(
                chunk = """{"recommended":"你好"}""",
                onPartial = {},
                onCandidate = { throw CancellationException("cancel-candidate") }
            )
            fail("expected CancellationException from onCandidate")
        } catch (e: CancellationException) {
            assertEquals("cancel-candidate", e.message)
        }

        // 顶层对象闭合后停止消费，后续噪声不再触发任何回调
        val parser3 = IncrementalJsonCandidates()
        val trailingCards = mutableListOf<StreamedReplyCard>()
        parser3.feed("""{"recommended":"ok","ideas":[]}""") { trailingCards.add(it) }
        assertEquals(listOf(StreamedReplyCard(0, "recommended", "推荐", "ok")), trailingCards)
        parser3.feed("""{"recommended":"ignored","ideas":[{"text":"x","tag":"y"}]}""") {
            error("must not emit after root object finishes")
        }
    }

    @Test
    fun `emits each idea card immediately on object close before subsequent ideas arrive`() = runTest {
        val parser = IncrementalJsonCandidates()
        val cards = mutableListOf<StreamedReplyCard>()

        parser.feed("""{"recommended":"主推","ideas":[{"text":"第一条","tag":"标签1"}""") { cards.add(it) }
        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "主推"),
                StreamedReplyCard(1, "idea_1", "标签1", "第一条")
            ),
            cards
        )

        parser.feed(""",{"text":"第二条","tag":"标签2"}""") { cards.add(it) }
        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "主推"),
                StreamedReplyCard(1, "idea_1", "标签1", "第一条"),
                StreamedReplyCard(2, "idea_2", "标签2", "第二条")
            ),
            cards
        )

        parser.feed("""]}""" ) { cards.add(it) }
        assertEquals(3, cards.size)
    }

    @Test
    fun `handles ideas before recommended and mixed case unicode escapes`() = runTest {
        val raw = """{"ideas":[{"text":"\u00E9\u4F60\u597D","tag":"\u6807\u7B7E"}],"recommended":"\u4E3B\u63A8"}"""
        val expected = listOf(
            StreamedReplyCard(1, "idea_1", "标签", "é你好"),
            StreamedReplyCard(0, "recommended", "推荐", "主推")
        )
        for (step in listOf(1, 2, 5, raw.length)) {
            val (cards, _) = parseWithChunkSize(raw, step)
            assertEquals("chunkSize=$step", expected, cards)
        }
    }

    @Test
    fun `merges multi char chunk into single partial per field per chunk`() = runTest {
        val parser = IncrementalJsonCandidates()
        val partials = mutableListOf<StreamedReplyPartial>()
        val cards = mutableListOf<StreamedReplyCard>()

        // 单 chunk 携带完整 recommended 与第一条 idea（text 在前、tag 在后）：
        // recommended 与 idea_1 各自只在 chunk 收尾 flush 一次，idea_1 另因 tag 闭合补发一次
        parser.feed(
            chunk = """{"recommended":"你好呀","ideas":[{"text":"流式渲染","tag":"标签"}]}""",
            onPartial = { partials.add(it) },
            onCandidate = { cards.add(it) }
        )

        val recPartials = partials.filter { it.key == "recommended" }
        assertEquals("recommended 每 chunk 至多一次 partial", listOf("你好呀"), recPartials.map { it.text })

        val idea1Partials = partials.filter { it.key == "idea_1" }
        assertEquals(
            "text 在前先以空 tag 吐字，tag 闭合补发带真实 tag 的一次，且正文均为合并后的完整值",
            listOf(
                StreamedReplyPartial(1, "idea_1", "", "流式渲染"),
                StreamedReplyPartial(1, "idea_1", "标签", "流式渲染")
            ),
            idea1Partials
        )
        assertEquals(
            listOf(
                StreamedReplyCard(0, "recommended", "推荐", "你好呀"),
                StreamedReplyCard(1, "idea_1", "标签", "流式渲染")
            ),
            cards
        )

        // 多 chunk 逐 chunk 增量渲染保持正常：每 chunk 收尾恰一次 flush，正文长度按 chunk 增长
        val parser2 = IncrementalJsonCandidates()
        val recTexts = mutableListOf<String>()
        val raw2 = """{"recommended":"一二三四五六七八"}"""
        for (c in raw2.chunked(3)) {
            parser2.feed(chunk = c, onPartial = { if (it.key == "recommended") recTexts.add(it.text) }, onCandidate = {})
        }
        assertEquals(
            "每 chunk 至多一次 partial 且逐 chunk 增长（chunk 边界落在正文 2/5/8 字符处）",
            listOf("一二", "一二三四五", "一二三四五六七八"),
            recTexts
        )
    }

    @Test
    fun `runaway output is capped and overflowing candidate never emits card`() = runTest {
        val runaway = "哇".repeat(40_000)

        // recommended 失控输出：缓冲停在 16_384 字符，不发卡（终态校验按缺失失败收尾）
        val parser1 = IncrementalJsonCandidates()
        val recPartials = mutableListOf<StreamedReplyPartial>()
        val cards1 = mutableListOf<StreamedReplyCard>()
        for (c in """{"recommended":"$runaway","ideas":[]}""".chunked(1_000)) {
            parser1.feed(chunk = c, onPartial = { if (it.key == "recommended") recPartials.add(it) }, onCandidate = { cards1.add(it) })
        }
        assertTrue("partial 长度严格递增且封顶 16_384", recPartials == recPartials.sortedBy { it.text.length } && recPartials.all { it.text.length <= 16_384 })
        assertEquals("最后一次 partial 恰为上限", 16_384, recPartials.last().text.length)
        assertTrue("溢出候选绝不发卡", cards1.isEmpty())

        // 单 chunk 即失控：整个 chunk 合并后同样有界，零发卡
        val parser2 = IncrementalJsonCandidates()
        val cards2 = mutableListOf<StreamedReplyCard>()
        parser2.feed(
            chunk = """{"recommended":"$runaway"}""",
            onPartial = {},
            onCandidate = { cards2.add(it) }
        )
        assertTrue(cards2.isEmpty())

        // idea 正文失控：该 idea 不发卡，后续正常 idea 不受影响、下标不乱
        val parser3 = IncrementalJsonCandidates()
        val cards3 = mutableListOf<StreamedReplyCard>()
        parser3.feed(
            chunk = """{"ideas":[{"text":"$runaway","tag":"溢出"},{"text":"正常第二条","tag":"正常"}]}""",
            onPartial = {},
            onCandidate = { cards3.add(it) }
        )
        assertEquals(
            listOf(StreamedReplyCard(2, "idea_2", "正常", "正常第二条")),
            cards3
        )

        // 恰好 16_384 字符（未越界）必须正常发卡
        val exact = "界".repeat(16_384)
        val parser4 = IncrementalJsonCandidates()
        val cards4 = mutableListOf<StreamedReplyCard>()
        parser4.feed(chunk = """{"recommended":"$exact"}""", onCandidate = { cards4.add(it) })
        assertEquals(listOf(StreamedReplyCard(0, "recommended", "推荐", exact)), cards4)

        // 失控 tag 超限（>128 字符）：该 idea 同样不发卡
        val parser5 = IncrementalJsonCandidates()
        val cards5 = mutableListOf<StreamedReplyCard>()
        parser5.feed(
            chunk = """{"ideas":[{"text":"正常文本","tag":"${"标".repeat(500)}"}]}""",
            onPartial = {},
            onCandidate = { cards5.add(it) }
        )
        assertTrue("tag 溢出候选绝不发卡", cards5.isEmpty())
    }
}
