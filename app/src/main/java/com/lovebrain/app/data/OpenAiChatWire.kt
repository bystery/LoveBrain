package com.lovebrain.app.data

import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.util.L
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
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

    /** 流结束标记 */
    const val SSE_DONE = "[DONE]"

    /** HTTP 413 的用户话术：kind 仍是 ContextTooLong，但点明是图片体积而非对话条数 */
    private const val PAYLOAD_TOO_LARGE_MESSAGE = "图片或内容过大，请减少截图张数或压缩后再试"

    /** 图片资源本身无法被模型读取时的用户话术 */
    private const val IMAGE_ASSET_FAULT_MESSAGE = "图片无法被模型读取，请换一张或重新上传"

    /** 流式 finish_reason == "length" 截断的用户话术：kind 仍是 ContextTooLong，但点明是输出截断 */
    internal const val STREAM_LENGTH_TRUNCATED_MESSAGE = "生成内容过长被截断，请减少截图数量或重试"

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
     * 计费口径要求把「带 usage 的那条 chunk」整颗传给入账方；
     * [finishReason] 为该帧 `choices[0].finish_reason`（如 `"stop"`/`"length"`/`"content_filter"`，无或为 null 时为 null）；
     * [errorRoot] 非 null 表示 HTTP 200 流内嵌 `{"error":...}` 载荷，保留整颗对象供错误分类。
     */
    class SseFrame(
        val content: String?,
        val usageRoot: JsonObject?,
        val finishReason: String? = null,
        val errorRoot: JsonObject? = null
    )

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
        require(temperature.isFinite()) { "temperature must be finite: $temperature" }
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
     *
     * OkHttp 在 URL 或 Header 含非法字符/换行时会抛 `IllegalArgumentException` 且把明文 Header 值
     * （即 API Key 原文）拼进异常 message；此处统一拦截并翻译为脱敏的 [ProviderFailureException]，绝不泄露明文 Key。
     */
    fun buildBearerRequest(url: String, apiKey: String, body: String): Request {
        val parsedUrl = try {
            url.toHttpUrl()
        } catch (e: IllegalArgumentException) {
            L.w("buildBearerRequest rejected reason=invalid_url cause=${e.javaClass.simpleName}")
            throw ProviderFailureException(ProviderFailure(ReplyFailureKind.InvalidAddress))
        }
        if (apiKey.isBlank() || apiKey.any { it.code < 0x20 || it.code >= 0x7F }) {
            L.w("buildBearerRequest rejected reason=invalid_api_key_header")
            throw ProviderFailureException(ProviderFailure(ReplyFailureKind.Auth))
        }
        return try {
            Request.Builder()
                .url(parsedUrl)
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        } catch (e: IllegalArgumentException) {
            L.w("buildBearerRequest rejected reason=invalid_request cause=${e.javaClass.simpleName}")
            throw ProviderFailureException(ProviderFailure(ReplyFailureKind.InvalidAddress))
        }
    }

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
     * SSE 的一行里取出 data 载荷：空行、非 `data:` 行都返回 null（调用方跳过本行）。
     * 兼容 `data: {...}`（标准空格）与 `data:{...}`（部分兼容网关省略空格）两种帧；
     * 返回 "[DONE]" 表示流结束，由调用方负责收尾。
     */
    fun sseDataPayload(line: String): String? {
        if (line.isBlank()) return null
        if (!line.startsWith(SSE_DATA_PREFIX)) return null
        return line.removePrefix(SSE_DATA_PREFIX).trim()
    }

    /** 一条 SSE data 帧前缀；冒号后的空格可省略，载荷统一 trim */
    val SSE_DATA_PREFIX = "data:"

    /**
     * 解析一条 data 载荷：文本增量 + 是否带 usage + `finish_reason` + 流内嵌 `error` 载荷。
     * 载荷不是合法 JSON 或缺少有效 `choices`（非 usage 尾帧且非流内嵌 error 帧）时抛出异常，由流式循环记录并跳过坏帧。
     *
     * HTTP 200 流内嵌 `{"error":...}` 载荷优先识别并保留整颗对象到 [SseFrame.errorRoot]；
     * 带 usage 的尾帧 `choices` 常为空数组或缺失，此时保留整颗 chunk 以便入账。
     */
    fun parseChunk(payload: String): SseFrame {
        val chunk = json.parseToJsonElement(payload).jsonObject
        val errorElement = chunk["error"]?.takeIf { it !is JsonNull }
        if (errorElement != null) {
            val errorObj = errorElement as? JsonObject
            val hasErrorPayload = when {
                errorObj != null -> errorObj.isNotEmpty() && errorObj.values.any { it !is JsonNull }
                errorElement is JsonPrimitive -> errorElement.isString && errorElement.content.isNotBlank()
                else -> true
            }
            if (hasErrorPayload) {
                return SseFrame(
                    content = null,
                    usageRoot = null,
                    finishReason = null,
                    errorRoot = chunk
                )
            }
        }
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
        val finishReasonElement = firstChoice["finish_reason"]
        val finishReason = if (finishReasonElement == null || finishReasonElement is JsonNull) {
            null
        } else {
            finishReasonElement.jsonPrimitive.content.takeIf { it.isNotBlank() }
        }
        return SseFrame(
            content = content,
            usageRoot = usageRoot,
            finishReason = finishReason
        )
    }

    /**
     * 将 HTTP 200 流内嵌 `{"error":...}` 载荷翻成 typed [ProviderFailure]。
     * 若 `error.code` 携带合法 HTTP 状态码（400..599），按该状态码分类；否则按 code=0 分类。
     */
    fun classifyStreamError(errorRoot: JsonObject): ProviderFailure {
        val raw = errorRoot.toString()
        val errorObj = errorRoot["error"] as? JsonObject
        val errorCode = (errorObj?.get("code") as? JsonPrimitive)
            ?.takeUnless { it is JsonNull }
            ?.intOrNull
        val code = if (errorCode != null && errorCode in 400..599) errorCode else 0
        return if (code != 0) classifyApiError(raw, code) else classifyApiError(raw)
    }

    /**
     * 全仓唯一的错误分类出口：把供应商/网络的原始响应读成一个 typed [ProviderFailure]。
     *
     * 供应商的英文词汇只在这里被解释一次；下游按 kind 决定控制流、按 message 展示，
     * 日志仅记录状态码、分类与长度元数据，严禁落盘供应商原始报错正文、聊天内容或 base64。
     */

    /**
     * 供应商错误码：只有「模型/接口不支持视觉」这一族才认。
     * `invalid_image_*` / `unsupported_image_*` 一律不认——那是图片资源本身坏了（格式、数据、URL），
     * 真多模态模型遇到坏图同样会回，误报成「不支持视觉」会把用户支去换模型。
     */
    private val VISION_ERROR_CODE_REGEX = Regex(
        """(?:image_url_not_supported|image_not_supported|vision_not_supported|multimodal_not_supported|image_unsupported|vision_unsupported)"""
    )

    /**
     * 英文话术：只认「模型/端点不支持图片输入」与「纯文本模型拒收 content 数组 / 视觉字段」两类。
     * 图片自身的下载失败、过大、损坏、解码失败一律不在此列，交给图片资源故障与通用分类。
     */
    private val VISION_UNSUPPORTED_EN_REGEX = Regex(
        """\b(?:does not|doesn't|do not|don't|cannot|can't|not|no)\s+(?:currently\s+)?(?:support|accept)\s+(?:the\s+)?(?:image_url\.url|image_url|images|image|vision|visual|multimodal|multi-modal|multi_modal)(?:\s+(?:inputs?|content|messages?|urls?|attachments?))?\b|\b(?:unsupported|invalid|unrecognized|unexpected|disallowed|unknown)\s+(?:(?:content|variant|value|field|item|part)(?:\s*[:=]\s*['"`]?|\s+['"`]?)?|(?:(?:content|input)\s+)?type\s*[:=]\s*['"`]?)?(?:image_urls|image_url|input_image|vision(?:\s+input)?|multimodal(?:\s+input)?)\b|\b(?:image_urls|image_url|images|image|vision|visual|multimodal|multi-modal|multi_modal)\s+(?:inputs?\s+|content\s+|understanding\s+|messages?\s+|urls?\s+)?(?:is|are)\s+(?:not supported|not allowed|disabled|not enabled)\b|\b(?:image_url\s+is\s+only\s+supported\s+by\s+vision\s+models|only\s+supported\s+(?:by|for|on)\s+vision\s+models|no\s+endpoints?\s+found\s+that\s+support\s+(?:images|image|vision|multimodal))\b|\b(?:text[- ]only|non[- ]vision|non[- ]multimodal)\s+(?:model|models|endpoint)\b|\b(?:messages\[\d+\]\.content|messages\.\d+\.content)(?:\[\d+\])?['"`]?\s*(?::|(?:must be a string|should be a string|input should be a valid string)\b)|\bmessages\[\d+\]\s*:\s*content:\s*invalid type:\s*sequence,\s*expected a string\b|\bcontent:\s*invalid type:\s*sequence,\s*expected a string\b"""
    )

    /**
     * 400/422 报错明确指向视觉字段（`image_url` / `input_image` 或 `messages[...].content` 多模态数组类型拒收）。
     * 这类 schema/字段拒收即使措辞未出现 "unsupported"，也属于当前模型/接口不支持视觉输入，绝不落入 `ParamUnsupported`。
     */
    private val VISION_FIELD_TARGET_REGEX = Regex(
        """\b(?:image_urls|image_url|input_image)\b|\b(?:messages\[\d+\]\.content|messages\.\d+\.content)(?:\[\d+\])?\b"""
    )

    /**
     * 400/422 明确指向视觉字段时的排除词：仅排除鉴权/余额/限流/安全过滤、生图接口及图片资源本身格式/体积/下载故障，
     * 允许 "extra inputs are not permitted" / "unrecognized request argument" / "unknown parameter" 命中视觉不支持。
     */
    private val VISION_FIELD_NON_VISION_FAULT_REGEX = Regex(
        """(?:\b(?:invalid|unsupported|corrupted?|corrupt)\s+image(?:_(?:url|format|data|type|input))?\b|\b(?:download|fetch|retrieve)\s+(?:the\s+)?image\b|\bimage\s+(?:download|fetch|parsing|decoding)\s+(?:failed|timed\s+out|error)\b|\b(?:decode|parse|process|read)\s+(?:the\s+)?image\b|\bnot\s+a\s+valid\s+image\b|\b(?:max(?:imum)?\s+(?:image\s+)?(?:size|pixels|dimension)|file\s+too\s+large|payload\s+too\s+large|request\s+entity\s+too\s+large)\b|\b(?:invalid\s+api\s+key|authentication|unauthorized|forbidden|insufficient\s+balance|insufficient_balance|quota|billing|rate\s+limit|too\s+many\s+requests|content_filter|content\s+filter|image\s+generation|image_generation|images/generations)\b)"""
    )

    private val VISION_UNSUPPORTED_ZH_REGEX = Regex(
        """(?:不支持\s*(?:(?:输入|发送|处理|理解|解析|识别|接收|使用)\s*)?(?:图片|图像|视觉|多模态|image_url|识图|看图|图文)|(?:图片|图像|视觉|多模态)\s*(?:输入|理解|识别|消息|功能)?\s*(?:不支持|不可用|未支持|未开启)|仅支持\s*(?:纯)?文本|纯文本模型)"""
    )

    /**
     * 图片资源自身的问题：下载失败、体积过大、数据损坏、格式不支持、解码失败。
     * 真多模态模型遇到坏图同样会回这些话术，与「模型不支持视觉」是两件事，必须先排除。
     */
    private val IMAGE_ASSET_FAULT_REGEX = Regex(
        """(?:invalid_image(?:_url|_format|_data|_type|_input)?|unsupported_image(?:_url|_format|_type|_input)?|failed\s+to\s+(?:download|fetch|retrieve)\s+(?:the\s+)?image|image\s+(?:download|fetch)\s+(?:failed|timed\s+out|error)|could\s+not\s+(?:download|fetch)\s+image|download\s+image\s+(?:failed|error)|image\s+(?:is\s+|was\s+)?(?:too\s+(?:large|big)|exceeds|larger\s+than)|max(?:imum)?\s+(?:image\s+)?(?:size|pixels|dimension)|file\s+too\s+large|payload\s+too\s+large|request\s+entity\s+too\s+large|invalid\s+image\s+(?:url|data|format|file)|unsupported\s+image\s+(?:format|type)|image\s+(?:format|type)\s+(?:is\s+)?(?:not\s+supported|unsupported)|could\s+not\s+(?:process|parse|decode|read)\s+image|image\s+(?:could\s+not\s+be\s+(?:decoded|parsed|processed)|parsing\s+failed|decoding\s+failed|is\s+(?:corrupt|damaged|broken))|unable\s+to\s+(?:process|decode|parse)\s+(?:the\s+)?image|not\s+a\s+valid\s+image|corrupted?\s+image|下载图片失败|获取图片失败|拉取图片失败|图片下载超时|图片?(?:格式|类型)(?:不支持|错误|有误)|不支持的图片(?:格式|类型)|图片?(?:过大|太大|超限|超过(?:了)?(?:大小|体积|尺寸)限制)|(?:大小|体积)超过限制的图片|图片?(?:损坏|解析失败|解码失败|无法解析|无法解码|无法识别|不是有效的图片))"""
    )

    private fun isVisionCandidateCode(code: Int): Boolean =
        code == 0 || code == 400 || code == 403 || code == 404 || code == 422

    /**
     * 是否「图片资源本身出了问题」（下载失败 / 过大 / 损坏 / 格式或解码失败）。
     * 与 [isVisionUnsupportedError] 共用同一组候选码：413 与 5xx 各有归宿，不走这里。
     */
    private fun isImageAssetFault(s: String, code: Int): Boolean =
        isVisionCandidateCode(code) && IMAGE_ASSET_FAULT_REGEX.containsMatchIn(s)

    /**
     * 是否「当前模型/端点不支持图片输入」。
     *
     * - 纳入 404（如 OpenRouter 对纯文本模型传图返回 404 + "No endpoints found that support image input"）；
     * - 仍前置保留 [isImageAssetFault] 与鉴权/配额/限流排除；
     * - 400/422 明确指向视觉字段（`image_url` / `input_image` / `messages[...].content` 类型拒收）时，
     *   即使措辞为 `Unknown parameter` / `Unrecognized request argument` / `Extra inputs are not permitted`，
     *   也归类为 [ReplyFailureKind.VisionUnsupported]，绝不落入 `ParamUnsupported`。
     */
    private fun isVisionUnsupportedError(s: String, code: Int): Boolean {
        if (!isVisionCandidateCode(code)) return false
        if (isImageAssetFault(s, code)) return false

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
        if (code == 404 && s.contains("model not found")) return false

        if (VISION_ERROR_CODE_REGEX.containsMatchIn(s) ||
            VISION_UNSUPPORTED_EN_REGEX.containsMatchIn(s) ||
            VISION_UNSUPPORTED_ZH_REGEX.containsMatchIn(s)
        ) {
            return true
        }

        val isBadRequestCode = code == 400 || code == 422
        return isBadRequestCode &&
            VISION_FIELD_TARGET_REGEX.containsMatchIn(s) &&
            !VISION_FIELD_NON_VISION_FAULT_REGEX.containsMatchIn(s)
    }

    private val ENABLE_THINKING_REGEX = Regex("""\benable_thinking\b""")
    private val REASONING_EFFORT_REGEX = Regex("""\breasoning_effort\b""")
    private val THINKING_REGEX = Regex("""\bthinking\b""")
    private val REASONING_REGEX = Regex("""\breasoning\b""")

    internal fun classifyApiError(raw: String, code: Int = 0): ProviderFailure {
        val s = raw.lowercase()
        val bodyLen = raw.length
        // 视觉/多模态不支持优先于通用参数拒收识别，且绝不标记 thinkingParamRejected / directModeRejected，
        // 防止触发 thinking 降级重试死循环
        if (isVisionUnsupportedError(s, code)) {
            val kind = ReplyFailureKind.VisionUnsupported
            L.w("provider error classified: code=$code kind=${kind::class.simpleName} bodyLen=$bodyLen")
            return ProviderFailure(kind)
        }
        // 图片资源故障（坏图 / 过大 / 下载失败）：被拒的是图片本身，不是 thinking 参数——
        // 必须先于参数拒收分支短路，否则报文里的 "unsupported"/"invalid" 会被当成参数拒收，
        // 触发 thinking 降级把同一包坏图整包重传
        if (isImageAssetFault(s, code)) {
            val kind = ReplyFailureKind.Unknown(null)
            L.w("provider error classified: code=$code kind=image_asset_fault bodyLen=$bodyLen")
            return ProviderFailure(kind, IMAGE_ASSET_FAULT_MESSAGE)
        }
        // 413 Payload Too Large：图片或上下文超出供应商请求体上限。必须先于参数拒收分支短路——
        // 报文常带 "unsupported"/"too large" 字样，落进 ParamUnsupported 会触发 thinking 降级把整包大图重传
        if (code == 413) {
            L.w("provider error classified: code=$code kind=ContextTooLong bodyLen=$bodyLen")
            return ProviderFailure(ReplyFailureKind.ContextTooLong, PAYLOAD_TOO_LARGE_MESSAGE)
        }
        val field = when {
            ENABLE_THINKING_REGEX.containsMatchIn(s) -> "enable_thinking"
            REASONING_EFFORT_REGEX.containsMatchIn(s) -> "reasoning_effort"
            THINKING_REGEX.containsMatchIn(s) -> "thinking"
            REASONING_REGEX.containsMatchIn(s) -> "reasoning"
            else -> null
        }
        val mentionsThinkingOrDirect =
            field != null || s.contains("direct mode") || s.contains("思考") || s.contains("直出")
        val isBadRequestCode = code == 400 || code == 422

        // 收紧 thinking 降级重试：仅限 400/422 且报错明确提及 thinking 族字段或思考模式开关要求才标 thinkingParamRejected，
        // 避免 "Unsupported model" / "Unknown parameter: 'stream_options'" 触发 5 轮无效重试
        if (isBadRequestCode && mentionsThinkingOrDirect) {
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
            val directModeRejected = !rejectsUnknownField && !rejectsThinkingOnly
            L.w("provider error classified: code=$code kind=ParamUnsupported field=${field ?: "none"} directRejected=$directModeRejected bodyLen=$bodyLen")
            return ProviderFailure(
                kind = ReplyFailureKind.ParamUnsupported,
                thinkingParamRejected = true,
                directModeRejected = directModeRejected,
                rejectedParameter = field
            )
        }
        val hasUnrelatedParamReject =
            isBadRequestCode && (
                s.contains("unknown parameter") ||
                    s.contains("unrecognized request argument") ||
                    s.contains("extra inputs are not permitted") ||
                    s.contains("invalid parameter") ||
                    s.contains("invalid field") ||
                    s.contains("not supported") ||
                    s.contains("unsupported")
                ) &&
                !s.contains("insufficient balance") &&
                !s.contains("insufficient_balance") &&
                !s.contains("invalid api key") &&
                !s.contains("authentication") &&
                !s.contains("rate limit") &&
                !s.contains("content_filter") &&
                !s.contains("content filter") &&
                !s.contains("context_length") &&
                !s.contains("context length") &&
                !s.contains("too long")
        if (hasUnrelatedParamReject) {
            L.w("provider error classified: code=$code kind=ParamUnsupported field=other retry=false bodyLen=$bodyLen")
            return ProviderFailure(
                kind = ReplyFailureKind.ParamUnsupported,
                thinkingParamRejected = false,
                directModeRejected = false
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
                s.contains("too long") || s.contains("max_tokens") ||
                s.contains("\"finish_reason\":\"length\"") ||
                s.contains("\"finish_reason\": \"length\"") ||
                s.contains("\"finish_reason\":\"max_tokens\"") ||
                s.contains("\"finish_reason\": \"max_tokens\"") -> ReplyFailureKind.ContextTooLong
            s.contains("server is busy") || s.contains("overloaded") ||
                s.contains("server_error") || code == 503 -> ReplyFailureKind.ServerBusy
            s.contains("timeout") || s.contains("timed out") -> ReplyFailureKind.Timeout
            s.contains("unable to resolve host") || s.contains("failed to connect") ||
                s.contains("network is unreachable") -> ReplyFailureKind.Network
            code == 502 -> ReplyFailureKind.ServerBusy
            code in 500..599 -> ReplyFailureKind.ServerBusy
            else -> ReplyFailureKind.Unknown(null)
        }
        // 502 / 其它 5xx 保留原有更具体的话术，其余用 kind 的固定文案（原始英文报文只进脱敏日志，不进 UI）
        val message = when {
            code == 502 && kind == ReplyFailureKind.ServerBusy -> "网关错误，稍后再试"
            code in 500..599 && kind == ReplyFailureKind.ServerBusy &&
                !s.contains("server is busy") && !s.contains("overloaded") &&
                !s.contains("server_error") && code != 503 -> "服务暂时开小差，稍后再试"
            else -> kind.userMessage
        }
        L.w("provider error classified: code=$code kind=${kind::class.simpleName} bodyLen=$bodyLen")
        return ProviderFailure(kind, message)
    }
}
