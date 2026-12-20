package com.daymark.app.data.mapper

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
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class DaymarkMappersTest {

    @Test
    fun `series and recurrence rule map losslessly with multi-weekdays and last-day flag`() {
        val series = TaskSeries(
            id = "s1",
            title = "Standup prep",
            description = "Notes",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            startTimeLocal = LocalTime.of(9, 0),
            endTimeLocal = LocalTime.of(9, 30),
            dueTimeLocal = LocalTime.of(9, 30),
            reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            isActive = true,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 2000L,
        )
        assertEquals(series, series.toEntity().toDomain())

        val rule = RecurrenceRule(
            id = "r1",
            seriesId = "s1",
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 2,
            selectedWeekdays = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
            dayOfMonth = 31,
            isLastDayOfMonth = true,
            startDateLocal = LocalDate.of(2026, 12, 1),
            endDateLocal = LocalDate.of(2027, 12, 31),
            isEnabled = true,
            generatedThroughDateLocal = LocalDate.of(2026, 12, 24),
            updatedAtEpochMs = 3000L,
        )
        assertEquals(rule, rule.toEntity().toDomain())
    }

    @Test
    fun `occurrence event reminder and snapshot map losslessly`() {
        val occurrence = TaskOccurrence(
            id = "o1",
            seriesId = "s1",
            occurrenceDateLocal = LocalDate.of(2026, 12, 10),
            title = "Pay rent",
            description = "Bank transfer",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 10),
            startTimeLocal = null,
            endTimeLocal = null,
            dueTimeLocal = LocalTime.of(17, 0),
            status = OccurrenceStatus.PENDING,
            isArchived = false,
            archivedAtEpochMs = null,
            preArchiveStatus = null,
            isDetachedFromSeries = false,
            wasEverOverdue = false,
            completedAtEpochMs = null,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
        )
        assertEquals(occurrence, occurrence.toEntity().toDomain())

        val event = TaskEvent(
            id = "e1",
            occurrenceId = "o1",
            seriesId = "s1",
            eventType = TaskEventType.CREATED,
            previousStateJson = null,
            newStateJson = "{\"status\":\"PENDING\"}",
            localDateKey = LocalDate.of(2026, 12, 10),
            occurredAtEpochMs = 1000L,
        )
        assertEquals(event, event.toEntity().toDomain())

        val reminder = Reminder(
            id = "rem1",
            occurrenceId = "o1",
            leadTimeType = ReminderLeadTime.THIRTY_MINUTES,
            isEnabled = true,
            scheduledTriggerEpochMs = 50000L,
            alarmRequestCode = 101,
            scheduleState = ReminderScheduleState.SCHEDULED,
            updatedAtEpochMs = 1000L,
        )
        assertEquals(reminder, reminder.toEntity().toDomain())

        val snapshot = DailySnapshot(
            dateLocal = LocalDate.of(2026, 12, 10),
            scheduledCount = 6,
            completedOnTimeCount = 2,
            completedLateCount = 0,
            missedCount = 1,
            rescheduledCount = 1,
            pendingEndOfDayCount = 4,
            completionRatePercent = 33.3f,
            computedAtEpochMs = 9999L,
        )
        assertEquals(snapshot, snapshot.toEntity().toDomain())
    }
}
