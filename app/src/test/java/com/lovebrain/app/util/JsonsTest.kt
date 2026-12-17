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

    @Test
    fun `json string value containing triple backtick fence is not truncated`() {
        val raw = """{"summary":"对方：```kotlin\nprintln(\"hi\")\n```","ok":true}"""
        assertEquals(raw, Jsons.extractJsonObject(raw))
    }

    @Test
    fun `outer json fence does not truncate inner triple backticks brackets multiline or emoji`() {
        val innerJson =
            """{"recommended":"哈哈😂","image_summaries":["对方：[捂脸\n我：```code```\n对方：}别笑{\"ok\":1}👍🏽","路径\\\\"]}"""
        val raw = "```json\n$innerJson\n```\n trailing"
        assertEquals(innerJson, Jsons.extractJsonObject(raw))
    }

    @Test
    fun `leading prose before uppercase json fence with inner triple backticks is handled`() {
        val inner = """{"summary":"含```代码块```与[未闭合括号\n和😂"}"""
        val raw = "这是解析结果：\n```JSON\n$inner\n```\n后续说明"
        assertEquals(inner, Jsons.extractJsonObject(raw))
    }

    @Test
    fun `unclosed outer fence still extracts complete json object`() {
        val raw = "```json\n{\"recommended\":\"好的😂\",\"extra\":\"[未闭合\"}"
        assertEquals("""{"recommended":"好的😂","extra":"[未闭合"}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `compact single line fence with inner triple backticks in string extracts full object`() {
        val raw = """```json{"a":"```inner```","b":"{未闭合"}```"""
        assertEquals("""{"a":"```inner```","b":"{未闭合"}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `leading fence line containing prose brace still extracts json object on next line`() {
        val raw = "```json {not json}\n{\"a\":1}\n```"
        assertEquals("""{"a":1}""", Jsons.extractJsonObject(raw))
    }

    @Test
    fun `truncated json inside outer fence with inner triple backticks returns null`() {
        val raw = "```json\n{\"summary\":\"```code```\",\"tail\":\"unterminated\"\n```"
        assertNull(Jsons.extractJsonObject(raw))
    }
}
