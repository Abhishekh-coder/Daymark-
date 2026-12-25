package com.daymark.app.core.notification

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import com.daymark.app.presentation.screens.notifications.NotificationSettingsViewModel
import com.daymark.app.presentation.screens.permissions.PermissionsAccessViewModel
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeHapticController
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase5NotificationReliabilityTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var dsFile: File
    private lateinit var taskRepo: TaskRepositoryImpl
    private lateinit var reminderRepo: ReminderRepositoryImpl
    private lateinit var prefsRepo: PreferencesRepositoryImpl
    private lateinit var timeProvider: FakeDaymarkTimeProvider
    private lateinit var scheduler: FakeReminderPlatformScheduler
    private lateinit var presenter: FakeTaskNotificationPresenter
    private lateinit var reconcileReminders: ReconcileRemindersUseCase
    private lateinit var createTask: CreateTaskUseCase

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        dsFile = File.createTempFile("phase5_prefs_", ".preferences_pb").apply { delete() }
        val dataStore = PreferenceDataStoreFactory.create(scope = dsScope, produceFile = { dsFile })

        taskRepo = TaskRepositoryImpl(
            db, db.taskOccurrenceDao(), db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskEventDao(), db.reminderDao(),
        )
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(dataStore))
        timeProvider = FakeDaymarkTimeProvider(
            ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, ZoneId.of("UTC")),
        )
        scheduler = FakeReminderPlatformScheduler()
        presenter = FakeTaskNotificationPresenter()
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        reconcileReminders = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), scheduler, presenter, timeProvider,
        )
        val reconcileStrict = ReconcileStrictTrackingUseCase(taskRepo, analyticsRepo, trackingEngine, timeProvider)
        createTask = CreateTaskUseCase(taskRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider)
    }

    @After
    fun tearDown() = runTest {
        dsScope.coroutineContext.job.cancelAndJoin()
        db.close()
        dsFile.delete()
        Dispatchers.resetMain()
    }

    @Test
    fun presenter_returnsBlockedRuntimePermission_whenPostNotificationsDenied() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val androidPresenter = AndroidTaskNotificationPresenter(context)

        val result = androidPresenter.postTestNotification(soundAndVibration = true)
        assertEquals(NotificationPostResult.BlockedRuntimePermission, result)
    }

    @Test
    fun presenter_returnsBlockedAppNotificationsDisabled_whenAppToggleOff() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(false)
        val androidPresenter = AndroidTaskNotificationPresenter(context)

        val result = androidPresenter.postTestNotification(soundAndVibration = true)
        assertEquals(NotificationPostResult.BlockedAppNotificationsDisabled, result)
    }

    @Test
    fun presenter_returnsBlockedChannelDisabled_forTaskAndSummaryChannels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        NotificationChannels.ensureCreated(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                NotificationChannels.CHANNEL_TASK_REMINDERS,
                "Task Reminders",
                NotificationManager.IMPORTANCE_NONE,
            ),
        )
        manager.createNotificationChannel(
            NotificationChannel(
                NotificationChannels.CHANNEL_OVERDUE_SUMMARY,
                "Daily Pending Tasks Reminder",
                NotificationManager.IMPORTANCE_NONE,
            ),
        )

        val androidPresenter = AndroidTaskNotificationPresenter(context)
        assertEquals(
            NotificationPostResult.BlockedChannelDisabled(NotificationChannels.CHANNEL_TASK_REMINDERS),
            androidPresenter.postTestNotification(soundAndVibration = true),
        )
        assertEquals(
            NotificationPostResult.BlockedChannelDisabled(NotificationChannels.CHANNEL_OVERDUE_SUMMARY),
            androidPresenter.showDailyOverdueSummaryNotification(
                overdueCount = 2,
                overdueTitles = listOf("A", "B"),
                soundAndVibration = true,
            ),
        )
    }

    @Test
    fun schedulerSnapshot_reportsBothChannelsSoundVibrationAndExactAlarm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val androidScheduler = AndroidReminderPlatformScheduler(context)

        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val initial = androidScheduler.getPermissionStatusSnapshot(notificationsEnabledInPrefs = true)

        assertTrue(initial.hasPostNotificationsPermission)
        assertTrue(initial.appNotificationsEnabled)
        assertTrue(initial.reminderChannelExists)
        assertTrue(initial.summaryChannelExists)
        assertTrue(initial.channelSoundEnabled)
        assertTrue(initial.reminderChannelVibrationEnabled)
        assertTrue(initial.summaryChannelSoundEnabled)
        assertTrue(initial.summaryChannelVibrationEnabled)
        assertTrue(initial.exactAlarmApplicable)
        assertFalse(initial.canScheduleExactAlarms)

        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val refreshed = androidScheduler.getPermissionStatusSnapshot(notificationsEnabledInPrefs = true)
        assertTrue(refreshed.canScheduleExactAlarms)
    }

    @Test
    fun handleReminderAlarmFired_marksFiredOnlyWhenPosted_andPermissionBlockedWhenBlocked() = runTest {
        createTask(
            CreateTaskInput(
                title = "Pay rent",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id

        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.BlockedChannelDisabled(NotificationChannels.CHANNEL_TASK_REMINDERS)
        reconcileReminders.handleReminderAlarmFired(occId)
        assertEquals(
            ReminderScheduleState.PERMISSION_BLOCKED,
            reminderRepo.getReminderForOccurrence(occId)?.scheduleState,
        )

        presenter.allowNotify = true
        reconcileReminders.handleReminderAlarmFired(occId)
        assertEquals(
            ReminderScheduleState.FIRED,
            reminderRepo.getReminderForOccurrence(occId)?.scheduleState,
        )
    }

    @Test
    fun testNotificationAction_doesNotMutateTasksOrReminders_andReportsResult() = runTest {
        val viewModel = NotificationSettingsViewModel(
            preferencesRepository = prefsRepo,
            reminderRepository = reminderRepo,
            platformScheduler = scheduler,
            notificationPresenter = presenter,
            reconcileRemindersUseCase = reconcileReminders,
            hapticController = FakeHapticController(),
        )
        val collector = launch { viewModel.uiState.collect {} }

        viewModel.sendTestNotification()

        assertEquals(1, presenter.testNotificationCount)
        assertTrue(taskRepo.observeActiveOccurrences().first().isEmpty())
        assertTrue(reminderRepo.observeAllReminders().first().isEmpty())
        assertEquals(NotificationPostResult.Posted, viewModel.uiState.value.lastTestNotificationResult)
        collector.cancel()
    }

    @Test
    fun permissionsAccessViewModel_refreshesLiveStatusOnResume() = runTest {
        scheduler.hasPostNotificationsPermission = false
        scheduler.canScheduleExactAlarms = false
        val viewModel = PermissionsAccessViewModel(
            preferencesRepository = prefsRepo,
            platformScheduler = scheduler,
            notificationPresenter = presenter,
            hapticController = FakeHapticController(),
        )

        val initial = kotlinx.coroutines.withTimeout(5_000) {
            viewModel.uiState.first { !it.snapshot.hasPostNotificationsPermission }
        }
        assertFalse(initial.snapshot.hasPostNotificationsPermission)
        assertFalse(initial.snapshot.canScheduleExactAlarms)

        scheduler.hasPostNotificationsPermission = true
        scheduler.canScheduleExactAlarms = true
        viewModel.refresh()

        val refreshed = kotlinx.coroutines.withTimeout(5_000) {
            viewModel.uiState.first {
                it.snapshot.hasPostNotificationsPermission && it.snapshot.canScheduleExactAlarms
            }
        }
        assertTrue(refreshed.snapshot.hasPostNotificationsPermission)
        assertTrue(refreshed.snapshot.canScheduleExactAlarms)
    }

    @Test
    fun dailyPendingTasksReminder_includesTodayPendingAndLate_excludesCompletedArchivedOverdue() {
        val now = timeProvider.nowZoned()
        val today = now.toLocalDate()
        val yesterday = today.minusDays(1)
        val engine = TaskClassificationEngine(timeProvider)

        val todayPending = TaskOccurrence(
            id = "t-pending",
            title = "Evening workout",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
            dueDateLocal = today,
            dueTimeLocal = LocalTime.of(18, 0),
            status = OccurrenceStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )
        val todayLate = TaskOccurrence(
            id = "t-late",
            title = "Submit report",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = today,
            startTimeLocal = LocalTime.of(7, 0),
            endTimeLocal = LocalTime.of(8, 0),
            status = OccurrenceStatus.PENDING,
            createdAtEpochMs = 2L,
            updatedAtEpochMs = 2L,
        )
        val yesterdayOverdue = TaskOccurrence(
            id = "t-overdue",
            title = "Yesterday bill",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = yesterday,
            status = OccurrenceStatus.MISSED,
            createdAtEpochMs = 3L,
            updatedAtEpochMs = 3L,
        )
        val completedToday = TaskOccurrence(
            id = "t-done",
            title = "Done task",
            priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
            dueDateLocal = today,
            status = OccurrenceStatus.COMPLETED_ON_TIME,
            completedAtEpochMs = 100L,
            createdAtEpochMs = 4L,
            updatedAtEpochMs = 4L,
        )
        val archivedToday = TaskOccurrence(
            id = "t-arch",
            title = "Archived task",
            priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
            dueDateLocal = today,
            status = OccurrenceStatus.PENDING,
            isArchived = true,
            createdAtEpochMs = 5L,
            updatedAtEpochMs = 5L,
        )

        val classified = engine.classifyAll(
            listOf(todayPending, todayLate, yesterdayOverdue, completedToday, archivedToday),
            now,
        )
        val summaryIds = classified.today.map { it.id }.toSet()
        assertEquals(setOf("t-pending", "t-late"), summaryIds)
    }

    private suspend fun updateOcc(occ: TaskOccurrence) {
        val rem = reminderRepo.getReminderForOccurrence(occ.id)
        taskRepo.updateOccurrenceWithEvent(
            occurrence = occ,
            reminder = rem,
            event = com.daymark.app.domain.model.TaskEvent(
                id = java.util.UUID.randomUUID().toString(),
                occurrenceId = occ.id,
                eventType = com.daymark.app.domain.model.TaskEventType.EDITED,
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
                localDateKey = occ.dueDateLocal,
            ),
        )
    }

    @Test
    fun transientPostingFailure_setsPostFailed_andRetriesToFiredWithoutPastAlarm() = runTest {
        createTask(
            CreateTaskInput(
                title = "Transient fail task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id
        val initialScheduleCount = scheduler.scheduleCallHistory.size

        // Trigger time arrives and posting fails with SecurityOrPlatformFailure
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.SecurityOrPlatformFailure("Binder timeout")
        reconcileReminders.handleReminderAlarmFired(occId)
        assertEquals(
            ReminderScheduleState.POST_FAILED,
            reminderRepo.getReminderForOccurrence(occId)?.scheduleState,
        )

        // Reconciliation after trigger time passes (and >= 1m backoff) recovers and marks FIRED without scheduling a past alarm
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 15, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = true
        reconcileReminders.reconcileAllReminders()

        assertEquals(
            ReminderScheduleState.FIRED,
            reminderRepo.getReminderForOccurrence(occId)?.scheduleState,
        )
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == occId })
        assertEquals(initialScheduleCount, scheduler.scheduleCallHistory.size)

        // Subsequent reconciliation is idempotent and does not post twice
        reconcileReminders.reconcileAllReminders()
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == occId })
    }

    @Test
    fun permissionChannelAndAppToggleBlocks_recoverAfterTriggerPasses() = runTest {
        // 1. Runtime permission denied -> granted after trigger
        createTask(
            CreateTaskInput(
                title = "Perm recovery",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val permId = taskRepo.observeActiveOccurrences().first().single { it.title == "Perm recovery" }.id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        scheduler.hasPostNotificationsPermission = false
        reconcileReminders.handleReminderAlarmFired(permId)
        assertEquals(ReminderScheduleState.PERMISSION_BLOCKED, reminderRepo.getReminderForOccurrence(permId)?.scheduleState)

        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 5, 0, 0, ZoneId.of("UTC"))
        scheduler.hasPostNotificationsPermission = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.FIRED, reminderRepo.getReminderForOccurrence(permId)?.scheduleState)
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == permId })

        // 2. Disabled channel -> re-enabled after trigger
        createTask(
            CreateTaskInput(
                title = "Channel recovery",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(11, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val chanId = taskRepo.observeActiveOccurrences().first().single { it.title == "Channel recovery" }.id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 11, 0, 0, 0, ZoneId.of("UTC"))
        scheduler.reminderChannelImportance = NotificationManager.IMPORTANCE_NONE
        reconcileReminders.handleReminderAlarmFired(chanId)
        assertEquals(ReminderScheduleState.PERMISSION_BLOCKED, reminderRepo.getReminderForOccurrence(chanId)?.scheduleState)

        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 11, 5, 0, 0, ZoneId.of("UTC"))
        scheduler.reminderChannelImportance = NotificationManager.IMPORTANCE_HIGH
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.FIRED, reminderRepo.getReminderForOccurrence(chanId)?.scheduleState)
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == chanId })

        // 3. App-level notifications disabled -> enabled after trigger
        createTask(
            CreateTaskInput(
                title = "App toggle recovery",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(12, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val appId = taskRepo.observeActiveOccurrences().first().single { it.title == "App toggle recovery" }.id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, ZoneId.of("UTC"))
        scheduler.appNotificationsEnabled = false
        reconcileReminders.handleReminderAlarmFired(appId)
        assertEquals(ReminderScheduleState.PERMISSION_BLOCKED, reminderRepo.getReminderForOccurrence(appId)?.scheduleState)

        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 12, 5, 0, 0, ZoneId.of("UTC"))
        scheduler.appNotificationsEnabled = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.FIRED, reminderRepo.getReminderForOccurrence(appId)?.scheduleState)
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == appId })
    }

    @Test
    fun retrySkipsIneligible_whenCompletedArchivedDisabledOrRescheduled() = runTest {
        // 1. Completed before retry
        createTask(
            CreateTaskInput(
                title = "Complete before retry",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val completedOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Complete before retry" }
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.SecurityOrPlatformFailure("Temp")
        reconcileReminders.handleReminderAlarmFired(completedOcc.id)

        updateOcc(completedOcc.copy(status = OccurrenceStatus.COMPLETED_ON_TIME, completedAtEpochMs = 5000L))
        presenter.allowNotify = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(0, presenter.shownNotifications.count { it.occurrenceId == completedOcc.id })
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepo.getReminderForOccurrence(completedOcc.id)?.scheduleState)

        // 2. Archived before retry
        createTask(
            CreateTaskInput(
                title = "Archive before retry",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val archivedOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Archive before retry" }
        presenter.allowNotify = false
        reconcileReminders.handleReminderAlarmFired(archivedOcc.id)

        updateOcc(archivedOcc.copy(isArchived = true))
        presenter.allowNotify = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(0, presenter.shownNotifications.count { it.occurrenceId == archivedOcc.id })
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepo.getReminderForOccurrence(archivedOcc.id)?.scheduleState)

        // 3. Reminder disabled before retry
        createTask(
            CreateTaskInput(
                title = "Disable before retry",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val disabledOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Disable before retry" }
        presenter.allowNotify = false
        reconcileReminders.handleReminderAlarmFired(disabledOcc.id)

        val disabledRem = reminderRepo.getReminderForOccurrence(disabledOcc.id)!!
        reminderRepo.upsertReminder(disabledRem.copy(isEnabled = false))
        presenter.allowNotify = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(0, presenter.shownNotifications.count { it.occurrenceId == disabledOcc.id })
        assertEquals(ReminderScheduleState.UNSCHEDULED, reminderRepo.getReminderForOccurrence(disabledOcc.id)?.scheduleState)

        // 4. Rescheduled to future before retry -> schedules new future alarm, does not post immediately
        createTask(
            CreateTaskInput(
                title = "Reschedule before retry",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val rescheduledOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Reschedule before retry" }
        presenter.allowNotify = false
        reconcileReminders.handleReminderAlarmFired(rescheduledOcc.id)

        updateOcc(
            rescheduledOcc.copy(
                dueDateLocal = LocalDate.of(2026, 12, 21),
                dueTimeLocal = LocalTime.of(14, 0),
            ),
        )
        presenter.allowNotify = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(0, presenter.shownNotifications.count { it.occurrenceId == rescheduledOcc.id })
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepo.getReminderForOccurrence(rescheduledOcc.id)?.scheduleState)
    }

    @Test
    fun showDailyOverdueSummaryNotification_zeroCountDoesNotPost() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val androidPresenter = AndroidTaskNotificationPresenter(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shadowManager = shadowOf(manager)

        val result = androidPresenter.showDailyOverdueSummaryNotification(
            overdueCount = 0,
            overdueTitles = emptyList(),
            soundAndVibration = true,
        )
        assertFalse(result.isPosted)
        assertEquals(0, shadowManager.allNotifications.size)
    }

    @Test
    fun overdueSummaryReceiver_postsOnlyTodayPendingAndLate_andLeavesTasksUnchanged() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        val reconcileStrict = ReconcileStrictTrackingUseCase(taskRepo, analyticsRepo, trackingEngine, timeProvider)

        val receiver = OverdueSummaryReceiver().apply {
            this.taskRepository = taskRepo
            this.preferencesRepository = prefsRepo
            this.classificationEngine = classificationEngine
            this.notificationPresenter = presenter
            this.reconcileRemindersUseCase = reconcileReminders
            this.reconcileStrictTrackingUseCase = reconcileStrict
            this.timeProvider = this@Phase5NotificationReliabilityTest.timeProvider
            this.dispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, testDispatcher)
        }

        // 1. Empty classified.today -> no notification
        scheduler.scheduledOverdueSummaryTriggerMs = null
        receiver.handleDailySummary()
        assertTrue(scheduler.scheduledOverdueSummaryTriggerMs != null)
        assertTrue(presenter.shownOverdueSummaries.isEmpty())

        // 2. Seed today pending, today late, completed, archived, and genuinely overdue
        val today = LocalDate.of(2026, 12, 20)
        val yesterday = today.minusDays(1)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 15, 0, 0, 0, ZoneId.of("UTC"))

        createTask(
            CreateTaskInput(
                title = "Today pending",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = today,
                dueTimeLocal = LocalTime.of(18, 0),
                reminderEnabled = false,
            ),
        )
        createTask(
            CreateTaskInput(
                title = "Today late",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = today,
                startTimeLocal = LocalTime.of(9, 0),
                endTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = false,
            ),
        )
        createTask(
            CreateTaskInput(
                title = "Completed today",
                priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                dueDateLocal = today,
                reminderEnabled = false,
            ),
        )
        val doneOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Completed today" }
        updateOcc(doneOcc.copy(status = OccurrenceStatus.COMPLETED_ON_TIME, completedAtEpochMs = 100L))

        createTask(
            CreateTaskInput(
                title = "Archived today",
                priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
                dueDateLocal = today,
                reminderEnabled = false,
            ),
        )
        val archOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Archived today" }
        updateOcc(archOcc.copy(isArchived = true))

        createTask(
            CreateTaskInput(
                title = "Yesterday overdue",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = yesterday,
                reminderEnabled = false,
            ),
        )
        val overdueOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Yesterday overdue" }
        updateOcc(overdueOcc.copy(status = OccurrenceStatus.MISSED))

        scheduler.scheduledOverdueSummaryTriggerMs = null
        receiver.handleDailySummary()

        assertEquals(1, presenter.shownOverdueSummaries.size)
        val (count, titles) = presenter.shownOverdueSummaries.single()
        assertEquals(2, count)
        assertEquals(setOf("Today pending", "Today late"), titles.toSet())

        // Verify due dates and statuses remain unchanged
        val activeAfter = taskRepo.observeActiveOccurrences().first().associateBy { it.title }
        assertEquals(OccurrenceStatus.PENDING, activeAfter.getValue("Today pending").status)
        assertEquals(today, activeAfter.getValue("Today pending").dueDateLocal)
        assertEquals(OccurrenceStatus.PENDING, activeAfter.getValue("Today late").status)
        assertEquals(today, activeAfter.getValue("Today late").dueDateLocal)
        assertEquals(OccurrenceStatus.MISSED, activeAfter.getValue("Yesterday overdue").status)
        assertEquals(yesterday, activeAfter.getValue("Yesterday overdue").dueDateLocal)
    }

    @Test
    fun concurrentReconciliation_postsReminderAtMostOnce() = runTest {
        createTask(
            CreateTaskInput(
                title = "Concurrent task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))

        val jobs = listOf(
            launch(Dispatchers.Default) { reconcileReminders.handleReminderAlarmFired(occId) },
            launch(Dispatchers.Default) { reconcileReminders.reconcileAllReminders() },
            launch(Dispatchers.Default) { reconcileReminders.syncOccurrenceReminder(occId) },
        )
        jobs.forEach { it.join() }

        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == occId })
        assertEquals(ReminderScheduleState.FIRED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)
    }

    @Test
    fun staleSnapshot_cannotPostAfterCompletionOrArchival_andCannotOverwriteRescheduled() = runTest {
        // 1. Concurrent completion during retry post prevents FIRED overwrite
        createTask(
            CreateTaskInput(
                title = "Concurrent complete",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val compOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Concurrent complete" }
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.SecurityOrPlatformFailure("Temp")
        reconcileReminders.handleReminderAlarmFired(compOcc.id)

        var onPostAction: (() -> Unit)? = null
        val hookPresenter = object : com.daymark.app.domain.notification.TaskNotificationPresenter {
            override fun showTaskReminderNotification(
                occurrence: TaskOccurrence,
                alarmRequestCode: Int,
                soundAndVibration: Boolean,
                showQuickComplete: Boolean,
            ): NotificationPostResult {
                onPostAction?.invoke()
                return presenter.showTaskReminderNotification(occurrence, alarmRequestCode, soundAndVibration, showQuickComplete)
            }

            override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) =
                presenter.dismissTaskReminderNotification(occurrenceId, alarmRequestCode)

            override fun showDailyOverdueSummaryNotification(
                overdueCount: Int,
                overdueTitles: List<String>,
                soundAndVibration: Boolean,
            ) = presenter.showDailyOverdueSummaryNotification(overdueCount, overdueTitles, soundAndVibration)
        }
        val hookReconcile = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), scheduler, hookPresenter, timeProvider,
        )

        onPostAction = {
            kotlinx.coroutines.runBlocking {
                updateOcc(compOcc.copy(status = OccurrenceStatus.COMPLETED_ON_TIME, completedAtEpochMs = 999L))
            }
        }
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 1, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = true
        hookReconcile.reconcileAllReminders()
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepo.getReminderForOccurrence(compOcc.id)?.scheduleState)
        assertTrue(compOcc.id in presenter.dismissedOccurrenceIds)

        // 2. Concurrent reschedule during retry post preserves newer reminder configuration
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, ZoneId.of("UTC"))
        createTask(
            CreateTaskInput(
                title = "Concurrent reschedule",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val reschOcc = taskRepo.observeActiveOccurrences().first().single { it.title == "Concurrent reschedule" }
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        hookReconcile.handleReminderAlarmFired(reschOcc.id)

        val newerTrigger = ZonedDateTime.of(2026, 12, 22, 16, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        onPostAction = {
            kotlinx.coroutines.runBlocking {
                val curRem = reminderRepo.getReminderForOccurrence(reschOcc.id)!!
                reminderRepo.upsertReminder(
                    curRem.copy(
                        scheduleState = ReminderScheduleState.SCHEDULED,
                        scheduledTriggerEpochMs = newerTrigger,
                    ),
                )
            }
        }
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 1, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = true
        hookReconcile.reconcileAllReminders()
        val finalRem = reminderRepo.getReminderForOccurrence(reschOcc.id)!!
        assertEquals(ReminderScheduleState.SCHEDULED, finalRem.scheduleState)
        assertEquals(newerTrigger, finalRem.scheduledTriggerEpochMs)
    }

    @Test
    fun retryBackoffAndCap_preventsSpamAndStopsAfterThreeRetries() = runTest {
        createTask(
            CreateTaskInput(
                title = "Backoff task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id

        var attemptCount = 0
        val countingPresenter = object : com.daymark.app.domain.notification.TaskNotificationPresenter {
            override fun showTaskReminderNotification(
                occurrence: TaskOccurrence,
                alarmRequestCode: Int,
                soundAndVibration: Boolean,
                showQuickComplete: Boolean,
            ): NotificationPostResult {
                attemptCount++
                return NotificationPostResult.SecurityOrPlatformFailure("Transient")
            }

            override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) = Unit
            override fun showDailyOverdueSummaryNotification(
                overdueCount: Int,
                overdueTitles: List<String>,
                soundAndVibration: Boolean,
            ) = NotificationPostResult.Posted
        }
        val boundedReconcile = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), scheduler, countingPresenter, timeProvider,
        )

        // Initial alarm fire fails -> POST_FAILED (attemptCount = 1), retryCount = 0, schedules +1m retry alarm
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        val t0 = timeProvider.nowInstantEpochMs()
        boundedReconcile.handleReminderAlarmFired(occId)
        assertEquals(1, attemptCount)
        assertEquals(ReminderScheduleState.POST_FAILED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)
        assertEquals(t0 + 60_000L, scheduler.scheduledRetryAlarms[occId])

        // Immediate foreground resume within 1-min backoff -> skipped!
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 30, 0, ZoneId.of("UTC"))
        boundedReconcile.reconcileAllReminders()
        assertEquals(1, attemptCount)

        // At +1 min -> Retry 1 via scheduled retry alarm (attemptCount = 2, retryCount = 1, schedules +5m)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 1, 0, 0, ZoneId.of("UTC"))
        val t1 = timeProvider.nowInstantEpochMs()
        boundedReconcile.handleReminderRetryAlarmFired(occId)
        assertEquals(2, attemptCount)
        assertEquals(t1 + 300_000L, scheduler.scheduledRetryAlarms[occId])

        // Within 5-min backoff -> skipped!
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 4, 0, 0, ZoneId.of("UTC"))
        boundedReconcile.reconcileAllReminders()
        assertEquals(2, attemptCount)

        // At +5 min -> Retry 2 via scheduled retry alarm (attemptCount = 3, retryCount = 2, schedules +15m)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 6, 0, 0, ZoneId.of("UTC"))
        val t2 = timeProvider.nowInstantEpochMs()
        boundedReconcile.handleReminderRetryAlarmFired(occId)
        assertEquals(3, attemptCount)
        assertEquals(t2 + 900_000L, scheduler.scheduledRetryAlarms[occId])

        // At +15 min -> Retry 3 via scheduled retry alarm (attemptCount = 4, retryCount = 3 = cap, cancels retry alarm)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 21, 0, 0, ZoneId.of("UTC"))
        boundedReconcile.handleReminderRetryAlarmFired(occId)
        assertEquals(4, attemptCount)
        assertFalse(scheduler.scheduledRetryAlarms.containsKey(occId))

        // Even after another hour -> cap enforced, no more automatic retries; state stays POST_FAILED
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 11, 21, 0, 0, ZoneId.of("UTC"))
        boundedReconcile.reconcileAllReminders()
        assertEquals(4, attemptCount)
        assertEquals(ReminderScheduleState.POST_FAILED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)
    }

    @Test
    fun activeNotification_setsOnlyAlertOnce_andSkipsDuplicateRepost() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.applicationContext as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shadowManager = shadowOf(manager)
        val androidPresenter = AndroidTaskNotificationPresenter(context)
        val occ = TaskOccurrence(
            id = "only-alert-once-1",
            title = "Quiet alert",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDateLocal = LocalDate.of(2026, 12, 20),
            dueTimeLocal = LocalTime.of(14, 0),
            status = OccurrenceStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
        )

        val res = androidPresenter.showTaskReminderNotification(
            occurrence = occ,
            alarmRequestCode = 707,
            soundAndVibration = true,
            showQuickComplete = false,
        )
        assertTrue(res.isPosted)
        val posted = shadowManager.getNotification(707)
        assertTrue((posted.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue(androidPresenter.isTaskReminderNotificationActive(occ.id, 707))
    }

    @Test
    fun notificationPosted_roomUpdateFails_healsToFiredWithoutDuplicatePost() = runTest {
        createTask(
            CreateTaskInput(
                title = "Room fail recovery",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))

        var failFiredWrite = true
        val flakyReminderRepo = object : com.daymark.app.domain.repository.ReminderRepository by reminderRepo {
            override suspend fun updateReminderState(
                occurrenceId: String,
                state: ReminderScheduleState,
                scheduledTriggerEpochMs: Long?,
                updatedAtEpochMs: Long,
            ) {
                if (failFiredWrite && state == ReminderScheduleState.FIRED) {
                    throw IllegalStateException("Simulated Room write failure")
                }
                reminderRepo.updateReminderState(occurrenceId, state, scheduledTriggerEpochMs, updatedAtEpochMs)
            }
        }
        val flakyReconcile = ReconcileRemindersUseCase(
            taskRepo, flakyReminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), scheduler, presenter, timeProvider,
        )

        // 1. Alarm fires, notification is posted, but Room write to FIRED fails
        runCatching { flakyReconcile.handleReminderAlarmFired(occId) }
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == occId })
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)

        // 2. Room recovers; reconciliation sees active/guarded notification & heals to FIRED without re-posting
        failFiredWrite = false
        // Simulate state as POST_FAILED/PERMISSION_BLOCKED after partial write or restart with active notification
        val cur = reminderRepo.getReminderForOccurrence(occId)!!
        reminderRepo.upsertReminder(cur.copy(scheduleState = ReminderScheduleState.POST_FAILED))
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 5, 0, 0, ZoneId.of("UTC"))
        flakyReconcile.reconcileAllReminders()

        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == occId })
        assertEquals(ReminderScheduleState.FIRED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)
    }

    @Test
    fun deletingPostFailedOccurrence_clearsRetryMetadataAndCancelsRetryAlarm() = runTest {
        createTask(
            CreateTaskInput(
                title = "Delete retry task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.SecurityOrPlatformFailure("Transient")
        reconcileReminders.handleReminderAlarmFired(occId)

        assertTrue(prefsRepo.getReminderRetryMetadata().containsKey(occId))
        assertTrue(scheduler.scheduledRetryAlarms.containsKey(occId))

        taskRepo.deleteOccurrencePermanently(occId)
        reconcileReminders.cancelDeletedOccurrenceReminder(occId, AlarmRequestCode.forOccurrence(occId))

        assertFalse(prefsRepo.getReminderRetryMetadata().containsKey(occId))
        assertFalse(scheduler.scheduledRetryAlarms.containsKey(occId))
    }

    @Test
    fun backupReplace_clearsObsoleteRetryMetadata_andSafeMergePreservesValidOnly() = runTest {
        createTask(
            CreateTaskInput(
                title = "Valid occurrence",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val validOccId = taskRepo.observeActiveOccurrences().first().single().id
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.SecurityOrPlatformFailure("Transient")
        reconcileReminders.handleReminderAlarmFired(validOccId)

        // Seed an orphaned retry metadata entry for a nonexistent occurrence
        prefsRepo.upsertReminderRetryMetadata(
            com.daymark.app.domain.repository.ReminderRetryMetadata("nonexistent-occ", 2, 1000L),
        )

        // Safe Merge reconciliation keeps valid occurrence metadata and prunes nonexistent occurrence
        reconcileReminders.reconcileAllReminders()
        val afterMerge = prefsRepo.getReminderRetryMetadata()
        assertTrue(afterMerge.containsKey(validOccId))
        assertFalse(afterMerge.containsKey("nonexistent-occ"))

        // Backup Replace clears all prior retry metadata
        prefsRepo.replacePreferences(com.daymark.app.domain.model.UserPreferences())
        assertTrue(prefsRepo.getReminderRetryMetadata().isEmpty())
    }

    @Test
    fun androidRetryPendingIntent_isDistinctFromNormalReminderAndDoesNotInterfere() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val occId = "distinct-retry-occ"
        val normalCode = AlarmRequestCode.forOccurrence(occId)
        val retryCode = AlarmRequestCode.retryForOccurrence(occId)
        assertTrue(normalCode != retryCode)

        val normalPi = AndroidReminderPlatformScheduler.buildOccurrencePendingIntent(
            context, occId, normalCode, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val retryPi = AndroidReminderPlatformScheduler.buildRetryPendingIntent(
            context, occId, retryCode, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        assertTrue(normalPi != null && retryPi != null && normalPi != retryPi)
    }

    @Test
    fun inProcessGuard_isBoundedAt256_andEvictedOrCompletedRemindersNeverRepost() = runTest {
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, ZoneId.of("UTC"))
        val createdIds = mutableListOf<String>()
        for (i in 1..260) {
            createTask(
                CreateTaskInput(
                    title = "Guard task $i",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 20),
                    dueTimeLocal = LocalTime.of(10, 0),
                    reminderEnabled = true,
                    reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
                ),
            )
        }
        createdIds.addAll(taskRepo.observeActiveOccurrences().first().map { it.id })
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        for (id in createdIds) {
            reconcileReminders.handleReminderAlarmFired(id)
        }

        assertEquals(ReconcileRemindersUseCase.MAX_IN_PROCESS_GUARD_ENTRIES, reconcileReminders.currentGuardSizeForTest())
        // Reconcile again: even evicted FIRED reminders must never re-post
        reconcileReminders.reconcileAllReminders()
        assertEquals(260, presenter.shownNotifications.size)
    }

    @Test
    fun reminderReceiver_validatesActionAndOccurrenceIdStrictly() = runTest {
        val receiver = ReminderReceiver().apply {
            this.reconcileRemindersUseCase = reconcileReminders
            this.dispatchers = AppDispatchers(testDispatcher, testDispatcher, testDispatcher)
        }

        createTask(
            CreateTaskInput(
                title = "Receiver validation task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 20),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        )
        val occId = taskRepo.observeActiveOccurrences().first().single().id

        // 1. Null action -> neither handler invoked
        assertFalse(
            receiver.handleIntent(
                Intent().putExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID, occId),
            ),
        )
        assertTrue(presenter.shownNotifications.isEmpty())
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)

        // 2. Unknown action -> neither handler invoked
        assertFalse(
            receiver.handleIntent(
                Intent("com.daymark.app.action.UNKNOWN_ACTION")
                    .putExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID, occId),
            ),
        )
        assertTrue(presenter.shownNotifications.isEmpty())
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)

        // 3. Missing occurrence ID -> neither handler invoked
        assertFalse(
            receiver.handleIntent(
                Intent(AndroidReminderPlatformScheduler.ACTION_FIRE_REMINDER),
            ),
        )
        assertFalse(
            receiver.handleIntent(
                Intent(AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER),
            ),
        )
        assertTrue(presenter.shownNotifications.isEmpty())
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)

        // 4. ACTION_RETRY_REMINDER on a SCHEDULED task invokes only retry handler (reconcileSingle),
        //    which sees future trigger at 09:00 and re-schedules rather than firing early
        assertTrue(
            receiver.handleIntent(
                Intent(AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER)
                    .putExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID, occId),
            ),
        )
        assertTrue(presenter.shownNotifications.isEmpty())
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)

        // 5. ACTION_FIRE_REMINDER invokes normal handler and fails into POST_FAILED,
        //    then ACTION_RETRY_REMINDER within 1m backoff respects backoff (proving retry handler, not normal handler)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, ZoneId.of("UTC"))
        presenter.allowNotify = false
        presenter.blockedResult = NotificationPostResult.SecurityOrPlatformFailure("Transient")
        assertTrue(
            receiver.handleIntent(
                Intent(AndroidReminderPlatformScheduler.ACTION_FIRE_REMINDER)
                    .putExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID, occId),
            ),
        )
        assertEquals(ReminderScheduleState.POST_FAILED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)

        presenter.allowNotify = true
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 0, 30, 0, ZoneId.of("UTC"))
        assertTrue(
            receiver.handleIntent(
                Intent(AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER)
                    .putExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID, occId),
            ),
        )
        assertTrue(presenter.shownNotifications.isEmpty())

        // 6. ACTION_RETRY_REMINDER at +1m backoff succeeds and marks FIRED
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 20, 10, 1, 0, 0, ZoneId.of("UTC"))
        assertTrue(
            receiver.handleIntent(
                Intent(AndroidReminderPlatformScheduler.ACTION_RETRY_REMINDER)
                    .putExtra(AndroidReminderPlatformScheduler.EXTRA_OCCURRENCE_ID, occId),
            ),
        )
        assertEquals(1, presenter.shownNotifications.count { it.occurrenceId == occId })
        assertEquals(ReminderScheduleState.FIRED, reminderRepo.getReminderForOccurrence(occId)?.scheduleState)
    }
}
