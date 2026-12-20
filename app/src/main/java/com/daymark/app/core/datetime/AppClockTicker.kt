package com.daymark.app.core.datetime

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared in-process clock signal driven by a single lifecycle-aware minute ticker
 * and system time/timezone/date broadcasts. Performs zero database writes and
 * schedules no background services or WorkManager jobs.
 */
@Singleton
class AppClockTicker @Inject constructor() {

    private val _tick = MutableStateFlow(0L)
    val tick: StateFlow<Long> = _tick.asStateFlow()

    fun emitTick() {
        _tick.update { it + 1L }
    }

    companion object {
        private const val MINUTE_MS = 60_000L

        /**
         * Returns milliseconds remaining until the next exact wall-clock minute boundary
         * in the range [1, 60_000]. Handles negative epochs safely via floorMod.
         */
        fun delayUntilNextMinuteMs(nowEpochMs: Long): Long {
            val remainder = Math.floorMod(nowEpochMs, MINUTE_MS)
            return (MINUTE_MS - remainder).coerceIn(1L, MINUTE_MS)
        }
    }
}
