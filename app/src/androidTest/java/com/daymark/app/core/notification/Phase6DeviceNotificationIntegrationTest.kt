package com.daymark.app.core.notification

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daymark.app.core.datetime.SystemDaymarkTimeProvider
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.UpdateTaskInput
import com.daymark.app.domain.usecase.UpdateTaskResult
import com.daymark.app.domain.usecase.UpdateTaskUseCase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.InputStreamReader
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class Phase6DeviceNotificationIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: DaymarkDatabase
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var reminderRepository: ReminderRepositoryImpl
    private lateinit var preferencesRepository: PreferencesRepository
    private lateinit var createTaskUseCase: CreateTaskUseCase
    private lateinit var updateTaskUseCase: UpdateTaskUseCase
    private lateinit var completeTaskUseCase: CompleteTaskUseCase
    private lateinit var deleteTaskUseCase: DeleteTaskUseCase
    private lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    private lateinit var notificationManager: NotificationManager
    private lateinit var alarmManager: AlarmManager
    private val timeProvider = SystemDaymarkTimeProvider()
    private val createdTaskIds = mutableListOf<String>()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        notificationManager = context.getSystemService(NotificationManager::class.java)
        alarmManager = context.getSystemService(AlarmManager::class.java)

        // Open the app's real daymark.db so broadcast receivers (ReminderReceiver, QuickCompleteNotificationReceiver,
        // ExactAlarmPermissionChangeReceiver) operate on the exact same persisted records.
        db = Room.databaseBuilder(context, DaymarkDatabase::class.java, DaymarkDatabase.DATABASE_NAME)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        taskRepository = TaskRepositoryImpl(
            db,
            db.taskOccurrenceDao(),
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskEventDao(),
            db.reminderDao(),
        )
        val recurrenceRepository = RecurrenceRepositoryImpl(
            db,
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskOccurrenceDao(),
            db.reminderDao(),
            db.taskEventDao(),
        )
        reminderRepository = ReminderRepositoryImpl(db.reminderDao())
        // Use in-memory PreferencesRepository matching default UserPreferences so we never open a duplicate
        // DataStore instance against the singleton daymark_preferences.preferences_pb held by DaymarkApplication.
        val prefsState = MutableStateFlow(UserPreferences())
        preferencesRepository = object : PreferencesRepository {
            override fun observePreferences(): Flow<UserPreferences> = prefsState
            override suspend fun setThemeMode(mode: ThemeMode) { prefsState.value = prefsState.value.copy(themeMode = mode) }
            override suspend fun setHapticsEnabled(enabled: Boolean) { prefsState.value = prefsState.value.copy(hapticsEnabled = enabled) }
            override suspend fun setNotificationsEnabled(enabled: Boolean) { prefsState.value = prefsState.value.copy(notificationsEnabled = enabled) }
            override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) { prefsState.value = prefsState.value.copy(defaultLeadTime = leadTime) }
            override suspend fun setDailyOverdueSummaryTime(time: LocalTime) { prefsState.value = prefsState.value.copy(dailyOverdueSummaryTimeLocal = time) }
            override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) { prefsState.value = prefsState.value.copy(soundAndVibrationEnabled = enabled) }
            override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) { prefsState.value = prefsState.value.copy(quickCompleteActionEnabled = enabled) }
            override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) = Unit
            override suspend fun setCloudSyncEnabled(enabled: Boolean) = Unit
            override suspend fun replacePreferences(preferences: UserPreferences) { prefsState.value = preferences }
        }

        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val triggerCalculator = ReminderTriggerCalculator(timeProvider)
        val platformScheduler = AndroidReminderPlatformScheduler(context)
        val notificationPresenter = AndroidTaskNotificationPresenter(context)
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepository, recurrenceEngine, timeProvider)

        reconcileRemindersUseCase = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepository,
            preferencesRepository = preferencesRepository,
            triggerCalculator = triggerCalculator,
            platformScheduler = platformScheduler,
            notificationPresenter = notificationPresenter,
            timeProvider = timeProvider,
        )
        val analyticsRepository = com.daymark.app.data.repository.AnalyticsRepositoryImpl(
            db,
            db.taskEventDao(),
            db.dailySnapshotDao(),
        )
        val reconcileStrictTrackingUseCase = com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = com.daymark.app.domain.engine.TrackingEngine(classificationEngine, timeProvider),
            timeProvider = timeProvider,
        )
        createTaskUseCase = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileRemindersUseCase, reconcileStrictTrackingUseCase, timeProvider)
        updateTaskUseCase = UpdateTaskUseCase(taskRepository, classificationEngine, reconcileRemindersUseCase, reconcileStrictTrackingUseCase, timeProvider)
        completeTaskUseCase = CompleteTaskUseCase(
            taskRepository,
            classificationEngine,
            generateHorizon,
            reconcileRemindersUseCase,
            reconcileStrictTrackingUseCase,
            timeProvider,
        )
        deleteTaskUseCase = DeleteTaskUseCase(taskRepository, reconcileRemindersUseCase, reconcileStrictTrackingUseCase)

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                android.Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        runShell("cmd appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        preferencesRepository.setNotificationsEnabled(true)
        preferencesRepository.setQuickCompleteActionEnabled(true)
    }

    @After
    fun tearDown() = runBlocking {
        if (::deleteTaskUseCase.isInitialized) {
            createdTaskIds.forEach { id ->
                runCatching { deleteTaskUseCase.invoke(id) }
            }
        }
        createdTaskIds.clear()
        runShell("cmd appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        if (::notificationManager.isInitialized) {
            notificationManager.cancelAll()
        }
        if (::db.isInitialized) {
            db.close()
        }
    }

    @Test
    fun realAlarmFiresNotification_andQuickCompleteCompletesTaskAndDismissesNotification() = runBlocking {
        // Set deadline 15m + 4s ahead with 15m lead time => trigger fires in ~4s while deadline is still 15m away
        val dueZoned = timeProvider.nowZoned().plusMinutes(15).plusSeconds(4)
        val created = createTaskUseCase(
            CreateTaskInput(
                title = "Live Alarm Quick Complete",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dueZoned.toLocalDate(),
                dueTimeLocal = dueZoned.toLocalTime(),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val taskId = created.occurrenceId
        createdTaskIds.add(taskId)

        val rem = reminderRepository.getReminderForOccurrence(taskId)!!
        assertEquals(ReminderScheduleState.SCHEDULED, rem.scheduleState)

        val expectedNotifId = AndroidReminderPlatformScheduler.effectiveRequestCode(taskId, rem.alarmRequestCode)
        val firedNotif = waitForNotification(expectedNotifId, timeoutMs = 15_000L)
        assertNotNull("Expected AlarmManager to trigger real notification on device", firedNotif)
        val completeAction = firedNotif!!.notification.actions?.firstOrNull { it.title == "Complete" }
        assertNotNull("Expected Quick Complete action on posted notification", completeAction)

        // Dispatch Quick Complete PendingIntent through Android OS -> QuickCompleteNotificationReceiver
        completeAction!!.actionIntent.send()

        val completed = waitUntil(timeoutMs = 8_000L) {
            taskRepository.getOccurrenceById(taskId)?.status == OccurrenceStatus.COMPLETED_ON_TIME
        }
        assertTrue("Quick Complete receiver should mark occurrence COMPLETED_ON_TIME", completed)

        val dismissed = waitUntil(timeoutMs = 5_000L) {
            notificationManager.activeNotifications.none { it.id == expectedNotifId }
        }
        assertTrue("Quick Complete receiver should dismiss live notification", dismissed)
    }

    @Test
    fun completingBeforeTrigger_andRescheduling_preventStaleOrDuplicateAlarms() = runBlocking {
        val dueSoon = timeProvider.nowZoned().plusSeconds(4)
        val createdA = createTaskUseCase(
            CreateTaskInput(
                title = "Cancel Before Fire",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dueSoon.toLocalDate(),
                dueTimeLocal = dueSoon.toLocalTime(),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        ) as CreateTaskResult.Success
        createdTaskIds.add(createdA.occurrenceId)
        val reqCodeA = reminderRepository.getReminderForOccurrence(createdA.occurrenceId)!!.alarmRequestCode
        val notifIdA = AndroidReminderPlatformScheduler.effectiveRequestCode(createdA.occurrenceId, reqCodeA)

        // Complete immediately before 4s alarm triggers
        assertTrue(completeTaskUseCase(createdA.occurrenceId))
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepository.getReminderForOccurrence(createdA.occurrenceId)?.scheduleState)

        // Wait past original trigger time and confirm no stale notification appeared
        delay(5_500L)
        assertTrue(notificationManager.activeNotifications.none { it.id == notifIdA })

        // Task B: schedule +60s, then reschedule to +120s and verify single alarm at new trigger
        val dueB1 = timeProvider.nowZoned().plusSeconds(60)
        val createdB = createTaskUseCase(
            CreateTaskInput(
                title = "Reschedule Alarm Replace",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dueB1.toLocalDate(),
                dueTimeLocal = dueB1.toLocalTime(),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        ) as CreateTaskResult.Success
        createdTaskIds.add(createdB.occurrenceId)

        val dueB2 = timeProvider.nowZoned().plusSeconds(120)
        assertEquals(
            UpdateTaskResult.Success,
            updateTaskUseCase(
                UpdateTaskInput(
                    occurrenceId = createdB.occurrenceId,
                    title = "Reschedule Alarm Replace",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                    dueDateLocal = dueB2.toLocalDate(),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = dueB2.toLocalTime(),
                    reminderEnabled = true,
                    reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
                ),
            ),
        )
        val alarmDump = runShell("dumpsys alarm")
        val matchingUriCount = alarmDump.lines().count { it.contains("daymark://reminder/${createdB.occurrenceId}") }
        assertTrue(
            "Expected at most 1 PendingIntent record in dumpsys alarm for rescheduled task (found $matchingUriCount)",
            matchingUriCount <= 1,
        )
    }

    @Test
    fun exactAlarmPermissionBroadcast_reconcilesInexactFallbackToExactScheduledOnDevice() = runBlocking {
        val futureDue = timeProvider.nowZoned().plusMinutes(30)
        val created = createTaskUseCase(
            CreateTaskInput(
                title = "Exact Alarm Permission Check",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = futureDue.toLocalDate(),
                dueTimeLocal = futureDue.toLocalTime(),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        createdTaskIds.add(created.occurrenceId)

        assertTrue(alarmManager.canScheduleExactAlarms())
        // Simulate prior inexact-fallback persisted state before exact-alarm permission was granted
        // (revoking SCHEDULE_EXACT_ALARM via appops causes Android 16 ActivityManager to kill the process,
        // so live appops revocation + OS kill + relaunch recovery is verified separately via external adb).
        reminderRepository.updateReminderState(
            occurrenceId = created.occurrenceId,
            state = ReminderScheduleState.INEXACT_FALLBACK,
            scheduledTriggerEpochMs = null,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        assertEquals(
            ReminderScheduleState.INEXACT_FALLBACK,
            reminderRepository.getReminderForOccurrence(created.occurrenceId)?.scheduleState,
        )

        // Invoke the Hilt-injected @AndroidEntryPoint BroadcastReceiver directly with the system intent
        // (shell `am broadcast` cannot send framework <protected-broadcast> actions as uid 2000; live OS delivery
        // on permission grant is additionally exercised externally via `cmd appops`).
        ExactAlarmPermissionChangeReceiver().onReceive(
            context,
            android.content.Intent(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED),
        )

        val restoredExact = waitUntil(timeoutMs = 8_000L) {
            reminderRepository.getReminderForOccurrence(created.occurrenceId)?.scheduleState ==
                ReminderScheduleState.SCHEDULED
        }
        assertTrue("Expected ExactAlarmPermissionChangeReceiver to restore SCHEDULED exact state", restoredExact)

        val alarmDump = runShell("dumpsys alarm")
        val matchingUriCount = alarmDump.lines().count { it.contains("daymark://reminder/${created.occurrenceId}") }
        assertTrue("Expected at most 1 PendingIntent in dumpsys alarm (found $matchingUriCount)", matchingUriCount <= 1)
    }

    private suspend fun waitForNotification(notifId: Int, timeoutMs: Long): android.service.notification.StatusBarNotification? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val match = notificationManager.activeNotifications.firstOrNull { it.id == notifId }
            if (match != null) return match
            delay(250L)
        }
        return null
    }

    private suspend fun waitUntil(timeoutMs: Long, predicate: suspend () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            delay(200L)
        }
        return predicate()
    }

    private fun runShell(cmd: String): String {
        val pfd: ParcelFileDescriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return BufferedReader(InputStreamReader(ParcelFileDescriptor.AutoCloseInputStream(pfd))).use { it.readText() }
    }
}
