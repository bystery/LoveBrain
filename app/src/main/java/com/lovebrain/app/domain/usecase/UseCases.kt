package com.lovebrain.app.domain.usecase

import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ProfileInput
import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationOutcome
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderFailure
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.ShareGenerationOutcome
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.ShareGenerationResult
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.StreamUsage
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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

/**
 * 一轮流式收集的完整结果。Why 非空哨兵：[withTimeoutOrNull] 用 null 表示超时，
 * 块内必须交出一个永不为 null 的值，"超时"与"流正常结束"才分得开。
 */
private data class StreamOutcome(
    val firstTokenMs: Long?,
    val fullText: String,
    val costYuan: Double?,
    val streamFailure: ProviderFailure?
)

private sealed interface RawAiTaskOutcome<out T> {
    data class Success<T>(val value: T, val usage: UsageEntry) : RawAiTaskOutcome<T>
    data class Failure(val message: String, val kind: ReplyFailureKind) : RawAiTaskOutcome<Nothing>
}

/** 非流式 AI 任务的统一执行入口：绑定工单超时档位、思考开关、响应解析与脱敏错误日志。 */
private suspend fun <T> executeRawAiTask(
    task: String,
    gateway: AiGateway,
    clock: Clock,
    config: ProviderRequestConfig,
    systemPrompt: String,
    userPrompt: String,
    enableThinking: Boolean,
    usageId: String,
    personId: PersonId?,
    personDisplayLabel: String = "",
    providerId: ProviderId = ProviderId(config.ticketId),
    modelName: String = config.model,
    kind: UsageKind = UsageKind.MEMORY,
    trackElapsedAsFirstToken: Boolean = false,
    parse: (rawContent: String, nowMs: Long) -> T
): RawAiTaskOutcome<T> {
    val startedMs = clock.epochMs()
    val raw = try {
        withTimeoutOrNull(config.generateTimeoutMs) {
            gateway.generateRawWithMetadata(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                config = config,
                enableThinking = enableThinking
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val failure = ProviderFailure.fromThrowable(e)
        return RawAiTaskOutcome.Failure(failure.message, failure.kind)
    }
    if (raw == null) {
        return RawAiTaskOutcome.Failure(ReplyFailureKind.Timeout.userMessage, ReplyFailureKind.Timeout)
    }
    if (!raw.isSuccess) {
        val failure = raw.error?.let { ProviderFailure.fromThrowable(it) }
            ?: ProviderFailure(ReplyFailureKind.Parse)
        return RawAiTaskOutcome.Failure(failure.message, failure.kind)
    }
    val now = clock.epochMs()
    val parsed = try {
        parse(raw.content, now)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logParseFailure(task, raw.content, e)
        return RawAiTaskOutcome.Failure(ReplyFailureKind.Parse.userMessage, ReplyFailureKind.Parse)
    }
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
    return RawAiTaskOutcome.Success(parsed, usage)
}

class SelectThemeUseCase(private val repository: ThemeRepository) {
    suspend operator fun invoke(theme: ThemeId): CommitResult = repository.select(theme)
}

class SavePersonUseCase(private val repository: KnowledgeRepository) {
    suspend operator fun invoke(draft: PersonDraft): CommitResult {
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
        return repository.savePerson(clean, markManual = true)
    }
}

/** 场景 1（01_reply）：一次生成 15 条候选并原子提交账本，供前端每批 3 条本地 0 费翻页 */
class GenerateReplyUseCase(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val commits: GenerationCommitRepository,
    private val clock: Clock
) {
    suspend operator fun invoke(request: GenerationRequest): GenerationOutcome {
        require(request.kind == UsageKind.REPLY)
        if (request.messages.isEmpty()) {
            return GenerationOutcome.Failure("请先添加对方消息再生成", ReplyFailureKind.Parse)
        }
        val config = gateway.configForTicket(request.selectedModel.providerId.value)
            ?: return GenerationOutcome.Failure(
                ReplyFailureKind.ProviderMissing.userMessage,
                ReplyFailureKind.ProviderMissing
            )

        val payload = try {
            promptComposer.buildReplyPayload(
                chatMessages = request.messages.map { msg ->
                    val speaker = if (msg.role == MessageRole.SELF) "USER" else "PARTNER"
                    "$speaker: ${msg.text}"
                },
                selfProfile = request.selfProfileSummary,
                partnerProfile = request.partnerProfileSummary,
                recentContext = request.recentContextSummary,
                historyLines = request.historyLines,
                remark = request.advisorNote,
                intention = request.persistentIntention
            )
        } catch (e: PromptAssetMissingException) {
            return GenerationOutcome.Failure(ReplyFailureKind.PromptRead.userMessage, ReplyFailureKind.PromptRead)
        } catch (e: IllegalArgumentException) {
            return GenerationOutcome.Failure(e.message ?: ReplyFailureKind.Parse.userMessage, ReplyFailureKind.Parse)
        }

        val startedMs = clock.epochMs()

        // Why withTimeoutOrNull 而不是 withTimeout + catch：外部取消与整轮超时都抛
        // TimeoutCancellationException 的近亲，靠异常类型分不开；返回 null 只对应超时这一种结果，
        // 外部 CancellationException 原样穿透 collect，不会被误报成超时。
        // 读超时只管断流，管不住慢滴水（每隔几十秒来一个字符的 SSE 永远不触发 OkHttp readTimeout），
        // 整轮必须另有一次总时长封顶，否则前台槽位会被一条慢流永久占住。
        val collected = try {
            withTimeoutOrNull(config.generateTimeoutMs) {
                var firstTokenMs: Long? = null
                var fullText = ""
                var costYuan: Double? = null
                var streamFailure: ProviderFailure? = null
                gateway.generateStream(
                    systemPrompt = payload.system,
                    userPrompt = payload.user,
                    enableThinking = false,
                    config = config
                ).collect { event ->
                    when (event) {
                        is StreamEvent.Chunk -> {
                            if (firstTokenMs == null) firstTokenMs = (clock.epochMs() - startedMs).coerceAtLeast(0L)
                        }
                        is StreamEvent.Complete -> {
                            fullText = event.fullText
                            costYuan = event.usage?.costYuan
                            if (firstTokenMs == null) firstTokenMs = event.usage?.firstTokenMillis
                        }
                        is StreamEvent.Error -> {
                            streamFailure = event.failure
                        }
                    }
                }
                StreamOutcome(firstTokenMs, fullText, costYuan, streamFailure)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = ProviderFailure.fromThrowable(e)
            return GenerationOutcome.Failure(failure.message, failure.kind)
        }
        if (collected == null) {
            return GenerationOutcome.Failure(ReplyFailureKind.Timeout.userMessage, ReplyFailureKind.Timeout)
        }
        val (firstTokenMs, fullText, costYuan, streamFailure) = collected

        streamFailure?.let { return GenerationOutcome.Failure(it.message, it.kind) }

        val now = clock.epochMs()
        val candidates = try {
            promptComposer.parseAndFlattenReplyCandidates(
                rawJson = fullText,
                generationId = request.id,
                personId = request.round.personId,
                createdAtMillis = now
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logParseFailure("01_reply", fullText, e)
            return GenerationOutcome.Failure(
                ReplyFailureKind.Parse.userMessage,
                ReplyFailureKind.Parse
            )
        }

        val usage = UsageEntry(
            id = request.id.value,
            personId = request.round.personId,
            providerId = request.selectedModel.providerId,
            providerName = config.providerName,
            modelName = request.selectedModel.modelName,
            kind = UsageKind.REPLY,
            source = UsageSource.MODEL_RESPONSE,
            epochMillis = now,
            amountMicros = costYuan?.toUsageMicros(),
            currency = if (costYuan != null) "CNY" else null,
            firstTokenMillis = firstTokenMs
        )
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

/** 场景 2（02_share）：返回 >=8 条开场白+延伸路径；不入知识库、不增轮次，仅计入 UsageKind.SHARE */
class GenerateShareUseCase(
    private val gateway: AiGateway,
    private val promptComposer: PromptComposer,
    private val commits: GenerationCommitRepository,
    private val clock: Clock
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
                historyLines = request.historyLines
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
            config = config,
            systemPrompt = payload.system,
            userPrompt = payload.user,
            enableThinking = false,
            usageId = request.id.value,
            personId = request.personId,
            providerId = request.selectedModel.providerId,
            modelName = request.selectedModel.modelName,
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
        val recentText = detail.recent?.let { "${it.title}：${it.description}" }.orEmpty()
        val history = knowledge.getRecentHistoryLines(personId, maxRounds = 3)

        val payload = try {
            promptComposer.buildGuidePayload(
                selfProfile = selfSummary,
                partnerProfile = partnerSummary,
                recentContext = recentText,
                historyLines = history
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
            enableThinking = true,
            usageId = "guide_${UUID.randomUUID()}",
            personId = personId,
            personDisplayLabel = detail.summary.name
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
    private val clock: Clock
) {
    private val personLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(personId: PersonId): Mutex =
        personLocks.computeIfAbsent(personId.value) { Mutex() }

    suspend fun onRoundArchivedOrSupplementAdded(personId: PersonId, forceFacts: Boolean = false) {
        try {
            lockFor(personId).withLock {
                val facts = knowledge.getUnprocessedEventsForFacts(personId)
                val shouldRunFacts = facts.events.isNotEmpty() &&
                    (forceFacts || facts.pendingRoundCount >= PromptComposer.BG_FACTS_INTERVAL_ROUNDS)
                val factsUpdated = shouldRunFacts && runBgFactsLocked(personId, facts).isSuccessLogged("04_bg_facts")

                val profile = knowledge.getWindowEventsForProfile(personId, PromptComposer.BG_PROFILE_INTERVAL_ROUNDS)
                val shouldRunProfile = profile.pendingRoundCount >= PromptComposer.BG_PROFILE_INTERVAL_ROUNDS
                val profileUpdated = shouldRunProfile && runBgProfileLocked(personId, profile).isSuccessLogged("05_bg_profile")
                if (factsUpdated || profileUpdated) {
                    refreshGuide(personId).isSuccessLogged("03_guide")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.w("bg task failed task=coordinator cause=${e.javaClass.simpleName}")
        }
    }

    private fun CommitResult.isSuccessLogged(task: String): Boolean {
        if (this is CommitResult.Failure) {
            L.w("bg task failed task=$task reason=$message")
        }
        return this is CommitResult.Success
    }

    private suspend fun runBgFactsLocked(personId: PersonId, input: FactsInput): CommitResult {
        val config = gateway.snapshotProviderConfig()
            ?: return CommitResult.Failure(ReplyFailureKind.ProviderMissing.userMessage)
        val detail = knowledge.getDetail(personId) ?: return CommitResult.Failure("人物不存在")
        val payload = try {
            promptComposer.buildBgFactsPayload(
                newEvents = input.events,
                existingIdentity = promptComposer.formatExistingIdentity(detail),
                existingLife = detail.life.map { "[${it.id}] ${it.category} | ${it.content}" },
                existingMemories = detail.memories.map {
                    "[${it.id}] ${it.fullDate} | ${it.status?.wireValue ?: "occurred"} | ${it.title} | ${it.content}"
                },
                existingRecent = detail.recent?.let { "${it.title}：${it.description}" }.orEmpty()
            )
        } catch (e: PromptAssetMissingException) {
            return CommitResult.Failure(ReplyFailureKind.PromptRead.userMessage)
        }

        return when (
            val outcome = executeRawAiTask(
                task = "04_bg_facts",
                gateway = gateway,
                clock = clock,
                config = config,
                systemPrompt = payload.system,
                userPrompt = payload.user,
                enableThinking = true,
                usageId = "bg_facts_${UUID.randomUUID()}",
                personId = personId,
                personDisplayLabel = detail.summary.name
            ) { content, _ ->
                promptComposer.parseBgFacts(content)
            }
        ) {
            is RawAiTaskOutcome.Failure -> CommitResult.Failure(outcome.message)
            is RawAiTaskOutcome.Success -> knowledge.applyBgFactsResult(personId, outcome.value, input, outcome.usage)
        }
    }

    private suspend fun runBgProfileLocked(personId: PersonId, input: ProfileInput): CommitResult {
        val config = gateway.snapshotProviderConfig()
            ?: return CommitResult.Failure(ReplyFailureKind.ProviderMissing.userMessage)
        val detail = knowledge.getDetail(personId) ?: return CommitResult.Failure("人物不存在")
        val latestRoundId = input.latestRoundId
            ?: return CommitResult.Failure("有待处理的画像轮次，但没有归档游标")

        // 与前台 <profile> 同源：过滤已取消、取最新 N 条并带状态词，否则已取消的约定会被当成既成事实去评估信任维
        val memories = PromptComposer.activeMemories(detail.memories, PromptComposer.BG_PROFILE_MEMORY_LIMIT)
        val factsText = buildString {
            if (detail.life.isNotEmpty()) {
                appendLine("生活切片：")
                detail.life.forEach { appendLine("- ${it.category}：${it.content}") }
            }
            if (memories.isNotEmpty()) {
                appendLine("共同记忆（日期 | 状态 | 标题 | 内容）：")
                memories.forEach { appendLine(PromptComposer.memoryLine(it)) }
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
            return CommitResult.Failure(ReplyFailureKind.PromptRead.userMessage)
        }

        return when (
            val outcome = executeRawAiTask(
                task = "05_bg_profile",
                gateway = gateway,
                clock = clock,
                config = config,
                systemPrompt = payload.system,
                userPrompt = payload.user,
                enableThinking = true,
                usageId = "bg_profile_${UUID.randomUUID()}",
                personId = personId,
                personDisplayLabel = detail.summary.name
            ) { content, _ ->
                promptComposer.parseBgProfile(content)
            }
        ) {
            is RawAiTaskOutcome.Failure -> CommitResult.Failure(outcome.message)
            is RawAiTaskOutcome.Success -> knowledge.applyBgProfileResult(personId, outcome.value, latestRoundId, outcome.usage)
        }
    }
}
