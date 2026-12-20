package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.repository.TaskRepository
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject

data class UpdateTaskInput(
    val occurrenceId: String,
    val title: String,
    val description: String,
    val priority: EisenhowerPriority,
    val dueDateLocal: LocalDate,
    val startTimeLocal: LocalTime?,
    val endTimeLocal: LocalTime?,
    val dueTimeLocal: LocalTime?,
    val reminderEnabled: Boolean,
    val reminderLeadTime: ReminderLeadTime,
)

sealed interface UpdateTaskResult {
    data object Success : UpdateTaskResult
    data class ValidationError(val message: String) : UpdateTaskResult
    data object NotFound : UpdateTaskResult
}

class UpdateTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val classificationEngine: TaskClassificationEngine,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(input: UpdateTaskInput): UpdateTaskResult {
        val trimmedTitle = input.title.trim()
        if (trimmedTitle.isEmpty()) {
            return UpdateTaskResult.ValidationError("Task title is required")
        }

        val details = taskRepository.getOccurrenceDetails(input.occurrenceId)
            ?: return UpdateTaskResult.NotFound

        val existing = details.occurrence
        val nowEpoch = timeProvider.nowInstantEpochMs()
        val nowZoned = timeProvider.nowZoned()

        val scheduleChanged = existing.dueDateLocal != input.dueDateLocal ||
            existing.dueTimeLocal != input.dueTimeLocal

        val newStatus = if (scheduleChanged && existing.status == OccurrenceStatus.MISSED) {
            val revisedExpired = classificationEngine.isScheduleExpired(
                dueDateLocal = input.dueDateLocal,
                dueTimeLocal = input.dueTimeLocal,
                now = nowZoned,
            )
            if (!revisedExpired) OccurrenceStatus.PENDING else OccurrenceStatus.MISSED
        } else {
            existing.status
        }

        val updated = existing.copy(
            title = trimmedTitle,
            description = input.description.trim(),
            priority = input.priority,
            dueDateLocal = input.dueDateLocal,
            startTimeLocal = input.startTimeLocal,
            endTimeLocal = input.endTimeLocal,
            dueTimeLocal = input.dueTimeLocal,
            status = newStatus,
            isDetachedFromSeries = existing.seriesId != null || existing.isDetachedFromSeries,
            updatedAtEpochMs = nowEpoch,
        )

        val updatedReminder = when {
            input.reminderEnabled && input.reminderLeadTime != ReminderLeadTime.NONE -> {
                (details.reminder ?: Reminder(
                    id = UUID.randomUUID().toString(),
                    occurrenceId = existing.id,
                    leadTimeType = input.reminderLeadTime,
                    isEnabled = true,
                    scheduledTriggerEpochMs = null,
                    alarmRequestCode = AlarmRequestCode.forOccurrence(existing.id),
                    scheduleState = ReminderScheduleState.UNSCHEDULED,
                    updatedAtEpochMs = nowEpoch,
                )).copy(
                    leadTimeType = input.reminderLeadTime,
                    isEnabled = true,
                    scheduledTriggerEpochMs = null,
                    scheduleState = ReminderScheduleState.UNSCHEDULED,
                    updatedAtEpochMs = nowEpoch,
                )
            }
            details.reminder != null -> details.reminder.copy(
                leadTimeType = ReminderLeadTime.NONE,
                isEnabled = false,
                scheduledTriggerEpochMs = null,
                scheduleState = ReminderScheduleState.UNSCHEDULED,
                updatedAtEpochMs = nowEpoch,
            )
            else -> null
        }

        val event = TaskEvent(
            id = UUID.randomUUID().toString(),
            occurrenceId = existing.id,
            seriesId = existing.seriesId,
            eventType = if (scheduleChanged) TaskEventType.RESCHEDULED else TaskEventType.EDITED,
            previousStateJson = "${existing.dueDateLocal}|${existing.dueTimeLocal}|${existing.title}",
            newStateJson = "${updated.dueDateLocal}|${updated.dueTimeLocal}|${updated.title}",
            localDateKey = nowZoned.toLocalDate(),
            occurredAtEpochMs = nowEpoch,
        )

        taskRepository.updateOccurrenceWithEvent(
            occurrence = updated,
            reminder = updatedReminder,
            event = event,
        )
        reconcileRemindersUseCase.syncOccurrenceReminder(existing.id)
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(setOf(existing.dueDateLocal, updated.dueDateLocal))
        return UpdateTaskResult.Success
    }
}
