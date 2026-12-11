package com.lovebrain.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * OpenAiChatEndpointResolver 收敛规则测试。
 *
 * 这是「保存的地址 = 测连的地址 = 生成 POST 的地址」三处同一口径的唯一规则所有者。
 * Why 旧用例锁定的是「根地址猜 3 个候选」：那套设计让直接保存的 `/v1` 短地址原样落盘，
 * 整条生成链路 404，只有退回列表测连一次才能把地址修好。现在地址在落盘前确定性收敛。
 */
class OpenAiChatEndpointResolverTest {

    // ═══ 已含 /chat/completions → 原样 ═══

    @Test
    fun full_endpoint_is_kept_as_is() {
        assertEquals("https://xxx.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://xxx.com/v1/chat/completions"))
    }

    @Test
    fun full_endpoint_drops_trailing_slash() {
        assertEquals("https://xxx.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://xxx.com/v1/chat/completions/"))
    }

    // ═══ /v1 / /api/v1 / /xxx/v1 结尾 → 只补 /chat/completions ═══

    @Test
    fun v1_suffix_appends_only_chat_completions() {
        assertEquals("https://api.openai.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://api.openai.com/v1"))
    }

    @Test
    fun deepseek_v1_suffix_appends_only_chat_completions() {
        // 审计点名的断链现场：新建默认值就是这个形态，过去原样落盘后整条链路 404
        assertEquals("https://api.deepseek.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://api.deepseek.com/v1"))
    }

    @Test
    fun api_v1_suffix_appends_only_chat_completions() {
        assertEquals("https://openrouter.ai/api/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://openrouter.ai/api/v1"))
    }

    @Test
    fun custom_v1_suffix_appends_only_chat_completions() {
        assertEquals("https://xxx.com/openai/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://xxx.com/openai/v1"))
    }

    @Test
    fun v1_suffix_is_case_insensitive() {
        assertEquals("https://xxx.com/V1/chat/completions", OpenAiChatEndpointResolver.resolve("https://xxx.com/V1"))
    }

    @Test
    fun v1_suffix_with_trailing_slash_is_trimmed_first() {
        assertEquals("https://api.openai.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://api.openai.com/v1/"))
    }

    // ═══ 根地址 / 其它路径 → 补 /v1/chat/completions ═══

    @Test
    fun root_address_converges_to_v1_chat_completions() {
        assertEquals("https://api.deepseek.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://api.deepseek.com"))
    }

    @Test
    fun root_address_with_trailing_slash() {
        assertEquals("https://api.deepseek.com/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://api.deepseek.com/"))
    }

    @Test
    fun non_v1_path_converges_to_v1_chat_completions() {
        // 路径不以 /v1 结尾：按根地址规则补全，而不是在用户路径后面硬接
        assertEquals("https://xxx.com/openai/v1/chat/completions", OpenAiChatEndpointResolver.resolve("https://xxx.com/openai"))
    }

    @Test
    fun versioned_provider_paths_keep_their_own_version() {
        listOf("/api/v3", "/paas/v4", "/v1beta/openai").forEach { path ->
            val base = "https://provider.example$path"
            val endpoint = "$base/chat/completions"
            assertEquals(endpoint, OpenAiChatEndpointResolver.resolve("$base/"))
            assertEquals(endpoint, OpenAiChatEndpointResolver.resolve(endpoint))
        }
        val endpoint = "https://provider.example/v1beta/openai/chat/completions?api-version=preview"
        assertEquals(endpoint, OpenAiChatEndpointResolver.resolve("https://provider.example/v1beta/openai/?api-version=preview"))
        assertEquals(endpoint, OpenAiChatEndpointResolver.resolve(endpoint))
    }

    @Test
    fun localhost_root_converges_to_v1_chat_completions() {
        assertEquals("http://127.0.0.1:8080/v1/chat/completions", OpenAiChatEndpointResolver.resolve("http://127.0.0.1:8080"))
    }

    // ═══ 确定性：同一输入恒得同一输出，且结果幂等 ═══

    @Test
    fun surrounding_whitespace_is_trimmed() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiChatEndpointResolver.resolve("  https://api.openai.com/v1  ")
        )
    }

    @Test
    fun resolve_is_idempotent() {
        // 收敛结果再收敛一次不得变化：保存与测连各自收敛一遍也必须得到同一个地址
        listOf(
            "https://api.openai.com/v1",
            "https://openrouter.ai/api/v1",
            "https://api.deepseek.com",
            "https://xxx.com/v1/chat/completions"
        ).forEach { input ->
            val once = OpenAiChatEndpointResolver.resolve(input)
            assertEquals(once, OpenAiChatEndpointResolver.resolve(once))
        }
    }

    // ═══ 空输入 ═══

    @Test
    fun blank_input_yields_an_empty_string_instead_of_a_usable_looking_path() {
        // 空输入绝不能被收敛成一个看似可用的相对路径：调用方靠空串触发"地址未填"的校验
        assertEquals("", OpenAiChatEndpointResolver.resolve(""))
        assertEquals("", OpenAiChatEndpointResolver.resolve("   "))
        assertEquals("", OpenAiChatEndpointResolver.resolve("  ///  "))
        assertEquals("", OpenAiChatEndpointResolver.resolve("\n\t"))
    }
}
