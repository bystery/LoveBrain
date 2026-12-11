package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.FactsInput
import com.lovebrain.app.domain.port.PersonCatalogField
import com.lovebrain.app.domain.port.ProfileInput
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.PersonDraft
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.UsageEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * 知识库仓库的有状态假实现：每个写操作真的改内存数据并经 Flow 发射，与 Room 的行为一致。
 *
 * 为什么要自己写而不用 mockk 的 `coEvery`：本轮要验证的是「写库 → 快照发射 → 界面结算」这条真实时序，
 * 固定返回的 mock 证明不了任何时序问题。
 */
class FakeKnowledgeRepository(
    people: List<PersonSummary> = emptyList()
) : KnowledgeRepository {
    /** 人物详情的唯一数据源；快照由它派生，保证两者永远一致。 */
    private val details = MutableStateFlow(people.associate { it.id to PersonDetail(summary = it) })

    /** 每次写库的记录，按调用顺序。 */
    val writes = mutableListOf<String>()

    /** 下一次 `savePerson` 的结果；默认成功。测试改成 Failure 来验证保存失败保留草稿。 */
    var nextSaveResult: CommitResult = CommitResult.Success

    /** 下一次 `saveSupplement` 的结果；默认成功。 */
    var nextSupplementResult: CommitResult = CommitResult.Success

    /** 详情 Flow 的发射闸门：关着时写库不通知界面，用来模拟「写库后快照尚未到达」。 */
    var detailEmissionOpen = true
    private val detailGate = MutableStateFlow(0)

    fun currentDetail(id: PersonId): PersonDetail? = details.value[id]

    /** 直接种入一份完整详情（带聊天、互动、分数），用来铺测试的初始数据。 */
    fun seedDetail(detail: PersonDetail) {
        details.value = details.value + (detail.summary.id to detail)
    }

    fun people(): List<PersonSummary> = details.value.values.map { it.summary }

    private fun mutate(id: PersonId, block: (PersonDetail) -> PersonDetail) {
        details.value = details.value + (id to block(details.value[id] ?: return))
        if (detailEmissionOpen) detailGate.value += 1
    }

    override fun observeSnapshot(): Flow<KnowledgeSnapshot> =
        details.map { all -> KnowledgeSnapshot(people = all.values.map { it.summary }) }

    override fun observeDetail(id: PersonId): Flow<PersonDetail?> =
        combine(details, detailGate) { all, _ -> all[id] }

    override suspend fun getDetail(id: PersonId): PersonDetail? = details.value[id]
    override suspend fun savePerson(
        draft: PersonDraft,
        markManual: Boolean,
        original: PersonDraft?
    ): CommitResult {
        writes += "savePerson:${draft.name}"
        if (nextSaveResult is CommitResult.Failure) return nextSaveResult
        val id = draft.id ?: PersonId("p_new")
        val existing = details.value[id]
        if (existing != null && original != null) {
            val cleanName = draft.name.trim()
            val cleanAge = draft.ageText.trim()
            val cleanCity = draft.city.trim()
            val cleanJob = draft.job.trim()
            val cleanMbti = draft.mbti?.trim()?.takeIf { it.isNotEmpty() }
            val cleanZodiac = draft.zodiac?.trim()?.takeIf { it.isNotEmpty() }
            val originalMbti = original.mbti?.trim()?.takeIf { it.isNotEmpty() }
            val originalZodiac = original.zodiac?.trim()?.takeIf { it.isNotEmpty() }
            val nameChanged = cleanName != original.name.trim()
            val ageChanged = cleanAge != original.ageText.trim()
            val cityChanged = cleanCity != original.city.trim()
            val jobChanged = cleanJob != original.job.trim()
            val mbtiChanged = cleanMbti != originalMbti
            val zodiacChanged = cleanZodiac != originalZodiac
            val manual = if (markManual) {
                existing.manuallyEditedFields + buildSet {
                    if (nameChanged) add("name")
                    if (ageChanged) add("age")
                    if (cityChanged) add("city")
                    if (jobChanged) add("job")
                    if (mbtiChanged) add("mbti")
                    if (zodiacChanged) add("zodiac")
                }
            } else existing.manuallyEditedFields
            val nextName = if (nameChanged) cleanName else existing.summary.name
            val nextAge = if (ageChanged) cleanAge else existing.ageText
            val nextCity = if (cityChanged) cleanCity else existing.city
            val nextJob = if (jobChanged) cleanJob else existing.job
            val bio = if (!ageChanged && !cityChanged && !jobChanged) existing.summary.bio else listOfNotNull(
                nextAge.takeIf { it.isNotEmpty() }?.let { "${it}岁" },
                nextCity.takeIf { it.isNotEmpty() },
                nextJob.takeIf { it.isNotEmpty() }
            ).joinToString(" · ")
            val summary = existing.summary.copy(
                name = nextName,
                bio = bio,
                mbti = if (mbtiChanged) cleanMbti else existing.summary.mbti,
                zodiac = if (zodiacChanged) cleanZodiac else existing.summary.zodiac,
                paletteIndex = if (draft.paletteIndex != original.paletteIndex) draft.paletteIndex else existing.summary.paletteIndex,
                avatarIndex = if (draft.avatarIndex != original.avatarIndex) draft.avatarIndex else existing.summary.avatarIndex,
                photoPath = if (draft.photoPath != original.photoPath) draft.photoPath else existing.summary.photoPath
            )
            details.value = details.value + (id to existing.copy(
                summary = summary,
                ageText = nextAge,
                city = nextCity,
                job = nextJob,
                manuallyEditedFields = manual
            ))
            if (detailEmissionOpen) detailGate.value += 1
            return CommitResult.Success
        }
        val bio = listOfNotNull(
            draft.ageText.trim().takeIf { it.isNotEmpty() }?.let { "${it}岁" },
            draft.city.trim().takeIf { it.isNotEmpty() },
            draft.job.trim().takeIf { it.isNotEmpty() }
        ).joinToString(" · ").ifBlank { existing?.summary?.bio.orEmpty() }
        val summary = (existing?.summary ?: PersonSummary(id = id, name = draft.name, bio = bio)).copy(
            name = draft.name,
            bio = bio,
            mbti = draft.mbti,
            zodiac = draft.zodiac,
            paletteIndex = draft.paletteIndex,
            avatarIndex = draft.avatarIndex,
            photoPath = draft.photoPath
        )
        val updated = (existing ?: PersonDetail(summary = summary)).copy(
            summary = summary,
            ageText = draft.ageText,
            city = draft.city,
            job = draft.job
        )
        details.value = details.value + (id to updated)
        if (detailEmissionOpen) detailGate.value += 1
        return CommitResult.Success
    }

    override suspend fun updatePersonCatalog(
        personId: PersonId,
        field: PersonCatalogField,
        value: String?
    ): CommitResult {
        writes += "updatePersonCatalog"
        val cleaned = value?.trim()?.takeIf { it.isNotEmpty() }
        mutate(personId) { person ->
            val manual = person.manuallyEditedFields + when (field) {
                PersonCatalogField.MBTI -> "mbti"
                PersonCatalogField.ZODIAC -> "zodiac"
            }
            when (field) {
                PersonCatalogField.MBTI -> person.copy(
                    summary = person.summary.copy(mbti = cleaned),
                    manuallyEditedFields = manual
                )
                PersonCatalogField.ZODIAC -> person.copy(
                    summary = person.summary.copy(zodiac = cleaned),
                    manuallyEditedFields = manual
                )
            }
        }
        return CommitResult.Success
    }
    override suspend fun togglePin(id: PersonId): CommitResult {
        writes += "togglePin"
        return CommitResult.Success
    }
    override suspend fun deletePerson(id: PersonId): CommitResult {
        writes += "deletePerson"
        details.value = details.value - id
        return CommitResult.Success
    }
    override suspend fun updateObservation(personId: PersonId, trait: String, observation: Observation?): CommitResult {
        writes += "updateObservation"
        mutate(personId) { it.copy(trait = trait, observation = observation) }
        return CommitResult.Success
    }
    override suspend fun replaceLifeItems(personId: PersonId, items: List<LifeItem>): CommitResult {
        writes += "replaceLifeItems"
        mutate(personId) { it.copy(life = items) }
        return CommitResult.Success
    }
    override suspend fun replaceMemories(personId: PersonId, items: List<MemoryItem>): CommitResult {
        writes += "replaceMemories"
        mutate(personId) { it.copy(memories = items) }
        return CommitResult.Success
    }
    override suspend fun editLifeItems(
        personId: PersonId,
        original: List<LifeItem>,
        items: List<LifeItem>
    ): CommitResult {
        writes += "editLifeItems"
        val person = details.value[personId] ?: return CommitResult.Failure("人物不存在")
        val merged = mergeLife(original, items, person.life)
        if (merged.size > MANUAL_LIMIT) return CommitResult.Failure("生活切片最多保留 $MANUAL_LIMIT 条")
        mutate(personId) { it.copy(life = merged, manuallyEditedFields = it.manuallyEditedFields + "life") }
        return CommitResult.Success
    }
    override suspend fun editMemories(
        personId: PersonId,
        original: List<MemoryItem>,
        items: List<MemoryItem>
    ): CommitResult {
        writes += "editMemories"
        val person = details.value[personId] ?: return CommitResult.Failure("人物不存在")
        val merged = mergeMemories(original, items, person.memories)
        if (merged.size > MANUAL_LIMIT) return CommitResult.Failure("共同记忆最多保留 $MANUAL_LIMIT 条")
        mutate(personId) { it.copy(memories = merged, manuallyEditedFields = it.manuallyEditedFields + "memories") }
        return CommitResult.Success
    }
    override suspend fun updateRecentStatus(personId: PersonId, recent: RecentStatus?): CommitResult {
        writes += "updateRecentStatus"
        mutate(personId) { it.copy(recent = recent) }
        return CommitResult.Success
    }
    override suspend fun updateInsight(personId: PersonId, insight: RelationshipInsight?): CommitResult {
        writes += "updateInsight"
        mutate(personId) { it.copy(insight = insight) }
        return CommitResult.Success
    }
    override suspend fun saveSupplement(item: SupplementItem): CommitResult {
        writes += "saveSupplement:${item.text}"
        if (nextSupplementResult is CommitResult.Failure) return nextSupplementResult
        mutate(item.personId) { person ->
            person.copy(supplements = person.supplements.filter { it.id != item.id } + item)
        }
        return CommitResult.Success
    }
    override suspend fun deleteSupplement(personId: PersonId, supplementId: String): CommitResult {
        writes += "deleteSupplement"
        mutate(personId) { it.copy(supplements = it.supplements.filter { s -> s.id != supplementId }) }
        return CommitResult.Success
    }
    override suspend fun commitRoundAndArchive(
        round: RoundContext,
        capturedMessages: List<CapturedMessage>,
        selectedCandidateIds: List<CandidateId>
    ): CommitResult = CommitResult.Success
    override suspend fun getRecentHistoryLines(personId: PersonId, maxRounds: Int): List<String> = emptyList()
    override suspend fun getUnprocessedEventsForFacts(personId: PersonId): FactsInput = FactsInput(0, null, emptyList(), emptyList())
    override suspend fun getWindowEventsForProfile(personId: PersonId, maxRounds: Int): ProfileInput = ProfileInput(0, null, emptyList())
    override suspend fun applyBgFactsResult(
        personId: PersonId,
        output: BgFactsPromptOutput,
        input: FactsInput,
        usage: UsageEntry
    ): CommitResult = CommitResult.Success
    override suspend fun applyBgProfileResult(
        personId: PersonId,
        output: BgProfilePromptOutput,
        newProfileCursorRoundId: String,
        usage: UsageEntry,
        cursorAtRead: com.lovebrain.app.domain.port.ArchiveCursor?
    ): CommitResult = CommitResult.Success
    override suspend fun exportPortable(personIds: List<PersonId>?): KnowledgeExportEnvelope = KnowledgeExportEnvelope()
    override suspend fun importPortable(envelope: KnowledgeExportEnvelope): CommitResult = CommitResult.Success

    private fun mergeLife(
        original: List<LifeItem>,
        edited: List<LifeItem>,
        current: List<LifeItem>
    ): List<LifeItem> {
        val originalById = original.associateBy { it.id }
        val currentById = current.associateBy { it.id }
        val editedIds = edited.mapTo(mutableSetOf()) { it.id }
        val usedIds = mutableSetOf<String>()
        val result = mutableListOf<LifeItem>()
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
        current.forEach { row ->
            if (row.id !in originalById) {
                result += row
                usedIds += row.id
            }
        }
        var seq = nextSequence(current.map { it.id } + original.map { it.id } + edited.map { it.id }, "L")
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

    private fun mergeMemories(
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
        var seq = nextSequence(current.map { it.id } + original.map { it.id } + edited.map { it.id }, "M")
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

    private fun nextSequence(ids: List<String>, prefix: String): Int =
        (ids.maxOfOrNull { (it.removePrefix(prefix).toIntOrNull() ?: 0).coerceAtLeast(0) } ?: 0) + 1

    private companion object {
        const val MANUAL_LIMIT = 200
    }
}

/** 已归档候选的只读假实现：默认没有任何候选。 */
class FakeReplyCandidateRepository : ReplyCandidateRepository {
    override fun observeForPerson(id: PersonId): Flow<List<ReplyCandidate>> = MutableStateFlow(emptyList())
    override suspend fun updateFeedback(id: CandidateId, feedback: CandidateFeedback): CommitResult = CommitResult.Success
}
