package com.daymark.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.daymark.app.data.local.entities.RecurrenceRuleEntity
import java.time.LocalDate

@Dao
interface RecurrenceRuleDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(rule: RecurrenceRuleEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(rules: List<RecurrenceRuleEntity>)

    @Query("SELECT * FROM recurrence_rules ORDER BY startDateLocal ASC")
    suspend fun getAll(): List<RecurrenceRuleEntity>

    @Query("DELETE FROM recurrence_rules")
    suspend fun deleteAll()

    @Update
    suspend fun update(rule: RecurrenceRuleEntity)

    @Query("SELECT * FROM recurrence_rules WHERE seriesId = :seriesId")
    suspend fun getBySeriesId(seriesId: String): RecurrenceRuleEntity?

    @Query(
        """
        UPDATE recurrence_rules
        SET generatedThroughDateLocal = :generatedThroughDateLocal,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :ruleId
        """,
    )
    suspend fun updateGeneratedThrough(
        ruleId: String,
        generatedThroughDateLocal: LocalDate,
        updatedAtEpochMs: Long,
    )
}
