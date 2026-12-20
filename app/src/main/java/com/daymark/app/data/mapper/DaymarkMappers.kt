package com.daymark.app.data.mapper

import com.daymark.app.core.datetime.WeekdayBitmask
import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.RecurrenceRuleEntity
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.data.local.entities.TaskEventEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.local.entities.TaskOccurrenceWithDetails
import com.daymark.app.data.local.entities.TaskSeriesEntity
import com.daymark.app.data.local.entities.TaskSeriesWithRule
import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskOccurrenceDetails
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.domain.model.TaskSeriesWithRuleDomain

fun TaskSeriesEntity.toDomain(): TaskSeries = TaskSeries(
    id = id,
    rootSeriesId = rootSeriesId,
    title = title,
    description = description,
    priority = priority,
    startTimeLocal = startTimeLocal,
    endTimeLocal = endTimeLocal,
    dueTimeLocal = dueTimeLocal,
    reminderLeadTime = reminderLeadTime,
    isActive = isActive,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun TaskSeries.toEntity(): TaskSeriesEntity = TaskSeriesEntity(
    id = id,
    rootSeriesId = rootSeriesId,
    title = title,
    description = description,
    priority = priority,
    startTimeLocal = startTimeLocal,
    endTimeLocal = endTimeLocal,
    dueTimeLocal = dueTimeLocal,
    reminderLeadTime = reminderLeadTime,
    isActive = isActive,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun RecurrenceRuleEntity.toDomain(): RecurrenceRule = RecurrenceRule(
    id = id,
    seriesId = seriesId,
    frequency = frequency,
    interval = interval,
    selectedWeekdays = WeekdayBitmask.fromBitmask(weekdaysMask),
    dayOfMonth = dayOfMonth,
    isLastDayOfMonth = isLastDayOfMonth,
    startDateLocal = startDateLocal,
    endDateLocal = endDateLocal,
    isEnabled = isEnabled,
    generatedThroughDateLocal = generatedThroughDateLocal,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun RecurrenceRule.toEntity(): RecurrenceRuleEntity = RecurrenceRuleEntity(
    id = id,
    seriesId = seriesId,
    frequency = frequency,
    interval = interval,
    weekdaysMask = WeekdayBitmask.toBitmask(selectedWeekdays),
    dayOfMonth = dayOfMonth,
    isLastDayOfMonth = isLastDayOfMonth,
    startDateLocal = startDateLocal,
    endDateLocal = endDateLocal,
    isEnabled = isEnabled,
    generatedThroughDateLocal = generatedThroughDateLocal,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun TaskOccurrenceEntity.toDomain(): TaskOccurrence = TaskOccurrence(
    id = id,
    seriesId = seriesId,
    rootSeriesId = rootSeriesId,
    occurrenceDateLocal = occurrenceDateLocal,
    title = title,
    description = description,
    priority = priority,
    dueDateLocal = dueDateLocal,
    startTimeLocal = startTimeLocal,
    endTimeLocal = endTimeLocal,
    dueTimeLocal = dueTimeLocal,
    status = status,
    isArchived = isArchived,
    archivedAtEpochMs = archivedAtEpochMs,
    preArchiveStatus = preArchiveStatus,
    isDetachedFromSeries = isDetachedFromSeries,
    wasEverOverdue = wasEverOverdue,
    completedAtEpochMs = completedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun TaskOccurrence.toEntity(): TaskOccurrenceEntity = TaskOccurrenceEntity(
    id = id,
    seriesId = seriesId,
    rootSeriesId = rootSeriesId,
    occurrenceDateLocal = occurrenceDateLocal,
    title = title,
    description = description,
    priority = priority,
    dueDateLocal = dueDateLocal,
    startTimeLocal = startTimeLocal,
    endTimeLocal = endTimeLocal,
    dueTimeLocal = dueTimeLocal,
    status = status,
    isArchived = isArchived,
    archivedAtEpochMs = archivedAtEpochMs,
    preArchiveStatus = preArchiveStatus,
    isDetachedFromSeries = isDetachedFromSeries,
    wasEverOverdue = wasEverOverdue,
    completedAtEpochMs = completedAtEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun TaskEventEntity.toDomain(): TaskEvent = TaskEvent(
    id = id,
    occurrenceId = occurrenceId,
    seriesId = seriesId,
    eventType = eventType,
    previousStateJson = previousStateJson,
    newStateJson = newStateJson,
    localDateKey = localDateKey,
    occurredAtEpochMs = occurredAtEpochMs,
)

fun TaskEvent.toEntity(): TaskEventEntity = TaskEventEntity(
    id = id,
    occurrenceId = occurrenceId,
    seriesId = seriesId,
    eventType = eventType,
    previousStateJson = previousStateJson,
    newStateJson = newStateJson,
    localDateKey = localDateKey,
    occurredAtEpochMs = occurredAtEpochMs,
)

fun ReminderEntity.toDomain(): Reminder = Reminder(
    id = id,
    occurrenceId = occurrenceId,
    leadTimeType = leadTimeType,
    isEnabled = isEnabled,
    scheduledTriggerEpochMs = scheduledTriggerEpochMs,
    alarmRequestCode = alarmRequestCode,
    scheduleState = scheduleState,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun Reminder.toEntity(): ReminderEntity = ReminderEntity(
    id = id,
    occurrenceId = occurrenceId,
    leadTimeType = leadTimeType,
    isEnabled = isEnabled,
    scheduledTriggerEpochMs = scheduledTriggerEpochMs,
    alarmRequestCode = alarmRequestCode,
    scheduleState = scheduleState,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun DailySnapshotEntity.toDomain(): DailySnapshot = DailySnapshot(
    dateLocal = dateLocal,
    scheduledCount = scheduledCount,
    completedOnTimeCount = completedOnTimeCount,
    completedLateCount = completedLateCount,
    missedCount = missedCount,
    rescheduledCount = rescheduledCount,
    pendingEndOfDayCount = pendingEndOfDayCount,
    completionRatePercent = completionRatePercent,
    computedAtEpochMs = computedAtEpochMs,
)

fun DailySnapshot.toEntity(): DailySnapshotEntity = DailySnapshotEntity(
    dateLocal = dateLocal,
    scheduledCount = scheduledCount,
    completedOnTimeCount = completedOnTimeCount,
    completedLateCount = completedLateCount,
    missedCount = missedCount,
    rescheduledCount = rescheduledCount,
    pendingEndOfDayCount = pendingEndOfDayCount,
    completionRatePercent = completionRatePercent,
    computedAtEpochMs = computedAtEpochMs,
)

fun TaskSeriesWithRule.toDomainOrNull(): TaskSeriesWithRuleDomain? {
    val ruleEntity = rule ?: return null
    return TaskSeriesWithRuleDomain(
        series = series.toDomain(),
        rule = ruleEntity.toDomain(),
    )
}

fun TaskOccurrenceWithDetails.toDomain(): TaskOccurrenceDetails = TaskOccurrenceDetails(
    occurrence = occurrence.toDomain(),
    reminder = reminder?.toDomain(),
    seriesWithRule = seriesWithRule?.toDomainOrNull(),
)
