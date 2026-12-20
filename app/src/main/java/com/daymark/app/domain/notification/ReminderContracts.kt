package com.daymark.app.domain.notification

import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskOccurrence

object AlarmRequestCode {
    const val OVERDUE_SUMMARY_REQUEST_CODE: Int = 1

    fun forOccurrence(occurrenceId: String): Int {
        val positive = occurrenceId.hashCode() and 0x7FFFFFFF
        return if (positive <= 10) positive + 100 else positive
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
)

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

    fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long): AlarmScheduleOutcome

    fun cancelOverdueSummaryAlarm()
}

interface TaskNotificationPresenter {
    fun showTaskReminderNotification(
        occurrence: TaskOccurrence,
        alarmRequestCode: Int,
        soundAndVibration: Boolean,
        showQuickComplete: Boolean,
    ): Boolean

    fun dismissTaskReminderNotification(
        occurrenceId: String,
        alarmRequestCode: Int,
    )

    fun showDailyOverdueSummaryNotification(
        overdueCount: Int,
        overdueTitles: List<String>,
        soundAndVibration: Boolean,
    ): Boolean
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
