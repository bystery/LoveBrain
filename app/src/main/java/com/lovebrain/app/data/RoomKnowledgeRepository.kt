package com.lovebrain.app.data

import androidx.room.withTransaction
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.ProfileActivityEntity
import com.lovebrain.app.data.db.SupplementEntity
import com.lovebrain.app.data.db.UsageEventEntity
import com.lovebrain.app.data.db.UserProfileEntity
import com.lovebrain.app.domain.backup.ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.LEGACY_ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.PORTABLE_FORMAT
import com.lovebrain.app.domain.backup.PORTABLE_VERSION
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.ArchiveCursor
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.ProfileInput
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.SupplementFactsCursor
import com.lovebrain.app.model.ActivityKind
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.BgObservationOutput
import com.lovebrain.app.model.BgScoresOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ExportedPersonRecord
import com.lovebrain.app.model.ExportedSupplement
import com.lovebrain.app.model.ExportedUserProfile
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.RadarScores
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.RelationshipInsight
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.TrendPoint
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

class RoomKnowledgeRepository(
    private val db: LoveBrainDatabase,
    private val clock: Clock,
    private val media: PrivateMediaStorePort? = null
) : KnowledgeRepository {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())
    private val candidateRetentionMillis = Duration.ofDays(1).toMillis()

    override fun observeSnapshot(): Flow<KnowledgeSnapshot> =
        db.personDao().observeAll().map { entities ->
            val people = entities.map { it.toSummary() }
            val pinned = entities.firstOrNull { it.pinned }?.let { PersonId(it.id) }
            KnowledgeSnapshot(people = people, pinnedId = pinned)
        }

    override fun observeDetail(id: PersonId): Flow<PersonDetail?> =
        combine(
            db.personDao().observeById(id.value),
            db.chatDao().observeForPerson(id.value),
            db.supplementDao().observeForPerson(id.value)
        ) { person, chats, supplements ->
            person?.toDetail(chats, supplements)
        }

    override suspend fun getDetail(id: PersonId): PersonDetail? {
        val person = db.personDao().getById(id.value) ?: return null
        val chats = db.chatDao().getForPerson(id.value)
        val supplements = db.supplementDao().getForPerson(id.value)
        return person.toDetail(chats, supplements)
    }

    override suspend fun savePerson(draft: PersonDraft, markManual: Boolean): CommitResult = safeCommit {
        require(draft.photoPath == null || PrivateMediaKey.isAvatar(draft.photoPath)) { "人物头像键不合法" }
        val now = clock.epochMs()
        val replaced = db.withTransaction {
            val existing = draft.id?.let { db.personDao().getById(it.value) }
            val id = existing?.id ?: (draft.id?.value ?: "p_${UUID.randomUUID().toString().take(8)}")
            val existingManual = existing?.let { decodeStringSet(it.manuallyEditedFieldsJson) }.orEmpty().toMutableSet()
            if (markManual) {
                if (draft.name.isNotBlank()) existingManual.add("name")
                if (draft.ageText.isNotBlank()) existingManual.add("age")
                if (draft.city.isNotBlank()) existingManual.add("city")
                if (draft.job.isNotBlank()) existingManual.add("job")
                if (!draft.mbti.isNullOrBlank()) existingManual.add("mbti")
                if (!draft.zodiac.isNullOrBlank()) existingManual.add("zodiac")
            }

            val cleanName = draft.name.trim().take(20)
            val cleanAge = draft.ageText.trim().take(3)
            val cleanCity = draft.city.trim().take(20)
            val cleanJob = draft.job.trim().take(24)
            val bio = buildBio(cleanAge, cleanCity, cleanJob)

            val entity = if (existing != null) {
                existing.copy(
                    name = cleanName,
                    bio = bio,
                    ageText = cleanAge,
                    city = cleanCity,
                    job = cleanJob,
                    mbti = draft.mbti?.trim()?.takeIf { it.isNotEmpty() },
                    zodiac = draft.zodiac?.trim()?.takeIf { it.isNotEmpty() },
                    paletteIndex = draft.paletteIndex.coerceIn(0, 5),
                    avatarIndex = draft.avatarIndex.coerceIn(0, 11),
                    photoPath = draft.photoPath,
                    manuallyEditedFieldsJson = json.encodeToString(existingManual.toList()),
                    updatedAtMillis = now
                )
            } else {
                PersonEntity(
                    id = id,
                    name = cleanName,
                    bio = bio,
                    tagsJson = "[]",
                    phase = RelationPhase.UNKNOWN.wireValue,
                    mbti = draft.mbti?.trim()?.takeIf { it.isNotEmpty() },
                    zodiac = draft.zodiac?.trim()?.takeIf { it.isNotEmpty() },
                    scoresJson = null,
                    paletteIndex = draft.paletteIndex.coerceIn(0, 5),
                    avatarIndex = draft.avatarIndex.coerceIn(0, 11),
                    photoPath = draft.photoPath,
                    pinned = false,
                    ageText = cleanAge,
                    city = cleanCity,
                    job = cleanJob,
                    trait = "",
                    ratio = null,
                    observationJson = null,
                    lifeJson = "[]",
                    memoriesJson = "[]",
                    recentJson = null,
                    insightJson = null,
                    trendJson = "[]",
                    manuallyEditedFieldsJson = json.encodeToString(existingManual.toList()),
                    factsCursorRoundId = null,
                    profileCursorRoundId = null,
                    archivedRoundCount = 0,
                    updatedAtMillis = now
                )
            }
            db.personDao().upsert(entity)
            existing?.photoPath?.takeUnless { it == entity.photoPath }
        }
        if (replaced != null) media?.discardUnreferenced(listOf(replaced))
    }

    override suspend fun togglePin(id: PersonId): CommitResult = safeCommit {
        db.withTransaction {
            val person = db.personDao().getById(id.value) ?: return@withTransaction
            val willPin = !person.pinned
            db.personDao().clearAllPins()
            if (willPin) {
                db.personDao().setPinned(id.value, true)
            }
        }
    }

    /**
     * 级联删除人物、详情、聊天、补充互动、归档候选、GuideCache 及活动记录；
     * 使用账本（usage_events）匿名化保留（personId 置 null，标「已删除人物」），不断账。
     */
    override suspend fun deletePerson(id: PersonId): CommitResult = safeCommit {
        val removed = db.withTransaction {
            val person = db.personDao().getById(id.value) ?: return@withTransaction emptyList()
            val keys = listOfNotNull(person.photoPath)
            db.usageEventDao().anonymizeForPerson(id.value, "已删除人物")
            db.activityDao().deleteForPerson(id.value)
            db.personDao().deleteById(id.value)
            keys
        }
        if (removed.isNotEmpty()) media?.discardUnreferenced(removed)
    }

    override suspend fun updateObservation(
        personId: PersonId,
        trait: String,
        observation: Observation?
    ): CommitResult = updatePersonEntity(personId) { entity ->
        entity.copy(
            trait = trait.trim().take(60),
            observationJson = observation?.let { json.encodeToString(it) },
            manuallyEditedFieldsJson = entity.markManual("observation"),
            updatedAtMillis = clock.epochMs()
        )
    }

    override suspend fun replaceLifeItems(personId: PersonId, items: List<LifeItem>): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                lifeJson = json.encodeToString(items.takeLast(200)),
                manuallyEditedFieldsJson = entity.markManual("life"),
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun replaceMemories(personId: PersonId, items: List<MemoryItem>): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                memoriesJson = json.encodeToString(items.take(200)),
                manuallyEditedFieldsJson = entity.markManual("memories"),
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun updateRecentStatus(personId: PersonId, recent: RecentStatus?): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                recentJson = recent?.let { json.encodeToString(it.copy(validUntil = normalizeExpiry(it.validUntil))) },
                manuallyEditedFieldsJson = entity.markManual("recent"),
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun updateInsight(personId: PersonId, insight: RelationshipInsight?): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                insightJson = insight?.let { json.encodeToString(it) },
                manuallyEditedFieldsJson = entity.markManual("insight"),
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun saveSupplement(item: SupplementItem): CommitResult = safeCommit {
        require(item.text.isNotBlank()) { "补充互动正文不能为空" }
        val now = clock.epochMs()
        db.withTransaction {
            val person = db.personDao().getById(item.personId.value)
                ?: throw IllegalStateException("人物不存在，无法保存补充互动")
            val id = item.id.ifBlank { "sup_${UUID.randomUUID()}" }
            val previous = db.supplementDao().getById(id)
            require(previous == null || previous.personId == person.id) { "补充互动不属于当前人物" }
            val date = requireNotNull(parseExpiry(item.date.trim().ifEmpty { clock.today() })) {
                "补充互动日期须采用 YYYY-MM-DD 格式"
            }
            val kind = item.kind.wireValue
            val text = item.text.trim()
            val factsToken = when {
                text.isEmpty() -> null
                previous != null && previous.date == date && previous.kind == kind && previous.text == text -> previous.factsPendingToken
                else -> UUID.randomUUID().toString()
            }
            val entity = SupplementEntity(
                id = id,
                personId = item.personId.value,
                date = date,
                kind = kind,
                text = text,
                audioPath = null,
                audioMime = null,
                createdAtMillis = previous?.createdAtMillis ?: item.createdAtMillis.takeIf { it > 0L } ?: now,
                factsPendingToken = factsToken
            )
            db.supplementDao().upsert(entity)
            db.activityDao().insert(
                ProfileActivityEntity(
                    id = "act_${UUID.randomUUID().toString().take(8)}",
                    personId = person.id,
                    personName = person.name,
                    kind = ActivityKind.SUPPLEMENT.wireValue,
                    title = "${item.kind.label}：${item.text.trim().take(24)}",
                    createdAtMillis = now
                )
            )
        }
    }

    override suspend fun deleteSupplement(personId: PersonId, supplementId: String): CommitResult = safeCommit {
        db.supplementDao().deleteById(personId.value, supplementId)
    }

    /**
     * 双轨归档：
     * 1. 校验人物仍存在，防删人物后孤儿归档；
     * 2. 选中候选标记为 archived=true 保留在 ReplyCandidate 表；
     * 3. 本轮捕获消息与选中候选（作为 USER 回复）一并写入 chat_messages 真实对话流水并递增 archivedRoundCount。
     */
    override suspend fun commitRoundAndArchive(
        round: RoundContext,
        capturedMessages: List<CapturedMessage>,
        selectedCandidateIds: List<CandidateId>
    ): CommitResult = safeCommit {
        val now = clock.epochMs()
        val dayKey = dayFmt.format(Instant.ofEpochMilli(now))
        db.withTransaction {
            val person = db.personDao().getById(round.personId.value)
                ?: throw IllegalStateException("当前人物已删除，无法归档本轮对话")
            val candidateDao = db.replyCandidateDao()
            val expiredBefore = now - candidateRetentionMillis
            if (db.chatDao().containsRound(person.id, round.roundId.value)) {
                candidateDao.deleteUnarchivedBefore(person.id, expiredBefore)
                return@withTransaction
            }

            val ids = selectedCandidateIds.map { it.value }.distinct()
            require(ids.size <= 1) { "每轮最多归档一条选中候选" }
            val selected = if (ids.isEmpty()) null else {
                candidateDao.getByIds(ids).singleOrNull()?.takeIf {
                    it.personId == person.id && !it.archived && it.text.isNotBlank()
                } ?: throw IllegalArgumentException("选中候选不可归档")
            }

            val rows = mutableListOf<ChatMessageEntity>()
            var seq = 0L
            capturedMessages.forEach { msg ->
                if (msg.text.isNotBlank()) {
                    rows.add(
                        ChatMessageEntity(
                            id = "${round.roundId.value}_m_${seq++}",
                            personId = round.personId.value,
                            roundId = round.roundId.value,
                            role = msg.role.name,
                            text = msg.text.trim(),
                            epochMillis = now + seq,
                            dayKey = dayKey
                        )
                    )
                }
            }
            selected?.let { cand ->
                rows.add(
                    ChatMessageEntity(
                        id = "${round.roundId.value}_u_${seq++}",
                        personId = round.personId.value,
                        roundId = round.roundId.value,
                        role = MessageRole.SELF.name,
                        text = cand.text.trim(),
                        epochMillis = now + seq,
                        dayKey = dayKey
                    )
                )
                candidateDao.markArchived(ids)
            }
            candidateDao.deleteUnarchivedBefore(person.id, expiredBefore)

            if (rows.isNotEmpty()) {
                db.chatDao().insertAll(rows)
                val allChats = db.chatDao().getForPerson(round.personId.value)
                val updatedTrend = computeLocalTrend(allChats)
                val updatedRatio = computeLocalRatio(allChats)
                db.personDao().upsert(
                    person.copy(
                        archivedRoundCount = person.archivedRoundCount + 1,
                        trendJson = json.encodeToString(updatedTrend),
                        ratio = updatedRatio,
                        updatedAtMillis = now
                    )
                )
            }
        }
    }

    override suspend fun getRecentHistoryLines(personId: PersonId, maxRounds: Int): List<String> {
        val all = db.chatDao().getForPerson(personId.value)
        if (all.isEmpty()) return emptyList()
        val recentRoundIds = all.map { it.roundId }.distinct().takeLast(maxRounds).toSet()
        return all.filter { it.roundId in recentRoundIds }.map { msg ->
            val speaker = if (msg.role == MessageRole.SELF.name) "USER" else "PARTNER"
            "$speaker: ${msg.text}"
        }
    }

    override suspend fun getUnprocessedEventsForFacts(personId: PersonId): FactsInput = db.withTransaction {
        val person = db.personDao().getById(personId.value) ?: return@withTransaction FactsInput(0, null, emptyList(), emptyList())
        val rounds = db.chatDao().getInArchiveOrder(person.id).groupByArchiveRound()
        val pending = rounds.afterCursor(person.factsCursorRoundId)
        val supplements = db.supplementDao().getPendingFacts(person.id)
        val events = mutableListOf<String>()
        val totalBudget = 12_000
        val supplementReserve = if (supplements.isEmpty()) 0 else 2_500
        var remaining = totalBudget - supplementReserve
        var lastRound: String? = null
        var includedRounds = 0
        for (round in pending) {
            val lines = round.map { it.asPromptEvent().take(2_000) }
            val size = lines.sumOf { it.length + 1 }
            if (size > remaining && includedRounds > 0) break
            // 超长单轮只限制模型输入，完整对话仍保存在 chat_messages。
            val included = boundedPromptLines(lines, remaining)
            events += included
            remaining -= included.sumOf { it.length + 1 }
            lastRound = round.first().roundId
            includedRounds++
        }
        remaining += supplementReserve
        val includedSupplements = mutableListOf<SupplementFactsCursor>()
        for (supplement in supplements) {
            val line = supplement.asPromptEvent().take(2_000)
            if (line.length + 1 > remaining) break
            events += line
            remaining -= line.length + 1
            includedSupplements += SupplementFactsCursor(supplement.id, checkNotNull(supplement.factsPendingToken))
        }
        FactsInput(
            pendingRoundCount = pending.size,
            latestRoundId = lastRound ?: person.factsCursorRoundId?.takeIf { it in rounds },
            events = events,
            supplements = includedSupplements,
            hasMore = includedRounds < pending.size || includedSupplements.size < supplements.size,
            cursorAtRead = ArchiveCursor(person.factsCursorRoundId)
        )
    }

    override suspend fun getWindowEventsForProfile(
        personId: PersonId,
        maxRounds: Int
    ): ProfileInput = db.withTransaction {
        require(maxRounds > 0) { "画像窗口轮数必须大于零" }
        val person = db.personDao().getById(personId.value) ?: return@withTransaction ProfileInput(0, null, emptyList())
        val rounds = db.chatDao().getInArchiveOrder(person.id).groupByArchiveRound()
        val windowEvents = rounds.values.toList().takeLast(maxRounds).flatten().map { it.asPromptEvent() }
        val supplements = db.supplementDao().getForPerson(person.id).filter { it.text.isNotBlank() }.takeLast(15)
        ProfileInput(
            pendingRoundCount = rounds.afterCursor(person.profileCursorRoundId).size,
            latestRoundId = rounds.keys.lastOrNull(),
            events = boundedPromptLines(windowEvents.asReversed(), 9_000).asReversed() +
                boundedPromptLines(supplements.asReversed().map { it.asPromptEvent() }, 3_000).asReversed(),
            cursorAtRead = ArchiveCursor(person.profileCursorRoundId)
        )
    }

    private fun boundedPromptLines(lines: List<String>, charBudget: Int): List<String> = buildList {
        var remaining = charBudget
        for (line in lines) {
            if (remaining <= 1) break
            val bounded = line.take(minOf(2_000, remaining - 1))
            add(bounded)
            remaining -= bounded.length + 1
        }
    }

    private fun Map<String, List<ChatMessageEntity>>.afterCursor(cursor: String?): List<List<ChatMessageEntity>> {
        if (cursor == null) return values.toList()
        val index = keys.indexOf(cursor)
        // 旧版本仅在没有聊天游标时写入补充 ID。
        if (index < 0 && cursor.startsWith("sup_")) return values.toList()
        if (index < 0) {
            L.w("cursor not found in rounds, recovering from full archive")
            return values.toList()
        }
        return values.drop(index + 1)
    }

    private fun ChatMessageEntity.asPromptEvent(): String =
        "[$dayKey] ${if (role == MessageRole.SELF.name) "USER" else "PARTNER"}: $text"

    private fun SupplementEntity.asPromptEvent(): String =
        "[$date] 线下补充(${SupplementKind.fromWire(kind).label}): $text"

    override suspend fun applyBgFactsResult(
        personId: PersonId,
        output: BgFactsPromptOutput,
        input: FactsInput,
        usage: UsageEntry
    ): CommitResult = safeCommit {
        val now = clock.epochMs()
        db.withTransaction {
            val entity = db.personDao().getById(personId.value) ?: error("提取完成前人物已删除")
            check(input.cursorAtRead == null || input.cursorAtRead.roundId == entity.factsCursorRoundId) {
                "归档游标已变化，旧提取结果已作废"
            }
            val supplementsUnchanged = input.supplements.all { cursor ->
                db.supplementDao().getById(cursor.id)?.let { it.personId == entity.id && it.factsPendingToken == cursor.token } == true
            }
            check(supplementsUnchanged) { "补充互动已更改，旧提取结果已作废" }
            db.usageEventDao().insert(usage.toEntity(entity.name))
            val manual = decodeStringSet(entity.manuallyEditedFieldsJson)

            // 基础资料仅填补本地为空且未被人工修改的字段
            val idPatch = output.identity
            val nextName = if ("name" !in manual && entity.name.isBlank() && !idPatch?.name.isNullOrBlank()) {
                idPatch!!.name!!.trim().take(20)
            } else entity.name
            val nextAge = if ("age" !in manual && entity.ageText.isBlank() && idPatch?.age != null && idPatch.age in 1..120) {
                idPatch.age.toString()
            } else entity.ageText
            val nextCity = if ("city" !in manual && entity.city.isBlank() && !idPatch?.city.isNullOrBlank()) {
                idPatch!!.city!!.trim().take(20)
            } else entity.city
            val nextJob = if ("job" !in manual && entity.job.isBlank() && !idPatch?.job.isNullOrBlank()) {
                idPatch!!.job!!.trim().take(24)
            } else entity.job
            val nextMbti = if ("mbti" !in manual && entity.mbti.isNullOrBlank() && !idPatch?.mbti.isNullOrBlank()) {
                idPatch!!.mbti!!.trim()
            } else entity.mbti
            val nextZodiac = if ("zodiac" !in manual && entity.zodiac.isNullOrBlank() && !idPatch?.zodiac.isNullOrBlank()) {
                idPatch!!.zodiac!!.trim()
            } else entity.zodiac

            // 增量应用 life[]
            val lifeList = decodeLife(entity.lifeJson).toMutableList()
            var lifeSeq = nextSequence(lifeList.map { it.id }, "L")
            output.life.takeUnless { "life" in manual }.orEmpty().forEach { op ->
                when (op.op) {
                    "add" -> if (!op.content.isNullOrBlank()) {
                        lifeList.add(LifeItem("L${lifeSeq++}", op.category?.ifBlank { "日常" } ?: "日常", op.content.trim()))
                    }
                    "update" -> {
                        val idx = lifeList.indexOfFirst { it.id == op.targetId }
                        if (idx >= 0 && !op.content.isNullOrBlank()) {
                            lifeList[idx] = lifeList[idx].copy(
                                category = op.category?.takeIf { it.isNotBlank() } ?: lifeList[idx].category,
                                content = op.content.trim()
                            )
                        }
                    }
                    "remove" -> lifeList.removeAll { it.id == op.targetId }
                }
            }

            // 增量应用 memories[]
            val memList = decodeMemories(entity.memoriesJson).toMutableList()
            var memSeq = nextSequence(memList.map { it.id }, "M")
            var addedMemories = 0
            output.memories.takeUnless { "memories" in manual }.orEmpty().forEach { op ->
                when (op.op) {
                    "add" -> if (!op.title.isNullOrBlank() && !op.content.isNullOrBlank()) {
                        memList.add(
                            MemoryItem(
                                id = "M${memSeq++}",
                                fullDate = op.date?.takeIf { it.isNotBlank() } ?: clock.today(),
                                title = op.title.trim(),
                                content = op.content.trim(),
                                status = MemoryStatus.fromWire(op.status)
                            )
                        )
                        addedMemories++
                    }
                    "update" -> {
                        val idx = memList.indexOfFirst { it.id == op.targetId }
                        if (idx >= 0) {
                            memList[idx] = memList[idx].copy(
                                fullDate = op.date?.takeIf { it.isNotBlank() } ?: memList[idx].fullDate,
                                title = op.title?.takeIf { it.isNotBlank() }?.trim() ?: memList[idx].title,
                                content = op.content?.takeIf { it.isNotBlank() }?.trim() ?: memList[idx].content,
                                status = MemoryStatus.fromWire(op.status) ?: memList[idx].status
                            )
                        }
                    }
                    "remove" -> memList.removeAll { it.id == op.targetId }
                }
            }

            // 应用 recent
            val nextRecentJson = when (output.recent?.op?.takeUnless { "recent" in manual }) {
                "clear" -> null
                "update" -> if (!output.recent.title.isNullOrBlank() && !output.recent.description.isNullOrBlank()) {
                    json.encodeToString(
                        RecentStatus(
                            title = output.recent.title.trim(),
                            description = output.recent.description.trim(),
                            highlights = output.recent.highlights.map { it.trim().take(22) }.filter { it.isNotEmpty() }.take(6),
                            validUntil = output.recent.validUntil?.let(::parseExpiry)
                        )
                    )
                } else entity.recentJson
                else -> entity.recentJson
            }

            db.personDao().upsert(
                entity.copy(
                    name = nextName,
                    bio = buildBio(nextAge, nextCity, nextJob),
                    ageText = nextAge,
                    city = nextCity,
                    job = nextJob,
                    mbti = nextMbti,
                    zodiac = nextZodiac,
                    lifeJson = if ("life" in manual) entity.lifeJson else json.encodeToString(lifeList.takeLast(200)),
                    memoriesJson = if ("memories" in manual) entity.memoriesJson else json.encodeToString(memList.takeLast(200)),
                    recentJson = nextRecentJson,
                    factsCursorRoundId = input.latestRoundId ?: entity.factsCursorRoundId?.takeUnless { it.startsWith("sup_") },
                    updatedAtMillis = now
                )
            )
            input.supplements.forEach { db.supplementDao().markFactsProcessed(entity.id, it.id, it.token) }
            if (addedMemories > 0) {
                db.activityDao().insert(
                    ProfileActivityEntity(
                        id = "act_${UUID.randomUUID().toString().take(8)}",
                        personId = entity.id,
                        personName = nextName,
                        kind = ActivityKind.MEMORY.wireValue,
                        title = "新增 $addedMemories 条共同记忆",
                        createdAtMillis = now
                    )
                )
            }
        }
    }

    override suspend fun applyBgProfileResult(
        personId: PersonId,
        output: BgProfilePromptOutput,
        newProfileCursorRoundId: String,
        usage: UsageEntry,
        cursorAtRead: ArchiveCursor?
    ): CommitResult = safeCommit {
        val now = clock.epochMs()
        db.withTransaction {
            val entity = db.personDao().getById(personId.value) ?: error("画像更新完成前人物已删除")
            check(cursorAtRead == null ||
                cursorAtRead.roundId == entity.profileCursorRoundId &&
                db.chatDao().containsRound(entity.id, newProfileCursorRoundId)
            ) { "归档游标已变化，旧画像结果已作废" }
            val manual = decodeStringSet(entity.manuallyEditedFieldsJson)

            val nextTagsJson = output.tags
                ?.map { it.trim().take(20) }
                ?.filter { it.isNotEmpty() }
                ?.take(3)
                ?.takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(it) }
                ?: entity.tagsJson

            val observationPatch = output.observation?.takeUnless { "observation" in manual }
            val nextTrait = observationPatch?.trait.clean()?.take(60) ?: entity.trait
            val nextObservationJson = observationPatch
                ?.mergeWith(decodeObservationPatch(entity.observationJson))
                ?.let { json.encodeToString(it) } ?: entity.observationJson

            val nextPhase = RelationPhase.entries.firstOrNull { it.wireValue == output.phase.clean() }?.wireValue
                ?: entity.phase

            val nextScoresJson = output.scores?.let { patch ->
                val old = decodeScorePatch(entity.scoresJson)
                val merged = BgScoresOutput(
                    intimacy = patch.intimacy?.coerceIn(0, 100) ?: old?.intimacy,
                    emotion = patch.emotion?.coerceIn(0, 100) ?: old?.emotion,
                    trust = patch.trust?.coerceIn(0, 100) ?: old?.trust,
                    safety = patch.safety?.coerceIn(0, 100) ?: old?.safety,
                    initiative = patch.initiative?.coerceIn(0, 100) ?: old?.initiative
                )
                merged.takeUnless { it == BgScoresOutput() }?.let { json.encodeToString(it) }
            } ?: entity.scoresJson

            val nextInsightJson = output.insight?.takeUnless { "insight" in manual }?.let { ins ->
                json.encodeToString(
                    RelationshipInsight(
                        title = ins.title.trim().take(100),
                        description = ins.description.trim().take(1200)
                    )
                )
            } ?: entity.insightJson

            db.personDao().upsert(
                entity.copy(
                    tagsJson = nextTagsJson,
                    trait = nextTrait,
                    observationJson = nextObservationJson,
                    phase = nextPhase,
                    scoresJson = nextScoresJson,
                    insightJson = nextInsightJson,
                    profileCursorRoundId = newProfileCursorRoundId,
                    updatedAtMillis = now
                )
            )
            db.usageEventDao().insert(usage.toEntity(entity.name))
            db.activityDao().insert(
                ProfileActivityEntity(
                    id = "act_${UUID.randomUUID().toString().take(8)}",
                    personId = entity.id,
                    personName = entity.name,
                    kind = ActivityKind.PROFILE_UPDATE.wireValue,
                    title = "更新了关系画像与状态评估",
                    createdAtMillis = now
                )
            )
        }
    }

    override suspend fun exportPortable(personIds: List<PersonId>?): KnowledgeExportEnvelope = exportRecords(personIds, false)

    suspend fun exportPreparedArchive(personIds: List<PersonId>? = null): KnowledgeExportEnvelope = exportRecords(personIds, true)

    private suspend fun exportRecords(personIds: List<PersonId>?, full: Boolean): KnowledgeExportEnvelope = db.withTransaction {
        val all = db.personDao().getAll()
        val filterSet = personIds?.map { it.value }?.toSet()
        val selected = if (filterSet == null) all else all.filter { it.id in filterSet }
        val pinned = selected.firstOrNull { it.pinned }?.id
        KnowledgeExportEnvelope(
            format = PORTABLE_FORMAT,
            version = if (full) ARCHIVE_VERSION else PORTABLE_VERSION,
            avatarLibrary = "roles12",
            records = selected.map { e ->
                val life = decodeLife(e.lifeJson)
                val memories = decodeMemories(e.memoriesJson)
                ExportedPersonRecord(
                    id = e.id,
                    name = e.name,
                    bio = e.bio,
                    tags = decodeStringList("tagsJson", e.tagsJson),
                    phase = e.phase,
                    scores = if (full) decodeScorePatch(e.scoresJson)?.let {
                        listOf(it.intimacy, it.emotion, it.trust, it.safety, it.initiative)
                    } else decodeScores(e.scoresJson)?.toOrderedList(),
                    kind = e.avatarIndex,
                    palette = e.paletteIndex,
                    age = e.ageText,
                    city = e.city,
                    job = e.job,
                    mbti = e.mbti.orEmpty(),
                    zodiac = e.zodiac.orEmpty(),
                    trait = e.trait,
                    ratio = e.ratio,
                    observation = if (full) null else decodeObservation(e.observationJson),
                    life = if (full) emptyList() else life.map { listOf(it.category, it.content) },
                    memories = if (full) emptyList() else memories.filter { it.status != MemoryStatus.CANCELLED }
                        .map { listOf(it.fullDate, it.title, it.content) },
                    recent = if (full) e.recentJson?.let { json.decodeFromString<RecentStatus>(it) }
                    else activeRecent(e.recentJson),
                    insight = decodeInsight(e.insightJson),
                    trend = decodeTrend(e.trendJson),
                    photoPath = e.photoPath.takeIf { full },
                    supplements = if (full) db.supplementDao().getForPerson(e.id).map { it.exportRecord() } else emptyList(),
                    chatMessages = if (full) db.chatDao().getInArchiveOrder(e.id).map { it.exportRecord() } else emptyList(),
                    archivedRoundCount = if (full) e.archivedRoundCount else 0,
                    manuallyEditedFields = if (full) decodeStringSet(e.manuallyEditedFieldsJson) else emptySet(),
                    memoryItems = memories.takeIf { full },
                    lifeItems = life.takeIf { full },
                    observationPatch = if (full) decodeObservationPatch(e.observationJson) else null,
                    factsCursorRoundId = e.factsCursorRoundId.takeIf { full },
                    profileCursorRoundId = e.profileCursorRoundId.takeIf { full },
                    updatedAtMillis = e.updatedAtMillis.takeIf { full }
                )
            },
            pinned = pinned,
            exportedAt = Instant.ofEpochMilli(clock.epochMs()).toString(),
            userProfile = if (full && personIds == null) db.userProfileDao().getSelf()?.exportRecord() else null
        )
    }

    private fun ChatMessageEntity.exportRecord() = ChatRecord(
        id = id,
        personId = PersonId(personId),
        roundId = RoundId(roundId),
        role = MessageRole.valueOf(role),
        text = text,
        epochMillis = epochMillis,
        dayKey = dayKey
    )

    private fun UserProfileEntity.exportRecord() = ExportedUserProfile(
        profile = UserProfile(
            name = name,
            ageText = ageText,
            city = city,
            job = job,
            mbti = mbti,
            zodiac = zodiac,
            intro = intro,
            photoPath = photoPath,
            avatarIndex = avatarIndex,
            customOptions = json.decodeFromString(customOptionsJson),
            choices = json.decodeFromString(choicesJson)
        ),
        updatedAtMillis = updatedAtMillis
    )

    private fun SupplementEntity.exportRecord() = ExportedSupplement(
        date = date,
        kind = SupplementKind.fromWire(kind),
        text = text,
        createdAtMillis = createdAtMillis,
        factsPending = factsPendingToken != null && text.isNotBlank()
    )

    /** 便携增量导入（不覆盖已有同 ID 人物） */
    override suspend fun importPortable(envelope: KnowledgeExportEnvelope): CommitResult = importRecords(envelope, false)

    suspend fun importPreparedArchive(envelope: KnowledgeExportEnvelope): CommitResult = importRecords(envelope, true)

    private suspend fun importRecords(envelope: KnowledgeExportEnvelope, withMedia: Boolean): CommitResult = safeCommit {
        val full = envelope.version == ARCHIVE_VERSION
        val supportedVersion = if (withMedia) full || envelope.version == LEGACY_ARCHIVE_VERSION
        else envelope.version == PORTABLE_VERSION
        require(envelope.format == PORTABLE_FORMAT && supportedVersion) {
            "不支持的导入格式或版本"
        }
        require(envelope.avatarLibrary in setOf("roles2", "roles12")) { "不支持的头像库版本" }
        val self = envelope.userProfile
        require(full || self == null) { "旧版备份不支持个人资料" }
        require(envelope.records.isNotEmpty() || self != null) { "备份没有人物记录或个人资料" }
        if (self != null) {
            require(self.profile.photoPath?.let(PrivateMediaKey::isAvatar) != false) { "个人头像键不合法" }
            require(self.profile.avatarIndex in 0..11 && self.updatedAtMillis >= 0L) { "个人资料格式无效" }
        }
        val records = envelope.records.mapIndexed { index, record -> record.validated(index + 1, withMedia, full) }
        require(records.map { it.id }.distinct().size == records.size) { "备份包含重复人物 ID" }
        val chatIds = records.flatMap { record -> record.chatMessages.map { it.id } }
        require(chatIds.toSet().size == chatIds.size) { "备份包含重复聊天 ID" }
        require(envelope.pinned == null || records.any { it.id == envelope.pinned }) { "备份的置顶人物不在人物列表中" }
        val now = clock.epochMs()
        db.withTransaction {
            val restorePin = withMedia && envelope.pinned != null && db.personDao().getAll().none { it.pinned }
            val existingChatIds = chatIds.chunked(500).flatMap { db.chatDao().getExistingMessageIds(it) }.toSet()
            if (self != null && db.userProfileDao().getSelf() == null) {
                db.userProfileDao().upsert(self.toEntity())
            }
            records.forEach { rec ->
                val targetId = if (db.personDao().getById(rec.id) == null) {
                    rec.id
                } else {
                    "imp_${UUID.randomUUID()}"
                }
                val scores = rec.scores?.let {
                    BgScoresOutput(it[0], it[1], it[2], it[3], it[4])
                }
                val lifeItems = rec.lifeItems ?: rec.life.mapIndexed { idx, pair ->
                    LifeItem("L${idx + 1}", pair[0], pair[1])
                }
                val memItems = rec.memoryItems ?: rec.memories.mapIndexed { idx, triple ->
                    MemoryItem("M${idx + 1}", triple[0], triple[1], triple[2])
                }
                db.personDao().upsert(
                    PersonEntity(
                        id = targetId,
                        name = rec.name,
                        bio = if (full) rec.bio else rec.bio.ifBlank { buildBio(rec.age, rec.city, rec.job) },
                        tagsJson = json.encodeToString(rec.tags),
                        phase = RelationPhase.fromWireOrLegacy(rec.phase).wireValue,
                        mbti = rec.mbti.takeIf { it.isNotBlank() },
                        zodiac = rec.zodiac.takeIf { it.isNotBlank() },
                        scoresJson = scores?.let { json.encodeToString(it) },
                        paletteIndex = rec.palette.coerceIn(0, 5),
                        avatarIndex = rec.kind.coerceIn(0, 11),
                        photoPath = rec.photoPath,
                        pinned = restorePin && rec.id == envelope.pinned,
                        ageText = rec.age,
                        city = rec.city,
                        job = rec.job,
                        trait = rec.trait,
                        ratio = rec.ratio,
                        observationJson = rec.observationPatch?.let { json.encodeToString(it) }
                            ?: rec.observation?.let { json.encodeToString(it) },
                        lifeJson = json.encodeToString(lifeItems),
                        memoriesJson = json.encodeToString(memItems),
                        recentJson = rec.recent?.let { json.encodeToString(it) },
                        insightJson = rec.insight?.let { json.encodeToString(it) },
                        trendJson = json.encodeToString(rec.trend),
                        manuallyEditedFieldsJson = json.encodeToString(rec.manuallyEditedFields),
                        factsCursorRoundId = rec.factsCursorRoundId,
                        profileCursorRoundId = rec.profileCursorRoundId,
                        archivedRoundCount = rec.archivedRoundCount,
                        updatedAtMillis = rec.updatedAtMillis ?: now
                    )
                )
                if (rec.chatMessages.isNotEmpty()) {
                    db.chatDao().insertAll(rec.chatMessages.map { message ->
                        val legacyPrefix = "${rec.id}_legacy_"
                        val id = when {
                            message.id.startsWith(legacyPrefix) && (targetId != rec.id || message.id in existingChatIds) ->
                                legacySequence(rec.id, message.id)
                                    ?.let { "${targetId}_legacy_import_${UUID.randomUUID()}_$it" }
                                    ?: "${targetId}_legacy_${UUID.randomUUID()}"
                            message.id in existingChatIds -> "imp_${UUID.randomUUID()}"
                            else -> message.id
                        }
                        ChatMessageEntity(
                            id = id,
                            personId = targetId,
                            roundId = message.roundId.value,
                            role = message.role.name,
                            text = message.text,
                            epochMillis = message.epochMillis,
                            dayKey = message.dayKey
                        )
                    })
                }
                rec.supplements.forEach { entry ->
                    db.supplementDao().upsert(
                        SupplementEntity(
                            id = "sup_${UUID.randomUUID()}",
                            personId = targetId,
                            date = entry.date,
                            kind = entry.kind.wireValue,
                            text = entry.text,
                            audioPath = null,
                            audioMime = null,
                            createdAtMillis = entry.createdAtMillis,
                            factsPendingToken = if (entry.factsPending) UUID.randomUUID().toString() else null
                        )
                    )
                }
            }
        }
    }

    private fun ExportedUserProfile.toEntity(): UserProfileEntity = UserProfileEntity(
        name = profile.name,
        ageText = profile.ageText,
        city = profile.city,
        job = profile.job,
        mbti = profile.mbti,
        zodiac = profile.zodiac,
        intro = profile.intro,
        photoPath = profile.photoPath,
        avatarIndex = profile.avatarIndex,
        customOptionsJson = json.encodeToString(profile.customOptions),
        choicesJson = json.encodeToString(profile.choices),
        updatedAtMillis = updatedAtMillis
    )

    private fun ExportedPersonRecord.validated(position: Int, withMedia: Boolean, full: Boolean): ExportedPersonRecord {
        val prefix = "备份第 $position 个人物："
        require(id.isNotBlank()) { "${prefix}缺少 ID" }
        require(name.isNotBlank()) { "${prefix}昵称不能为空" }
        val cleanAge = age.trim()
        require(cleanAge.isEmpty() || cleanAge.toIntOrNull()?.let { it in 1..120 } == true) { "${prefix}年龄须为 1–120 或留空" }
        require(scores == null || scores.size == 5 && scores.all { it?.let { score -> score in 0..100 } ?: full }) {
            "${prefix}五维分数无效"
        }
        require(ratio == null || ratio in 0..100) { "${prefix}互动比例无效" }
        require(life.all { row -> row.size == 2 && row.all { it.isNotBlank() } }) { "${prefix}生活切片字段不完整" }
        require(memories.all { row -> row.size == 3 && row.all { it.isNotBlank() } }) { "${prefix}共同记忆字段不完整" }
        require(trend.all { it.date.isNotBlank() && it.score in 0..100 }) { "${prefix}互动趋势无效" }
        require(withMedia || photoPath == null && supplements.isEmpty()) { "${prefix}旧版备份不支持附件" }
        require(photoPath == null || PrivateMediaKey.isAvatar(photoPath)) { "${prefix}头像键不合法" }
        if (full) {
            require(archivedRoundCount >= 0 && (updatedAtMillis == null || updatedAtMillis >= 0L)) {
                "${prefix}归档计数或更新时间无效"
            }
            require(chatMessages.all {
                it.personId.value == id && it.id.isNotBlank() && it.roundId.value.isNotBlank() &&
                    it.text.isNotBlank() && it.dayKey.isNotBlank()
            }) { "${prefix}聊天记录字段不完整" }
            require(lifeItems.orEmpty().all { it.id.isNotBlank() && it.category.isNotBlank() && it.content.isNotBlank() }) {
                "${prefix}生活切片字段不完整"
            }
            require(memoryItems.orEmpty().all { it.id.isNotBlank() && it.fullDate.isNotBlank() && it.title.isNotBlank() }) {
                "${prefix}共同记忆字段不完整"
            }
            return copy(supplements = supplements.mapIndexed { index, item ->
                item.validated("${prefix}补充互动 ${index + 1}", preserveText = true)
            })
        }
        require(chatMessages.isEmpty() && archivedRoundCount == 0 && manuallyEditedFields.isEmpty() &&
            memoryItems == null && lifeItems == null && observationPatch == null &&
            factsCursorRoundId == null && profileCursorRoundId == null && updatedAtMillis == null &&
            supplements.none { it.factsPending }
        ) { "${prefix}旧版备份包含新版字段" }
        return copy(
            name = name.trim().take(20),
            bio = bio.trim().take(1200),
            tags = tags.cleaned(3, 20),
            age = cleanAge,
            city = city.trim().take(20),
            job = job.trim().take(24),
            mbti = mbti.trim().take(4),
            zodiac = zodiac.trim().take(12),
            trait = trait.trim().take(60),
            observation = observation?.let { entry ->
                entry.copy(
                    title = entry.title.trim().take(100),
                    description = entry.description.trim().take(1200),
                    label = entry.label.trim().take(30),
                    traits = entry.traits.take(4).map { it.copy(label = it.label.trim().take(1200), value = it.value.trim().take(1200)) },
                    advice = entry.advice.trim().take(1200)
                )
            },
            life = life.take(200).map { it.map { field -> field.trim().take(1200) } },
            memories = memories.take(200).map { it.map { field -> field.trim().take(1200) } },
            recent = recent?.let { entry ->
                entry.copy(
                    title = entry.title.trim().take(100),
                    description = entry.description.trim().take(1200),
                    highlights = entry.highlights.cleaned(6, 22),
                    validUntil = normalizeExpiry(entry.validUntil)
                )
            },
            insight = insight?.let { it.copy(title = it.title.trim().take(100), description = it.description.trim().take(1200)) },
            trend = trend.takeLast(2000).map { it.copy(date = it.date.trim().take(20)) },
            supplements = supplements.mapIndexed { index, item -> item.validated("${prefix}补充互动 ${index + 1}") }
        )
    }

    private fun ExportedSupplement.validated(label: String, preserveText: Boolean = false): ExportedSupplement {
        val normalizedDate = try {
            LocalDate.parse(date.trim()).toString()
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("$label 的日期格式无效", e)
        }
        require(!factsPending || text.isNotBlank()) { "$label 的待抽取正文为空" }
        require(createdAtMillis >= 0L) { "$label 的记录时间无效" }
        return copy(date = normalizedDate, text = if (preserveText) text else text.trim().take(5000))
    }

    private fun List<String>.cleaned(maxItems: Int, maxLength: Int): List<String> =
        asSequence().map { it.trim().take(maxLength) }.filter { it.isNotEmpty() }.distinct().take(maxItems).toList()

    private suspend fun updatePersonEntity(
        personId: PersonId,
        transform: (PersonEntity) -> PersonEntity
    ): CommitResult = safeCommit {
        db.withTransaction {
            val entity = db.personDao().getById(personId.value)
                ?: throw IllegalStateException("人物不存在")
            db.personDao().upsert(transform(entity))
        }
    }

    private suspend fun safeCommit(block: suspend () -> Unit): CommitResult = try {
        block()
        CommitResult.Success
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CommitResult.Failure(e.message ?: "保存失败，请重试")
    }

    private fun buildBio(age: String, city: String, job: String): String =
        listOfNotNull(
            age.takeIf { it.isNotBlank() }?.let { "${it}岁" },
            city.takeIf { it.isNotBlank() },
            job.takeIf { it.isNotBlank() }
        ).joinToString(" · ")

    private fun PersonEntity.markManual(field: String): String =
        json.encodeToString((decodeStringSet(manuallyEditedFieldsJson) + field).toList())

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private fun BgObservationOutput.mergeWith(old: BgObservationOutput?): BgObservationOutput? =
        BgObservationOutput(
            label = label.clean() ?: old?.label,
            title = title.clean() ?: old?.title,
            description = description.clean() ?: old?.description,
            traits = traits?.filter { it.label.isNotBlank() && it.value.isNotBlank() }
                ?.take(4)?.takeIf { it.isNotEmpty() } ?: old?.traits,
            advice = advice.clean() ?: old?.advice
        ).takeUnless { it == BgObservationOutput() }

    private fun PersonEntity.toSummary(): PersonSummary = PersonSummary(
        id = PersonId(id),
        name = name,
        bio = bio,
        tags = decodeStringList("tagsJson", tagsJson),
        phase = RelationPhase.fromWireOrLegacy(phase),
        mbti = mbti,
        zodiac = zodiac,
        scores = decodeScores(scoresJson),
        paletteIndex = paletteIndex,
        avatarIndex = avatarIndex,
        photoPath = photoPath,
        updatedAtMillis = updatedAtMillis
    )

    private fun PersonEntity.toDetail(
        chats: List<ChatMessageEntity>,
        supplements: List<SupplementEntity>
    ): PersonDetail {
        val groupedChats = chats.groupBy { it.dayKey }.entries.map { (day, list) ->
            ChatGroup(
                dayKey = day,
                messages = list.map { c ->
                    ChatRecord(
                        id = c.id,
                        personId = PersonId(c.personId),
                        roundId = RoundId(c.roundId),
                        role = try {
                            MessageRole.valueOf(c.role)
                        } catch (e: IllegalArgumentException) {
                            L.w("decode ChatMessage role failed cause=${e.javaClass.simpleName}")
                            MessageRole.OTHER
                        },
                        text = c.text,
                        epochMillis = c.epochMillis,
                        dayKey = c.dayKey
                    )
                }
            )
        }
        return PersonDetail(
            summary = toSummary(),
            ageText = ageText,
            city = city,
            job = job,
            trait = trait,
            ratio = ratio,
            observation = decodeObservation(observationJson),
            life = decodeLife(lifeJson),
            memories = decodeMemories(memoriesJson),
            recent = activeRecent(recentJson),
            insight = decodeInsight(insightJson),
            trend = decodeTrend(trendJson),
            chats = groupedChats,
            supplements = supplements.map { s ->
                SupplementItem(
                    id = s.id,
                    personId = PersonId(s.personId),
                    date = s.date,
                    kind = SupplementKind.fromWire(s.kind),
                    text = s.text,
                    createdAtMillis = s.createdAtMillis
                )
            },
            manuallyEditedFields = decodeStringSet(manuallyEditedFieldsJson),
            factsCursorRoundId = factsCursorRoundId,
            profileCursorRoundId = profileCursorRoundId,
            archivedRoundCount = archivedRoundCount
        )
    }

    private fun UsageEntry.toEntity(personName: String): UsageEventEntity = UsageEventEntity(
        id = id,
        personId = personId?.value,
        personDisplayLabel = personDisplayLabel.ifBlank { personName },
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

    private fun nextSequence(ids: List<String>, prefix: String): Int =
        (ids.maxOfOrNull { (it.removePrefix(prefix).toIntOrNull() ?: 0).coerceAtLeast(0) } ?: 0) + 1

    private inline fun <reified T> decodeOrNull(field: String, raw: String?): T? {
        if (raw == null) return null
        return try {
            json.decodeFromString<T>(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.w("decode DB JSON failed field=$field cause=${e.javaClass.simpleName} rawLen=${raw.length}")
            null
        }
    }

    private inline fun <reified T> decodeList(field: String, raw: String): List<T> =
        decodeOrNull<List<T>>(field, raw) ?: emptyList()

    private fun decodeStringList(field: String, raw: String): List<String> =
        decodeList(field, raw)

    private fun decodeStringSet(raw: String): Set<String> =
        decodeStringList("manuallyEditedFieldsJson", raw).toSet()

    private fun decodeScorePatch(raw: String?): BgScoresOutput? = decodeOrNull("scoresJson", raw)

    private fun decodeScores(raw: String?): RadarScores? {
        val scores = decodeScorePatch(raw) ?: return null
        return RadarScores(
            scores.intimacy ?: return null,
            scores.emotion ?: return null,
            scores.trust ?: return null,
            scores.safety ?: return null,
            scores.initiative ?: return null
        )
    }

    private fun decodeObservationPatch(raw: String?): BgObservationOutput? = decodeOrNull("observationJson", raw)

    private fun decodeObservation(raw: String?): Observation? {
        val observation = decodeObservationPatch(raw) ?: return null
        return Observation(
            observation.label ?: return null,
            observation.title ?: return null,
            observation.description ?: return null,
            observation.traits ?: return null,
            observation.advice ?: return null
        )
    }
    private fun decodeLife(raw: String): List<LifeItem> = decodeList("lifeJson", raw)
    private fun decodeMemories(raw: String): List<MemoryItem> = decodeList("memoriesJson", raw)
    private fun decodeRecent(raw: String?): RecentStatus? = decodeOrNull("recentJson", raw)
    private fun activeRecent(raw: String?): RecentStatus? {
        val recent = decodeRecent(raw) ?: return null
        val validUntil = recent.validUntil?.takeIf { it.isNotBlank() } ?: return recent
        val expiry = try {
            LocalDate.parse(validUntil)
        } catch (_: DateTimeParseException) {
            L.w("忽略无效截止日期的旧近况记录")
            return null
        }
        return recent.takeUnless { expiry.isBefore(LocalDate.parse(clock.today())) }
    }

    private fun normalizeExpiry(value: String?): String? = value.clean()?.let {
        requireNotNull(parseExpiry(it)) { "近况截止日期须采用 YYYY-MM-DD 格式" }
    }

    private fun parseExpiry(date: String): String? {
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return null
        return try {
            LocalDate.parse(date).toString()
        } catch (_: DateTimeParseException) {
            null
        }
    }
    private fun decodeInsight(raw: String?): RelationshipInsight? = decodeOrNull("insightJson", raw)
    private fun decodeTrend(raw: String): List<TrendPoint> = decodeList("trendJson", raw)
}
