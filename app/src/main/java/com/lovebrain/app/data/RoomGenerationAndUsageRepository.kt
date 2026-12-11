package com.lovebrain.app.data

import androidx.room.withTransaction
import com.lovebrain.app.data.db.GuideCacheEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.ReplyCandidateEntity
import com.lovebrain.app.data.db.UsageEventEntity
import com.lovebrain.app.data.db.UserProfileEntity
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.model.ActivityKind
import com.lovebrain.app.model.ActivityRecord
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GenerationRequest
import com.lovebrain.app.model.GenerationResult
import com.lovebrain.app.model.GuideAdvice
import com.lovebrain.app.model.GuideCache
import com.lovebrain.app.model.GuideTopic
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProviderId
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.ShareGenerationRequest
import com.lovebrain.app.model.ShareGenerationResult
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.model.UsageSource
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.model.WeeklyDayPoint
import com.lovebrain.app.model.WeeklySummary
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 与 [RoomKnowledgeRepository] 共用同一 [LoveBrainDatabase] 单库真相源：
 * 同事务写生成候选 + 费用账本，提供 Usage 只读投影、Guide 缓存与「我的」个人资料持久化。
 */
class RoomGenerationAndUsageRepository(
    private val db: LoveBrainDatabase,
    private val clock: Clock,
    private val media: PrivateMediaStorePort? = null
) : GenerationCommitRepository, ReplyCandidateRepository, GuideCacheRepository, UsageRepository, ProfileRepository {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val zone = ZoneId.systemDefault()
    private val dayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(zone)
    private val labelFmt = DateTimeFormatter.ofPattern("MM/dd")

    // ═══════════ GenerationCommitRepository ═══════════

    override suspend fun completeReply(
        request: GenerationRequest,
        result: GenerationResult
    ): CommitResult = safeCommit {
        db.withTransaction {
            val person = db.personDao().getById(request.round.personId.value)
                ?: throw IllegalStateException("人物已删除，无法落库本轮候选")
            val candidateRows = result.candidates.map { c ->
                ReplyCandidateEntity(
                    id = c.id.value,
                    generationId = c.generationId.value,
                    personId = c.personId.value,
                    branchKey = c.key,
                    tone = c.tone,
                    text = c.text,
                    feedback = c.feedback.name,
                    archived = false,
                    createdAtMillis = c.createdAtMillis
                )
            }
            db.replyCandidateDao().upsertAll(candidateRows)
            db.usageEventDao().insert(result.usage.toEntity(person.name))
        }
    }

    override suspend fun completeShare(
        request: ShareGenerationRequest,
        result: ShareGenerationResult
    ): CommitResult = safeCommit {
        db.withTransaction {
            val personName = request.personId?.let { db.personDao().getById(it.value)?.name }.orEmpty()
            db.usageEventDao().insert(result.usage.toEntity(personName))
        }
    }

    // ═══════════ ReplyCandidateRepository ═══════════

    override fun observeForPerson(id: PersonId): Flow<List<ReplyCandidate>> =
        db.replyCandidateDao().observeArchivedForPerson(id.value).map { list ->
            list.map { e ->
                ReplyCandidate(
                    id = CandidateId(e.id),
                    generationId = GenerationId(e.generationId),
                    personId = PersonId(e.personId),
                    key = e.branchKey,
                    tone = e.tone,
                    text = e.text,
                    createdAtMillis = e.createdAtMillis,
                    feedback = decodeEnumOrDefault("reply_candidates.feedback", e.feedback, CandidateFeedback.NONE)
                )
            }
        }

    override suspend fun updateFeedback(id: CandidateId, feedback: CandidateFeedback): CommitResult = safeCommit {
        db.replyCandidateDao().updateFeedback(id.value, feedback.name)
    }

    // ═══════════ GuideCacheRepository ═══════════

    override fun observeForPerson(id: PersonId?): Flow<GuideCache?> {
        if (id == null) return flowOf(null)
        return db.guideCacheDao().observeForPerson(id.value).map { it?.toModel() }
    }

    override suspend fun getForPerson(id: PersonId?): GuideCache? {
        if (id == null) return null
        return db.guideCacheDao().getForPerson(id.value)?.toModel()
    }

    override suspend fun save(cache: GuideCache): CommitResult = safeCommit {
        val pid = cache.personId?.value ?: return@safeCommit
        db.guideCacheDao().upsert(
            GuideCacheEntity(
                personId = pid,
                defaultAdviceJson = json.encodeToString(cache.defaultAdvice),
                topicsJson = json.encodeToString(cache.topics),
                shareTypesJson = json.encodeToString(cache.shareTypes),
                updatedAtMillis = cache.updatedAtMillis
            )
        )
    }

    // ═══════════ UsageRepository ═══════════

    override val usage: Flow<UsageSummary> =
        db.usageEventDao().observeAll().map { rows ->
            var replyCount = 0
            var memoryCount = 0
            var shareCount = 0
            var supplementCount = 0
            var totalMicros = 0L
            var hasMeasured = false
            var unpricedCount = 0
            var currency: String? = null

            rows.forEach { r ->
                when (decodeEnumOrNull<UsageKind>("usage_events.kind", r.kind)) {
                    UsageKind.REPLY -> replyCount++
                    UsageKind.MEMORY -> memoryCount++
                    UsageKind.SHARE -> shareCount++
                    UsageKind.SUPPLEMENT -> supplementCount++
                    null -> Unit
                }
                if (r.amountMicros != null) {
                    totalMicros += r.amountMicros
                    hasMeasured = true
                    if (currency == null) currency = r.currency
                } else {
                    unpricedCount++
                }
            }
            UsageSummary(
                replyCount = replyCount,
                memoryCount = memoryCount,
                shareCount = shareCount,
                supplementCount = supplementCount,
                measuredAmountMicros = if (hasMeasured) totalMicros else null,
                currency = currency,
                unpricedCount = unpricedCount
            )
        }

    override fun entries(filter: UsageFilter): Flow<List<UsageEntry>> {
        val source = when (filter) {
            UsageFilter.ALL -> db.usageEventDao().observeAll()
            UsageFilter.REPLY -> db.usageEventDao().observeByKinds(listOf(UsageKind.REPLY.name, UsageKind.SHARE.name))
            UsageFilter.MEMORY -> db.usageEventDao().observeByKinds(listOf(UsageKind.MEMORY.name, UsageKind.SUPPLEMENT.name))
        }
        return source.map { rows -> rows.map { it.toModel() } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun weeklySummary(): Flow<WeeklySummary> = flow {
        while (true) {
            val now = clock.epochMs()
            val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            emit(day)
            delay(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - now)
        }
    }.distinctUntilChanged().flatMapLatest { today ->
        val firstDay = today.minusDays(6)
        val since = firstDay.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        combine(
            db.usageEventDao().observeWindow(since, until),
            db.activityDao().observeWindow(since, until)
        ) { events, activities ->
            val days = (6 downTo 0).map { offset -> today.minusDays(offset.toLong()) }
            val byDay = events.groupBy { dayFmt.format(Instant.ofEpochMilli(it.epochMillis)) }
            val dailyPoints = days.map { date: LocalDate ->
                val key = date.toString()
                val dayEvents = byDay[key].orEmpty()
                WeeklyDayPoint(
                    dayKey = key,
                    label = date.format(labelFmt),
                    replyCount = dayEvents.count { it.kind == UsageKind.REPLY.name },
                    updateCount = dayEvents.count { it.kind == UsageKind.MEMORY.name || it.kind == UsageKind.SUPPLEMENT.name }
                )
            }
            WeeklySummary(
                replyCount = events.count { it.kind == UsageKind.REPLY.name },
                profileUpdateCount = events.count { it.kind == UsageKind.MEMORY.name },
                shareCount = events.count { it.kind == UsageKind.SHARE.name },
                supplementCount = events.count { it.kind == UsageKind.SUPPLEMENT.name },
                dailyPoints = dailyPoints,
                recentActivities = activities.map { a ->
                    ActivityRecord(
                        id = a.id,
                        personId = a.personId?.let(::PersonId),
                        personName = a.personName,
                        kind = ActivityKind.entries.firstOrNull { it.wireValue == a.kind } ?: ActivityKind.MEMORY.also {
                            L.w("decode DB enum failed field=profile_activities.kind")
                        },
                        title = a.title,
                        createdAtMillis = a.createdAtMillis
                    )
                }
            )
        }
    }

    override suspend fun record(entry: UsageEntry): CommitResult = safeCommit {
        db.withTransaction {
            val personId = entry.personId
            val person = personId?.let { db.personDao().getById(it.value) }
            val event = if (personId != null && person == null) {
                entry.copy(personId = null, personDisplayLabel = "已删除人物")
            } else entry
            db.usageEventDao().insert(event.toEntity(person?.name.orEmpty()))
        }
    }

    // ═══════════ ProfileRepository ═══════════

    override fun observeProfile(): Flow<UserProfile> =
        db.userProfileDao().observeSelf().map { it?.toModel() ?: UserProfile() }

    override suspend fun getProfile(): UserProfile =
        db.userProfileDao().getSelf()?.toModel() ?: UserProfile()

    override suspend fun saveProfile(profile: UserProfile): CommitResult = safeCommit {
        require(profile.photoPath?.let(PrivateMediaKey::isAvatar) != false) { "头像标识无效" }
        val previous = db.withTransaction {
            val oldKey = db.userProfileDao().getSelf()?.photoPath
            db.userProfileDao().upsert(UserProfileEntity(
                id = UserProfileEntity.SELF_ID,
                name = profile.name.trim(),
                ageText = profile.ageText.trim(),
                city = profile.city.trim(),
                job = profile.job.trim(),
                mbti = profile.mbti?.trim()?.takeIf { it.isNotEmpty() },
                zodiac = profile.zodiac?.trim()?.takeIf { it.isNotEmpty() },
                intro = profile.intro.trim(),
                photoPath = profile.photoPath,
                avatarIndex = profile.avatarIndex.coerceIn(0, 11),
                customOptionsJson = json.encodeToString(profile.customOptions),
                choicesJson = json.encodeToString(profile.choices),
                updatedAtMillis = clock.epochMs()
            ))
            oldKey
        }
        if (previous != null && previous != profile.photoPath) {
            media?.discardUnreferenced(listOf(previous))
        }
    }

    private fun GuideCacheEntity.toModel(): GuideCache? = try {
        GuideCache(
            personId = PersonId(personId),
            defaultAdvice = json.decodeFromString<GuideAdvice>(defaultAdviceJson),
            topics = json.decodeFromString<List<GuideTopic>>(topicsJson),
            shareTypes = json.decodeFromString<List<String>>(shareTypesJson),
            updatedAtMillis = updatedAtMillis
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        L.w("decode GuideCache JSON failed cause=${e.javaClass.simpleName}")
        null
    }

    private fun UsageEventEntity.toModel(): UsageEntry = UsageEntry(
        id = id,
        personId = personId?.let(::PersonId),
        personDisplayLabel = personDisplayLabel,
        providerId = providerId?.let(::ProviderId),
        providerName = providerName,
        modelName = modelName,
        kind = decodeEnumOrDefault("usage_events.kind", kind, UsageKind.REPLY),
        source = decodeEnumOrDefault("usage_events.source", source, UsageSource.MODEL_RESPONSE),
        epochMillis = epochMillis,
        amountMicros = amountMicros,
        currency = currency,
        firstTokenMillis = firstTokenMillis
    )

    private fun UsageEntry.toEntity(defaultPersonLabel: String): UsageEventEntity = UsageEventEntity(
        id = id,
        personId = personId?.value,
        personDisplayLabel = personDisplayLabel.ifBlank { defaultPersonLabel },
        providerId = providerId?.value,
        providerName = providerName,
        modelName = modelName,
        kind = kind.name,
        source = source.name,
        epochMillis = epochMillis,
        amountMicros = amountMicros,
        currency = currency,
        firstTokenMillis = firstTokenMillis
    )

    private fun UserProfileEntity.toModel(): UserProfile = UserProfile(
        name = name,
        ageText = ageText,
        city = city,
        job = job,
        mbti = mbti,
        zodiac = zodiac,
        intro = intro,
        photoPath = photoPath,
        avatarIndex = avatarIndex,
        customOptions = decodeOrDefault("customOptionsJson", customOptionsJson, emptyMap()),
        choices = decodeOrDefault("choicesJson", choicesJson, emptyMap())
    )

    private inline fun <reified T> decodeOrDefault(field: String, raw: String, default: T): T = try {
        json.decodeFromString<T>(raw)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        L.w("decode DB JSON failed field=$field cause=${e.javaClass.simpleName} rawLen=${raw.length}")
        default
    }

    private inline fun <reified E : Enum<E>> decodeEnumOrNull(field: String, raw: String): E? = try {
        enumValueOf<E>(raw)
    } catch (e: IllegalArgumentException) {
        L.w("decode DB enum failed field=$field cause=${e.javaClass.simpleName}")
        null
    }

    private inline fun <reified E : Enum<E>> decodeEnumOrDefault(field: String, raw: String, default: E): E =
        decodeEnumOrNull<E>(field, raw) ?: default

    private suspend fun safeCommit(block: suspend () -> Unit): CommitResult = try {
        block()
        CommitResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CommitResult.Failure(e.message ?: "存储失败，请重试")
    }
}
