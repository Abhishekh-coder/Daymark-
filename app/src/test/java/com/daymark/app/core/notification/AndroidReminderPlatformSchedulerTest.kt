package com.daymark.app.core.notification

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidReminderPlatformSchedulerTest {

    private lateinit var app: Application
    private lateinit var alarmManager: AlarmManager
    private lateinit var shadowAlarmManager: ShadowAlarmManager
    private lateinit var scheduler: AndroidReminderPlatformScheduler

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        alarmManager = app.getSystemService(AlarmManager::class.java)
        shadowAlarmManager = shadowOf(alarmManager)
        scheduler = AndroidReminderPlatformScheduler(app)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun `PendingIntent identity is stable per occurrenceId and distinct across occurrences`() {
        val codeA = AlarmRequestCode.forOccurrence("task-a")
        val codeB = AlarmRequestCode.forOccurrence("task-b")

        val pi1 = AndroidReminderPlatformScheduler.buildOccurrencePendingIntent(
            context = app,
            occurrenceId = "task-a",
            requestCode = codeA,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pi2 = AndroidReminderPlatformScheduler.buildOccurrencePendingIntent(
            context = app,
            occurrenceId = "task-a",
            requestCode = codeA,
            flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        val piB = AndroidReminderPlatformScheduler.buildOccurrencePendingIntent(
            context = app,
            occurrenceId = "task-b",
            requestCode = codeB,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        assertNotNull(pi1)
        assertEquals(pi1, pi2)
        assertNotEquals(pi1, piB)
    }

    @Test
    fun `schedules exact alarm when permitted and falls back to inexact when exact alarm denied`() {
        val occ = TaskOccurrence(
            id = "task-exact",
            title = "Exact Task",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 12),
            dueTimeLocal = LocalTime.of(10, 0),
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
        )
        val rem = Reminder(
            id = "rem-exact",
            occurrenceId = occ.id,
            leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
            isEnabled = true,
            scheduledTriggerEpochMs = null,
            alarmRequestCode = AlarmRequestCode.forOccurrence(occ.id),
            scheduleState = ReminderScheduleState.UNSCHEDULED,
            updatedAtEpochMs = 1000L,
        )

        // 1. Exact allowed
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val exactRes = scheduler.scheduleOccurrenceReminder(occ, rem, 2_000_000_000L)
        assertEquals(AlarmScheduleOutcome.EXACT_SCHEDULED, exactRes.outcome)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
        assertTrue(shadowAlarmManager.scheduledAlarms.first().allowWhileIdle)

        // 2. Reschedule updates existing alarm without duplicate entries
        scheduler.scheduleOccurrenceReminder(occ, rem, 2_500_000_000L)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
        assertEquals(2_500_000_000L, shadowAlarmManager.scheduledAlarms.first().triggerAtMs)

        // 3. Exact denied -> honest inexact fallback
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val fallbackRes = scheduler.scheduleOccurrenceReminder(occ, rem, 3_000_000_000L)
        assertEquals(AlarmScheduleOutcome.INEXACT_FALLBACK_SCHEDULED, fallbackRes.outcome)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        // 4. Separate occurrences keep completely independent alarms & cancellations
        val occOther = occ.copy(id = "task-other", title = "Sibling Task")
        val remOther = rem.copy(
            id = "rem-other",
            occurrenceId = occOther.id,
            alarmRequestCode = AlarmRequestCode.forOccurrence(occOther.id),
        )
        scheduler.scheduleOccurrenceReminder(occ, rem, 3_000_000_000L)
        scheduler.scheduleOccurrenceReminder(occOther, remOther, 4_000_000_000L)
        assertEquals(2, shadowAlarmManager.scheduledAlarms.size)

        // Cancelling occ does NOT cancel occOther
        scheduler.cancelOccurrenceReminder(occ.id, rem.alarmRequestCode)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
        assertEquals(4_000_000_000L, shadowAlarmManager.scheduledAlarms.first().triggerAtMs)

        scheduler.cancelOccurrenceReminder(occOther.id, remOther.alarmRequestCode)
        assertEquals(0, shadowAlarmManager.scheduledAlarms.size)
    }

    @Test
    fun `POST_NOTIFICATIONS denied blocks scheduling honestly without enqueueing alarm`() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val occ = TaskOccurrence(
            id = "task-denied",
            title = "Denied Task",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 12),
            dueTimeLocal = LocalTime.of(10, 0),
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
        )
        val rem = Reminder(
            id = "rem-denied",
            occurrenceId = occ.id,
            leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
            isEnabled = true,
            scheduledTriggerEpochMs = null,
            alarmRequestCode = AlarmRequestCode.forOccurrence(occ.id),
            scheduleState = ReminderScheduleState.UNSCHEDULED,
            updatedAtEpochMs = 1000L,
        )

        val res = scheduler.scheduleOccurrenceReminder(occ, rem, 2_000_000_000L)
        assertEquals(AlarmScheduleOutcome.PERMISSION_BLOCKED, res.outcome)
        assertEquals(0, shadowAlarmManager.scheduledAlarms.size)
    }

    @Test
    fun `AndroidTaskNotificationPresenter posts notification with Quick Complete action and dismisses cleanly`() {
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        val shadowNotificationManager = shadowOf(notificationManager)
        val presenter = AndroidTaskNotificationPresenter(app)

        val occ = TaskOccurrence(
            id = "task-notify",
            title = "Pay Tuition Fee",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 12),
            dueTimeLocal = LocalTime.of(15, 0),
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
        )
        val code = AlarmRequestCode.forOccurrence(occ.id)

        val posted = presenter.showTaskReminderNotification(
            occurrence = occ,
            alarmRequestCode = code,
            soundAndVibration = true,
            showQuickComplete = true,
        )
        assertTrue(posted.isPosted)
        assertEquals(1, shadowNotificationManager.allNotifications.size)
        val postedNotif = shadowNotificationManager.allNotifications.first()
        assertEquals(1, postedNotif.actions.size)
        assertEquals("Complete", postedNotif.actions.first().title.toString())

        // Posting again for the same occurrence replaces in-place without stacking duplicates
        assertTrue(
            presenter.showTaskReminderNotification(
                occurrence = occ,
                alarmRequestCode = code,
                soundAndVibration = false,
                showQuickComplete = false,
            ).isPosted,
        )
        assertEquals(1, shadowNotificationManager.allNotifications.size)

        presenter.dismissTaskReminderNotification(occ.id, code)
        assertEquals(0, shadowNotificationManager.allNotifications.size)
    }

    @Test
    fun `manifest declares exact-alarm permission without USE_EXACT_ALARM and registers all notification receivers`() {
        val packageInfo = app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS,
        )
        val permissions = packageInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(permissions.contains(android.Manifest.permission.POST_NOTIFICATIONS))
        assertTrue(permissions.contains(android.Manifest.permission.SCHEDULE_EXACT_ALARM))
        assertTrue(permissions.contains(android.Manifest.permission.RECEIVE_BOOT_COMPLETED))
        assertFalse(permissions.contains("android.permission.USE_EXACT_ALARM"))

        val receiversByName = packageInfo.receivers?.associateBy { it.name }.orEmpty()
        assertFalse(receiversByName.getValue("com.daymark.app.core.notification.ReminderReceiver").exported)
        assertFalse(receiversByName.getValue("com.daymark.app.core.notification.QuickCompleteNotificationReceiver").exported)
        assertFalse(receiversByName.getValue("com.daymark.app.core.notification.OverdueSummaryReceiver").exported)
        assertTrue(receiversByName.getValue("com.daymark.app.core.notification.BootCompletedReceiver").exported)
        assertTrue(receiversByName.getValue("com.daymark.app.core.notification.TimeChangeReceiver").exported)
        assertTrue(receiversByName.getValue("com.daymark.app.core.notification.ExactAlarmPermissionChangeReceiver").exported)

        val expectedActions = listOf(
            Intent.ACTION_BOOT_COMPLETED to "com.daymark.app.core.notification.BootCompletedReceiver",
            Intent.ACTION_MY_PACKAGE_REPLACED to "com.daymark.app.core.notification.BootCompletedReceiver",
            Intent.ACTION_TIME_CHANGED to "com.daymark.app.core.notification.TimeChangeReceiver",
            Intent.ACTION_TIMEZONE_CHANGED to "com.daymark.app.core.notification.TimeChangeReceiver",
            Intent.ACTION_DATE_CHANGED to "com.daymark.app.core.notification.TimeChangeReceiver",
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED to
                "com.daymark.app.core.notification.ExactAlarmPermissionChangeReceiver",
        )
        expectedActions.forEach { (action, receiverClass) ->
            val resolved = app.packageManager.queryBroadcastReceivers(
                Intent(action).setPackage(app.packageName),
                0,
            )
            assertTrue(
                "Expected receiver $receiverClass to resolve action $action",
                resolved.any { it.activityInfo.name == receiverClass },
            )
        }
    }
}
