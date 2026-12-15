package com.lovebrain.app.util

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
}
