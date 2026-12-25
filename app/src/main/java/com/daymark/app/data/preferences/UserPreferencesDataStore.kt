package com.daymark.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.repository.ObsoleteAlarmCancelTarget
import com.daymark.app.domain.repository.ReminderRetryMetadata
import com.daymark.app.domain.update.UpdatePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserPreferencesDataStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val DEFAULT_LEAD_TIME = stringPreferencesKey("default_lead_time")
        val OVERDUE_SUMMARY_TIME = stringPreferencesKey("overdue_summary_time")
        val SOUND_AND_VIBRATION = booleanPreferencesKey("sound_and_vibration")
        val QUICK_COMPLETE_ACTION = booleanPreferencesKey("quick_complete_action")
        val PROFILE_DISPLAY_NAME = stringPreferencesKey("profile_display_name")
        val PROFILE_PHOTO_URI = stringPreferencesKey("profile_photo_uri")
        val DAILY_TASK_TARGET = intPreferencesKey("daily_task_target")
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val PENDING_OBSOLETE_ALARM_CANCELS = stringSetPreferencesKey("pending_obsolete_alarm_cancels")
        val REMINDER_RETRY_METADATA = stringSetPreferencesKey("reminder_retry_metadata")
        val LAST_UPDATE_CHECK_EPOCH_MS = longPreferencesKey("last_update_check_epoch_ms")
        val DISMISSED_UPDATE_VERSION_CODE = intPreferencesKey("dismissed_update_version_code")
    }

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UserPreferences(
                themeMode = prefs[Keys.THEME_MODE]
                    ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                    ?: ThemeMode.SYSTEM,
                hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
                notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
                defaultLeadTime = prefs[Keys.DEFAULT_LEAD_TIME]
                    ?.let { runCatching { ReminderLeadTime.valueOf(it) }.getOrNull() }
                    ?: ReminderLeadTime.FIFTEEN_MINUTES,
                dailyOverdueSummaryTimeLocal = prefs[Keys.OVERDUE_SUMMARY_TIME]
                    ?.let { runCatching { LocalTime.parse(it, DateTimeFormatter.ISO_LOCAL_TIME) }.getOrNull() }
                    ?: LocalTime.of(8, 30),
                soundAndVibrationEnabled = prefs[Keys.SOUND_AND_VIBRATION] ?: true,
                quickCompleteActionEnabled = prefs[Keys.QUICK_COMPLETE_ACTION] ?: true,
                profileDisplayName = prefs[Keys.PROFILE_DISPLAY_NAME] ?: "",
                profilePhotoUri = prefs[Keys.PROFILE_PHOTO_URI],
                dailyTaskTarget = (prefs[Keys.DAILY_TASK_TARGET] ?: 6).coerceIn(1, 30),
                cloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) {
        dataStore.edit { it[Keys.DEFAULT_LEAD_TIME] = leadTime.name }
    }

    suspend fun setDailyOverdueSummaryTime(time: LocalTime) {
        dataStore.edit { it[Keys.OVERDUE_SUMMARY_TIME] = time.format(DateTimeFormatter.ISO_LOCAL_TIME) }
    }

    suspend fun setSoundAndVibrationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SOUND_AND_VIBRATION] = enabled }
    }

    suspend fun setQuickCompleteActionEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.QUICK_COMPLETE_ACTION] = enabled }
    }

    suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) {
        dataStore.edit { prefs ->
            prefs[Keys.PROFILE_DISPLAY_NAME] = displayName.trim()
            prefs[Keys.DAILY_TASK_TARGET] = dailyTaskTarget.coerceIn(1, 30)
            if (photoUri != null) {
                prefs[Keys.PROFILE_PHOTO_URI] = photoUri
            } else {
                prefs.remove(Keys.PROFILE_PHOTO_URI)
            }
        }
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.CLOUD_SYNC_ENABLED] = enabled }
    }

    suspend fun replacePreferences(preferences: UserPreferences) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = preferences.themeMode.name
            prefs[Keys.HAPTICS_ENABLED] = preferences.hapticsEnabled
            prefs[Keys.NOTIFICATIONS_ENABLED] = preferences.notificationsEnabled
            prefs[Keys.DEFAULT_LEAD_TIME] = preferences.defaultLeadTime.name
            prefs[Keys.OVERDUE_SUMMARY_TIME] =
                preferences.dailyOverdueSummaryTimeLocal.format(DateTimeFormatter.ISO_LOCAL_TIME)
            prefs[Keys.SOUND_AND_VIBRATION] = preferences.soundAndVibrationEnabled
            prefs[Keys.QUICK_COMPLETE_ACTION] = preferences.quickCompleteActionEnabled
            prefs[Keys.PROFILE_DISPLAY_NAME] = preferences.profileDisplayName.trim()
            if (!preferences.profilePhotoUri.isNullOrBlank()) {
                prefs[Keys.PROFILE_PHOTO_URI] = preferences.profilePhotoUri
            } else {
                prefs.remove(Keys.PROFILE_PHOTO_URI)
            }
            prefs[Keys.DAILY_TASK_TARGET] = preferences.dailyTaskTarget.coerceIn(1, 30)
            // Keep V1 offline-first default unless explicitly enabled later
            prefs[Keys.CLOUD_SYNC_ENABLED] = preferences.cloudSyncEnabled
            // Clear retry metadata from any prior database during Replace restore.
            prefs.remove(Keys.REMINDER_RETRY_METADATA)
            // Preserve PENDING_OBSOLETE_ALARM_CANCELS so interrupted Replace cleanup survives preference writes.
        }
    }

    suspend fun getPendingObsoleteAlarmCancels(): List<ObsoleteAlarmCancelTarget> {
        val rawSet = dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()[Keys.PENDING_OBSOLETE_ALARM_CANCELS]
            .orEmpty()
        return rawSet.mapNotNull { encoded ->
            val parts = encoded.split('|', limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val requestCode = parts[0].toIntOrNull() ?: return@mapNotNull null
            ObsoleteAlarmCancelTarget(
                occurrenceId = parts[1],
                alarmRequestCode = requestCode,
            )
        }
    }

    suspend fun enqueuePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {
        if (targets.isEmpty()) return
        val encodedTargets = targets.map { "${it.alarmRequestCode}|${it.occurrenceId}" }
        dataStore.edit { prefs ->
            val current = prefs[Keys.PENDING_OBSOLETE_ALARM_CANCELS].orEmpty()
            prefs[Keys.PENDING_OBSOLETE_ALARM_CANCELS] = current + encodedTargets
        }
    }

    suspend fun removePendingObsoleteAlarmCancels(targets: List<ObsoleteAlarmCancelTarget>) {
        if (targets.isEmpty()) return
        val encodedTargets = targets.mapTo(mutableSetOf()) { "${it.alarmRequestCode}|${it.occurrenceId}" }
        dataStore.edit { prefs ->
            val remaining = prefs[Keys.PENDING_OBSOLETE_ALARM_CANCELS].orEmpty() - encodedTargets
            if (remaining.isEmpty()) {
                prefs.remove(Keys.PENDING_OBSOLETE_ALARM_CANCELS)
            } else {
                prefs[Keys.PENDING_OBSOLETE_ALARM_CANCELS] = remaining
            }
        }
    }

    suspend fun getReminderRetryMetadata(): Map<String, ReminderRetryMetadata> {
        val rawSet = dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()[Keys.REMINDER_RETRY_METADATA]
            .orEmpty()
        return buildMap {
            for (encoded in rawSet) {
                val parts = encoded.split('|')
                if (parts.size != 3) continue
                val count = parts[1].toIntOrNull() ?: continue
                val lastAttempt = parts[2].toLongOrNull() ?: continue
                put(parts[0], ReminderRetryMetadata(parts[0], count, lastAttempt))
            }
        }
    }

    suspend fun upsertReminderRetryMetadata(metadata: ReminderRetryMetadata) {
        dataStore.edit { prefs ->
            val filtered = prefs[Keys.REMINDER_RETRY_METADATA].orEmpty()
                .filterNot { it.startsWith("${metadata.occurrenceId}|") }
                .toMutableSet()
            filtered.add("${metadata.occurrenceId}|${metadata.retryCount}|${metadata.lastAttemptEpochMs}")
            prefs[Keys.REMINDER_RETRY_METADATA] = filtered
        }
    }

    suspend fun clearReminderRetryMetadata(occurrenceId: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.REMINDER_RETRY_METADATA].orEmpty()
            val remaining = current.filterNot { it.startsWith("$occurrenceId|") }.toSet()
            if (remaining.isEmpty()) {
                prefs.remove(Keys.REMINDER_RETRY_METADATA)
            } else {
                prefs[Keys.REMINDER_RETRY_METADATA] = remaining
            }
        }
    }

    suspend fun retainReminderRetryMetadataForIds(validOccurrenceIds: Set<String>) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.REMINDER_RETRY_METADATA].orEmpty()
            if (current.isEmpty()) return@edit
            val retained = current.filter { encoded ->
                val occId = encoded.substringBefore('|', "")
                occId in validOccurrenceIds
            }.toSet()
            if (retained.isEmpty()) {
                prefs.remove(Keys.REMINDER_RETRY_METADATA)
            } else {
                prefs[Keys.REMINDER_RETRY_METADATA] = retained
            }
        }
    }

    val updatePreferencesFlow: Flow<UpdatePreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UpdatePreferences(
                lastCheckEpochMs = prefs[Keys.LAST_UPDATE_CHECK_EPOCH_MS],
                dismissedVersionCode = prefs[Keys.DISMISSED_UPDATE_VERSION_CODE],
            )
        }

    suspend fun getUpdatePreferences(): UpdatePreferences = updatePreferencesFlow.first()

    suspend fun recordUpdateCheck(epochMs: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_EPOCH_MS] = epochMs
        }
    }

    suspend fun dismissUpdateVersion(versionCode: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.DISMISSED_UPDATE_VERSION_CODE] = versionCode
        }
    }
}
