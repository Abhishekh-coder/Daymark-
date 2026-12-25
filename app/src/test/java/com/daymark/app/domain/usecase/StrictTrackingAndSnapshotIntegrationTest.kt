package com.daymark.app.domain.usecase

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.mockk.slot
import io.mockk.verify
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.PriorityEngine
import com.daymark.app.domain.engine.ProgressEngine
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.presentation.screens.dashboard.DashboardViewModel
import com.daymark.app.presentation.screens.progress.DailyProgressViewModel
import com.daymark.app.presentation.screens.tracking.StrictTrackingViewModel
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeHapticController
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import com.daymark.app.worker.DailyRolloverMaintenanceWorker
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
class StrictTrackingAndSnapshotIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var dsScope: CoroutineScope
    private lateinit var db: DaymarkDatabase
    private lateinit var timeProvider: FakeDaymarkTimeProvider
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var analyticsRepository: AnalyticsRepositoryImpl
    private lateinit var prefsRepository: PreferencesRepositoryImpl

    private lateinit var trackingEngine: TrackingEngine
    private lateinit var progressEngine: ProgressEngine
    private lateinit var reconcileStrictTracking: ReconcileStrictTrackingUseCase
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var undoCompletion: UndoCompletionUseCase
    private lateinit var rescheduleTask: RescheduleTaskUseCase
    private lateinit var archiveTask: ArchiveTaskUseCase
    private lateinit var restoreTask: RestoreTaskUseCase
    private lateinit var deleteTask: DeleteTaskUseCase
    private lateinit var generateHorizon: GenerateHorizonOccurrencesUseCase
    private lateinit var reconcileReminders: ReconcileRemindersUseCase

    private val startZoned = ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, ZoneId.of("UTC"))

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "strict_tracking_test.preferences_pb")
        }

        timeProvider = FakeDaymarkTimeProvider(startZoned)
        taskRepository = TaskRepositoryImpl(
            db,
            db.taskOccurrenceDao(),
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskEventDao(),
            db.reminderDao(),
        )
        val recurrenceRepo = RecurrenceRepositoryImpl(
            db,
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskOccurrenceDao(),
            db.reminderDao(),
            db.taskEventDao(),
        )
        val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        analyticsRepository = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        prefsRepository = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))

        val classificationEngine = TaskClassificationEngine(timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        progressEngine = ProgressEngine(trackingEngine, timeProvider)
        generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)

        reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepository,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = FakeReminderPlatformScheduler(),
            notificationPresenter = FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )

        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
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
    fun `missed to rescheduled to completed on time retains audit history and reverses snapshots accurately on Undo`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val res1 = createTask(
            CreateTaskInput(
                title = "Pay Electric Bill",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(10, 0),
            ),
        ) as CreateTaskResult.Success
        val res2 = createTask(
            CreateTaskInput(
                title = "Morning Workout",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(18, 0),
            ),
        ) as CreateTaskResult.Success

        // Cross midnight to Dec 11 -> task 1 becomes MISSED cleanly, repeated reconcile adds 0 duplicates
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 11, 0, 5, 0, 0, ZoneId.of("UTC"))
        assertEquals(2, reconcileStrictTracking())
        assertEquals(0, reconcileStrictTracking())
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(res1.occurrenceId)?.status)

        val snapAfterMiss = analyticsRepository.getSnapshot(dec10)!!
        assertEquals(2, snapAfterMiss.scheduledCount)
        assertEquals(2, snapAfterMiss.missedCount)
        assertEquals(0, snapAfterMiss.pendingEndOfDayCount)

        // Reschedule missed task 1 to Dec 12 10:00 and complete it ON TIME at Dec 12 09:00
        assertTrue(rescheduleTask(res1.occurrenceId, LocalDate.of(2026, 12, 12), LocalTime.of(10, 0)))
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 12, 9, 0, 0, 0, ZoneId.of("UTC"))
        reconcileStrictTracking()
        assertTrue(completeTask(res1.occurrenceId))

        val eventsTask1 = analyticsRepository.getEventsForOccurrence(res1.occurrenceId)
        assertTrue(eventsTask1.any { it.eventType == TaskEventType.MARKED_MISSED })
        assertTrue(eventsTask1.any { it.eventType == TaskEventType.RESCHEDULED })
        assertTrue(eventsTask1.any { it.eventType == TaskEventType.COMPLETED_ON_TIME })

        // Undo completion -> restores PENDING (for Dec 12 10:00) and reverses Dec 12 completed snapshot
        assertTrue(undoCompletion(res1.occurrenceId))
        val dec12SnapAfterUndo = analyticsRepository.getSnapshot(LocalDate.of(2026, 12, 12))!!
        assertEquals(1, dec12SnapAfterUndo.scheduledCount)
        assertEquals(0, dec12SnapAfterUndo.completedOnTimeCount)
        assertEquals(0, dec12SnapAfterUndo.completedLateCount)

        // Task 2 on Dec 10 remained preserved (status MISSED)
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(res2.occurrenceId)?.status)
    }

    @Test
    fun `archiving preserves historical stats and Strict Tracking aligns with Daily Progress and Dashboard`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)

        // Create a daily recurring task starting Dec 10 (generates future horizon up to Dec 24)
        val recurring = createTask(
            CreateTaskInput(
                title = "Daily Reading",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(20, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        // Plus one-time task due today
        val oneTime = createTask(
            CreateTaskInput(
                title = "Prepare Slides",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(12, 0),
            ),
        ) as CreateTaskResult.Success

        // Complete recurring Today occurrence and then ARCHIVE it
        assertTrue(completeTask(recurring.occurrenceId))
        assertTrue(archiveTask(recurring.occurrenceId))

        // Same-day Late after 12:00 stays PENDING (not MISSED) until midnight, and completes as COMPLETED_LATE
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 14, 0, 0, 0, ZoneId.of("UTC"))
        assertEquals(0, reconcileStrictTracking())
        assertTrue(completeTask(oneTime.occurrenceId))
        assertEquals(OccurrenceStatus.COMPLETED_LATE, taskRepository.getOccurrenceById(oneTime.occurrenceId)?.status)

        val progressVm = DailyProgressViewModel(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            preferencesRepository = prefsRepository,
            progressEngine = progressEngine,
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
            timeProvider = timeProvider,
        )
        val trackingVm = StrictTrackingViewModel(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = trackingEngine,
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
            timeProvider = timeProvider,
        )
        val dashboardVm = DashboardViewModel(
            taskRepository = taskRepository,
            preferencesRepository = prefsRepository,
            completeTaskUseCase = completeTask,
            undoCompletionUseCase = undoCompletion,
            rescheduleTaskUseCase = rescheduleTask,
            archiveTaskUseCase = archiveTask,
            deleteTaskUseCase = deleteTask,
            deleteRecurringTaskUseCase = DeleteRecurringTaskUseCase(
                taskRepository = taskRepository,
                recurrenceRepository = RecurrenceRepositoryImpl(
                    db, db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskOccurrenceDao(), db.reminderDao(), db.taskEventDao(),
                ),
                reminderRepository = ReminderRepositoryImpl(db.reminderDao()),
                reconcileRemindersUseCase = reconcileReminders,
                reconcileStrictTrackingUseCase = reconcileStrictTracking,
                timeProvider = timeProvider,
            ),
            generateHorizonOccurrencesUseCase = generateHorizon,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
            hapticController = FakeHapticController(),
            classificationEngine = TaskClassificationEngine(timeProvider),
            priorityEngine = PriorityEngine(),
            timeProvider = timeProvider,
            profilePhotoStorage = com.daymark.app.testutil.FakeProfilePhotoStorage(),
            dispatchers = com.daymark.app.core.common.AppDispatchers(
                io = testDispatcher,
                default = testDispatcher,
                main = testDispatcher,
            ),
        )

        val progressState = progressVm.uiState.first { it.scheduledTodayCount == 2 }
        // Archived completed recurring task STILL preserved in Daily Progress & Strict Tracking;
        // future recurring occurrences Dec 11..Dec 24 excluded from Today's scheduledCount (strictly 2)!
        assertEquals(2, progressState.scheduledTodayCount)
        assertEquals(2, progressState.completedTodayCount)
        assertEquals(100, progressState.todayCompletionPercent)

        val strictState = trackingVm.uiState.first { it.onTimeCount == 1 && it.completedLateCount == 1 }
        assertEquals(1, strictState.onTimeCount)
        assertEquals(1, strictState.completedLateCount)
        assertEquals(0, strictState.currentlyMissedCount)

        // Dashboard only reflects non-archived tasks (oneTime completed today = 1 / 1 = 100%)
        val dashState = dashboardVm.uiState.first { it.scheduledTodayCount == 1 }
        assertEquals(1, dashState.completedTodayCount)
        assertEquals(100, dashState.completionPercent)

        // Undo same-day late completion -> restores PENDING (Late in Today), then crossing midnight marks MISSED
        assertTrue(undoCompletion(oneTime.occurrenceId))
        assertEquals(OccurrenceStatus.PENDING, taskRepository.getOccurrenceById(oneTime.occurrenceId)?.status)
        val strictAfterUndo = trackingVm.uiState.first { it.completedLateCount == 0 && it.currentlyMissedCount == 0 }
        assertEquals(1, strictAfterUndo.onTimeCount)
        assertEquals(0, strictAfterUndo.completedLateCount)
        assertEquals(0, strictAfterUndo.currentlyMissedCount)

        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 11, 0, 5, 0, 0, ZoneId.of("UTC"))
        assertEquals(1, reconcileStrictTracking())
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(oneTime.occurrenceId)?.status)
        val strictAfterMidnight = trackingVm.uiState.first { it.currentlyMissedCount == 1 }
        assertEquals(1, strictAfterMidnight.currentlyMissedCount)
    }

    @Test
    fun `DailyRolloverMaintenanceWorker reconciles missed tasks without generating recurring occurrences and survives timezone shift`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        // Daily series starting Dec 10 with dueTime 23:00 UTC -> at Dec 10 19:00 UTC not missed.
        // Switching timezone to Asia/Kolkata (+05:30) keeps local wall clock 23:00, local time becomes Dec 11 00:30 IST -> Dec 10 expires!
        val created = createTask(
            CreateTaskInput(
                title = "Nightly Journal",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(23, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val countBeforeWorker = taskRepository.getAllOccurrencesIncludingArchived().size

        // Shift device timezone +5:30 cleanly
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 11, 0, 30, 0, 0, ZoneId.of("Asia/Kolkata"))

        val worker = DailyRolloverMaintenanceWorker(
            appContext = ApplicationProvider.getApplicationContext(),
            workerParams = mockk(relaxed = true),
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
        )
        val result = worker.doWork()
        assertEquals(androidx.work.ListenableWorker.Result.success(), result)

        // Worker marked Dec 10 missed cleanly without creating any extra recurring occurrences!
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(created.occurrenceId)?.status)
        assertEquals(countBeforeWorker, taskRepository.getAllOccurrencesIncludingArchived().size)
        val dec10Snap = analyticsRepository.getSnapshot(dec10)!!
        assertEquals(1, dec10Snap.missedCount)
    }

    @Test
    fun `A to B to A rescheduling in Room produces 3 distinct missed events with zero per-window duplicates`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val ist = ZoneId.of("Asia/Kolkata")
        val est = ZoneId.of("America/New_York")

        timeProvider.currentZoned = ZonedDateTime.of(dec10, LocalTime.of(8, 0), ist)
        val created = createTask(
            CreateTaskInput(
                title = "Pay Tuition",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(10, 0),
            ),
        ) as CreateTaskResult.Success
        val id = created.occurrenceId

        // 1. Miss deadline A (Dec 10 -> midnight rollover Dec 11)
        timeProvider.currentZoned = ZonedDateTime.of(dec10.plusDays(1), LocalTime.of(0, 5), ist)
        assertEquals(1, reconcileStrictTracking())
        assertEquals(0, reconcileStrictTracking())

        // 2. Reschedule to deadline B (Dec 11 14:00 IST) and miss B at Dec 12 midnight
        timeProvider.currentZoned = ZonedDateTime.of(dec10.plusDays(1), LocalTime.of(10, 10), ist)
        assertTrue(rescheduleTask(id, dec10.plusDays(1), LocalTime.of(14, 0)))
        timeProvider.currentZoned = ZonedDateTime.of(dec10.plusDays(2), LocalTime.of(0, 5), ist)
        assertEquals(1, reconcileStrictTracking())
        assertEquals(0, reconcileStrictTracking())

        // 3. Travel westward (00:05 IST Dec 12 = 13:35 EST Dec 11),
        // reschedule to Dec 12 10:00 EST, and miss at Dec 13 midnight!
        timeProvider.currentZoned = ZonedDateTime.of(dec10.plusDays(2), LocalTime.of(0, 10), ist).withZoneSameInstant(est)
        assertTrue(rescheduleTask(id, dec10.plusDays(2), LocalTime.of(10, 0)))
        assertEquals(OccurrenceStatus.PENDING, taskRepository.getOccurrenceById(id)?.status)
        timeProvider.currentZoned = ZonedDateTime.of(dec10.plusDays(3), LocalTime.of(0, 5), est)
        assertEquals(1, reconcileStrictTracking())
        assertEquals(0, reconcileStrictTracking())

        val events = analyticsRepository.getEventsForOccurrence(id)
        val missed = events.filter { it.eventType == TaskEventType.MARKED_MISSED }
        val rescheduled = events.filter { it.eventType == TaskEventType.RESCHEDULED }
        assertEquals(3, missed.size)
        assertEquals(2, rescheduled.size)
        assertEquals(3, missed.mapNotNull { it.newStateJson }.distinct().size)
    }

    @Test
    fun `archived lifecycle before and after deadline preserves consistent snapshots across midnight and restore`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val dec11 = LocalDate.of(2026, 12, 11)

        // Task 1: Archive BEFORE deadline (17:00), cross midnight, then restore AFTER deadline on Dec 11
        timeProvider.currentZoned = ZonedDateTime.of(dec10, LocalTime.of(10, 0), ZoneId.of("UTC"))
        val tBeforeId = (createTask(
            CreateTaskInput(
                title = "Archive Before Deadline",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(17, 0),
            ),
        ) as CreateTaskResult.Success).occurrenceId
        assertTrue(archiveTask(tBeforeId))
        val snapBeforeMidnight = analyticsRepository.getSnapshot(dec10)!!
        assertEquals(0, snapBeforeMidnight.scheduledCount)
        assertEquals(0, snapBeforeMidnight.pendingEndOfDayCount)
        assertEquals(0, snapBeforeMidnight.missedCount)

        // Cross midnight to Dec 11 -> archived pending task must NOT become MISSED or modify Dec 10 snapshot
        timeProvider.currentZoned = ZonedDateTime.of(dec11, LocalTime.of(8, 0), ZoneId.of("UTC"))
        assertEquals(0, reconcileStrictTracking())
        val occStillArchived = taskRepository.getOccurrenceById(tBeforeId)!!
        assertEquals(OccurrenceStatus.PENDING, occStillArchived.status)
        val snapAfterMidnight = analyticsRepository.getSnapshot(dec10)!!
        assertEquals(snapBeforeMidnight.scheduledCount, snapAfterMidnight.scheduledCount)
        assertEquals(snapBeforeMidnight.missedCount, snapAfterMidnight.missedCount)
        assertEquals(snapBeforeMidnight.pendingEndOfDayCount, snapAfterMidnight.pendingEndOfDayCount)

        // Restore on Dec 11 (after deadline): historical Dec 10 snapshot remains untouched; Dec 11 rollover detects Overdue -> MISSED
        assertTrue(restoreTask(tBeforeId))
        val snapDec10AfterRestore = analyticsRepository.getSnapshot(dec10)!!
        assertEquals(0, snapDec10AfterRestore.scheduledCount)
        assertEquals(1, reconcileStrictTracking())
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(tBeforeId)?.status)

        // Task 2: Archive & Restore BEFORE deadline same day
        timeProvider.currentZoned = ZonedDateTime.of(dec11, LocalTime.of(9, 0), ZoneId.of("UTC"))
        val tSameDayId = (createTask(
            CreateTaskInput(
                title = "Restore Before Deadline",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec11,
                dueTimeLocal = LocalTime.of(17, 0),
            ),
        ) as CreateTaskResult.Success).occurrenceId
        assertTrue(archiveTask(tSameDayId))
        assertEquals(0, analyticsRepository.getSnapshot(dec11)!!.scheduledCount)
        assertTrue(restoreTask(tSameDayId))
        val dec11Restored = analyticsRepository.getSnapshot(dec11)!!
        assertEquals(1, dec11Restored.scheduledCount)
        assertEquals(1, dec11Restored.pendingEndOfDayCount)

        // Task 3: Archive AFTER due date ends (Dec 12) -> transitions to MISSED & preserves Dec 11 missed snapshot
        timeProvider.currentZoned = ZonedDateTime.of(dec11.plusDays(1), LocalTime.of(1, 0), ZoneId.of("UTC"))
        assertTrue(archiveTask(tSameDayId))
        val occAfterLateArchive = taskRepository.getOccurrenceById(tSameDayId)!!
        assertEquals(OccurrenceStatus.MISSED, occAfterLateArchive.status)
        assertEquals(OccurrenceStatus.MISSED, occAfterLateArchive.preArchiveStatus)
        val dec11Final = analyticsRepository.getSnapshot(dec11)!!
        assertEquals(1, dec11Final.scheduledCount)
        assertEquals(1, dec11Final.missedCount)
        assertEquals(0, dec11Final.pendingEndOfDayCount)

        // Rebuilding historical snapshot identically reproduces prior values when underlying data unchanged
        val rebuiltDec11 = trackingEngine.buildDailySnapshot(
            dateLocal = dec11,
            occurrencesIncludingArchived = taskRepository.getAllOccurrencesIncludingArchived(),
            allEvents = analyticsRepository.getAllEvents(),
            nowZoned = timeProvider.nowZoned(),
            nowEpochMs = timeProvider.nowInstantEpochMs(),
        )
        assertEquals(dec11Final.scheduledCount, rebuiltDec11.scheduledCount)
        assertEquals(dec11Final.missedCount, rebuiltDec11.missedCount)
        assertEquals(dec11Final.pendingEndOfDayCount, rebuiltDec11.pendingEndOfDayCount)
        assertEquals(dec11Final.completionRatePercent, rebuiltDec11.completionRatePercent, 0.001f)
    }

    @Test
    fun `scheduleBestEffortPeriodic enqueues unique work with KEEP policy and targets DailyRolloverMaintenanceWorker`() {
        val mockWorkManager = mockk<WorkManager>(relaxed = true)
        val requestSlot = slot<PeriodicWorkRequest>()

        DailyRolloverMaintenanceWorker.scheduleBestEffortPeriodic(mockWorkManager)

        verify(exactly = 1) {
            mockWorkManager.enqueueUniquePeriodicWork(
                DailyRolloverMaintenanceWorker.UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                capture(requestSlot),
            )
        }
        assertEquals(
            DailyRolloverMaintenanceWorker::class.java.name,
            requestSlot.captured.workSpec.workerClassName,
        )
        assertEquals(24L * 60L * 60L * 1000L, requestSlot.captured.workSpec.intervalDuration)
    }
}
