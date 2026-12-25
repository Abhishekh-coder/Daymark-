package com.daymark.app.core.notification

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.daymark.app.MainActivity
import com.daymark.app.R
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.TaskNotificationPresenter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidTaskNotificationPresenter @Inject constructor(
    @ApplicationContext private val context: Context,
) : TaskNotificationPresenter {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    override fun showTaskReminderNotification(
        occurrence: TaskOccurrence,
        alarmRequestCode: Int,
        soundAndVibration: Boolean,
        showQuickComplete: Boolean,
    ): NotificationPostResult {
        checkPostingEligibility(NotificationChannels.CHANNEL_TASK_REMINDERS)?.let { blocked ->
            Log.w(TAG, "Reminder notification blocked: $blocked")
            return blocked
        }

        val notificationId = AndroidReminderPlatformScheduler.effectiveRequestCode(
            occurrence.id,
            alarmRequestCode,
        )
        val openAppIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dueLabel = occurrence.dueTimeLocal?.let {
            "Due ${occurrence.dueDateLocal} at ${it.format(timeFormatter)}"
        } ?: "Due ${occurrence.dueDateLocal}"

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_TASK_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification_daymark)
            .setContentTitle(occurrence.title)
            .setContentText("${occurrence.priority.label} · $dueLabel")
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(!soundAndVibration)
            .setDefaults(if (soundAndVibration) NotificationCompat.DEFAULT_ALL else 0)
            .apply {
                if (soundAndVibration) {
                    setSound(Settings.System.DEFAULT_NOTIFICATION_URI)
                }
            }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)

        if (showQuickComplete) {
            val completePendingIntent = AndroidReminderPlatformScheduler.buildQuickCompletePendingIntent(
                context = context,
                occurrenceId = occurrence.id,
                requestCode = notificationId,
            )
            builder.addAction(
                R.drawable.ic_notification_daymark,
                "Complete",
                completePendingIntent,
            )
        }

        return postNotification(notificationId, builder)
    }

    override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) {
        val notificationId = AndroidReminderPlatformScheduler.effectiveRequestCode(
            occurrenceId,
            alarmRequestCode,
        )
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    override fun isTaskReminderNotificationActive(occurrenceId: String, alarmRequestCode: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val notificationId = AndroidReminderPlatformScheduler.effectiveRequestCode(
            occurrenceId,
            alarmRequestCode,
        )
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching {
            manager.activeNotifications.any { it.id == notificationId }
        }.getOrDefault(false)
    }

    override fun showDailyOverdueSummaryNotification(
        overdueCount: Int,
        overdueTitles: List<String>,
        soundAndVibration: Boolean,
    ): NotificationPostResult {
        if (overdueCount <= 0) {
            return NotificationPostResult.SecurityOrPlatformFailure("No pending tasks to summarize")
        }
        checkPostingEligibility(NotificationChannels.CHANNEL_OVERDUE_SUMMARY)?.let { blocked ->
            Log.w(TAG, "Daily summary notification blocked: $blocked")
            return blocked
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            AlarmRequestCode.OVERDUE_SUMMARY_REQUEST_CODE,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (overdueCount == 1) {
            "1 pending task remaining today"
        } else {
            "$overdueCount pending tasks remaining today"
        }
        val summaryLine = overdueTitles.take(3).joinToString(" · ")
        val inboxStyle = NotificationCompat.InboxStyle().setBigContentTitle(title)
        overdueTitles.take(5).forEach { inboxStyle.addLine(it) }

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_OVERDUE_SUMMARY)
            .setSmallIcon(R.drawable.ic_notification_daymark)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(inboxStyle)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(!soundAndVibration)
            .setDefaults(if (soundAndVibration) NotificationCompat.DEFAULT_ALL else 0)
            .apply {
                if (soundAndVibration) {
                    setSound(Settings.System.DEFAULT_NOTIFICATION_URI)
                }
            }
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        return postNotification(AlarmRequestCode.OVERDUE_SUMMARY_REQUEST_CODE, builder)
    }

    override fun postTestNotification(soundAndVibration: Boolean): NotificationPostResult {
        checkPostingEligibility(NotificationChannels.CHANNEL_TASK_REMINDERS)?.let { blocked ->
            Log.w(TAG, "Test notification blocked: $blocked")
            return blocked
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            TEST_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_TASK_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification_daymark)
            .setContentTitle("Daymark Test Notification")
            .setContentText("Task Reminders channel is active. Sound and banners depend on system & channel settings.")
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(!soundAndVibration)
            .setDefaults(if (soundAndVibration) NotificationCompat.DEFAULT_ALL else 0)
            .apply {
                if (soundAndVibration) {
                    setSound(Settings.System.DEFAULT_NOTIFICATION_URI)
                }
            }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)

        return postNotification(TEST_NOTIFICATION_ID, builder)
    }

    private fun checkPostingEligibility(channelId: String): NotificationPostResult? {
        if (!AndroidReminderPlatformScheduler.hasPostNotificationsPermission(context)) {
            return NotificationPostResult.BlockedRuntimePermission
        }
        val compatManager = NotificationManagerCompat.from(context)
        if (!compatManager.areNotificationsEnabled()) {
            return NotificationPostResult.BlockedAppNotificationsDisabled
        }
        NotificationChannels.ensureCreated(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = manager?.getNotificationChannel(channelId)
                ?: return NotificationPostResult.BlockedChannelConfiguration(
                    channelId = channelId,
                    reason = "Notification channel not found",
                )
            if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
                return NotificationPostResult.BlockedChannelDisabled(channelId)
            }
        }
        return null
    }

    private fun postNotification(
        notificationId: Int,
        builder: NotificationCompat.Builder,
    ): NotificationPostResult = try {
        NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        Log.i(TAG, "Notification submitted to Android (id=$notificationId)")
        NotificationPostResult.Posted
    } catch (e: SecurityException) {
        Log.w(TAG, "Notification submission SecurityException: ${e.message}")
        NotificationPostResult.SecurityOrPlatformFailure(e.message)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Notification submission failed: ${e.message}")
        NotificationPostResult.SecurityOrPlatformFailure(e.message)
    }

    private companion object {
        const val TAG = "DaymarkNotif"
        const val TEST_NOTIFICATION_ID = 900_001
    }
}
