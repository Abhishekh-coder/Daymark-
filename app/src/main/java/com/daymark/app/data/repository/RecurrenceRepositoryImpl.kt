package com.daymark.app.data.repository

import androidx.room.withTransaction
import com.daymark.app.data.local.dao.RecurrenceRuleDao
import com.daymark.app.data.local.dao.ReminderDao
import com.daymark.app.data.local.dao.TaskEventDao
import com.daymark.app.data.local.dao.TaskOccurrenceDao
import com.daymark.app.data.local.dao.TaskSeriesDao
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.mapper.toDomain
import com.daymark.app.data.mapper.toDomainOrNull
import com.daymark.app.data.mapper.toEntity
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.domain.model.TaskSeriesWithRuleDomain
import com.daymark.app.domain.repository.RecurrenceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RecurrenceRepositoryImpl @Inject constructor(
    private val database: DaymarkDatabase,
    private val taskSeriesDao: TaskSeriesDao,
    private val recurrenceRuleDao: RecurrenceRuleDao,
    private val taskOccurrenceDao: TaskOccurrenceDao,
    private val reminderDao: ReminderDao,
    private val taskEventDao: TaskEventDao,
) : RecurrenceRepository {

    override fun observeEnabledSeriesWithRules(): Flow<List<TaskSeriesWithRuleDomain>> =
        taskSeriesDao.observeEnabledSeriesWithRules().map { list ->
            list.mapNotNull { it.toDomainOrNull() }
        }

    override fun observeAllSeriesWithRules(): Flow<List<TaskSeriesWithRuleDomain>> =
        taskSeriesDao.observeAllSeriesWithRules().map { list ->
            list.mapNotNull { it.toDomainOrNull() }
        }

    override suspend fun getEnabledSeriesWithRules(): List<TaskSeriesWithRuleDomain> =
        taskSeriesDao.getEnabledSeriesWithRules().mapNotNull { it.toDomainOrNull() }

    override suspend fun getSeriesWithRule(seriesId: String): TaskSeriesWithRuleDomain? =
        taskSeriesDao.getSeriesWithRule(seriesId)?.toDomainOrNull()

    override suspend fun getExistingSlotsForSeries(seriesId: String): Set<LocalDate> =
        taskOccurrenceDao.getExistingSlotsForSeries(seriesId).toSet()

    override suspend fun getExistingSlotsForLineage(rootSeriesId: String): Set<LocalDate> =
        taskOccurrenceDao.getExistingSlotsForLineage(rootSeriesId).toSet()

    override suspend fun getOccurrencesForSeries(seriesId: String): List<TaskOccurrence> =
        taskOccurrenceDao.getOccurrencesForSeries(seriesId).map { it.toDomain() }

    override suspend fun insertGeneratedOccurrencesIfAbsent(
        seriesId: String,
        ruleId: String,
        occurrences: List<TaskOccurrence>,
        reminders: List<Reminder>,
        events: List<TaskEvent>,
        generatedThroughDateLocal: LocalDate,
        updatedAtEpochMs: Long,
    ): Int {
        if (occurrences.isEmpty()) {
            recurrenceRuleDao.updateGeneratedThrough(ruleId, generatedThroughDateLocal, updatedAtEpochMs)
            return 0
        }

        return database.withTransaction {
            val rowIds = taskOccurrenceDao.insertAllIgnoreDuplicates(occurrences.map { it.toEntity() })
            val insertedIds = occurrences.indices
                .filter { rowIds[it] != -1L }
                .map { occurrences[it].id }
                .toSet()

            val remindersToInsert = reminders.filter { it.occurrenceId in insertedIds }
            val eventsToInsert = events.filter { it.occurrenceId in insertedIds }

            if (remindersToInsert.isNotEmpty()) {
                reminderDao.upsertAll(remindersToInsert.map { it.toEntity() })
            }
            if (eventsToInsert.isNotEmpty()) {
                taskEventDao.insertAll(eventsToInsert.map { it.toEntity() })
            }
            recurrenceRuleDao.updateGeneratedThrough(ruleId, generatedThroughDateLocal, updatedAtEpochMs)
            insertedIds.size
        }
    }

    override suspend fun updateSeriesAndRule(series: TaskSeries, rule: RecurrenceRule) {
        database.withTransaction {
            taskSeriesDao.update(series.toEntity())
            recurrenceRuleDao.update(rule.toEntity())
        }
    }

    override suspend fun splitSeriesForThisAndFuture(
        closedOldRule: RecurrenceRule,
        occurrenceIdsToDelete: List<String>,
        newSeries: TaskSeries,
        newRule: RecurrenceRule,
        newOccurrences: List<TaskOccurrence>,
        newReminders: List<Reminder>,
        newEvents: List<TaskEvent>,
    ) {
        database.withTransaction {
            recurrenceRuleDao.update(closedOldRule.toEntity())
            if (occurrenceIdsToDelete.isNotEmpty()) {
                taskOccurrenceDao.deleteByIds(occurrenceIdsToDelete)
            }
            taskSeriesDao.insert(newSeries.toEntity())
            recurrenceRuleDao.insert(newRule.toEntity())
            if (newOccurrences.isNotEmpty()) {
                val rowIds = taskOccurrenceDao.insertAllIgnoreDuplicates(newOccurrences.map { it.toEntity() })
                val insertedIds = newOccurrences.indices
                    .filter { rowIds[it] != -1L }
                    .map { newOccurrences[it].id }
                    .toSet()
                val remindersToInsert = newReminders.filter { it.occurrenceId in insertedIds }
                val eventsToInsert = newEvents.filter { it.occurrenceId in insertedIds }
                if (remindersToInsert.isNotEmpty()) {
                    reminderDao.upsertAll(remindersToInsert.map { it.toEntity() })
                }
                if (eventsToInsert.isNotEmpty()) {
                    taskEventDao.insertAll(eventsToInsert.map { it.toEntity() })
                }
            }
        }
    }

    override suspend fun updateEntireSeriesPreservingHistory(
        updatedSeries: TaskSeries,
        updatedRule: RecurrenceRule,
        occurrencesToUpdate: List<TaskOccurrence>,
        remindersToUpsert: List<Reminder>,
        occurrenceIdsToDelete: List<String>,
        newOccurrences: List<TaskOccurrence>,
        newReminders: List<Reminder>,
        newEvents: List<TaskEvent>,
    ) {
        database.withTransaction {
            taskSeriesDao.update(updatedSeries.toEntity())
            recurrenceRuleDao.update(updatedRule.toEntity())
            if (occurrenceIdsToDelete.isNotEmpty()) {
                taskOccurrenceDao.deleteByIds(occurrenceIdsToDelete)
            }
            if (occurrencesToUpdate.isNotEmpty()) {
                taskOccurrenceDao.updateAll(occurrencesToUpdate.map { it.toEntity() })
            }
            if (remindersToUpsert.isNotEmpty()) {
                reminderDao.upsertAll(remindersToUpsert.map { it.toEntity() })
            }
            if (newOccurrences.isNotEmpty()) {
                val rowIds = taskOccurrenceDao.insertAllIgnoreDuplicates(newOccurrences.map { it.toEntity() })
                val insertedIds = newOccurrences.indices
                    .filter { rowIds[it] != -1L }
                    .map { newOccurrences[it].id }
                    .toSet()
                val remindersToInsert = newReminders.filter { it.occurrenceId in insertedIds }
                val eventsToInsert = newEvents.filter { it.occurrenceId in insertedIds }
                if (remindersToInsert.isNotEmpty()) {
                    reminderDao.upsertAll(remindersToInsert.map { it.toEntity() })
                }
                if (eventsToInsert.isNotEmpty()) {
                    taskEventDao.insertAll(eventsToInsert.map { it.toEntity() })
                }
            }
        }
    }

    override suspend fun deleteThisAndFutureForSeries(
        closedSeries: TaskSeries,
        closedRule: RecurrenceRule,
        occurrenceIdsToDelete: List<String>,
    ) {
        database.withTransaction {
            taskSeriesDao.update(closedSeries.toEntity())
            recurrenceRuleDao.update(closedRule.toEntity())
            if (occurrenceIdsToDelete.isNotEmpty()) {
                taskOccurrenceDao.deleteByIds(occurrenceIdsToDelete)
            }
        }
    }

    override suspend fun deleteEntireSeries(
        seriesId: String,
        occurrenceIdsToDelete: List<String>,
    ) {
        database.withTransaction {
            if (occurrenceIdsToDelete.isNotEmpty()) {
                taskOccurrenceDao.deleteByIds(occurrenceIdsToDelete)
            }
            taskOccurrenceDao.deleteAllForSeries(seriesId)
            taskSeriesDao.deleteById(seriesId)
        }
    }
}
