package com.daymark.app.domain.repository

import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.domain.model.TaskSeriesWithRuleDomain
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

interface RecurrenceRepository {
    fun observeEnabledSeriesWithRules(): Flow<List<TaskSeriesWithRuleDomain>>
    fun observeAllSeriesWithRules(): Flow<List<TaskSeriesWithRuleDomain>>
    suspend fun getEnabledSeriesWithRules(): List<TaskSeriesWithRuleDomain>
    suspend fun getSeriesWithRule(seriesId: String): TaskSeriesWithRuleDomain?
    suspend fun getExistingSlotsForSeries(seriesId: String): Set<LocalDate>
    suspend fun getExistingSlotsForLineage(rootSeriesId: String): Set<LocalDate>
    suspend fun getOccurrencesForSeries(seriesId: String): List<TaskOccurrence>

    suspend fun insertGeneratedOccurrencesIfAbsent(
        seriesId: String,
        ruleId: String,
        occurrences: List<TaskOccurrence>,
        reminders: List<Reminder>,
        events: List<TaskEvent>,
        generatedThroughDateLocal: LocalDate,
        updatedAtEpochMs: Long,
    ): Int

    suspend fun updateSeriesAndRule(
        series: TaskSeries,
        rule: RecurrenceRule,
    )

    suspend fun splitSeriesForThisAndFuture(
        closedOldRule: RecurrenceRule,
        occurrenceIdsToDelete: List<String>,
        newSeries: TaskSeries,
        newRule: RecurrenceRule,
        newOccurrences: List<TaskOccurrence>,
        newReminders: List<Reminder>,
        newEvents: List<TaskEvent>,
    )

    suspend fun updateEntireSeriesPreservingHistory(
        updatedSeries: TaskSeries,
        updatedRule: RecurrenceRule,
        occurrencesToUpdate: List<TaskOccurrence>,
        remindersToUpsert: List<Reminder>,
        occurrenceIdsToDelete: List<String>,
        newOccurrences: List<TaskOccurrence>,
        newReminders: List<Reminder>,
        newEvents: List<TaskEvent>,
    )

    suspend fun deleteThisAndFutureForSeries(
        closedSeries: TaskSeries,
        closedRule: RecurrenceRule,
        occurrenceIdsToDelete: List<String>,
    )

    suspend fun deleteEntireSeries(
        seriesId: String,
        occurrenceIdsToDelete: List<String>,
    )
}
