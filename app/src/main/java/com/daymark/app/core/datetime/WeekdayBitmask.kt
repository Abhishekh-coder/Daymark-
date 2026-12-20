package com.daymark.app.core.datetime

import java.time.DayOfWeek

object WeekdayBitmask {
    private val dayBitMap = mapOf(
        DayOfWeek.MONDAY to 1,
        DayOfWeek.TUESDAY to 2,
        DayOfWeek.WEDNESDAY to 4,
        DayOfWeek.THURSDAY to 8,
        DayOfWeek.FRIDAY to 16,
        DayOfWeek.SATURDAY to 32,
        DayOfWeek.SUNDAY to 64,
    )

    fun toBitmask(weekdays: Set<DayOfWeek>): Int {
        var mask = 0
        weekdays.forEach { day ->
            mask = mask or (dayBitMap[day] ?: 0)
        }
        return mask
    }

    fun fromBitmask(mask: Int): Set<DayOfWeek> {
        val result = linkedSetOf<DayOfWeek>()
        dayBitMap.forEach { (day, bit) ->
            if ((mask and bit) != 0) {
                result.add(day)
            }
        }
        return result
    }
}
