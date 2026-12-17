package com.lovebrain.app.util

import com.lovebrain.app.domain.prompt.PromptComposer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IncrementalJsonCandidatesTest {
    @Test
    fun `split escape sequences and unknown nested objects never emit premature cards`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended", "tones.playful"))
        val cards = mutableListOf<Pair<String, String>>()
        val record: (String, String) -> Unit = { key, text -> cards.add(key to text) }
        parser.append("""```json
            {"ignored":[{"tones":{"playful":"ignored"}}],"recommended":"one \u00""", record)
        assertTrue(cards.isEmpty())

        parser.append("""e9 \"two\" \\ {three}""", record)
        assertTrue(cards.isEmpty())

        parser.append("\", \"tones\":{\"unknown\":{\"playful\":\"ignored\"},\"playful\":\"actual\"}}", record)
        assertEquals(listOf("recommended" to "one é \"two\" \\ {three}", "tones.playful" to "actual"), cards)
    }

    @Test
    fun `partial callbacks stream decoded text incrementally without half escapes`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended", "tones.playful"))
        val partials = mutableListOf<Pair<String, String>>()
        val onPartial: (String, String) -> Unit = { key, text -> partials.add(key to text) }
        val onCandidate: (String, String) -> Unit = { _, _ -> }

        // 逐字符投喂（模拟 SSE 最细粒度分帧），跨 chunk 撕开的 \u00e9 与 \n 转义必须被攒住
        val raw = """{"recommended":"aé\nb","tones":{"playful":"你好"}}"""
        raw.chunked(2).forEach { parser.append(it, onCandidate, onPartial) }

        // 每解码出一个字符回调一次，且每次都是「当前完整已解码文本」：逐条递增、永无倒退
        assertTrue(partials.isNotEmpty())
        for ((index, entry) in partials.withIndex()) {
            val prev = partials.take(index).lastOrNull { it.first == entry.first }?.second.orEmpty()
            assertTrue(
                "partial 文本必须单调递增：#$index ${entry.first} '${entry.second}' prev '$prev'",
                entry.second.length >= prev.length && entry.second.startsWith(prev)
            )
        }
        // 半截转义（"a\u00"、"aé\n"）绝不出现
        assertTrue(partials.none { it.second.endsWith("\\") || it.second.endsWith("\\u") })
        assertTrue(partials.none { it.second.endsWith("\\u0") || it.second.endsWith("\\u00") || it.second.endsWith("\\u00e") })
        assertEquals("aé\nb", partials.last { it.first == "recommended" }.second)
    }

    @Test
    fun `partial never fires for unknown keys and stops after string closes`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended"))
        val partials = mutableListOf<Pair<String, String>>()
        val cards = mutableListOf<Pair<String, String>>()
        val onPartial: (String, String) -> Unit = { key, text -> partials.add(key to text) }
        val onCandidate: (String, String) -> Unit = { key, text -> cards.add(key to text) }

        parser.append("""{"other":"noise","recommended":"ok"}""", onCandidate, onPartial)

        // 只对被追踪的 key 发 partial；unknown key 的字符串一个字都不吐
        assertTrue(partials.isNotEmpty())
        assertTrue(partials.all { it.first == "recommended" })
        assertTrue(partials.all { it.second.length <= 2 })
        // 闭合之后再无 partial（后续 unknown key 的内容不得串进 tracked 流）
        val lastTrackedIndex = partials.lastIndexOf(partials.last { it.second == "ok" })
        assertEquals(partials.size - 1, lastTrackedIndex)
        assertEquals(listOf("recommended" to "ok"), cards)
    }

    @Test
    fun `partial text always equals the finally completed value`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("tones.warm"))
        val partials = mutableListOf<String>()
        var completed: String? = null
        val raw = """{"tones":{"warm":"line1\n\"quoted\"\u4f60\u597d"}}"""
        parser.append(raw, { _, text -> completed = text }, { _, partial -> partials.add(partial) })

        assertEquals("line1\n\"quoted\"你好", completed)
        assertEquals("line1\n\"quoted\"你好", partials.last())
    }

    @Test
    fun `trailing image_summaries array is skipped safely across fine chunks without interrupting 15 cards`() = runTest {
        val parser = IncrementalJsonCandidates(PromptComposer.REPLY_TONE_LABELS.keys)
        val cards = mutableListOf<Pair<String, String>>()
        val partials = mutableListOf<Pair<String, String>>()
        val raw = """
            {
              "recommended": "终于解放了",
              "tones": {"bad_boy": "这么拼", "playful": "渡劫成功", "warm": "辛苦啦", "calm": "早点歇"},
              "social_moves": {"courtesy": "赶紧吃晚饭", "share_self": "我昨天也加班"},
              "escalation": {"flirt": "周末补偿我", "invite": "周末吃火锅？", "boundary": "先顾好身体", "pull_back": "先忙吧晚点聊"},
              "directions": {"follow": "吃的啥", "expand": "项目上线了吗", "express": "真佩服你", "pivot": "对了周末看展吗"},
              "image_summaries": [
                "对方发了一张晚餐照片",
                "聊天截图：含\"引号\"和[方括号]以及{花括号}\\反斜杠",
                "表情包\u4f60\u597d\n换行"
              ]
            }
        """.trimIndent()

        raw.chunked(3).forEach { chunk ->
            parser.append(
                chunk = chunk,
                onCandidate = { key, value -> cards.add(key to value) },
                onPartial = { key, partial -> partials.add(key to partial) }
            )
        }

        assertEquals(PromptComposer.REPLY_TONE_LABELS.keys.toList(), cards.map { it.first })
        assertEquals("终于解放了", cards.first().second)
        assertEquals("对了周末看展吗", cards.last().second)
        assertTrue(partials.all { it.first in PromptComposer.REPLY_TONE_LABELS.keys })
    }

    @Test
    fun `empty or mid-object image_summaries array never leaks into candidate callbacks`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended", "tones.playful"))
        val cards = mutableListOf<Pair<String, String>>()
        val partials = mutableListOf<Pair<String, String>>()

        val raw = """
            {"recommended":"主推","image_summaries":[],"tones":{"playful":"接梗"},"extra":[]}
        """.trimIndent()
        parser.append(raw, { k, v -> cards.add(k to v) }, { k, p -> partials.add(k to p) })

        assertEquals(listOf("recommended" to "主推", "tones.playful" to "接梗"), cards)
        assertTrue(partials.all { it.first == "recommended" || it.first == "tones.playful" })

        val parserEmptyTrailing = IncrementalJsonCandidates(PromptComposer.REPLY_TONE_LABELS.keys)
        val trailingCards = mutableListOf<Pair<String, String>>()
        val trailingRaw = """
            {"recommended":"a","tones":{"bad_boy":"b","playful":"c","warm":"d","calm":"e"},"social_moves":{"courtesy":"f","share_self":"g"},"escalation":{"flirt":"h","invite":"i","boundary":"j","pull_back":"k"},"directions":{"follow":"l","expand":"m","express":"n","pivot":"o"},"image_summaries":[]}
        """.trimIndent()
        parserEmptyTrailing.append(trailingRaw, { k, v -> trailingCards.add(k to v) })
        assertEquals(15, trailingCards.size)
    }

    @Test
    fun `trailing image_summaries with unpaired brackets braces escapes fences and emoji never finishes early`() = runTest {
        val trailingRaw = """
            {
              "recommended": "终于解放了😂",
              "tones": {"bad_boy": "这么拼", "playful": "渡劫成功", "warm": "辛苦啦", "calm": "早点歇"},
              "social_moves": {"courtesy": "赶紧吃晚饭", "share_self": "我昨天也加班"},
              "escalation": {"flirt": "周末补偿我", "invite": "周末吃火锅？", "boundary": "先顾好身体", "pull_back": "先忙吧晚点聊"},
              "directions": {"follow": "吃的啥", "expand": "项目上线了吗", "express": "真佩服你", "pivot": "对了周末看展吗"},
              "image_summaries": [
                "对方：}",
                "对方：]",
                "对方：[捂脸\n我：哈哈哈😂\n对方：{别笑}",
                "聊天含\"引号\"和```代码块```与\\路径\\",
                "结尾转义引号\""
              ]
            }
        """.trimIndent()

        for (step in listOf(1, 3)) {
            val parser = IncrementalJsonCandidates(PromptComposer.REPLY_TONE_LABELS.keys)
            val cards = mutableListOf<Pair<String, String>>()
            val partials = mutableListOf<Pair<String, String>>()

            trailingRaw.chunked(step).forEach { chunk ->
                parser.append(
                    chunk = chunk,
                    onCandidate = { key, value -> cards.add(key to value) },
                    onPartial = { key, partial -> partials.add(key to partial) }
                )
            }

            assertEquals("chunk size $step", PromptComposer.REPLY_TONE_LABELS.keys.toList(), cards.map { it.first })
            assertEquals("终于解放了😂", cards.first().second)
            assertEquals("对了周末看展吗", cards.last().second)
            assertTrue(partials.all { it.first in PromptComposer.REPLY_TONE_LABELS.keys })
        }
    }

    @Test
    fun `mid-object image_summaries with unpaired closing braces and brackets preserves later candidates`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended", "tones.playful", "tones.warm"))
        val cards = mutableListOf<Pair<String, String>>()
        val partials = mutableListOf<Pair<String, String>>()
        val raw = """
            {
              "image_summaries": [
                "对方：}",
                "对方：]",
                "对方：[捂脸\n我：{笑死] \"引号\" \\",
                "我：```kotlin\nval x = \"}\" \n```😂"
              ],
              "recommended": "主推回复👍",
              "tones": {"playful": "接梗", "warm": "暖心"}
            }
        """.trimIndent()

        raw.chunked(1).forEach { chunk ->
            parser.append(
                chunk = chunk,
                onCandidate = { key, value -> cards.add(key to value) },
                onPartial = { key, partial -> partials.add(key to partial) }
            )
        }

        assertEquals(
            listOf("recommended" to "主推回复👍", "tones.playful" to "接梗", "tones.warm" to "暖心"),
            cards
        )
        assertTrue(partials.all { it.first != "recommended" || !it.second.contains("捂脸") })
        assertTrue(partials.none { it.second.contains("捂脸") || it.second.contains("笑死") })
    }

    @Test
    fun `skipped object and null image_summaries with unpaired brackets and braces keep subsequent fields intact`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended", "tones.playful"))
        val cards = mutableListOf<Pair<String, String>>()
        val raw = """
            {
              "image_summaries": {"dialogue": "对方：}\n我：[捂脸] {\"k\":1} ```code``` 😂"},
              "recommended": "对象形式也没问题",
              "extra_skipped": {"note": "对方：}}]]"},
              "tones": {"playful": "继续聊"}
            }
        """.trimIndent()

        raw.chunked(2).forEach { chunk ->
            parser.append(
                chunk = chunk,
                onCandidate = { key, value -> cards.add(key to value) }
            )
        }

        assertEquals(
            listOf("recommended" to "对象形式也没问题", "tones.playful" to "继续聊"),
            cards
        )

        val nullParser = IncrementalJsonCandidates(setOf("recommended", "tones.playful"))
        val nullCards = mutableListOf<Pair<String, String>>()
        val nullRaw = """{"image_summaries": null, "recommended": "空摘要", "tones": {"playful": "接上"}}"""
        nullRaw.chunked(1).forEach { chunk ->
            nullParser.append(
                chunk = chunk,
                onCandidate = { key, value -> nullCards.add(key to value) }
            )
        }
        assertEquals(listOf("recommended" to "空摘要", "tones.playful" to "接上"), nullCards)
    }

    @Test
    fun `tracked candidates with triple backticks unpaired brackets multiline escapes and emoji stream accurately`() = runTest {
        val parser = IncrementalJsonCandidates(setOf("recommended", "tones.playful"))
        val cards = mutableListOf<Pair<String, String>>()
        val partials = mutableListOf<Pair<String, String>>()
        val raw =
            """{"recommended":"看看这段：```json\n{\"a\":1}\n```\n对方：[捂脸😂","tones":{"playful":"哈哈\uD83D\uDE02\n未闭合{和\\""}}"""

        raw.chunked(2).forEach { chunk ->
            parser.append(
                chunk = chunk,
                onCandidate = { key, value -> cards.add(key to value) },
                onPartial = { key, partial -> partials.add(key to partial) }
            )
        }

        val expectedRecommended = "看看这段：```json\n{\"a\":1}\n```\n对方：[捂脸😂"
        val expectedPlayful = "哈哈😂\n未闭合{和\\"
        assertEquals(
            listOf("recommended" to expectedRecommended, "tones.playful" to expectedPlayful),
            cards
        )
        for ((index, entry) in partials.withIndex()) {
            val prev = partials.take(index).lastOrNull { it.first == entry.first }?.second.orEmpty()
            assertTrue(entry.second.length >= prev.length && entry.second.startsWith(prev))
        }
        assertEquals(expectedRecommended, partials.last { it.first == "recommended" }.second)
        assertEquals(expectedPlayful, partials.last { it.first == "tones.playful" }.second)
    }
}
