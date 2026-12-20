package com.daymark.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.data.local.entities.ReminderWithOccurrence
import com.daymark.app.domain.model.ReminderScheduleState
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ReminderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(reminders: List<ReminderEntity>)

    @Query("SELECT * FROM reminders")
    suspend fun getAll(): List<ReminderEntity>

    @Query("DELETE FROM reminders")
    suspend fun deleteAll()

    @Query("SELECT * FROM reminders WHERE occurrenceId = :occurrenceId")
    suspend fun getByOccurrenceId(occurrenceId: String): ReminderEntity?

    @Query("SELECT * FROM reminders")
    fun observeAllReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE scheduleState IN ('SCHEDULED', 'INEXACT_FALLBACK') AND isEnabled = 1")
    fun observeScheduledReminders(): Flow<List<ReminderEntity>>

    @Transaction
    @Query("SELECT * FROM reminders")
    suspend fun getAllRemindersWithOccurrences(): List<ReminderWithOccurrence>

    @Query(
        """
        SELECT r.* FROM reminders r
        INNER JOIN task_occurrences o ON r.occurrenceId = o.id
        WHERE o.seriesId = :seriesId
        """,
    )
    suspend fun getRemindersBySeriesId(seriesId: String): List<ReminderEntity>

    @Query(
        """
        UPDATE reminders
        SET scheduleState = :state,
            scheduledTriggerEpochMs = :scheduledTriggerEpochMs,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE occurrenceId = :occurrenceId
        """,
    )
    suspend fun updateState(
        occurrenceId: String,
        state: ReminderScheduleState,
        scheduledTriggerEpochMs: Long?,
        updatedAtEpochMs: Long,
    )
}
