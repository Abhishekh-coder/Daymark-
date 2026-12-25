package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.repository.AnalyticsRepository
import com.daymark.app.domain.repository.TaskRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates idempotent missed-deadline rollover ([OccurrenceStatus.MISSED] + [TaskEventType.MARKED_MISSED])
 * and deterministic [DailySnapshot] materialization inside Room transactions without ever
 * deleting overdue tasks or duplicating historical audit events.
 */
@Singleton
class ReconcileStrictTrackingUseCase @Inject constructor(
    private val taskRepository: TaskRepository,
    private val analyticsRepository: AnalyticsRepository,
    private val trackingEngine: TrackingEngine,
    private val timeProvider: DaymarkTimeProvider,
) {
    private val rolloverMutex = Mutex()

    /**
     * Full strict-tracking rollover + snapshot reconciliation executed on foreground refresh,
     * system broadcast recovery (boot / time / timezone / overdue summary), and [DailyRolloverMaintenanceWorker].
     */
    suspend operator fun invoke(affectedDates: Set<LocalDate> = emptySet()): Int =
        rolloverMutex.withLock {
            val nowZoned = timeProvider.nowZoned()
            val nowEpoch = timeProvider.nowInstantEpochMs()
            val today = nowZoned.toLocalDate()

            var missedTransitionCount = 0

            taskRepository.runInTransaction {
                val initialOccurrences = taskRepository.getAllOccurrencesIncludingArchived()
                val initialEvents = analyticsRepository.getAllEvents()
                val prematureMissed = trackingEngine.detectPrematureSameDayMissed(
                    occurrences = initialOccurrences,
                    existingEvents = initialEvents,
                    nowZoned = nowZoned,
                    nowEpochMs = nowEpoch,
                )
                for ((restoredOcc, restoreEvent) in prematureMissed) {
                    taskRepository.updateOccurrenceWithEvent(
                        occurrence = restoredOcc,
                        reminder = null,
                        event = restoreEvent,
                    )
                }

                val allOccurrences = if (prematureMissed.isNotEmpty()) {
                    taskRepository.getAllOccurrencesIncludingArchived()
                } else {
                    initialOccurrences
                }
                val allEvents = if (prematureMissed.isNotEmpty()) {
                    analyticsRepository.getAllEvents()
                } else {
                    initialEvents
                }

                val batch = trackingEngine.detectNewlyMissedOccurrences(
                    occurrences = allOccurrences,
                    existingEvents = allEvents,
                    nowZoned = nowZoned,
                    nowEpochMs = nowEpoch,
                )
                if (batch.updatedOccurrences.isNotEmpty() || batch.missedEvents.isNotEmpty()) {
                    taskRepository.markOccurrencesMissedWithEvents(
                        updatedOccurrences = batch.updatedOccurrences,
                        missedEvents = batch.missedEvents,
                    )
                    missedTransitionCount = batch.updatedOccurrences.size
                }

                val postRolloverOccurrences = if (missedTransitionCount > 0) {
                    taskRepository.getAllOccurrencesIncludingArchived()
                } else {
                    allOccurrences
                }
                val postRolloverEvents = if (batch.missedEvents.isNotEmpty()) {
                    analyticsRepository.getAllEvents()
                } else {
                    allEvents
                }

                val newlyMissedDates = batch.updatedOccurrences
                    .map { it.dueDateLocal }
                    .toSet()

                materializeSnapshotsLocked(
                    today = today,
                    nowZoned = nowZoned,
                    nowEpoch = nowEpoch,
                    explicitDates = affectedDates + newlyMissedDates,
                    includeUnmaterializedPastDates = true,
                    occurrences = postRolloverOccurrences,
                    events = postRolloverEvents,
                )
            }

            missedTransitionCount
        }

    /**
     * Lightweight, side-effect-free [DailySnapshot] recomputation after lifecycle mutations
     * (create, edit, complete, undo, reschedule, archive, restore, permanent delete) so UI
     * aggregates stay current without prematurely altering active or undone [OccurrenceStatus] values.
     */
    suspend fun refreshSnapshotsForDates(affectedDates: Set<LocalDate>) {
        rolloverMutex.withLock {
            val nowZoned = timeProvider.nowZoned()
            val nowEpoch = timeProvider.nowInstantEpochMs()
            val today = nowZoned.toLocalDate()

            taskRepository.runInTransaction {
                val allOccurrences = taskRepository.getAllOccurrencesIncludingArchived()
                val allEvents = analyticsRepository.getAllEvents()
                materializeSnapshotsLocked(
                    today = today,
                    nowZoned = nowZoned,
                    nowEpoch = nowEpoch,
                    explicitDates = affectedDates,
                    includeUnmaterializedPastDates = false,
                    occurrences = allOccurrences,
                    events = allEvents,
                )
            }
        }
    }

    private suspend fun materializeSnapshotsLocked(
        today: LocalDate,
        nowZoned: java.time.ZonedDateTime,
        nowEpoch: Long,
        explicitDates: Set<LocalDate>,
        includeUnmaterializedPastDates: Boolean,
        occurrences: List<TaskOccurrence>,
        events: List<TaskEvent>,
    ) {
        val candidateDates = buildSet {
            add(today)
            explicitDates.filterTo(this) { !it.isAfter(today) }
            if (includeUnmaterializedPastDates) {
                val existingSnapshotDates = analyticsRepository.getAllSnapshots()
                    .map { it.dateLocal }
                    .toSet()
                occurrences.forEach { occ ->
                    if (!occ.dueDateLocal.isAfter(today) && occ.dueDateLocal !in existingSnapshotDates) {
                        add(occ.dueDateLocal)
                    }
                }
                events.forEach { ev ->
                    if (!ev.localDateKey.isAfter(today) && ev.localDateKey !in existingSnapshotDates) {
                        add(ev.localDateKey)
                    }
                }
            }
        }

        val snapshotsToUpsert = candidateDates.map { date ->
            trackingEngine.buildDailySnapshot(
                dateLocal = date,
                occurrencesIncludingArchived = occurrences,
                allEvents = events,
                nowZoned = nowZoned,
                nowEpochMs = nowEpoch,
            )
        }
        analyticsRepository.upsertDailySnapshots(snapshotsToUpsert)
    }
}
