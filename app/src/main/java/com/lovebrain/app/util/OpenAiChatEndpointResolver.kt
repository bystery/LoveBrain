package com.lovebrain.app.util

/**
 * 「用户填的接口地址」到「实际 POST 的 chat/completions 端点」的唯一收敛规则。
 *
 * 变化理由只有这一条：主流 OpenAI 兼容供应商的路径约定变了，才动这里。
 *
 * 根因背景：v1.5 重构时「测连成功把 resolvedUrl 写回工单」是地址被修好的唯一时机，
 * 直接保存的 `/v1` 地址原样落盘，正式生成只做 trim 不补路径，于是整条生成链路 404。
 * 现在保存、测连、新建默认值三处走同一条规则：测通的那个地址，就是保存后生成要 POST 的地址。
 *
 * 规则（输入应为已 trim 的合法 http(s) 地址）：
 * 1. 已以 /chat/completions 结尾 → 原样；
 * 2. 路径以 /v1 结尾（/v1、/api/v1、/xxx/v1）→ 只补 /chat/completions；
 * 3. 根地址或其它路径 → 补 /v1/chat/completions。
 */
object OpenAiChatEndpointResolver {

    private const val CHAT_COMPLETIONS = "/chat/completions"

    /** 确定性收敛后的完整端点；输入为空白时返回空串，由调用方的非空校验报错。 */
    fun resolve(rawInput: String): String {
        val base = rawInput.trim().trimEnd('/')
        // 空输入不得拼出一个看似可用的相对路径：调用方靠空串触发"地址未填"的校验
        if (base.isEmpty()) return ""
        if (base.endsWith(CHAT_COMPLETIONS, ignoreCase = true)) return base
        val path = runCatching { java.net.URI(base).path.orEmpty() }.getOrDefault("")
        return if (path.endsWith("/v1", ignoreCase = true)) {
            base + CHAT_COMPLETIONS
        } else {
            base + "/v1" + CHAT_COMPLETIONS
        }
    }
}
