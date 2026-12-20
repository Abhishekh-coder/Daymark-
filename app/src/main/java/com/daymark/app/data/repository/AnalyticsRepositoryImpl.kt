package com.daymark.app.data.repository

import androidx.room.withTransaction
import com.daymark.app.data.local.dao.DailySnapshotDao
import com.daymark.app.data.local.dao.TaskEventDao
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.mapper.toDomain
import com.daymark.app.data.mapper.toEntity
import com.daymark.app.domain.model.DailySnapshot
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.repository.AnalyticsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnalyticsRepositoryImpl @Inject constructor(
    private val database: DaymarkDatabase,
    private val taskEventDao: TaskEventDao,
    private val dailySnapshotDao: DailySnapshotDao,
) : AnalyticsRepository {

    override fun observeEventsInDateRange(
        startDate: LocalDate,
        endDate: LocalDate,
    ): Flow<List<TaskEvent>> =
        taskEventDao.observeEventsInDateRange(startDate, endDate).map { list ->
            list.map { it.toDomain() }
        }

    override fun observeAllEvents(): Flow<List<TaskEvent>> =
        taskEventDao.observeAllEvents().map { list ->
            list.map { it.toDomain() }
        }

    override fun observeSnapshotsInRange(
        startDate: LocalDate,
        endDate: LocalDate,
    ): Flow<List<DailySnapshot>> =
        dailySnapshotDao.observeRange(startDate, endDate).map { list ->
            list.map { it.toDomain() }
        }

    override fun observeAllSnapshots(): Flow<List<DailySnapshot>> =
        dailySnapshotDao.observeAllSnapshots().map { list ->
            list.map { it.toDomain() }
        }

    override suspend fun getAllEvents(): List<TaskEvent> =
        taskEventDao.getAllEvents().map { it.toDomain() }

    override suspend fun getAllSnapshots(): List<DailySnapshot> =
        dailySnapshotDao.getAllSnapshots().map { it.toDomain() }

    override suspend fun getEventsForOccurrence(occurrenceId: String): List<TaskEvent> =
        taskEventDao.getEventsForOccurrence(occurrenceId).map { it.toDomain() }

    override suspend fun getSnapshot(dateLocal: LocalDate): DailySnapshot? =
        dailySnapshotDao.getByDate(dateLocal)?.toDomain()

    override suspend fun upsertDailySnapshot(snapshot: DailySnapshot) {
        dailySnapshotDao.upsert(snapshot.toEntity())
    }

    override suspend fun upsertDailySnapshots(snapshots: List<DailySnapshot>) {
        if (snapshots.isNotEmpty()) {
            dailySnapshotDao.upsertAll(snapshots.map { it.toEntity() })
        }
    }

    override suspend fun <T> runInTransaction(block: suspend () -> T): T =
        database.withTransaction { block() }
}
