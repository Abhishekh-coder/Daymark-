package com.daymark.app.domain.usecase

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeriesWithRuleDomain
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.repository.RecurrenceRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject

/**
 * Idempotently generates missing recurring task occurrences within the bounded
 * rolling horizon (`[localToday, localToday + DEFAULT_HORIZON_DAYS]`).
 */
class GenerateHorizonOccurrencesUseCase @Inject constructor(
    private val recurrenceRepository: RecurrenceRepository,
    private val recurrenceEngine: RecurrenceEngine,
    private val timeProvider: DaymarkTimeProvider,
) {
    private val generationMutex = Mutex()

    suspend operator fun invoke(
        horizonDays: Long = RecurrenceEngine.DEFAULT_HORIZON_DAYS,
    ): Int = generationMutex.withLock {
        val enabledSeries = recurrenceRepository.getEnabledSeriesWithRules()
        var totalInserted = 0
        for (seriesWithRule in enabledSeries) {
            totalInserted += generateForSeries(seriesWithRule, horizonDays)
        }
        totalInserted
    }

    suspend fun ensureHorizonForSeries(
        seriesId: String,
        horizonDays: Long = RecurrenceEngine.DEFAULT_HORIZON_DAYS,
    ): Int = generationMutex.withLock {
        val seriesWithRule = recurrenceRepository.getSeriesWithRule(seriesId) ?: return@withLock 0
        generateForSeries(seriesWithRule, horizonDays)
    }

    private suspend fun generateForSeries(
        seriesWithRule: TaskSeriesWithRuleDomain,
        horizonDays: Long,
    ): Int {
        val series = seriesWithRule.series
        val rule = seriesWithRule.rule
        if (!series.isActive || !rule.isEnabled) return 0

        val localToday = timeProvider.todayLocal()
        val nowEpoch = timeProvider.nowInstantEpochMs()
        val horizonEnd = recurrenceEngine.horizonEnd(localToday, horizonDays)
        val effectiveGeneratedThrough = rule.endDateLocal?.let {
            if (it.isBefore(horizonEnd)) it else horizonEnd
        } ?: horizonEnd

        val prevGenerated = rule.generatedThroughDateLocal
        if (prevGenerated != null && !effectiveGeneratedThrough.isAfter(prevGenerated)) {
            return 0
        }

        // Start past any already-committed horizon boundary so historical/split-preserved slots
        // owned by an earlier series segment are never backfilled after a series split.
        val windowStart = prevGenerated?.plusDays(1)?.let { next ->
            if (next.isAfter(localToday)) next else localToday
        } ?: localToday

        val existingSlots = recurrenceRepository.getExistingSlotsForLineage(series.rootSeriesId)
        val missingDates = recurrenceEngine.generateCandidateDates(
            rule = rule,
            windowStart = windowStart,
            windowEnd = horizonEnd,
        ).filter { it !in existingSlots }

        val newOccurrences = mutableListOf<TaskOccurrence>()
        val newReminders = mutableListOf<Reminder>()
        val newEvents = mutableListOf<TaskEvent>()

        missingDates.forEach { slotDate ->
            val occurrenceId = UUID.randomUUID().toString()
            newOccurrences.add(
                TaskOccurrence(
                    id = occurrenceId,
                    seriesId = series.id,
                    rootSeriesId = series.rootSeriesId,
                    occurrenceDateLocal = slotDate,
                    title = series.title,
                    description = series.description,
                    priority = series.priority,
                    dueDateLocal = slotDate,
                    startTimeLocal = series.startTimeLocal,
                    endTimeLocal = series.endTimeLocal,
                    dueTimeLocal = series.dueTimeLocal,
                    status = OccurrenceStatus.PENDING,
                    createdAtEpochMs = nowEpoch,
                    updatedAtEpochMs = nowEpoch,
                ),
            )
            if (series.reminderLeadTime != ReminderLeadTime.NONE) {
                newReminders.add(
                    Reminder(
                        id = UUID.randomUUID().toString(),
                        occurrenceId = occurrenceId,
                        leadTimeType = series.reminderLeadTime,
                        isEnabled = true,
                        scheduledTriggerEpochMs = null,
                        alarmRequestCode = AlarmRequestCode.forOccurrence(occurrenceId),
                        scheduleState = ReminderScheduleState.UNSCHEDULED,
                        updatedAtEpochMs = nowEpoch,
                    ),
                )
            }
            newEvents.add(
                TaskEvent(
                    id = UUID.randomUUID().toString(),
                    occurrenceId = occurrenceId,
                    seriesId = series.id,
                    eventType = TaskEventType.CREATED,
                    previousStateJson = null,
                    newStateJson = OccurrenceStatus.PENDING.name,
                    localDateKey = localToday,
                    occurredAtEpochMs = nowEpoch,
                ),
            )
        }

        return recurrenceRepository.insertGeneratedOccurrencesIfAbsent(
            seriesId = series.id,
            ruleId = rule.id,
            occurrences = newOccurrences,
            reminders = newReminders,
            events = newEvents,
            generatedThroughDateLocal = effectiveGeneratedThrough,
            updatedAtEpochMs = nowEpoch,
        )
    }
}
