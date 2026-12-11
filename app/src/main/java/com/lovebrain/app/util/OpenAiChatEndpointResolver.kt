package com.lovebrain.app.util

/**
 * 「用户填的接口地址」到「实际 POST 的 chat/completions 端点」的唯一收敛规则。
 *
 * 变化理由只有这一条：主流 OpenAI 兼容供应商的路径约定变了，才动这里。
 *
 * 保存、测连与新建默认值共用同一收敛规则，确保未先测连直接保存的 `/v1` 地址也能在生成时正确请求到 `/chat/completions`，避免 404。
 *
 * 规则（输入应为已 trim 的合法 http(s) 地址）：
 * 1. 已以 /chat/completions 结尾 → 原样；
 * 2. 已含版本路径（如 /api/v3、/paas/v4、/v1beta/openai）→ 只补 /chat/completions；
 * 3. 无版本路径 → 补 /v1/chat/completions。
 */
object OpenAiChatEndpointResolver {

    private const val CHAT_COMPLETIONS = "/chat/completions"
    private val versionPath = Regex("/v[0-9]+(?:(?:alpha|beta)[0-9]*)?(?:/openai)?$", RegexOption.IGNORE_CASE)

    /** 确定性收敛后的完整端点；输入为空白时返回空串，由调用方的非空校验报错。 */
    fun resolve(rawInput: String): String {
        val input = rawInput.trim()
        val tailStart = input.indexOfAny(charArrayOf('?', '#')).takeIf { it >= 0 } ?: input.length
        val base = input.substring(0, tailStart).trimEnd('/')
        val tail = input.substring(tailStart)
        // 空输入不得拼出一个看似可用的相对路径：调用方靠空串触发"地址未填"的校验
        if (base.isEmpty()) return ""
        if (base.endsWith(CHAT_COMPLETIONS, ignoreCase = true)) return base + tail
        val path = runCatching { java.net.URI(base).path.orEmpty() }.getOrDefault("")
        val version = if (versionPath.containsMatchIn(path)) "" else "/v1"
        return base + version + CHAT_COMPLETIONS + tail
    }
}
