package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.repository.AnalyticsRepository
import com.daymark.app.domain.repository.RecurrenceRepository
import com.daymark.app.domain.repository.ReminderRepository
import com.daymark.app.domain.repository.TaskRepository
import java.util.UUID
import javax.inject.Inject

class ArchiveTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val analyticsRepository: AnalyticsRepository,
    private val classificationEngine: TaskClassificationEngine,
    private val trackingEngine: TrackingEngine,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(occurrenceId: String): Boolean {
        val occurrence = taskRepository.getOccurrenceById(occurrenceId) ?: return false
        if (occurrence.isArchived) return false

        val nowEpoch = timeProvider.nowInstantEpochMs()
        val nowZoned = timeProvider.nowZoned()
        val nowLocalDate = nowZoned.toLocalDate()

        val eventsToInsert = mutableListOf<TaskEvent>()
        var targetStatus = occurrence.status
        var targetWasEverOverdue = occurrence.wasEverOverdue

        if (occurrence.status == OccurrenceStatus.PENDING &&
            classificationEngine.isExpired(occurrence, nowZoned)
        ) {
            val occEvents = analyticsRepository.getEventsForOccurrence(occurrence.id)
            val transition = trackingEngine.createMissedTransitionIfUnrecorded(
                occurrence = occurrence,
                occurrenceEvents = occEvents,
                nowZoned = nowZoned,
                nowEpochMs = nowEpoch,
            )
            targetStatus = transition.updatedOccurrence.status
            targetWasEverOverdue = transition.updatedOccurrence.wasEverOverdue
            transition.missedEvent?.let { eventsToInsert.add(it) }
        }

        eventsToInsert.add(
            TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = occurrence.id,
                seriesId = occurrence.seriesId,
                eventType = TaskEventType.ARCHIVED,
                previousStateJson = targetStatus.name,
                newStateJson = "ARCHIVED",
                localDateKey = nowLocalDate,
                occurredAtEpochMs = nowEpoch,
            ),
        )

        taskRepository.archiveOccurrence(
            occurrenceId = occurrence.id,
            archivedStatus = targetStatus,
            preArchiveStatus = targetStatus,
            wasEverOverdue = targetWasEverOverdue,
            archivedAtEpochMs = nowEpoch,
            events = eventsToInsert,
        )
        reconcileRemindersUseCase.syncOccurrenceReminder(occurrence.id)
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(setOf(occurrence.dueDateLocal))
        return true
    }
}

class RestoreTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(occurrenceId: String): Boolean {
        val occurrence = taskRepository.getOccurrenceById(occurrenceId) ?: return false
        if (!occurrence.isArchived) return false

        val nowEpoch = timeProvider.nowInstantEpochMs()
        val nowLocalDate = timeProvider.todayLocal()
        val restoredStatus = occurrence.preArchiveStatus ?: OccurrenceStatus.PENDING

        val event = TaskEvent(
            id = UUID.randomUUID().toString(),
            occurrenceId = occurrence.id,
            seriesId = occurrence.seriesId,
            eventType = TaskEventType.RESTORED,
            previousStateJson = "ARCHIVED",
            newStateJson = restoredStatus.name,
            localDateKey = nowLocalDate,
            occurredAtEpochMs = nowEpoch,
        )

        taskRepository.restoreOccurrence(
            occurrenceId = occurrence.id,
            restoredStatus = restoredStatus,
            updatedAtEpochMs = nowEpoch,
            event = event,
        )
        reconcileRemindersUseCase.syncOccurrenceReminder(occurrence.id)
        // Only recompute closed/current snapshots cleanly: do not rewrite earlier historical days
        // when an old pre-deadline archived task is restored on a later date.
        val datesToRefresh = if (occurrence.dueDateLocal == nowLocalDate) {
            setOf(nowLocalDate)
        } else {
            emptySet()
        }
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(datesToRefresh)
        return true
    }
}

class DeleteTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
) {
    suspend operator fun invoke(occurrenceId: String) {
        val requestCode = taskRepository.getOccurrenceDetails(occurrenceId)?.reminder?.alarmRequestCode
            ?: AlarmRequestCode.forOccurrence(occurrenceId)
        taskRepository.deleteOccurrencePermanently(occurrenceId)
        reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(occurrenceId, requestCode)
        // Only recompute live Today snapshot cleanly; historical past snapshots stay preserved.
        reconcileStrictTrackingUseCase.refreshSnapshotsForDates(emptySet())
    }
}

class DeleteRecurringTaskUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val recurrenceRepository: RecurrenceRepository,
    private val reminderRepository: ReminderRepository,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val timeProvider: DaymarkTimeProvider,
) {
    suspend operator fun invoke(
        occurrenceId: String,
        scope: RecurringDeleteScope,
    ): Boolean {
        val details = taskRepository.getOccurrenceDetails(occurrenceId) ?: return false
        val target = details.occurrence
        val seriesId = target.seriesId

        if (scope == RecurringDeleteScope.THIS_OCCURRENCE || seriesId == null) {
            val requestCode = details.reminder?.alarmRequestCode
                ?: AlarmRequestCode.forOccurrence(occurrenceId)
            taskRepository.deleteOccurrencePermanently(occurrenceId)
            reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(occurrenceId, requestCode)
            reconcileStrictTrackingUseCase.refreshSnapshotsForDates(emptySet())
            return true
        }

        val nowEpoch = timeProvider.nowInstantEpochMs()
        val seriesReminders = reminderRepository.getRemindersBySeriesId(seriesId)
            .associateBy { it.occurrenceId }

        when (scope) {
            RecurringDeleteScope.THIS_OCCURRENCE -> Unit // handled above
            RecurringDeleteScope.THIS_AND_FUTURE -> {
                val seriesWithRule = details.seriesWithRule
                    ?: recurrenceRepository.getSeriesWithRule(seriesId)
                if (seriesWithRule == null) {
                    val requestCode = details.reminder?.alarmRequestCode
                        ?: AlarmRequestCode.forOccurrence(occurrenceId)
                    taskRepository.deleteOccurrencePermanently(occurrenceId)
                    reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(occurrenceId, requestCode)
                    reconcileStrictTrackingUseCase.refreshSnapshotsForDates(emptySet())
                    return true
                }

                val oldSeries = seriesWithRule.series
                val oldRule = seriesWithRule.rule
                val cutoffDate = target.occurrenceDateLocal ?: target.dueDateLocal
                val candidateEnd = cutoffDate.minusDays(1)
                val closedEndDate = oldRule.endDateLocal?.let {
                    if (it.isBefore(candidateEnd)) it else candidateEnd
                } ?: candidateEnd
                val keepEnabled = !closedEndDate.isBefore(oldRule.startDateLocal) && oldRule.isEnabled
                val closedGeneratedThrough = oldRule.generatedThroughDateLocal?.let {
                    if (it.isAfter(closedEndDate)) closedEndDate else it
                }
                val closedRule = oldRule.copy(
                    endDateLocal = closedEndDate,
                    isEnabled = keepEnabled,
                    generatedThroughDateLocal = closedGeneratedThrough,
                    updatedAtEpochMs = nowEpoch,
                )
                val closedSeries = oldSeries.copy(
                    isActive = keepEnabled,
                    updatedAtEpochMs = nowEpoch,
                )

                val allOccurrences = recurrenceRepository.getOccurrencesForSeries(seriesId)
                val idsToDelete = allOccurrences
                    .filter { occ ->
                        val slot = occ.occurrenceDateLocal ?: occ.dueDateLocal
                        occ.id == target.id ||
                            (!slot.isBefore(cutoffDate) && !occ.isArchived && occ.status == OccurrenceStatus.PENDING)
                    }
                    .map { it.id }
                    .distinct()

                recurrenceRepository.deleteThisAndFutureForSeries(
                    closedSeries = closedSeries,
                    closedRule = closedRule,
                    occurrenceIdsToDelete = idsToDelete,
                )
                idsToDelete.forEach { deletedId ->
                    val requestCode = seriesReminders[deletedId]?.alarmRequestCode
                        ?: AlarmRequestCode.forOccurrence(deletedId)
                    reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(deletedId, requestCode)
                }
                reconcileStrictTrackingUseCase.refreshSnapshotsForDates(emptySet())
            }
            RecurringDeleteScope.ENTIRE_SERIES -> {
                val allOccurrences = recurrenceRepository.getOccurrencesForSeries(seriesId)
                val idsToDelete = (allOccurrences.map { it.id } + target.id).distinct()

                recurrenceRepository.deleteEntireSeries(
                    seriesId = seriesId,
                    occurrenceIdsToDelete = idsToDelete,
                )
                idsToDelete.forEach { deletedId ->
                    val requestCode = seriesReminders[deletedId]?.alarmRequestCode
                        ?: AlarmRequestCode.forOccurrence(deletedId)
                    reconcileRemindersUseCase.cancelDeletedOccurrenceReminder(deletedId, requestCode)
                }
                reconcileStrictTrackingUseCase.refreshSnapshotsForDates(emptySet())
            }
        }
        return true
    }
}
