package com.lovebrain.app.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Room 迁移契约守卫（无 Robolectric）：
 * 确保各迁移版本号与执行的 SQL 逐字准确，不遗漏新增列。
 */
class LoveBrainDatabaseMigrationTest {

    @Test
    fun `migration 1 to 2 adds factsPendingToken column to supplements`() {
        val migration = LoveBrainDatabase.MIGRATION_1_2
        assertEquals(1, migration.startVersion)
        assertEquals(2, migration.endVersion)

        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        migration.migrate(db)

        verify(exactly = 1) {
            db.execSQL("ALTER TABLE supplements ADD COLUMN factsPendingToken TEXT DEFAULT ''")
        }
    }

    @Test
    fun `migration 2 to 3 adds mediaPath and mediaSummary columns to chat_messages`() {
        val migration = LoveBrainDatabase.MIGRATION_2_3
        assertEquals(2, migration.startVersion)
        assertEquals(3, migration.endVersion)

        val db = mockk<SupportSQLiteDatabase>(relaxed = true)
        migration.migrate(db)

        verify(exactly = 1) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN mediaPath TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN mediaSummary TEXT DEFAULT NULL")
        }
        verify(exactly = 2) { db.execSQL(any()) }
    }

    @Test
    fun `migration chain is contiguous from 1 to current schema version`() {
        val chain = listOf(LoveBrainDatabase.MIGRATION_1_2, LoveBrainDatabase.MIGRATION_2_3)
        assertEquals(1, chain.first().startVersion)
        assertEquals(SCHEMA_VERSION, chain.last().endVersion)
        chain.zipWithNext().forEach { (prev, next) ->
            assertEquals("迁移链断裂：${prev.startVersion}->${prev.endVersion} 之后是 ${next.startVersion}->${next.endVersion}",
                prev.endVersion, next.startVersion)
        }
    }

    private companion object {
        const val SCHEMA_VERSION = 3
    }
}
