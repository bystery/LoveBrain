package com.lovebrain.app.model

import com.lovebrain.app.AppConfig

/**
 * 归并供应商返回的 `finish_reason`（忽略大小写与常见别名），流式与非流式共用。
 *
 * - `"max_tokens"` → `"length"`
 * - `"safety"` / `"sensitive"` / `"recitation"` → `"content_filter"`
 * - 其他非空白值归并为小写，空白或 `null` 返回 `null`
 */
fun normalizeFinishReason(raw: String?): String? {
    val normalized = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return when (normalized) {
        "max_tokens" -> "length"
        "safety", "sensitive", "recitation" -> "content_filter"
        else -> normalized
    }
}

/**
 * 非流式生成的完整结果——content + finish_reason + 错误信息。
 *
 * [finishReason] 遵循 OpenAI 兼容规范：
 * - "stop"：模型自然结束
 * - "length"：达到 max_tokens 导致截断
 * - "content_filter"：安全过滤
 * - null：未返回或请求失败
 *
 * [error] 非 null 表示网络/解析异常（此时 content 为空）。
 */
data class RawGenerationResult(
    val content: String,
    val finishReason: String?,
    val error: Exception? = null,
    val usage: StreamUsage? = null
) {
    /** 是否因达到 token 上限而截断 */
    val isTruncatedByTokenLimit: Boolean get() = "length" == normalizeFinishReason(finishReason)

    /** 是否因安全过滤截断 */
    val isContentFiltered: Boolean get() = "content_filter" == normalizeFinishReason(finishReason)

    /** 请求是否成功（有内容且无错误） */
    val isSuccess: Boolean get() = error == null && content.isNotBlank()
}

/**
 * 请求级不可变配置快照。
 *
 * 一次 API 请求从出生到结束的固定身份：ticket / apiKey / baseUrl / model，
 * 再加上这一张工单的等待预算 [generateTimeoutMs]。
 * 请求开始时一次性冻结，后续 build body / build URL / Authorization / retry / usage 计费
 * 全部只使用此快照，用户之后切工单不影响已启动的请求。
 *
 * @property generateTimeoutMs 生成总超时（毫秒），由 `ProviderConfigResolver` 从工单档位
 *             （[com.lovebrain.app.GenerationTimeoutTier]，有界白名单）换算而来，
 *             各生成链路共用同一份等待预算。只放开读超时；连接与写超时仍使用
 *             [AppConfig] 固定值，联系不上服务器时快速失败。
 */
data class ProviderRequestConfig(
    val ticketId: String,
    val apiKey: String,
    val baseUrl: String,
    val model: String,
    val generateTimeoutMs: Long = AppConfig.GENERATE_TIMEOUT_MS,
    val providerName: String? = null
) {
    /**
     * 这一档对应的流式（SSE）读超时，单位秒——`CancellableHttpTransport.streamClient` 吃它。
     *
     * 为什么总超时放开了、读超时也必须跟着走：OkHttp 的读超时是"**两个 token 之间**最多等多久"，
     * 停在 120 秒的话，档位给到 180/300 也只是纸面值——慢服务只要有一次超过 120 秒没吐字就被掐断。
     *
     * 取 `maxOf` 而不是直接等于档位：**读超时不因为选了小档位而比历史值更短**。
     * 档位管的是"这一轮总共愿意等多久"（总超时），不该反过来把一次正常停顿判成故障。
     */
    val streamReadTimeoutSec: Long
        get() = maxOf(AppConfig.STREAM_READ_TIMEOUT_SEC, generateTimeoutMs / 1000)
}

/**
 * 内联图片附件（纯数据，零 Android 依赖），用于向多模态模型直传 base64 图片。
 * 严禁将 [base64Data] 写入任何日志。
 */
data class InlineImageAttachment(
    val mimeType: String = "image/jpeg",
    val base64Data: String
)
