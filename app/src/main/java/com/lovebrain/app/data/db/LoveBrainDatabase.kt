package com.lovebrain.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * LoveBrain v1.5 唯一结构化数据真相源（禁止 fallbackToDestructiveMigration）。
 */
@Database(
    entities = [
        PersonEntity::class,
        ChatMessageEntity::class,
        SupplementEntity::class,
        ReplyCandidateEntity::class,
        UsageEventEntity::class,
        ProfileActivityEntity::class,
        GuideCacheEntity::class,
        UserProfileEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class LoveBrainDatabase : RoomDatabase() {
    abstract fun personDao(): PersonDao
    abstract fun chatDao(): ChatDao
    abstract fun supplementDao(): SupplementDao
    abstract fun replyCandidateDao(): ReplyCandidateDao
    abstract fun usageEventDao(): UsageEventDao
    abstract fun activityDao(): ActivityDao
    abstract fun guideCacheDao(): GuideCacheDao
    abstract fun userProfileDao(): UserProfileDao

    companion object {
        const val DB_NAME = "lovebrain_v15.db"

        fun create(context: Context): LoveBrainDatabase =
            Room.databaseBuilder(context.applicationContext, LoveBrainDatabase::class.java, DB_NAME)
                .build()
    }
}
