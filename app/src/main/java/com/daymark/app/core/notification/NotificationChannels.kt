package com.daymark.app.core.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings

object NotificationChannels {
    const val CHANNEL_TASK_REMINDERS = "daymark_task_reminders"
    const val CHANNEL_OVERDUE_SUMMARY = "daymark_overdue_summary"

    fun ensureCreated(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val defaultSoundUri = Settings.System.DEFAULT_NOTIFICATION_URI
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .build()

        // Only newly created channels receive sound/importance defaults; existing
        // user-customized channel preferences are preserved by Android and never bypassed.
        val taskChannel = NotificationChannel(
            CHANNEL_TASK_REMINDERS,
            "Task Reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Scheduled local alerts before or at task deadlines"
            enableVibration(true)
            setSound(defaultSoundUri, audioAttributes)
        }

        val summaryChannel = NotificationChannel(
            CHANNEL_OVERDUE_SUMMARY,
            "Daily Pending Tasks Reminder",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Daily summary of incomplete tasks still pending for today"
            enableVibration(true)
            setSound(defaultSoundUri, audioAttributes)
        }

        manager.createNotificationChannel(taskChannel)
        manager.createNotificationChannel(summaryChannel)
    }
}
