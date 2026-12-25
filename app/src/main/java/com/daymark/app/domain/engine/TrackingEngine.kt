package com.daymark.app.domain.engine

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskOccurrence
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class MissedRolloverBatch(
    val updatedOccurrences: List<TaskOccurrence>,
    val missedEvents: List<TaskEvent>,
)

data class MissedTransitionResult(
    val updatedOccurrence: TaskOccurrence,
    val missedEvent: TaskEvent?,
)

data class StrictDailyAuditRow(
    val dateLocal: LocalDate,
    val scheduledCount: Int,
    val completedCount: Int,
    val missedCount: Int,
    val lateCount: Int,
    val rescheduledCount: Int,
    val completionPercent: Int,
)

data class StrictTrackingSummary(
    val onTimeCount: Int = 0,
    val completedLateCount: Int = 0,
    val currentlyMissedCount: Int = 0,
    val rescheduledEventsCount: Int = 0,
    val historicalMissedEventsCount: Int = 0,
    val accountableTotal: Int = 0,
    val onTimePercent: Float = 0f,
    val completedLatePercent: Float = 0f,
    val missedPercent: Float = 0f,
    val overallCompletionRatePercent: Float = 0f,
    val recentDailyLogs: List<StrictDailyAuditRow> = emptyList(),
)

/**
 * Pure Kotlin domain engine responsible for deterministic missed-deadline transitions,
 * unique schedule-window generation tracking, archived-task accountability semantics,
 * idempotent [DailySnapshot] aggregation, and [StrictTrackingSummary] metrics.
 */
@Singleton
class TrackingEngine @Inject constructor(
    private val classificationEngine: TaskClassificationEngine,
    private val timeProvider: DaymarkTimeProvider,
) {

    fun deadlineWindowKey(occurrence: TaskOccurrence): String =
        "${occurrence.dueDateLocal}|${occurrence.dueTimeLocal ?: ALL_DAY_WINDOW_SUFFIX}"

    /**
     * Derives a unique deadline-window identifier anchored to the active schedule-establishing
     * event (`CREATED` or `RESCHEDULED`) and its schedule generation index.
     *
     * Format: `win:<generation>:<anchorEventId>:<dueDateLocal>|<dueTimeLocal|ALL_DAY>`.
     * Because every reschedule writes a new `RESCHEDULED` [TaskEvent] with a distinct UUID,
     * rescheduling `A -> B -> A` creates a distinct generation and anchor identity even when
     * `dueDateLocal` and `dueTimeLocal` match an earlier missed window.
     */
    fun activeScheduleWindowId(
        occurrence: TaskOccurrence,
        occurrenceEvents: List<TaskEvent>,
    ): String {
        val scheduleEvents = occurrenceEvents.filter {
            it.eventType == TaskEventType.CREATED || it.eventType == TaskEventType.RESCHEDULED
        }
        val baseKey = deadlineWindowKey(occurrence)
        if (scheduleEvents.isEmpty()) {
            return "win:0:initial:$baseKey"
        }

        val alreadyClosedAnchorIds = occurrenceEvents
            .asSequence()
            .filter { it.eventType == TaskEventType.MARKED_MISSED }
            .mapNotNull { extractAnchorEventId(it.newStateJson) }
            .toSet()

        // Ordered oldest -> newest by timestamp; break ties by prefer CREATED first (older)
        // and already-closed schedule windows before open schedule windows.
        val chronological = scheduleEvents.sortedWith(
            compareBy<TaskEvent> { it.occurredAtEpochMs }
                .thenBy { if (it.eventType == TaskEventType.CREATED) 0 else 1 }
                .thenBy { if (it.id in alreadyClosedAnchorIds) 0 else 1 },
        )
        val generation = chronological.size
        val activeAnchor = chronological.last()
        return "win:$generation:${activeAnchor.id}:$baseKey"
    }

    /**
     * Evaluates a single expired [TaskOccurrence] (active OR being archived post-deadline) and
     * builds its updated [OccurrenceStatus.MISSED] state plus an optional [TaskEventType.MARKED_MISSED]
     * event when this deadline window has not yet been recorded.
     */
    fun createMissedTransitionIfUnrecorded(
        occurrence: TaskOccurrence,
        occurrenceEvents: List<TaskEvent>,
        nowZoned: ZonedDateTime,
        nowEpochMs: Long,
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): MissedTransitionResult {
        val windowId = activeScheduleWindowId(occurrence, occurrenceEvents)
        val activeAnchorId = extractAnchorEventId(windowId)
        val lastScheduleResetEpoch = occurrenceEvents
            .filter { it.eventType == TaskEventType.CREATED || it.eventType == TaskEventType.RESCHEDULED }
            .maxOfOrNull { it.occurredAtEpochMs } ?: Long.MIN_VALUE

        val alreadyMarkedForWindow = occurrenceEvents.any { event ->
            if (event.eventType != TaskEventType.MARKED_MISSED) return@any false
            val storedWindow = event.newStateJson
            val storedAnchorId = extractAnchorEventId(storedWindow)
            when {
                storedAnchorId != null && activeAnchorId != null && activeAnchorId != "initial" ->
                    storedAnchorId == activeAnchorId
                storedWindow == windowId -> true
                // Fallback for legacy un-anchored MARKED_MISSED records without "win:" prefix
                storedWindow != null && !storedWindow.startsWith("win:") ->
                    event.occurredAtEpochMs >= lastScheduleResetEpoch && storedWindow == deadlineWindowKey(occurrence)
                else -> event.occurredAtEpochMs >= lastScheduleResetEpoch
            }
        }

        val updatedOccurrence = occurrence.copy(
            status = OccurrenceStatus.MISSED,
            wasEverOverdue = true,
            updatedAtEpochMs = nowEpochMs,
        )
        val event = if (alreadyMarkedForWindow) {
            null
        } else {
            TaskEvent(
                id = idGenerator(),
                occurrenceId = occurrence.id,
                seriesId = occurrence.seriesId,
                eventType = TaskEventType.MARKED_MISSED,
                previousStateJson = "${occurrence.status.name}|$windowId",
                newStateJson = windowId,
                localDateKey = nowZoned.toLocalDate(),
                occurredAtEpochMs = nowEpochMs,
            )
        }
        return MissedTransitionResult(
            updatedOccurrence = updatedOccurrence,
            missedEvent = event,
        )
    }

    /**
     * Identifies active occurrences prematurely marked [OccurrenceStatus.MISSED] on their same local
     * calendar day by pre-v2.5.1 logic and safely restores them to [OccurrenceStatus.PENDING]
     * only when supporting [TaskEventType.MARKED_MISSED] evidence matches [TaskOccurrence.dueDateLocal].
     * Preserves all historical [TaskEvent] records and [TaskOccurrence.wasEverOverdue].
     */
    fun detectPrematureSameDayMissed(
        occurrences: List<TaskOccurrence>,
        existingEvents: List<TaskEvent>,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
        nowEpochMs: Long = timeProvider.nowInstantEpochMs(),
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): List<Pair<TaskOccurrence, TaskEvent>> {
        if (occurrences.isEmpty()) return emptyList()
        val today = nowZoned.toLocalDate()
        val eventsByOccurrence = existingEvents.groupBy { it.occurrenceId }
        return occurrences.mapNotNull { occ ->
            if (occ.isArchived || occ.status != OccurrenceStatus.MISSED) return@mapNotNull null
            if (occ.dueDateLocal != today) return@mapNotNull null

            val occEvents = eventsByOccurrence[occ.id].orEmpty()
            val missedEvents = occEvents.filter { it.eventType == TaskEventType.MARKED_MISSED }
            if (missedEvents.isEmpty()) return@mapNotNull null

            val maxMissedEpoch = missedEvents.maxOf { it.occurredAtEpochMs }
            val latestMissedCandidates = missedEvents.filter { it.occurredAtEpochMs == maxMissedEpoch }
            if (latestMissedCandidates.size != 1) return@mapNotNull null
            val latestMissed = latestMissedCandidates.single()

            if (latestMissed.localDateKey != occ.dueDateLocal) return@mapNotNull null
            val hasDisqualifyingMutation = occEvents.any {
                it.occurredAtEpochMs >= latestMissed.occurredAtEpochMs &&
                    it.eventType in HEALING_DISQUALIFYING_EVENTS
            }
            if (hasDisqualifyingMutation) return@mapNotNull null

            val restored = occ.copy(
                status = OccurrenceStatus.PENDING,
                updatedAtEpochMs = nowEpochMs,
            )
            val event = TaskEvent(
                id = idGenerator(),
                occurrenceId = occ.id,
                seriesId = occ.seriesId,
                eventType = TaskEventType.RESTORED,
                previousStateJson = "${OccurrenceStatus.MISSED.name}|PREMATURE_SAME_DAY",
                newStateJson = OccurrenceStatus.PENDING.name,
                localDateKey = today,
                occurredAtEpochMs = nowEpochMs,
            )
            restored to event
        }
    }

    /**
     * Identifies non-archived [OccurrenceStatus.PENDING] occurrences whose local calendar date has
     * ended as of [nowZoned]. Same-day Late tasks remain PENDING until local midnight rollover.
     */
    fun detectNewlyMissedOccurrences(
        occurrences: List<TaskOccurrence>,
        existingEvents: List<TaskEvent>,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
        nowEpochMs: Long = timeProvider.nowInstantEpochMs(),
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ): MissedRolloverBatch {
        if (occurrences.isEmpty()) return MissedRolloverBatch(emptyList(), emptyList())

        val eventsByOccurrence = existingEvents.groupBy { it.occurrenceId }
        val updated = mutableListOf<TaskOccurrence>()
        val eventsToInsert = mutableListOf<TaskEvent>()

        for (occ in occurrences) {
            if (occ.isArchived || occ.status != OccurrenceStatus.PENDING) continue
            if (!classificationEngine.isOverdueSchedule(occ.dueDateLocal, nowZoned)) continue

            val transition = createMissedTransitionIfUnrecorded(
                occurrence = occ,
                occurrenceEvents = eventsByOccurrence[occ.id].orEmpty(),
                nowZoned = nowZoned,
                nowEpochMs = nowEpochMs,
                idGenerator = idGenerator,
            )
            updated.add(transition.updatedOccurrence)
            transition.missedEvent?.let { eventsToInsert.add(it) }
        }

        return MissedRolloverBatch(
            updatedOccurrences = updated,
            missedEvents = eventsToInsert,
        )
    }

    /**
     * Returns the consistent accountability status for snapshot & Strict Tracking calculations,
     * returning `null` if an un-expired `PENDING` occurrence was shelved in Archive prior to its deadline.
     */
    fun resolveAccountableStatus(
        occurrence: TaskOccurrence,
        nowZoned: ZonedDateTime,
    ): OccurrenceStatus? {
        if (!occurrence.isArchived) {
            return when {
                occurrence.status == OccurrenceStatus.PENDING &&
                    classificationEngine.isOverdueSchedule(occurrence.dueDateLocal, nowZoned) ->
                    OccurrenceStatus.MISSED
                else -> occurrence.status
            }
        }
        return when (occurrence.status) {
            OccurrenceStatus.COMPLETED_ON_TIME,
            OccurrenceStatus.COMPLETED_LATE,
            OccurrenceStatus.MISSED,
            -> occurrence.status
            OccurrenceStatus.PENDING -> {
                val archiveEpoch = occurrence.archivedAtEpochMs ?: return null
                val archiveZoned = Instant.ofEpochMilli(archiveEpoch).atZone(nowZoned.zone)
                if (classificationEngine.isOverdueSchedule(occurrence.dueDateLocal, archiveZoned)) {
                    OccurrenceStatus.MISSED
                } else {
                    null
                }
            }
        }
    }

    /**
     * Builds a deterministic, idempotent [DailySnapshot] for [dateLocal] using accountable
     * occurrences scheduled for [dateLocal] and audit events recorded on [dateLocal].
     */
    fun buildDailySnapshot(
        dateLocal: LocalDate,
        occurrencesIncludingArchived: List<TaskOccurrence>,
        allEvents: List<TaskEvent>,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
        nowEpochMs: Long = timeProvider.nowInstantEpochMs(),
    ): DailySnapshot {
        val accountableStatuses = occurrencesIncludingArchived
            .asSequence()
            .filter { it.dueDateLocal == dateLocal }
            .mapNotNull { resolveAccountableStatus(it, nowZoned) }
            .toList()

        val scheduledCount = accountableStatuses.size
        val completedOnTimeCount = accountableStatuses.count { it == OccurrenceStatus.COMPLETED_ON_TIME }
        val completedLateCount = accountableStatuses.count { it == OccurrenceStatus.COMPLETED_LATE }
        val missedCount = accountableStatuses.count { it == OccurrenceStatus.MISSED }
        val pendingEndOfDayCount = accountableStatuses.count { it == OccurrenceStatus.PENDING }
        val rescheduledCount = allEvents.count { event ->
            event.localDateKey == dateLocal && event.eventType == TaskEventType.RESCHEDULED
        }

        val completedTotal = completedOnTimeCount + completedLateCount
        val ratePercent = if (scheduledCount == 0) {
            0f
        } else {
            (completedTotal.toFloat() / scheduledCount.toFloat()) * 100f
        }

        return DailySnapshot(
            dateLocal = dateLocal,
            scheduledCount = scheduledCount,
            completedOnTimeCount = completedOnTimeCount,
            completedLateCount = completedLateCount,
            missedCount = missedCount,
            rescheduledCount = rescheduledCount,
            pendingEndOfDayCount = pendingEndOfDayCount,
            completionRatePercent = ratePercent,
            computedAtEpochMs = nowEpochMs,
        )
    }

    fun computeStrictTrackingSummary(
        occurrencesIncludingArchived: List<TaskOccurrence>,
        allEvents: List<TaskEvent>,
        snapshots: List<DailySnapshot>,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
        maxHistoryRows: Int = 14,
    ): StrictTrackingSummary {
        val today = nowZoned.toLocalDate()
        var onTimeCount = 0
        var completedLateCount = 0
        var currentlyMissedCount = 0

        for (occ in occurrencesIncludingArchived) {
            when (resolveAccountableStatus(occ, nowZoned)) {
                OccurrenceStatus.COMPLETED_ON_TIME -> onTimeCount++
                OccurrenceStatus.COMPLETED_LATE -> completedLateCount++
                OccurrenceStatus.MISSED -> currentlyMissedCount++
                OccurrenceStatus.PENDING, null -> Unit
            }
        }

        val accountableTotal = onTimeCount + completedLateCount + currentlyMissedCount
        val rescheduledEventsCount = allEvents.count { it.eventType == TaskEventType.RESCHEDULED }
        val historicalMissedEventsCount = allEvents.count { it.eventType == TaskEventType.MARKED_MISSED }

        val onTimePct = if (accountableTotal == 0) 0f else (onTimeCount.toFloat() / accountableTotal) * 100f
        val latePct = if (accountableTotal == 0) 0f else (completedLateCount.toFloat() / accountableTotal) * 100f
        val missedPct = if (accountableTotal == 0) 0f else (currentlyMissedCount.toFloat() / accountableTotal) * 100f
        val overallRate = if (accountableTotal == 0) {
            0f
        } else {
            ((onTimeCount + completedLateCount).toFloat() / accountableTotal) * 100f
        }

        val snapshotByDate = snapshots
            .filter { !it.dateLocal.isAfter(today) }
            .associateBy { it.dateLocal }
            .toMutableMap()

        snapshotByDate[today] = buildDailySnapshot(
            dateLocal = today,
            occurrencesIncludingArchived = occurrencesIncludingArchived,
            allEvents = allEvents,
            nowZoned = nowZoned,
            nowEpochMs = nowZoned.toInstant().toEpochMilli(),
        )

        val recentRows = snapshotByDate.values
            .filter { snap ->
                snap.scheduledCount > 0 ||
                    snap.missedCount > 0 ||
                    snap.completedLateCount > 0 ||
                    snap.rescheduledCount > 0
            }
            .sortedByDescending { it.dateLocal }
            .take(maxHistoryRows)
            .map { snap ->
                StrictDailyAuditRow(
                    dateLocal = snap.dateLocal,
                    scheduledCount = snap.scheduledCount,
                    completedCount = snap.completedOnTimeCount + snap.completedLateCount,
                    missedCount = snap.missedCount,
                    lateCount = snap.completedLateCount,
                    rescheduledCount = snap.rescheduledCount,
                    completionPercent = snap.completionRatePercent.roundToInt(),
                )
            }

        return StrictTrackingSummary(
            onTimeCount = onTimeCount,
            completedLateCount = completedLateCount,
            currentlyMissedCount = currentlyMissedCount,
            rescheduledEventsCount = rescheduledEventsCount,
            historicalMissedEventsCount = historicalMissedEventsCount,
            accountableTotal = accountableTotal,
            onTimePercent = onTimePct,
            completedLatePercent = latePct,
            missedPercent = missedPct,
            overallCompletionRatePercent = overallRate,
            recentDailyLogs = recentRows,
        )
    }

    private fun extractAnchorEventId(windowPayload: String?): String? {
        if (windowPayload.isNullOrBlank() || !windowPayload.startsWith("win:")) return null
        val parts = windowPayload.split(":", limit = 4)
        return parts.getOrNull(2)?.takeIf { it.isNotBlank() }
    }

    companion object {
        private const val ALL_DAY_WINDOW_SUFFIX = "ALL_DAY"
        private val HEALING_DISQUALIFYING_EVENTS = setOf(
            TaskEventType.EDITED,
            TaskEventType.RESCHEDULED,
            TaskEventType.RESTORED,
            TaskEventType.COMPLETED_ON_TIME,
            TaskEventType.COMPLETED_LATE,
            TaskEventType.UNDONE,
        )
    }
}
