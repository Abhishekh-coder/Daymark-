package com.daymark.app.domain.engine

import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSection
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class TaskClassificationEngineTest {

    private val utc = ZoneId.of("UTC")
    private val defaultNow = ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, utc)
    private val timeProvider = FakeDaymarkTimeProvider(defaultNow)
    private val engine = TaskClassificationEngine(timeProvider)

    @Test
    fun `timed task becomes Late after endTime or dueTime on same day and Overdue only at midnight`() {
        val dueDate = LocalDate.of(2026, 12, 10)
        val blockTask = occurrence(
            "block",
            dueDate = dueDate,
            startTime = LocalTime.of(6, 0),
            endTime = LocalTime.of(7, 0),
        )

        val beforeBlockEnd = ZonedDateTime.of(dueDate, LocalTime.of(6, 59, 59), utc)
        val atBlockEnd = ZonedDateTime.of(dueDate, LocalTime.of(7, 0, 0), utc)
        val lateEvening = ZonedDateTime.of(dueDate, LocalTime.of(22, 0, 0), utc)
        val atMidnightNextDay = ZonedDateTime.of(dueDate.plusDays(1), LocalTime.MIDNIGHT, utc)

        assertFalse(engine.isLate(blockTask, beforeBlockEnd))
        assertFalse(engine.isOverdueSchedule(dueDate, beforeBlockEnd))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(blockTask, beforeBlockEnd))

        assertTrue(engine.isLate(blockTask, atBlockEnd))
        assertFalse(engine.isOverdueSchedule(dueDate, atBlockEnd))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(blockTask, atBlockEnd))

        assertTrue(engine.isLate(blockTask, lateEvening))
        assertFalse(engine.isOverdueSchedule(dueDate, lateEvening))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(blockTask, lateEvening))

        assertFalse(engine.isLate(blockTask, atMidnightNextDay))
        assertTrue(engine.isOverdueSchedule(dueDate, atMidnightNextDay))
        assertEquals(TaskSection.OVERDUE, engine.classifyOccurrence(blockTask, atMidnightNextDay))

        // Task with dueTime but no endTime: Late after dueTime on same day, Overdue at midnight
        val dueTimeOnly = occurrence("duetime", dueDate = dueDate, dueTime = LocalTime.of(15, 0))
        val afterDueTime = ZonedDateTime.of(dueDate, LocalTime.of(15, 0, 1), utc)
        assertTrue(engine.isLate(dueTimeOnly, afterDueTime))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(dueTimeOnly, afterDueTime))
        assertEquals(TaskSection.OVERDUE, engine.classifyOccurrence(dueTimeOnly, atMidnightNextDay))
    }

    @Test
    fun `all-day task expires at midnight of following local day`() {
        val dueDate = LocalDate.of(2026, 12, 10)
        val task = occurrence("allday", dueDate = dueDate, dueTime = null)

        val endOfDay = ZonedDateTime.of(dueDate, LocalTime.of(23, 59, 59), utc)
        val exactMidnightNextDay = ZonedDateTime.of(dueDate.plusDays(1), LocalTime.MIDNIGHT, utc)

        assertFalse(engine.isExpired(task, endOfDay))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(task, endOfDay))

        assertTrue(engine.isExpired(task, exactMidnightNextDay))
        assertEquals(TaskSection.OVERDUE, engine.classifyOccurrence(task, exactMidnightNextDay))
    }

    @Test
    fun `yesterday today and future dates classify into Overdue Today and Upcoming`() {
        val today = LocalDate.of(2026, 12, 10)
        val now = ZonedDateTime.of(today, LocalTime.of(10, 0), utc)

        val yesterdayTask = occurrence("y", dueDate = today.minusDays(1), dueTime = LocalTime.of(23, 0))
        val todayTask = occurrence("t", dueDate = today, dueTime = LocalTime.of(18, 0))
        val futureTask = occurrence("f", dueDate = today.plusDays(2), dueTime = LocalTime.of(8, 0))

        assertEquals(TaskSection.OVERDUE, engine.classifyOccurrence(yesterdayTask, now))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(todayTask, now))
        assertEquals(TaskSection.UPCOMING, engine.classifyOccurrence(futureTask, now))
    }

    @Test
    fun `completed on-time and completed-late tasks on today belong to COMPLETED while prior-day completed return null`() {
        val today = LocalDate.of(2026, 12, 10)
        val now = ZonedDateTime.of(today, LocalTime.of(14, 0), utc)
        val completedTodayMs = ZonedDateTime.of(today, LocalTime.of(9, 30), utc).toInstant().toEpochMilli()
        val completedYesterdayMs = ZonedDateTime.of(today.minusDays(1), LocalTime.of(21, 0), utc).toInstant().toEpochMilli()

        val onTimeToday = occurrence(
            "c1",
            dueDate = today,
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = completedTodayMs,
        )
        val lateToday = occurrence(
            "c2",
            dueDate = today.minusDays(1),
            status = OccurrenceStatus.COMPLETED_LATE,
            completedAtEpochMs = completedTodayMs,
        )
        val doneYesterday = occurrence(
            "c3",
            dueDate = today.minusDays(1),
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = completedYesterdayMs,
        )

        assertEquals(TaskSection.COMPLETED, engine.classifyOccurrence(onTimeToday, now))
        assertEquals(TaskSection.COMPLETED, engine.classifyOccurrence(lateToday, now))
        assertNull(engine.classifyOccurrence(doneYesterday, now))
    }

    @Test
    fun `previously overdue task rescheduled to future classifies as TODAY or UPCOMING`() {
        val today = LocalDate.of(2026, 12, 10)
        val now = ZonedDateTime.of(today, LocalTime.of(10, 0), utc)

        val rescheduledToLaterToday = occurrence(
            "r1",
            dueDate = today,
            dueTime = LocalTime.of(17, 0),
            status = OccurrenceStatus.PENDING,
            wasEverOverdue = true,
        )
        val rescheduledToTomorrow = occurrence(
            "r2",
            dueDate = today.plusDays(1),
            dueTime = LocalTime.of(9, 0),
            status = OccurrenceStatus.PENDING,
            wasEverOverdue = true,
        )

        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(rescheduledToLaterToday, now))
        assertEquals(TaskSection.UPCOMING, engine.classifyOccurrence(rescheduledToTomorrow, now))
    }

    @Test
    fun `timezone changes and local-date boundaries reclassify tasks accurately`() {
        val allDayDec10 = occurrence("tz-1", dueDate = LocalDate.of(2026, 12, 10), dueTime = null)

        // 2026-12-10 21:00 UTC is still Dec 10 in UTC, so TODAY
        val utcInstant = ZonedDateTime.of(2026, 12, 10, 21, 0, 0, 0, utc)
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(allDayDec10, utcInstant))

        // Same instant in Asia/Kolkata (UTC+5:30) is 2026-12-11 02:30, so OVERDUE
        val kolkataInstant = utcInstant.withZoneSameInstant(ZoneId.of("Asia/Kolkata"))
        assertEquals(TaskSection.OVERDUE, engine.classifyOccurrence(allDayDec10, kolkataInstant))

        // Same instant in America/New_York (UTC-5) is 2026-12-10 16:00, so TODAY
        val nyInstant = utcInstant.withZoneSameInstant(ZoneId.of("America/New_York"))
        assertEquals(TaskSection.TODAY, engine.classifyOccurrence(allDayDec10, nyInstant))
    }

    @Test
    fun `inconsistent and archived task states have explicit deterministic behavior`() {
        val today = LocalDate.of(2026, 12, 10)
        val now = ZonedDateTime.of(today, LocalTime.of(12, 0), utc)

        // 1. Archived flag overrides PENDING/COMPLETED status
        val archivedPending = occurrence("arch", dueDate = today, status = OccurrenceStatus.PENDING, isArchived = true)
        assertEquals(TaskSection.ARCHIVED, engine.classifyOccurrence(archivedPending, now))

        // 2. Completed status missing completedAtEpochMs -> safely returns null without throwing
        val corruptCompletedNoTimestamp = occurrence(
            "corrupt-null-ts",
            dueDate = today,
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = null,
        )
        assertNull(engine.classifyOccurrence(corruptCompletedNoTimestamp, now))

        // 3. Completed status with future timestamp (clock rollback) -> excluded from Today's Completed
        val futureCompleted = occurrence(
            "future-ts",
            dueDate = today,
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = ZonedDateTime.of(today.plusDays(1), LocalTime.of(8, 0), utc).toInstant().toEpochMilli(),
        )
        assertNull(engine.classifyOccurrence(futureCompleted, now))

        // 4. MISSED status with future date (inconsistent DB row) -> stays in OVERDUE until rescheduled to PENDING
        val missedWithFutureDate = occurrence(
            "missed-future",
            dueDate = today.plusDays(3),
            status = OccurrenceStatus.MISSED,
        )
        assertEquals(TaskSection.OVERDUE, engine.classifyOccurrence(missedWithFutureDate, now))
    }

    @Test
    fun `dashboard metrics handle empty day fully-completed day and overdue exclusion`() {
        val today = LocalDate.of(2026, 12, 10)
        val now = ZonedDateTime.of(today, LocalTime.of(12, 0), utc)
        val doneTodayMs = ZonedDateTime.of(today, LocalTime.of(9, 0), utc).toInstant().toEpochMilli()

        // Empty day
        val empty = engine.classifyAll(emptyList(), now)
        assertEquals(0, empty.scheduledTodayCount)
        assertEquals(0, empty.completedTodayCount)
        assertEquals(0, empty.pendingTodayCount)
        assertEquals(0, empty.overdueCount)
        assertEquals(0, empty.todayCompletionPercent)

        // Fully completed today even though prior-day overdue tasks exist -> 100% today!
        val tasks = listOf(
            occurrence("ov-prev", dueDate = today.minusDays(1), dueTime = LocalTime.of(10, 0)),
            occurrence("ov-prev-done-today", dueDate = today.minusDays(1), status = OccurrenceStatus.COMPLETED_LATE, completedAtEpochMs = doneTodayMs),
            occurrence("t-done-1", dueDate = today, dueTime = LocalTime.of(10, 0), status = OccurrenceStatus.COMPLETED_ON_TIME, completedAtEpochMs = doneTodayMs),
            occurrence("t-done-2", dueDate = today, dueTime = LocalTime.of(14, 0), status = OccurrenceStatus.COMPLETED_ON_TIME, completedAtEpochMs = doneTodayMs),
        )
        val fullToday = engine.classifyAll(tasks, now)
        assertEquals(2, fullToday.scheduledTodayCount)
        assertEquals(2, fullToday.completedTodayCount)
        assertEquals(0, fullToday.pendingTodayCount)
        assertEquals(1, fullToday.overdueCount)
        assertEquals(100, fullToday.todayCompletionPercent)

        // Mixed day: 1 pending today + 1 same-day Late (still pending today!) + 1 completed today = 3 scheduled, 33%
        val mixed = engine.classifyAll(
            listOf(
                occurrence("ov-prev", dueDate = today.minusDays(1), dueTime = LocalTime.of(10, 0)),
                occurrence("late-today", dueDate = today, dueTime = LocalTime.of(11, 0)), // same-day Late -> TODAY
                occurrence("t-pend", dueDate = today, dueTime = LocalTime.of(18, 0)),
                occurrence("t-done", dueDate = today, dueTime = LocalTime.of(9, 0), status = OccurrenceStatus.COMPLETED_ON_TIME, completedAtEpochMs = doneTodayMs),
            ),
            now,
        )
        assertEquals(3, mixed.scheduledTodayCount)
        assertEquals(1, mixed.completedTodayCount)
        assertEquals(2, mixed.pendingTodayCount)
        assertEquals(1, mixed.overdueCount)
        assertEquals(33, mixed.todayCompletionPercent)
    }

    private fun occurrence(
        id: String,
        dueDate: LocalDate,
        startTime: LocalTime? = null,
        endTime: LocalTime? = null,
        dueTime: LocalTime? = null,
        status: OccurrenceStatus = OccurrenceStatus.PENDING,
        isArchived: Boolean = false,
        wasEverOverdue: Boolean = false,
        completedAtEpochMs: Long? = null,
    ) = TaskOccurrence(
        id = id,
        seriesId = null,
        occurrenceDateLocal = null,
        title = "Task $id",
        priority = EisenhowerPriority.IMPORTANT_URGENT,
        dueDateLocal = dueDate,
        startTimeLocal = startTime,
        endTimeLocal = endTime,
        dueTimeLocal = dueTime,
        status = status,
        isArchived = isArchived,
        wasEverOverdue = wasEverOverdue,
        completedAtEpochMs = completedAtEpochMs,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 1000L,
    )
}
