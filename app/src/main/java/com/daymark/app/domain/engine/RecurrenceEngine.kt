package com.daymark.app.domain.engine

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.TaskSeries
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure Kotlin recurrence calculation engine.
 * Computes deterministic local calendar dates independently of Android and Room.
 */
@Singleton
class RecurrenceEngine @Inject constructor(
    private val timeProvider: DaymarkTimeProvider,
) {

    fun horizonEnd(
        localToday: LocalDate = timeProvider.todayLocal(),
        horizonDays: Long = DEFAULT_HORIZON_DAYS,
    ): LocalDate = localToday.plusDays(horizonDays.coerceAtLeast(0L))

    /**
     * Generates all matching local calendar dates for [rule] within [windowStart]..[windowEnd] inclusive.
     */
    fun generateCandidateDates(
        rule: RecurrenceRule,
        windowStart: LocalDate,
        windowEnd: LocalDate,
    ): List<LocalDate> {
        if (!rule.isEnabled || rule.frequency == RecurrenceFrequency.NONE) return emptyList()
        val effectiveStart = maxDate(rule.startDateLocal, windowStart)
        val effectiveEnd = rule.endDateLocal?.let { minDate(it, windowEnd) } ?: windowEnd
        if (effectiveEnd.isBefore(effectiveStart)) return emptyList()

        val interval = rule.interval.coerceAtLeast(1).toLong()

        return when (rule.frequency) {
            RecurrenceFrequency.NONE -> emptyList()
            RecurrenceFrequency.DAILY -> generateDailyDates(
                anchorStart = rule.startDateLocal,
                windowStart = effectiveStart,
                windowEnd = effectiveEnd,
                intervalDays = interval,
            )
            RecurrenceFrequency.WEEKLY -> generateWeeklyDates(
                anchorStart = rule.startDateLocal,
                windowStart = effectiveStart,
                windowEnd = effectiveEnd,
                intervalWeeks = interval,
                weekdays = rule.selectedWeekdays.ifEmpty { setOf(rule.startDateLocal.dayOfWeek) },
            )
            RecurrenceFrequency.MONTHLY -> generateMonthlyDates(
                anchorStart = rule.startDateLocal,
                windowStart = effectiveStart,
                windowEnd = effectiveEnd,
                intervalMonths = interval,
                dayOfMonth = rule.dayOfMonth ?: rule.startDateLocal.dayOfMonth,
                isLastDayOfMonth = rule.isLastDayOfMonth,
            )
        }
    }

    /**
     * Returns only candidate dates in `[max(startDateLocal, localToday), localToday + horizonDays]`
     * that do not already exist in [existingSlots] (preserving completed/missed/rescheduled/archived slots).
     */
    fun computeMissingDatesForHorizon(
        series: TaskSeries,
        rule: RecurrenceRule,
        existingSlots: Set<LocalDate>,
        localToday: LocalDate = timeProvider.todayLocal(),
        horizonDays: Long = DEFAULT_HORIZON_DAYS,
    ): List<LocalDate> {
        if (!series.isActive || !rule.isEnabled) return emptyList()
        val end = horizonEnd(localToday, horizonDays)
        return generateCandidateDates(
            rule = rule,
            windowStart = localToday,
            windowEnd = end,
        ).filter { it !in existingSlots }
    }

    fun matchesRuleOnDate(rule: RecurrenceRule, date: LocalDate): Boolean {
        if (!rule.isEnabled || rule.frequency == RecurrenceFrequency.NONE) return false
        if (date.isBefore(rule.startDateLocal)) return false
        val end = rule.endDateLocal
        if (end != null && date.isAfter(end)) return false
        return generateCandidateDates(rule, date, date).contains(date)
    }

    /**
     * Finds the first matching date for [rule] on or after `max(rule.startDateLocal, fromDate)`
     * within a bounded forward window, returning `null` if [RecurrenceRule.endDateLocal] precedes it.
     */
    fun findFirstCandidateOnOrAfter(
        rule: RecurrenceRule,
        fromDate: LocalDate,
    ): LocalDate? {
        if (!rule.isEnabled || rule.frequency == RecurrenceFrequency.NONE) return null
        val start = maxDate(rule.startDateLocal, fromDate)
        val interval = rule.interval.coerceAtLeast(1).toLong()
        val searchLimit = when (rule.frequency) {
            RecurrenceFrequency.DAILY -> start.plusDays(interval + 1L)
            RecurrenceFrequency.WEEKLY -> start.plusWeeks(interval + 1L)
            RecurrenceFrequency.MONTHLY -> start.plusMonths(interval + 1L)
            RecurrenceFrequency.NONE -> return null
        }
        val effectiveEnd = rule.endDateLocal?.let { minDate(it, searchLimit) } ?: searchLimit
        if (effectiveEnd.isBefore(start)) return null
        return generateCandidateDates(rule, start, effectiveEnd).firstOrNull()
    }

    private fun generateDailyDates(
        anchorStart: LocalDate,
        windowStart: LocalDate,
        windowEnd: LocalDate,
        intervalDays: Long,
    ): List<LocalDate> {
        val daysSinceAnchor = ChronoUnit.DAYS.between(anchorStart, windowStart)
        val remainder = daysSinceAnchor % intervalDays
        var current = if (remainder == 0L) windowStart else windowStart.plusDays(intervalDays - remainder)

        val result = mutableListOf<LocalDate>()
        while (!current.isAfter(windowEnd)) {
            result.add(current)
            current = current.plusDays(intervalDays)
        }
        return result
    }

    private fun generateWeeklyDates(
        anchorStart: LocalDate,
        windowStart: LocalDate,
        windowEnd: LocalDate,
        intervalWeeks: Long,
        weekdays: Set<DayOfWeek>,
    ): List<LocalDate> {
        val anchorMonday = anchorStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val result = mutableListOf<LocalDate>()
        var current = windowStart
        while (!current.isAfter(windowEnd)) {
            val currentMonday = current.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val weeksBetween = ChronoUnit.WEEKS.between(anchorMonday, currentMonday)
            if (weeksBetween >= 0L && (weeksBetween % intervalWeeks == 0L) && current.dayOfWeek in weekdays) {
                result.add(current)
            }
            current = current.plusDays(1)
        }
        return result
    }

    private fun generateMonthlyDates(
        anchorStart: LocalDate,
        windowStart: LocalDate,
        windowEnd: LocalDate,
        intervalMonths: Long,
        dayOfMonth: Int,
        isLastDayOfMonth: Boolean,
    ): List<LocalDate> {
        val anchorYm = YearMonth.from(anchorStart)
        val startYm = YearMonth.from(windowStart)
        val endYm = YearMonth.from(windowEnd)
        val clampedTargetDay = dayOfMonth.coerceIn(1, 31)

        val result = mutableListOf<LocalDate>()
        var currentYm = startYm
        while (!currentYm.isAfter(endYm)) {
            val monthsBetween = ChronoUnit.MONTHS.between(anchorYm, currentYm)
            if (monthsBetween >= 0L && (monthsBetween % intervalMonths == 0L)) {
                val monthLength = currentYm.lengthOfMonth()
                val day = if (isLastDayOfMonth) monthLength else minOf(clampedTargetDay, monthLength)
                val candidate = currentYm.atDay(day)
                if (!candidate.isBefore(windowStart) && !candidate.isAfter(windowEnd)) {
                    result.add(candidate)
                }
            }
            currentYm = currentYm.plusMonths(1)
        }
        return result
    }

    private fun maxDate(a: LocalDate, b: LocalDate): LocalDate = if (a.isAfter(b)) a else b
    private fun minDate(a: LocalDate, b: LocalDate): LocalDate = if (a.isBefore(b)) a else b

    companion object {
        const val DEFAULT_HORIZON_DAYS: Long = 14L
    }
}
