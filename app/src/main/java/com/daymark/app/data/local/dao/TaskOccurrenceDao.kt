package com.daymark.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.local.entities.TaskOccurrenceWithDetails
import com.daymark.app.domain.model.OccurrenceStatus
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface TaskOccurrenceDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(occurrence: TaskOccurrenceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAllAbort(occurrences: List<TaskOccurrenceEntity>)

    @Query("DELETE FROM task_occurrences")
    suspend fun deleteAll()

    /**
     * Used exclusively by idempotent recurrence horizon generation so duplicate
     * (seriesId, occurrenceDateLocal) slots are safely ignored without aborting.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnoreDuplicates(occurrences: List<TaskOccurrenceEntity>): List<Long>

    @Update
    suspend fun update(occurrence: TaskOccurrenceEntity)

    @Query("SELECT * FROM task_occurrences WHERE id = :occurrenceId")
    suspend fun getById(occurrenceId: String): TaskOccurrenceEntity?

    @Transaction
    @Query("SELECT * FROM task_occurrences WHERE id = :occurrenceId")
    fun observeDetailsById(occurrenceId: String): Flow<TaskOccurrenceWithDetails?>

    @Transaction
    @Query("SELECT * FROM task_occurrences WHERE id = :occurrenceId")
    suspend fun getDetailsById(occurrenceId: String): TaskOccurrenceWithDetails?

    @Query("SELECT * FROM task_occurrences WHERE isArchived = 0 ORDER BY dueDateLocal ASC, createdAtEpochMs ASC")
    fun observeActiveOccurrences(): Flow<List<TaskOccurrenceEntity>>

    @Query("SELECT * FROM task_occurrences WHERE isArchived = 1 ORDER BY archivedAtEpochMs DESC")
    fun observeArchivedOccurrences(): Flow<List<TaskOccurrenceEntity>>

    @Query("SELECT * FROM task_occurrences ORDER BY dueDateLocal ASC, createdAtEpochMs ASC")
    fun observeAllOccurrencesIncludingArchived(): Flow<List<TaskOccurrenceEntity>>

    @Query("SELECT * FROM task_occurrences ORDER BY dueDateLocal ASC, createdAtEpochMs ASC")
    suspend fun getAllOccurrencesIncludingArchived(): List<TaskOccurrenceEntity>

    @Query("SELECT occurrenceDateLocal FROM task_occurrences WHERE seriesId = :seriesId AND occurrenceDateLocal IS NOT NULL")
    suspend fun getExistingSlotsForSeries(seriesId: String): List<LocalDate>

    @Query("SELECT occurrenceDateLocal FROM task_occurrences WHERE rootSeriesId = :rootSeriesId AND occurrenceDateLocal IS NOT NULL")
    suspend fun getExistingSlotsForLineage(rootSeriesId: String): List<LocalDate>

    @Query("SELECT * FROM task_occurrences WHERE seriesId = :seriesId ORDER BY occurrenceDateLocal ASC")
    suspend fun getOccurrencesForSeries(seriesId: String): List<TaskOccurrenceEntity>

    @Update
    suspend fun updateAll(occurrences: List<TaskOccurrenceEntity>)

    @Query("DELETE FROM task_occurrences WHERE id IN (:occurrenceIds)")
    suspend fun deleteByIds(occurrenceIds: List<String>)

    @Query("DELETE FROM task_occurrences WHERE seriesId = :seriesId")
    suspend fun deleteAllForSeries(seriesId: String)

    @Query(
        """
        UPDATE task_occurrences
        SET isArchived = 1,
            archivedAtEpochMs = :archivedAtEpochMs,
            status = :archivedStatus,
            preArchiveStatus = :preArchiveStatus,
            wasEverOverdue = :wasEverOverdue,
            updatedAtEpochMs = :archivedAtEpochMs
        WHERE id = :occurrenceId
        """,
    )
    suspend fun archiveOccurrence(
        occurrenceId: String,
        archivedStatus: OccurrenceStatus,
        preArchiveStatus: OccurrenceStatus,
        wasEverOverdue: Boolean,
        archivedAtEpochMs: Long,
    )

    @Query(
        """
        UPDATE task_occurrences
        SET isArchived = 0,
            archivedAtEpochMs = NULL,
            status = :restoredStatus,
            preArchiveStatus = NULL,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :occurrenceId
        """,
    )
    suspend fun restoreOccurrence(
        occurrenceId: String,
        restoredStatus: OccurrenceStatus,
        updatedAtEpochMs: Long,
    )

    @Query("DELETE FROM task_occurrences WHERE id = :occurrenceId")
    suspend fun deleteById(occurrenceId: String)
}
