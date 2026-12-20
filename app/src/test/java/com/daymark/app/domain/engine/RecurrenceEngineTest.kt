package com.daymark.app.domain.engine

import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RecurrenceEngineTest {

    private val utc = ZoneId.of("UTC")
    private val timeProvider = FakeDaymarkTimeProvider(ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, utc))
    private val engine = RecurrenceEngine(timeProvider)

    @Test
    fun `daily recurrence generates every day and respects interval greater than one`() {
        val rule1 = rule(RecurrenceFrequency.DAILY, interval = 1, start = LocalDate.of(2026, 12, 10))
        val dates1 = engine.generateCandidateDates(rule1, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 14))
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 12),
                LocalDate.of(2026, 12, 13),
                LocalDate.of(2026, 12, 14),
            ),
            dates1,
        )

        val rule3 = rule(RecurrenceFrequency.DAILY, interval = 3, start = LocalDate.of(2026, 12, 1))
        val dates3 = engine.generateCandidateDates(rule3, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 20))
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 13),
                LocalDate.of(2026, 12, 16),
                LocalDate.of(2026, 12, 19),
            ),
            dates3,
        )
    }

    @Test
    fun `weekly recurrence supports multiple weekdays and interval greater than one`() {
        val start = LocalDate.of(2026, 12, 7) // Monday
        val biWeekly = rule(
            frequency = RecurrenceFrequency.WEEKLY,
            interval = 2,
            start = start,
            weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
        )
        val dates = engine.generateCandidateDates(biWeekly, LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 25))
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 7),  // Week 0 Mon
                LocalDate.of(2026, 12, 9),  // Week 0 Wed
                LocalDate.of(2026, 12, 11), // Week 0 Fri
                // Week 1 skipped (interval = 2)
                LocalDate.of(2026, 12, 21), // Week 2 Mon
                LocalDate.of(2026, 12, 23), // Week 2 Wed
                LocalDate.of(2026, 12, 25), // Week 2 Fri
            ),
            dates,
        )
    }

    @Test
    fun `monthly days 29 30 31 clamp cleanly across leap and non-leap years without mutating rule`() {
        val day29Rule = rule(
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            start = LocalDate.of(2026, 1, 29),
            dayOfMonth = 29,
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 29),
                LocalDate.of(2026, 2, 28), // non-leap Feb 2026 clamped
                LocalDate.of(2026, 3, 29),
                LocalDate.of(2026, 4, 29),
            ),
            engine.generateCandidateDates(day29Rule, LocalDate.of(2026, 1, 29), LocalDate.of(2026, 4, 30)),
        )
        assertEquals(29, day29Rule.dayOfMonth)

        val day29LeapRule = day29Rule.copy(startDateLocal = LocalDate.of(2028, 1, 29))
        assertEquals(
            listOf(
                LocalDate.of(2028, 1, 29),
                LocalDate.of(2028, 2, 29), // leap Feb 2028 preserved
                LocalDate.of(2028, 3, 29),
                LocalDate.of(2028, 4, 29),
            ),
            engine.generateCandidateDates(day29LeapRule, LocalDate.of(2028, 1, 29), LocalDate.of(2028, 4, 30)),
        )
        assertEquals(29, day29LeapRule.dayOfMonth)

        val day30Rule = rule(
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            start = LocalDate.of(2026, 1, 30),
            dayOfMonth = 30,
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 30),
                LocalDate.of(2026, 2, 28), // non-leap Feb clamped
                LocalDate.of(2026, 3, 30),
                LocalDate.of(2026, 4, 30),
                LocalDate.of(2026, 5, 30),
            ),
            engine.generateCandidateDates(day30Rule, LocalDate.of(2026, 1, 30), LocalDate.of(2026, 5, 31)),
        )
        assertEquals(30, day30Rule.dayOfMonth)

        val day30LeapRule = day30Rule.copy(startDateLocal = LocalDate.of(2028, 1, 30))
        assertEquals(
            listOf(
                LocalDate.of(2028, 1, 30),
                LocalDate.of(2028, 2, 29), // leap Feb clamped to 29
                LocalDate.of(2028, 3, 30),
                LocalDate.of(2028, 4, 30),
            ),
            engine.generateCandidateDates(day30LeapRule, LocalDate.of(2028, 1, 30), LocalDate.of(2028, 4, 30)),
        )
        assertEquals(30, day30LeapRule.dayOfMonth)

        val day31Rule = rule(
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            start = LocalDate.of(2026, 1, 31),
            dayOfMonth = 31,
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 4, 30),
                LocalDate.of(2026, 5, 31),
                LocalDate.of(2026, 6, 30),
                LocalDate.of(2026, 7, 31),
                LocalDate.of(2026, 8, 31),
                LocalDate.of(2026, 9, 30),
                LocalDate.of(2026, 10, 31),
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2026, 12, 31),
            ),
            engine.generateCandidateDates(day31Rule, LocalDate.of(2026, 1, 31), LocalDate.of(2026, 12, 31)),
        )
        assertEquals(31, day31Rule.dayOfMonth)

        val day31LeapRule = day31Rule.copy(startDateLocal = LocalDate.of(2028, 1, 31))
        assertEquals(
            listOf(
                LocalDate.of(2028, 1, 31),
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2028, 3, 31),
                LocalDate.of(2028, 4, 30),
            ),
            engine.generateCandidateDates(day31LeapRule, LocalDate.of(2028, 1, 31), LocalDate.of(2028, 4, 30)),
        )
        assertEquals(31, day31LeapRule.dayOfMonth)
    }

    @Test
    fun `last day of month recurrence adapts to 28 29 30 and 31 day months`() {
        val lastDayRule = rule(
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            start = LocalDate.of(2028, 1, 10),
            isLastDayOfMonth = true,
        )
        val dates = engine.generateCandidateDates(lastDayRule, LocalDate.of(2028, 1, 10), LocalDate.of(2028, 4, 30))
        assertEquals(
            listOf(
                LocalDate.of(2028, 1, 31),
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2028, 3, 31),
                LocalDate.of(2028, 4, 30),
            ),
            dates,
        )
    }

    @Test
    fun `start date end date disabled rule and bounded 14-day horizon are respected`() {
        val start = LocalDate.of(2026, 12, 12)
        val end = LocalDate.of(2026, 12, 15)
        val bounded = rule(RecurrenceFrequency.DAILY, interval = 1, start = start, end = end)
        val today = LocalDate.of(2026, 12, 10)

        val missing = engine.computeMissingDatesForHorizon(series(), bounded, emptySet(), localToday = today)
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 12),
                LocalDate.of(2026, 12, 13),
                LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 15),
            ),
            missing,
        )

        val disabled = bounded.copy(isEnabled = false)
        assertTrue(engine.computeMissingDatesForHorizon(series(), disabled, emptySet(), localToday = today).isEmpty())

        val inactiveSeries = series(isActive = false)
        assertTrue(engine.computeMissingDatesForHorizon(inactiveSeries, bounded, emptySet(), localToday = today).isEmpty())

        // Unbounded daily rule generates strictly [today..today+14] (15 days inclusive)
        val unbounded = rule(RecurrenceFrequency.DAILY, interval = 1, start = today)
        val horizonDates = engine.computeMissingDatesForHorizon(
            series(),
            unbounded,
            existingSlots = setOf(LocalDate.of(2026, 12, 11)),
            localToday = today,
        )
        assertEquals(14, horizonDates.size)
        assertTrue(LocalDate.of(2026, 12, 11) !in horizonDates)
        assertEquals(today.plusDays(14), horizonDates.last())
    }

    @Test
    fun `dst spring forward and timezone local date calculation preserve intended wall-clock dates`() {
        // US DST spring-forward weekend: 2026-03-08 in America/New_York
        val nyZone = ZoneId.of("America/New_York")
        val nyToday = ZonedDateTime.of(2026, 3, 7, 9, 0, 0, 0, nyZone).toLocalDate()
        val daily = rule(RecurrenceFrequency.DAILY, interval = 1, start = nyToday)
        val dates = engine.generateCandidateDates(daily, nyToday, nyToday.plusDays(3))
        assertEquals(
            listOf(
                LocalDate.of(2026, 3, 7),
                LocalDate.of(2026, 3, 8),
                LocalDate.of(2026, 3, 9),
                LocalDate.of(2026, 3, 10),
            ),
            dates,
        )
    }

    @Test
    fun `findFirstCandidateOnOrAfter resolves first future date beyond 14-day horizon and respects endDate`() {
        val monthlyLastDay = rule(
            frequency = RecurrenceFrequency.MONTHLY,
            interval = 1,
            start = LocalDate.of(2026, 12, 10),
            isLastDayOfMonth = true,
        )
        assertEquals(
            LocalDate.of(2026, 12, 31),
            engine.findFirstCandidateOnOrAfter(monthlyLastDay, LocalDate.of(2026, 12, 10)),
        )

        val endedEarly = monthlyLastDay.copy(endDateLocal = LocalDate.of(2026, 12, 20))
        assertEquals(
            null,
            engine.findFirstCandidateOnOrAfter(endedEarly, LocalDate.of(2026, 12, 10)),
        )
    }

    private fun series(isActive: Boolean = true) = TaskSeries(
        id = "s1",
        title = "Series",
        description = "",
        priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
        startTimeLocal = null,
        endTimeLocal = null,
        dueTimeLocal = LocalTime.of(9, 0),
        reminderLeadTime = ReminderLeadTime.NONE,
        isActive = isActive,
        createdAtEpochMs = 1000L,
        updatedAtEpochMs = 1000L,
    )

    private fun rule(
        frequency: RecurrenceFrequency,
        interval: Int,
        start: LocalDate,
        end: LocalDate? = null,
        weekdays: Set<DayOfWeek> = emptySet(),
        dayOfMonth: Int? = null,
        isLastDayOfMonth: Boolean = false,
    ) = RecurrenceRule(
        id = "r1",
        seriesId = "s1",
        frequency = frequency,
        interval = interval,
        selectedWeekdays = weekdays,
        dayOfMonth = dayOfMonth,
        isLastDayOfMonth = isLastDayOfMonth,
        startDateLocal = start,
        endDateLocal = end,
        isEnabled = true,
        generatedThroughDateLocal = null,
        updatedAtEpochMs = 1000L,
    )
}
