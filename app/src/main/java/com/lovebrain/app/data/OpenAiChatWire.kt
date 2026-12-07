package com.lovebrain.app.data

import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.util.L
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OpenAI 兼容协议的读写，全仓唯一一份：
 * 请求体里该出现哪些字段（含 thinking 参数族的降级形状）、一条 SSE 帧怎么读成
 * 内容增量与 usage、一个最小探测体长什么样，以及供应商回回来的错误词汇怎么翻成
 * typed [ProviderFailure]。
 *
 * 变化理由只有这一条：对面那套协议的字段名、帧格式或错误措辞变了，才动这里。
 * 「什么时候发出去/协程取消了怎么办」在 `CancellableHttpTransport`，
 * 「一次请求的身份从哪来」在 `ProviderConfigResolver`。
 */
internal object OpenAiChatWire {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /** 一条 SSE data 帧前缀 */
    val SSE_DATA_PREFIX = "data: "

    /** 流结束标记 */
    const val SSE_DONE = "[DONE]"

    /** thinking 参数 wire shape 降级候选列表（高推理档位，末位兜底不传参数） */
    private val THINKING_WIRE_SHAPES = listOf(
        "reasoning_effort",     // 0: OpenAI / Gemini / OpenRouter / vLLM 标准
        "thinking.type+effort", // 1: Volcano / Ark 及混合网关
        "thinking.type",        // 2: DeepSeek / Zhipu
        "enable_thinking",      // 3: Qwen / DashScope
        "none"                  // 4: 兜底不传（兼容拒收 thinking 参数的旧模型）
    )

    /**
     * 一条帧的解析结果。
     * [content] 为该帧的文本增量（没有则 null）；
     * [usageRoot] 非 null 表示这条帧带 usage，需要按整颗 chunk 入账——
     * 计费口径要求把「带 usage 的那条 chunk」整颗传给入账方。
     */
    class SseFrame(val content: String?, val usageRoot: JsonObject?)

    /**
     * 用冻结的 [config] 构建请求体，禁止再读取实时工单。
     *
     * 任务级思考模式控制：
     * - [enableThinking] 为 false（01_reply / 02_share）：不发送任何 thinking 族字段（通用 OpenAI
     *   兼容供应商对私有禁用字段会直接 400 拒收，直出场景也不需要思考推理）；
     * - [enableThinking] 为 true（03_guide / 04_bg_facts / 05_bg_profile）：按 [thinkingShapeIndex]
     *   依次尝试跨厂商 HIGH 档思考参数，被拒收时由调用方降级到下一种 shape。
     */
    fun buildRequestBody(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        stream: Boolean,
        enableThinking: Boolean = false,
        thinkingShapeIndex: Int = 0
    ): String {
        val body = buildJsonObject {
            put("model", config.model)
            put("temperature", temperature)
            if (stream) {
                put("stream", true)
                putJsonObject("stream_options") { put("include_usage", true) }
            }
            if (enableThinking) {
                when (THINKING_WIRE_SHAPES.getOrNull(thinkingShapeIndex)) {
                    "reasoning_effort" -> put("reasoning_effort", "high")
                    "thinking.type+effort" -> {
                        putJsonObject("thinking") {
                            put("type", "enabled")
                            put("reasoning_effort", "high")
                        }
                    }
                    "thinking.type" -> {
                        putJsonObject("thinking") {
                            put("type", "enabled")
                        }
                    }
                    "enable_thinking" -> put("enable_thinking", true)
                    // "none"：不发送任何 thinking 族参数
                }
            }
            putJsonObject("response_format") { put("type", "text") }
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
        }
        return body.toString()
    }

    /**
     * 当前 wire shape 被供应商拒收后的下一种；已没有下一种则返回 null——
     * 连「不带参数」都被拒，说明问题不在 thinking 参数上，降级链到此为止。
     */
    fun nextThinkingShape(current: Int): Int? =
        (current + 1).takeIf { it in 0 until THINKING_WIRE_SHAPES.size }

    /**
     * 一次失败之后该不该换 wire shape 重发——流式与非流式两条链共用的唯一判据。
     *
     * 只有开启思考模式（[enableThinking] == true）才存在换一种 thinking 参数重试的语义；
     * 未开启思考时请求体不含任何 thinking 族字段，重发同一载荷只会重复消耗限流额度。
     *
     * @param enableThinking 本次任务是否要求思考模式
     * @param rejected 供应商是否明确拒收了 thinking 族参数
     * @param currentShape 这一轮用的 wire shape 下标
     */
    fun shouldRetryNextShape(enableThinking: Boolean, rejected: Boolean, currentShape: Int): Int? =
        if (!enableThinking || !rejected) null else nextThinkingShape(currentShape)

    /**
     * 使用冻结的 [config] 构建请求，禁止再读取实时工单。
     * URL 来自 config.baseUrl（已在配置解析阶段 normalize），Authorization 来自 config.apiKey。
     */
    fun buildRequest(config: ProviderRequestConfig, body: String): Request =
        buildBearerRequest(config.baseUrl, config.apiKey, body)

    /**
     * 一个 Bearer 鉴权的 POST JSON 请求。
     * 连接探测走这条（那次还没有 config 快照），正式生成走 [buildRequest]。
     */
    fun buildBearerRequest(url: String, apiKey: String, body: String): Request =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

    /**
     * 连通性探测用的极小请求体：一句 "hi"、8 个 token 上限。
     * 永不带 thinking 族参数——测连不该被厂商私有字段误杀，正式请求降不降级由生成链路自己负责。
     */
    fun minimalProbeBody(model: String): String = buildJsonObject {
        put("model", model)
        put("temperature", 0.0)
        put("max_tokens", 8)
        put("messages", buildJsonArray {
            add(buildJsonObject {
                put("role", "user")
                put("content", "hi")
            })
        })
    }.toString()

    /**
     * SSE 的一行里取出 data 载荷：空行、非 `data: ` 行都返回 null（调用方跳过本行）。
     * 返回 "[DONE]" 表示流结束，由调用方负责收尾。
     */
    fun sseDataPayload(line: String): String? {
        if (line.isBlank()) return null
        if (!line.startsWith(SSE_DATA_PREFIX)) return null
        return line.removePrefix(SSE_DATA_PREFIX).trim()
    }

    /**
     * 解析一条 data 载荷：文本增量 + 是否带 usage。
     * 载荷不是合法 JSON 或缺少有效 `choices`（非 usage 尾帧）时抛出异常，由流式循环记录并跳过坏帧。
     *
     * 带 usage 的尾帧 `choices` 常为空数组或缺失，此时保留整颗 chunk 以便入账。
     */
    fun parseChunk(payload: String): SseFrame {
        val chunk = json.parseToJsonElement(payload).jsonObject
        val usageElement = chunk["usage"]
        val usageRoot = if (usageElement != null && usageElement !is JsonNull) chunk else null
        val choicesElement = chunk["choices"]?.takeIf { it !is JsonNull }?.jsonArray
        val firstChoice = choicesElement?.firstOrNull()?.takeIf { it !is JsonNull }?.jsonObject
        if (firstChoice == null) {
            if (usageRoot != null) {
                return SseFrame(content = null, usageRoot = usageRoot)
            }
            throw IllegalStateException("SSE chunk missing choices")
        }
        val contentElement = firstChoice["delta"]
            ?.takeIf { it !is JsonNull }?.jsonObject
            ?.get("content")
        // JsonNull.content 返回字符串 "null"，必须排除
        val content = if (contentElement == null || contentElement is JsonNull) {
            null
        } else {
            contentElement.jsonPrimitive.content
        }
        return SseFrame(content = content, usageRoot = usageRoot)
    }

    /**
     * 全仓唯一的错误分类出口：把供应商/网络的原始响应读成一个 typed [ProviderFailure]。
     *
     * 供应商的英文词汇只在这里被解释一次；下游按 kind 决定控制流、按 message 展示，
     * 不再从字符串前缀或异常 message 反推类型。
     * 英文原文保留在 logcat（L.w）供排查，不作为 UI 输入。
     */
    internal fun classifyApiError(raw: String, code: Int = 0): ProviderFailure {
        val s = raw.lowercase()
        L.w("provider error classified: code=$code rawLen=${raw.length}")
        // 参数不支持族 → 允许换一种 thinking wire shape 再试（是否真的可换由调用方决定）
        if (s.contains("unknown parameter") ||
            s.contains("unsupported") ||
            s.contains("invalid field")) {
            val field = when {
                s.contains("thinking") -> "thinking"
                s.contains("reasoning_effort") -> "reasoning_effort"
                s.contains("enable_thinking") -> "enable_thinking"
                else -> null
            }
            return ProviderFailure(
                kind = ReplyFailureKind.ParamUnsupported,
                thinkingParamRejected = true,
                rejectedParameter = field
            )
        }
        // 400 且 body 提到 thinking 族：同为参数不支持，但换参数已无意义
        if (code == 400 &&
            (s.contains("thinking") || s.contains("reasoning_effort") || s.contains("enable_thinking"))) {
            return ProviderFailure(
                ReplyFailureKind.ParamUnsupported,
                "模型不支持思考模式参数，请切换直出模式后重试"
            )
        }
        val kind = when {
            s.contains("insufficient balance") || s.contains("insufficient_balance") || code == 402 ->
                ReplyFailureKind.InsufficientBalance
            s.contains("invalid api key") || s.contains("authentication credentials") ||
                code == 401 || code == 403 -> ReplyFailureKind.Auth
            s.contains("rate limit") || s.contains("too many requests") ||
                s.contains("max concurrency") || code == 429 -> ReplyFailureKind.RateLimited
            s.contains("content_filter") || s.contains("content filter") || s.contains("sensitive") ->
                ReplyFailureKind.ContentFiltered
            s.contains("context_length") || s.contains("context length") ||
                s.contains("too long") || s.contains("max_tokens") -> ReplyFailureKind.ContextTooLong
            s.contains("server is busy") || s.contains("overloaded") ||
                s.contains("server_error") || code == 503 -> ReplyFailureKind.ServerBusy
            s.contains("timeout") || s.contains("timed out") -> ReplyFailureKind.Timeout
            s.contains("unable to resolve host") || s.contains("failed to connect") ||
                s.contains("network is unreachable") -> ReplyFailureKind.Network
            code == 502 -> ReplyFailureKind.ServerBusy
            code in 500..599 -> ReplyFailureKind.ServerBusy
            else -> ReplyFailureKind.Unknown(raw.take(200))
        }
        // 502 / 其它 5xx 保留原有更具体的话术，其余用 kind 的固定文案
        val message = when {
            code == 502 && kind == ReplyFailureKind.ServerBusy -> "网关错误，稍后再试"
            code in 500..599 && kind == ReplyFailureKind.ServerBusy &&
                !s.contains("server is busy") && !s.contains("overloaded") &&
                !s.contains("server_error") && code != 503 -> "服务暂时开小差，稍后再试"
            else -> kind.userMessage
        }
        return ProviderFailure(kind, message)
    }
}
