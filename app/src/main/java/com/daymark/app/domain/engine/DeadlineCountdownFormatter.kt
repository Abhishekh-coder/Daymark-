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
    data class Overdue(override val label: String) : DeadlineCountdown

    @Immutable
    data object None : DeadlineCountdown {
        override val label: String? = null
    }
}

/**
 * Pure Kotlin formatter that computes live deadline countdown / overdue-duration labels
 * strictly reusing [TaskClassificationEngine.deadlineInstant].
 *
 * Rules:
 * - Archived and completed occurrences return [DeadlineCountdown.None].
 * - Undated tasks (`dueDateLocal == null`) return [DeadlineCountdown.None].
 * - Timed tasks expire at `dueDateLocal + dueTimeLocal`; all-day tasks expire at midnight
 *   at the start of `dueDateLocal.plusDays(1)`.
 * - Informational `startTimeLocal` and `endTimeLocal` are never treated as deadlines.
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
        return formatForSchedule(
            dueDateLocal = occurrence.dueDateLocal,
            dueTimeLocal = occurrence.dueTimeLocal,
            now = now,
        )
    }

    fun formatForSchedule(
        dueDateLocal: LocalDate?,
        dueTimeLocal: LocalTime?,
        now: ZonedDateTime,
    ): DeadlineCountdown {
        if (dueDateLocal == null) return DeadlineCountdown.None

        val deadline = classificationEngine.deadlineInstant(
            dueDateLocal = dueDateLocal,
            dueTimeLocal = dueTimeLocal,
            zoneId = now.zone,
        )
        val remaining = Duration.between(now.toInstant(), deadline.toInstant())
        return formatDuration(remaining)
    }

    internal fun formatDuration(remaining: Duration): DeadlineCountdown {
        val seconds = remaining.seconds
        // Exact deadline boundary (`now >= deadline`) matches TaskClassificationEngine.isScheduleExpired
        if (remaining.isZero || remaining.isNegative) {
            val overdueSeconds = remaining.negated().seconds
            val totalMinutes = overdueSeconds / 60L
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

        val totalMinutes = seconds / 60L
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
