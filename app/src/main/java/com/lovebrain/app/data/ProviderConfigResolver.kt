package com.lovebrain.app.data

import com.lovebrain.app.GenerationTimeoutTier
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderTicket

/**
 * 「一张工单怎样变成一个请求的身份」的唯一所有者。
 *
 * 变化理由只有这一条：凭据与模型来自哪里、什么样的工单算配置完整、
 * 用户填的地址什么形态才允许发出去。请求怎么发、回来怎么算钱都不在这里。
 *
 * 关键约束：开头一次性读取 `securePrefs.activeTicketId`，
 * 后续全部围绕这个固定 ID 取值；ticket 和 apiKey 必须来自同一个 ticketId，
 * 禁止分两次读取 activeTicketId。
 */
internal class ProviderConfigResolver(private val securePrefs: SecurePrefs) {

    /** 所有工单列表 */
    fun allTickets(): List<ProviderTicket> = securePrefs.getWorkerTickets()

    /** 激活工单：供调用方在配置不完整时区分到底缺了什么 */
    fun activeTicket(): ProviderTicket? {
        val ticketId = securePrefs.activeTicketId ?: return null
        return allTickets().find { it.id == ticketId }
    }

    /**
     * 标准化 Base URL（脏数据拦截；不补全任何路径——填什么用什么）。
     *
     * "Key 误填进地址栏"只拦两种形态：整串不以 http(s):// 开头（Key 被粘在最前面），
     * 或者串里夹着空白（Key 被粘在地址后面）。合法 URL 内部出现 `sk-` 子串不算——
     * `https://ask-ai.example.com/v1` 这类域名按子串匹配会被误杀。
     */
    fun normalizeBaseUrl(raw: String): String = normalizeBaseUrlForStorage(raw)

    companion object {
        fun normalizeBaseUrlForStorage(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            // 脏数据拦截
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://"))
                throw IllegalArgumentException("地址必须以 http:// 或 https:// 开头")
            if (trimmed.any { it.isWhitespace() })
                throw IllegalArgumentException("检测到 API Key 误填入地址栏，请检查")
            val parsed = try {
                java.net.URI(trimmed)
            } catch (_: Exception) {
                throw IllegalArgumentException("接口地址格式不正确，请检查后重试")
            }
            if (parsed.host.isNullOrBlank()) {
                throw IllegalArgumentException("接口地址缺少有效域名，请检查后重试")
            }
            // http:// 仅放行 loopback 主机，对外强制 https（扼制点：生成/测试连接/保存三出口唯一必经）
            HttpsTrustGuard.enforce(trimmed)
            return trimmed
        }
    }

    /**
     * 一次性解析当前激活工单为不可变请求配置快照。
     * 返回 null = 配置不完整（调用方负责发 ProviderMissing）。
     * 返回后整次请求只使用此快照，不再读工单表与 Key。
     * [normalizeBaseUrl]（含 HttpsTrustGuard）在此完成，地址不合法时抛 IllegalArgumentException。
     */
    fun resolveActive(): ProviderRequestConfig? {
        val ticketId = securePrefs.activeTicketId ?: return null
        return resolveFor(ticketId)
    }

    /**
     * 按指定 ticketId 解析请求配置。
     *
     * 生成请求在 GenerationInput 里冻结了 ticketId，必须按那个 ticketId 取配置，
     * 不能在准备阶段之后再回读 activeTicketId——否则用户中途切供应商配置，
     * 本轮就会用一套从未被冻结、也从未被校验过的配置发出去。
     */
    fun resolveFor(ticketId: String): ProviderRequestConfig? {
        if (ticketId.isBlank()) return null

        val ticket = allTickets().firstOrNull { it.id == ticketId } ?: return null
        if (ticket.id.isBlank() || ticket.baseUrl.isBlank() || ticket.model.isBlank()) return null

        val apiKey = securePrefs.getWorkerApiKey(ticketId)?.takeIf { it.isNotBlank() } ?: return null

        // normalizeBaseUrl 包含脏数据拦截 + HttpsTrustGuard.enforce
        val baseUrl = normalizeBaseUrl(ticket.baseUrl)
        return ProviderRequestConfig(
            ticketId = ticketId,
            apiKey = apiKey,
            baseUrl = baseUrl,
            model = ticket.model,
            // 供应商配置的超时档位过一遍白名单再冻结成毫秒：老数据（null）与任何非档位值都落回默认档，
            // 这条回落只住在这里（[GenerationTimeoutTier.fromSecondsOrDefault]），不在消费侧各写一遍。
            generateTimeoutMs = GenerationTimeoutTier.fromSecondsOrDefault(ticket.generateTimeoutSec).millis,
            providerName = ticket.name.takeIf { it.isNotBlank() }
        )
    }

    /** 诊断指定供应商配置快照为何无法解析（仅返回非敏感原因标签，不含密钥、地址原文或聊天正文）。 */
    fun diagnoseMissingConfig(ticketId: String): String {
        if (ticketId.isBlank()) return "missing_ticket"
        val ticket = allTickets().firstOrNull { it.id == ticketId } ?: return "missing_ticket"
        return when {
            ticket.id.isBlank() -> "invalid_ticket_id"
            ticket.baseUrl.isBlank() -> "missing_base_url"
            ticket.model.isBlank() -> "missing_model"
            securePrefs.getWorkerApiKey(ticketId).isNullOrBlank() -> "missing_key"
            else -> "invalid_config"
        }
    }

    /** 诊断当前激活供应商配置为何无法解析（仅返回非敏感原因标签）。 */
    fun diagnoseMissingActiveConfig(): String {
        val ticketId = securePrefs.activeTicketId ?: return "missing_ticket"
        return diagnoseMissingConfig(ticketId)
    }
}

/**
 * 网络信任闸门：http:// 仅放行 loopback 主机，其余主机强制 https://，
 * 避免 Bearer Key 与聊天上下文被明文嗅探。
 * 纯判定、不依赖 Android 运行时，由 HttpsTrustGuardTest 直测。
 *
 * 只处理以 http:// 开头的地址；其余形态不在本闸门职责
 * （由 [ProviderConfigResolver.normalizeBaseUrl] 既有脏数据拦截负责）。
 */
internal object HttpsTrustGuard {

    /** loopback 主机白名单（小写化比对）；保本地 LLM（Ollama/LM Studio 默认 http://127.0.0.1）正当场景 */
    private val LOOPBACK_HOSTS = setOf("127.0.0.1", "::1", "localhost")

    /**
     * 违规抛 IllegalArgumentException（固定文案，不拼用户输入）；合规则直接返回。
     * host 用 java.net.URI 解析（IPv6 字面量的方括号显式剥离后比对）；解析失败 = 按违规拦截（宁可拒发不可放行）。
     */
    fun enforce(rawBaseUrl: String) {
        val trimmed = rawBaseUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://")) return
        var host = runCatching { java.net.URI(trimmed).host }.getOrNull()?.lowercase()
            ?: throw IllegalArgumentException("地址格式不正确，请检查后重试")
        // JDK URI.getHost() 对 IPv6 字面量保留方括号（[::1]），显式剥离后比对（::1 在豁免名单）
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length - 1)
        }
        if (host !in LOOPBACK_HOSTS) {
            throw IllegalArgumentException(
                "http:// 地址仅限本机（127.0.0.1/::1/localhost）；对外地址请使用 https://，避免 API Key 明文传输"
            )
        }
    }
}
