package com.daymark.app.data.repository

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.mapper.toEntity
import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeries
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DaymarkDatabaseAndRepositoryTest {

    private lateinit var db: DaymarkDatabase
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var recurrenceRepository: RecurrenceRepositoryImpl
    private lateinit var analyticsRepository: AnalyticsRepositoryImpl
    private lateinit var reminderRepository: ReminderRepositoryImpl

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        taskRepository = TaskRepositoryImpl(
            database = db,
            taskOccurrenceDao = db.taskOccurrenceDao(),
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskEventDao = db.taskEventDao(),
            reminderDao = db.reminderDao(),
        )
        recurrenceRepository = RecurrenceRepositoryImpl(
            database = db,
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskOccurrenceDao = db.taskOccurrenceDao(),
            reminderDao = db.reminderDao(),
            taskEventDao = db.taskEventDao(),
        )
        analyticsRepository = AnalyticsRepositoryImpl(
            database = db,
            taskEventDao = db.taskEventDao(),
            dailySnapshotDao = db.dailySnapshotDao(),
        )
        reminderRepository = ReminderRepositoryImpl(
            reminderDao = db.reminderDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `multiple independent one-time tasks with null seriesId do not collide`() = runTest {
        val date = LocalDate.of(2026, 12, 10)
        val occ1 = oneTimeOccurrence("o1", "Task 1", date)
        val occ2 = oneTimeOccurrence("o2", "Task 2", date)
        val occ3 = oneTimeOccurrence("o3", "Task 3", date)

        taskRepository.createOneTimeTask(occ1, null, createdEvent("e1", "o1", null, date))
        taskRepository.createOneTimeTask(occ2, null, createdEvent("e2", "o2", null, date))
        taskRepository.createOneTimeTask(occ3, null, createdEvent("e3", "o3", null, date))

        val active = taskRepository.observeActiveOccurrences().first()
        assertEquals(3, active.size)
        assertTrue(active.all { it.seriesId == null })
    }

    @Test
    fun `unique constraint rejects duplicate recurring slot on raw DAO insert`() = runTest {
        val date = LocalDate.of(2026, 12, 10)
        val series = sampleSeries("s1")
        val rule = sampleRule("r1", "s1", date)
        val occ1 = recurringOccurrence("o1", "s1", date)

        taskRepository.createRecurringSeries(
            series = series,
            rule = rule,
            initialOccurrences = listOf(occ1),
            reminders = emptyList(),
            initialEvents = listOf(createdEvent("e1", "o1", "s1", date)),
        )

        val duplicate = recurringOccurrence("o2-dup", "s1", date)
        try {
            db.taskOccurrenceDao().insert(duplicate.toEntity())
            fail("Expected SQLiteConstraintException for duplicate (seriesId, occurrenceDateLocal)")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }
    }

    @Test
    fun `recurrence repository prevents duplicate generation and preserves series active on completion`() = runTest {
        val day1 = LocalDate.of(2026, 12, 10)
        val day2 = LocalDate.of(2026, 12, 11)
        val series = sampleSeries("s1")
        val rule = sampleRule("r1", "s1", day1)

        taskRepository.createRecurringSeries(
            series = series,
            rule = rule,
            initialOccurrences = listOf(recurringOccurrence("o1", "s1", day1)),
            reminders = listOf(sampleReminder("rem1", "o1")),
            initialEvents = listOf(createdEvent("e1", "o1", "s1", day1)),
        )

        val day1DupAndDay2 = listOf(
            recurringOccurrence("o1-dup", "s1", day1),
            recurringOccurrence("o2", "s1", day2),
        )
        val insertedFirst = recurrenceRepository.insertGeneratedOccurrencesIfAbsent(
            seriesId = "s1",
            ruleId = "r1",
            occurrences = day1DupAndDay2,
            reminders = listOf(sampleReminder("rem1-dup", "o1-dup"), sampleReminder("rem2", "o2")),
            events = listOf(
                createdEvent("e1-dup", "o1-dup", "s1", day1),
                createdEvent("e2", "o2", "s1", day2),
            ),
            generatedThroughDateLocal = day2,
            updatedAtEpochMs = 5000L,
        )
        assertEquals(1, insertedFirst)

        // Running generation again inserts 0 rows
        val insertedSecond = recurrenceRepository.insertGeneratedOccurrencesIfAbsent(
            seriesId = "s1",
            ruleId = "r1",
            occurrences = day1DupAndDay2,
            reminders = listOf(sampleReminder("rem1-dup2", "o1-dup"), sampleReminder("rem2-dup", "o2")),
            events = listOf(createdEvent("e2-dup", "o2", "s1", day2)),
            generatedThroughDateLocal = day2,
            updatedAtEpochMs = 6000L,
        )
        assertEquals(0, insertedSecond)

        // Completing day1 leaves series enabled and day2 PENDING
        val completedDay1 = taskRepository.getOccurrenceById("o1")!!.copy(
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = 9000L,
            updatedAtEpochMs = 9000L,
        )
        taskRepository.updateOccurrenceWithEvent(
            occurrence = completedDay1,
            reminder = sampleReminder("rem1", "o1").copy(scheduleState = ReminderScheduleState.CANCELLED),
            event = TaskEvent(
                id = "e-complete",
                occurrenceId = "o1",
                seriesId = "s1",
                eventType = TaskEventType.COMPLETED_ON_TIME,
                previousStateJson = "PENDING",
                newStateJson = "COMPLETED_ON_TIME",
                localDateKey = day1,
                occurredAtEpochMs = 9000L,
            ),
        )

        val seriesWithRule = recurrenceRepository.getSeriesWithRule("s1")
        assertNotNull(seriesWithRule)
        assertTrue(seriesWithRule!!.series.isActive)
        assertTrue(seriesWithRule.rule.isEnabled)
        assertEquals(OccurrenceStatus.PENDING, taskRepository.getOccurrenceById("o2")?.status)
    }

    @Test
    fun `transaction rolls back all changes if any step fails`() = runTest {
        val date = LocalDate.of(2026, 12, 10)
        val occ = oneTimeOccurrence("o-tx", "Tx Task", date)
        val invalidEvent = TaskEvent(
            id = "e-invalid",
            occurrenceId = "non-existent-fk",
            seriesId = null,
            eventType = TaskEventType.CREATED,
            localDateKey = date,
            occurredAtEpochMs = 1000L,
        )

        try {
            taskRepository.createOneTimeTask(occ, sampleReminder("rem-tx", "o-tx"), invalidEvent)
            fail("Expected FK constraint failure to abort transaction")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        assertNull(taskRepository.getOccurrenceById("o-tx"))
        assertNull(reminderRepository.getReminderForOccurrence("o-tx"))
    }

    @Test
    fun `updates reschedules and archiving preserve full historical TaskEvent log`() = runTest {
        val dec9 = LocalDate.of(2026, 12, 9)
        val dec10 = LocalDate.of(2026, 12, 10)
        val dec11 = LocalDate.of(2026, 12, 11)
        val occ = oneTimeOccurrence("o-hist", "Tax Filing", dec9)

        taskRepository.createOneTimeTask(occ, sampleReminder("rem-h", "o-hist"), createdEvent("e1", "o-hist", null, dec9))

        val missed = occ.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true, updatedAtEpochMs = 2000L)
        taskRepository.updateOccurrenceWithEvent(
            occurrence = missed,
            reminder = null,
            event = TaskEvent("e2", "o-hist", null, TaskEventType.MARKED_MISSED, "PENDING", "MISSED", dec10, 2000L),
        )

        val rescheduled = missed.copy(dueDateLocal = dec11, status = OccurrenceStatus.PENDING, updatedAtEpochMs = 3000L)
        taskRepository.updateOccurrenceWithEvent(
            occurrence = rescheduled,
            reminder = sampleReminder("rem-h", "o-hist").copy(scheduledTriggerEpochMs = 99999L),
            event = TaskEvent("e3", "o-hist", null, TaskEventType.RESCHEDULED, "2026-12-09", "2026-12-11", dec10, 3000L),
        )

        taskRepository.archiveOccurrence(
            occurrenceId = "o-hist",
            archivedStatus = OccurrenceStatus.PENDING,
            preArchiveStatus = OccurrenceStatus.PENDING,
            wasEverOverdue = true,
            archivedAtEpochMs = 4000L,
            events = listOf(TaskEvent("e4", "o-hist", null, TaskEventType.ARCHIVED, "ACTIVE", "ARCHIVED", dec10, 4000L)),
        )

        val archived = taskRepository.observeArchivedOccurrences().first()
        assertEquals(1, archived.size)
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepository.getReminderForOccurrence("o-hist")?.scheduleState)

        val events = analyticsRepository.getEventsForOccurrence("o-hist")
        assertEquals(4, events.size)
        assertEquals(
            listOf(TaskEventType.ARCHIVED, TaskEventType.RESCHEDULED, TaskEventType.MARKED_MISSED, TaskEventType.CREATED),
            events.map { it.eventType },
        )

        taskRepository.restoreOccurrence(
            occurrenceId = "o-hist",
            restoredStatus = OccurrenceStatus.PENDING,
            updatedAtEpochMs = 5000L,
            event = TaskEvent("e5", "o-hist", null, TaskEventType.RESTORED, "ARCHIVED", "PENDING", dec10, 5000L),
        )
        assertEquals(0, taskRepository.observeArchivedOccurrences().first().size)
        assertEquals(5, analyticsRepository.getEventsForOccurrence("o-hist").size)
    }

    @Test
    fun `daily snapshot persists and queries across date range`() = runTest {
        val d1 = LocalDate.of(2026, 12, 9)
        val d2 = LocalDate.of(2026, 12, 10)
        analyticsRepository.upsertDailySnapshot(DailySnapshot(d1, 5, 3, 1, 1, 0, 1, 80.0f, 1000L))
        analyticsRepository.upsertDailySnapshot(DailySnapshot(d2, 6, 2, 0, 0, 1, 4, 33.3f, 2000L))

        val range = analyticsRepository.observeSnapshotsInRange(d1, d2).first()
        assertEquals(2, range.size)
        assertEquals(80.0f, range[0].completionRatePercent)
        assertEquals(33.3f, range[1].completionRatePercent)
    }

    @Test
    fun `deleting task occurrence cascades events and reminders while deleting series sets null`() = runTest {
        val date = LocalDate.of(2026, 12, 10)
        taskRepository.createRecurringSeries(
            series = sampleSeries("s-del"),
            rule = sampleRule("r-del", "s-del", date),
            initialOccurrences = listOf(recurringOccurrence("o-del", "s-del", date)),
            reminders = listOf(sampleReminder("rem-del", "o-del")),
            initialEvents = listOf(createdEvent("e-del", "o-del", "s-del", date)),
        )

        // Delete series => occurrence preserved with seriesId = null, rule cascaded
        db.taskSeriesDao().deleteById("s-del")
        assertNull(db.recurrenceRuleDao().getBySeriesId("s-del"))
        val orphaned = taskRepository.getOccurrenceById("o-del")
        assertNotNull(orphaned)
        assertNull(orphaned?.seriesId)

        // Delete occurrence => events and reminder cascaded
        taskRepository.deleteOccurrencePermanently("o-del")
        assertNull(reminderRepository.getReminderForOccurrence("o-del"))
        assertTrue(analyticsRepository.getEventsForOccurrence("o-del").isEmpty())
    }

    @Test
    fun `occurrence details relation loads series rule and reminder together`() = runTest {
        val date = LocalDate.of(2026, 12, 10)
        taskRepository.createRecurringSeries(
            series = sampleSeries("s-rel"),
            rule = sampleRule("r-rel", "s-rel", date),
            initialOccurrences = listOf(recurringOccurrence("o-rel", "s-rel", date)),
            reminders = listOf(sampleReminder("rem-rel", "o-rel")),
            initialEvents = listOf(createdEvent("e-rel", "o-rel", "s-rel", date)),
        )

        val details = taskRepository.getOccurrenceDetails("o-rel")
        assertNotNull(details)
        assertEquals("s-rel", details!!.seriesWithRule?.series?.id)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), details.seriesWithRule?.rule?.selectedWeekdays)
        assertEquals("rem-rel", details.reminder?.id)
        assertEquals(2, DaymarkDatabase.DATABASE_VERSION)
        assertEquals(1, DatabaseMigrations.ALL_MIGRATIONS.size)
        val openVersion = db.openHelper.readableDatabase.version
        assertEquals(2, openVersion)
    }

    private fun oneTimeOccurrence(id: String, title: String, dueDate: LocalDate) = TaskOccurrence(
        id = id,
        seriesId = null,
        occurrenceDateLocal = null,
        title = title,
        description = "One-time description",
        priority = EisenhowerPriority.IMPORTANT_URGENT,
        dueDateLocal = dueDate,
        startTimeLocal = LocalTime.of(10, 0),
        endTimeLocal = LocalTime.of(11, 0),
        dueTimeLocal = LocalTime.of(11, 0),
        status = OccurrenceStatus.PENDING,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 1000L,
    )

    private fun recurringOccurrence(id: String, seriesId: String, date: LocalDate) = TaskOccurrence(
        id = id,
        seriesId = seriesId,
        occurrenceDateLocal = date,
        title = "Recurring Task",
        description = "Daily check",
        priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
        dueDateLocal = date,
        dueTimeLocal = LocalTime.of(9, 0),
        status = OccurrenceStatus.PENDING,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 1000L,
    )

    private fun sampleSeries(id: String) = TaskSeries(
        id = id,
        title = "Recurring Task",
        description = "Daily check",
        priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
        startTimeLocal = null,
        endTimeLocal = null,
        dueTimeLocal = LocalTime.of(9, 0),
        reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
        isActive = true,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 1000L,
    )

    private fun sampleRule(id: String, seriesId: String, startDate: LocalDate) = RecurrenceRule(
        id = id,
        seriesId = seriesId,
        frequency = RecurrenceFrequency.WEEKLY,
        interval = 1,
        selectedWeekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
        dayOfMonth = null,
        isLastDayOfMonth = false,
        startDateLocal = startDate,
        endDateLocal = null,
        isEnabled = true,
        generatedThroughDateLocal = startDate,
        updatedAtEpochMs = 1000L,
    )

    private fun sampleReminder(id: String, occurrenceId: String) = Reminder(
        id = id,
        occurrenceId = occurrenceId,
        leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
        isEnabled = true,
        scheduledTriggerEpochMs = 50000L,
        alarmRequestCode = occurrenceId.hashCode(),
        scheduleState = ReminderScheduleState.SCHEDULED,
        updatedAtEpochMs = 1000L,
    )

    private fun createdEvent(id: String, occurrenceId: String, seriesId: String?, date: LocalDate) = TaskEvent(
        id = id,
        occurrenceId = occurrenceId,
        seriesId = seriesId,
        eventType = TaskEventType.CREATED,
        previousStateJson = null,
        newStateJson = "PENDING",
        localDateKey = date,
        occurredAtEpochMs = 1000L,
    )
}
