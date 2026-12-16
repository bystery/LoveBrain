package com.lovebrain.app.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Room 1 -> 2 迁移契约守卫（无 Robolectric）：
 * 确保 MIGRATION_1_2 版本号与执行的 SQL 保持准确，不遗漏 supplements.factsPendingToken 列。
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
}
