package com.daymark.app.data.repository

import com.daymark.app.data.local.dao.ReminderDao
import com.daymark.app.data.mapper.toDomain
import com.daymark.app.data.mapper.toEntity
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.notification.ReminderWithOccurrenceDomain
import com.daymark.app.domain.repository.ReminderRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderRepositoryImpl @Inject constructor(
    private val reminderDao: ReminderDao,
) : ReminderRepository {

    override suspend fun getReminderForOccurrence(occurrenceId: String): Reminder? =
        reminderDao.getByOccurrenceId(occurrenceId)?.toDomain()

    override fun observeAllReminders(): Flow<List<Reminder>> =
        reminderDao.observeAllReminders().map { list -> list.map { it.toDomain() } }

    override fun observeScheduledReminders(): Flow<List<Reminder>> =
        reminderDao.observeScheduledReminders().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllRemindersWithOccurrences(): List<ReminderWithOccurrenceDomain> =
        reminderDao.getAllRemindersWithOccurrences().mapNotNull { item ->
            val occ = item.occurrence ?: return@mapNotNull null
            ReminderWithOccurrenceDomain(
                reminder = item.reminder.toDomain(),
                occurrence = occ.toDomain(),
            )
        }

    override suspend fun getRemindersBySeriesId(seriesId: String): List<Reminder> =
        reminderDao.getRemindersBySeriesId(seriesId).map { it.toDomain() }

    override suspend fun upsertReminder(reminder: Reminder) {
        reminderDao.upsert(reminder.toEntity())
    }

    override suspend fun updateReminderState(
        occurrenceId: String,
        state: ReminderScheduleState,
        scheduledTriggerEpochMs: Long?,
        updatedAtEpochMs: Long,
    ) {
        reminderDao.updateState(
            occurrenceId = occurrenceId,
            state = state,
            scheduledTriggerEpochMs = scheduledTriggerEpochMs,
            updatedAtEpochMs = updatedAtEpochMs,
        )
    }
}
