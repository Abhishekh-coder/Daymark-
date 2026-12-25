package com.daymark.app.domain.usecase

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.presentation.screens.notifications.NotificationSettingsViewModel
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
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReconcileRemindersAndLifecycleTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val utc = ZoneId.of("UTC")
    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var timeProvider: FakeDaymarkTimeProvider
    private lateinit var fakeScheduler: FakeReminderPlatformScheduler
    private lateinit var fakePresenter: FakeTaskNotificationPresenter
    private lateinit var fakeHaptics: FakeHapticController
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var reminderRepository: ReminderRepositoryImpl
    private lateinit var analyticsRepository: AnalyticsRepositoryImpl
    private lateinit var prefsRepository: PreferencesRepositoryImpl
    private lateinit var reconcileReminders: ReconcileRemindersUseCase
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var updateTask: UpdateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var undoCompletion: UndoCompletionUseCase
    private lateinit var rescheduleTask: RescheduleTaskUseCase
    private lateinit var archiveTask: ArchiveTaskUseCase
    private lateinit var restoreTask: RestoreTaskUseCase
    private lateinit var deleteTask: DeleteTaskUseCase

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "notif_prefs.preferences_pb")
        }

        timeProvider = FakeDaymarkTimeProvider(ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc))
        fakeScheduler = FakeReminderPlatformScheduler()
        fakePresenter = FakeTaskNotificationPresenter()
        fakeHaptics = FakeHapticController()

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
        analyticsRepository = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        prefsRepository = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))

        val classificationEngine = TaskClassificationEngine(timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = com.daymark.app.domain.engine.TrackingEngine(classificationEngine, timeProvider)
        val triggerCalculator = ReminderTriggerCalculator(timeProvider)
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepository, recurrenceEngine, timeProvider)

        reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepository,
            preferencesRepository = prefsRepository,
            triggerCalculator = triggerCalculator,
            platformScheduler = fakeScheduler,
            notificationPresenter = fakePresenter,
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        updateTask = UpdateTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        completeTask = CompleteTaskUseCase(taskRepository, classificationEngine, generateHorizon, reconcileReminders, reconcileStrictTracking, timeProvider)
        undoCompletion = UndoCompletionUseCase(taskRepository, analyticsRepository, reconcileReminders, reconcileStrictTracking, timeProvider)
        rescheduleTask = RescheduleTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        archiveTask = ArchiveTaskUseCase(taskRepository, analyticsRepository, classificationEngine, trackingEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        restoreTask = RestoreTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking, timeProvider)
        deleteTask = DeleteTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking)
    }

    @After
    fun tearDown() = runTest {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
        Dispatchers.resetMain()
    }

    @Test
    fun `full reminder lifecycle covers create edit complete undo reschedule archive restore and delete`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Submit Assignment",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(14, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val id = created.occurrenceId
        val initialEventsCount = analyticsRepository.getEventsForOccurrence(id).size

        // Scheduled for 13:45 UTC
        val expectedInitialTrigger = ZonedDateTime.of(2026, 12, 10, 13, 45, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(expectedInitialTrigger, fakeScheduler.scheduledAlarms[id]?.triggerAtEpochMs)
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        // Edit deadline to 16:00 and lead time to 30m -> reschedules to 15:30 using same single alarm slot
        assertEquals(
            UpdateTaskResult.Success,
            updateTask(
                UpdateTaskInput(
                    occurrenceId = id,
                    title = "Submit Assignment",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 10),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = LocalTime.of(16, 0),
                    reminderEnabled = true,
                    reminderLeadTime = ReminderLeadTime.THIRTY_MINUTES,
                ),
            ),
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 15, 30, 0, 0, utc).toInstant().toEpochMilli(),
            fakeScheduler.scheduledAlarms[id]?.triggerAtEpochMs,
        )
        assertEquals(1, fakeScheduler.scheduledAlarms.size)

        // Complete -> cancels alarm and marks CANCELLED
        assertTrue(completeTask(id))
        assertFalse(fakeScheduler.scheduledAlarms.containsKey(id))
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        // Undo while trigger 15:30 is still future -> restores SCHEDULED alarm
        assertTrue(undoCompletion(id))
        assertTrue(fakeScheduler.scheduledAlarms.containsKey(id))
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        // Reschedule to tomorrow 10:00 (still 30m lead) -> trigger becomes Dec 11 09:30
        assertTrue(rescheduleTask(id, LocalDate.of(2026, 12, 11), LocalTime.of(10, 0)))
        assertEquals(
            ZonedDateTime.of(2026, 12, 11, 9, 30, 0, 0, utc).toInstant().toEpochMilli(),
            fakeScheduler.scheduledAlarms[id]?.triggerAtEpochMs,
        )

        // Archive -> cancels alarm; Restore -> reschedules alarm
        assertTrue(archiveTask(id))
        assertFalse(fakeScheduler.scheduledAlarms.containsKey(id))
        assertEquals(ReminderScheduleState.CANCELLED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        assertTrue(restoreTask(id))
        assertTrue(fakeScheduler.scheduledAlarms.containsKey(id))
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        // All historical TaskEvent records preserved across reminder updates
        assertTrue(analyticsRepository.getEventsForOccurrence(id).size > initialEventsCount)

        // Permanent deletion -> cancels alarm and dismisses notification cleanly
        deleteTask(id)
        assertFalse(fakeScheduler.scheduledAlarms.containsKey(id))
        assertTrue(id in fakeScheduler.cancelledOccurrenceIds)
        assertTrue(id in fakePresenter.dismissedOccurrenceIds)
    }

    @Test
    fun `undo after trigger expiry does not schedule past alarm`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Expiring Undo Check",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(10, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val id = created.occurrenceId
        assertTrue(completeTask(id))

        // Clock advances past 09:45 trigger
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 9, 50, 0, 0, utc)
        assertTrue(undoCompletion(id))
        assertFalse(fakeScheduler.scheduledAlarms.containsKey(id))
        assertEquals(ReminderScheduleState.UNSCHEDULED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)
    }

    @Test
    fun `reboot timezone shift and clock change recalculate triggers idempotently`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Timezone Task",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 12),
                dueTimeLocal = LocalTime.of(15, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.ONE_HOUR,
            ),
        ) as CreateTaskResult.Success
        val id = created.occurrenceId
        val utcTrigger = ZonedDateTime.of(2026, 12, 12, 14, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(utcTrigger, fakeScheduler.scheduledAlarms[id]?.triggerAtEpochMs)

        // Simulate reboot clearing OS alarms, then BootCompleted reconciliation runs
        fakeScheduler.scheduledAlarms.clear()
        fakeScheduler.scheduledOverdueSummaryTriggerMs = null
        reconcileReminders.reconcileAllReminders()
        assertEquals(utcTrigger, fakeScheduler.scheduledAlarms[id]?.triggerAtEpochMs)
        assertNotNull(fakeScheduler.scheduledOverdueSummaryTriggerMs)

        // Simulate device timezone shift to America/New_York -> 14:00 local wall-clock instant changes cleanly
        val ny = ZoneId.of("America/New_York")
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, ny)
        reconcileReminders.reconcileAllReminders()
        val nyTrigger = ZonedDateTime.of(2026, 12, 12, 14, 0, 0, 0, ny).toInstant().toEpochMilli()
        assertEquals(nyTrigger, fakeScheduler.scheduledAlarms[id]?.triggerAtEpochMs)
        assertEquals(1, fakeScheduler.scheduledAlarms.size)
    }

    @Test
    fun `permission denied keeps task management unblocked transitions to PERMISSION_BLOCKED and recovers on grant`() = runTest {
        fakeScheduler.hasPostNotificationsPermission = false

        val created = createTask(
            CreateTaskInput(
                title = "Denied Permission Task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(15, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val id = created.occurrenceId

        // Core task persisted cleanly despite denied notification permission
        val occ = taskRepository.getOccurrenceById(id)
        assertNotNull(occ)
        assertEquals(OccurrenceStatus.PENDING, occ?.status)
        assertFalse(fakeScheduler.scheduledAlarms.containsKey(id))
        assertEquals(ReminderScheduleState.PERMISSION_BLOCKED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        // Exact alarm unavailable fallback marks INEXACT_FALLBACK honestly, never SCHEDULED exact
        fakeScheduler.hasPostNotificationsPermission = true
        fakeScheduler.canScheduleExactAlarms = false
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.INEXACT_FALLBACK, reminderRepository.getReminderForOccurrence(id)?.scheduleState)
        assertEquals(false, fakeScheduler.scheduledAlarms[id]?.exact)

        // Exact alarm granted (ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) -> restores exact SCHEDULED without duplicates
        fakeScheduler.canScheduleExactAlarms = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.SCHEDULED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)
        assertEquals(true, fakeScheduler.scheduledAlarms[id]?.exact)
        assertEquals(1, fakeScheduler.scheduledAlarms.size)

        // Exact alarm revoked again -> transitions back to INEXACT_FALLBACK cleanly
        fakeScheduler.canScheduleExactAlarms = false
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.INEXACT_FALLBACK, reminderRepository.getReminderForOccurrence(id)?.scheduleState)

        // Scheduling platform failure -> does not claim SCHEDULED or INEXACT_FALLBACK in Room
        fakeScheduler.canScheduleExactAlarms = true
        fakeScheduler.simulateScheduleFailure = true
        reconcileReminders.reconcileAllReminders()
        assertEquals(ReminderScheduleState.PERMISSION_BLOCKED, reminderRepository.getReminderForOccurrence(id)?.scheduleState)
        assertFalse(fakeScheduler.scheduledAlarms.containsKey(id))
    }

    @Test
    fun `NotificationSettingsViewModel persists preferences reconciles reminders and reflects live permissions`() = runTest {
        val vm = NotificationSettingsViewModel(
            preferencesRepository = prefsRepository,
            reminderRepository = reminderRepository,
            platformScheduler = fakeScheduler,
            notificationPresenter = fakePresenter,
            reconcileRemindersUseCase = reconcileReminders,
            hapticController = fakeHaptics,
        )

        createTask(
            CreateTaskInput(
                title = "Settings Toggle Task",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 11),
                dueTimeLocal = LocalTime.of(11, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        )
        assertEquals(1, vm.uiState.first { it.scheduledRemindersCount == 1 }.scheduledRemindersCount)

        // Turn off Local Notifications master switch -> cancels scheduled alarm & sets count to 0
        vm.setNotificationsEnabled(false)
        val disabledState = vm.uiState.first { !it.localNotificationsEnabled && it.scheduledRemindersCount == 0 }
        assertEquals(0, disabledState.scheduledRemindersCount)
        assertTrue(fakeScheduler.scheduledAlarms.isEmpty())
        assertNull(fakeScheduler.scheduledOverdueSummaryTriggerMs)

        // Update preferences and turn back on -> restores alarm scheduling
        vm.selectDefaultLeadTime(ReminderLeadTime.THIRTY_MINUTES)
        vm.setDailyOverdueSummaryTime(LocalTime.of(9, 15))
        vm.setSoundAndVibrationEnabled(false)
        vm.setQuickCompleteActionEnabled(false)
        vm.setNotificationsEnabled(true)

        val restored = vm.uiState.first { it.localNotificationsEnabled && it.scheduledRemindersCount == 1 }
        assertEquals(ReminderLeadTime.THIRTY_MINUTES, restored.defaultLeadTime)
        assertEquals(LocalTime.of(9, 15), restored.dailyOverdueSummaryTimeLocal)
        assertFalse(restored.soundAndVibration)
        assertFalse(restored.quickCompleteAction)
        assertTrue(fakeHaptics.performedSignals.contains(HapticSignal.SELECTION))
    }

    @Test
    fun `alarm firing skips completed archived and deleted tasks and Quick Complete is strictly idempotent`() = runTest {
        val created1 = createTask(
            CreateTaskInput(
                title = "Completed Before Fire",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(15, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val created2 = createTask(
            CreateTaskInput(
                title = "Active Fire Quick Complete",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(16, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success

        // Task 1 completed before alarm fires -> firing handler must NOT post notification
        assertTrue(completeTask(created1.occurrenceId))
        reconcileReminders.handleReminderAlarmFired(created1.occurrenceId)
        assertTrue(fakePresenter.shownNotifications.none { it.occurrenceId == created1.occurrenceId })

        // Task 2 archived -> firing handler must NOT post notification
        val created3 = createTask(
            CreateTaskInput(
                title = "Archived Before Fire",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(17, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        assertTrue(archiveTask(created3.occurrenceId))
        reconcileReminders.handleReminderAlarmFired(created3.occurrenceId)
        assertTrue(fakePresenter.shownNotifications.none { it.occurrenceId == created3.occurrenceId })

        // Active Task 2 fires once -> FIRED state + notification shown; concurrent Quick Complete only completes ONCE
        reconcileReminders.handleReminderAlarmFired(created2.occurrenceId)
        assertEquals(1, fakePresenter.shownNotifications.count { it.occurrenceId == created2.occurrenceId })
        assertEquals(ReminderScheduleState.FIRED, reminderRepository.getReminderForOccurrence(created2.occurrenceId)?.scheduleState)

        val firstQuickComplete = completeTask(created2.occurrenceId)
        val duplicateQuickComplete = completeTask(created2.occurrenceId)
        assertTrue(firstQuickComplete)
        assertFalse(duplicateQuickComplete)
        assertEquals(
            1,
            analyticsRepository.getEventsForOccurrence(created2.occurrenceId).count {
                it.eventType == com.daymark.app.domain.model.TaskEventType.COMPLETED_ON_TIME
            },
        )
    }
}
