package com.daymark.app.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

enum class OccurrenceStatus {
    PENDING,
    COMPLETED_ON_TIME,
    COMPLETED_LATE,
    MISSED,
}

enum class TaskEventType {
    CREATED,
    EDITED,
    COMPLETED_ON_TIME,
    COMPLETED_LATE,
    UNDONE,
    RESCHEDULED,
    MARKED_MISSED,
    ARCHIVED,
    RESTORED,
}

enum class ReminderScheduleState {
    UNSCHEDULED,
    SCHEDULED,
    INEXACT_FALLBACK,
    FIRED,
    CANCELLED,
    PERMISSION_BLOCKED,
    POST_FAILED,
}

data class TaskSeries(
    val id: String,
    val rootSeriesId: String = id,
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val reminderLeadTime: ReminderLeadTime,
    val isActive: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

data class RecurrenceRule(
    val id: String,
    val seriesId: String,
    val frequency: RecurrenceFrequency,
    val interval: Int = 1,
    val selectedWeekdays: Set<DayOfWeek> = emptySet(),
    val dayOfMonth: Int? = null,
    val isLastDayOfMonth: Boolean = false,
    val startDateLocal: LocalDate,
    val endDateLocal: LocalDate? = null,
    val isEnabled: Boolean = true,
    val generatedThroughDateLocal: LocalDate? = null,
    val updatedAtEpochMs: Long,
)

data class TaskOccurrence(
    val id: String,
    val seriesId: String? = null,
    val rootSeriesId: String? = seriesId,
    val occurrenceDateLocal: LocalDate? = null,
    val title: String,
    val description: String = "",
    val priority: EisenhowerPriority,
    val dueDateLocal: LocalDate,
    val startTimeLocal: LocalTime? = null,
    val endTimeLocal: LocalTime? = null,
    val dueTimeLocal: LocalTime? = null,
    val status: OccurrenceStatus = OccurrenceStatus.PENDING,
    val isArchived: Boolean = false,
    val archivedAtEpochMs: Long? = null,
    val preArchiveStatus: OccurrenceStatus? = null,
    val isDetachedFromSeries: Boolean = false,
    val wasEverOverdue: Boolean = false,
    val completedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

data class TaskEvent(
    val id: String,
    val occurrenceId: String,
    val seriesId: String? = null,
    val eventType: TaskEventType,
    val previousStateJson: String? = null,
    val newStateJson: String? = null,
    val localDateKey: LocalDate,
    val occurredAtEpochMs: Long,
)

data class Reminder(
    val id: String,
    val occurrenceId: String,
    val leadTimeType: ReminderLeadTime,
    val isEnabled: Boolean,
    val scheduledTriggerEpochMs: Long?,
    val alarmRequestCode: Int,
    val scheduleState: ReminderScheduleState,
    val updatedAtEpochMs: Long,
)

data class DailySnapshot(
    val dateLocal: LocalDate,
    val scheduledCount: Int,
    val completedOnTimeCount: Int,
    val completedLateCount: Int,
    val missedCount: Int,
    val rescheduledCount: Int,
    val pendingEndOfDayCount: Int,
    val completionRatePercent: Float,
    val computedAtEpochMs: Long,
)

data class TaskSeriesWithRuleDomain(
    val series: TaskSeries,
    val rule: RecurrenceRule,
)

data class TaskOccurrenceDetails(
    val occurrence: TaskOccurrence,
    val reminder: Reminder?,
    val seriesWithRule: TaskSeriesWithRuleDomain?,
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hapticsEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val defaultLeadTime: ReminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
    val dailyOverdueSummaryTimeLocal: LocalTime = LocalTime.of(8, 30),
    val soundAndVibrationEnabled: Boolean = true,
    val quickCompleteActionEnabled: Boolean = true,
    val profileDisplayName: String = "",
    val profilePhotoUri: String? = null,
    val dailyTaskTarget: Int = 6,
    val cloudSyncEnabled: Boolean = false,
)
