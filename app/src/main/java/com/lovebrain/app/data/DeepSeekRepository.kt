package com.lovebrain.app.data

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.CostScope
import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.normalizeFinishReason
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * [AiGateway] 端口的实现与这一层的装配者。
 * - 流式请求使用 callbackFlow + enqueue，协程取消时自动中断网络请求。
 * - JSON 解析使用 kotlinx.serialization，Kotlin 默认值正确生效。
 *
 * 自己只留一件事：**端口的实现**（generateStream / generateRawWithMetadata / testConnection，
 * 外加 thinking 降级链与协程取消、背压的接线）。
 * 四个各有变化理由的协作者：
 * - [ProviderConfigResolver]：一张供应商配置怎样冻结成一个请求的身份（含地址准入）；
 * - [ApiUsageTracker]：用量计数与计费口径；
 * - [OpenAiChatWire]：OpenAI 兼容协议的读写与错误词汇；
 * - [CancellableHttpTransport]：一次 HTTP 交换的可取消执行。
 */
class DeepSeekRepository(securePrefs: SecurePrefs) : AiGateway {

    /** 供应商配置身份 → 不可变请求配置快照（含地址准入），判据全在它里面 */
    private val configResolver = ProviderConfigResolver(securePrefs)

    /** 请求计数、token 用量与双条件计费；构造时即从持久化存储恢复统计 */
    private val usageTracker = ApiUsageTracker(securePrefs)
    private val thinkingShapes = ThinkingShapeCache()

    /** 连接探测客户端（从共享 baseClient 派生，读超时固定 [AppConfig.READ_TIMEOUT_SEC] 避免探测长挂）。 */
    private val client = CancellableHttpTransport.client(AppConfig.READ_TIMEOUT_SEC)

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    // ═══════════ 请求身份（委托 [ProviderConfigResolver]） ═══════════

    /**
     * 公开快照入口——在整轮生成开始时冻结供应商身份。
     * 后续所有 retry attempt 使用同一个 ProviderRequestConfig，不因用户切换供应商配置而漂移。
     * 返回 null = 配置不完整（调用方负责处理）。
     */
    override fun snapshotProviderConfig(): ProviderRequestConfig? =
        try {
            configResolver.resolveActive()
        } catch (e: IllegalArgumentException) {
            L.w("snapshotProviderConfig rejected reason=invalid_url cause=${e.javaClass.simpleName}")
            null
        } ?: run {
            L.w("snapshotProviderConfig missing reason=${configResolver.diagnoseMissingActiveConfig()}")
            null
        }

    /**
     * 按 GenerationInput 里冻结的 ticketId 取请求配置。
     *
     * 与 [snapshotProviderConfig] 的区别是它绝不回读 activeTicketId：
     * 用户中途切换供应商配置时这里返回的是**冻结时那张配置**的参数，
     * 再用非敏感字段比对，任何一项对不上就失败，而不是悄悄换供应商发请求。
     */
    override fun configForTicket(ticketId: String): ProviderRequestConfig? =
        try {
            configResolver.resolveFor(ticketId)
        } catch (e: IllegalArgumentException) {
            L.w("configForTicket rejected ticket=${ticketId.take(8)} reason=invalid_url cause=${e.javaClass.simpleName}")
            null
        } ?: run {
            L.w("configForTicket missing ticket=${ticketId.take(8)} reason=${configResolver.diagnoseMissingConfig(ticketId)}")
            null
        }

    /** 输出统计摘要到日志（每次生成后调用） */
    private fun logStatsSummary() = usageTracker.logStatsSummary()

    // ═══════════ 流式生成（主生成用） ═══════════

    /**
     * 流式 chat completion：解析冻结配置 → 驱动思考/直出双向自适应链路 → 逐块发射事件。
     *
     * - 开启思考模式（[enableThinking] = true）：按候选 thinking wire shape 依次尝试，全被拒收则
     *   自动降级为不带 thinking 字段的直出模式重试；
     * - 直出模式（[enableThinking] = false）：直出若被仅支持/强制思考的模型拒收，自动切入思考参数重试；
     *   若因 stream_options/response_format 等无关字段、视觉不支持或配置错误失败，立刻结束，不重复发包。
     *
     * @param config 请求级不可变配置快照。传 null 时内部自行 resolve。
     * @param imageAttachments 本轮随消息直传的内联图片列表；为空时按纯文本格式发送。
     */
    override fun generateStream(
        systemPrompt: String,
        userPrompt: String,
        enableThinking: Boolean,
        config: ProviderRequestConfig?,
        imageAttachments: List<InlineImageAttachment>,
        temperature: Double?
    ): Flow<StreamEvent> = flow {
        val imageCount = imageAttachments.size
        val imageBase64Chars = imageAttachments.sumOf { it.base64Data.length }
        val resolvedTemperature = temperature ?: AppConfig.TEMPERATURE_MAIN
        // 一次性冻结请求配置快照——后续 build body / build URL / Authorization / logUsage 全用此快照
        val resolvedConfig = config ?: try {
            configResolver.resolveActive()
        } catch (e: IllegalArgumentException) {
            // normalizeBaseUrl / HttpsTrustGuard 脏数据拦截
            emit(
                StreamEvent.Error(
                    ProviderFailure(
                        kind = ReplyFailureKind.InvalidAddress,
                        message = e.message?.takeIf { it.isNotBlank() }
                            ?: ReplyFailureKind.InvalidAddress.userMessage
                    ),
                    ""
                )
            )
            return@flow
        }
        if (resolvedConfig == null) {
            // 区分具体缺失项给精确提示，日志仅记脱敏原因标签
            val ticket = configResolver.activeTicket()
            val reason = configResolver.diagnoseMissingActiveConfig()
            L.w("generateStream aborted reason=$reason")
            emit(
                StreamEvent.Error(
                    when {
                        ticket == null -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "请先配置一个模型供应商")
                        ticket.id.isBlank() -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "供应商配置标识无效，请重新启用")
                        ticket.baseUrl.isBlank() -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "接口地址未填写，请在设置中补充")
                        ticket.model.isBlank() -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "模型名称未配置，请在设置中补充")
                        else -> ProviderFailure(
                            ReplyFailureKind.Auth, "API Key 缺失，请检查供应商配置")
                    },
                    ""
                )
            )
            return@flow
        }

        val shape = thinkingShapes.session(resolvedConfig, enableThinking, stream = true)
        var firstAttempt = true
        var shouldRetry = true
        while (shouldRetry) {
            shouldRetry = false
            // 降级/切换重试是同一次生成内的续发，不是一次新的用户请求：只记一次请求
            if (firstAttempt) {
                usageTracker.startRequest()
                firstAttempt = false
            }
            val attempt = shape.current
            streamOnce(
                config = resolvedConfig,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = resolvedTemperature,
                enableThinking = attempt.enableThinking,
                thinkingShapeIndex = attempt.shapeIndex,
                escalatedFromDirect = attempt.escalatedFromDirect,
                imageCount = imageCount,
                imageBase64Chars = imageBase64Chars,
                imageAttachments = imageAttachments
            ).collect { event ->
                val failure = (event as? StreamEvent.Error)?.failure
                val canRetry = event is StreamEvent.Error &&
                    event.partialText.isEmpty() &&
                    failure != null &&
                    shape.advance(failure)
                if (canRetry) {
                    shouldRetry = true
                } else {
                    if (event is StreamEvent.Error && currentCoroutineContext().isActive) {
                        usageTracker.recordFailure()
                    }
                    if (event is StreamEvent.Complete) shape.accepted()
                    emit(event)
                }
            }
            if (shouldRetry) {
                L.w("请求形态不兼容，自动切换重试: thinking=${shape.current.enableThinking} shape=${shape.current.shapeIndex} images=$imageCount")
            }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 发一次流式请求。使用 callbackFlow + enqueue 实现：
     * - 协程取消时自动 call.cancel()，中断网络请求
     * - 逐块发射 StreamEvent.Chunk
     * - 流结束后发射 StreamEvent.Complete（含完整累积文本）
     *
     * 参数或模式被拒收时发射带拒绝标记的 Error，是否切换思考/直出重发由 [generateStream] 决定。
     */
    private fun streamOnce(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        enableThinking: Boolean,
        thinkingShapeIndex: Int,
        escalatedFromDirect: Boolean = false,
        imageCount: Int = 0,
        imageBase64Chars: Int = 0,
        imageAttachments: List<InlineImageAttachment> = emptyList()
    ): Flow<StreamEvent> = callbackFlow {
        val request = requestFor(
            config = config,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = temperature,
            stream = true,
            enableThinking = enableThinking,
            thinkingShapeIndex = thinkingShapeIndex,
            escalatedFromDirect = escalatedFromDirect,
            imageCount = imageCount,
            imageAttachments = imageAttachments
        )
        val call = CancellableHttpTransport.streamClient(config.streamReadTimeoutSec).newCall(request)
        val reqTag = "${config.ticketId.take(8)}/${config.model}"
        val accumulated = StringBuilder()
        val t2 = System.currentTimeMillis()
        // 脱敏日志：只记图片张数与 base64 字符数，严禁落盘正文或 base64 内容
        L.w("[$reqTag] PERF t2 request enqueued images=$imageCount base64Chars=$imageBase64Chars")

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                try {
                    if (call.isCanceled()) return // 主动取消，不报错
                    // 日志脱敏，只记 host 和消息长度
                    L.w("[$reqTag] API onFailure host=${request.url.host} msgLen=${e.message?.length}")
                    trySend(StreamEvent.Error(OpenAiChatWire.classifyApiError(e.message ?: ""), accumulated.toString()))
                    close()
                } catch (ce: CancellationException) {
                    close(ce)
                } catch (ex: Exception) {
                    close(ex)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { resp ->
                        when {
                            resp.code == 401 -> {
                                L.w("[$reqTag] API error code=401")
                                trySend(StreamEvent.Error(ProviderFailure(ReplyFailureKind.Auth), ""))
                                close()
                                return
                            }
                            resp.code == 429 -> {
                                L.w("[$reqTag] API error code=429")
                                trySend(StreamEvent.Error(ProviderFailure(ReplyFailureKind.RateLimited), ""))
                                close()
                                return
                            }
                            !resp.isSuccessful -> {
                                val errBody = CancellableHttpTransport.readBoundedErrorBody(resp)
                                L.w("[$reqTag] API error http_code=${resp.code} bodyLen=${errBody.length}")
                                trySend(StreamEvent.Error(OpenAiChatWire.classifyApiError(errBody, resp.code), ""))
                                close()
                                return
                            }
                        }

                        try {
                            val source = resp.body?.source()
                                ?: throw IllegalStateException("响应体为空")
                            var firstChunkLogged = false
                            var sawDone = false
                            var lastFinishReason: String? = null
                            var accumulatedNullByte = false
                            var sawNonSseContent = false
                            val nonSseBuffer = StringBuilder()
                            var streamUsage: StreamUsage? = null
                            while (!call.isCanceled()) {
                                val line = source.readUtf8Line() ?: break

                                val payload = OpenAiChatWire.sseDataPayload(line)
                                if (payload == null) {
                                    if (line.isNotBlank()) {
                                        sawNonSseContent = true
                                        if (nonSseBuffer.length < MAX_NON_SSE_PROBE_CHARS) {
                                            nonSseBuffer.append(line)
                                        }
                                    }
                                    continue
                                }
                                if (payload == OpenAiChatWire.SSE_DONE) {
                                    sawDone = true
                                    break
                                }

                                val frame = try {
                                    OpenAiChatWire.parseChunk(payload)
                                } catch (e: Exception) {
                                    L.w("[$reqTag] API stream chunk parse failed: ${e.javaClass.simpleName} payloadLen=${payload.length}")
                                    continue
                                }
                                normalizeFinishReason(frame.finishReason)?.let { lastFinishReason = it }
                                val errorRoot = frame.errorRoot
                                if (errorRoot != null) {
                                    L.w("[$reqTag] API stream inline error payloadLen=${errorRoot.toString().length}")
                                    trySendBlocking(
                                        StreamEvent.Error(
                                            OpenAiChatWire.classifyStreamError(errorRoot),
                                            accumulated.toString()
                                        )
                                    )
                                    close()
                                    return
                                }
                                // 流式末尾带 usage 的 chunk（include_usage=true 时最后一条）
                                // logUsage 使用请求开始时冻结的 config + FOREGROUND scope
                                val usageRoot = frame.usageRoot
                                if (usageRoot != null) {
                                    try {
                                        usageTracker.logUsage(
                                            usageRoot, config, CostScope.FOREGROUND
                                        )?.let { streamUsage = it }
                                    } catch (e: Exception) {
                                        L.w("[$reqTag] API stream usage log failed: ${e.javaClass.simpleName}")
                                    }
                                }
                                val chunkContent = frame.content

                                if (!chunkContent.isNullOrEmpty()) {
                                    if (!firstChunkLogged) {
                                        firstChunkLogged = true
                                        L.w("[$reqTag] PERF t3 first chunk (+${System.currentTimeMillis() - t2}ms)")
                                    }
                                    if ('\u0000' in chunkContent) accumulatedNullByte = true
                                    accumulated.append(chunkContent)
                                    // 高频逐 token 发射，trySend 在 channel 满时静默丢弃导致丢字；
                                    // trySendBlocking 在 IO 线程阻塞等待消费者，背压正确传导
                                    trySendBlocking(StreamEvent.Chunk(chunkContent))
                                }
                            }

                            if (!call.isCanceled()) {
                                if (!sawDone && lastFinishReason == null && sawNonSseContent) {
                                    val nonSseText = nonSseBuffer.toString().trim()
                                    if (nonSseText.startsWith("{")) {
                                        when (val nonSseResult = tryHandleNonSseJsonPayload(
                                            rawJson = nonSseText,
                                            reqTag = reqTag,
                                            config = config
                                        )) {
                                            is NonSseParseResult.Rejected -> {
                                                trySendBlocking(
                                                    StreamEvent.Error(nonSseResult.failure, accumulated.toString())
                                                )
                                                close()
                                                return
                                            }
                                            // 上游忽略 stream=true 返回普通 JSON completion：
                                            // 正经发射正文与完成事件，usage 已在解析时入账
                                            is NonSseParseResult.Completion -> {
                                                L.w("[$reqTag] PERF t4 non-SSE completion (+${System.currentTimeMillis() - t2}ms, ${nonSseResult.content.length} chars)")
                                                L.w("API stats: ${usageTracker.stats}")
                                                logStatsSummary()
                                                usageTracker.recordSuccess()
                                                trySendBlocking(StreamEvent.Chunk(nonSseResult.content))
                                                trySendBlocking(StreamEvent.Complete(nonSseResult.content, nonSseResult.usage))
                                                close()
                                                return
                                            }
                                            null -> Unit
                                        }
                                    }
                                }
                                when (lastFinishReason) {
                                    "content_filter" -> {
                                        L.w("[$reqTag] API stream filtered finish_reason=content_filter")
                                        trySendBlocking(
                                            StreamEvent.Error(
                                                ProviderFailure(ReplyFailureKind.ContentFiltered),
                                                accumulated.toString()
                                            )
                                        )
                                    }
                                    "length" -> {
                                        L.w("[$reqTag] API stream truncated finish_reason=length")
                                        trySendBlocking(
                                            StreamEvent.Error(
                                                ProviderFailure(
                                                    ReplyFailureKind.ContextTooLong,
                                                    OpenAiChatWire.STREAM_LENGTH_TRUNCATED_MESSAGE
                                                ),
                                                accumulated.toString()
                                            )
                                        )
                                    }
                                    else -> {
                                        if (!sawDone &&
                                            lastFinishReason != "stop" &&
                                            !isCompleteJson(accumulated, accumulatedNullByte)
                                        ) {
                                            L.w("[$reqTag] API stream truncated EOF before [DONE] finish_reason=${lastFinishReason ?: "none"}")
                                            trySendBlocking(
                                                StreamEvent.Error(
                                                    ProviderFailure(ReplyFailureKind.Network),
                                                    accumulated.toString()
                                                )
                                            )
                                        } else {
                                            usageTracker.recordSuccess()
                                            L.w("[$reqTag] PERF t4 stream complete (+${System.currentTimeMillis() - t2}ms, ${accumulated.length} chars)")
                                            L.w("API stats: ${usageTracker.stats}")
                                            logStatsSummary()
                                            // 流结束发射完整文本与用量，同样用 trySendBlocking 防背压丢字
                                            trySendBlocking(StreamEvent.Complete(accumulated.toString(), streamUsage))
                                        }
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            close(e)
                            return
                        } catch (e: Exception) {
                            if (!call.isCanceled()) {
                                // 日志脱敏，只记消息长度
                                L.w("[$reqTag] API stream error cause=${e.javaClass.simpleName} msgLen=${e.message?.length}")
                                trySendBlocking(StreamEvent.Error(
                                    OpenAiChatWire.classifyApiError(e.message ?: ""),
                                    accumulated.toString()
                                ))
                            }
                        }
                        close()
                    }
                } catch (ce: CancellationException) {
                    close(ce)
                } catch (ex: Exception) {
                    close(ex)
                }
            }
        })

        // 必须放在 callbackFlow 最后一行：挂起直到 flow 被取消，取消时中断网络请求；
        // 严禁在 awaitClose 中再次调用 close()——通道由发射侧收尾关闭或消费侧取消关闭，
        // 否则 onResponse 线程与消费者在 trySendBlocking/close 上会形成 AB-BA 死锁。
        awaitClose {
            call.cancel()
        }
    }

    /**
     * 校验流式累积文本是否为完整 JSON 值（支持顶层 `{...}` 与 `[...]`）：
     * 正向扫描字符串/转义/嵌套深度，且末尾不得残留未闭合或额外尾随字符，避免半截 JSON 被误判为完整。
     */
    private fun isCompleteJson(text: CharSequence, hasNullByte: Boolean): Boolean {
        if (hasNullByte || text.isEmpty()) return false
        val len = text.length
        var i = 0
        while (i < len && text[i].isWhitespace()) i++
        if (i >= len) return false

        val first = text[i]
        if (first != '{' && first != '[') return false

        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false
        while (i < len) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> stack.addLast('}')
                    '[' -> stack.addLast(']')
                    '}', ']' -> {
                        if (stack.isEmpty() || stack.removeLast() != c) return false
                        if (stack.isEmpty()) {
                            while (i + 1 < len && text[i + 1].isWhitespace()) i++
                            return i == len - 1
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    /**
     * HTTP 200 非 SSE JSON 响应兜底解析结果：
     * - [Completion]：上游忽略 stream=true 返回了普通 JSON completion，
     *   携带待发射的正文（usage 已入账）；
     * - [Rejected]：JSON 载荷含 error 或 finish_reason 归并为 content_filter / length；
     * - null：非 JSON 或无 choices，交回调用方按完整 JSON / 截断 EOF 继续判定。
     */
    private sealed class NonSseParseResult {
        data class Completion(val content: String, val usage: StreamUsage?) : NonSseParseResult()
        data class Rejected(val failure: ProviderFailure) : NonSseParseResult()
    }

    private fun tryHandleNonSseJsonPayload(
        rawJson: String,
        reqTag: String,
        config: ProviderRequestConfig
    ): NonSseParseResult? {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{")) return null
        val root = try {
            json.parseToJsonElement(trimmed).jsonObject
        } catch (_: SerializationException) {
            return null
        }
        val errorElement = root["error"]?.takeIf { it !is JsonNull }
        if (errorElement != null) {
            L.w("[$reqTag] API 200 JSON error bodyLen=${trimmed.length}")
            return NonSseParseResult.Rejected(OpenAiChatWire.classifyStreamError(root))
        }
        try {
            usageTracker.logUsage(root, config, CostScope.FOREGROUND)?.let { usage ->
                return contentOf(root, reqTag, usage)
            }
        } catch (e: Exception) {
            L.w("[$reqTag] API stream usage log failed: ${e.javaClass.simpleName}")
        }
        return contentOf(root, reqTag, usage = null)
    }

    /** 提取 [root] 的 `choices[0]`，按 finish_reason / message.content 产出兜底解析结果。 */
    private fun contentOf(
        root: JsonObject,
        reqTag: String,
        usage: StreamUsage?
    ): NonSseParseResult? {
        val choices = root["choices"] as? JsonArray
        val firstChoice = choices?.firstOrNull()
            ?.takeIf { it !is JsonNull } as? JsonObject
            ?: return null
        val finishReason = normalizeFinishReason(
            (firstChoice["finish_reason"] as? JsonPrimitive)
                ?.takeUnless { it is JsonNull }
                ?.content
        )
        when (finishReason) {
            "content_filter" -> {
                L.w("[$reqTag] API 200 JSON filtered finish_reason=content_filter")
                return NonSseParseResult.Rejected(ProviderFailure(ReplyFailureKind.ContentFiltered))
            }
            "length" -> {
                L.w("[$reqTag] API 200 JSON truncated finish_reason=length")
                return NonSseParseResult.Rejected(
                    ProviderFailure(ReplyFailureKind.ContextTooLong, OpenAiChatWire.STREAM_LENGTH_TRUNCATED_MESSAGE)
                )
            }
        }
        // 上游忽略 stream=true 的标准 JSON completion：仅当正文非空才视为可用结果，
        // 空正文（缺 message.content）交回调用方按截断 EOF 判定，不造假成功
        val content = ((firstChoice["message"] as? JsonObject)
            ?.get("content") as? JsonPrimitive)
            ?.takeUnless { it is JsonNull }
            ?.content
            .orEmpty()
        return if (content.isNotEmpty()) {
            L.w("[$reqTag] API 200 non-SSE JSON completion contentLen=${content.length}")
            NonSseParseResult.Completion(content, usage)
        } else {
            null
        }
    }

    // ═══════════ 非流式生成（辅助任务用） ═══════════

    /**
     * 带元数据的非流式生成——返回 content + finish_reason。thinking 降级链与流式同一条规则。
     */
    override suspend fun generateRawWithMetadata(
        systemPrompt: String,
        userPrompt: String,
        config: ProviderRequestConfig,
        enableThinking: Boolean,
        imageAttachments: List<InlineImageAttachment>,
        temperature: Double?
    ): RawGenerationResult {
        val imageCount = imageAttachments.size
        val imageBase64Chars = imageAttachments.sumOf { it.base64Data.length }
        val resolvedTemperature = temperature ?: AppConfig.TEMPERATURE_RAW
        // 降级/切换重试是同一次生成内的续发，不是一次新的用户请求：只记一次请求
        val reqTag = "${config.ticketId.take(8)}/${config.model}"
        usageTracker.countRequest()
        val shape = thinkingShapes.session(config, enableThinking, stream = false)
        while (true) {
            val attempt = shape.current
            val request = requestFor(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = resolvedTemperature,
                stream = false,
                enableThinking = attempt.enableThinking,
                thinkingShapeIndex = attempt.shapeIndex,
                escalatedFromDirect = attempt.escalatedFromDirect,
                imageCount = imageCount,
                imageAttachments = imageAttachments
            )
            // CancellationException 必须重新抛出，不计入 failCount
            val attemptFailure = try {
                val respBody = CancellableHttpTransport.execute(
                    CancellableHttpTransport.streamClient(config.streamReadTimeoutSec),
                    request
                )
                val root = json.parseToJsonElement(respBody).jsonObject
                val errorElement = root["error"]?.takeIf { it !is JsonNull }
                val choicesElement = root["choices"]?.takeIf { it !is JsonNull }
                if (errorElement != null && choicesElement == null) {
                    throw ProviderFailureException(OpenAiChatWire.classifyStreamError(root))
                }
                // 统计 token 用量 + 计费使用请求开始时冻结的 config + BACKGROUND scope
                val usage = usageTracker.logUsage(root, config, CostScope.BACKGROUND)
                shape.accepted()
                val choices = choicesElement as? JsonArray
                val choice = choices?.firstOrNull()?.takeIf { it !is JsonNull } as? JsonObject
                if (choice == null) {
                    usageTracker.recordFailure()
                    return RawGenerationResult(
                        content = "",
                        finishReason = null,
                        error = ProviderFailureException(ProviderFailure(ReplyFailureKind.Parse)),
                        usage = usage
                    )
                }
                val message = choice["message"] as? JsonObject
                val content = (message?.get("content") as? JsonPrimitive)
                    ?.takeUnless { it is JsonNull }?.content.orEmpty()
                val finishReason = normalizeFinishReason(
                    (choice["finish_reason"] as? JsonPrimitive)
                        ?.takeUnless { it is JsonNull }?.content
                )
                usageTracker.recordSuccess()
                return RawGenerationResult(content = content, finishReason = finishReason, usage = usage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ProviderFailure.fromThrowable(e)
            }
            // 所有可切换形态均已尝试完毕或无需切换：记一次失败并把分类后的失败原样交给调用方
            if (!shape.advance(attemptFailure)) {
                if (attemptFailure.kind == ReplyFailureKind.VisionUnsupported) {
                    L.w("[$reqTag] raw request failed code=vision_unsupported images=$imageCount base64Chars=$imageBase64Chars")
                } else {
                    L.w("[$reqTag] raw request failed kind=${attemptFailure.kind::class.simpleName} images=$imageCount")
                }
                usageTracker.recordFailure()
                return RawGenerationResult(
                    content = "",
                    finishReason = null,
                    error = ProviderFailureException(attemptFailure)
                )
            }
            L.w("[$reqTag] 请求形态不兼容，自动切换重试: thinking=${shape.current.enableThinking} shape=${shape.current.shapeIndex} images=$imageCount")
        }
    }

    // ═══════════ API 连接测试 ═══════════

    /**
     * 对收敛后的完整端点发一次最小请求，验证 Key、模型与地址三者可用。
     *
     * 不猜候选、不补路径：测的就是保存后生成要 POST 的那个地址，测通即可用。
     * 探测体不带任何 thinking 族参数——通用 OpenAI 兼容供应商不该因为厂商私有字段被测连误杀。
     */
    override suspend fun testConnection(
        apiKey: String,
        model: String,
        baseUrl: String
    ): ConnectionTestResult {
        if (apiKey.isBlank() || baseUrl.isBlank()) {
            L.w("testConnection aborted reason=missing_key_or_url")
            return ConnectionTestResult(success = false, message = "API Key 和接口地址不能为空")
        }
        return try {
            // normalizeBaseUrl 含脏数据拦截 + HttpsTrustGuard.enforce；buildBearerRequest 同在 try 内防异常泄露明文 Key
            val url = configResolver.normalizeBaseUrl(baseUrl)
            val request = OpenAiChatWire.buildBearerRequest(
                url, apiKey, OpenAiChatWire.minimalProbeBody(model.ifBlank { AppConfig.DEFAULT_MODEL })
            )
            val respBody = CancellableHttpTransport.executeWithCode(client, request)
            val root = json.parseToJsonElement(respBody.body).jsonObject
            val choices = root["choices"]?.takeIf { it !is JsonNull }
            if (choices != null) {
                ConnectionTestResult(success = true, resolvedUrl = url)
            } else {
                L.w("testConnection failed reason=invalid_response")
                ConnectionTestResult(success = false, message = "接口返回异常，请检查模型名称是否正确")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderFailureException) {
            L.w("testConnection failed reason=${e.failure.kind::class.simpleName}")
            ConnectionTestResult(success = false, message = e.failure.message)
        } catch (e: CancellableHttpTransport.HttpCodeException) {
            L.w("testConnection failed reason=http_code http_code=${e.code}")
            val message = when (e.code) {
                401 -> "API Key 无效，请检查密钥"
                403 -> "没有权限访问该接口，请检查 API Key 权限"
                429 -> "请求过于频繁，请稍后再试"
                in 500..599 -> "供应商服务异常，请稍后再试"
                // 404 / 400 多半是路径或模型名不对：地址已在保存时收敛，让用户核对端点与模型名
                else -> "连接失败，请检查接口地址与模型名称"
            }
            ConnectionTestResult(success = false, message = message)
        } catch (e: Exception) {
            val failure = ProviderFailure.fromThrowable(e)
            L.w("testConnection failed reason=${failure.kind::class.simpleName} cause=${e.javaClass.simpleName}")
            ConnectionTestResult(success = false, message = failure.message)
        }
    }

    /** 构造单次生成请求：地址与鉴权来自冻结快照，thinking 字段由 [enableThinking] 与 [thinkingShapeIndex] 决定。 */
    private fun requestFor(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        stream: Boolean,
        enableThinking: Boolean,
        thinkingShapeIndex: Int,
        escalatedFromDirect: Boolean = false,
        imageCount: Int = 0,
        imageAttachments: List<InlineImageAttachment> = emptyList()
    ): Request {
        require(imageAttachments.size == imageCount) {
            "imageCount metadata ($imageCount) diverged from imageAttachments (${imageAttachments.size})"
        }
        return OpenAiChatWire.buildRequest(
            config,
            OpenAiChatWire.buildRequestBody(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature,
                stream = stream,
                enableThinking = enableThinking,
                thinkingShapeIndex = thinkingShapeIndex,
                escalatedFromDirect = escalatedFromDirect,
                imageAttachments = imageAttachments
            )
        )
    }

    companion object {
        /** HTTP 200 非 SSE JSON 响应探测缓冲上限，防止异常大响应撑爆内存 */
        private const val MAX_NON_SSE_PROBE_CHARS = 65_536
    }
}
