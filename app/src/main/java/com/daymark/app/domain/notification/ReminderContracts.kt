package com.daymark.app.domain.notification

import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskOccurrence

object AlarmRequestCode {
    const val OVERDUE_SUMMARY_REQUEST_CODE: Int = 1

    fun forOccurrence(occurrenceId: String): Int {
        val positive = occurrenceId.hashCode() and 0x7FFFFFFF
        return if (positive <= 10) positive + 100 else positive
    }

    fun retryForOccurrence(occurrenceId: String): Int {
        val positive = ("retry|$occurrenceId").hashCode() and 0x7FFFFFFF
        return if (positive <= 10) positive + 200 else positive
    }
}

data class PermissionStatusSnapshot(
    val notificationsEnabledInPrefs: Boolean,
    val hasPostNotificationsPermission: Boolean,
    val canScheduleExactAlarms: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val channelSoundEnabled: Boolean = true,
    val channelImportanceSufficient: Boolean = true,
    val deviceRingerNormal: Boolean = true,
    val dndActive: Boolean = false,
    val appNotificationsEnabled: Boolean = true,
    val reminderChannelExists: Boolean = true,
    val reminderChannelImportance: Int = 4,
    val reminderChannelVibrationEnabled: Boolean = true,
    val summaryChannelExists: Boolean = true,
    val summaryChannelSoundEnabled: Boolean = true,
    val summaryChannelImportance: Int = 3,
    val summaryChannelVibrationEnabled: Boolean = true,
    val exactAlarmApplicable: Boolean = true,
    val runtimeNotificationPermissionRequired: Boolean = true,
)

sealed interface NotificationPostResult {
    val isPosted: Boolean
        get() = this is Posted

    data object Posted : NotificationPostResult
    data object BlockedRuntimePermission : NotificationPostResult
    data object BlockedAppNotificationsDisabled : NotificationPostResult
    data class BlockedChannelDisabled(val channelId: String) : NotificationPostResult
    data class BlockedChannelConfiguration(val channelId: String, val reason: String) : NotificationPostResult
    data class SecurityOrPlatformFailure(val reason: String? = null) : NotificationPostResult
}

enum class AlarmScheduleOutcome {
    EXACT_SCHEDULED,
    INEXACT_FALLBACK_SCHEDULED,
    PERMISSION_BLOCKED,
    EXPIRED_OR_INELIGIBLE,
}

data class AlarmDispatchResult(
    val outcome: AlarmScheduleOutcome,
    val scheduledTriggerEpochMs: Long? = null,
)

data class ReminderWithOccurrenceDomain(
    val reminder: Reminder,
    val occurrence: TaskOccurrence,
)

interface ReminderPlatformScheduler {
    fun getPermissionStatusSnapshot(notificationsEnabledInPrefs: Boolean): PermissionStatusSnapshot

    fun scheduleOccurrenceReminder(
        occurrence: TaskOccurrence,
        reminder: Reminder,
        triggerAtEpochMs: Long,
    ): AlarmDispatchResult

    fun cancelOccurrenceReminder(
        occurrenceId: String,
        alarmRequestCode: Int,
    )

    fun scheduleOccurrenceRetryAlarm(
        occurrenceId: String,
        triggerAtEpochMs: Long,
    ): AlarmDispatchResult = AlarmDispatchResult(AlarmScheduleOutcome.EXPIRED_OR_INELIGIBLE, null)

    fun cancelOccurrenceRetryAlarm(occurrenceId: String) {}

    fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long): AlarmScheduleOutcome

    fun cancelOverdueSummaryAlarm()
}

interface TaskNotificationPresenter {
    fun showTaskReminderNotification(
        occurrence: TaskOccurrence,
        alarmRequestCode: Int,
        soundAndVibration: Boolean,
        showQuickComplete: Boolean,
    ): NotificationPostResult

    fun dismissTaskReminderNotification(
        occurrenceId: String,
        alarmRequestCode: Int,
    )

    fun showDailyOverdueSummaryNotification(
        overdueCount: Int,
        overdueTitles: List<String>,
        soundAndVibration: Boolean,
    ): NotificationPostResult

    fun postTestNotification(
        soundAndVibration: Boolean = true,
    ): NotificationPostResult = NotificationPostResult.Posted

    fun isTaskReminderNotificationActive(
        occurrenceId: String,
        alarmRequestCode: Int,
    ): Boolean = false
}

enum class HapticSignal {
    TASK_COMPLETED,
    ACTION_UNDONE,
    TASK_SAVED,
    SELECTION,
}

interface HapticController {
    suspend fun perform(signal: HapticSignal)
}
