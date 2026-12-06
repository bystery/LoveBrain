package com.lovebrain.app.data

import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地址准入的脏数据拦截：拦的是"Key 误填进地址栏"这件事本身，不是 `sk-` 这个子串。
 *
 * 旧实现用 `contains("sk-")` 全串匹配，把 `https://ask-ai.example.com/v1` 这类合法域名一并杀掉——
 * 用户填对了地址却被提示"Key 误填"，而且读不出来到底是哪里错。
 */
class ProviderConfigResolverTest {

    private val resolver = ProviderConfigResolver(mockk<SecurePrefs>(relaxed = true))

    @Test
    fun `a legal url containing sk- as a substring is accepted`() {
        // 域名、路径里出现 sk- 都不是 Key：ask- / kiosk- / desk- / task- 都是常见英文片段
        listOf(
            "https://ask-ai.example.com/v1",
            "https://kiosk-api.example.com/v1",
            "https://desk-gateway.example.com/v1",
            "https://api.example.com/task-router/v1/chat/completions",
            "https://api.example.com/v1?route=risk-balanced"
        ).forEach { url ->
            assertEquals("合法地址不得因含 sk- 子串被误杀：$url", url, resolver.normalizeBaseUrl(url))
        }
    }

    @Test
    fun `an api key pasted into the address bar is still rejected`() {
        // Key 粘在最前面：不以 http(s):// 开头，被协议检查拦下
        listOf(
            "sk-abcdefghijklmnopqrstuvwxyz0123456789",
            "sk-proj-abcdefghijklmnopqrstuvwxyz",
            "0123456789abcdefghijklmnopqrstuvwxyz"
        ).forEach { raw ->
            val e = assertThrows("裸 Key 必须被拒：$raw", IllegalArgumentException::class.java) {
                resolver.normalizeBaseUrl(raw)
            }
            assertTrue("实到：${e.message}", e.message!!.contains("http://"))
        }
        // Key 粘在合法地址后面：串里夹着空白，按"误填"拦下
        listOf(
            "https://api.example.com/v1 sk-abcdefghijklmnopqrstuvwxyz",
            "https://api.example.com/v1\tsk-abcdefghijklmnopqrstuvwxyz"
        ).forEach { raw ->
            val e = assertThrows("地址后面粘了 Key 必须被拒：$raw", IllegalArgumentException::class.java) {
                resolver.normalizeBaseUrl(raw)
            }
            assertEquals("检测到 API Key 误填入地址栏，请检查", e.message)
        }
    }

    @Test
    fun `surrounding whitespace and a trailing slash are trimmed before the checks`() {
        // 首尾空白是 trim 掉的，不算"夹着空白"；尾斜杠也去掉
        assertEquals("https://api.example.com/v1", resolver.normalizeBaseUrl("  https://api.example.com/v1/  "))
    }
}
