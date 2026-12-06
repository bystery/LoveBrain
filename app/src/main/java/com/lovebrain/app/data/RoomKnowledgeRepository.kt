package com.lovebrain.app.data

import androidx.room.withTransaction
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.ProfileActivityEntity
import com.lovebrain.app.data.db.SupplementEntity
import com.lovebrain.app.data.db.UsageEventEntity
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.model.ActivityKind
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ExportedPersonRecord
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class RoomKnowledgeRepository(
    private val db: LoveBrainDatabase,
    private val clock: Clock
) : KnowledgeRepository {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())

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
        val now = clock.epochMs()
        db.withTransaction {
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
        }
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
     * 依决策 1A：级联删除人物、详情、聊天、补充互动、归档候选、GuideCache 及活动记录；
     * 使用账本（usage_events）匿名化保留（personId 置 null，标「已删除人物」），不断账。
     */
    override suspend fun deletePerson(id: PersonId): CommitResult = safeCommit {
        db.withTransaction {
            db.usageEventDao().anonymizeForPerson(id.value, "已删除人物")
            db.activityDao().deleteForPerson(id.value)
            db.personDao().deleteById(id.value)
        }
    }

    override suspend fun updateObservation(
        personId: PersonId,
        trait: String,
        observation: Observation?
    ): CommitResult = updatePersonEntity(personId) { entity ->
        entity.copy(
            trait = trait.trim().take(60),
            observationJson = observation?.let { json.encodeToString(it) },
            updatedAtMillis = clock.epochMs()
        )
    }

    override suspend fun replaceLifeItems(personId: PersonId, items: List<LifeItem>): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                lifeJson = json.encodeToString(items.take(200)),
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun replaceMemories(personId: PersonId, items: List<MemoryItem>): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                memoriesJson = json.encodeToString(items.take(200)),
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun updateRecentStatus(personId: PersonId, recent: RecentStatus?): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                recentJson = recent?.let { json.encodeToString(it) },
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun updateInsight(personId: PersonId, insight: RelationshipInsight?): CommitResult =
        updatePersonEntity(personId) { entity ->
            entity.copy(
                insightJson = insight?.let { json.encodeToString(it) },
                updatedAtMillis = clock.epochMs()
            )
        }

    override suspend fun saveSupplement(item: SupplementItem): CommitResult = safeCommit {
        val now = clock.epochMs()
        db.withTransaction {
            val person = db.personDao().getById(item.personId.value)
                ?: throw IllegalStateException("人物不存在，无法保存补充互动")
            val entity = SupplementEntity(
                id = item.id.ifBlank { "sup_${UUID.randomUUID().toString().take(8)}" },
                personId = item.personId.value,
                date = item.date.ifBlank { clock.today() },
                kind = item.kind.wireValue,
                text = item.text.trim(),
                audioPath = item.audioPath,
                audioMime = item.audioMime,
                createdAtMillis = if (item.createdAtMillis > 0L) item.createdAtMillis else now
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
     * 依决策 2A 双轨落地：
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

            val selectedEntities = if (selectedCandidateIds.isNotEmpty()) {
                val ids = selectedCandidateIds.map { it.value }
                val fetched = db.replyCandidateDao().getByIds(ids)
                require(fetched.all { it.personId == round.personId.value }) {
                    "候选不属于当前人物，拒绝归档"
                }
                db.replyCandidateDao().markArchived(ids)
                fetched
            } else {
                emptyList()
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
            selectedEntities.forEach { cand ->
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
            }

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

    override suspend fun getUnprocessedEventsForFacts(personId: PersonId): Pair<String?, List<String>> {
        val person = db.personDao().getById(personId.value) ?: return null to emptyList()
        val chats = db.chatDao().getForPerson(personId.value)
        val cursor = person.factsCursorRoundId
        val startIdx = if (cursor == null) 0 else {
            val lastIdx = chats.indexOfLast { it.roundId == cursor }
            if (lastIdx >= 0) lastIdx + 1 else 0
        }
        val unprocessedChats = chats.drop(startIdx)
        val supplements = db.supplementDao().getForPerson(personId.value)
        val events = mutableListOf<String>()
        unprocessedChats.forEach { c ->
            val speaker = if (c.role == MessageRole.SELF.name) "USER" else "PARTNER"
            events.add("[${c.dayKey}] $speaker: ${c.text}")
        }
        supplements.takeLast(10).forEach { s ->
            events.add("[${s.date}] 线下补充(${SupplementKind.fromWire(s.kind).label}): ${s.text}")
        }
        val latestRoundId = unprocessedChats.lastOrNull()?.roundId
            ?: cursor
            ?: supplements.lastOrNull()?.id
        return latestRoundId to events
    }

    override suspend fun getWindowEventsForProfile(
        personId: PersonId,
        maxRounds: Int
    ): Pair<String?, List<String>> {
        val chats = db.chatDao().getForPerson(personId.value)
        val roundIds = chats.map { it.roundId }.distinct().takeLast(maxRounds).toSet()
        val windowChats = chats.filter { it.roundId in roundIds }
        val supplements = db.supplementDao().getForPerson(personId.value).takeLast(15)
        val events = mutableListOf<String>()
        windowChats.forEach { c ->
            val speaker = if (c.role == MessageRole.SELF.name) "USER" else "PARTNER"
            events.add("[${c.dayKey}] $speaker: ${c.text}")
        }
        supplements.forEach { s ->
            events.add("[${s.date}] 线下补充(${SupplementKind.fromWire(s.kind).label}): ${s.text}")
        }
        val latestRoundId = windowChats.lastOrNull()?.roundId ?: supplements.lastOrNull()?.id
        return latestRoundId to events
    }

    override suspend fun applyBgFactsResult(
        personId: PersonId,
        output: BgFactsPromptOutput,
        newFactsCursorRoundId: String,
        usage: UsageEntry
    ): CommitResult = safeCommit {
        val now = clock.epochMs()
        db.withTransaction {
            val entity = db.personDao().getById(personId.value) ?: return@withTransaction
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
            var lifeSeq = lifeList.size + 1
            output.life.forEach { op ->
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
            var memSeq = memList.size + 1
            var addedMemories = 0
            output.memories.forEach { op ->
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
            val nextRecentJson = when (output.recent?.op) {
                "clear" -> null
                "update" -> if (!output.recent.title.isNullOrBlank() && !output.recent.description.isNullOrBlank()) {
                    json.encodeToString(
                        RecentStatus(
                            title = output.recent.title.trim(),
                            description = output.recent.description.trim(),
                            highlights = output.recent.highlights.map { it.trim().take(22) }.filter { it.isNotEmpty() }.take(6),
                            validUntil = output.recent.validUntil?.takeIf { it.isNotBlank() }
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
                    lifeJson = json.encodeToString(lifeList.take(200)),
                    memoriesJson = json.encodeToString(memList.take(200)),
                    recentJson = nextRecentJson,
                    factsCursorRoundId = newFactsCursorRoundId,
                    updatedAtMillis = now
                )
            )
            db.usageEventDao().insert(usage.toEntity(entity.name))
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
        usage: UsageEntry
    ): CommitResult = safeCommit {
        val now = clock.epochMs()
        db.withTransaction {
            val entity = db.personDao().getById(personId.value) ?: return@withTransaction

            val nextTagsJson = output.tags
                ?.map { it.trim().take(20) }
                ?.filter { it.isNotEmpty() }
                ?.take(3)
                ?.takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(it) }
                ?: entity.tagsJson

            val nextTrait = output.observation?.trait?.trim()?.take(60)?.takeIf { it.isNotEmpty() } ?: entity.trait
            val nextObservationJson = output.observation?.let { obs ->
                json.encodeToString(
                    Observation(
                        label = obs.label.trim(),
                        title = obs.title.trim(),
                        description = obs.description.trim(),
                        traits = obs.traits.take(4),
                        advice = obs.advice.trim()
                    )
                )
            } ?: entity.observationJson

            val nextPhase = output.phase?.let { RelationPhase.fromWireOrLegacy(it).wireValue } ?: entity.phase

            // 仅当 5 个维度全部非 null 时更新雷达，否则维持旧值（无旧值保持 null 显示「待分析」）
            val nextScoresJson = output.scores?.let { s ->
                if (s.intimacy != null && s.emotion != null && s.trust != null && s.safety != null && s.initiative != null) {
                    json.encodeToString(
                        RadarScores(
                            intimacy = s.intimacy.coerceIn(0, 100),
                            emotion = s.emotion.coerceIn(0, 100),
                            trust = s.trust.coerceIn(0, 100),
                            safety = s.safety.coerceIn(0, 100),
                            initiative = s.initiative.coerceIn(0, 100)
                        )
                    )
                } else null
            } ?: entity.scoresJson

            val nextInsightJson = output.insight?.let { ins ->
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

    override suspend fun exportPortable(personIds: List<PersonId>?): KnowledgeExportEnvelope {
        val all = db.personDao().getAll()
        val filterSet = personIds?.map { it.value }?.toSet()
        val selected = if (filterSet == null) all else all.filter { it.id in filterSet }
        val pinned = selected.firstOrNull { it.pinned }?.id
        return KnowledgeExportEnvelope(
            format = "persona-album-preview",
            version = 1,
            avatarLibrary = "roles12",
            records = selected.map { e ->
                ExportedPersonRecord(
                    id = e.id,
                    name = e.name,
                    bio = e.bio,
                    tags = decodeStringList(e.tagsJson),
                    phase = e.phase,
                    scores = decodeScores(e.scoresJson)?.toOrderedList(),
                    kind = e.avatarIndex,
                    palette = e.paletteIndex,
                    age = e.ageText,
                    city = e.city,
                    job = e.job,
                    mbti = e.mbti.orEmpty(),
                    zodiac = e.zodiac.orEmpty(),
                    trait = e.trait,
                    ratio = e.ratio,
                    observation = decodeObservation(e.observationJson),
                    life = decodeLife(e.lifeJson).map { listOf(it.category, it.content) },
                    // knowledge-v1 三元组不带状态，已取消的约定导出再导回会被当成「已发生」复活，故不导出
                    memories = decodeMemories(e.memoriesJson)
                        .filter { it.status != MemoryStatus.CANCELLED }
                        .map { listOf(it.fullDate, it.title, it.content) },
                    recent = decodeRecent(e.recentJson)?.copy(validUntil = null),
                    insight = decodeInsight(e.insightJson),
                    trend = decodeTrend(e.trendJson)
                )
            },
            pinned = pinned,
            exportedAt = Instant.ofEpochMilli(clock.epochMs()).toString()
        )
    }

    /** 便携增量导入（不覆盖已有同 ID 人物） */
    override suspend fun importPortable(envelope: KnowledgeExportEnvelope): CommitResult = safeCommit {
        require(envelope.format == "persona-album-preview" && envelope.version == 1) {
            "不支持的导入格式或版本"
        }
        val now = clock.epochMs()
        db.withTransaction {
            envelope.records.forEach { rec ->
                if (rec.name.isBlank()) return@forEach
                val targetId = if (db.personDao().getById(rec.id) == null && rec.id.isNotBlank()) {
                    rec.id
                } else {
                    "imp_${UUID.randomUUID().toString().take(8)}"
                }
                val scores = rec.scores?.takeIf { it.size == 5 }?.let {
                    RadarScores(it[0], it[1], it[2], it[3], it[4])
                }
                val lifeItems = rec.life.mapIndexedNotNull { idx, pair ->
                    if (pair.size >= 2) LifeItem("L${idx + 1}", pair[0], pair[1]) else null
                }
                val memItems = rec.memories.mapIndexedNotNull { idx, triple ->
                    if (triple.size >= 3) MemoryItem("M${idx + 1}", triple[0], triple[1], triple[2]) else null
                }
                db.personDao().upsert(
                    PersonEntity(
                        id = targetId,
                        name = rec.name.trim().take(20),
                        bio = rec.bio.ifBlank { buildBio(rec.age, rec.city, rec.job) },
                        tagsJson = json.encodeToString(rec.tags.take(3)),
                        phase = RelationPhase.fromWireOrLegacy(rec.phase).wireValue,
                        mbti = rec.mbti.takeIf { it.isNotBlank() },
                        zodiac = rec.zodiac.takeIf { it.isNotBlank() },
                        scoresJson = scores?.let { json.encodeToString(it) },
                        paletteIndex = rec.palette.coerceIn(0, 5),
                        avatarIndex = rec.kind.coerceIn(0, 11),
                        photoPath = null,
                        pinned = false,
                        ageText = rec.age,
                        city = rec.city,
                        job = rec.job,
                        trait = rec.trait,
                        ratio = rec.ratio,
                        observationJson = rec.observation?.let { json.encodeToString(it) },
                        lifeJson = json.encodeToString(lifeItems),
                        memoriesJson = json.encodeToString(memItems),
                        recentJson = rec.recent?.let { json.encodeToString(it) },
                        insightJson = rec.insight?.let { json.encodeToString(it) },
                        trendJson = json.encodeToString(rec.trend),
                        manuallyEditedFieldsJson = "[]",
                        factsCursorRoundId = null,
                        profileCursorRoundId = null,
                        archivedRoundCount = 0,
                        updatedAtMillis = now
                    )
                )
            }
        }
    }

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

    private fun computeLocalRatio(chats: List<ChatMessageEntity>): Int? {
        if (chats.size < 4) return null
        val otherCount = chats.count { it.role == MessageRole.OTHER.name }
        return ((otherCount * 100.0) / chats.size).toInt().coerceIn(0, 100)
    }

    private fun computeLocalTrend(chats: List<ChatMessageEntity>): List<TrendPoint> {
        val byDay = chats.groupBy { it.dayKey }.toSortedMap()
        if (byDay.isEmpty()) return emptyList()
        val maxWeight = byDay.values.maxOf { list -> list.sumOf { 10 + it.text.length.coerceAtMost(80) } }
            .coerceAtLeast(1)
        return byDay.entries.map { (day, list) ->
            val weight = list.sumOf { 10 + it.text.length.coerceAtMost(80) }
            val normalized = ((weight * 100.0) / maxWeight).toInt().coerceIn(5, 100)
            TrendPoint(date = day, score = normalized)
        }
    }

    private fun PersonEntity.toSummary(): PersonSummary = PersonSummary(
        id = PersonId(id),
        name = name,
        bio = bio,
        tags = decodeStringList(tagsJson),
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
                        role = runCatching { MessageRole.valueOf(c.role) }.getOrDefault(MessageRole.OTHER),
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
            recent = decodeRecent(recentJson),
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
                    audioPath = s.audioPath,
                    audioMime = s.audioMime,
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

    private fun decodeStringList(raw: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

    private fun decodeStringSet(raw: String): Set<String> = decodeStringList(raw).toSet()
    private fun decodeScores(raw: String?): RadarScores? =
        raw?.let { runCatching { json.decodeFromString<RadarScores>(it) }.getOrNull() }
    private fun decodeObservation(raw: String?): Observation? =
        raw?.let { runCatching { json.decodeFromString<Observation>(it) }.getOrNull() }
    private fun decodeLife(raw: String): List<LifeItem> =
        runCatching { json.decodeFromString<List<LifeItem>>(raw) }.getOrDefault(emptyList())
    private fun decodeMemories(raw: String): List<MemoryItem> =
        runCatching { json.decodeFromString<List<MemoryItem>>(raw) }.getOrDefault(emptyList())
    private fun decodeRecent(raw: String?): RecentStatus? =
        raw?.let { runCatching { json.decodeFromString<RecentStatus>(it) }.getOrNull() }
    private fun decodeInsight(raw: String?): RelationshipInsight? =
        raw?.let { runCatching { json.decodeFromString<RelationshipInsight>(it) }.getOrNull() }
    private fun decodeTrend(raw: String): List<TrendPoint> =
        runCatching { json.decodeFromString<List<TrendPoint>>(raw) }.getOrDefault(emptyList())
}
