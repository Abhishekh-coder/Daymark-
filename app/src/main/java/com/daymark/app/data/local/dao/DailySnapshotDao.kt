package com.daymark.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.daymark.app.data.local.entities.DailySnapshotEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface DailySnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: DailySnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(snapshots: List<DailySnapshotEntity>)

    @Query("DELETE FROM daily_snapshots")
    suspend fun deleteAll()

    @Query("SELECT * FROM daily_snapshots WHERE dateLocal = :dateLocal")
    suspend fun getByDate(dateLocal: LocalDate): DailySnapshotEntity?

    @Query(
        """
        SELECT * FROM daily_snapshots
        WHERE dateLocal BETWEEN :startDate AND :endDate
        ORDER BY dateLocal ASC
        """,
    )
    fun observeRange(startDate: LocalDate, endDate: LocalDate): Flow<List<DailySnapshotEntity>>

    @Query("SELECT * FROM daily_snapshots ORDER BY dateLocal DESC")
    fun observeAllSnapshots(): Flow<List<DailySnapshotEntity>>

    @Query("SELECT * FROM daily_snapshots ORDER BY dateLocal DESC")
    suspend fun getAllSnapshots(): List<DailySnapshotEntity>
}
