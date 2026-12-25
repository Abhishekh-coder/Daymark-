package com.daymark.app.core.notification

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.TaskOccurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationSoundConfigurationTest {

    @Test
    fun freshInstall_createsReminderChannelsWithHighImportanceSoundAndVibration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationChannels.ensureCreated(context)
        val manager = context.getSystemService(NotificationManager::class.java)

        val reminderChannel = manager.getNotificationChannel(NotificationChannels.CHANNEL_TASK_REMINDERS)
        assertNotNull(reminderChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, reminderChannel.importance)
        assertTrue(reminderChannel.shouldVibrate())
        assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, reminderChannel.sound)
        assertEquals(AudioAttributes.USAGE_NOTIFICATION, reminderChannel.audioAttributes.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, reminderChannel.audioAttributes.contentType)

        val summaryChannel = manager.getNotificationChannel(NotificationChannels.CHANNEL_OVERDUE_SUMMARY)
        assertNotNull(summaryChannel)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, summaryChannel.importance)
        assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, summaryChannel.sound)
    }

    @Test
    fun presenter_setsAudibleDefaultsWhenEnabledAndSilentWhenDisabled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shadowManager = shadowOf(manager)
        val presenter = AndroidTaskNotificationPresenter(context)
        val occ = TaskOccurrence(
            id = "notif-sound-1",
            title = "Pay electricity bill",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 20),
            dueTimeLocal = LocalTime.of(14, 0),
            status = OccurrenceStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        assertTrue(
            presenter.showTaskReminderNotification(
                occurrence = occ,
                alarmRequestCode = 404,
                soundAndVibration = true,
                showQuickComplete = true,
            ).isPosted,
        )
        val audibleNotif = shadowManager.getNotification(404)
        assertNotNull(audibleNotif)
        assertEquals(NotificationChannels.CHANNEL_TASK_REMINDERS, audibleNotif.channelId)
        assertEquals(NotificationCompat.CATEGORY_REMINDER, audibleNotif.category)
        assertEquals(1, audibleNotif.actions?.size)
        val channel = manager.getNotificationChannel(audibleNotif.channelId)
        assertNotNull(channel)
        assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, channel.sound)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        // On API 26+, Android moves sound/vibration to the channel; NotificationCompat.setSilent(false)
        // keeps GROUP_ALERT_ALL so channel alerts fire normally, while setSilent(true) suppresses via GROUP_ALERT_SUMMARY.
        assertEquals(Notification.GROUP_ALERT_ALL, audibleNotif.groupAlertBehavior)

        assertTrue(
            presenter.showTaskReminderNotification(
                occurrence = occ,
                alarmRequestCode = 405,
                soundAndVibration = false,
                showQuickComplete = false,
            ).isPosted,
        )
        val silentNotif = shadowManager.getNotification(405)
        assertNotNull(silentNotif)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, silentNotif.groupAlertBehavior)
        assertEquals(0, silentNotif.defaults)
    }

    @Test
    fun permissionSnapshot_reportsDisabledChannelSoundAndLowImportanceWithoutNewChannelId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationChannels.ensureCreated(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val scheduler = AndroidReminderPlatformScheduler(context)

        val initialSnapshot = scheduler.getPermissionStatusSnapshot(notificationsEnabledInPrefs = true)
        assertTrue(initialSnapshot.channelSoundEnabled)
        assertTrue(initialSnapshot.channelImportanceSufficient)

        // Simulate user disabling sound on the existing channel in Android Settings
        val existingChannel = manager.getNotificationChannel(NotificationChannels.CHANNEL_TASK_REMINDERS)
        existingChannel.setSound(null, existingChannel.audioAttributes)
        existingChannel.importance = NotificationManager.IMPORTANCE_LOW
        manager.createNotificationChannel(existingChannel)

        val updatedSnapshot = scheduler.getPermissionStatusSnapshot(notificationsEnabledInPrefs = true)
        assertFalse(updatedSnapshot.channelSoundEnabled)
        assertFalse(updatedSnapshot.channelImportanceSufficient)
        // Must still only contain our two canonical channel IDs
        val channelIds = manager.notificationChannels.map { it.id }.toSet()
        assertEquals(
            setOf(NotificationChannels.CHANNEL_TASK_REMINDERS, NotificationChannels.CHANNEL_OVERDUE_SUMMARY),
            channelIds,
        )
    }
}
