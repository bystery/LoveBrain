package com.lovebrain.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IncrementalJsonCandidatesTest {
    @Test
    fun `split escape sequences and unknown nested objects never emit premature cards`() {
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
}
