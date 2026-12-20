package com.daymark.app.domain.repository

import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.notification.ReminderWithOccurrenceDomain
import kotlinx.coroutines.flow.Flow

interface ReminderRepository {
    suspend fun getReminderForOccurrence(occurrenceId: String): Reminder?
    fun observeAllReminders(): Flow<List<Reminder>>
    fun observeScheduledReminders(): Flow<List<Reminder>>
    suspend fun getAllRemindersWithOccurrences(): List<ReminderWithOccurrenceDomain>
    suspend fun getRemindersBySeriesId(seriesId: String): List<Reminder>
    suspend fun upsertReminder(reminder: Reminder)
    suspend fun updateReminderState(
        occurrenceId: String,
        state: ReminderScheduleState,
        scheduledTriggerEpochMs: Long?,
        updatedAtEpochMs: Long,
    )
}
