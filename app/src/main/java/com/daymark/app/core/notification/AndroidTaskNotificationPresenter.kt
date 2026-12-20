package com.daymark.app.core.notification

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.daymark.app.MainActivity
import com.daymark.app.R
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmRequestCode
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
    ): Boolean {
        if (!AndroidReminderPlatformScheduler.hasPostNotificationsPermission(context)) return false
        NotificationChannels.ensureCreated(context)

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

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) {
        val notificationId = AndroidReminderPlatformScheduler.effectiveRequestCode(
            occurrenceId,
            alarmRequestCode,
        )
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    override fun showDailyOverdueSummaryNotification(
        overdueCount: Int,
        overdueTitles: List<String>,
        soundAndVibration: Boolean,
    ): Boolean {
        if (overdueCount <= 0) return false
        if (!AndroidReminderPlatformScheduler.hasPostNotificationsPermission(context)) return false
        NotificationChannels.ensureCreated(context)

        val openAppIntent = PendingIntent.getActivity(
            context,
            AlarmRequestCode.OVERDUE_SUMMARY_REQUEST_CODE,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (overdueCount == 1) {
            "1 overdue task needs attention"
        } else {
            "$overdueCount overdue tasks need attention"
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
            .setSilent(!soundAndVibration)
            .setDefaults(if (soundAndVibration) NotificationCompat.DEFAULT_ALL else 0)
            .apply {
                if (soundAndVibration) {
                    setSound(Settings.System.DEFAULT_NOTIFICATION_URI)
                }
            }
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        return try {
            NotificationManagerCompat.from(context)
                .notify(AlarmRequestCode.OVERDUE_SUMMARY_REQUEST_CODE, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
