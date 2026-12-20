package com.daymark.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DaymarkDatabaseMigrationTest {

    private val testDbName = "daymark-migration-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        DaymarkDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun createV1Database_andMigrateToV2PreservingBackfills() {
        helper.createDatabase(testDbName, 1).apply {
            execSQL(
                """
                INSERT INTO task_series (
                    id, title, description, priority, startTimeLocal, endTimeLocal, dueTimeLocal,
                    reminderLeadTime, isActive, createdAtEpochMs, updatedAtEpochMs
                ) VALUES (
                    's1', 'Daily Walk', '', 'IMPORTANT_NOT_URGENT', NULL, NULL, '07:00:00',
                    'FIFTEEN_MINUTES', 1, 1000, 1000
                )
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO recurrence_rules (
                    id, seriesId, frequency, interval, weekdaysMask, dayOfMonth, isLastDayOfMonth,
                    startDateLocal, endDateLocal, isEnabled, generatedThroughDateLocal, updatedAtEpochMs
                ) VALUES (
                    'r1', 's1', 'DAILY', 1, 0, NULL, 0, '2026-12-10', NULL, 1, '2026-12-24', 1000
                )
                """.trimIndent(),
            )
            execSQL(
                """
                INSERT INTO task_occurrences (
                    id, seriesId, occurrenceDateLocal, title, description, priority, dueDateLocal,
                    startTimeLocal, endTimeLocal, dueTimeLocal, status, isArchived, archivedAtEpochMs,
                    preArchiveStatus, isDetachedFromSeries, wasEverOverdue, completedAtEpochMs,
                    createdAtEpochMs, updatedAtEpochMs
                ) VALUES
                ('occ-rec-1', 's1', '2026-12-10', 'Daily Walk', '', 'IMPORTANT_NOT_URGENT', '2026-12-10', NULL, NULL, '07:00:00', 'PENDING', 0, NULL, NULL, 0, 0, NULL, 1000, 1000),
                ('occ-one-1', NULL, NULL, 'One-time A', '', 'IMPORTANT_URGENT', '2026-12-10', NULL, NULL, NULL, 'PENDING', 0, NULL, NULL, 0, 0, NULL, 1001, 1001),
                ('occ-one-2', NULL, NULL, 'One-time B', '', 'NOT_IMPORTANT_URGENT', '2026-12-10', NULL, NULL, NULL, 'PENDING', 0, NULL, NULL, 0, 0, NULL, 1002, 1002)
                """.trimIndent(),
            )
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(
            testDbName,
            DaymarkDatabase.DATABASE_VERSION,
            true,
            *DatabaseMigrations.ALL_MIGRATIONS,
        )

        migratedDb.query("SELECT rootSeriesId FROM task_series WHERE id = 's1'").use { cursor ->
            org.junit.Assert.assertTrue(cursor.moveToFirst())
            org.junit.Assert.assertEquals("s1", cursor.getString(0))
        }
        migratedDb.query("SELECT rootSeriesId FROM task_occurrences WHERE id = 'occ-rec-1'").use { cursor ->
            org.junit.Assert.assertTrue(cursor.moveToFirst())
            org.junit.Assert.assertEquals("s1", cursor.getString(0))
        }
        migratedDb.query("SELECT rootSeriesId FROM task_occurrences WHERE id = 'occ-one-1'").use { cursor ->
            org.junit.Assert.assertTrue(cursor.moveToFirst())
            org.junit.Assert.assertTrue(cursor.isNull(0))
        }
        migratedDb.close()
    }
}
