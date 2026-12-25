package com.daymark.app.testutil

import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmDispatchResult
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter

data class ScheduledAlarmRecord(
    val occurrenceId: String,
    val requestCode: Int,
    val triggerAtEpochMs: Long,
    val exact: Boolean,
)

class FakeReminderPlatformScheduler(
    var hasPostNotificationsPermission: Boolean = true,
    var appNotificationsEnabled: Boolean = true,
    var reminderChannelExists: Boolean = true,
    var reminderChannelImportance: Int = 4,
    var canScheduleExactAlarms: Boolean = true,
    var ignoringBatteryOptimizations: Boolean = true,
    var runtimeNotificationPermissionRequired: Boolean = true,
    var simulateSecurityExceptionOnExact: Boolean = false,
    var simulateScheduleFailure: Boolean = false,
) : ReminderPlatformScheduler {

    val scheduledAlarms = linkedMapOf<String, ScheduledAlarmRecord>()
    val scheduledRetryAlarms = linkedMapOf<String, Long>()
    val cancelledOccurrenceIds = mutableListOf<String>()
    val cancelledRetryOccurrenceIds = mutableListOf<String>()
    val scheduleCallHistory = mutableListOf<ScheduledAlarmRecord>()
    var scheduledOverdueSummaryTriggerMs: Long? = null
    var cancelledOverdueSummaryCount: Int = 0

    override fun getPermissionStatusSnapshot(notificationsEnabledInPrefs: Boolean): PermissionStatusSnapshot =
        PermissionStatusSnapshot(
            notificationsEnabledInPrefs = notificationsEnabledInPrefs,
            hasPostNotificationsPermission = hasPostNotificationsPermission,
            canScheduleExactAlarms = canScheduleExactAlarms,
            ignoringBatteryOptimizations = ignoringBatteryOptimizations,
            appNotificationsEnabled = appNotificationsEnabled,
            reminderChannelExists = reminderChannelExists,
            reminderChannelImportance = reminderChannelImportance,
            runtimeNotificationPermissionRequired = runtimeNotificationPermissionRequired,
        )

    override fun scheduleOccurrenceReminder(
        occurrence: TaskOccurrence,
        reminder: Reminder,
        triggerAtEpochMs: Long,
    ): AlarmDispatchResult {
        if (!hasPostNotificationsPermission || simulateScheduleFailure) {
            return AlarmDispatchResult(AlarmScheduleOutcome.PERMISSION_BLOCKED, triggerAtEpochMs)
        }
        val exact = canScheduleExactAlarms && !simulateSecurityExceptionOnExact
        val outcome = if (exact) {
            AlarmScheduleOutcome.EXACT_SCHEDULED
        } else {
            AlarmScheduleOutcome.INEXACT_FALLBACK_SCHEDULED
        }
        val record = ScheduledAlarmRecord(
            occurrenceId = occurrence.id,
            requestCode = reminder.alarmRequestCode,
            triggerAtEpochMs = triggerAtEpochMs,
            exact = exact,
        )
        scheduledAlarms[occurrence.id] = record
        scheduleCallHistory.add(record)
        return AlarmDispatchResult(outcome, triggerAtEpochMs)
    }

    override fun cancelOccurrenceReminder(occurrenceId: String, alarmRequestCode: Int) {
        scheduledAlarms.remove(occurrenceId)
        cancelledOccurrenceIds.add(occurrenceId)
    }

    override fun scheduleOccurrenceRetryAlarm(
        occurrenceId: String,
        triggerAtEpochMs: Long,
    ): AlarmDispatchResult {
        if (!hasPostNotificationsPermission || simulateScheduleFailure) {
            return AlarmDispatchResult(AlarmScheduleOutcome.PERMISSION_BLOCKED, triggerAtEpochMs)
        }
        scheduledRetryAlarms[occurrenceId] = triggerAtEpochMs
        return AlarmDispatchResult(
            outcome = if (canScheduleExactAlarms && !simulateSecurityExceptionOnExact) {
                AlarmScheduleOutcome.EXACT_SCHEDULED
            } else {
                AlarmScheduleOutcome.INEXACT_FALLBACK_SCHEDULED
            },
            scheduledTriggerEpochMs = triggerAtEpochMs,
        )
    }

    override fun cancelOccurrenceRetryAlarm(occurrenceId: String) {
        scheduledRetryAlarms.remove(occurrenceId)
        cancelledRetryOccurrenceIds.add(occurrenceId)
    }

    override fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long): AlarmScheduleOutcome {
        if (!hasPostNotificationsPermission) return AlarmScheduleOutcome.PERMISSION_BLOCKED
        scheduledOverdueSummaryTriggerMs = triggerAtEpochMs
        return if (canScheduleExactAlarms && !simulateSecurityExceptionOnExact) {
            AlarmScheduleOutcome.EXACT_SCHEDULED
        } else {
            AlarmScheduleOutcome.INEXACT_FALLBACK_SCHEDULED
        }
    }

    override fun cancelOverdueSummaryAlarm() {
        scheduledOverdueSummaryTriggerMs = null
        cancelledOverdueSummaryCount++
    }
}

class FakeTaskNotificationPresenter(
    var allowNotify: Boolean = true,
    var blockedResult: NotificationPostResult = NotificationPostResult.BlockedRuntimePermission,
) : TaskNotificationPresenter {

    data class ShownNotification(
        val occurrenceId: String,
        val title: String,
        val alarmRequestCode: Int,
        val soundAndVibration: Boolean,
        val showQuickComplete: Boolean,
    )

    val shownNotifications = mutableListOf<ShownNotification>()
    val dismissedOccurrenceIds = mutableListOf<String>()
    val shownOverdueSummaries = mutableListOf<Pair<Int, List<String>>>()
    val activeOccurrenceIds = mutableSetOf<String>()
    var testNotificationCount: Int = 0

    override fun showTaskReminderNotification(
        occurrence: TaskOccurrence,
        alarmRequestCode: Int,
        soundAndVibration: Boolean,
        showQuickComplete: Boolean,
    ): NotificationPostResult {
        if (!allowNotify) return blockedResult
        activeOccurrenceIds.add(occurrence.id)
        shownNotifications.add(
            ShownNotification(
                occurrenceId = occurrence.id,
                title = occurrence.title,
                alarmRequestCode = alarmRequestCode,
                soundAndVibration = soundAndVibration,
                showQuickComplete = showQuickComplete,
            ),
        )
        return NotificationPostResult.Posted
    }

    override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) {
        activeOccurrenceIds.remove(occurrenceId)
        dismissedOccurrenceIds.add(occurrenceId)
    }

    override fun isTaskReminderNotificationActive(occurrenceId: String, alarmRequestCode: Int): Boolean =
        occurrenceId in activeOccurrenceIds

    override fun showDailyOverdueSummaryNotification(
        overdueCount: Int,
        overdueTitles: List<String>,
        soundAndVibration: Boolean,
    ): NotificationPostResult {
        if (overdueCount <= 0) return NotificationPostResult.SecurityOrPlatformFailure("No pending tasks")
        if (!allowNotify) return blockedResult
        shownOverdueSummaries.add(overdueCount to overdueTitles)
        return NotificationPostResult.Posted
    }

    override fun postTestNotification(soundAndVibration: Boolean): NotificationPostResult {
        if (!allowNotify) return blockedResult
        testNotificationCount++
        return NotificationPostResult.Posted
    }
}

class FakeHapticController : HapticController {
    val performedSignals = mutableListOf<HapticSignal>()
    override suspend fun perform(signal: HapticSignal) {
        performedSignals.add(signal)
    }
}
