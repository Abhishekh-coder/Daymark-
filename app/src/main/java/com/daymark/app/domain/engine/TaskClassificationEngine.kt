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

    /**
     * Authoritative Overdue boundary: an incomplete task becomes Overdue only at the start
     * (`00:00`) of the local calendar day following [dueDateLocal].
     */
    fun overdueDeadlineInstant(
        dueDateLocal: LocalDate,
        zoneId: ZoneId = timeProvider.currentZoneId(),
    ): ZonedDateTime = ZonedDateTime.of(dueDateLocal.plusDays(1), LocalTime.MIDNIGHT, zoneId)

    /**
     * Same-day Late threshold: crossing the scheduled block's [endTimeLocal] (or [dueTimeLocal]
     * if no explicit block end is configured) on [dueDateLocal] transitions an incomplete task
     * to Late while keeping it in Today's Tasks until midnight. All-day tasks return `null`.
     */
    fun lateThresholdInstant(
        dueDateLocal: LocalDate,
        endTimeLocal: LocalTime?,
        dueTimeLocal: LocalTime?,
        zoneId: ZoneId = timeProvider.currentZoneId(),
    ): ZonedDateTime? {
        val thresholdTime = endTimeLocal ?: dueTimeLocal ?: return null
        return ZonedDateTime.of(dueDateLocal, thresholdTime, zoneId)
    }

    /**
     * Returns the Overdue deadline instant (`dueDateLocal.plusDays(1)` at local midnight).
     * Note: [dueTimeLocal] no longer triggers Overdue within the same calendar day.
     */
    fun deadlineInstant(
        dueDateLocal: LocalDate,
        dueTimeLocal: LocalTime?,
        zoneId: ZoneId = timeProvider.currentZoneId(),
    ): ZonedDateTime = overdueDeadlineInstant(dueDateLocal, zoneId)

    /**
     * Overdue evaluation strictly uses `now >= startOfNextLocalDay` (`!now.isBefore(overdueDeadline)`).
     */
    fun isOverdueSchedule(
        dueDateLocal: LocalDate,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean {
        val overdueDeadline = overdueDeadlineInstant(dueDateLocal, now.zone)
        return !now.isBefore(overdueDeadline)
    }

    fun isScheduleExpired(
        dueDateLocal: LocalDate,
        dueTimeLocal: LocalTime?,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean = isOverdueSchedule(dueDateLocal, now)

    fun isExpired(
        occurrence: TaskOccurrence,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean = isOverdueSchedule(occurrence.dueDateLocal, now)

    /**
     * True when [occurrence] is still `PENDING`, not archived, still on its assigned local
     * calendar day (not yet Overdue), and its scheduled block end (or due time) has passed.
     */
    fun isLate(
        occurrence: TaskOccurrence,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean {
        if (occurrence.isArchived || occurrence.status != OccurrenceStatus.PENDING) return false
        return isScheduleLate(
            dueDateLocal = occurrence.dueDateLocal,
            endTimeLocal = occurrence.endTimeLocal,
            dueTimeLocal = occurrence.dueTimeLocal,
            now = now,
        )
    }

    fun isScheduleLate(
        dueDateLocal: LocalDate,
        endTimeLocal: LocalTime?,
        dueTimeLocal: LocalTime?,
        now: ZonedDateTime = timeProvider.nowZoned(),
    ): Boolean {
        if (isOverdueSchedule(dueDateLocal, now)) return false
        if (dueDateLocal != now.toLocalDate()) return false
        val lateInstant = lateThresholdInstant(dueDateLocal, endTimeLocal, dueTimeLocal, now.zone)
            ?: return false
        return !now.isBefore(lateInstant)
    }

    /**
     * Classifies a single [TaskOccurrence] relative to [now].
     *
     * Explicit handling of states:
     * - Archived occurrences always resolve to [TaskSection.ARCHIVED].
     * - Completed occurrences missing [TaskOccurrence.completedAtEpochMs], or completed on a
     *   different local day, return `null` (not displayed on Today's active dashboard).
     * - [OccurrenceStatus.MISSED] occurrences resolve to [TaskSection.OVERDUE] until healed or
     *   rescheduled.
     * - [OccurrenceStatus.PENDING] occurrences on [now.toLocalDate()] stay in [TaskSection.TODAY]
     *   even after their scheduled block end (`endTimeLocal`) or `dueTimeLocal` passes (Late).
     *   They move to [TaskSection.OVERDUE] only once the local calendar day ends (`now >= midnight`).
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
                isOverdueSchedule(occurrence.dueDateLocal, now) -> TaskSection.OVERDUE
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
