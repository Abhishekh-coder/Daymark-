package com.daymark.app.domain.repository

import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceRule
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.model.TaskOccurrenceDetails
import com.daymark.app.domain.model.TaskSeries
import kotlinx.coroutines.flow.Flow

interface TaskRepository {
    fun observeActiveOccurrences(): Flow<List<TaskOccurrence>>
    fun observeArchivedOccurrences(): Flow<List<TaskOccurrence>>
    fun observeAllOccurrencesIncludingArchived(): Flow<List<TaskOccurrence>>
    suspend fun getAllOccurrencesIncludingArchived(): List<TaskOccurrence>
    fun observeOccurrenceDetails(occurrenceId: String): Flow<TaskOccurrenceDetails?>
    fun observeEventsForOccurrence(occurrenceId: String): Flow<List<TaskEvent>>

    suspend fun getOccurrenceById(occurrenceId: String): TaskOccurrence?
    suspend fun getOccurrenceDetails(occurrenceId: String): TaskOccurrenceDetails?

    suspend fun createOneTimeTask(
        occurrence: TaskOccurrence,
        reminder: Reminder?,
        initialEvent: TaskEvent,
    )

    suspend fun createRecurringSeries(
        series: TaskSeries,
        rule: RecurrenceRule,
        initialOccurrences: List<TaskOccurrence>,
        reminders: List<Reminder>,
        initialEvents: List<TaskEvent>,
    )

    suspend fun updateOccurrenceWithEvent(
        occurrence: TaskOccurrence,
        reminder: Reminder?,
        event: TaskEvent,
    )

    suspend fun archiveOccurrence(
        occurrenceId: String,
        archivedStatus: OccurrenceStatus,
        preArchiveStatus: OccurrenceStatus,
        wasEverOverdue: Boolean,
        archivedAtEpochMs: Long,
        events: List<TaskEvent>,
    )

    suspend fun restoreOccurrence(
        occurrenceId: String,
        restoredStatus: OccurrenceStatus,
        updatedAtEpochMs: Long,
        event: TaskEvent,
    )

    suspend fun markOccurrencesMissedWithEvents(
        updatedOccurrences: List<TaskOccurrence>,
        missedEvents: List<TaskEvent>,
    )

    suspend fun deleteOccurrencePermanently(occurrenceId: String)

    suspend fun <T> runInTransaction(block: suspend () -> T): T
}
