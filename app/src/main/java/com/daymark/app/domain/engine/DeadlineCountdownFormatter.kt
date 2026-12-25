package com.daymark.app.domain.engine

import androidx.compose.runtime.Immutable
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
sealed interface DeadlineCountdown {
    val label: String?

    @Immutable
    data class Remaining(override val label: String) : DeadlineCountdown

    @Immutable
    data class Late(override val label: String) : DeadlineCountdown

    @Immutable
    data class Overdue(override val label: String) : DeadlineCountdown

    @Immutable
    data object None : DeadlineCountdown {
        override val label: String? = null
    }
}

/**
 * Pure Kotlin formatter that computes live countdown, same-day Late, and post-midnight Overdue
 * labels strictly reusing [TaskClassificationEngine] thresholds.
 *
 * Rules:
 * - Archived and completed occurrences return [DeadlineCountdown.None].
 * - Undated tasks (`dueDateLocal == null`) return [DeadlineCountdown.None].
 * - Same-day `PENDING` tasks past `endTimeLocal` (or `dueTimeLocal` if no block end) display
 *   [DeadlineCountdown.Late] (`"Late by ..."`), remaining in Today until midnight.
 * - Incomplete tasks past `dueDateLocal.plusDays(1)` `00:00` (or with [OccurrenceStatus.MISSED])
 *   display [DeadlineCountdown.Overdue] (`"Overdue by ..."`).
 */
@Singleton
class DeadlineCountdownFormatter @Inject constructor(
    private val classificationEngine: TaskClassificationEngine,
) {

    fun formatForOccurrence(
        occurrence: TaskOccurrence,
        now: ZonedDateTime,
    ): DeadlineCountdown {
        if (occurrence.isArchived) return DeadlineCountdown.None
        if (occurrence.status == OccurrenceStatus.COMPLETED_ON_TIME ||
            occurrence.status == OccurrenceStatus.COMPLETED_LATE
        ) {
            return DeadlineCountdown.None
        }

        if (occurrence.status == OccurrenceStatus.MISSED ||
            classificationEngine.isOverdueSchedule(occurrence.dueDateLocal, now)
        ) {
            val overdueOrigin = classificationEngine.overdueDeadlineInstant(occurrence.dueDateLocal, now.zone)
            val elapsed = Duration.between(overdueOrigin.toInstant(), now.toInstant())
            return formatOverdueDuration(if (elapsed.isNegative) Duration.ZERO else elapsed)
        }

        if (classificationEngine.isLate(occurrence, now)) {
            val lateOrigin = classificationEngine.lateThresholdInstant(
                dueDateLocal = occurrence.dueDateLocal,
                endTimeLocal = occurrence.endTimeLocal,
                dueTimeLocal = occurrence.dueTimeLocal,
                zoneId = now.zone,
            )
            if (lateOrigin != null) {
                val elapsed = Duration.between(lateOrigin.toInstant(), now.toInstant())
                return formatLateDuration(if (elapsed.isNegative) Duration.ZERO else elapsed)
            }
        }

        val targetInstant = classificationEngine.lateThresholdInstant(
            dueDateLocal = occurrence.dueDateLocal,
            endTimeLocal = occurrence.endTimeLocal,
            dueTimeLocal = occurrence.dueTimeLocal,
            zoneId = now.zone,
        ) ?: classificationEngine.overdueDeadlineInstant(occurrence.dueDateLocal, now.zone)

        val remaining = Duration.between(now.toInstant(), targetInstant.toInstant())
        return formatRemainingDuration(remaining)
    }

    fun formatForSchedule(
        dueDateLocal: LocalDate?,
        dueTimeLocal: LocalTime?,
        now: ZonedDateTime,
        endTimeLocal: LocalTime? = null,
    ): DeadlineCountdown {
        if (dueDateLocal == null) return DeadlineCountdown.None

        if (classificationEngine.isOverdueSchedule(dueDateLocal, now)) {
            val overdueOrigin = classificationEngine.overdueDeadlineInstant(dueDateLocal, now.zone)
            return formatOverdueDuration(Duration.between(overdueOrigin.toInstant(), now.toInstant()))
        }

        if (classificationEngine.isScheduleLate(dueDateLocal, endTimeLocal, dueTimeLocal, now)) {
            val lateOrigin = classificationEngine.lateThresholdInstant(dueDateLocal, endTimeLocal, dueTimeLocal, now.zone)
            if (lateOrigin != null) {
                return formatLateDuration(Duration.between(lateOrigin.toInstant(), now.toInstant()))
            }
        }

        val targetInstant = classificationEngine.lateThresholdInstant(dueDateLocal, endTimeLocal, dueTimeLocal, now.zone)
            ?: classificationEngine.overdueDeadlineInstant(dueDateLocal, now.zone)
        return formatRemainingDuration(Duration.between(now.toInstant(), targetInstant.toInstant()))
    }

    internal fun formatDuration(remaining: Duration): DeadlineCountdown {
        if (remaining.isZero || remaining.isNegative) {
            return formatOverdueDuration(remaining.negated())
        }
        return formatRemainingDuration(remaining)
    }

    private fun formatOverdueDuration(elapsed: Duration): DeadlineCountdown.Overdue {
        val totalMinutes = elapsed.seconds / 60L
        val label = when {
            totalMinutes == 0L -> "Overdue by < 1m"
            totalMinutes < 60L -> "Overdue by ${totalMinutes}m"
            totalMinutes < MINUTES_PER_DAY -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins == 0L) "Overdue by ${hours}h" else "Overdue by ${hours}h ${mins}m"
            }
            else -> {
                val days = totalMinutes / MINUTES_PER_DAY
                val hours = (totalMinutes % MINUTES_PER_DAY) / 60L
                if (hours == 0L) "Overdue by ${days}d" else "Overdue by ${days}d ${hours}h"
            }
        }
        return DeadlineCountdown.Overdue(label)
    }

    private fun formatLateDuration(elapsed: Duration): DeadlineCountdown.Late {
        val totalMinutes = elapsed.seconds / 60L
        val label = when {
            totalMinutes == 0L -> "Late by < 1m"
            totalMinutes < 60L -> "Late by ${totalMinutes}m"
            else -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins == 0L) "Late by ${hours}h" else "Late by ${hours}h ${mins}m"
            }
        }
        return DeadlineCountdown.Late(label)
    }

    private fun formatRemainingDuration(remaining: Duration): DeadlineCountdown {
        if (remaining.isZero || remaining.isNegative) {
            return DeadlineCountdown.Remaining("< 1m remaining")
        }
        val totalMinutes = remaining.seconds / 60L
        val label = when {
            totalMinutes == 0L -> "< 1m remaining"
            totalMinutes < 60L -> "${totalMinutes}m remaining"
            totalMinutes < MINUTES_PER_DAY -> {
                val hours = totalMinutes / 60L
                val mins = totalMinutes % 60L
                if (mins == 0L) "${hours}h remaining" else "${hours}h ${mins}m remaining"
            }
            else -> {
                val days = totalMinutes / MINUTES_PER_DAY
                val hours = (totalMinutes % MINUTES_PER_DAY) / 60L
                if (hours == 0L) "${days}d remaining" else "${days}d ${hours}h remaining"
            }
        }
        return DeadlineCountdown.Remaining(label)
    }

    private companion object {
        const val MINUTES_PER_DAY = 24L * 60L
    }
}
