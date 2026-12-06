package com.lovebrain.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonDao {
    @Query("SELECT * FROM persons ORDER BY pinned DESC, updatedAtMillis DESC")
    fun observeAll(): Flow<List<PersonEntity>>

    @Query("SELECT * FROM persons WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<PersonEntity?>

    @Query("SELECT * FROM persons WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PersonEntity?

    @Query("SELECT * FROM persons ORDER BY pinned DESC, updatedAtMillis DESC")
    suspend fun getAll(): List<PersonEntity>

    @Query("SELECT DISTINCT photoPath FROM persons WHERE photoPath IN (:keys)")
    suspend fun referencedPhotoKeys(keys: List<String>): List<String>

    @Upsert
    suspend fun upsert(entity: PersonEntity)

    @Query("UPDATE persons SET pinned = 0 WHERE pinned = 1")
    suspend fun clearAllPins()

    @Query("UPDATE persons SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("DELETE FROM persons WHERE id = :id")
    suspend fun deleteById(id: String): Int
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages WHERE personId = :personId ORDER BY epochMillis ASC")
    fun observeForPerson(personId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE personId = :personId ORDER BY epochMillis ASC")
    suspend fun getForPerson(personId: String): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE personId = :personId ORDER BY rowid ASC")
    suspend fun getInArchiveOrder(personId: String): List<ChatMessageEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM chat_messages WHERE personId = :personId AND roundId = :roundId)")
    suspend fun containsRound(personId: String, roundId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ChatMessageEntity>)
}

@Dao
interface SupplementDao {
    @Query("SELECT * FROM supplements WHERE personId = :personId ORDER BY date DESC, createdAtMillis DESC")
    fun observeForPerson(personId: String): Flow<List<SupplementEntity>>

    @Query("SELECT * FROM supplements WHERE personId = :personId ORDER BY date ASC, createdAtMillis ASC")
    suspend fun getForPerson(personId: String): List<SupplementEntity>

    @Query("SELECT * FROM supplements WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SupplementEntity?

    @Query("SELECT * FROM supplements WHERE personId = :personId AND factsPendingToken IS NOT NULL AND TRIM(text) != '' ORDER BY date, createdAtMillis, id")
    suspend fun getPendingFacts(personId: String): List<SupplementEntity>

    @Query("SELECT DISTINCT audioPath FROM supplements WHERE audioPath IN (:keys)")
    suspend fun referencedAudioKeys(keys: List<String>): List<String>

    @Query("UPDATE supplements SET factsPendingToken = NULL WHERE personId = :personId AND id = :id AND factsPendingToken = :token")
    suspend fun markFactsProcessed(personId: String, id: String, token: String)

    @Upsert
    suspend fun upsert(entity: SupplementEntity)

    @Query("DELETE FROM supplements WHERE personId = :personId AND id = :id")
    suspend fun deleteById(personId: String, id: String): Int
}

@Dao
interface ReplyCandidateDao {
    @Query("SELECT * FROM reply_candidates WHERE personId = :personId AND archived = 1 ORDER BY createdAtMillis DESC")
    fun observeArchivedForPerson(personId: String): Flow<List<ReplyCandidateEntity>>

    @Query("SELECT * FROM reply_candidates WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<ReplyCandidateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReplyCandidateEntity>)

    @Query("UPDATE reply_candidates SET archived = 1 WHERE id IN (:ids)")
    suspend fun markArchived(ids: List<String>)

    @Query("UPDATE reply_candidates SET feedback = :feedback WHERE id = :id")
    suspend fun updateFeedback(id: String, feedback: String): Int
}

@Dao
interface UsageEventDao {
    @Query("SELECT * FROM usage_events ORDER BY epochMillis DESC")
    fun observeAll(): Flow<List<UsageEventEntity>>

    @Query("SELECT * FROM usage_events WHERE kind IN (:kinds) ORDER BY epochMillis DESC")
    fun observeByKinds(kinds: List<String>): Flow<List<UsageEventEntity>>

    @Query("SELECT * FROM usage_events WHERE epochMillis >= :sinceMillis ORDER BY epochMillis DESC")
    fun observeSince(sinceMillis: Long): Flow<List<UsageEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: UsageEventEntity)

    @Query("UPDATE usage_events SET personId = NULL, personDisplayLabel = :deletedLabel WHERE personId = :personId")
    suspend fun anonymizeForPerson(personId: String, deletedLabel: String = "已删除人物")
}

@Dao
interface ActivityDao {
    @Query("SELECT * FROM profile_activities WHERE createdAtMillis >= :sinceMillis ORDER BY createdAtMillis DESC")
    fun observeSince(sinceMillis: Long): Flow<List<ProfileActivityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ProfileActivityEntity)

    @Query("DELETE FROM profile_activities WHERE personId = :personId")
    suspend fun deleteForPerson(personId: String)
}

@Dao
interface GuideCacheDao {
    @Query("SELECT * FROM guide_caches WHERE personId = :personId LIMIT 1")
    fun observeForPerson(personId: String): Flow<GuideCacheEntity?>

    @Query("SELECT * FROM guide_caches WHERE personId = :personId LIMIT 1")
    suspend fun getForPerson(personId: String): GuideCacheEntity?

    @Upsert
    suspend fun upsert(entity: GuideCacheEntity)
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 'self' LIMIT 1")
    fun observeSelf(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 'self' LIMIT 1")
    suspend fun getSelf(): UserProfileEntity?

    @Upsert
    suspend fun upsert(entity: UserProfileEntity)
}
