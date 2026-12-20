package com.daymark.app.domain.engine

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskOccurrence
import java.time.LocalTime
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure Kotlin reminder trigger calculator anchored to local wall-clock intent and ZoneId.
 */
@Singleton
class ReminderTriggerCalculator @Inject constructor(
    private val timeProvider: DaymarkTimeProvider,
) {

    /**
     * Computes the trigger instant in UTC epoch milliseconds for [occurrence] and [reminder],
     * or returns `null` when ineligible (disabled, archived, non-pending, missing required due time,
     * or trigger already expired at/before [nowZoned]).
     */
    fun computeTriggerEpochMs(
        occurrence: TaskOccurrence,
        reminder: Reminder,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
    ): Long? {
        if (!reminder.isEnabled || reminder.leadTimeType == ReminderLeadTime.NONE) return null
        if (occurrence.isArchived || occurrence.status != OccurrenceStatus.PENDING) return null

        val zone = nowZoned.zone
        val triggerZoned: ZonedDateTime = when (reminder.leadTimeType) {
            ReminderLeadTime.NONE -> return null
            ReminderLeadTime.MORNING_OF -> ZonedDateTime.of(
                occurrence.dueDateLocal,
                MORNING_OF_TIME,
                zone,
            )
            ReminderLeadTime.AT_DUE_TIME,
            ReminderLeadTime.FIFTEEN_MINUTES,
            ReminderLeadTime.THIRTY_MINUTES,
            ReminderLeadTime.ONE_HOUR,
            -> {
                val dueTime = occurrence.dueTimeLocal ?: return null
                val leadMinutes = reminder.leadTimeType.minutesBefore ?: 0L
                ZonedDateTime.of(occurrence.dueDateLocal, dueTime, zone).minusMinutes(leadMinutes)
            }
        }

        val triggerEpochMs = triggerZoned.toInstant().toEpochMilli()
        val nowEpochMs = nowZoned.toInstant().toEpochMilli()
        return if (triggerEpochMs > nowEpochMs) triggerEpochMs else null
    }

    fun computeNextOverdueSummaryTriggerEpochMs(
        summaryTimeLocal: LocalTime,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
    ): Long {
        val todayCandidate = ZonedDateTime.of(nowZoned.toLocalDate(), summaryTimeLocal, nowZoned.zone)
        val next = if (todayCandidate.isAfter(nowZoned)) todayCandidate else todayCandidate.plusDays(1)
        return next.toInstant().toEpochMilli()
    }

    companion object {
        val MORNING_OF_TIME: LocalTime = LocalTime.of(8, 30)
    }
}
