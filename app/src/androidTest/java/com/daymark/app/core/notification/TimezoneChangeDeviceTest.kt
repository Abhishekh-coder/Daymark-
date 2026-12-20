package com.daymark.app.core.notification

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daymark.app.core.datetime.SystemDaymarkTimeProvider
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class TimezoneChangeDeviceTest {

    private lateinit var db: DaymarkDatabase
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var reminderRepository: ReminderRepositoryImpl
    private lateinit var createTaskUseCase: CreateTaskUseCase
    private lateinit var deleteTaskUseCase: DeleteTaskUseCase
    private lateinit var reconcileRemindersUseCase: ReconcileRemindersUseCase
    private val timeProvider = SystemDaymarkTimeProvider()
    private var originalTimezoneId: String = "Asia/Kolkata"
    private var createdTaskId: String? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        originalTimezoneId = runShell("getprop persist.sys.timezone").trim().ifBlank { "Asia/Kolkata" }
        runShell("pm grant com.daymark.app android.permission.POST_NOTIFICATIONS")
        runShell("appops set com.daymark.app SCHEDULE_EXACT_ALARM allow")

        // Open the same app daymark.db used by TimeChangeReceiver without duplicating DataStore instances.
        db = Room.databaseBuilder(context, DaymarkDatabase::class.java, DaymarkDatabase.DATABASE_NAME)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        taskRepository = TaskRepositoryImpl(
            db, db.taskOccurrenceDao(), db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskEventDao(), db.reminderDao(),
        )
        val recurrenceRepo = RecurrenceRepositoryImpl(
            db, db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskOccurrenceDao(), db.reminderDao(), db.taskEventDao(),
        )
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        reminderRepository = ReminderRepositoryImpl(db.reminderDao())

        val prefsState = MutableStateFlow(UserPreferences(notificationsEnabled = true))
        val inlinePrefs = object : PreferencesRepository {
            override fun observePreferences(): Flow<UserPreferences> = prefsState
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setHapticsEnabled(enabled: Boolean) = Unit
            override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
            override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) = Unit
            override suspend fun setDailyOverdueSummaryTime(time: LocalTime) = Unit
            override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) = Unit
            override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) = Unit
            override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) = Unit
            override suspend fun setCloudSyncEnabled(enabled: Boolean) = Unit
            override suspend fun replacePreferences(preferences: UserPreferences) {
                prefsState.value = preferences
            }
        }

        val platformScheduler = AndroidReminderPlatformScheduler(context)
        val notificationPresenter = AndroidTaskNotificationPresenter(context)
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)

        reconcileRemindersUseCase = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepository,
            preferencesRepository = inlinePrefs,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = platformScheduler,
            notificationPresenter = notificationPresenter,
            timeProvider = timeProvider,
        )
        val reconcileStrict = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepo,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        createTaskUseCase = CreateTaskUseCase(
            taskRepository = taskRepository,
            recurrenceEngine = recurrenceEngine,
            reconcileRemindersUseCase = reconcileRemindersUseCase,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        deleteTaskUseCase = DeleteTaskUseCase(
            taskRepository = taskRepository,
            reconcileRemindersUseCase = reconcileRemindersUseCase,
            reconcileStrictTrackingUseCase = reconcileStrict,
        )
    }

    @After
    fun tearDown(): Unit = runBlocking {
        createdTaskId?.let { id ->
            runCatching { deleteTaskUseCase(id) }
        }
        db.close()
        runShell("cmd alarm set-timezone $originalTimezoneId")
        waitUntil(5_000L) { ZoneId.systemDefault().rules == ZoneId.of(originalTimezoneId).rules }
        Unit
    }

    @Test
    fun systemTimezoneChange_invokesTimeChangeReceiver_preservesWallClockAndRecalculatesAlarm(): Unit = runBlocking {
        runShell("cmd alarm set-timezone America/New_York")
        val nyZone = ZoneId.of("America/New_York")
        assertTrue(
            "Expected system timezone to switch to America/New_York",
            waitUntil(8_000L) { ZoneId.systemDefault().rules == nyZone.rules },
        )

        val dueDate = LocalDate.now(nyZone).plusDays(3)
        val dueTime = LocalTime.of(9, 0)
        val created = createTaskUseCase(
            CreateTaskInput(
                title = "Scenario 7 Timezone Task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dueDate,
                dueTimeLocal = dueTime,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
                reminderEnabled = true,
            ),
        ) as CreateTaskResult.Success
        createdTaskId = created.occurrenceId

        reconcileRemindersUseCase.syncOccurrenceReminder(created.occurrenceId)
        val nyReminder = reminderRepository.getReminderForOccurrence(created.occurrenceId)
        assertNotNull(nyReminder)
        assertEquals(ReminderScheduleState.SCHEDULED, nyReminder!!.scheduleState)

        val expectedNyTrigger = ZonedDateTime.of(dueDate, dueTime, nyZone)
            .minusMinutes(15)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedNyTrigger, nyReminder.scheduledTriggerEpochMs)

        // Trigger real OS timezone change -> OS broadcasts ACTION_TIMEZONE_CHANGED to TimeChangeReceiver.
        runShell("cmd alarm set-timezone Asia/Kolkata")
        val targetRules = ZoneId.of("Asia/Kolkata").rules
        assertTrue(
            "Expected system timezone to switch to Asia/Kolkata (+05:30)",
            waitUntil(8_000L) { ZoneId.systemDefault().rules == targetRules },
        )

        val newSystemZone = ZoneId.systemDefault()
        val expectedIstTrigger = ZonedDateTime.of(dueDate, dueTime, newSystemZone)
            .minusMinutes(15)
            .toInstant()
            .toEpochMilli()

        val receiverReconciled = waitUntil(15_000L) {
            reminderRepository.getReminderForOccurrence(created.occurrenceId)
                ?.scheduledTriggerEpochMs == expectedIstTrigger
        }
        assertTrue(
            "Expected TimeChangeReceiver to recalculate trigger to $newSystemZone ($expectedIstTrigger)",
            receiverReconciled,
        )

        val persistedOcc = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(dueDate, persistedOcc.dueDateLocal)
        assertEquals(dueTime, persistedOcc.dueTimeLocal)
        assertEquals(targetRules, timeProvider.currentZoneId().rules)

        val alarmDump = runShell("dumpsys alarm")
        assertTrue("Expected scheduled Daymark alarm in dumpsys alarm", alarmDump.contains("com.daymark.app"))
        Unit
    }

    private suspend fun waitUntil(timeoutMs: Long, predicate: suspend () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            delay(200)
        }
        return predicate()
    }

    private fun runShell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            BufferedReader(InputStreamReader(input)).use { reader ->
                return reader.readText()
            }
        }
    }
}
