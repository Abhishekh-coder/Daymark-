package com.daymark.app.domain.engine

import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ProgressEngineTest {

    private val zone = ZoneId.of("UTC")
    // Thursday, Dec 10, 2026 at 14:00
    private val now = ZonedDateTime.of(2026, 12, 10, 14, 0, 0, 0, zone)
    private val today = now.toLocalDate()
    private val timeProvider = FakeDaymarkTimeProvider(now)
    private val classificationEngine = TaskClassificationEngine(timeProvider)
    private val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
    private val progressEngine = ProgressEngine(trackingEngine, timeProvider)

    @Test
    fun `excludes future recurring occurrences and prior-day overdue late completions from Today percentage`() {
        val yesterday = today.minusDays(1)
        val tomorrow = today.plusDays(1)

        val todayOnTime = TaskOccurrence(
            id = "t1",
            title = "Today Done",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = today,
            dueTimeLocal = LocalTime.of(16, 0),
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = now.minusHours(1).toInstant().toEpochMilli(),
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 2_000L,
        )
        val todayPending = TaskOccurrence(
            id = "t2",
            title = "Today Pending",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = today,
            dueTimeLocal = LocalTime.of(18, 0),
            status = OccurrenceStatus.PENDING,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val priorDayOverdueCompletedToday = TaskOccurrence(
            id = "past-late",
            title = "Yesterday Overdue Finished Today",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = yesterday,
            dueTimeLocal = LocalTime.of(9, 0),
            status = OccurrenceStatus.COMPLETED_LATE,
            wasEverOverdue = true,
            completedAtEpochMs = now.minusMinutes(10).toInstant().toEpochMilli(),
            createdAtEpochMs = 500L,
            updatedAtEpochMs = 2_500L,
        )
        val futureRecurringSlot = TaskOccurrence(
            id = "future-series",
            seriesId = "series-1",
            rootSeriesId = "series-1",
            occurrenceDateLocal = tomorrow,
            title = "Tomorrow Recurring",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = tomorrow,
            dueTimeLocal = LocalTime.of(9, 0),
            status = OccurrenceStatus.PENDING,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )

        val persistedSnapshots = listOf(
            DailySnapshot(
                dateLocal = today.minusDays(3), // Mon Dec 7 (same calendar week)
                scheduledCount = 4,
                completedOnTimeCount = 3,
                completedLateCount = 0,
                missedCount = 1,
                rescheduledCount = 0,
                pendingEndOfDayCount = 0,
                completionRatePercent = 75f,
                computedAtEpochMs = 1_000L,
            ),
            DailySnapshot(
                dateLocal = yesterday, // Wed Dec 9
                scheduledCount = 2,
                completedOnTimeCount = 1,
                completedLateCount = 1,
                missedCount = 0,
                rescheduledCount = 0,
                pendingEndOfDayCount = 0,
                completionRatePercent = 100f,
                computedAtEpochMs = 2_000L,
            ),
            DailySnapshot(
                dateLocal = LocalDate.of(2026, 12, 1), // Same month, earlier week
                scheduledCount = 2,
                completedOnTimeCount = 2,
                completedLateCount = 0,
                missedCount = 0,
                rescheduledCount = 0,
                pendingEndOfDayCount = 0,
                completionRatePercent = 100f,
                computedAtEpochMs = 500L,
            ),
        )

        val report = progressEngine.computeProgressSummary(
            occurrencesIncludingArchived = listOf(
                todayOnTime,
                todayPending,
                priorDayOverdueCompletedToday,
                futureRecurringSlot,
            ),
            allEvents = emptyList(),
            persistedSnapshots = persistedSnapshots,
            dailyTaskTarget = 6,
            nowZoned = now,
        )

        // Today: 1 completed / 2 scheduled = 50% (excludes priorDayOverdueCompletedToday & futureRecurringSlot)
        assertEquals(2, report.todayScheduledCount)
        assertEquals(1, report.todayCompletedCount)
        assertEquals(1, report.todayPendingCount)
        assertEquals(0, report.todayMissedCount)
        assertEquals(50, report.todayCompletionPercent)
        assertEquals(1, report.priorDayOverdueCompletedTodayCount)

        // Rolling 7 days: Dec 7 (3/4) + Dec 9 (2/2) + Dec 10 (1/2) = 6/8 = 75%
        assertEquals(7, report.sevenDayBars.size)
        assertTrue(report.sevenDayBars.last().isToday)
        assertFalse(report.sevenDayBars.first().hasTasks) // Dec 4 has 0 tasks
        assertEquals(0f, report.sevenDayBars.first().barFraction, 0.001f)
        assertEquals(75, report.sevenDayAveragePercent)

        // This Week (Mon Dec 7 .. Thu Dec 10): 6 / 8 = 75%
        assertEquals(6, report.weekCompletedCount)
        assertEquals(8, report.weekScheduledCount)
        assertEquals(75, report.weekCompletionPercent)

        // December (Dec 1 .. Dec 10): 8 / 10 = 80%
        assertEquals("DECEMBER", report.monthLabel)
        assertEquals(8, report.monthCompletedCount)
        assertEquals(10, report.monthScheduledCount)
        assertEquals(80, report.monthCompletionPercent)
    }

    @Test
    fun `empty database yields zero metrics cleanly without division errors`() {
        val report = progressEngine.computeProgressSummary(
            occurrencesIncludingArchived = emptyList(),
            allEvents = emptyList(),
            persistedSnapshots = emptyList(),
            dailyTaskTarget = 6,
            nowZoned = now,
        )

        assertEquals(0, report.todayScheduledCount)
        assertEquals(0, report.todayCompletionPercent)
        assertEquals(0, report.sevenDayAveragePercent)
        assertEquals(0, report.weekScheduledCount)
        assertEquals(0, report.weekCompletionPercent)
        assertEquals(0, report.monthScheduledCount)
        assertEquals(0, report.monthCompletionPercent)
        assertEquals(7, report.sevenDayBars.size)
        assertTrue(report.sevenDayBars.none { it.hasTasks })
    }
}
