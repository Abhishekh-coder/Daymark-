package com.daymark.app.domain.repository

import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import java.time.LocalTime

data class ObsoleteAlarmCancelTarget(
    val occurrenceId: String,
    val alarmRequestCode: Int,
)

data class ReminderRetryMetadata(
    val occurrenceId: String,
    val retryCount: Int,
    val lastAttemptEpochMs: Long,
)

interface PreferencesRepository {
    fun observePreferences(): Flow<UserPreferences>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setHapticsEnabled(enabled: Boolean)
    suspend fun setNotificationsEnabled(enabled: Boolean)
    suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime)
    suspend fun setDailyOverdueSummaryTime(time: LocalTime)
    suspend fun setSoundAndVibrationEnabled(enabled: Boolean)
    suspend fun setQuickCompleteActionEnabled(enabled: Boolean)
    suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?)
    suspend fun setCloudSyncEnabled(enabled: Boolean)
    suspend fun replacePreferences(preferences: UserPreferences)
    suspend fun getPendingObsoleteAlarmCancels(): List<ObsoleteAlarmCancelTarget> = emptyList()
    suspend fun enqueuePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {}
    suspend fun removePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {}
    suspend fun getReminderRetryMetadata(): Map<String, ReminderRetryMetadata> = emptyMap()
    suspend fun upsertReminderRetryMetadata(metadata: ReminderRetryMetadata) {}
    suspend fun clearReminderRetryMetadata(occurrenceId: String) {}
    suspend fun retainReminderRetryMetadataForIds(validOccurrenceIds: Set<String>) {}
}
