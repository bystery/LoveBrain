package com.lovebrain.app.data

import com.lovebrain.app.model.InlineImageAttachment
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

    /**
     * thinking 参数 wire shape 降级候选列表（严格单向推进，绝不重复已失败的形态）。
     * 0/1 是直出链：首选显式关闭思考——推理模型（Doubao/Qwen3/DeepSeek/Gemini 等）默认
     * 深思考会让首字干等 20-30s 并白烧思考 token；thinking 参数本身被拒收时降级为不带任何
     * thinking 族参数。2..5 是思考链：跨厂商 HIGH 档思考参数。
     */
    private val THINKING_WIRE_SHAPES = listOf(
        "thinking.disabled",    // 0: 直出首选——显式 thinking.type=disabled（Volcano/Ark/DeepSeek/Zhipu）
        "none",                 // 1: 直出兜底——不传任何 thinking 族参数（通用 OpenAI 兼容）
        "reasoning_effort",     // 2: OpenAI / Gemini / OpenRouter / vLLM 标准
        "thinking.type+effort", // 3: Volcano / Ark 及混合网关
        "thinking.type",        // 4: DeepSeek / Zhipu
        "enable_thinking"       // 5: Qwen / DashScope
    )

    /** 直出链首选形状：显式下发 thinking.type=disabled。 */
    internal val DIRECT_SHAPE_INDEX: Int = 0

    /** 直出兜底形状：不带任何 thinking 族参数。 */
    private val DIRECT_FALLBACK_INDEX: Int = 1

    /** 思考链起始形状。 */
    private val THINKING_SHAPE_START: Int = 2

    /**
     * 单次请求的思考形态：[enableThinking] 决定是否携带 thinking 族字段，[shapeIndex] 指定参数格式；
     * [escalatedFromDirect] 标记这条思考请求是直出被「强制要求思考」拒收后的升级重发——
     * 升级链用低延迟 reasoning_effort=low 保首字速度，任务本就要思考的链路保持 high。
     */
    data class ThinkingAttempt(
        val enableThinking: Boolean,
        val shapeIndex: Int,
        val escalatedFromDirect: Boolean = false
    )

    /** 根据任务初始偏好返回首次请求形态：开启思考从思考链起步，直出从显式 disabled 起步。 */
    fun initialThinkingAttempt(enableThinking: Boolean): ThinkingAttempt =
        if (enableThinking) ThinkingAttempt(enableThinking = true, shapeIndex = THINKING_SHAPE_START)
        else ThinkingAttempt(enableThinking = false, shapeIndex = DIRECT_SHAPE_INDEX)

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
     * 任务级思考模式控制（支持双向自动兜底）：
     * - [enableThinking] 为 false：首选显式下发 `thinking.type=disabled`（根治推理模型
     *   默认深思考导致的首字干等与思考 token 白烧）；thinking 参数被拒收时降级为
     *   不带任何 thinking 族字段；若模型强制要求思考/推理，调用方自动切入思考参数重试；
     * - [enableThinking] 为 true：按 [thinkingShapeIndex] 依次尝试跨厂商 HIGH 档思考参数，
     *   全部被拒时自动降级到 `"none"` 直出重发。
     *
     * 多模态图片直传：
     * - [imageAttachments] 为空时，user message 的 `content` 保持 `String` 原样，100% 兼容纯文本模型；
     * - [imageAttachments] 非空时，user message 的 `content` 输出 OpenAI 标准多模态数组：
     *   `[{"type":"text","text":...}, {"type":"image_url","image_url":{"url":"data:mime;base64,..."}}]`。
     */
    fun buildRequestBody(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        stream: Boolean,
        enableThinking: Boolean = false,
        thinkingShapeIndex: Int = 0,
        escalatedFromDirect: Boolean = false,
        imageAttachments: List<InlineImageAttachment> = emptyList()
    ): String {
        val body = buildJsonObject {
            put("model", config.model)
            put("temperature", temperature)
            if (stream) {
                put("stream", true)
                putJsonObject("stream_options") { put("include_usage", true) }
            }
            if (enableThinking) {
                // 升级链（直出被强制思考拒收后的重发）用低延迟 low 档保首字速度；
                // 任务本就要求思考的链路保持 high
                val effort = if (escalatedFromDirect) "low" else "high"
                when (THINKING_WIRE_SHAPES.getOrNull(thinkingShapeIndex)) {
                    "reasoning_effort" -> put("reasoning_effort", effort)
                    "thinking.type+effort" -> {
                        putJsonObject("thinking") {
                            put("type", "enabled")
                            put("reasoning_effort", effort)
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
            } else if (thinkingShapeIndex == DIRECT_SHAPE_INDEX) {
                putJsonObject("thinking") { put("type", "disabled") }
            } else {
                // 直出兜底（"none"）：供应商拒收 thinking 参数时不带任何 thinking 族字段
            }
            putJsonObject("response_format") { put("type", "text") }
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                add(buildJsonObject {
                    put("role", "user")
                    if (imageAttachments.isEmpty()) {
                        put("content", userPrompt)
                    } else {
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", userPrompt)
                            })
                            imageAttachments.forEach { attachment ->
                                val mimeType = attachment.mimeType.trim()
                                require(mimeType.isNotEmpty()) {
                                    "InlineImageAttachment mimeType must not be blank"
                                }
                                require(attachment.base64Data.isNotBlank()) {
                                    "InlineImageAttachment base64Data must not be blank"
                                }
                                add(buildJsonObject {
                                    put("type", "image_url")
                                    putJsonObject("image_url") {
                                        put("url", "data:$mimeType;base64,${attachment.base64Data}")
                                    }
                                })
                            }
                        })
                    }
                })
            })
        }
        return body.toString()
    }

    /**
     * 当前 wire shape 被供应商拒收后的下一种；已没有下一种则返回 null——
     * 0..5 依次为：直出显式 disabled → 直出无参 → reasoning_effort → thinking.type+effort
     * → thinking.type → enable_thinking。
     */
    fun nextThinkingShape(current: Int): Int? =
        (current + 1).takeIf { it in THINKING_WIRE_SHAPES.indices }

    /**
     * 一次失败之后该不该切换思考/直出形态重发——流式与非流式两条链共用的唯一判据。
     *
     * 双向自动兜底（严格单向推进，绝不重复已经失败过的形态）：
     * - 起始思考（[initialThinking] == true）：依次尝试 2 -> 3 -> 4 -> 5 -> 直出(1, 无参)，仍败则停止；
     * - 起始直出（[initialThinking] == false）：显式 disabled(0) 被「要求开启思考」拒收时，
     *   先降到无参直出(1) 再试；仍被拒（强制思考模型）才升级切入思考链
     *   2 -> 3 -> 4 -> 5（升级链 reasoning_effort=low 保首字），试完不再回退到已失败的直出；
     *   若因 stream_options/response_format 等无关字段失败，返回 null 不重发。
     */
    fun shouldRetryNextShape(
        initialThinking: Boolean,
        current: ThinkingAttempt,
        failure: ProviderFailure
    ): ThinkingAttempt? {
        if (!isThinkingShapeRejection(current, failure)) return null
        return if (current.enableThinking) {
            // 思考链 2..5 全部被拒后，兜底回无参直出（与旧「思考降直出」语义一致）
            val next = if (current.shapeIndex == THINKING_WIRE_SHAPES.lastIndex) {
                DIRECT_FALLBACK_INDEX
            } else {
                nextThinkingShape(current.shapeIndex) ?: return null
            }
            // 起始就是直出时，直出已失败过，thinking 2..5 试完即止
            if (!initialThinking && next == DIRECT_FALLBACK_INDEX) return null
            ThinkingAttempt(
                enableThinking = next != DIRECT_FALLBACK_INDEX,
                shapeIndex = next,
                escalatedFromDirect = current.escalatedFromDirect
            )
        } else {
            // 直出链内部先降级：显式 disabled 被拒 → 无参直出（不算切入思考，effort 语义不变）
            if (current.shapeIndex == DIRECT_SHAPE_INDEX && !current.escalatedFromDirect) {
                ThinkingAttempt(enableThinking = false, shapeIndex = DIRECT_FALLBACK_INDEX)
            } else if (initialThinking) {
                // 从思考降级到直出后再败不回头切入思考
                null
            } else {
                // 直出（无参兜底也）被强制思考拒收 → 升级切入思考链，effort=low
                ThinkingAttempt(
                    enableThinking = true,
                    shapeIndex = THINKING_SHAPE_START,
                    escalatedFromDirect = true
                )
            }
        }
    }

    /** 直出链首选形状会实际发送的 thinking 族参数名（用于归因「被拒的是不是我们发的字段」）。 */
    private val THINKING_FAMILY_PARAMS = setOf("thinking", "reasoning_effort", "enable_thinking")

    fun isThinkingShapeRejection(current: ThinkingAttempt, failure: ProviderFailure): Boolean {
        if (failure.isConfigProblem || failure.kind == ReplyFailureKind.VisionUnsupported) return false
        // 直出首选实际发送了 thinking.type=disabled：被拒的须是 thinking 族参数
        //（按 rejectedParameter 归因，stream_options 等无关字段被拒不重发），
        // 或模型强制要求开启思考——两种都要换形态重发
        val rejectedParam = failure.rejectedParameter
        return when {
            current.enableThinking -> failure.thinkingParamRejected
            current.shapeIndex == DIRECT_SHAPE_INDEX ->
                failure.directModeRejected ||
                    (failure.thinkingParamRejected && rejectedParam != null &&
                        rejectedParam in THINKING_FAMILY_PARAMS)
            // 直出兜底（不带任何参数）：只有强制要求思考才升级
            else -> failure.directModeRejected
        }
    }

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
    private val BEARER_TOKEN_REGEX = Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE)
    private val SK_KEY_REGEX = Regex("""sk-[A-Za-z0-9_-]{6,}""")
    private val DATA_URI_BASE64_REGEX = Regex(
        """data:[^;\s"']+;base64,[A-Za-z0-9+/=_-]+""",
        RegexOption.IGNORE_CASE
    )

    private fun redactErrorSnippet(raw: String): String =
        raw.replace('\r', ' ')
            .replace('\n', ' ')
            .replace(BEARER_TOKEN_REGEX, "Bearer [REDACTED]")
            .replace(SK_KEY_REGEX, "sk-[REDACTED]")
            .replace(DATA_URI_BASE64_REGEX, "data:[REDACTED_BASE64]")
            .trim()
            .take(160)

    private val VISION_ERROR_CODE_REGEX = Regex(
        """(?:invalid_image(?:_url|_format|_data|_type|_input)?|unsupported_image(?:_url|_format|_type|_input)?|image_url_not_supported|image_not_supported|vision_not_supported|multimodal_not_supported|image_unsupported|vision_unsupported)"""
    )

    private val VISION_UNSUPPORTED_EN_REGEX = Regex(
        """\b(?:does not|doesn't|do not|don't|cannot|can't|unable to|not|no)\s+(?:currently\s+)?(?:support|accept|process|handle)\s+(?:the\s+)?(?:image_url\.url|image_url|images|image|vision|visual|multimodal|multi-modal|multi_modal)(?:\s+(?:inputs?|content|messages?|urls?|data|attachments?))?\b|\b(?:unsupported|invalid|unrecognized|unexpected|disallowed|unknown)\s+(?:(?:content|variant|value|field|item|part)(?:\s*[:=]\s*['"`]?|\s+['"`]?)?|(?:(?:content|input)\s+)?type\s*[:=]\s*['"`]?)?(?:image_urls|image_url|input_image|vision(?:\s+input)?|multimodal(?:\s+input)?)\b|\b(?:image_urls|image_url|images|image|vision|visual|multimodal|multi-modal|multi_modal)\s+(?:inputs?\s+|content\s+|understanding\s+|messages?\s+|urls?\s+)?(?:is|are)\s+(?:not supported|unsupported|not allowed|disabled|not enabled)\b|\b(?:expected\s+`?image_url\.url`?\s+to\s+be\s+a\s+supported\s+format|invalid\s+image\s+url|image_url\s+is\s+only\s+supported\s+by\s+vision\s+models|only\s+supported\s+(?:by|for|on)\s+vision\s+models|no\s+endpoints?\s+found\s+that\s+support\s+(?:images|image|vision|multimodal))\b|\b(?:text[- ]only|non[- ]vision|non[- ]multimodal)\s+(?:model|models|endpoint)\b|\b(?:messages\[\d+\]\.content|messages\.\d+\.content)(?:\[\d+\])?['"`]?\s*(?::|(?:must be a string|should be a string|input should be a valid string)\b)|\bmessages\[\d+\]\s*:\s*content:\s*invalid type:\s*sequence,\s*expected a string\b|\bcontent:\s*invalid type:\s*sequence,\s*expected a string\b"""
    )

    private val VISION_UNSUPPORTED_ZH_REGEX = Regex(
        """(?:不支持\s*(?:(?:输入|发送|处理|理解|解析|识别|接收|使用)\s*)?(?:图片|图像|视觉|多模态|image_url|识图|看图|图文)|(?:图片|图像|视觉|多模态)\s*(?:输入|理解|识别|消息|功能)?\s*(?:不支持|不可用|未支持|未开启)|仅支持\s*(?:纯)?文本|纯文本模型)"""
    )

    private fun isVisionUnsupportedError(s: String, code: Int): Boolean {
        val isVisionCandidateCode = code == 0 || code == 400 || code == 422 || code == 403
        if (!isVisionCandidateCode) return false
        // 排除鉴权/余额/限流/安全过滤与生图接口等非视觉输入理解的误判
        val hasNonVisionProtocolError =
            s.contains("invalid api key") ||
                s.contains("authentication") ||
                s.contains("unauthorized") ||
                s.contains("forbidden") ||
                s.contains("permission") ||
                s.contains("insufficient balance") ||
                s.contains("insufficient_balance") ||
                s.contains("quota") ||
                s.contains("billing") ||
                s.contains("rate limit") ||
                s.contains("too many requests") ||
                s.contains("content_filter") ||
                s.contains("content filter") ||
                s.contains("image generation") ||
                s.contains("image_generation") ||
                s.contains("images/generations")
        if (hasNonVisionProtocolError) return false
        return VISION_ERROR_CODE_REGEX.containsMatchIn(s) ||
            VISION_UNSUPPORTED_EN_REGEX.containsMatchIn(s) ||
            VISION_UNSUPPORTED_ZH_REGEX.containsMatchIn(s)
    }

    internal fun classifyApiError(raw: String, code: Int = 0): ProviderFailure {
        val s = raw.lowercase()
        val snippet = redactErrorSnippet(raw)
        // 视觉/多模态不支持优先于通用参数拒收识别，且绝不标记 thinkingParamRejected / directModeRejected，
        // 防止触发 thinking 降级重试死循环
        if (isVisionUnsupportedError(s, code)) {
            val kind = ReplyFailureKind.VisionUnsupported
            L.w("provider error classified: code=$code kind=${kind::class.simpleName} snippet=$snippet")
            return ProviderFailure(kind)
        }
        val field = when {
            s.contains("enable_thinking") -> "enable_thinking"
            s.contains("reasoning_effort") -> "reasoning_effort"
            s.contains("thinking") -> "thinking"
            s.contains("reasoning") -> "reasoning"
            else -> null
        }
        val mentionsThinkingOrDirect =
            field != null || s.contains("direct mode") || s.contains("思考") || s.contains("直出")
        val hasParamRejectPhrase =
            s.contains("unknown parameter") ||
            s.contains("unsupported") ||
            s.contains("invalid field") ||
            s.contains("invalid parameter") ||
            s.contains("unrecognized request argument") ||
            s.contains("extra inputs are not permitted")
        val isHardProtocolFailureCode =
            code == 401 || code == 402 || code == 403 || code == 429 || code in 500..599
        val isBadRequestCode = code == 400 || code == 422

        // 参数 / 思考与直出模式不兼容族 → 交由 shouldRetryNextShape 决定切换思考格式或自动切直出/切思考
        if (!isHardProtocolFailureCode && (hasParamRejectPhrase || (isBadRequestCode && mentionsThinkingOrDirect))) {
            // 明确拒收未定义入参（并非要求开启思考），直出模式切入思考无意义
            val rejectsUnknownField =
                s.contains("unknown parameter") ||
                s.contains("unrecognized request argument") ||
                s.contains("extra inputs are not permitted")
            // 仅表达“不支持思考”而非“不支持非思考/需要开启思考/禁止关闭”时，不从直出切入思考
            val rejectsThinkingOnly =
                (s.contains("not supported") || s.contains("unsupported")) &&
                !s.contains("non-thinking") &&
                !s.contains("non_thinking") &&
                !s.contains("direct") &&
                !s.contains("disable") &&
                !s.contains("required") &&
                !s.contains("must") &&
                !s.contains("only")
            val directModeRejected = mentionsThinkingOrDirect && !rejectsUnknownField && !rejectsThinkingOnly
            L.w("provider error classified: code=$code kind=ParamUnsupported field=${field ?: "none"} directRejected=$directModeRejected snippet=$snippet")
            return ProviderFailure(
                kind = ReplyFailureKind.ParamUnsupported,
                thinkingParamRejected = true,
                directModeRejected = directModeRejected,
                rejectedParameter = field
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
        L.w("provider error classified: code=$code kind=${kind::class.simpleName} snippet=$snippet")
        return ProviderFailure(kind, message)
    }
}
