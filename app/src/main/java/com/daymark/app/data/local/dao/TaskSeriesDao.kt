package com.daymark.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.daymark.app.data.local.entities.TaskSeriesEntity
import com.daymark.app.data.local.entities.TaskSeriesWithRule
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskSeriesDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(series: TaskSeriesEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(series: List<TaskSeriesEntity>)

    @Query("SELECT * FROM task_series ORDER BY createdAtEpochMs ASC")
    suspend fun getAll(): List<TaskSeriesEntity>

    @Query("DELETE FROM task_series")
    suspend fun deleteAll()

    @Update
    suspend fun update(series: TaskSeriesEntity)

    @Query("SELECT * FROM task_series WHERE id = :seriesId")
    suspend fun getById(seriesId: String): TaskSeriesEntity?

    @Transaction
    @Query(
        """
        SELECT ts.* FROM task_series ts
        INNER JOIN recurrence_rules rr ON ts.id = rr.seriesId
        WHERE ts.isActive = 1 AND rr.isEnabled = 1
        """,
    )
    fun observeEnabledSeriesWithRules(): Flow<List<TaskSeriesWithRule>>

    @Transaction
    @Query(
        """
        SELECT ts.* FROM task_series ts
        INNER JOIN recurrence_rules rr ON ts.id = rr.seriesId
        WHERE ts.isActive = 1 AND rr.isEnabled = 1
        """,
    )
    suspend fun getEnabledSeriesWithRules(): List<TaskSeriesWithRule>

    @Transaction
    @Query("SELECT * FROM task_series")
    fun observeAllSeriesWithRules(): Flow<List<TaskSeriesWithRule>>

    @Transaction
    @Query("SELECT * FROM task_series WHERE id = :seriesId")
    suspend fun getSeriesWithRule(seriesId: String): TaskSeriesWithRule?

    @Query("DELETE FROM task_series WHERE id = :seriesId")
    suspend fun deleteById(seriesId: String)
}
