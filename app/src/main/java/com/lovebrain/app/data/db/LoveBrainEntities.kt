package com.lovebrain.app.data.db

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "persons")
data class PersonEntity(
    @PrimaryKey val id: String,
    val name: String,
    val bio: String,
    val tagsJson: String,
    val phase: String,
    val mbti: String?,
    val zodiac: String?,
    val scoresJson: String?,
    val paletteIndex: Int,
    val avatarIndex: Int,
    val photoPath: String?,
    val pinned: Boolean,
    val ageText: String,
    val city: String,
    val job: String,
    val trait: String,
    val ratio: Int?,
    val observationJson: String?,
    val lifeJson: String,
    val memoriesJson: String,
    val recentJson: String?,
    val insightJson: String?,
    val trendJson: String,
    val manuallyEditedFieldsJson: String,
    val factsCursorRoundId: String?,
    val profileCursorRoundId: String?,
    val archivedRoundCount: Int,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("personId"), Index("roundId"), Index("dayKey")]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val roundId: String,
    val role: String,
    val text: String,
    val epochMillis: Long,
    val dayKey: String,
    @ColumnInfo(defaultValue = "NULL") val mediaPath: String? = null,
    @ColumnInfo(defaultValue = "NULL") val mediaSummary: String? = null
)

@Entity(
    tableName = "supplements",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("personId"), Index("date")]
)
data class SupplementEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val date: String,
    val kind: String,
    val text: String,
    val audioPath: String?,
    val audioMime: String?,
    val createdAtMillis: Long,
    @ColumnInfo(defaultValue = "''") val factsPendingToken: String? = ""
)

@Entity(
    tableName = "reply_candidates",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("personId"), Index("generationId")]
)
data class ReplyCandidateEntity(
    @PrimaryKey val id: String,
    val generationId: String,
    val personId: String,
    val branchKey: String,
    val tone: String,
    val text: String,
    val feedback: String,
    val archived: Boolean,
    val createdAtMillis: Long
)

/**
 * 使用与费用账本（不加 CASCADE 外键，删人物时由事务显式匿名化保留账本，不断账）。
 */
@Entity(
    tableName = "usage_events",
    indices = [Index("personId"), Index("epochMillis"), Index("kind")]
)
data class UsageEventEntity(
    @PrimaryKey val id: String,
    val personId: String?,
    val personDisplayLabel: String,
    val providerId: String?,
    val providerName: String?,
    val modelName: String?,
    val kind: String,
    val source: String,
    val epochMillis: Long,
    val amountMicros: Long?,
    val currency: String?,
    val firstTokenMillis: Long?
)

@Entity(
    tableName = "profile_activities",
    indices = [Index("personId"), Index("createdAtMillis")]
)
data class ProfileActivityEntity(
    @PrimaryKey val id: String,
    val personId: String?,
    val personName: String,
    val kind: String,
    val title: String,
    val createdAtMillis: Long
)

@Entity(
    tableName = "guide_caches",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class GuideCacheEntity(
    @PrimaryKey val personId: String,
    val defaultAdviceJson: String,
    val topicsJson: String,
    val shareTypesJson: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: String = SELF_ID,
    val name: String,
    val ageText: String,
    val city: String,
    val job: String,
    val mbti: String?,
    val zodiac: String?,
    val intro: String,
    val photoPath: String?,
    val avatarIndex: Int,
    val customOptionsJson: String,
    val choicesJson: String,
    val updatedAtMillis: Long
) {
    companion object {
        const val SELF_ID = "self"
    }
}
