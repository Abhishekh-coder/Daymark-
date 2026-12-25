package com.daymark.app.domain.engine

import com.daymark.app.core.datetime.AppClockTicker
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadlineCountdownFormatterTest {

    private var nowZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))

    private val timeProvider = object : DaymarkTimeProvider {
        override fun currentZoneId(): ZoneId = nowZoned.zone
        override fun nowInstantEpochMs(): Long = nowZoned.toInstant().toEpochMilli()
        override fun nowZoned(): ZonedDateTime = nowZoned
        override fun todayLocal(): LocalDate = nowZoned.toLocalDate()
    }

    private val classificationEngine = TaskClassificationEngine(timeProvider)
    private val formatter = DeadlineCountdownFormatter(classificationEngine)

    @Test
    fun `future timed deadlines format hours minutes days and sub-minute cleanly`() {
        val occ2h35m = occurrence(dueDate = LocalDate.of(2026, 12, 20), dueTime = LocalTime.of(12, 35))
        assertEquals(DeadlineCountdown.Remaining("2h 35m remaining"), formatter.formatForOccurrence(occ2h35m, nowZoned))

        val occ1d4h = occurrence(dueDate = LocalDate.of(2026, 12, 21), dueTime = LocalTime.of(14, 0))
        assertEquals(DeadlineCountdown.Remaining("1d 4h remaining"), formatter.formatForOccurrence(occ1d4h, nowZoned))

        val occ45s = occurrence(dueDate = LocalDate.of(2026, 12, 20), dueTime = LocalTime.of(10, 0, 45))
        assertEquals(DeadlineCountdown.Remaining("< 1m remaining"), formatter.formatForOccurrence(occ45s, nowZoned))

        val occ2hExact = occurrence(dueDate = LocalDate.of(2026, 12, 20), dueTime = LocalTime.of(12, 0))
        assertEquals(DeadlineCountdown.Remaining("2h remaining"), formatter.formatForOccurrence(occ2hExact, nowZoned))
    }

    @Test
    fun `same-day late and post-midnight overdue deadlines format distinctly`() {
        val occBlockExact = occurrence(
            dueDate = LocalDate.of(2026, 12, 20),
            startTime = LocalTime.of(6, 0),
            endTime = LocalTime.of(10, 0),
        )
        assertEquals(DeadlineCountdown.Late("Late by < 1m"), formatter.formatForOccurrence(occBlockExact, nowZoned))

        val occLate3h20m = occurrence(dueDate = LocalDate.of(2026, 12, 20), dueTime = LocalTime.of(6, 40))
        assertEquals(DeadlineCountdown.Late("Late by 3h 20m"), formatter.formatForOccurrence(occLate3h20m, nowZoned))

        val occOverdueYesterday = occurrence(dueDate = LocalDate.of(2026, 12, 19), dueTime = LocalTime.of(5, 0))
        assertEquals(DeadlineCountdown.Overdue("Overdue by 10h"), formatter.formatForOccurrence(occOverdueYesterday, nowZoned))

        val occOverdue2d = occurrence(dueDate = LocalDate.of(2026, 12, 18), dueTime = LocalTime.of(5, 0))
        assertEquals(DeadlineCountdown.Overdue("Overdue by 1d 10h"), formatter.formatForOccurrence(occOverdue2d, nowZoned))
    }

    @Test
    fun `all-day tasks expire at midnight following due date`() {
        val allDayToday = occurrence(dueDate = LocalDate.of(2026, 12, 20), dueTime = null)
        // At 10:00 on Dec 20, deadline is Dec 21 00:00 -> 14h remaining
        assertEquals(DeadlineCountdown.Remaining("14h remaining"), formatter.formatForOccurrence(allDayToday, nowZoned))

        val atMidnight = ZonedDateTime.of(2026, 12, 21, 0, 0, 0, 0, ZoneId.of("UTC"))
        assertEquals(DeadlineCountdown.Overdue("Overdue by < 1m"), formatter.formatForOccurrence(allDayToday, atMidnight))

        val afterMidnight = ZonedDateTime.of(2026, 12, 21, 2, 15, 0, 0, ZoneId.of("UTC"))
        assertEquals(DeadlineCountdown.Overdue("Overdue by 2h 15m"), formatter.formatForOccurrence(allDayToday, afterMidnight))
    }

    @Test
    fun `completed archived and undated tasks show no countdown`() {
        val completedOnTime = occurrence(status = OccurrenceStatus.COMPLETED_ON_TIME)
        val completedLate = occurrence(status = OccurrenceStatus.COMPLETED_LATE)
        val archived = occurrence(isArchived = true)

        assertEquals(DeadlineCountdown.None, formatter.formatForOccurrence(completedOnTime, nowZoned))
        assertEquals(DeadlineCountdown.None, formatter.formatForOccurrence(completedLate, nowZoned))
        assertEquals(DeadlineCountdown.None, formatter.formatForOccurrence(archived, nowZoned))
        assertEquals(DeadlineCountdown.None, formatter.formatForSchedule(dueDateLocal = null, dueTimeLocal = null, now = nowZoned))
    }

    @Test
    fun `block endTime takes precedence over dueTime for same-day countdown and late transition`() {
        val occ = occurrence(
            dueDate = LocalDate.of(2026, 12, 20),
            startTime = LocalTime.of(8, 0),
            endTime = LocalTime.of(9, 0),
            dueTime = LocalTime.of(13, 0),
        )
        assertEquals(DeadlineCountdown.Late("Late by 1h"), formatter.formatForOccurrence(occ, nowZoned))
    }

    @Test
    fun `recurring occurrences use their own individual occurrence deadlines`() {
        val occ1 = occurrence(id = "r1", seriesId = "s1", dueDate = LocalDate.of(2026, 12, 20), dueTime = LocalTime.of(11, 0))
        val occ2 = occurrence(id = "r2", seriesId = "s1", dueDate = LocalDate.of(2026, 12, 21), dueTime = LocalTime.of(11, 0))

        assertEquals(DeadlineCountdown.Remaining("1h remaining"), formatter.formatForOccurrence(occ1, nowZoned))
        assertEquals(DeadlineCountdown.Remaining("1d 1h remaining"), formatter.formatForOccurrence(occ2, nowZoned))
    }

    @Test
    fun `timezone and clock changes recalculate countdown immediately`() {
        val occ = occurrence(dueDate = LocalDate.of(2026, 12, 20), dueTime = LocalTime.of(14, 0))
        val utcNow = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        assertEquals(DeadlineCountdown.Remaining("4h remaining"), formatter.formatForOccurrence(occ, utcNow))

        // Same instant expressed in IST (+05:30) is 15:30 on same day -> same-day Late (not Overdue until midnight)
        val istNow = utcNow.withZoneSameInstant(ZoneId.of("Asia/Kolkata"))
        assertEquals(DeadlineCountdown.Late("Late by 1h 30m"), formatter.formatForOccurrence(occ, istNow))
    }

    @Test
    fun `minute ticker aligns cleanly to next minute boundary`() {
        assertEquals(60_000L, AppClockTicker.delayUntilNextMinuteMs(0L))
        assertEquals(45_000L, AppClockTicker.delayUntilNextMinuteMs(15_000L))
        assertEquals(1_000L, AppClockTicker.delayUntilNextMinuteMs(59_000L))
        assertTrue(AppClockTicker.delayUntilNextMinuteMs(123_456L) in 1L..60_000L)

        val ticker = AppClockTicker()
        val before = ticker.tick.value
        ticker.emitTick()
        assertEquals(before + 1L, ticker.tick.value)
    }

    private fun occurrence(
        id: String = "o1",
        seriesId: String? = null,
        dueDate: LocalDate = LocalDate.of(2026, 12, 20),
        startTime: LocalTime? = null,
        endTime: LocalTime? = null,
        dueTime: LocalTime? = LocalTime.of(12, 0),
        status: OccurrenceStatus = OccurrenceStatus.PENDING,
        isArchived: Boolean = false,
    ): TaskOccurrence = TaskOccurrence(
        id = id,
        seriesId = seriesId,
        rootSeriesId = seriesId,
        occurrenceDateLocal = if (seriesId != null) dueDate else null,
        title = "Task $id",
        description = "",
        priority = EisenhowerPriority.IMPORTANT_URGENT,
        dueDateLocal = dueDate,
        startTimeLocal = startTime,
        endTimeLocal = endTime,
        dueTimeLocal = dueTime,
        status = status,
        isArchived = isArchived,
        createdAtEpochMs = 1_000L,
        updatedAtEpochMs = 1_000L,
    )
}
