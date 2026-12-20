package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.repository.TaskRepository
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject

class RescheduleTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val classificationEngine: TaskClassificationEngine,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(
        occurrenceId: String,
        newDueDateLocal: LocalDate,
        newDueTimeLocal: LocalTime?,
    ): Boolean {
        val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return false
        val occurrence = details.occurrence
        val nowZoned = timeProvider.nowZoned()
        val nowEpoch = timeProvider.nowInstantEpochMs()

        val revisedCandidate = occurrence.copy(
            dueDateLocal = newDueDateLocal,
            dueTimeLocal = newDueTimeLocal,
        )
        val revisedExpired = classificationEngine.isExpired(revisedCandidate, nowZoned)

        // Completion after rescheduling is judged against the revised deadline;
        // prior MARKED_MISSED and RESCHEDULED events remain preserved in TaskEvent history.
        val revisedStatus = if (!revisedExpired) OccurrenceStatus.PENDING else OccurrenceStatus.MISSED

        val updatedOccurrence = revisedCandidate.copy(
            status = revisedStatus,
            completedAtEpochMs = null,
            updatedAtEpochMs = nowEpoch,
        )

        val updatedReminder = details.reminder?.let { rem ->
            if (rem.isEnabled) {
                rem.copy(
                    scheduleState = ReminderScheduleState.UNSCHEDULED,
                    scheduledTriggerEpochMs = null,
                    updatedAtEpochMs = nowEpoch,
                )
            } else {
                rem
            }
        }

        val event = TaskEvent(
            id = UUID.randomUUID().toString(),
            occurrenceId = occurrence.id,
            seriesId = occurrence.seriesId,
            eventType = TaskEventType.RESCHEDULED,
            previousStateJson = "${occurrence.dueDateLocal}|${occurrence.dueTimeLocal}|${occurrence.status.name}",
            newStateJson = "$newDueDateLocal|$newDueTimeLocal|${revisedStatus.name}",
            localDateKey = nowZoned.toLocalDate(),
            occurredAtEpochMs = nowEpoch,
        )

        taskRepository.updateOccurrenceWithEvent(
            occurrence = updatedOccurrence,
            reminder = updatedReminder,
            event = event,
        )
        reconcileRemindersUseCase.syncOccurrenceReminder(occurrence.id)
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(setOf(occurrence.dueDateLocal, newDueDateLocal))
        return true
    }
}
