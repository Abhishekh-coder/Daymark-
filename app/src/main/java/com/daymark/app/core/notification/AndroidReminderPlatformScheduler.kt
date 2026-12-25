package com.daymark.app.core.notification

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.core.app.AlarmManagerCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmDispatchResult
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidReminderPlatformScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : ReminderPlatformScheduler {

    private val alarmManager: AlarmManager?
        get() = context.getSystemService(AlarmManager::class.java)

    override fun getPermissionStatusSnapshot(notificationsEnabledInPrefs: Boolean): PermissionStatusSnapshot {
        NotificationChannels.ensureCreated(context)
        val hasPostNotifications = hasPostNotificationsPermission(context)
        val runtimePermissionRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val appNotificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val exactAlarmApplicable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val exactAllowed = canScheduleExactAlarms(alarmManager)
        val powerManager = context.getSystemService(PowerManager::class.java)
        val ignoringBattery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager != null) {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        } else {
            true
        }
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val taskChannel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager?.getNotificationChannel(NotificationChannels.CHANNEL_TASK_REMINDERS)
        } else {
            null
        }
        val summaryChannel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager?.getNotificationChannel(NotificationChannels.CHANNEL_OVERDUE_SUMMARY)
        } else {
            null
        }
        val isOOrAbove = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        val reminderChannelExists = !isOOrAbove || taskChannel != null
        val reminderChannelImportance = if (isOOrAbove) {
            taskChannel?.importance ?: NotificationManager.IMPORTANCE_NONE
        } else {
            NotificationManager.IMPORTANCE_HIGH
        }
        val channelSoundEnabled = if (isOOrAbove) {
            taskChannel != null && taskChannel.sound != null
        } else {
            true
        }
        val channelImportanceSufficient = if (isOOrAbove) {
            taskChannel != null && taskChannel.importance >= NotificationManager.IMPORTANCE_DEFAULT
        } else {
            true
        }
        val reminderChannelVibrationEnabled = if (isOOrAbove) {
            taskChannel?.shouldVibrate() == true
        } else {
            true
        }
        val summaryChannelExists = !isOOrAbove || summaryChannel != null
        val summaryChannelImportance = if (isOOrAbove) {
            summaryChannel?.importance ?: NotificationManager.IMPORTANCE_NONE
        } else {
            NotificationManager.IMPORTANCE_DEFAULT
        }
        val summaryChannelSoundEnabled = if (isOOrAbove) {
            summaryChannel != null && summaryChannel.sound != null
        } else {
            true
        }
        val summaryChannelVibrationEnabled = if (isOOrAbove) {
            summaryChannel?.shouldVibrate() == true
        } else {
            true
        }
        val audioManager = context.getSystemService(AudioManager::class.java)
        val deviceRingerNormal = audioManager?.ringerMode != AudioManager.RINGER_MODE_SILENT &&
            audioManager?.ringerMode != AudioManager.RINGER_MODE_VIBRATE
        val dndActive = notificationManager != null &&
            notificationManager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

        return PermissionStatusSnapshot(
            notificationsEnabledInPrefs = notificationsEnabledInPrefs,
            hasPostNotificationsPermission = hasPostNotifications,
            canScheduleExactAlarms = exactAllowed,
            ignoringBatteryOptimizations = ignoringBattery,
            channelSoundEnabled = channelSoundEnabled,
            channelImportanceSufficient = channelImportanceSufficient,
            deviceRingerNormal = deviceRingerNormal,
            dndActive = dndActive,
            appNotificationsEnabled = appNotificationsEnabled,
            reminderChannelExists = reminderChannelExists,
            reminderChannelImportance = reminderChannelImportance,
            reminderChannelVibrationEnabled = reminderChannelVibrationEnabled,
            summaryChannelExists = summaryChannelExists,
            summaryChannelSoundEnabled = summaryChannelSoundEnabled,
            summaryChannelImportance = summaryChannelImportance,
            summaryChannelVibrationEnabled = summaryChannelVibrationEnabled,
            exactAlarmApplicable = exactAlarmApplicable,
            runtimeNotificationPermissionRequired = runtimePermissionRequired,
        )
    }

    override fun scheduleOccurrenceReminder(
        occurrence: TaskOccurrence,
        reminder: Reminder,
        triggerAtEpochMs: Long,
    ): AlarmDispatchResult {
        if (!hasPostNotificationsPermission(context)) {
            return AlarmDispatchResult(
                outcome = AlarmScheduleOutcome.PERMISSION_BLOCKED,
                scheduledTriggerEpochMs = triggerAtEpochMs,
            )
        }
        val manager = alarmManager ?: return AlarmDispatchResult(
            outcome = AlarmScheduleOutcome.PERMISSION_BLOCKED,
            scheduledTriggerEpochMs = triggerAtEpochMs,
        )
        val requestCode = effectiveRequestCode(occurrence.id, reminder.alarmRequestCode)
        val pendingIntent = buildOccurrencePendingIntent(
            context = context,
            occurrenceId = occurrence.id,
            requestCode = requestCode,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return AlarmDispatchResult(
            outcome = AlarmScheduleOutcome.EXPIRED_OR_INELIGIBLE,
            scheduledTriggerEpochMs = null,
        )

        val outcome = scheduleAlarmCompat(
            manager = manager,
            triggerAtEpochMs = triggerAtEpochMs,
            pendingIntent = pendingIntent,
        )
        return AlarmDispatchResult(
            outcome = outcome,
            scheduledTriggerEpochMs = triggerAtEpochMs,
        )
    }

    override fun cancelOccurrenceReminder(occurrenceId: String, alarmRequestCode: Int) {
        val manager = alarmManager
        val requestCode = effectiveRequestCode(occurrenceId, alarmRequestCode)
        val existing = buildOccurrencePendingIntent(
            context = context,
            occurrenceId = occurrenceId,
            requestCode = requestCode,
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            manager?.cancel(existing)
            existing.cancel()
        }
    }

    override fun scheduleOccurrenceRetryAlarm(
        occurrenceId: String,
        triggerAtEpochMs: Long,
    ): AlarmDispatchResult {
        if (!hasPostNotificationsPermission(context)) {
            return AlarmDispatchResult(
                outcome = AlarmScheduleOutcome.PERMISSION_BLOCKED,
                scheduledTriggerEpochMs = triggerAtEpochMs,
            )
        }
        val manager = alarmManager ?: return AlarmDispatchResult(
            outcome = AlarmScheduleOutcome.PERMISSION_BLOCKED,
            scheduledTriggerEpochMs = triggerAtEpochMs,
        )
        val requestCode = AlarmRequestCode.retryForOccurrence(occurrenceId)
        val pendingIntent = buildRetryPendingIntent(
            context = context,
            occurrenceId = occurrenceId,
            requestCode = requestCode,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return AlarmDispatchResult(
            outcome = AlarmScheduleOutcome.EXPIRED_OR_INELIGIBLE,
            scheduledTriggerEpochMs = null,
        )
        val outcome = scheduleAlarmCompat(
            manager = manager,
            triggerAtEpochMs = triggerAtEpochMs,
            pendingIntent = pendingIntent,
        )
        return AlarmDispatchResult(
            outcome = outcome,
            scheduledTriggerEpochMs = triggerAtEpochMs,
        )
    }

    override fun cancelOccurrenceRetryAlarm(occurrenceId: String) {
        val manager = alarmManager
        val requestCode = AlarmRequestCode.retryForOccurrence(occurrenceId)
        val existing = buildRetryPendingIntent(
            context = context,
            occurrenceId = occurrenceId,
            requestCode = requestCode,
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            manager?.cancel(existing)
            existing.cancel()
        }
    }

    override fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long): AlarmScheduleOutcome {
        if (!hasPostNotificationsPermission(context)) {
            return AlarmScheduleOutcome.PERMISSION_BLOCKED
        }
        val manager = alarmManager ?: return AlarmScheduleOutcome.PERMISSION_BLOCKED
        val pendingIntent = buildOverdueSummaryPendingIntent(
            context = context,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return AlarmScheduleOutcome.EXPIRED_OR_INELIGIBLE
        return scheduleAlarmCompat(
            manager = manager,
            triggerAtEpochMs = triggerAtEpochMs,
            pendingIntent = pendingIntent,
        )
    }

    override fun cancelOverdueSummaryAlarm() {
        val existing = buildOverdueSummaryPendingIntent(
            context = context,
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarmManager?.cancel(existing)
            existing.cancel()
        }
    }

    private fun scheduleAlarmCompat(
        manager: AlarmManager,
        triggerAtEpochMs: Long,
        pendingIntent: PendingIntent,
    ): AlarmScheduleOutcome {
        if (canScheduleExactAlarms(manager)) {
            try {
                AlarmManagerCompat.setExactAndAllowWhileIdle(
                    manager,
                    AlarmManager.RTC_WAKEUP,
                    triggerAtEpochMs,
                    pendingIntent,
                )
                return AlarmScheduleOutcome.EXACT_SCHEDULED
            } catch (_: SecurityException) {
                // Fall back honestly to inexact if OEM/system rejects exact alarm dynamically
            } catch (_: RuntimeException) {
                // Fall back to inexact unless inexact also fails
            }
        }
        return try {
            AlarmManagerCompat.setAndAllowWhileIdle(
                manager,
                AlarmManager.RTC_WAKEUP,
                triggerAtEpochMs,
                pendingIntent,
            )
            AlarmScheduleOutcome.INEXACT_FALLBACK_SCHEDULED
        } catch (_: RuntimeException) {
            AlarmScheduleOutcome.PERMISSION_BLOCKED
        }
    }

    companion object {
        const val ACTION_FIRE_REMINDER = "com.daymark.app.action.FIRE_REMINDER"
        const val ACTION_RETRY_REMINDER = "com.daymark.app.action.RETRY_REMINDER"
        const val ACTION_FIRE_OVERDUE_SUMMARY = "com.daymark.app.action.FIRE_OVERDUE_SUMMARY"
        const val ACTION_QUICK_COMPLETE = "com.daymark.app.action.QUICK_COMPLETE"
        const val EXTRA_OCCURRENCE_ID = "extra_occurrence_id"

        fun effectiveRequestCode(occurrenceId: String, storedRequestCode: Int): Int =
            if (storedRequestCode > 10) storedRequestCode else AlarmRequestCode.forOccurrence(occurrenceId)

        fun hasPostNotificationsPermission(context: Context): Boolean =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                true
            } else {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            }

        fun canScheduleExactAlarms(alarmManager: AlarmManager?): Boolean =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                true
            } else {
                alarmManager?.canScheduleExactAlarms() == true
            }

        fun buildOccurrencePendingIntent(
            context: Context,
            occurrenceId: String,
            requestCode: Int,
            flags: Int,
        ): PendingIntent? {
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_FIRE_REMINDER
                data = Uri.parse("daymark://reminder/$occurrenceId")
                putExtra(EXTRA_OCCURRENCE_ID, occurrenceId)
            }
            return PendingIntent.getBroadcast(context, requestCode, intent, flags)
        }

        fun buildRetryPendingIntent(
            context: Context,
            occurrenceId: String,
            requestCode: Int,
            flags: Int,
        ): PendingIntent? {
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_RETRY_REMINDER
                data = Uri.parse("daymark://reminder-retry/$occurrenceId")
                putExtra(EXTRA_OCCURRENCE_ID, occurrenceId)
            }
            return PendingIntent.getBroadcast(context, requestCode, intent, flags)
        }

        fun buildOverdueSummaryPendingIntent(
            context: Context,
            flags: Int,
        ): PendingIntent? {
            val intent = Intent(context, OverdueSummaryReceiver::class.java).apply {
                action = ACTION_FIRE_OVERDUE_SUMMARY
                data = Uri.parse("daymark://overdue-summary")
            }
            return PendingIntent.getBroadcast(
                context,
                AlarmRequestCode.OVERDUE_SUMMARY_REQUEST_CODE,
                intent,
                flags,
            )
        }

        fun buildQuickCompletePendingIntent(
            context: Context,
            occurrenceId: String,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, QuickCompleteNotificationReceiver::class.java).apply {
                action = ACTION_QUICK_COMPLETE
                data = Uri.parse("daymark://quick-complete/$occurrenceId")
                putExtra(EXTRA_OCCURRENCE_ID, occurrenceId)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
