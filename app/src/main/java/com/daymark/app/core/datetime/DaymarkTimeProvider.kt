package com.daymark.app.core.datetime

import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

interface DaymarkTimeProvider {
    fun currentZoneId(): ZoneId
    fun nowInstantEpochMs(): Long
    fun nowZoned(): ZonedDateTime
    fun todayLocal(): LocalDate
}

class SystemDaymarkTimeProvider(
    private val clock: Clock = Clock.systemDefaultZone(),
) : DaymarkTimeProvider {
    override fun currentZoneId(): ZoneId = ZoneId.systemDefault()
    override fun nowInstantEpochMs(): Long = clock.millis()
    override fun nowZoned(): ZonedDateTime = ZonedDateTime.now(clock.withZone(currentZoneId()))
    override fun todayLocal(): LocalDate = nowZoned().toLocalDate()
}
