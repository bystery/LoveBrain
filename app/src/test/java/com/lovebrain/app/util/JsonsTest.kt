package com.lovebrain.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Jsons.extractJsonObject 契约单测。
 * 验证：剥 ``` 包装 + 提取首个完整 {..} 块。
 */
class JsonsTest {

    @Test
    fun `plain json object returned as-is`() {
        val raw = """{"a":1,"b":"x"}"""
        assertEquals(raw, Jsons.extractJsonObject(raw))
    }

    @Test
    fun `json wrapped in bare markdown fence stripped`() {
        val raw = "```\n{\"a\":1}\n```"
        assertEquals("""{"a":1}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `json wrapped in json markdown fence stripped`() {
        val raw = "```json\n{\"a\":1}\n```"
        assertEquals("""{"a":1}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `leading prose before json is ignored`() {
        val raw = "好的，这是回复：\n```json\n{\"recommended\":\"嗨\"}\n```"
        assertEquals("""{"recommended":"嗨"}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `nested braces captured fully`() {
        val raw = """prefix {"outer":{"inner":"v"}} trailing"""
        assertEquals("""{"outer":{"inner":"v"}}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `braces inside a string literal do not close the object`() {
        val raw = """{"key": "val}ue", "n": 1} trailing"""
        assertEquals("""{"key": "val}ue", "n": 1}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `an escaped quote inside a string does not end the string`() {
        val raw = """{"key": "she said \"hi\" {ok}", "n": 1}"""
        assertEquals(raw, Jsons.extractJsonObject(raw))
    }

    @Test
    fun `no braces returns null`() {
        assertNull(Jsons.extractJsonObject("just text no json"))
    }

    @Test
    fun `only opening brace returns null`() {
        assertNull(Jsons.extractJsonObject("{ incomplete"))
    }

    @Test
    fun `empty string returns null`() {
        assertNull(Jsons.extractJsonObject(""))
    }

    @Test
    fun `blank string returns null`() {
        assertNull(Jsons.extractJsonObject("   \n  "))
    }

    @Test
    fun `a closing brace before any opening brace returns null`() {
        assertNull(Jsons.extractJsonObject("} text {"))
    }
}
