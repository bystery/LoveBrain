package com.lovebrain.app.domain.usecase

import com.lovebrain.app.AppConfig
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.ChatStyleRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ProfileInput
import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.ChatStyle
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.SelectedModel
import com.lovebrain.app.model.ShareGenerationOutcome
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.ShareGenerationResult
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.model.VisionParseOutcome
import com.lovebrain.app.model.VisionParseRequest
import com.lovebrain.app.util.IncrementalJsonCandidates
import com.lovebrain.app.util.L
import com.lovebrain.app.util.StreamedReplyPartial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

private fun Double.toUsageMicros(): Long = (this * 1_000_000.0).roundToLong()

private val StreamUsage?.amountMicros: Long? get() = this?.costYuan?.toUsageMicros()
private val StreamUsage?.currency: String? get() = this?.costYuan?.let { "CNY" }

/** 模型输出解析失败的脱敏元日志：只记任务名、异常类名与原文长度，正文与用户输入一律不落日志 */
private fun logParseFailure(task: String, raw: String, e: Exception) {
    L.w("parse failed task=$task cause=${e.javaClass.simpleName} rawLen=${raw.length}")
}

private fun ReplyFailureKind.logTag(): String = when (this) {
    is ReplyFailureKind.Unknown -> "Unknown"
    else -> javaClass.simpleName
}

/** 后台/非流式 AI 任务失败的脱敏元日志：只记任务名、失败分类与异常类名，正文、错误文案与用户输入一律不落日志 */
private fun logTaskFailure(task: String, kind: ReplyFailureKind? = null, cause: Throwable? = null) {
    val kindTag = kind?.logTag() ?: cause?.javaClass?.simpleName ?: "none"
    val causeTag = cause?.javaClass?.simpleName ?: "none"
    L.w("task failed task=$task kind=$kindTag cause=$causeTag")
}

/**
 * 一轮流式收集的完整结果。Why 非空哨兵：[withTimeoutOrNull] 用 null 表示超时，
 * 块内必须交出一个永不为 null 的值，"超时"与"流正常结束"才分得开。
 */
private data class StreamOutcome(
    val firstTokenMs: Long?,
    val fullText: String,
    val usage: StreamUsage?,
    val streamFailure: ProviderFailure?
)

/**
 * 01_reply 预算块（拼装 + 收流）的三种结局。[StreamOutcome] 只覆盖「收流完成」；
 * Prompt 资产/入参失败原先靠块外提前 return，纳入预算后必须作为值交出来，
 * 否则会被 withTimeoutOrNull 的 null（专属「超时」）吞掉。
 */
private sealed interface ReplyPreparation {
    data class Streamed(val outcome: StreamOutcome) : ReplyPreparation
    data class Failed(val message: String, val kind: ReplyFailureKind) : ReplyPreparation
}

private sealed interface RawAiTaskOutcome<out T> {
    data class Success<T>(val value: T, val usage: UsageEntry) : RawAiTaskOutcome<T>
    data class Failure(val message: String, val kind: ReplyFailureKind) : RawAiTaskOutcome<Nothing>
}

/** 非流式 AI 任务的统一执行入口：绑定工单超时档位、思考开关、温度、响应解析与脱敏错误日志。 */
private suspend fun <T> executeRawAiTask(
    task: String,
    gateway: AiGateway,
    clock: Clock,
    config: ProviderRequestConfig,
    systemPrompt: String,
    userPrompt: String,
    enableThinking: Boolean,
    imageAttachments: List<InlineImageAttachment> = emptyList(),
    temperature: Double? = null,
    usageId: String,
    personId: PersonId?,
    personDisplayLabel: String = "",
    providerId: ProviderId = ProviderId(config.ticketId),
    modelName: String = config.model,
    kind: UsageKind = UsageKind.MEMORY,
    trackElapsedAsFirstToken: Boolean = false,
    usageRepository: UsageRepository,
    parse: (rawContent: String, nowMs: Long) -> T
): RawAiTaskOutcome<T> {
    val startedMs = clock.epochMs()
    val raw = try {
        withTimeoutOrNull(config.generateTimeoutMs) {
            gateway.generateRawWithMetadata(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                config = config,
                enableThinking = enableThinking,
                imageAttachments = imageAttachments,
                temperature = temperature
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val failure = ProviderFailure.fromThrowable(e)
        logTaskFailure(task, failure.kind, e)
        return RawAiTaskOutcome.Failure(failure.message, failure.kind)
    }
    if (raw == null) {
        logTaskFailure(task, ReplyFailureKind.Timeout)
        return RawAiTaskOutcome.Failure(ReplyFailureKind.Timeout.userMessage, ReplyFailureKind.Timeout)
    }
    val now = clock.epochMs()
    val usage = UsageEntry(
        id = usageId,
        personId = personId,
        personDisplayLabel = personDisplayLabel,
        providerId = providerId,
        providerName = config.providerName,
        modelName = modelName,
        kind = kind,
        source = UsageSource.MODEL_RESPONSE,
        epochMillis = now,
        amountMicros = raw.usage.amountMicros,
        currency = raw.usage.currency,
        firstTokenMillis = if (trackElapsedAsFirstToken) (now - startedMs).coerceAtLeast(0L) else null
    )
    suspend fun fail(failure: ProviderFailure, cause: Throwable? = null): RawAiTaskOutcome.Failure {
        if (raw.usage != null) {
            val recorded = usageRepository.record(usage)
            if (recorded is CommitResult.Failure) {
                return RawAiTaskOutcome.Failure(recorded.message, ReplyFailureKind.Storage)
            }
        }
        if (task != "04_bg_facts" && task != "05_bg_profile") {
            logTaskFailure(task, failure.kind, cause)
        }
        return RawAiTaskOutcome.Failure(failure.message, failure.kind)
    }

    val failure = when {
        raw.error is CancellationException -> throw raw.error
        raw.error != null -> ProviderFailure.fromThrowable(raw.error)
        raw.isContentFiltered -> ProviderFailure(ReplyFailureKind.ContentFiltered)
        !raw.isSuccess || raw.isTruncatedByTokenLimit -> ProviderFailure(ReplyFailureKind.Parse)
        else -> null
    }
    if (failure != null) return fail(failure, raw.error)
    val parsed = try {
        parse(raw.content, now)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logParseFailure(task, raw.content, e)
        return fail(ProviderFailure(ReplyFailureKind.Parse))
    }
    return RawAiTaskOutcome.Success(parsed, usage)
}

class SelectThemeUseCase(private val repository: ThemeRepository) {
    suspend operator fun invoke(theme: ThemeId): CommitResult = repository.select(theme)
}

class SelectChatStyleUseCase(private val repository: ChatStyleRepository) {
    suspend operator fun invoke(style: ChatStyle): CommitResult = repository.select(style)
}

class SavePersonUseCase(private val repository: KnowledgeRepository) {
    suspend operator fun invoke(draft: PersonDraft, original: PersonDraft? = null): CommitResult {
        val clean = draft.copy(
            name = draft.name.trim(),
            ageText = draft.ageText.trim(),
            city = draft.city.trim(),
            job = draft.job.trim()
        )
        if (clean.name.isBlank()) return CommitResult.Failure("人物昵称不能为空")
        if (clean.ageText.isNotEmpty() && (clean.ageText.toIntOrNull()?.let { it in 1..120 } != true)) {
            return CommitResult.Failure("请输入 1–120 之间的年龄，或留空。")
        }
        return repository.savePerson(clean, markManual = true, original = original)
    }
}

private const val MEDIA_READ_FAILED_MESSAGE = "读取聊天图片失败，请重新上传后再试"
private const val VISION_PARSE_FAILED_MESSAGE = "图片解析失败，请稍后重试"
private const val SCREENSHOT_PLACEHOLDER_TEXT = "[图片]"

/**
 * 01_reply 纯文本消息格式化：带图消息只拼入解析/用户编辑后的文本（优先 mediaSummary，
 * 其次非空非 "[图片]" 的 text），绝不把原图或占位符发给主回复模型。
 *
 * 图片看图解析文本（mediaSummary）用中性标识 `[图片记录]` 直接承接：06_vision_parse 的输出
 * 内部自带 `对方：/我：` 发言人标注，外层再强加 USER/PARTNER 前缀会覆盖内部视角，导致
 * 01_reply 把截图里"我"刚说的话当成对方说的（Bug 3），发言人视角一律以文本内部标注为准。
 * 无解析摘要、仅用户手输文本的带图消息仍保留发言人前缀，避免丢掉归属信息。
 */
internal fun formatChatMessageForPrompt(msg: CapturedMessage): String {
    if (!msg.hasMedia) return msg.text
    val summary = msg.mediaSummary?.trim()?.takeIf { it.isNotEmpty() && it != SCREENSHOT_PLACEHOLDER_TEXT }
    if (summary != null) return "${PromptComposer.MEDIA_RECORD_PREFIX} $summary"
    val editedText = msg.text.trim().takeIf { it.isNotEmpty() && it != SCREENSHOT_PLACEHOLDER_TEXT }
        ?: return ""
    val speaker = if (msg.role == MessageRole.SELF) "USER" else "PARTNER"
    return "$speaker: $editedText"
}

private fun detectImageMimeType(bytes: ByteArray): String = when {
    bytes.size >= 4 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() -> "image/png"
    bytes.size >= 12 &&
        bytes[0] == 0x52.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x46.toByte() &&
        bytes[8] == 0x57.toByte() &&
        bytes[9] == 0x45.toByte() &&
        bytes[10] == 0x42.toByte() &&
        bytes[11] == 0x50.toByte() -> "image/webp"
    else -> "image/jpeg"
}

/** 裁剪 06_vision_parse 输出并剥离最外层 Markdown 代码围栏，保留多行对话结构。 */
internal fun sanitizeVisionOutput(raw: String): String {
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
    if (normalized.isEmpty()) return ""
    val lines = normalized.split('\n')
    if (lines.size >= 2 && lines.first().trim().startsWith("```") && lines.last().trim() == "```") {
        return lines.subList(1, lines.lastIndex).joinToString("\n").trim()
    }
    return normalized
}

/** 场景 1（01_reply）：纯文本流式生成候选，完整校验后原子提交候选与账本。 */
class GenerateReplyUseCase(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val commits: GenerationCommitRepository,
    private val clock: Clock,
    private val usageRepository: UsageRepository,
    private val promptDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    suspend operator fun invoke(
        request: GenerationRequest,
        onPartialCandidate: suspend (StreamedReplyPartial) -> Unit = {},
        onCandidate: suspend (ReplyCandidate) -> Unit = {}
    ): GenerationOutcome {
        require(request.kind == UsageKind.REPLY)
        if (request.messages.isEmpty()) {
            return GenerationOutcome.Failure("请先添加对方消息再生成", ReplyFailureKind.Parse)
        }
        val config = gateway.configForTicket(request.selectedModel.providerId.value)
            ?: return GenerationOutcome.Failure(
                ReplyFailureKind.ProviderMissing.userMessage,
                ReplyFailureKind.ProviderMissing
            )

        val startedMs = clock.epochMs()
        val parser = IncrementalJsonCandidates()
        val streamed = mutableListOf<ReplyCandidate>()
        val streamedKeys = mutableSetOf<String>()
        val streamedIndices = mutableSetOf<Int>()
        val streamedTexts = mutableSetOf<String>()
        var invalidChunk: SerializationException? = null

        val formattedMessages = request.messages.map(::formatChatMessageForPrompt)
        // buildReplyPayload 内部同步读取本地 Prompt 资产，放在 IO 线程且不计入网络流超时预算，
        // 避免在 Main.immediate 上做磁盘 IO，也不让极短网络超时与本地资产读取竞态。
        val payload = try {
            withContext(promptDispatcher) {
                promptComposer.buildReplyPayload(
                    chatMessages = formattedMessages,
                    style = request.chatStyle,
                    selfProfile = request.selfProfileSummary,
                    partnerProfile = request.partnerProfileSummary,
                    recentContext = request.recentContextSummary,
                    historyLines = request.historyLines,
                    remark = request.advisorNote,
                    intention = request.persistentIntention,
                    supplementLines = request.supplementLines
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PromptAssetMissingException) {
            return GenerationOutcome.Failure(
                ReplyFailureKind.PromptRead.userMessage, ReplyFailureKind.PromptRead
            )
        } catch (e: IllegalArgumentException) {
            return GenerationOutcome.Failure(
                e.message ?: ReplyFailureKind.Parse.userMessage, ReplyFailureKind.Parse
            )
        } catch (e: Exception) {
            val failure = ProviderFailure.fromThrowable(e)
            logTaskFailure("01_reply", failure.kind, e)
            return GenerationOutcome.Failure(failure.message, failure.kind)
        }

        // Why withTimeoutOrNull 而不是 withTimeout + catch：外部取消与整轮超时都抛
        // TimeoutCancellationException 的近亲，靠异常类型分不开；返回 null 只对应超时这一种结果，
        // 外部 CancellationException 原样穿透 collect，不会被误报成超时。
        // 读超时只管断流，管不住慢滴水（每隔几十秒来一个字符的 SSE 永远不触发 OkHttp readTimeout），
        // 整轮必须另有一次总时长封顶，否则前台槽位会被一条慢流永久占住。
        val collected: ReplyPreparation? = try {
            withTimeoutOrNull(config.generateTimeoutMs) {
                var firstTokenMs: Long? = null
                var fullText = ""
                var usage: StreamUsage? = null
                var streamFailure: ProviderFailure? = null
                gateway.generateStream(
                    systemPrompt = payload.system,
                    userPrompt = payload.user,
                    enableThinking = false,
                    config = config,
                    temperature = AppConfig.TEMPERATURE_MAIN
                ).collect { event ->
                    when (event) {
                        is StreamEvent.Chunk -> {
                            if (firstTokenMs == null) firstTokenMs = (clock.epochMs() - startedMs).coerceAtLeast(0L)
                            if (invalidChunk == null) {
                                val closedInChunk = mutableListOf<ReplyCandidate>()
                                try {
                                    parser.feed(
                                        chunk = event.text,
                                        onPartial = { partial ->
                                            // 已闭合并发布的卡片不再回吐 partial：JSON 重复 key
                                            // 时后值更短，回吐会让 UI 已逐字显示的文本倒退
                                            if (partial.key !in streamedKeys && partial.index !in streamedIndices) {
                                                onPartialCandidate(partial)
                                            }
                                        },
                                        onCandidate = { card ->
                                            if (card.text.isNotBlank() &&
                                                card.key !in streamedKeys &&
                                                card.index !in streamedIndices &&
                                                streamedTexts.add(PromptComposer.normalizedReplyText(card.text))
                                            ) {
                                                streamedKeys.add(card.key)
                                                streamedIndices.add(card.index)
                                                val candidate = promptComposer.replyCandidate(
                                                    index = card.index,
                                                    key = card.key,
                                                    tag = card.tag,
                                                    text = card.text,
                                                    generationId = request.id,
                                                    personId = request.round.personId,
                                                    createdAtMillis = startedMs
                                                )
                                                streamed.add(candidate)
                                                closedInChunk.add(candidate)
                                            }
                                        }
                                    )
                                } catch (e: SerializationException) {
                                    // 收完响应以取得计费帧，再按解析失败结束本次生成。
                                    invalidChunk = e
                                }
                                for (candidate in closedInChunk) {
                                    onCandidate(candidate)
                                }
                            }
                        }
                        is StreamEvent.Complete -> {
                            fullText = event.fullText
                            usage = event.usage
                            // firstTokenMillis 只认真实流式首个 content chunk（Chunk 事件本身只在
                            // 非空 content 时发射），不从 usage 回填，避免非流式语义混入
                        }
                        is StreamEvent.Error -> {
                            streamFailure = event.failure
                        }
                    }
                }
                StreamOutcome(firstTokenMs, fullText, usage, streamFailure).let(ReplyPreparation::Streamed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = ProviderFailure.fromThrowable(e)
            logTaskFailure("01_reply", failure.kind, e)
            return GenerationOutcome.Failure(failure.message, failure.kind)
        }
        // null 专属「整轮超时」；Prompt 失败作为值带出，与超时、外部取消三者分得开
        val streamedOutcome = when (val prepared = collected) {
            null -> return GenerationOutcome.Failure(ReplyFailureKind.Timeout.userMessage, ReplyFailureKind.Timeout)
            is ReplyPreparation.Failed -> return GenerationOutcome.Failure(prepared.message, prepared.kind)
            is ReplyPreparation.Streamed -> prepared.outcome
        }
        val (firstTokenMs, fullText, streamUsage, streamFailure) = streamedOutcome

        streamFailure?.let {
            logTaskFailure("01_reply", it.kind)
            return GenerationOutcome.Failure(it.message, it.kind)
        }

        val now = clock.epochMs()
        val usage = UsageEntry(
            id = request.id.value,
            personId = request.round.personId,
            providerId = request.selectedModel.providerId,
            providerName = config.providerName,
            modelName = config.model,
            kind = UsageKind.REPLY,
            source = UsageSource.MODEL_RESPONSE,
            epochMillis = now,
            amountMicros = streamUsage.amountMicros,
            currency = streamUsage.currency,
            firstTokenMillis = firstTokenMs
        )
        val candidates = try {
            invalidChunk?.let { throw it }
            promptComposer.parseAndFlattenReply(
                rawJson = fullText,
                generationId = request.id,
                personId = request.round.personId,
                createdAtMillis = startedMs,
                streamed = streamed
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logParseFailure("01_reply", fullText, e)
            if (streamUsage != null) {
                val recorded = usageRepository.record(usage)
                if (recorded is CommitResult.Failure) {
                    return GenerationOutcome.Failure(recorded.message, ReplyFailureKind.Storage)
                }
            }
            return GenerationOutcome.Failure(
                ReplyFailureKind.Parse.userMessage,
                ReplyFailureKind.Parse
            )
        }

        val result = GenerationResult(
            generationId = request.id,
            candidates = candidates,
            usage = usage
        )
        return when (val committed = commits.completeReply(request, result)) {
            CommitResult.Success -> GenerationOutcome.Completed(result)
            is CommitResult.Failure -> GenerationOutcome.Failure(committed.message, ReplyFailureKind.Storage)
        }
    }
}

/**
 * 场景 6（06_vision_parse）：独立图片解析入口，将私密聊天截图转成纯文本对话摘要。
 *
 * 默认使用首页选定模型（[VisionParseRequest.selectedModel]），预留 [overrideModel] 以便后续
 * 独立切换视觉专用模型；用量归入 [UsageKind.MEMORY]（与 03_guide / 04_bg_facts / 05_bg_profile 同口径）。
 */
class ParseVisionUseCase(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val mediaStore: PrivateMediaStorePort,
    private val clock: Clock,
    private val usageRepository: UsageRepository,
    private val mediaDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private suspend fun loadImageAttachment(mediaKey: String): InlineImageAttachment? {
        if (!PrivateMediaKey.isChatMedia(mediaKey)) {
            L.w("vision parse rejected invalid chat media key")
            return null
        }
        return withContext(mediaDispatcher) {
            val bytes = mediaStore.readChatMediaBytes(mediaKey) ?: run {
                L.w("vision parse media read returned null")
                return@withContext null
            }
            if (bytes.isEmpty() || bytes.size.toLong() > PrivateMediaFormat.CHAT_IMAGE_LIMIT) {
                L.w("vision parse media size invalid bytes=${bytes.size}")
                return@withContext null
            }
            InlineImageAttachment(
                mimeType = detectImageMimeType(bytes),
                base64Data = Base64.getEncoder().encodeToString(bytes)
            )
        }
    }

    suspend operator fun invoke(
        request: VisionParseRequest,
        overrideModel: SelectedModel? = null
    ): VisionParseOutcome {
        val activeModel = overrideModel ?: request.selectedModel
        val config = gateway.configForTicket(activeModel.providerId.value)
            ?: return VisionParseOutcome.Failure(
                ReplyFailureKind.ProviderMissing.userMessage,
                ReplyFailureKind.ProviderMissing
            )

        val attachment = try {
            loadImageAttachment(request.mediaKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.w("vision parse media read failed cause=${e.javaClass.simpleName}")
            return VisionParseOutcome.Failure(MEDIA_READ_FAILED_MESSAGE, ReplyFailureKind.Storage)
        } ?: return VisionParseOutcome.Failure(MEDIA_READ_FAILED_MESSAGE, ReplyFailureKind.Storage)

        val payload = try {
            promptComposer.buildVisionParsePayload()
        } catch (e: PromptAssetMissingException) {
            return VisionParseOutcome.Failure(
                ReplyFailureKind.PromptRead.userMessage,
                ReplyFailureKind.PromptRead
            )
        }

        val raw = try {
            withTimeoutOrNull(config.generateTimeoutMs) {
                gateway.generateRawWithMetadata(
                    systemPrompt = payload.system,
                    userPrompt = payload.user,
                    config = config,
                    enableThinking = false,
                    imageAttachments = listOf(attachment),
                    temperature = AppConfig.TEMPERATURE_VISION
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = ProviderFailure.fromThrowable(e)
            val message = if (failure.kind is ReplyFailureKind.Unknown) {
                VISION_PARSE_FAILED_MESSAGE
            } else {
                failure.message
            }
            return VisionParseOutcome.Failure(message, failure.kind)
        }
        if (raw == null) {
            return VisionParseOutcome.Failure(
                ReplyFailureKind.Timeout.userMessage,
                ReplyFailureKind.Timeout
            )
        }

        val now = clock.epochMs()
        val usage = UsageEntry(
            id = "vision_${UUID.randomUUID()}",
            personId = request.personId,
            providerId = activeModel.providerId,
            providerName = config.providerName,
            modelName = config.model,
            kind = UsageKind.MEMORY,
            source = UsageSource.MODEL_RESPONSE,
            epochMillis = now,
            amountMicros = raw.usage.amountMicros,
            currency = raw.usage.currency,
            firstTokenMillis = null
        )

        suspend fun fail(message: String, kind: ReplyFailureKind): VisionParseOutcome.Failure {
            if (raw.usage != null) {
                val recorded = usageRepository.record(usage)
                if (recorded is CommitResult.Failure) {
                    return VisionParseOutcome.Failure(recorded.message, ReplyFailureKind.Storage)
                }
            }
            return VisionParseOutcome.Failure(message, kind)
        }

        if (raw.error is CancellationException) throw raw.error
        if (raw.error != null) {
            val failure = ProviderFailure.fromThrowable(raw.error)
            val message = if (failure.kind is ReplyFailureKind.Unknown) {
                VISION_PARSE_FAILED_MESSAGE
            } else {
                failure.message
            }
            return fail(message, failure.kind)
        }
        if (raw.isContentFiltered) {
            return fail(ReplyFailureKind.ContentFiltered.userMessage, ReplyFailureKind.ContentFiltered)
        }
        if (raw.isTruncatedByTokenLimit) {
            return fail("图片对话过长导致解析被截断，请裁切后重试", ReplyFailureKind.ContextTooLong)
        }
        if (!raw.isSuccess) {
            return fail("模型未返回有效的图片解析内容，请重试", ReplyFailureKind.Parse)
        }

        val cleaned = sanitizeVisionOutput(raw.content)
        if (cleaned.isEmpty()) {
            return fail("模型未返回有效的图片解析内容，请重试", ReplyFailureKind.Parse)
        }

        val recorded = usageRepository.record(usage)
        if (recorded is CommitResult.Failure) {
            return VisionParseOutcome.Failure(recorded.message, ReplyFailureKind.Storage)
        }
        return VisionParseOutcome.Completed(text = cleaned, usage = usage)
    }
}

/** 场景 2（02_share）：返回 >=8 条开场白+延伸路径；不入知识库、不增轮次，仅计入 UsageKind.SHARE */
class GenerateShareUseCase(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val commits: GenerationCommitRepository,
    private val clock: Clock,
    private val usageRepository: UsageRepository
) {
    suspend operator fun invoke(request: ShareGenerationRequest): ShareGenerationOutcome {
        val config = gateway.configForTicket(request.selectedModel.providerId.value)
            ?: return ShareGenerationOutcome.Failure(
                ReplyFailureKind.ProviderMissing.userMessage,
                ReplyFailureKind.ProviderMissing
            )

        val payload = try {
            promptComposer.buildSharePayload(
                material = request.material,
                shareTypes = request.shareTypes,
                shareStyles = request.shareStyles,
                shareGoals = request.shareGoals,
                selfProfile = request.selfProfileSummary,
                partnerProfile = request.partnerProfileSummary,
                recentContext = request.recentContextSummary,
                historyLines = request.historyLines,
                supplementLines = request.supplementLines
            )
        } catch (e: PromptAssetMissingException) {
            return ShareGenerationOutcome.Failure(ReplyFailureKind.PromptRead.userMessage, ReplyFailureKind.PromptRead)
        } catch (e: IllegalArgumentException) {
            return ShareGenerationOutcome.Failure(e.message ?: "请先填写素材或选择标签", ReplyFailureKind.Parse)
        }

        val outcome = executeRawAiTask(
            task = "02_share",
            gateway = gateway,
            clock = clock,
            usageRepository = usageRepository,
            config = config,
            systemPrompt = payload.system,
            userPrompt = payload.user,
            enableThinking = false,
            temperature = AppConfig.TEMPERATURE_MAIN,
            usageId = request.id.value,
            personId = request.personId,
            providerId = request.selectedModel.providerId,
            kind = UsageKind.SHARE,
            trackElapsedAsFirstToken = true
        ) { content, _ ->
            promptComposer.parseShareResults(content)
        }
        return when (outcome) {
            is RawAiTaskOutcome.Failure -> ShareGenerationOutcome.Failure(outcome.message, outcome.kind)
            is RawAiTaskOutcome.Success -> {
                val result = ShareGenerationResult(
                    generationId = request.id,
                    results = outcome.value,
                    usage = outcome.usage
                )
                when (val committed = commits.completeShare(request, result)) {
                    CommitResult.Success -> ShareGenerationOutcome.Completed(result)
                    is CommitResult.Failure -> ShareGenerationOutcome.Failure(committed.message, ReplyFailureKind.Storage)
                }
            }
        }
    }
}

/** 场景 3（03_guide）：后台低频刷新初始态建议/话题/分享词并本地缓存；计费归入 UsageKind.MEMORY */
class RefreshGuideUseCase(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val knowledge: KnowledgeRepository,
    private val profile: ProfileRepository,
    private val guideCache: GuideCacheRepository,
    private val usageRepository: UsageRepository,
    private val clock: Clock
) {
    suspend operator fun invoke(personId: PersonId): CommitResult {
        val config = gateway.snapshotProviderConfig()
            ?: return CommitResult.Failure(ReplyFailureKind.ProviderMissing.userMessage)
        val detail = knowledge.getDetail(personId)
            ?: return CommitResult.Failure("人物不存在")
        val selfSummary = profile.getProfile().toPromptSummary()
        val partnerSummary = promptComposer.formatPartnerProfile(detail)
        val recentText = promptComposer.formatRecentContext(detail)
        val history = knowledge.getRecentHistoryLines(personId, maxRounds = AppConfig.HISTORY_MAX_ROUNDS)

        val payload = try {
            promptComposer.buildGuidePayload(
                selfProfile = selfSummary,
                partnerProfile = partnerSummary,
                recentContext = recentText,
                historyLines = history,
                supplementLines = promptComposer.formatSupplementLines(detail)
            )
        } catch (e: PromptAssetMissingException) {
            return CommitResult.Failure(ReplyFailureKind.PromptRead.userMessage)
        }

        val outcome = executeRawAiTask(
            task = "03_guide",
            gateway = gateway,
            clock = clock,
            config = config,
            systemPrompt = payload.system,
            userPrompt = payload.user,
            enableThinking = false,
            temperature = AppConfig.TEMPERATURE_GUIDE,
            usageId = "guide_${UUID.randomUUID()}",
            personId = personId,
            personDisplayLabel = detail.summary.name,
            usageRepository = usageRepository
        ) { content, now ->
            promptComposer.parseGuideCache(content, personId, now)
        }
        return when (outcome) {
            is RawAiTaskOutcome.Failure -> CommitResult.Failure(outcome.message)
            is RawAiTaskOutcome.Success -> {
                val saveRes = guideCache.save(outcome.value)
                if (saveRes is CommitResult.Failure) saveRes else usageRepository.record(outcome.usage)
            }
        }
    }
}

/**
 * 后台双链路协调器：解耦调度 04_bg_facts（10 轮或新增线下补充互动）与 05_bg_profile（20 轮），
 * 并在 facts/phase 变更后触发 03_guide 静默刷新。每人独立互斥锁防并发写漂移。
 */
class BackgroundKnowledgeCoordinator(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val knowledge: KnowledgeRepository,
    private val refreshGuide: RefreshGuideUseCase,
    private val clock: Clock,
    private val usageRepository: UsageRepository
) {
    private data class BgStepOutcome(
        val result: CommitResult,
        val failureKind: ReplyFailureKind? = null
    )

    private val personLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(personId: PersonId): Mutex =
        personLocks.computeIfAbsent(personId.value) { Mutex() }

    suspend fun onRoundArchivedOrSupplementAdded(personId: PersonId, forceFacts: Boolean = false) {
        try {
            lockFor(personId).withLock {
                val factsUpdated = runPendingFacts(personId, forceFacts)

                val profile = knowledge.getWindowEventsForProfile(personId, PromptComposer.BG_PROFILE_INTERVAL_ROUNDS)
                val shouldRunProfile = profile.pendingRoundCount >= PromptComposer.BG_PROFILE_INTERVAL_ROUNDS
                val profileUpdated = shouldRunProfile && runBgProfileLocked(personId, profile).isSuccessLogged("05_bg_profile")
                if (factsUpdated || profileUpdated) {
                    if (refreshGuide(personId) is CommitResult.Failure) {
                        L.w("bg task failed task=03_guide kind=CommitFailure")
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logTaskFailure("coordinator", cause = e)
        }
    }

    private fun BgStepOutcome.isSuccessLogged(task: String): Boolean {
        if (result is CommitResult.Failure) {
            val kindTag = failureKind?.logTag() ?: "CommitFailure"
            L.w("bg task failed task=$task kind=$kindTag")
            return false
        }
        return true
    }

    private suspend fun runPendingFacts(personId: PersonId, forceFacts: Boolean): Boolean {
        var updated = false
        repeat(4) {
            val input = knowledge.getUnprocessedEventsForFacts(personId)
            if (input.events.isEmpty()) return updated
            if (!updated && !forceFacts &&
                input.supplements.isEmpty() && input.pendingRoundCount < PromptComposer.BG_FACTS_INTERVAL_ROUNDS
            ) return false
            if (!runBgFactsLocked(personId, input).isSuccessLogged("04_bg_facts")) return updated
            updated = true
            if (!input.hasMore) return true
        }
        return updated
    }

    private suspend fun runBgFactsLocked(personId: PersonId, input: FactsInput): BgStepOutcome {
        val config = gateway.snapshotProviderConfig()
            ?: return BgStepOutcome(
                CommitResult.Failure(ReplyFailureKind.ProviderMissing.userMessage),
                ReplyFailureKind.ProviderMissing
            )
        val detail = knowledge.getDetail(personId)
            ?: return BgStepOutcome(CommitResult.Failure("人物不存在"))
        val payload = try {
            promptComposer.buildBgFactsPayload(
                newEvents = input.events,
                existingIdentity = promptComposer.formatExistingIdentity(detail),
                existingLife = detail.life.takeLast(40).map { "[${it.id}] ${it.category} | ${it.content.take(140)}" },
                existingMemories = detail.memories.takeLast(30).map {
                    "[${it.id}] ${it.fullDate} | ${it.status?.wireValue ?: "occurred"} | ${it.title} | ${it.content.take(140)}"
                },
                existingRecent = detail.recent?.let { "${it.title}：${it.description.take(500)}" }.orEmpty()
            )
        } catch (e: PromptAssetMissingException) {
            return BgStepOutcome(
                CommitResult.Failure(ReplyFailureKind.PromptRead.userMessage),
                ReplyFailureKind.PromptRead
            )
        }

        return when (
            val outcome = executeRawAiTask(
                task = "04_bg_facts",
                gateway = gateway,
                clock = clock,
                config = config,
                systemPrompt = payload.system,
                userPrompt = payload.user,
                enableThinking = false,
                temperature = AppConfig.TEMPERATURE_BG,
                usageId = "bg_facts_${UUID.randomUUID()}",
                personId = personId,
                personDisplayLabel = detail.summary.name,
                usageRepository = usageRepository
            ) { content, _ ->
                promptComposer.parseBgFacts(content)
            }
        ) {
            is RawAiTaskOutcome.Failure -> BgStepOutcome(CommitResult.Failure(outcome.message), outcome.kind)
            is RawAiTaskOutcome.Success -> BgStepOutcome(
                knowledge.applyBgFactsResult(personId, outcome.value, input, outcome.usage)
            )
        }
    }

    private suspend fun runBgProfileLocked(personId: PersonId, input: ProfileInput): BgStepOutcome {
        val config = gateway.snapshotProviderConfig()
            ?: return BgStepOutcome(
                CommitResult.Failure(ReplyFailureKind.ProviderMissing.userMessage),
                ReplyFailureKind.ProviderMissing
            )
        val detail = knowledge.getDetail(personId)
            ?: return BgStepOutcome(CommitResult.Failure("人物不存在"))
        val latestRoundId = input.latestRoundId
            ?: return BgStepOutcome(CommitResult.Failure("有待处理的画像轮次，但没有归档游标"))

        // 与前台 <profile> 同源：过滤已取消、取最新 N 条并带状态词，否则已取消的约定会被当成既成事实去评估信任维
        val memories = PromptComposer.activeMemories(detail.memories, PromptComposer.BG_PROFILE_MEMORY_LIMIT)
        val factsText = buildString {
            if (detail.life.isNotEmpty()) {
                appendLine("生活切片：")
                detail.life.takeLast(20).forEach { appendLine("- ${it.category}：${it.content.take(140)}") }
            }
            if (memories.isNotEmpty()) {
                appendLine("共同记忆（日期 | 状态 | 标题 | 内容）：")
                memories.forEach { appendLine(PromptComposer.memoryLine(it).take(240)) }
            }
        }
        val oldProfile = buildString {
            if (detail.summary.tags.isNotEmpty()) appendLine("旧标签：${detail.summary.tags.joinToString("、")}")
            detail.observation?.let { appendLine("旧人格观察：${it.title} - ${it.description}") }
        }
        val oldRelation = buildString {
            appendLine("当前阶段：${detail.summary.phase.wireValue}")
            detail.summary.scores?.let { s ->
                appendLine("旧五维分数：亲密=${s.intimacy}, 情绪=${s.emotion}, 信任=${s.trust}, 安全=${s.safety}, 主动=${s.initiative}")
            }
            detail.insight?.let { appendLine("旧互动走势：${it.title} - ${it.description}") }
        }

        val payload = try {
            promptComposer.buildBgProfilePayload(
                windowEvents = input.events,
                partnerFacts = factsText,
                oldProfile = oldProfile,
                oldRelation = oldRelation
            )
        } catch (e: PromptAssetMissingException) {
            return BgStepOutcome(
                CommitResult.Failure(ReplyFailureKind.PromptRead.userMessage),
                ReplyFailureKind.PromptRead
            )
        }

        return when (
            val outcome = executeRawAiTask(
                task = "05_bg_profile",
                gateway = gateway,
                clock = clock,
                config = config,
                systemPrompt = payload.system,
                userPrompt = payload.user,
                enableThinking = false,
                temperature = AppConfig.TEMPERATURE_BG,
                usageId = "bg_profile_${UUID.randomUUID()}",
                personId = personId,
                personDisplayLabel = detail.summary.name,
                usageRepository = usageRepository
            ) { content, _ ->
                promptComposer.parseBgProfile(content)
            }
        ) {
            is RawAiTaskOutcome.Failure -> BgStepOutcome(CommitResult.Failure(outcome.message), outcome.kind)
            is RawAiTaskOutcome.Success -> BgStepOutcome(
                knowledge.applyBgProfileResult(personId, outcome.value, latestRoundId, outcome.usage, input.cursorAtRead)
            )
        }
    }
}
