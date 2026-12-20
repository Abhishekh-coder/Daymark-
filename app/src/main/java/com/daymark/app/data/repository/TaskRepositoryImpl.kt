package com.daymark.app.data.repository

import androidx.room.withTransaction
import com.daymark.app.data.local.dao.RecurrenceRuleDao
import com.daymark.app.data.local.dao.ReminderDao
import com.daymark.app.data.local.dao.TaskEventDao
import com.daymark.app.data.local.dao.TaskOccurrenceDao
import com.daymark.app.data.local.dao.TaskSeriesDao
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.mapper.toDomain
import com.daymark.app.data.mapper.toEntity
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskOccurrenceDetails
import com.daymark.app.domain.model.TaskSeries
import com.daymark.app.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaskRepositoryImpl @Inject constructor(
    private val database: DaymarkDatabase,
    private val taskOccurrenceDao: TaskOccurrenceDao,
    private val taskSeriesDao: TaskSeriesDao,
    private val recurrenceRuleDao: RecurrenceRuleDao,
    private val taskEventDao: TaskEventDao,
    private val reminderDao: ReminderDao,
) : TaskRepository {

    override fun observeActiveOccurrences(): Flow<List<TaskOccurrence>> =
        taskOccurrenceDao.observeActiveOccurrences().map { entities ->
            entities.map { it.toDomain() }
        }

    override fun observeArchivedOccurrences(): Flow<List<TaskOccurrence>> =
        taskOccurrenceDao.observeArchivedOccurrences().map { entities ->
            entities.map { it.toDomain() }
        }

    override fun observeAllOccurrencesIncludingArchived(): Flow<List<TaskOccurrence>> =
        taskOccurrenceDao.observeAllOccurrencesIncludingArchived().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getAllOccurrencesIncludingArchived(): List<TaskOccurrence> =
        taskOccurrenceDao.getAllOccurrencesIncludingArchived().map { it.toDomain() }

    override fun observeOccurrenceDetails(occurrenceId: String): Flow<TaskOccurrenceDetails?> =
        taskOccurrenceDao.observeDetailsById(occurrenceId).map { it?.toDomain() }

    override fun observeEventsForOccurrence(occurrenceId: String): Flow<List<TaskEvent>> =
        taskEventDao.observeEventsForOccurrence(occurrenceId).map { list ->
            list.map { it.toDomain() }
        }

    override suspend fun getOccurrenceById(occurrenceId: String): TaskOccurrence? =
        taskOccurrenceDao.getById(occurrenceId)?.toDomain()

    override suspend fun getOccurrenceDetails(occurrenceId: String): TaskOccurrenceDetails? =
        taskOccurrenceDao.getDetailsById(occurrenceId)?.toDomain()

    override suspend fun createOneTimeTask(
        occurrence: TaskOccurrence,
        reminder: Reminder?,
        initialEvent: TaskEvent,
    ) {
        database.withTransaction {
            taskOccurrenceDao.insert(occurrence.toEntity())
            if (reminder != null) {
                reminderDao.upsert(reminder.toEntity())
            }
            taskEventDao.insert(initialEvent.toEntity())
        }
    }

    override suspend fun createRecurringSeries(
        series: TaskSeries,
        rule: RecurrenceRule,
        initialOccurrences: List<TaskOccurrence>,
        reminders: List<Reminder>,
        initialEvents: List<TaskEvent>,
    ) {
        database.withTransaction {
            taskSeriesDao.insert(series.toEntity())
            recurrenceRuleDao.insert(rule.toEntity())
            if (initialOccurrences.isNotEmpty()) {
                val rowIds = taskOccurrenceDao.insertAllIgnoreDuplicates(initialOccurrences.map { it.toEntity() })
                val insertedIds = initialOccurrences.indices
                    .filter { rowIds[it] != -1L }
                    .map { initialOccurrences[it].id }
                    .toSet()
                val remindersToInsert = reminders.filter { it.occurrenceId in insertedIds }
                val eventsToInsert = initialEvents.filter { it.occurrenceId in insertedIds }
                if (remindersToInsert.isNotEmpty()) {
                    reminderDao.upsertAll(remindersToInsert.map { it.toEntity() })
                }
                if (eventsToInsert.isNotEmpty()) {
                    taskEventDao.insertAll(eventsToInsert.map { it.toEntity() })
                }
            }
        }
    }

    override suspend fun updateOccurrenceWithEvent(
        occurrence: TaskOccurrence,
        reminder: Reminder?,
        event: TaskEvent,
    ) {
        database.withTransaction {
            taskOccurrenceDao.update(occurrence.toEntity())
            if (reminder != null) {
                reminderDao.upsert(reminder.toEntity())
            }
            taskEventDao.insert(event.toEntity())
        }
    }

    override suspend fun archiveOccurrence(
        occurrenceId: String,
        archivedStatus: OccurrenceStatus,
        preArchiveStatus: OccurrenceStatus,
        wasEverOverdue: Boolean,
        archivedAtEpochMs: Long,
        events: List<TaskEvent>,
    ) {
        database.withTransaction {
            taskOccurrenceDao.archiveOccurrence(
                occurrenceId = occurrenceId,
                archivedStatus = archivedStatus,
                preArchiveStatus = preArchiveStatus,
                wasEverOverdue = wasEverOverdue,
                archivedAtEpochMs = archivedAtEpochMs,
            )
            reminderDao.updateState(
                occurrenceId = occurrenceId,
                state = ReminderScheduleState.CANCELLED,
                scheduledTriggerEpochMs = null,
                updatedAtEpochMs = archivedAtEpochMs,
            )
            if (events.isNotEmpty()) {
                taskEventDao.insertAll(events.map { it.toEntity() })
            }
        }
    }

    override suspend fun restoreOccurrence(
        occurrenceId: String,
        restoredStatus: OccurrenceStatus,
        updatedAtEpochMs: Long,
        event: TaskEvent,
    ) {
        database.withTransaction {
            taskOccurrenceDao.restoreOccurrence(
                occurrenceId = occurrenceId,
                restoredStatus = restoredStatus,
                updatedAtEpochMs = updatedAtEpochMs,
            )
            taskEventDao.insert(event.toEntity())
        }
    }

    override suspend fun markOccurrencesMissedWithEvents(
        updatedOccurrences: List<TaskOccurrence>,
        missedEvents: List<TaskEvent>,
    ) {
        if (updatedOccurrences.isEmpty() && missedEvents.isEmpty()) return
        database.withTransaction {
            if (updatedOccurrences.isNotEmpty()) {
                taskOccurrenceDao.updateAll(updatedOccurrences.map { it.toEntity() })
            }
            if (missedEvents.isNotEmpty()) {
                taskEventDao.insertAll(missedEvents.map { it.toEntity() })
            }
        }
    }

    override suspend fun deleteOccurrencePermanently(occurrenceId: String) {
        database.withTransaction {
            taskOccurrenceDao.deleteById(occurrenceId)
        }
    }

    override suspend fun <T> runInTransaction(block: suspend () -> T): T =
        database.withTransaction { block() }
}
