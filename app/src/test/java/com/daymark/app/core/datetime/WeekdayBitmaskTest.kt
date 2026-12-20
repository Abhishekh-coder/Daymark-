package com.daymark.app.core.datetime

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek

class WeekdayBitmaskTest {

    @Test
    fun `multi-weekday bitmask round-trips accurately`() {
        val selected = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
        val mask = WeekdayBitmask.toBitmask(selected)
        assertEquals(1 + 4 + 16, mask)
        assertEquals(selected, WeekdayBitmask.fromBitmask(mask))
    }

    @Test
    fun `empty and all-seven weekday sets round-trip accurately`() {
        assertEquals(0, WeekdayBitmask.toBitmask(emptySet()))
        assertEquals(emptySet<DayOfWeek>(), WeekdayBitmask.fromBitmask(0))

        val allDays = DayOfWeek.entries.toSet()
        val allMask = WeekdayBitmask.toBitmask(allDays)
        assertEquals(127, allMask)
        assertEquals(allDays, WeekdayBitmask.fromBitmask(allMask))
    }
}
