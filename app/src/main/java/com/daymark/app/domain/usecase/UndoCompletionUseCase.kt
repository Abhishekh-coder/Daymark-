package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.repository.AnalyticsRepository
import com.daymark.app.domain.repository.TaskRepository
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

class UndoCompletionUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val analyticsRepository: AnalyticsRepository,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
    private val classificationEngine: TaskClassificationEngine = TaskClassificationEngine(timeProvider),
) {
    suspend operator fun invoke(occurrenceId: String): Boolean {
        val affectedDates = mutableSetOf<LocalDate>()
        val undone = taskRepository.runInTransaction {
            val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return@runInTransaction false
            val occurrence = details.occurrence
            if (occurrence.status != OccurrenceStatus.COMPLETED_ON_TIME &&
                occurrence.status != OccurrenceStatus.COMPLETED_LATE
            ) {
                return@runInTransaction false
            }

            val events = analyticsRepository.getEventsForOccurrence(occurrenceId)
            val lastCompletionEvent = events.firstOrNull {
                it.eventType == TaskEventType.COMPLETED_ON_TIME || it.eventType == TaskEventType.COMPLETED_LATE
            }
            val snapshot = CompletionPreStateSnapshot.decode(lastCompletionEvent?.previousStateJson)

            val nowZoned = timeProvider.nowZoned()
            val nowEpoch = timeProvider.nowInstantEpochMs()

            // Recalculate restored state according to original dueDateLocal and current local time
            val isNowOverdue = !occurrence.isArchived &&
                classificationEngine.isOverdueSchedule(occurrence.dueDateLocal, nowZoned)
            val restoredStatus = if (isNowOverdue) {
                OccurrenceStatus.MISSED
            } else {
                OccurrenceStatus.PENDING
            }
            val restoredWasEverOverdue = (snapshot?.wasEverOverdue ?: false) || isNowOverdue
            val restoredCompletedAt = snapshot?.completedAtEpochMs

            val restoredReminder = details.reminder?.let { rem ->
                val targetState = if (rem.isEnabled) {
                    snapshot?.toReminderState() ?: ReminderScheduleState.UNSCHEDULED
                } else {
                    ReminderScheduleState.UNSCHEDULED
                }
                rem.copy(
                    scheduleState = targetState,
                    scheduledTriggerEpochMs = snapshot?.reminderTriggerEpochMs,
                    updatedAtEpochMs = nowEpoch,
                )
            }

            val restoredOccurrence = occurrence.copy(
                status = restoredStatus,
                wasEverOverdue = restoredWasEverOverdue,
                completedAtEpochMs = restoredCompletedAt,
                updatedAtEpochMs = nowEpoch,
            )

            val undoEvent = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = occurrence.id,
                seriesId = occurrence.seriesId,
                eventType = TaskEventType.UNDONE,
                previousStateJson = occurrence.status.name,
                newStateJson = restoredStatus.name,
                localDateKey = nowZoned.toLocalDate(),
                occurredAtEpochMs = nowEpoch,
            )

            taskRepository.updateOccurrenceWithEvent(
                occurrence = restoredOccurrence,
                reminder = restoredReminder,
                event = undoEvent,
            )
            affectedDates.add(occurrence.dueDateLocal)
            occurrence.completedAtEpochMs?.let { epoch ->
                affectedDates.add(Instant.ofEpochMilli(epoch).atZone(nowZoned.zone).toLocalDate())
            }
            true
        }
        if (undone) {
            reconcileRemindersUseCase.syncOccurrenceReminder(occurrenceId)
            reconcileStrictTrackingUseCase.refreshSnapshotsForDates(affectedDates)
        }
        return undone
    }
}
