package com.daymark.app.domain.engine

import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTriggerCalculatorTest {

    private val utc = ZoneId.of("UTC")
    private val ny = ZoneId.of("America/New_York")
    private val timeProvider = FakeDaymarkTimeProvider(ZonedDateTime.of(2026, 12, 10, 7, 0, 0, 0, utc))
    private val calculator = ReminderTriggerCalculator(timeProvider)

    @Test
    fun `computes accurate future triggers across all supported lead times`() {
        val now = ZonedDateTime.of(2026, 12, 10, 7, 0, 0, 0, utc)
        val occ = occurrence(dueDate = LocalDate.of(2026, 12, 10), dueTime = LocalTime.of(14, 0))

        assertNull(calculator.computeTriggerEpochMs(occ, reminder(ReminderLeadTime.NONE), now))
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 14, 0, 0, 0, utc).toInstant().toEpochMilli(),
            calculator.computeTriggerEpochMs(occ, reminder(ReminderLeadTime.AT_DUE_TIME), now),
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 13, 45, 0, 0, utc).toInstant().toEpochMilli(),
            calculator.computeTriggerEpochMs(occ, reminder(ReminderLeadTime.FIFTEEN_MINUTES), now),
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 13, 30, 0, 0, utc).toInstant().toEpochMilli(),
            calculator.computeTriggerEpochMs(occ, reminder(ReminderLeadTime.THIRTY_MINUTES), now),
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 13, 0, 0, 0, utc).toInstant().toEpochMilli(),
            calculator.computeTriggerEpochMs(occ, reminder(ReminderLeadTime.ONE_HOUR), now),
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 8, 30, 0, 0, utc).toInstant().toEpochMilli(),
            calculator.computeTriggerEpochMs(occ, reminder(ReminderLeadTime.MORNING_OF), now),
        )
    }

    @Test
    fun `expired archived completed and invalid all-day triggers return null`() {
        val now = ZonedDateTime.of(2026, 12, 10, 13, 45, 0, 0, utc)
        val dueAt14 = occurrence(dueDate = LocalDate.of(2026, 12, 10), dueTime = LocalTime.of(14, 0))
        // Exactly at trigger instant (13:45) is not strictly future -> null
        assertNull(calculator.computeTriggerEpochMs(dueAt14, reminder(ReminderLeadTime.FIFTEEN_MINUTES), now))

        val futureOcc = occurrence(dueDate = LocalDate.of(2026, 12, 11), dueTime = LocalTime.of(14, 0))
        assertNull(calculator.computeTriggerEpochMs(futureOcc.copy(isArchived = true), reminder(ReminderLeadTime.FIFTEEN_MINUTES), now))
        assertNull(calculator.computeTriggerEpochMs(futureOcc.copy(status = OccurrenceStatus.COMPLETED_ON_TIME), reminder(ReminderLeadTime.FIFTEEN_MINUTES), now))
        assertNull(calculator.computeTriggerEpochMs(futureOcc, reminder(ReminderLeadTime.FIFTEEN_MINUTES, enabled = false), now))

        val allDay = occurrence(dueDate = LocalDate.of(2026, 12, 11), dueTime = null)
        assertNull(calculator.computeTriggerEpochMs(allDay, reminder(ReminderLeadTime.AT_DUE_TIME), now))
        assertEquals(
            ZonedDateTime.of(2026, 12, 11, 8, 30, 0, 0, utc).toInstant().toEpochMilli(),
            calculator.computeTriggerEpochMs(allDay, reminder(ReminderLeadTime.MORNING_OF), now),
        )
    }

    @Test
    fun `timezone shifts and DST transitions preserve intended local wall clock`() {
        // US Spring Forward day: 2026-03-08 02:30 springs forward to 03:30 EDT; due at 03:30 EDT with 30-min lead
        val nowDst = ZonedDateTime.of(2026, 3, 8, 1, 0, 0, 0, ny)
        val springOcc = occurrence(dueDate = LocalDate.of(2026, 3, 8), dueTime = LocalTime.of(3, 30))
        val triggerMs = calculator.computeTriggerEpochMs(springOcc, reminder(ReminderLeadTime.THIRTY_MINUTES), nowDst)
        assertEquals(
            ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, ny).minusMinutes(30).toInstant().toEpochMilli(),
            triggerMs,
        )

        // Overdue summary selects today if in future, tomorrow if already past
        val morningNow = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, ny)
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 8, 30, 0, 0, ny).toInstant().toEpochMilli(),
            calculator.computeNextOverdueSummaryTriggerEpochMs(LocalTime.of(8, 30), morningNow),
        )
        val laterNow = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, ny)
        assertEquals(
            ZonedDateTime.of(2026, 12, 11, 8, 30, 0, 0, ny).toInstant().toEpochMilli(),
            calculator.computeNextOverdueSummaryTriggerEpochMs(LocalTime.of(8, 30), laterNow),
        )
    }

    @Test
    fun `AlarmRequestCode produces stable positive non-reserved codes`() {
        val code1 = AlarmRequestCode.forOccurrence("occ-alpha")
        val code2 = AlarmRequestCode.forOccurrence("occ-alpha")
        val codeOther = AlarmRequestCode.forOccurrence("occ-beta")
        assertEquals(code1, code2)
        assertNotEquals(code1, codeOther)
        assertTrue(code1 > 10)
        assertNotEquals(AlarmRequestCode.OVERDUE_SUMMARY_REQUEST_CODE, code1)
    }

    private fun occurrence(
        dueDate: LocalDate,
        dueTime: LocalTime?,
    ) = TaskOccurrence(
        id = "occ-1",
        title = "Task",
        priority = EisenhowerPriority.IMPORTANT_URGENT,
        dueDateLocal = dueDate,
        dueTimeLocal = dueTime,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 1000L,
    )

    private fun reminder(
        leadTime: ReminderLeadTime,
        enabled: Boolean = true,
    ) = Reminder(
        id = "rem-1",
        occurrenceId = "occ-1",
        leadTimeType = leadTime,
        isEnabled = enabled,
        scheduledTriggerEpochMs = null,
        alarmRequestCode = AlarmRequestCode.forOccurrence("occ-1"),
        scheduleState = ReminderScheduleState.UNSCHEDULED,
        updatedAtEpochMs = 1000L,
    )
}
