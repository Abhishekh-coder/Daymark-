package com.daymark.app.data.repository

import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.repository.ObsoleteAlarmCancelTarget
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.repository.ReminderRetryMetadata
import kotlinx.coroutines.flow.Flow
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    private val preferencesDataStore: UserPreferencesDataStore,
) : PreferencesRepository {

    override fun observePreferences(): Flow<UserPreferences> = preferencesDataStore.preferencesFlow

    override suspend fun setThemeMode(mode: ThemeMode) {
        preferencesDataStore.setThemeMode(mode)
    }

    override suspend fun setHapticsEnabled(enabled: Boolean) {
        preferencesDataStore.setHapticsEnabled(enabled)
    }

    override suspend fun setNotificationsEnabled(enabled: Boolean) {
        preferencesDataStore.setNotificationsEnabled(enabled)
    }

    override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) {
        preferencesDataStore.setDefaultLeadTime(leadTime)
    }

    override suspend fun setDailyOverdueSummaryTime(time: LocalTime) {
        preferencesDataStore.setDailyOverdueSummaryTime(time)
    }

    override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) {
        preferencesDataStore.setSoundAndVibrationEnabled(enabled)
    }

    override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) {
        preferencesDataStore.setQuickCompleteActionEnabled(enabled)
    }

    override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) {
        preferencesDataStore.updateProfile(displayName, dailyTaskTarget, photoUri)
    }

    override suspend fun setCloudSyncEnabled(enabled: Boolean) {
        preferencesDataStore.setCloudSyncEnabled(enabled)
    }

    override suspend fun replacePreferences(preferences: UserPreferences) {
        preferencesDataStore.replacePreferences(preferences)
    }

    override suspend fun getPendingObsoleteAlarmCancels(): List<ObsoleteAlarmCancelTarget> =
        preferencesDataStore.getPendingObsoleteAlarmCancels()

    override suspend fun enqueuePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {
        preferencesDataStore.enqueuePendingObsoleteAlarmCancels(targets)
    }

    override suspend fun removePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {
        preferencesDataStore.removePendingObsoleteAlarmCancels(targets)
    }

    override suspend fun getReminderRetryMetadata(): Map<String, ReminderRetryMetadata> =
        preferencesDataStore.getReminderRetryMetadata()

    override suspend fun upsertReminderRetryMetadata(metadata: ReminderRetryMetadata) {
        preferencesDataStore.upsertReminderRetryMetadata(metadata)
    }

    override suspend fun clearReminderRetryMetadata(occurrenceId: String) {
        preferencesDataStore.clearReminderRetryMetadata(occurrenceId)
    }

    override suspend fun retainReminderRetryMetadataForIds(validOccurrenceIds: Set<String>) {
        preferencesDataStore.retainReminderRetryMetadataForIds(validOccurrenceIds)
    }
}
