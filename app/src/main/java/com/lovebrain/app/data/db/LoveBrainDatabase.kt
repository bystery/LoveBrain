package com.lovebrain.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 3,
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
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE supplements ADD COLUMN factsPendingToken TEXT DEFAULT ''")
            }
        }
        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN mediaPath TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN mediaSummary TEXT DEFAULT NULL")
            }
        }

        fun create(context: Context): LoveBrainDatabase =
            Room.databaseBuilder(context.applicationContext, LoveBrainDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
