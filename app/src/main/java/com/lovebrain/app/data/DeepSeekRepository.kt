package com.lovebrain.app.data

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.model.ApiStats
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.CostScope
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderFailureException
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.UsageCostEvent
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * [AiGateway] 端口的实现与这一层的装配者。
 * - 流式请求使用 callbackFlow + enqueue，协程取消时自动中断网络请求。
 * - JSON 解析使用 kotlinx.serialization，Kotlin 默认值正确生效。
 * - 内置请求统计计数器（线程安全 AtomicInteger/AtomicLong），摘要进日志（logStatsSummary）。
 *
 * 自己只留两件事：**端口的实现**（generateStream / generateRawWithMetadata / testConnection，
 * 外加 thinking 降级链与协程取消、背压的接线）与**对外的门面**（工单身份、统计与计费事件）。
 * 四个各有变化理由的协作者：
 * - [ProviderConfigResolver]：一张工单怎样冻结成一个请求的身份（含地址准入）；
 * - [ApiUsageTracker]：用量计数与计费口径；
 * - [OpenAiChatWire]：OpenAI 兼容协议的读写与错误词汇；
 * - [CancellableHttpTransport]：一次 HTTP 交换的可取消执行。
 */
class DeepSeekRepository(securePrefs: SecurePrefs) : AiGateway {

    /** 工单身份 → 不可变请求配置快照（含地址准入），判据全在它里面 */
    private val configResolver = ProviderConfigResolver(securePrefs)

    /** 请求计数、token 用量与双条件计费；构造时即从持久化存储恢复统计 */
    private val usageTracker = ApiUsageTracker(securePrefs)

    /**
     * 非流式（经验提取 / 画像 / 连接探测）用的客户端：读超时保持全局固定
     * [AppConfig.READ_TIMEOUT_SEC]——这一档**故意不跟着工单的超时档位走**：改动面要可控。
     * 那些任务都在后台跑、没有"用户对着转圈"的
     * 体感压力，把它们一起放开只会让后台队列在坏服务上挂得更久。
     */
    private val client = CancellableHttpTransport.client(AppConfig.READ_TIMEOUT_SEC)

    // 流式客户端**不再是一颗固定的 120 秒**：每轮按这张工单冻结的档位向
    // `CancellableHttpTransport.streamClient(...)` 要（档位白名单见 `GenerationTimeoutTier`，
    // 默认档 120 秒与旧的 `AppConfig.STREAM_READ_TIMEOUT_SEC` 逐字相同）。见 generateStream 里那一行。

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    // ═══════════ 工单系统门面（委托 [ProviderConfigResolver]） ═══════════

    /** 获取所有工单列表 */
    fun getAllTickets(): List<ProviderTicket> = configResolver.allTickets()

    /** 获取激活工单 */
    fun getActiveTicket(): ProviderTicket? = configResolver.activeTicket()

    /** 获取激活工单的 API Key */
    fun getActiveApiKey(): String? = configResolver.activeApiKey()

    /** 获取激活工单绑定的模型名（一工单 = 一模型） */
    fun getActiveModel(): String? = configResolver.activeModel()

    /**
     * 设置激活工单
     * @param ticketId 工单 ID
     */
    fun activateTicket(ticketId: String) {
        configResolver.activateTicket(ticketId)
    }

    /**
     * 公开快照入口——供 GenerationEngine 在整轮生成开始时冻结 Provider 身份。
     * 后续所有 retry attempt 使用同一个 ProviderRequestConfig，不因用户切工单而漂移。
     * 返回 null = 配置不完整（调用方负责处理）。
     */
    override fun snapshotProviderConfig(): ProviderRequestConfig? =
        try { configResolver.resolveActive() } catch (e: IllegalArgumentException) { null }

    /**
     * 按 GenerationInput 里冻结的 ticketId 取请求配置。
     *
     * 与 [snapshotProviderConfig] 的区别是它绝不回读 activeTicketId：
     * 用户中途换工单时这里返回的是**冻结时那张工单**的配置，
     * Engine 再用非敏感字段比对，任何一项对不上就失败，而不是悄悄换供应商发请求。
     */
    override fun configForTicket(ticketId: String): ProviderRequestConfig? =
        try { configResolver.resolveFor(ticketId) } catch (e: IllegalArgumentException) { null }

    // ═══════════ 统计与计费门面（委托 [ApiUsageTracker]） ═══════════

    /** 计费事件流（双条件命中后 tryEmit；VM 订阅聚合） */
    override val costEvents: Flow<UsageCostEvent> = usageTracker.costEvents

    override fun apiStats(): ApiStats = usageTracker.stats

    /** 从持久化存储恢复统计数据 */
    fun restoreStats() = usageTracker.restoreStats()

    /** 输出统计摘要到日志（每次生成后调用） */
    fun logStatsSummary() = usageTracker.logStatsSummary()

    // ═══════════ 流式生成（主生成用） ═══════════

    /**
     * 流式 chat completion：解析冻结配置 → 驱动 thinking 降级链 → 逐块发射事件。
     *
     * 降级链只在用户显式开启思考模式时才可能触发（见 [effectiveThinking]）：
     * 供应商拒收当前 thinking wire shape 时换下一种重发，四种都被拒则按参数不支持失败。
     * 重发是安全的——拒收发生在读响应头时，此时还没有任何 token 发给调用方。
     *
     * @param config 请求级不可变配置快照。传 null 时内部自行 resolve。
     */
    override fun generateStream(
        systemPrompt: String,
        userPrompt: String,
        thinkingOverride: Int?,
        config: ProviderRequestConfig?
    ): Flow<StreamEvent> = flow {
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
            // 区分具体缺失项给精确提示
            val ticket = configResolver.activeTicket()
            emit(
                StreamEvent.Error(
                    when {
                        ticket == null -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "请先配置一个模型供应商")
                        ticket.id.isNullOrBlank() -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "工单 ID 无效，请重新激活")
                        ticket.baseUrl.isNullOrBlank() -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "接口地址未填写，请在设置中补充")
                        ticket.model.isNullOrBlank() -> ProviderFailure(
                            ReplyFailureKind.ProviderMissing, "模型名称未配置，请在设置中补充")
                        else -> ProviderFailure(
                            ReplyFailureKind.Auth, "API Key 缺失，请检查工单配置")
                    },
                    ""
                )
            )
            return@flow
        }

        var shape = 0
        while (true) {
            // 降级重试是同一次生成内的续发，不是一次新的用户请求：只记一次请求
            if (shape == 0) usageTracker.startRequest()
            var retryShape: Int? = null
            streamOnce(resolvedConfig, systemPrompt, userPrompt, thinkingOverride, shape).collect { event ->
                val next = (event as? StreamEvent.Error)?.failure
                    ?.takeIf { it.thinkingParamRejected }
                    ?.let { OpenAiChatWire.nextThinkingShape(shape) }
                if (next == null) {
                    emit(event)
                } else {
                    // 这个错误不外发：换一种 wire shape 重发，对调用方而言生成仍在进行
                    retryShape = next
                }
            }
            val next = retryShape ?: return@flow
            shape = next
            L.w("thinking 参数被拒收，降级到 wire shape=$shape 重试")
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 发一次流式请求。使用 callbackFlow + enqueue 实现：
     * - 协程取消时自动 call.cancel()，中断网络请求
     * - 逐块发射 StreamEvent.Chunk
     * - 流结束后发射 StreamEvent.Complete（含完整累积文本）
     *
     * 拒收 thinking 参数时发射带 `thinkingParamRejected` 的 Error，是否换 shape 重发由 [generateStream] 决定。
     */
    private fun streamOnce(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        thinkingOverride: Int?,
        thinkingShapeIndex: Int
    ): Flow<StreamEvent> = callbackFlow {
        val request = requestFor(
            config, systemPrompt, userPrompt, AppConfig.TEMPERATURE_MAIN,
            stream = true, effectiveThinking(config, thinkingOverride), thinkingShapeIndex
        )
        val call = CancellableHttpTransport.streamClient(config.streamReadTimeoutSec).newCall(request)
        val accumulated = StringBuilder()
        val t2 = System.currentTimeMillis()
        L.w("PERF t2 request enqueued")

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (call.isCanceled()) return // 主动取消，不报错
                usageTracker.recordFailure()
                // 日志脱敏，只记 host 和消息长度
                L.w("API onFailure host=${request.url.host} msgLen=${e.message?.length}")
                trySend(StreamEvent.Error(classifyApiError(e.message ?: ""), accumulated.toString()))
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    when {
                        resp.code == 401 -> {
                            usageTracker.recordFailure()
                            trySend(StreamEvent.Error(ProviderFailure(ReplyFailureKind.Auth), ""))
                            close()
                            return
                        }
                        resp.code == 429 -> {
                            usageTracker.recordFailure()
                            trySend(StreamEvent.Error(ProviderFailure(ReplyFailureKind.RateLimited), ""))
                            close()
                            return
                        }
                        !resp.isSuccessful -> {
                            usageTracker.recordFailure()
                            val errBody = resp.body?.string()?.take(500) ?: ""
                            // 日志脱敏，响应体只记长度
                            L.w("API error code=${resp.code} bodyLen=${errBody.length}")
                            trySend(StreamEvent.Error(classifyApiError(errBody, resp.code), ""))
                            close()
                            return
                        }
                    }

                    var streamUsage: com.lovebrain.app.model.StreamUsage? = null
                    try {
                        val source = resp.body?.source()
                            ?: throw IllegalStateException("响应体为空")
                        var firstChunkLogged = false
                        while (!call.isCanceled()) {
                            val line = source.readUtf8Line() ?: break

                            val payload = OpenAiChatWire.sseDataPayload(line) ?: continue
                            if (payload == OpenAiChatWire.SSE_DONE) break

                            val chunkContent = runCatching {
                                val frame = OpenAiChatWire.parseChunk(payload)
                                // 流式末尾带 usage 的 chunk（include_usage=true 时最后一条）
                                // logUsage 使用请求开始时冻结的 config + FOREGROUND scope
                                val usageRoot = frame.usageRoot
                                if (usageRoot != null) streamUsage = usageTracker.logUsage(
                                    usageRoot, config, CostScope.FOREGROUND
                                )
                                frame.content
                            }.getOrNull()

                            if (!chunkContent.isNullOrEmpty()) {
                                if (!firstChunkLogged) {
                                    firstChunkLogged = true
                                    L.w("PERF t3 first chunk (+${System.currentTimeMillis() - t2}ms)")
                                }
                                accumulated.append(chunkContent)
                                // 高频逐 token 发射，trySend 在 channel 满时静默丢弃导致丢字；
                                // trySendBlocking 在 IO 线程阻塞等待消费者，背压正确传导
                                trySendBlocking(StreamEvent.Chunk(chunkContent))
                            }
                        }

                        if (!call.isCanceled()) {
                            usageTracker.recordSuccess()
                            L.w("PERF t4 stream complete (+${System.currentTimeMillis() - t2}ms, ${accumulated.length} chars)")
                            L.w("API stats: ${usageTracker.stats}")
                            logStatsSummary()
                            // 流结束发射完整文本和 usage，同样用 trySendBlocking 防背压丢字
                            trySendBlocking(StreamEvent.Complete(accumulated.toString(), streamUsage))
                        }
                    } catch (e: Exception) {
                        if (!call.isCanceled()) {
                            usageTracker.recordFailure()
                            // 日志脱敏，只记消息长度
                            L.w("API stream error msgLen=${e.message?.length}")
                            trySend(StreamEvent.Error(
                                classifyApiError(e.message ?: ""),
                                accumulated.toString()
                            ))
                        }
                        streamUsage = null
                    }
                    close()
                }
            }
        })

        // 必须放在 callbackFlow 最后一行：挂起直到 flow 被取消，取消时中断网络请求
        awaitClose { call.cancel() }
    }

    // ═══════════ 非流式生成（辅助任务用） ═══════════

    override suspend fun generateRaw(systemPrompt: String, userPrompt: String): String {
        val config = try { configResolver.resolveActive() } catch (_: IllegalArgumentException) { return "" }
            ?: return ""
        return generateRaw(config, systemPrompt, userPrompt)
    }

    override suspend fun generateRawWithMetadata(
        systemPrompt: String,
        userPrompt: String,
        config: ProviderRequestConfig?
    ): RawGenerationResult {
        val resolved = config ?: try { configResolver.resolveActive() } catch (e: IllegalArgumentException) {
            return RawGenerationResult(content = "", finishReason = null, error = e)
        } ?: return RawGenerationResult(content = "", finishReason = null)
        return generateRawWithMetadata(resolved, systemPrompt, userPrompt)
    }

    /**
     * 接受外部冻结 config 的 generateRaw overload。
     * 供调用方在已持有 config 快照时复用，确保请求身份一致。
     */
    suspend fun generateRaw(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String
    ): String = generateRawWithMetadata(config, systemPrompt, userPrompt).content

    /**
     * 带元数据的非流式生成——返回 content + finish_reason。thinking 降级链与流式同一条规则，
     * 只是这里能直接拿到 typed 异常，顺序写即可。
     *
     * finish_reason 可能值（OpenAI 兼容规范）：
     * - "stop"：正常结束
     * - "length"：达到 max_tokens 导致截断
     * - "content_filter"：安全过滤
     * - null / 其他：未知
     *
     * 供画像 reflect 等需要判断是否截断的调用方使用。
     * 传统 generateRaw 委托此方法，只取 content。
     */
    suspend fun generateRawWithMetadata(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String
    ): RawGenerationResult {
        // 降级重试是同一次生成内的续发，不是一次新的用户请求：只记一次请求
        usageTracker.countRequest()
        var shape = 0
        while (true) {
            val request = requestFor(
                config, systemPrompt, userPrompt, AppConfig.TEMPERATURE_RAW,
                stream = false, effectiveThinking(config, thinkingOverride = null), shape
            )
            // CancellationException 必须重新抛出，不计入 failCount
            val attempt = try {
                val respBody = CancellableHttpTransport.execute(client, request)
                val root = json.parseToJsonElement(respBody).jsonObject
                // 统计 token 用量 + 计费使用请求开始时冻结的 config + BACKGROUND scope
                val usage = usageTracker.logUsage(root, config, CostScope.BACKGROUND)
                val choice = root["choices"]?.jsonArray?.get(0)?.jsonObject
                val content = choice
                    ?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.content ?: ""
                val finishReason = choice?.get("finish_reason")?.let {
                    if (it is kotlinx.serialization.json.JsonNull) null
                    else it.jsonPrimitive.content
                }
                usageTracker.recordSuccess()
                return RawGenerationResult(content = content, finishReason = finishReason, usage = usage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                usageTracker.recordFailure()
                ProviderFailure.fromThrowable(e)
            }
            val next = attempt.takeIf { it.thinkingParamRejected }
                ?.let { OpenAiChatWire.nextThinkingShape(shape) }
            // 降级链用尽：把分类后的失败原样交给调用方（它按 kind 决定控制流）
            if (next == null) return RawGenerationResult(content = "", finishReason = null, error = ProviderFailureException(attempt))
            shape = next
            L.w("thinking 参数被拒收，降级到 wire shape=$shape 重试")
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
            return ConnectionTestResult(success = false, message = "API Key 和接口地址不能为空")
        }
        // normalizeBaseUrl 含脏数据拦截 + HttpsTrustGuard.enforce
        val url = try {
            configResolver.normalizeBaseUrl(baseUrl)
        } catch (e: IllegalArgumentException) {
            return ConnectionTestResult(success = false, message = e.message)
        }

        val request = OpenAiChatWire.buildBearerRequest(
            url, apiKey, OpenAiChatWire.minimalProbeBody(model.ifBlank { AppConfig.DEFAULT_MODEL })
        )
        return try {
            val respBody = CancellableHttpTransport.executeWithCode(client, request)
            val root = json.parseToJsonElement(respBody.body).jsonObject
            if (root["choices"] != null) {
                ConnectionTestResult(success = true, resolvedUrl = url)
            } else {
                ConnectionTestResult(success = false, message = "接口返回异常，请检查模型名称是否正确")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CancellableHttpTransport.HttpCodeException) {
            val message = when (e.code) {
                401 -> "API Key 无效，请检查密钥"
                403 -> "没有权限访问该接口，请检查 API Key 权限"
                429 -> "请求过于频繁，请稍后再试"
                in 500..599 -> "供应商服务异常（${e.code}），请稍后再试"
                // 404 / 400 多半是路径或模型名不对：地址已在保存时收敛，让用户核对端点与模型名
                else -> "连接失败（${e.code}），请检查接口地址与模型名称"
            }
            ConnectionTestResult(success = false, message = message)
        } catch (e: Exception) {
            ConnectionTestResult(success = false, message = classifyApiError(e.message ?: "").message)
        }
    }

    // ═══════════ 协议构造门面（委托 [OpenAiChatWire]，测试与调用点用的签名不变） ═══════════

    /** 这次请求实际生效的思考模式：调用方的 override 优先，否则取冻结快照里的值；非法值夹回 0/1。 */
    private fun effectiveThinking(config: ProviderRequestConfig, thinkingOverride: Int?): Int =
        (thinkingOverride ?: config.thinkingMode).coerceIn(0, 1)

    /** 一次生成请求：地址与鉴权来自冻结快照，thinking 族字段由 [effectiveThinking] 与 [thinkingShapeIndex] 决定。 */
    private fun requestFor(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        stream: Boolean,
        thinking: Int,
        thinkingShapeIndex: Int
    ): Request = buildRequestWithConfig(
        config,
        buildRequestBodyWithConfig(config, systemPrompt, userPrompt, temperature, stream, thinking, thinkingShapeIndex)
    )

    /**
     * 使用冻结的 [config] 构建请求体，禁止再读取实时工单/模型/thinkingMode。
     * model 来自 config.model，thinkingMode 来自 config.thinkingMode（thinkingOverride 优先）。
     */
    internal fun buildRequestBodyWithConfig(
        config: ProviderRequestConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        stream: Boolean,
        thinkingOverride: Int? = null,
        thinkingShapeIndex: Int = 0
    ): String = OpenAiChatWire.buildRequestBody(
        config, systemPrompt, userPrompt, temperature, stream, thinkingOverride, thinkingShapeIndex
    )

    /**
     * 使用冻结的 [config] 构建请求，禁止再读取实时工单。
     * URL 来自 config.baseUrl（已在 resolve 阶段 normalize），Authorization 来自 config.apiKey。
     */
    internal fun buildRequestWithConfig(config: ProviderRequestConfig, body: String): Request =
        OpenAiChatWire.buildRequest(config, body)

    companion object {

        /**
         * 全仓唯一的错误分类出口（实现委托 [OpenAiChatWire.classifyApiError]，判据只有一份）：
         * 把供应商/网络的原始响应读成一个 typed [ProviderFailure]。
         *
         * 供应商的英文词汇只在那里被解释一次；下游按 kind 决定控制流、按 message 展示，
         * 不从字符串前缀或异常 message 反推类型。
         * 英文原文保留在 logcat（L.w）供排查，不作为 UI 输入。
         */
        internal fun classifyApiError(raw: String, code: Int = 0): ProviderFailure =
            OpenAiChatWire.classifyApiError(raw, code)
    }
}
