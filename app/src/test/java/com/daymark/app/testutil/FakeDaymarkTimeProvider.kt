package com.daymark.app.testutil

import com.daymark.app.core.datetime.DaymarkTimeProvider
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class FakeDaymarkTimeProvider(
    var currentZoned: ZonedDateTime,
) : DaymarkTimeProvider {
    override fun currentZoneId(): ZoneId = currentZoned.zone
    override fun nowInstantEpochMs(): Long = currentZoned.toInstant().toEpochMilli()
    override fun nowZoned(): ZonedDateTime = currentZoned
    override fun todayLocal(): LocalDate = currentZoned.toLocalDate()
}
