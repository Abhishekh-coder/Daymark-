package com.daymark.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.mapper.toEntity
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeries
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigration1To2Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `upgrade populated V1 SQLite database to V2 preserves records backfills rootSeriesId and enforces constraints`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "v1_to_v2.db")

        // Create and populate exact V1 SQLite schema (matching schemas/DaymarkDatabase/1.json)
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `task_series` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `priority` TEXT NOT NULL, `startTimeLocal` TEXT, `endTimeLocal` TEXT, `dueTimeLocal` TEXT, `reminderLeadTime` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                        )
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `recurrence_rules` (`id` TEXT NOT NULL, `seriesId` TEXT NOT NULL, `frequency` TEXT NOT NULL, `interval` INTEGER NOT NULL, `weekdaysMask` INTEGER NOT NULL, `dayOfMonth` INTEGER, `isLastDayOfMonth` INTEGER NOT NULL, `startDateLocal` TEXT NOT NULL, `endDateLocal` TEXT, `isEnabled` INTEGER NOT NULL, `generatedThroughDateLocal` TEXT, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`seriesId`) REFERENCES `task_series`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recurrence_rules_seriesId` ON `recurrence_rules` (`seriesId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recurrence_rules_isEnabled_startDateLocal_endDateLocal` ON `recurrence_rules` (`isEnabled`, `startDateLocal`, `endDateLocal`)")
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `task_occurrences` (`id` TEXT NOT NULL, `seriesId` TEXT, `occurrenceDateLocal` TEXT, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `priority` TEXT NOT NULL, `dueDateLocal` TEXT NOT NULL, `startTimeLocal` TEXT, `endTimeLocal` TEXT, `dueTimeLocal` TEXT, `status` TEXT NOT NULL, `isArchived` INTEGER NOT NULL, `archivedAtEpochMs` INTEGER, `preArchiveStatus` TEXT, `isDetachedFromSeries` INTEGER NOT NULL, `wasEverOverdue` INTEGER NOT NULL, `completedAtEpochMs` INTEGER, `createdAtEpochMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`seriesId`) REFERENCES `task_series`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_task_occurrences_seriesId_occurrenceDateLocal` ON `task_occurrences` (`seriesId`, `occurrenceDateLocal`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_occurrences_dueDateLocal_isArchived_status` ON `task_occurrences` (`dueDateLocal`, `isArchived`, `status`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_occurrences_isArchived_status` ON `task_occurrences` (`isArchived`, `status`)")
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `task_events` (`id` TEXT NOT NULL, `occurrenceId` TEXT NOT NULL, `seriesId` TEXT, `eventType` TEXT NOT NULL, `previousStateJson` TEXT, `newStateJson` TEXT, `localDateKey` TEXT NOT NULL, `occurredAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`occurrenceId`) REFERENCES `task_occurrences`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                        )
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_events_occurrenceId_occurredAtEpochMs` ON `task_events` (`occurrenceId`, `occurredAtEpochMs`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_events_localDateKey_eventType` ON `task_events` (`localDateKey`, `eventType`)")
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `reminders` (`id` TEXT NOT NULL, `occurrenceId` TEXT NOT NULL, `leadTimeType` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `scheduledTriggerEpochMs` INTEGER, `alarmRequestCode` INTEGER NOT NULL, `scheduleState` TEXT NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`occurrenceId`) REFERENCES `task_occurrences`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_reminders_occurrenceId` ON `reminders` (`occurrenceId`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_scheduleState_scheduledTriggerEpochMs` ON `reminders` (`scheduleState`, `scheduledTriggerEpochMs`)")
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `daily_snapshots` (`dateLocal` TEXT NOT NULL, `scheduledCount` INTEGER NOT NULL, `completedOnTimeCount` INTEGER NOT NULL, `completedLateCount` INTEGER NOT NULL, `missedCount` INTEGER NOT NULL, `rescheduledCount` INTEGER NOT NULL, `pendingEndOfDayCount` INTEGER NOT NULL, `completionRatePercent` REAL NOT NULL, `computedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`dateLocal`))",
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )

        v1Helper.writableDatabase.use { v1Db ->
            v1Db.execSQL(
                """
                INSERT INTO task_series VALUES (
                    's-v1-a', 'Morning Study', 'Desc A', 'IMPORTANT_NOT_URGENT',
                    NULL, NULL, '08:00:00', 'FIFTEEN_MINUTES', 1, 1000, 1000
                )
                """.trimIndent(),
            )
            v1Db.execSQL(
                """
                INSERT INTO task_series VALUES (
                    's-v1-b', 'Evening Walk', 'Desc B', 'NOT_IMPORTANT_NOT_URGENT',
                    NULL, NULL, '19:00:00', 'NONE', 1, 1000, 1000
                )
                """.trimIndent(),
            )
            v1Db.execSQL(
                """
                INSERT INTO recurrence_rules VALUES (
                    'r-v1-a', 's-v1-a', 'DAILY', 1, 0, NULL, 0, '2026-12-10', NULL, 1, '2026-12-24', 1000
                ), (
                    'r-v1-b', 's-v1-b', 'DAILY', 1, 0, NULL, 0, '2026-12-10', NULL, 1, '2026-12-24', 1000
                )
                """.trimIndent(),
            )
            v1Db.execSQL(
                """
                INSERT INTO task_occurrences VALUES
                ('occ-a-10', 's-v1-a', '2026-12-10', 'Morning Study', 'Desc A', 'IMPORTANT_NOT_URGENT', '2026-12-10', NULL, NULL, '08:00:00', 'COMPLETED_ON_TIME', 0, NULL, NULL, 0, 0, 1500, 1000, 1500),
                ('occ-b-10', 's-v1-b', '2026-12-10', 'Evening Walk', 'Desc B', 'NOT_IMPORTANT_NOT_URGENT', '2026-12-10', NULL, NULL, '19:00:00', 'PENDING', 0, NULL, NULL, 0, 0, NULL, 1000, 1000),
                ('one-time-1', NULL, NULL, 'One-time 1', '', 'IMPORTANT_URGENT', '2026-12-10', NULL, NULL, NULL, 'PENDING', 0, NULL, NULL, 0, 0, NULL, 1001, 1001),
                ('one-time-2', NULL, NULL, 'One-time 2', '', 'NOT_IMPORTANT_URGENT', '2026-12-10', NULL, NULL, NULL, 'PENDING', 0, NULL, NULL, 0, 0, NULL, 1002, 1002)
                """.trimIndent(),
            )
            v1Db.execSQL(
                """
                INSERT INTO task_events VALUES
                ('ev-1', 'occ-a-10', 's-v1-a', 'COMPLETED_ON_TIME', NULL, 'COMPLETED_ON_TIME', '2026-12-10', 1500)
                """.trimIndent(),
            )
            v1Db.execSQL(
                """
                INSERT INTO reminders VALUES
                ('rem-1', 'occ-a-10', 'FIFTEEN_MINUTES', 1, NULL, 42, 'CANCELLED', 1500)
                """.trimIndent(),
            )
        }
        v1Helper.close()

        // Reopen with Room at DATABASE_VERSION = 2 using explicit MIGRATION_1_2 (Room validates full V2 schema)
        val v2Db = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            // Verify TaskSeries backfills
            val seriesA = v2Db.taskSeriesDao().getById("s-v1-a")!!
            val seriesB = v2Db.taskSeriesDao().getById("s-v1-b")!!
            assertEquals("s-v1-a", seriesA.rootSeriesId)
            assertEquals("s-v1-b", seriesB.rootSeriesId)

            // Verify recurring TaskOccurrence backfills and preserved fields
            val occA10 = v2Db.taskOccurrenceDao().getById("occ-a-10")!!
            val occB10 = v2Db.taskOccurrenceDao().getById("occ-b-10")!!
            assertEquals("s-v1-a", occA10.seriesId)
            assertEquals("s-v1-a", occA10.rootSeriesId)
            assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, occA10.status)
            assertEquals("s-v1-b", occB10.rootSeriesId)

            // Verify one-time tasks retain NULL rootSeriesId and both exist on 2026-12-10
            val one1 = v2Db.taskOccurrenceDao().getById("one-time-1")!!
            val one2 = v2Db.taskOccurrenceDao().getById("one-time-2")!!
            assertNull(one1.seriesId)
            assertNull(one1.rootSeriesId)
            assertNull(one2.seriesId)
            assertNull(one2.rootSeriesId)

            // Verify preserved TaskEvent and Reminder records
            val events = v2Db.taskEventDao().getEventsForOccurrence("occ-a-10")
            assertEquals(1, events.size)
            assertEquals("ev-1", events.first().id)
            val reminder = v2Db.reminderDao().getByOccurrenceId("occ-a-10")
            assertEquals("rem-1", reminder?.id)

            // Verify inserting additional V2 one-time task on same date succeeds
            v2Db.taskOccurrenceDao().insert(
                TaskOccurrence(
                    id = "one-time-3",
                    seriesId = null,
                    rootSeriesId = null,
                    occurrenceDateLocal = null,
                    title = "One-time 3",
                    priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 10),
                    createdAtEpochMs = 2000L,
                    updatedAtEpochMs = 2000L,
                ).toEntity(),
            )

            // Verify split series segment s-v2-a2 sharing rootSeriesId='s-v1-a' cannot duplicate 2026-12-10
            val splitSeries = TaskSeries(
                id = "s-v2-a2",
                rootSeriesId = "s-v1-a",
                title = "Split Routine",
                description = "",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                startTimeLocal = null,
                endTimeLocal = null,
                dueTimeLocal = LocalTime.of(8, 0),
                reminderLeadTime = ReminderLeadTime.NONE,
                isActive = true,
                createdAtEpochMs = 2000L,
                updatedAtEpochMs = 2000L,
            )
            v2Db.taskSeriesDao().insert(splitSeries.toEntity())
            try {
                v2Db.taskOccurrenceDao().insert(
                    TaskOccurrence(
                        id = "dup-cross-segment",
                        seriesId = "s-v2-a2",
                        rootSeriesId = "s-v1-a",
                        occurrenceDateLocal = LocalDate.of(2026, 12, 10),
                        title = "Duplicate",
                        priority = EisenhowerPriority.IMPORTANT_URGENT,
                        dueDateLocal = LocalDate.of(2026, 12, 10),
                        createdAtEpochMs = 2000L,
                        updatedAtEpochMs = 2000L,
                    ).toEntity(),
                )
                fail("Expected SQLiteConstraintException for duplicate (rootSeriesId, occurrenceDateLocal)")
            } catch (_: SQLiteConstraintException) {
                // Expected DB-level enforcement across split segments
            }

            // Verify unrelated recurring series 's-v1-b' CAN coexist on the same date (2026-12-30)
            v2Db.taskOccurrenceDao().insert(
                TaskOccurrence(
                    id = "occ-a-30",
                    seriesId = "s-v1-a",
                    rootSeriesId = "s-v1-a",
                    occurrenceDateLocal = LocalDate.of(2026, 12, 30),
                    title = "Morning Study",
                    priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 30),
                    createdAtEpochMs = 2100L,
                    updatedAtEpochMs = 2100L,
                ).toEntity(),
            )
            v2Db.taskOccurrenceDao().insert(
                TaskOccurrence(
                    id = "occ-b-30",
                    seriesId = "s-v1-b",
                    rootSeriesId = "s-v1-b",
                    occurrenceDateLocal = LocalDate.of(2026, 12, 30),
                    title = "Evening Walk",
                    priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 30),
                    createdAtEpochMs = 2100L,
                    updatedAtEpochMs = 2100L,
                ).toEntity(),
            )
            assertTrue(v2Db.taskOccurrenceDao().getById("occ-b-30") != null)
        } finally {
            v2Db.close()
        }
    }
}
