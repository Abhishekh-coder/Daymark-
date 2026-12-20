package com.daymark.app.domain.engine

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSection
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class ClassifiedTaskSections(
    val overdue: List<TaskOccurrence>,
    val today: List<TaskOccurrence>,
    val upcoming: List<TaskOccurrence>,
    val completedToday: List<TaskOccurrence>,
    val scheduledTodayCount: Int,
    val completedTodayCount: Int,
    val pendingTodayCount: Int,
    val overdueCount: Int,
    val todayCompletionPercent: Int,
)

/**
 * Pure Kotlin domain engine responsible exclusively for task section classification,
 * deadline expiration evaluation, and Today-vs-Overdue dashboard count separation.
 * Sorting/ranking is delegated separately to [PriorityEngine].
 */
@Singleton
class TaskClassificationEngine @Inject constructor(
    private val timeProvider: DaymarkTimeProvider,
) {

    fun deadlineInstant(
        dueDateLocal: LocalDate,
        dueTimeLocal: LocalTime?,
        zoneId: ZoneId = timeProvider.currentZoneId(),
    ): ZonedDateTime = if (dueTimeLocal != null) {
        ZonedDateTime.of(dueDateLocal, dueTimeLocal, zoneId)
    } else {
        // All-day task expires at the start (00:00) of the following local calendar day
        ZonedDateTime.of(dueDateLocal.plusDays(1), LocalTime.MIDNIGHT, zoneId)
    }

    /**
     * Deadline expiration strictly uses `now >= deadline` (`!now.isBefore(deadline)`).
     */
    fun isScheduleExpired(
        dueDateLocal: LocalDate,
        dueTimeLocal: LocalTime?,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean {
        val deadline = deadlineInstant(dueDateLocal, dueTimeLocal, now.zone)
        return !now.isBefore(deadline)
    }

    fun isExpired(
        occurrence: TaskOccurrence,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean = isScheduleExpired(occurrence.dueDateLocal, occurrence.dueTimeLocal, now)

    /**
     * Classifies a single [TaskOccurrence] relative to [now].
     *
     * Explicit handling of inconsistent states:
     * - Archived occurrences always resolve to [TaskSection.ARCHIVED] regardless of status.
     * - Completed occurrences missing [TaskOccurrence.completedAtEpochMs], or completed on a
     *   different local day, return `null` (not displayed on Today's active dashboard).
     * - [OccurrenceStatus.MISSED] occurrences always resolve to [TaskSection.OVERDUE] even if
     *   inconsistently paired with a future date, until explicitly rescheduled to [OccurrenceStatus.PENDING].
     */
    fun classifyOccurrence(
        occurrence: TaskOccurrence,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): TaskSection? {
        if (occurrence.isArchived) return TaskSection.ARCHIVED

        val today = now.toLocalDate()
        return when (occurrence.status) {
            OccurrenceStatus.COMPLETED_ON_TIME,
            OccurrenceStatus.COMPLETED_LATE,
            -> {
                val epoch = occurrence.completedAtEpochMs ?: return null
                val completedLocalDate = Instant.ofEpochMilli(epoch).atZone(now.zone).toLocalDate()
                if (completedLocalDate == today) TaskSection.COMPLETED else null
            }
            OccurrenceStatus.MISSED -> TaskSection.OVERDUE
            OccurrenceStatus.PENDING -> when {
                isExpired(occurrence, now) -> TaskSection.OVERDUE
                occurrence.dueDateLocal == today -> TaskSection.TODAY
                occurrence.dueDateLocal.isAfter(today) -> TaskSection.UPCOMING
                else -> TaskSection.OVERDUE
            }
        }
    }

    /**
     * Partitions all active occurrences into sections and computes Dashboard metrics.
     * Overdue tasks from prior days are tracked separately and never inflate Today's completion %.
     */
    fun classifyAll(
        occurrences: List<TaskOccurrence>,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): ClassifiedTaskSections {
        val todayDate = now.toLocalDate()
        val overdue = mutableListOf<TaskOccurrence>()
        val today = mutableListOf<TaskOccurrence>()
        val upcoming = mutableListOf<TaskOccurrence>()
        val completedToday = mutableListOf<TaskOccurrence>()

        occurrences.forEach { occ ->
            when (classifyOccurrence(occ, now)) {
                TaskSection.OVERDUE -> overdue.add(occ)
                TaskSection.TODAY -> today.add(occ)
                TaskSection.UPCOMING -> upcoming.add(occ)
                TaskSection.COMPLETED -> completedToday.add(occ)
                TaskSection.ARCHIVED, null -> Unit
            }
        }

        val pendingTodayCount = today.size
        val overdueDueTodayCount = overdue.count { it.dueDateLocal == todayDate }
        val completedDueTodayCount = completedToday.count { it.dueDateLocal == todayDate }
        val scheduledTodayCount = pendingTodayCount + overdueDueTodayCount + completedDueTodayCount
        val todayCompletionPercent = if (scheduledTodayCount == 0) {
            0
        } else {
            ((completedDueTodayCount.toFloat() / scheduledTodayCount.toFloat()) * 100f).roundToInt()
        }

        return ClassifiedTaskSections(
            overdue = overdue,
            today = today,
            upcoming = upcoming,
            completedToday = completedToday,
            scheduledTodayCount = scheduledTodayCount,
            completedTodayCount = completedDueTodayCount,
            pendingTodayCount = pendingTodayCount,
            overdueCount = overdue.size,
            todayCompletionPercent = todayCompletionPercent,
        )
    }
}
