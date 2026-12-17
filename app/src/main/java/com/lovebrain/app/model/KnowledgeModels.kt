package com.lovebrain.app.model

import kotlinx.serialization.Serializable

/** 7 阶段关系枚举（对齐 05_bg_profile.schema.json） */
@Serializable
enum class RelationPhase(val wireValue: String, val stepIndex: Int) {
    UNKNOWN("待了解", 0),
    FIRST("初识期", 1),
    ICE_BREAKING("破冰期", 2),
    AMBIGUOUS("暧昧期", 3),
    IN_LOVE("热恋期", 4),
    ADJUSTING("磨合期", 5),
    STABLE("稳定期", 6);

    companion object {
        /** 解析新版 7 阶段及 v1.4.2 旧 8 阶段降级映射（危机期/修复期 → 磨合期，待确定 → 待了解） */
        fun fromWireOrLegacy(raw: String?): RelationPhase {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return UNKNOWN
            entries.firstOrNull { it.wireValue == trimmed }?.let { return it }
            return when (trimmed) {
                "危机期", "修复期" -> ADJUSTING
                "待确定" -> UNKNOWN
                else -> UNKNOWN
            }
        }
    }
}

/** 新版五维雷达：固定顺序 亲密/情绪/信任/安全/主动（0..100） */
@Serializable
data class RadarScores(
    val intimacy: Int,
    val emotion: Int,
    val trust: Int,
    val safety: Int,
    val initiative: Int
) {
    val average: Double
        get() = (intimacy + emotion + trust + safety + initiative) / 5.0

    fun toOrderedList(): List<Int> = listOf(intimacy, emotion, trust, safety, initiative)
}

@Serializable
enum class MessageRole { SELF, OTHER }

@Serializable
enum class SupplementKind(val wireValue: String, val label: String) {
    MEET("meet", "见面"),
    CALL("call", "通话"),
    GIFT("gift", "礼物"),
    OTHER("other", "其他");

    companion object {
        fun fromWire(raw: String?): SupplementKind =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) || it.label == raw } ?: OTHER
    }
}

@Serializable
enum class MemoryStatus(val wireValue: String) {
    PLANNED("planned"),
    OCCURRED("occurred"),
    CANCELLED("cancelled");

    companion object {
        fun fromWire(raw: String?): MemoryStatus? =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) }
    }
}

@Serializable
data class ObservationTrait(
    val label: String,
    val value: String
)

@Serializable
data class Observation(
    val label: String,
    val title: String,
    val description: String,
    val traits: List<ObservationTrait>,
    val advice: String
)

@Serializable
data class LifeItem(
    val id: String,
    val category: String,
    val content: String
)

@Serializable
data class MemoryItem(
    val id: String,
    val fullDate: String,
    val title: String,
    val content: String,
    val status: MemoryStatus? = null
) {
    /** 知识库时间轴短日期 MM.DD */
    val shortDate: String
        get() = if (fullDate.length >= 10 && fullDate[4] == '-' && fullDate[7] == '-') {
            "${fullDate.substring(5, 7)}.${fullDate.substring(8, 10)}"
        } else {
            fullDate
        }
}

@Serializable
data class RecentStatus(
    val title: String,
    val description: String,
    val highlights: List<String> = emptyList(),
    val validUntil: String? = null
)

@Serializable
data class RelationshipInsight(
    val title: String,
    val description: String
)

@Serializable
data class TrendPoint(
    val date: String,
    val score: Int
)

@Serializable
data class ChatRecord(
    val id: String,
    val personId: PersonId,
    val roundId: RoundId,
    val role: MessageRole,
    val text: String,
    val epochMillis: Long,
    val dayKey: String,
    val mediaKey: String? = null,
    val mediaSummary: String? = null
)

data class ChatGroup(
    val dayKey: String,
    val messages: List<ChatRecord>
)

@Serializable
data class SupplementItem(
    val id: String,
    val personId: PersonId,
    val date: String,
    val kind: SupplementKind,
    val text: String,
    val createdAtMillis: Long = 0L
)

data class PersonSummary(
    val id: PersonId,
    val name: String,
    val bio: String,
    val tags: List<String> = emptyList(),
    val phase: RelationPhase = RelationPhase.UNKNOWN,
    val mbti: String? = null,
    val zodiac: String? = null,
    val scores: RadarScores? = null,
    val paletteIndex: Int = 0,
    val avatarIndex: Int = 0,
    val photoPath: String? = null,
    val updatedAtMillis: Long = 0L
)

/** 完整人物详情（对齐 knowledge-v1.schema.json + 后台双游标 + 人工保护标记） */
data class PersonDetail(
    val summary: PersonSummary,
    val ageText: String = "",
    val city: String = "",
    val job: String = "",
    val trait: String = "",
    val ratio: Int? = null,
    val observation: Observation? = null,
    val life: List<LifeItem> = emptyList(),
    val memories: List<MemoryItem> = emptyList(),
    val recent: RecentStatus? = null,
    val insight: RelationshipInsight? = null,
    val trend: List<TrendPoint> = emptyList(),
    val chats: List<ChatGroup> = emptyList(),
    val supplements: List<SupplementItem> = emptyList(),
    val manuallyEditedFields: Set<String> = emptySet(),
    val factsCursorRoundId: String? = null,
    val profileCursorRoundId: String? = null,
    val archivedRoundCount: Int = 0
)

data class PersonDraft(
    val id: PersonId? = null,
    val name: String = "",
    val ageText: String = "",
    val city: String = "",
    val job: String = "",
    val mbti: String? = null,
    val zodiac: String? = null,
    val paletteIndex: Int = 0,
    val avatarIndex: Int = 0,
    val photoPath: String? = null
)

data class KnowledgeSnapshot(
    val people: List<PersonSummary> = emptyList(),
    val pinnedId: PersonId? = null
)

@Serializable
enum class ActivityKind(val wireValue: String) {
    MEMORY("memory"),
    SUPPLEMENT("supplement"),
    PROFILE_UPDATE("profile_update")
}

data class ActivityRecord(
    val id: String,
    val personId: PersonId?,
    val personName: String,
    val kind: ActivityKind,
    val title: String,
    val createdAtMillis: Long
)

/** 便携导出信封（knowledge-v1.schema.json 规范，剥离本地 activity） */
@Serializable
data class KnowledgeExportEnvelope(
    val format: String = "persona-album-preview",
    val version: Int = 1,
    val avatarLibrary: String = "roles12",
    val records: List<ExportedPersonRecord> = emptyList(),
    val pinned: String? = null,
    val exportedAt: String = "",
    val userProfile: ExportedUserProfile? = null
)

@Serializable
data class ExportedUserProfile(
    val profile: UserProfile,
    val updatedAtMillis: Long
)

@Serializable
data class ExportedPersonRecord(
    val id: String,
    val name: String,
    val bio: String = "",
    val tags: List<String> = emptyList(),
    val phase: String = RelationPhase.UNKNOWN.wireValue,
    val scores: List<Int?>? = null,
    val kind: Int = 0,
    val palette: Int = 0,
    val age: String = "",
    val city: String = "",
    val job: String = "",
    val mbti: String = "",
    val zodiac: String = "",
    val trait: String = "",
    val ratio: Int? = null,
    val observation: Observation? = null,
    val life: List<List<String>> = emptyList(),
    val memories: List<List<String>> = emptyList(),
    val recent: RecentStatus? = null,
    val insight: RelationshipInsight? = null,
    val trend: List<TrendPoint> = emptyList(),
    val photoPath: String? = null,
    val supplements: List<ExportedSupplement> = emptyList(),
    val chatMessages: List<ChatRecord> = emptyList(),
    val archivedRoundCount: Int = 0,
    val manuallyEditedFields: Set<String> = emptySet(),
    val memoryItems: List<MemoryItem>? = null,
    val lifeItems: List<LifeItem>? = null,
    val observationPatch: BgObservationOutput? = null,
    val factsCursorRoundId: String? = null,
    val profileCursorRoundId: String? = null,
    val updatedAtMillis: Long? = null
)

@Serializable
data class ExportedSupplement(
    val date: String,
    val kind: SupplementKind,
    val text: String,
    val createdAtMillis: Long = 0L,
    val factsPending: Boolean = false
)
