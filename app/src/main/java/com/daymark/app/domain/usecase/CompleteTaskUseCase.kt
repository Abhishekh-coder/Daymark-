package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.repository.TaskRepository
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

class CompleteTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val classificationEngine: TaskClassificationEngine,
    private val generateHorizonOccurrencesUseCase: GenerateHorizonOccurrencesUseCase,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(occurrenceId: String): Boolean {
        var completedSeriesId: String? = null
        var affectedDueDate: LocalDate? = null
        val changed = taskRepository.runInTransaction {
            val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return@runInTransaction false
            val occurrence = details.occurrence
            if (occurrence.isArchived ||
                occurrence.status == OccurrenceStatus.COMPLETED_ON_TIME ||
                occurrence.status == OccurrenceStatus.COMPLETED_LATE
            ) {
                return@runInTransaction false
            }

            val nowZoned = timeProvider.nowZoned()
            val nowEpoch = timeProvider.nowInstantEpochMs()

            // Completion is judged against the active schedule:
            // - Overdue (MISSED or past local calendar date) => COMPLETED_LATE + preserves wasEverOverdue
            // - Same-day Late (past block endTimeLocal / dueTimeLocal) => COMPLETED_LATE
            val isOverdue = occurrence.status == OccurrenceStatus.MISSED ||
                classificationEngine.isOverdueSchedule(occurrence.dueDateLocal, nowZoned)
            val isLate = isOverdue || classificationEngine.isLate(occurrence, nowZoned)

            val completedStatus = if (isLate) {
                OccurrenceStatus.COMPLETED_LATE
            } else {
                OccurrenceStatus.COMPLETED_ON_TIME
            }
            val eventType = if (isLate) {
                TaskEventType.COMPLETED_LATE
            } else {
                TaskEventType.COMPLETED_ON_TIME
            }

            val preStatePayload = CompletionPreStateSnapshot.encode(
                status = occurrence.status,
                wasEverOverdue = occurrence.wasEverOverdue,
                completedAtEpochMs = occurrence.completedAtEpochMs,
                reminderState = details.reminder?.scheduleState,
                reminderTriggerEpochMs = details.reminder?.scheduledTriggerEpochMs,
            )

            val updatedOccurrence = occurrence.copy(
                status = completedStatus,
                wasEverOverdue = occurrence.wasEverOverdue || isOverdue,
                completedAtEpochMs = nowEpoch,
                updatedAtEpochMs = nowEpoch,
            )
            val updatedReminder = details.reminder?.copy(
                scheduleState = ReminderScheduleState.CANCELLED,
                scheduledTriggerEpochMs = null,
                updatedAtEpochMs = nowEpoch,
            )
            val event = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = occurrence.id,
                seriesId = occurrence.seriesId,
                eventType = eventType,
                previousStateJson = preStatePayload,
                newStateJson = completedStatus.name,
                localDateKey = nowZoned.toLocalDate(),
                occurredAtEpochMs = nowEpoch,
            )

            taskRepository.updateOccurrenceWithEvent(
                occurrence = updatedOccurrence,
                reminder = updatedReminder,
                event = event,
            )
            completedSeriesId = occurrence.seriesId
            affectedDueDate = occurrence.dueDateLocal
            true
        }
        if (!changed) return false

        reconcileRemindersUseCase.syncOccurrenceReminder(occurrenceId)

        // Completing one occurrence never completes the series; idempotently ensure horizon remains populated
        completedSeriesId?.let { seriesId ->
            val inserted = generateHorizonOccurrencesUseCase.ensureHorizonForSeries(seriesId)
            if (inserted > 0) {
                reconcileRemindersUseCase.syncSeriesReminders(seriesId)
            }
        }
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(setOfNotNull(affectedDueDate))

        return true
    }
}
