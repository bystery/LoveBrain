package com.lovebrain.app.data

import androidx.room.withTransaction
import com.lovebrain.app.AppConfig
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.ProfileActivityEntity
import com.lovebrain.app.data.db.SupplementEntity
import com.lovebrain.app.data.db.UsageEventEntity
import com.lovebrain.app.data.db.UserProfileEntity
import com.lovebrain.app.domain.backup.ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.CHAT_MEDIA_SUMMARY_LIMIT as BACKUP_CHAT_MEDIA_SUMMARY_LIMIT
import com.lovebrain.app.domain.backup.LEGACY_ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.PORTABLE_FORMAT
import com.lovebrain.app.domain.backup.PORTABLE_VERSION
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.ArchiveCursor
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PersonCatalogField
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

    private val json = roomStorageJson
    private val dayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())
    private val candidateRetentionMillis = Duration.ofDays(1).toMillis()

    companion object {
        /** 聊天图片摘要的存储与归档校验上限（字符数），与备份解析器同口径 */
        const val CHAT_MEDIA_SUMMARY_LIMIT: Int = BACKUP_CHAT_MEDIA_SUMMARY_LIMIT

        /** 单图归档默认精简上限（字符数），避免多张长截图占满 <history> 预算 */
        const val ARCHIVE_MEDIA_SUMMARY_LIMIT = 280

        private const val MANUAL_RECORD_LIMIT = 200
        private val SCREENSHOT_PLACEHOLDERS = setOf("[图片]", "[图片/表情]", "[图片/表情: ]")
        private val PARTNER_PREFIXES = listOf("对方：", "对方:")
        private val USER_PREFIXES = listOf("我：", "我:")
        private val RESTORATION_HEADER_LINE_REGEX = Regex(
            """^(?:[【\[]\s*画面还原\s*[】\]]|#+\s*画面还原|(?:画面还原|\*\*画面还原\*\*)\s*[:：]?)$"""
        )
        private val RESTORATION_INLINE_HEADER_REGEX = Regex(
            """^(?:[【\[]\s*画面还原\s*[】\]]\s*(?:[:：]\s*)?(.+)|(?:\*\*)?画面还原(?:\*\*)?\s*[:：]\s*(.*))$"""
        )
        private val INTERPRETATION_INLINE_HEADER_REGEX = Regex(
            """^(?:[【\[]\s*(?:意思解读|画面解读)\s*[】\]]|(?:\*\*)?(?:意思解读|画面解读)(?:\*\*)?)\s*[:：]?\s*(.*)$"""
        )
        private val NEXT_SECTION_HEADER_REGEX = Regex(
            """^(?:[【\[]\s*.+?\s*[】\]]|#+\s+.+|(?:\*\*)?(?:意思解读|画面解读|关键信息|情绪与关系|回复建议|解读|总结|分析)(?:\*\*)?\s*[:：]?)$"""
        )
        private val INLINE_SECTION_SPLIT_REGEX = Regex("""\s*(?:[【\[]\s*(?:意思解读|画面解读)\s*[】\]]|(?:\*\*)?(?:意思解读|画面解读)(?:\*\*)?\s*[:：])\s*""")

        /**
         * 单图归档摘要精简纯函数：优先提取「【画面还原】」正文并按 [maxChars] 安全截断，
         * 避免长图解读或多张截图挤占 `<history>` 字符预算。
         */
        fun compactMediaSummaryForArchive(
            summary: String?,
            maxChars: Int = ARCHIVE_MEDIA_SUMMARY_LIMIT
        ): String? {
            require(maxChars > 0) { "maxChars 必须大于 0" }
            if (summary.isNullOrBlank()) return null
            val extracted = extractRestorationSection(summary)
            val normalized = extracted
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            if (normalized.isEmpty()) return null
            return truncateSummarySafely(normalized, maxChars).takeIf { it.isNotEmpty() }
        }

        private fun extractRestorationSection(raw: String): String {
            val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            val restorationStart = lines.indexOfFirst { line ->
                val trimmed = line.trim()
                RESTORATION_HEADER_LINE_REGEX.matches(trimmed) ||
                    RESTORATION_INLINE_HEADER_REGEX.matches(trimmed)
            }
            if (restorationStart < 0) return raw

            val collected = mutableListOf<String>()
            val firstLine = lines[restorationStart].trim()
            val inlineMatch = RESTORATION_INLINE_HEADER_REGEX.matchEntire(firstLine)
            if (inlineMatch != null) {
                val firstBody = inlineMatch.groupValues[1].ifEmpty { inlineMatch.groupValues[2] }.trim()
                if (firstBody.isNotEmpty()) {
                    collected.add(firstBody)
                }
            }
            for (i in (restorationStart + 1) until lines.size) {
                val trimmed = lines[i].trim()
                if (trimmed.isEmpty()) {
                    if (collected.isNotEmpty()) collected.add("")
                    continue
                }
                if (NEXT_SECTION_HEADER_REGEX.matches(trimmed)) break
                if (INTERPRETATION_INLINE_HEADER_REGEX.matches(trimmed)) break
                val splitMatch = INLINE_SECTION_SPLIT_REGEX.find(trimmed)
                if (splitMatch != null) {
                    val head = trimmed.substring(0, splitMatch.range.first).trim()
                    if (head.isNotEmpty()) collected.add(head)
                    break
                }
                collected.add(trimmed)
            }
            return collected.joinToString("\n").takeIf { it.isNotBlank() } ?: raw
        }

        private fun truncateSummarySafely(text: String, maxChars: Int): String {
            if (text.length <= maxChars) return text
            val cutLength = when {
                text[maxChars - 1] == '\\' && text.getOrNull(maxChars) == '/' -> maxChars - 1
                maxChars >= 2 && text[maxChars - 2] == '<' && text[maxChars - 1] == '/' -> maxChars - 1
                else -> maxChars
            }
            return text.substring(0, cutLength).trimEnd()
        }
    }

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

    override suspend fun savePerson(
        draft: PersonDraft,
        markManual: Boolean,
        original: PersonDraft?
    ): CommitResult = safeCommit {
        require(draft.photoPath == null || PrivateMediaKey.isAvatar(draft.photoPath)) { "人物头像键不合法" }
        val now = clock.epochMs()
        val replaced = db.withTransaction {
            val existing = draft.id?.let { db.personDao().getById(it.value) }
            val id = existing?.id ?: (draft.id?.value ?: "p_${UUID.randomUUID().toString().take(8)}")
            val existingManual = existing?.let { decodeStringSet(it.manuallyEditedFieldsJson) }.orEmpty().toMutableSet()

            val cleanName = draft.name.trim().take(20)
            val cleanAge = draft.ageText.trim().take(3)
            val cleanCity = draft.city.trim().take(20)
            val cleanJob = draft.job.trim().take(24)
            val cleanMbti = draft.mbti?.trim()?.takeIf { it.isNotEmpty() }
            val cleanZodiac = draft.zodiac?.trim()?.takeIf { it.isNotEmpty() }

            val entity = if (existing == null) {
                if (markManual) {
                    if (draft.name.isNotBlank()) existingManual.add("name")
                    if (draft.ageText.isNotBlank()) existingManual.add("age")
                    if (draft.city.isNotBlank()) existingManual.add("city")
                    if (draft.job.isNotBlank()) existingManual.add("job")
                    if (!draft.mbti.isNullOrBlank()) existingManual.add("mbti")
                    if (!draft.zodiac.isNullOrBlank()) existingManual.add("zodiac")
                }
                PersonEntity(
                    id = id,
                    name = cleanName,
                    bio = buildBio(cleanAge, cleanCity, cleanJob),
                    tagsJson = "[]",
                    phase = RelationPhase.UNKNOWN.wireValue,
                    mbti = cleanMbti,
                    zodiac = cleanZodiac,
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
            } else if (original != null) {
                // 打开编辑器后后台可能已补充字段：只写用户真正改过的字段，未改字段沿用库内最新值。
                val nameChanged = cleanName != original.name.trim().take(20)
                val ageChanged = cleanAge != original.ageText.trim().take(3)
                val cityChanged = cleanCity != original.city.trim().take(20)
                val jobChanged = cleanJob != original.job.trim().take(24)
                val originalMbti = original.mbti?.trim()?.takeIf { it.isNotEmpty() }
                val originalZodiac = original.zodiac?.trim()?.takeIf { it.isNotEmpty() }
                val mbtiChanged = cleanMbti != originalMbti
                val zodiacChanged = cleanZodiac != originalZodiac
                val paletteChanged = draft.paletteIndex != original.paletteIndex
                val avatarChanged = draft.avatarIndex != original.avatarIndex
                val photoChanged = draft.photoPath != original.photoPath
                if (markManual) {
                    if (nameChanged) existingManual.add("name")
                    if (ageChanged) existingManual.add("age")
                    if (cityChanged) existingManual.add("city")
                    if (jobChanged) existingManual.add("job")
                    if (mbtiChanged) existingManual.add("mbti")
                    if (zodiacChanged) existingManual.add("zodiac")
                }
                val nextName = if (nameChanged) cleanName else existing.name
                val nextAge = if (ageChanged) cleanAge else existing.ageText
                val nextCity = if (cityChanged) cleanCity else existing.city
                val nextJob = if (jobChanged) cleanJob else existing.job
                existing.copy(
                    name = nextName,
                    bio = if (!ageChanged && !cityChanged && !jobChanged) existing.bio
                    else buildBio(nextAge, nextCity, nextJob),
                    ageText = nextAge,
                    city = nextCity,
                    job = nextJob,
                    mbti = if (mbtiChanged) cleanMbti else existing.mbti,
                    zodiac = if (zodiacChanged) cleanZodiac else existing.zodiac,
                    paletteIndex = if (paletteChanged) draft.paletteIndex.coerceIn(0, 5) else existing.paletteIndex,
                    avatarIndex = if (avatarChanged) draft.avatarIndex.coerceIn(0, 11) else existing.avatarIndex,
                    photoPath = if (photoChanged) draft.photoPath else existing.photoPath,
                    manuallyEditedFieldsJson = json.encodeToString(existingManual.toList()),
                    updatedAtMillis = now
                )
            } else {
                if (markManual) {
                    if (draft.name.isNotBlank()) existingManual.add("name")
                    if (draft.ageText.isNotBlank()) existingManual.add("age")
                    if (draft.city.isNotBlank()) existingManual.add("city")
                    if (draft.job.isNotBlank()) existingManual.add("job")
                    if (!draft.mbti.isNullOrBlank()) existingManual.add("mbti")
                    if (!draft.zodiac.isNullOrBlank()) existingManual.add("zodiac")
                }
                existing.copy(
                    name = cleanName,
                    bio = buildBio(cleanAge, cleanCity, cleanJob),
                    ageText = cleanAge,
                    city = cleanCity,
                    job = cleanJob,
                    mbti = cleanMbti,
                    zodiac = cleanZodiac,
                    paletteIndex = draft.paletteIndex.coerceIn(0, 5),
                    avatarIndex = draft.avatarIndex.coerceIn(0, 11),
                    photoPath = draft.photoPath,
                    manuallyEditedFieldsJson = json.encodeToString(existingManual.toList()),
                    updatedAtMillis = now
                )
            }
            db.personDao().upsert(entity)
            existing?.photoPath?.takeUnless { it == entity.photoPath }
        }
        if (replaced != null) media?.discardUnreferenced(listOf(replaced))
    }

    override suspend fun updatePersonCatalog(
        personId: PersonId,
        field: PersonCatalogField,
        value: String?
    ): CommitResult = updatePersonEntity(personId) { entity ->
        val cleaned = value?.trim()?.takeIf { it.isNotEmpty() }
        // 即使清空也写人工标记，避免下一次后台提取把用户显式删除的 MBTI / 星座又填回来。
        val manual = entity.markManual(
            when (field) {
                PersonCatalogField.MBTI -> "mbti"
                PersonCatalogField.ZODIAC -> "zodiac"
            }
        )
        when (field) {
            PersonCatalogField.MBTI -> entity.copy(
                mbti = cleaned,
                manuallyEditedFieldsJson = manual,
                updatedAtMillis = clock.epochMs()
            )
            PersonCatalogField.ZODIAC -> entity.copy(
                zodiac = cleaned,
                manuallyEditedFieldsJson = manual,
                updatedAtMillis = clock.epochMs()
            )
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
     * 级联删除人物、详情、聊天、补充互动、归档候选、GuideCache 及活动记录；
     * 使用账本（usage_events）匿名化保留（personId 置 null，标「已删除人物」），不断账。
     */
    override suspend fun deletePerson(id: PersonId): CommitResult = safeCommit {
        val removed = db.withTransaction {
            val person = db.personDao().getById(id.value) ?: return@withTransaction emptyList()
            // 聊天图片键必须在级联删行前读出；discardUnreferenced 会再按库内引用二次确认后才删文件。
            val chatMedia = db.chatDao().getForPerson(person.id).mapNotNull { it.mediaPath }
            val keys = listOfNotNull(person.photoPath) + chatMedia
            db.usageEventDao().anonymizeForPerson(id.value, "已删除人物")
            db.activityDao().deleteForPerson(id.value)
            db.personDao().deleteById(id.value)
            keys
        }
        if (removed.isNotEmpty()) media?.discardUnreferenced(removed)
    }

    /**
     * 删除单个已归档轮次并回收其聊天图片引用；轮次不存在时视为空操作成功。
     * 删后按剩余行重算互动趋势/比例，并把 archivedRoundCount 校准为实际剩余轮数（而非盲目 -1）。
     * 媒体回收与 [deletePerson] 同理：事务内先取键、提交后按库内引用确认再删文件。
     */
    suspend fun deleteChatRound(personId: PersonId, roundId: RoundId): CommitResult = safeCommit {
        val mediaKeys = db.withTransaction {
            val person = db.personDao().getById(personId.value)
                ?: throw IllegalStateException("人物不存在")
            val keys = db.chatDao().roundMediaKeys(person.id, roundId.value)
            if (db.chatDao().deleteRound(person.id, roundId.value) == 0) return@withTransaction emptyList<String>()
            val remainingRows = db.chatDao().getForPerson(person.id)
            db.personDao().upsert(
                person.copy(
                    archivedRoundCount = remainingRows.map { it.roundId }.distinct().size,
                    trendJson = json.encodeToString(computeLocalTrend(remainingRows)),
                    ratio = computeLocalRatio(remainingRows),
                    updatedAtMillis = clock.epochMs()
                )
            )
            keys
        }
        if (mediaKeys.isNotEmpty()) media?.discardUnreferenced(mediaKeys)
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

    override suspend fun editLifeItems(
        personId: PersonId,
        original: List<LifeItem>,
        items: List<LifeItem>
    ): CommitResult = safeCommit {
        db.withTransaction {
            val entity = db.personDao().getById(personId.value)
                ?: throw IllegalStateException("人物不存在")
            val merged = mergeLifeItems(original, items, decodeLife(entity.lifeJson))
            require(merged.size <= MANUAL_RECORD_LIMIT) { "生活切片最多保留 $MANUAL_RECORD_LIMIT 条" }
            db.personDao().upsert(
                entity.copy(
                    lifeJson = json.encodeToString(merged),
                    manuallyEditedFieldsJson = entity.markManual("life"),
                    updatedAtMillis = clock.epochMs()
                )
            )
        }
    }

    override suspend fun editMemories(
        personId: PersonId,
        original: List<MemoryItem>,
        items: List<MemoryItem>
    ): CommitResult = safeCommit {
        db.withTransaction {
            val entity = db.personDao().getById(personId.value)
                ?: throw IllegalStateException("人物不存在")
            val merged = mergeMemoryItems(original, items, decodeMemories(entity.memoriesJson))
            require(merged.size <= MANUAL_RECORD_LIMIT) { "共同记忆最多保留 $MANUAL_RECORD_LIMIT 条" }
            db.personDao().upsert(
                entity.copy(
                    memoriesJson = json.encodeToString(merged),
                    manuallyEditedFieldsJson = entity.markManual("memories"),
                    updatedAtMillis = clock.epochMs()
                )
            )
        }
    }

    private fun mergeLifeItems(
        original: List<LifeItem>,
        edited: List<LifeItem>,
        current: List<LifeItem>
    ): List<LifeItem> {
        val originalById = original.associateBy { it.id }
        val currentById = current.associateBy { it.id }
        val editedIds = edited.mapTo(mutableSetOf()) { it.id }
        val usedIds = mutableSetOf<String>()
        val result = mutableListOf<LifeItem>()

        // 用户保留的 original 行：按字段三方合并（未编辑字段采用后台最新值）。
        edited.forEach { mine ->
            val base = originalById[mine.id] ?: return@forEach
            val theirs = currentById[mine.id]
            if (theirs == null) {
                // 后台已删除该行：用户没改就尊重删除；用户改过则恢复用户版本，不能静默丢数据。
                if (mine != base) {
                    result += mine
                    usedIds += mine.id
                }
                return@forEach
            }
            result += LifeItem(
                id = mine.id,
                category = if (mine.category == base.category) theirs.category else mine.category,
                content = if (mine.content == base.content) theirs.content else mine.content
            )
            usedIds += mine.id
        }
        // 后台新增条目：用户没在本次编辑里看到过，原样保留（即使用户新增行撞了同一个 ID）。
        current.forEach { row ->
            if (row.id !in originalById) {
                result += row
                usedIds += row.id
            }
        }
        // 用户新增行追加；若 ID 与后台新增行撞车，重新分配而不是覆盖后台数据。
        var seq = nextSequence(
            (current.map { it.id } + original.map { it.id } + edited.map { it.id }).distinct(),
            "L"
        )
        edited.forEach { mine ->
            if (mine.id in originalById) return@forEach
            val id = if (mine.id !in usedIds) mine.id else {
                var candidate = "L${seq++}"
                while (candidate in usedIds || candidate in editedIds) candidate = "L${seq++}"
                candidate
            }
            result += mine.copy(id = id)
            usedIds += id
        }
        return result
    }

    private fun mergeMemoryItems(
        original: List<MemoryItem>,
        edited: List<MemoryItem>,
        current: List<MemoryItem>
    ): List<MemoryItem> {
        val originalById = original.associateBy { it.id }
        val currentById = current.associateBy { it.id }
        val editedIds = edited.mapTo(mutableSetOf()) { it.id }
        val usedIds = mutableSetOf<String>()
        val result = mutableListOf<MemoryItem>()

        edited.forEach { mine ->
            val base = originalById[mine.id] ?: return@forEach
            val theirs = currentById[mine.id]
            if (theirs == null) {
                // 后台已删除该行：用户没改就尊重删除；用户改过则恢复用户版本，不能静默丢数据。
                if (mine != base) {
                    result += mine
                    usedIds += mine.id
                }
                return@forEach
            }
            result += MemoryItem(
                id = mine.id,
                fullDate = if (mine.fullDate == base.fullDate) theirs.fullDate else mine.fullDate,
                title = if (mine.title == base.title) theirs.title else mine.title,
                content = if (mine.content == base.content) theirs.content else mine.content,
                status = if (mine.status == base.status) theirs.status else mine.status
            )
            usedIds += mine.id
        }
        current.forEach { row ->
            if (row.id !in originalById) {
                result += row
                usedIds += row.id
            }
        }
        var seq = nextSequence(
            (current.map { it.id } + original.map { it.id } + edited.map { it.id }).distinct(),
            "M"
        )
        edited.forEach { mine ->
            if (mine.id in originalById) return@forEach
            val id = if (mine.id !in usedIds) mine.id else {
                var candidate = "M${seq++}"
                while (candidate in usedIds || candidate in editedIds) candidate = "M${seq++}"
                candidate
            }
            result += mine.copy(id = id)
            usedIds += id
        }
        return result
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
            // 媒体键与视觉解析摘要由调用方回填进 CapturedMessage，归档时精简截断后落库。
            val mediaMessages = capturedMessages.filter { it.hasMedia }
            require(mediaMessages.all { PrivateMediaKey.isChatMedia(it.mediaKey ?: error("hasMedia 但 mediaKey 为空")) }) {
                "聊天图片标识不合法"
            }
            require(mediaMessages.all { (it.mediaSummary?.length ?: 0) <= CHAT_MEDIA_SUMMARY_LIMIT }) {
                "聊天图片摘要过长"
            }
            capturedMessages.forEach { msg ->
                // 纯截图消息（无文字）也必须落行，否则图片引用会静默丢失。
                if (msg.text.isNotBlank() || msg.hasMedia) {
                    rows.add(
                        ChatMessageEntity(
                            id = "${round.roundId.value}_m_${seq++}",
                            personId = round.personId.value,
                            roundId = round.roundId.value,
                            role = msg.role.name,
                            text = msg.text.trim(),
                            epochMillis = now + seq,
                            dayKey = dayKey,
                            mediaPath = msg.mediaKey,
                            mediaSummary = if (msg.hasMedia) compactMediaSummaryForArchive(msg.mediaSummary) else null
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

    override suspend fun getRecentHistoryLines(
        personId: PersonId,
        maxRounds: Int,
        maxChars: Int
    ): List<String> {
        if (maxRounds <= 0 || maxChars <= 0) return emptyList()
        val rounds = db.chatDao().getInArchiveOrder(personId.value).groupByArchiveRound()
        if (rounds.isEmpty()) return emptyList()
        val recentRounds = rounds.values.toList().takeLast(maxRounds)
        val roundsWithLines = recentRounds.map { round ->
            round.flatMap { msg ->
                msg.promptLines(if (msg.role == MessageRole.SELF.name) "USER" else "PARTNER")
            }
        }
        return boundedRoundHistoryLines(roundsWithLines, maxChars)
    }

    private fun boundedRoundHistoryLines(
        roundsWithLines: List<List<String>>,
        maxChars: Int
    ): List<String> {
        if (roundsWithLines.isEmpty()) return emptyList()
        val selected = ArrayDeque<List<String>>()
        var remaining = maxChars
        for (roundLines in roundsWithLines.asReversed()) {
            if (roundLines.isEmpty()) continue
            val cost = roundLines.sumOf { it.length + 1 }
            if (cost <= remaining) {
                selected.addFirst(roundLines)
                remaining -= cost
            } else if (selected.isEmpty()) {
                // 最新单轮自身超限时至少保留最新 1 轮并截断至 maxChars 内，绝不让 <history> 变空
                return trimLatestRoundLines(roundLines, maxChars)
            } else {
                break
            }
        }
        return selected.flatten()
    }

    private fun trimLatestRoundLines(lines: List<String>, maxChars: Int): List<String> {
        val result = mutableListOf<String>()
        var remaining = maxChars
        for (line in lines) {
            if (remaining <= 0) break
            if (line.length + 1 <= remaining) {
                result.add(line)
                remaining -= line.length + 1
            } else {
                val bodyBudget = remaining - 1
                if (bodyBudget > 0) {
                    val colonIdx = line.indexOf(':')
                    val speakerPrefix = if (colonIdx in 1 until bodyBudget - 1) line.substring(0, colonIdx + 1) else ""
                    val rawBody = if (speakerPrefix.isNotEmpty()) line.substring(colonIdx + 1) else line
                    val maxContentLen = (bodyBudget - if (speakerPrefix.isNotEmpty()) speakerPrefix.length + 1 else 0).coerceAtLeast(0)
                    val bodyTrimmed = rawBody.trimStart().take(maxContentLen).trimEnd()
                    val clipped = if (speakerPrefix.isNotEmpty() && bodyTrimmed.isNotEmpty()) {
                        "$speakerPrefix $bodyTrimmed"
                    } else {
                        line.take(bodyBudget)
                    }
                    if (clipped.isNotEmpty()) result.add(clipped)
                } else if (result.isEmpty()) {
                    result.add(line.take((remaining - 1).coerceAtLeast(0)))
                }
                break
            }
        }
        return result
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
            val lines = round.flatMap { it.asPromptEvents() }
            val size = lines.sumOf { it.length + 1 }
            if (size > remaining && includedRounds > 0) break
            // 超长单轮只限制模型输入，完整对话仍保存在 chat_messages。
            val included = boundedPromptLines(lines, remaining)
            if (included.isEmpty()) break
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
        val windowEvents = rounds.values.toList().takeLast(maxRounds).flatten().flatMap { it.asPromptEvents() }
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

    /**
     * 将单条聊天记录映射为 04_bg_facts / 05_bg_profile 事件行：
     * 复用 [promptLines]，多行聊天截图摘要（含 `对方：...` / `我：...`）会展开为独立的
     * `[dayKey] PARTNER:` / `USER:` 事件行，供事实提炼与画像评估直接读取完整来回对话。
     */
    private fun ChatMessageEntity.asPromptEvents(): List<String> {
        val speaker = if (role == MessageRole.SELF.name) "USER" else "PARTNER"
        return promptLines(speaker).map { "[$dayKey] $it" }
    }

    /**
     * 近期 historyLines 与 04/05 后台事件共用的格式化：
     * - 按空行切分段落，每段内合并软换行，兼容部分模型将多轮对话合并在单段的情况；
     * - 将全/半角 `对方：` / `我：` 独立拆行并去每行首尾缩进、折叠纯空白行为单空行；
     * - 非对话多行截图首行保留 caption 与 `[图片/表情: ...]`，后续行展开为独立 `[图片/表情: ...]`。
     */
    private fun ChatMessageEntity.promptLines(speaker: String): List<String> {
        if (mediaPath == null) return listOf("$speaker: $text")
        val rawLines = normalizeSummaryLines(mediaSummary)
        if (rawLines.isEmpty()) {
            val body = screenshotCaption(text)
            return listOf(if (body.isEmpty()) "$speaker: [图片/表情]" else "$speaker: $body [图片/表情]")
        }
        val caption = screenshotCaption(text)
        if (rawLines.none { line -> line.isNotBlank() && mapScreenshotDialogueLine(line, speaker) != null }) {
            return rawLines.mapIndexed { index, line ->
                val prefix = if (index == 0 && caption.isNotEmpty()) "$speaker: $caption " else "$speaker: "
                "$prefix[图片/表情: $line]"
            }
        }
        val splitEntries = splitInlineChineseDialogueLines(rawLines, speaker)
        val firstDialogueIndex = splitEntries.indexOfFirst { mapScreenshotDialogueLine(it, speaker) != null }
        return splitEntries.mapIndexed { index, line ->
            val mapped = mapScreenshotDialogueLine(line, speaker)
            when {
                mapped != null && index == firstDialogueIndex && caption.isNotEmpty() ->
                    "$mapped [图片/表情: $caption]"
                mapped != null -> mapped
                else -> "$speaker: [图片/表情: $line]"
            }
        }
    }

    private fun normalizeSummaryLines(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val result = mutableListOf<String>()
        var pendingBlank = false
        for (rawLine in normalized.split('\n')) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                if (result.isNotEmpty()) pendingBlank = true
            } else {
                if (pendingBlank) {
                    result.add("")
                    pendingBlank = false
                }
                result.add(trimmed)
            }
        }
        return result
    }

    private fun splitInlineChineseDialogueLines(lines: List<String>, speaker: String): List<String> {
        val inlineSpeakerRegex = Regex("""(?<=^|\s)(?:对方|我)\s*[:：]""")
        val result = mutableListOf<String>()
        var prevBlank = false
        for (line in lines) {
            if (line.isBlank()) {
                if (result.isNotEmpty() && !prevBlank) {
                    result.add("")
                    prevBlank = true
                }
                continue
            }
            prevBlank = false
            val matches = inlineSpeakerRegex.findAll(line).toList()
            if (matches.isEmpty() || (matches.size == 1 && matches[0].range.first == 0)) {
                result.add(line)
                continue
            }
            val leadingPrefix = line.substring(0, matches.first().range.first).trim()
            if (leadingPrefix.isNotEmpty()) {
                val leadingMapped = mapScreenshotDialogueLine(leadingPrefix, speaker)
                result.add(leadingMapped ?: "$speaker: [图片/表情: $leadingPrefix]")
            }
            for (i in matches.indices) {
                val start = matches[i].range.first
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else line.length
                val segment = line.substring(start, end).trim()
                if (segment.isEmpty()) continue
                val mapped = mapScreenshotDialogueLine(segment, speaker)
                result.add(mapped ?: "$speaker: [图片/表情: $segment]")
            }
        }
        return result
    }

    private fun mapScreenshotDialogueLine(line: String, defaultSpeaker: String): String? {
        val partnerText = stripSpeakerPrefix(line, PARTNER_PREFIXES)
        if (partnerText != null) {
            return if (partnerText.isEmpty()) "PARTNER: [图片/表情]" else "PARTNER: $partnerText"
        }
        val userText = stripSpeakerPrefix(line, USER_PREFIXES)
        if (userText != null) {
            return if (userText.isEmpty()) "USER: [图片/表情]" else "USER: $userText"
        }
        val prefixedSpeaker = stripSpeakerPrefix(line, listOf("$defaultSpeaker:"))
        if (prefixedSpeaker != null) {
            return if (prefixedSpeaker.isEmpty()) "$defaultSpeaker: [图片/表情]" else "$defaultSpeaker: $prefixedSpeaker"
        }
        return null
    }

    private fun stripSpeakerPrefix(line: String, prefixes: List<String>): String? {
        val trimmed = line.trim()
        for (prefix in prefixes) {
            if (trimmed.startsWith(prefix)) {
                val rest = trimmed.removePrefix(prefix)
                // 英文前缀 USER:/PARTNER: 要求冒号后为空白或行尾，避免误拆 `USER:英文前缀也不应漏行`
                if ((prefix == "USER:" || prefix == "PARTNER:") &&
                    rest.isNotEmpty() && !rest.first().isWhitespace()
                ) {
                    continue
                }
                return rest.trim()
            }
        }
        return null
    }

    private fun screenshotCaption(text: String): String {
        val trimmed = text.trim()
        return if (trimmed.isEmpty() || trimmed in SCREENSHOT_PLACEHOLDERS) "" else trimmed
    }

    private fun String.normalizeMediaSummary(): String =
        replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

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
                    recent = if (full) decodeRecent(e.recentJson)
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
        dayKey = dayKey,
        mediaKey = mediaPath,
        mediaSummary = mediaSummary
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
            customOptions = safeDecode(customOptionsJson),
            choices = safeDecode(choicesJson)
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
                            dayKey = message.dayKey,
                            mediaPath = message.mediaKey,
                            mediaSummary = message.mediaSummary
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
            // 纯截图消息允许 text 为空（有媒体键即可），否则自家导出的备份无法再导入。
            require(chatMessages.all {
                it.personId.value == id && it.id.isNotBlank() && it.roundId.value.isNotBlank() &&
                    (it.text.isNotBlank() || it.mediaKey != null) && it.dayKey.isNotBlank()
            }) { "${prefix}聊天记录字段不完整" }
            require(chatMessages.all { it.mediaKey == null || PrivateMediaKey.isChatMedia(it.mediaKey) }) {
                "${prefix}聊天图片标识不合法"
            }
            require(chatMessages.all { (it.mediaSummary?.length ?: 0) <= CHAT_MEDIA_SUMMARY_LIMIT }) {
                "${prefix}聊天图片摘要过长"
            }
            require(lifeItems.orEmpty().all { it.id.isNotBlank() && it.category.isNotBlank() && it.content.isNotBlank() }) {
                "${prefix}生活切片字段不完整"
            }
            require(memoryItems.orEmpty().all { it.id.isNotBlank() && it.fullDate.isNotBlank() && it.title.isNotBlank() }) {
                "${prefix}共同记忆字段不完整"
            }
            return copy(
                chatMessages = chatMessages.map { it.copy(mediaSummary = it.mediaSummary?.normalizeMediaSummary()) },
                supplements = supplements.mapIndexed { index, item ->
                    item.validated("${prefix}补充互动 ${index + 1}", preserveText = true)
                }
            )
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

    private suspend fun safeCommit(block: suspend () -> Unit): CommitResult =
        safeRoomCommit("保存失败，请重试", block)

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
                        dayKey = c.dayKey,
                        mediaKey = c.mediaPath,
                        mediaSummary = c.mediaSummary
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

    private fun UsageEntry.toEntity(personName: String): UsageEventEntity =
        toRoomEntity(personName)

    private fun nextSequence(ids: List<String>, prefix: String): Int =
        (ids.maxOfOrNull { (it.removePrefix(prefix).toIntOrNull() ?: 0).coerceAtLeast(0) } ?: 0) + 1

    private inline fun <reified T> safeDecode(raw: String): T =
        try {
            json.decodeFromString<T>(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.w("decode DB JSON failed cause=${e.javaClass.simpleName} rawLen=${raw.length}")
            throw IllegalArgumentException("本地数据反序列化失败: ${e.javaClass.simpleName}", e)
        }

    private inline fun <reified T> decodeOrNull(field: String, raw: String?): T? =
        decodeRoomJsonOrNull(field, raw)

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
