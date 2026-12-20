package com.daymark.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.daymark.app.data.local.entities.TaskEventEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface TaskEventDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: TaskEventEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(events: List<TaskEventEntity>)

    @Query("DELETE FROM task_events")
    suspend fun deleteAll()

    @Query("SELECT * FROM task_events WHERE occurrenceId = :occurrenceId ORDER BY occurredAtEpochMs DESC")
    fun observeEventsForOccurrence(occurrenceId: String): Flow<List<TaskEventEntity>>

    @Query("SELECT * FROM task_events WHERE occurrenceId = :occurrenceId ORDER BY occurredAtEpochMs DESC")
    suspend fun getEventsForOccurrence(occurrenceId: String): List<TaskEventEntity>

    @Query(
        """
        SELECT * FROM task_events
        WHERE localDateKey BETWEEN :startDate AND :endDate
        ORDER BY occurredAtEpochMs DESC
        """,
    )
    fun observeEventsInDateRange(startDate: LocalDate, endDate: LocalDate): Flow<List<TaskEventEntity>>

    @Query("SELECT * FROM task_events ORDER BY occurredAtEpochMs DESC")
    fun observeAllEvents(): Flow<List<TaskEventEntity>>

    @Query("SELECT * FROM task_events ORDER BY occurredAtEpochMs DESC")
    suspend fun getAllEvents(): List<TaskEventEntity>
}
