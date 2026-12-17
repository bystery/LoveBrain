package com.lovebrain.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.lovebrain.app.data.isLegacyChat
import com.lovebrain.app.data.legacyEpoch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
abstract class ChatDao {
    @Query("SELECT * FROM chat_messages WHERE personId = :personId ORDER BY rowid")
    protected abstract fun observeStoredRows(personId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE personId = :personId ORDER BY rowid")
    protected abstract suspend fun getStoredRows(personId: String): List<ChatMessageEntity>

    fun observeForPerson(personId: String): Flow<List<ChatMessageEntity>> =
        observeStoredRows(personId).map { orderedRows(it, archive = false) }

    suspend fun getForPerson(personId: String): List<ChatMessageEntity> =
        orderedRows(getStoredRows(personId), archive = false)

    suspend fun getInArchiveOrder(personId: String): List<ChatMessageEntity> =
        orderedRows(getStoredRows(personId), archive = true)

    private fun orderedRows(rows: List<ChatMessageEntity>, archive: Boolean): List<ChatMessageEntity> {
        val legacyRounds = rows.filter { it.isLegacyChat() }.groupBy { it.roundId }.toMutableMap()
        // Row order records message positions; the first appearance breaks ties between rounds.
        val blocks = rows.mapNotNull { row ->
            if (row.isLegacyChat()) legacyRounds.remove(row.roundId) else listOf(row)
        }
        if (archive) {
            val (legacy, native) = blocks.partition { it.first().isLegacyChat() }
            return legacy.sortedBy { round -> round.minOf { it.legacyEpoch() } }.flatten() + native.flatten()
        }
        return blocks.sortedBy { round ->
            if (round.first().isLegacyChat()) round.minOf { it.legacyEpoch() } else round.first().epochMillis
        }.flatten()
    }

    @Query("DELETE FROM chat_messages WHERE personId = :personId AND instr(id, personId || '_legacy_') = 1")
    abstract suspend fun deleteLegacyRows(personId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM chat_messages WHERE personId = :personId AND roundId = :roundId)")
    abstract suspend fun containsRound(personId: String, roundId: String): Boolean

    @Query("SELECT id FROM chat_messages WHERE id IN (:ids)")
    abstract suspend fun getExistingMessageIds(ids: List<String>): List<String>

    @Query("SELECT DISTINCT mediaPath FROM chat_messages WHERE mediaPath IN (:keys)")
    abstract suspend fun referencedMediaKeys(keys: List<String>): List<String>

    @Query("SELECT mediaPath FROM chat_messages WHERE personId = :personId AND roundId = :roundId AND mediaPath IS NOT NULL")
    abstract suspend fun roundMediaKeys(personId: String, roundId: String): List<String>

    @Query("DELETE FROM chat_messages WHERE personId = :personId AND roundId = :roundId")
    abstract suspend fun deleteRound(personId: String, roundId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(items: List<ChatMessageEntity>)

    @Insert
    abstract suspend fun insertMigrationRows(items: List<ChatMessageEntity>)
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

    @Query("DELETE FROM reply_candidates WHERE personId = :personId AND archived = 0 AND createdAtMillis < :beforeMillis")
    suspend fun deleteUnarchivedBefore(personId: String, beforeMillis: Long)

    @Query("UPDATE reply_candidates SET feedback = :feedback WHERE id = :id")
    suspend fun updateFeedback(id: String, feedback: String): Int
}

@Dao
interface UsageEventDao {
    @Query("SELECT * FROM usage_events ORDER BY epochMillis DESC")
    fun observeAll(): Flow<List<UsageEventEntity>>

    @Query("SELECT * FROM usage_events WHERE kind IN (:kinds) ORDER BY epochMillis DESC")
    fun observeByKinds(kinds: List<String>): Flow<List<UsageEventEntity>>

    @Query("SELECT * FROM usage_events WHERE epochMillis >= :sinceMillis AND epochMillis < :untilMillis ORDER BY epochMillis DESC")
    fun observeWindow(sinceMillis: Long, untilMillis: Long): Flow<List<UsageEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: UsageEventEntity)

    @Query("UPDATE usage_events SET personId = NULL, personDisplayLabel = :deletedLabel WHERE personId = :personId")
    suspend fun anonymizeForPerson(personId: String, deletedLabel: String = "已删除人物")
}

@Dao
interface ActivityDao {
    @Query("SELECT * FROM profile_activities WHERE createdAtMillis >= :sinceMillis AND createdAtMillis < :untilMillis ORDER BY createdAtMillis DESC")
    fun observeWindow(sinceMillis: Long, untilMillis: Long): Flow<List<ProfileActivityEntity>>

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
