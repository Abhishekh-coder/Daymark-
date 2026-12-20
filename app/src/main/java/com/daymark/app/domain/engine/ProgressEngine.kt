package com.daymark.app.domain.engine

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

data class DailyPerformanceBar(
    val dateLocal: LocalDate,
    val dayInitial: String,
    val scheduledCount: Int,
    val completedCount: Int,
    val completionPercent: Int,
    val barFraction: Float,
    val hasTasks: Boolean,
    val isToday: Boolean,
    val isLow: Boolean,
)

data class DailyProgressSummary(
    val todayDate: LocalDate,
    val dailyTaskTarget: Int,
    val todayScheduledCount: Int,
    val todayCompletedCount: Int,
    val todayPendingCount: Int,
    val todayMissedCount: Int,
    val todayCompletionPercent: Int,
    val priorDayOverdueCompletedTodayCount: Int,
    val sevenDayBars: List<DailyPerformanceBar>,
    val sevenDayAveragePercent: Int,
    val weekCompletedCount: Int,
    val weekScheduledCount: Int,
    val weekCompletionPercent: Int,
    val monthLabel: String,
    val monthCompletedCount: Int,
    val monthScheduledCount: Int,
    val monthCompletionPercent: Int,
)

/**
 * Pure Kotlin domain engine computing Daily Progress metrics, 7-day rolling performance bars,
 * calendar-week summaries (Monday..today), and calendar-month summaries (1st..today) from
 * persisted [DailySnapshot] aggregates plus live today calculations.
 */
@Singleton
class ProgressEngine @Inject constructor(
    private val trackingEngine: TrackingEngine,
    private val timeProvider: DaymarkTimeProvider,
) {

    fun computeProgressSummary(
        occurrencesIncludingArchived: List<TaskOccurrence>,
        allEvents: List<TaskEvent>,
        persistedSnapshots: List<DailySnapshot>,
        dailyTaskTarget: Int,
        nowZoned: ZonedDateTime = timeProvider.nowZoned(),
    ): DailyProgressSummary {
        val today = nowZoned.toLocalDate()
        val liveTodaySnapshot = trackingEngine.buildDailySnapshot(
            dateLocal = today,
            occurrencesIncludingArchived = occurrencesIncludingArchived,
            allEvents = allEvents,
            nowZoned = nowZoned,
            nowEpochMs = nowZoned.toInstant().toEpochMilli(),
        )

        val priorDayOverdueCompletedToday = occurrencesIncludingArchived.count { occ ->
            occ.dueDateLocal.isBefore(today) &&
                occ.status == OccurrenceStatus.COMPLETED_LATE &&
                occ.completedAtEpochMs != null &&
                Instant.ofEpochMilli(occ.completedAtEpochMs).atZone(nowZoned.zone).toLocalDate() == today
        }

        val snapshotMap = persistedSnapshots
            .filter { !it.dateLocal.isAfter(today) }
            .associateBy { it.dateLocal }
            .toMutableMap()
        snapshotMap[today] = liveTodaySnapshot

        val sevenDayDates = (6L downTo 0L).map { today.minusDays(it) }
        val bars = sevenDayDates.map { date ->
            val snap = snapshotMap[date]
            val scheduled = snap?.scheduledCount ?: 0
            val completed = (snap?.completedOnTimeCount ?: 0) + (snap?.completedLateCount ?: 0)
            val rateFloat = if (scheduled == 0) 0f else (completed.toFloat() / scheduled.toFloat()) * 100f
            val rateInt = rateFloat.roundToInt().coerceIn(0, 100)
            val isToday = date == today
            DailyPerformanceBar(
                dateLocal = date,
                dayInitial = date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                scheduledCount = scheduled,
                completedCount = completed,
                completionPercent = rateInt,
                barFraction = if (scheduled == 0) 0f else (rateFloat / 100f).coerceIn(0f, 1f),
                hasTasks = scheduled > 0,
                isToday = isToday,
                isLow = !isToday && scheduled > 0 && rateInt < LOW_PERFORMANCE_THRESHOLD_PERCENT,
            )
        }

        val sevenDayCompleted = bars.sumOf { it.completedCount }
        val sevenDayScheduled = bars.sumOf { it.scheduledCount }
        val sevenDayAvg = weightedPercent(sevenDayCompleted, sevenDayScheduled)

        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekSnapshots = collectRangeSnapshots(weekStart, today, snapshotMap)
        val weekCompleted = weekSnapshots.sumOf { it.completedOnTimeCount + it.completedLateCount }
        val weekScheduled = weekSnapshots.sumOf { it.scheduledCount }
        val weekPercent = weightedPercent(weekCompleted, weekScheduled)

        val monthStart = today.withDayOfMonth(1)
        val monthSnapshots = collectRangeSnapshots(monthStart, today, snapshotMap)
        val monthCompleted = monthSnapshots.sumOf { it.completedOnTimeCount + it.completedLateCount }
        val monthScheduled = monthSnapshots.sumOf { it.scheduledCount }
        val monthPercent = weightedPercent(monthCompleted, monthScheduled)

        val todayCompleted = liveTodaySnapshot.completedOnTimeCount + liveTodaySnapshot.completedLateCount
        val todayPercent = weightedPercent(todayCompleted, liveTodaySnapshot.scheduledCount)

        return DailyProgressSummary(
            todayDate = today,
            dailyTaskTarget = dailyTaskTarget,
            todayScheduledCount = liveTodaySnapshot.scheduledCount,
            todayCompletedCount = todayCompleted,
            todayPendingCount = liveTodaySnapshot.pendingEndOfDayCount,
            todayMissedCount = liveTodaySnapshot.missedCount,
            todayCompletionPercent = todayPercent,
            priorDayOverdueCompletedTodayCount = priorDayOverdueCompletedToday,
            sevenDayBars = bars,
            sevenDayAveragePercent = sevenDayAvg,
            weekCompletedCount = weekCompleted,
            weekScheduledCount = weekScheduled,
            weekCompletionPercent = weekPercent,
            monthLabel = today.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).uppercase(Locale.ENGLISH),
            monthCompletedCount = monthCompleted,
            monthScheduledCount = monthScheduled,
            monthCompletionPercent = monthPercent,
        )
    }

    private fun collectRangeSnapshots(
        startInclusive: LocalDate,
        endInclusive: LocalDate,
        snapshotMap: Map<LocalDate, DailySnapshot>,
    ): List<DailySnapshot> {
        val result = mutableListOf<DailySnapshot>()
        var cursor = startInclusive
        while (!cursor.isAfter(endInclusive)) {
            snapshotMap[cursor]?.let { result.add(it) }
            cursor = cursor.plusDays(1)
        }
        return result
    }

    private fun weightedPercent(completed: Int, scheduled: Int): Int =
        if (scheduled <= 0) {
            0
        } else {
            ((completed.toFloat() / scheduled.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        }

    companion object {
        private const val LOW_PERFORMANCE_THRESHOLD_PERCENT = 70
    }
}
