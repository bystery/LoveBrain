package com.lovebrain.app.domain.port

import com.lovebrain.app.AppConfig
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.GuideCache
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.ShareGenerationResult
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.UsageEntry
import kotlinx.coroutines.flow.Flow

data class SupplementFactsCursor(val id: String, val token: String)

data class ArchiveCursor(val roundId: String?)

data class FactsInput(
    val pendingRoundCount: Int,
    val latestRoundId: String?,
    val events: List<String>,
    val supplements: List<SupplementFactsCursor>,
    val hasMore: Boolean = false,
    val cursorAtRead: ArchiveCursor? = null
)

data class ProfileInput(
    val pendingRoundCount: Int,
    val latestRoundId: String?,
    val events: List<String>,
    val cursorAtRead: ArchiveCursor? = null
)

/** 详情页可单独选择的目录型字段；写入时只改对应单列并标记人工保护。 */
enum class PersonCatalogField { MBTI, ZODIAC }

/**
 * 知识库全量领域端口（Room 单一权威源）。
 *
 * 契约要点：
 * - deletePerson 级联删除人物/详情/聊天/补充/归档候选/GuideCache，匿名化保留 UsageEntry；
 * - commitRoundAndArchive 双轨落地，选中候选归档至 ReplyCandidate 并作为 USER 消息与本轮捕获消息写入真实聊天流水、递增 archivedRoundCount；
 * - 后台 04_bg_facts / 05_bg_profile 维护独立双游标与 manuallyEditedFields 人工保护。
 */
interface KnowledgeRepository {
    fun observeSnapshot(): Flow<KnowledgeSnapshot>
    fun observeDetail(id: PersonId): Flow<PersonDetail?>
    suspend fun getDetail(id: PersonId): PersonDetail?
    suspend fun savePerson(
        draft: PersonDraft,
        markManual: Boolean = true,
        original: PersonDraft? = null
    ): CommitResult
    suspend fun updatePersonCatalog(personId: PersonId, field: PersonCatalogField, value: String?): CommitResult
    suspend fun togglePin(id: PersonId): CommitResult
    suspend fun deletePerson(id: PersonId): CommitResult

    suspend fun updateObservation(personId: PersonId, trait: String, observation: Observation?): CommitResult
    suspend fun replaceLifeItems(personId: PersonId, items: List<LifeItem>): CommitResult
    suspend fun replaceMemories(personId: PersonId, items: List<MemoryItem>): CommitResult

    /** 三方合并用户编辑：保留打开编辑器后后台新增的条目，未编辑字段沿用库内最新值。 */
    suspend fun editLifeItems(personId: PersonId, original: List<LifeItem>, items: List<LifeItem>): CommitResult
    suspend fun editMemories(personId: PersonId, original: List<MemoryItem>, items: List<MemoryItem>): CommitResult
    suspend fun updateRecentStatus(personId: PersonId, recent: RecentStatus?): CommitResult
    suspend fun updateInsight(personId: PersonId, insight: RelationshipInsight?): CommitResult
    suspend fun saveSupplement(item: SupplementItem): CommitResult
    suspend fun deleteSupplement(personId: PersonId, supplementId: String): CommitResult

    suspend fun commitRoundAndArchive(
        round: RoundContext,
        capturedMessages: List<CapturedMessage>,
        selectedCandidateIds: List<CandidateId>
    ): CommitResult

    suspend fun getRecentHistoryLines(
        personId: PersonId,
        maxRounds: Int = AppConfig.HISTORY_MAX_ROUNDS,
        maxChars: Int = AppConfig.HISTORY_MAX_CHARS
    ): List<String>
    suspend fun getUnprocessedEventsForFacts(personId: PersonId): FactsInput
    suspend fun getWindowEventsForProfile(personId: PersonId, maxRounds: Int = 20): ProfileInput

    suspend fun applyBgFactsResult(
        personId: PersonId,
        output: BgFactsPromptOutput,
        input: FactsInput,
        usage: UsageEntry
    ): CommitResult

    suspend fun applyBgProfileResult(
        personId: PersonId,
        output: BgProfilePromptOutput,
        newProfileCursorRoundId: String,
        usage: UsageEntry,
        cursorAtRead: ArchiveCursor? = null
    ): CommitResult

    suspend fun exportPortable(personIds: List<PersonId>? = null): KnowledgeExportEnvelope
    suspend fun importPortable(envelope: KnowledgeExportEnvelope): CommitResult
}

/** 生成与记账同事务提交端口 */
interface GenerationCommitRepository {
    suspend fun completeReply(request: GenerationRequest, result: GenerationResult): CommitResult
    suspend fun completeShare(request: ShareGenerationRequest, result: ShareGenerationResult): CommitResult
}

/** 已归档回复候选只读与反馈端口 */
interface ReplyCandidateRepository {
    fun observeForPerson(id: PersonId): Flow<List<ReplyCandidate>>
    suspend fun updateFeedback(id: CandidateId, feedback: CandidateFeedback): CommitResult
}

/** 03_guide 初始态本地缓存端口 */
interface GuideCacheRepository {
    fun observeForPerson(id: PersonId?): Flow<GuideCache?>
    suspend fun getForPerson(id: PersonId?): GuideCache?
    suspend fun save(cache: GuideCache): CommitResult
}
