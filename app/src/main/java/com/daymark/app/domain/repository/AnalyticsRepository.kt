package com.daymark.app.domain.repository

import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.TaskEvent
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

interface AnalyticsRepository {
    fun observeEventsInDateRange(startDate: LocalDate, endDate: LocalDate): Flow<List<TaskEvent>>
    fun observeAllEvents(): Flow<List<TaskEvent>>
    fun observeSnapshotsInRange(startDate: LocalDate, endDate: LocalDate): Flow<List<DailySnapshot>>
    fun observeAllSnapshots(): Flow<List<DailySnapshot>>
    suspend fun getAllEvents(): List<TaskEvent>
    suspend fun getAllSnapshots(): List<DailySnapshot>
    suspend fun getEventsForOccurrence(occurrenceId: String): List<TaskEvent>
    suspend fun getSnapshot(dateLocal: LocalDate): DailySnapshot?
    suspend fun upsertDailySnapshot(snapshot: DailySnapshot)
    suspend fun upsertDailySnapshots(snapshots: List<DailySnapshot>)
    suspend fun <T> runInTransaction(block: suspend () -> T): T
}
