package com.daymark.app.presentation.screens.dashboard

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.datetime.AppClockTicker
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.PriorityEngine
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import com.daymark.app.domain.usecase.RescheduleTaskUseCase
import com.daymark.app.domain.usecase.UndoCompletionUseCase
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeHapticController
import com.daymark.app.testutil.FakeProfilePhotoStorage
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase2CheckboxRestorationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, ZoneId.of("UTC")),
    )

    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var vm: DashboardViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "phase2_cb.preferences_pb")
        }
        taskRepository = TaskRepositoryImpl(
            db,
            db.taskOccurrenceDao(),
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskEventDao(),
            db.reminderDao(),
        )
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        val recurrenceRepo = RecurrenceRepositoryImpl(
            db,
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskOccurrenceDao(),
            db.reminderDao(),
            db.taskEventDao(),
        )
        val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val priorityEngine = PriorityEngine()
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = FakeReminderPlatformScheduler(),
            notificationPresenter = FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepo,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        vm = DashboardViewModel(
            taskRepository = taskRepository,
            preferencesRepository = prefsRepo,
            completeTaskUseCase = CompleteTaskUseCase(taskRepository, classificationEngine, generateHorizon, reconcileReminders, reconcileStrictTracking, timeProvider),
            undoCompletionUseCase = UndoCompletionUseCase(taskRepository, analyticsRepo, reconcileReminders, reconcileStrictTracking, timeProvider),
            rescheduleTaskUseCase = RescheduleTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider),
            archiveTaskUseCase = ArchiveTaskUseCase(taskRepository, analyticsRepo, classificationEngine, trackingEngine, reconcileReminders, reconcileStrictTracking, timeProvider),
            deleteTaskUseCase = DeleteTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking),
            deleteRecurringTaskUseCase = DeleteRecurringTaskUseCase(
                taskRepository = taskRepository,
                recurrenceRepository = recurrenceRepo,
                reminderRepository = reminderRepo,
                reconcileRemindersUseCase = reconcileReminders,
                reconcileStrictTrackingUseCase = reconcileStrictTracking,
                timeProvider = timeProvider,
            ),
            generateHorizonOccurrencesUseCase = generateHorizon,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
            hapticController = FakeHapticController(),
            classificationEngine = classificationEngine,
            priorityEngine = priorityEngine,
            timeProvider = timeProvider,
            profilePhotoStorage = FakeProfilePhotoStorage(),
            dispatchers = AppDispatchers(
                io = testDispatcher,
                default = testDispatcher,
                main = testDispatcher,
            ),
            appClockTicker = AppClockTicker(),
        )
    }

    @After
    fun tearDown() = runBlocking {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
        shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
    }

    @Test
    fun `checkbox complete and restore updates dashboard immediately and reconciles reminders`() = runBlocking {
        withTimeout(10_000) {
            val created = createTask(
                CreateTaskInput(
                    title = "Pay bill",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 10),
                    dueTimeLocal = LocalTime.of(16, 0),
                    reminderEnabled = true,
                    reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
                ),
            ) as CreateTaskResult.Success

            val initialState = vm.uiState.first { it.todayTaskCards.size == 1 }
            assertEquals(0, initialState.completedTaskCards.size)

            vm.completeTask(created.occurrenceId)
            val completedState = vm.uiState.first { it.completedTaskCards.size == 1 && it.todayTaskCards.isEmpty() }
            assertEquals(0, completedState.todayTaskCards.size)
            assertEquals(
                ReminderScheduleState.CANCELLED,
                taskRepository.getOccurrenceDetails(created.occurrenceId)!!.reminder?.scheduleState,
            )

            vm.undoCompletion(created.occurrenceId)
            val restoredState = vm.uiState.first { it.todayTaskCards.size == 1 && it.completedTaskCards.isEmpty() }
            assertEquals(0, restoredState.completedTaskCards.size)
            val restored = taskRepository.getOccurrenceDetails(created.occurrenceId)!!
            assertEquals(OccurrenceStatus.PENDING, restored.occurrence.status)
            assertEquals(ReminderScheduleState.SCHEDULED, restored.reminder?.scheduleState)
            val events = taskRepository.observeEventsForOccurrence(created.occurrenceId).first()
            assertTrue(events.any { it.eventType == TaskEventType.UNDONE })
        }
        Unit
    }

    @Test
    fun `restoring single recurring occurrence does not affect sibling occurrences`() = runBlocking {
        withTimeout(10_000) {
            createTask(
                CreateTaskInput(
                    title = "Morning stretch",
                    priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 10),
                    dueTimeLocal = LocalTime.of(18, 0),
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                ),
            ) as CreateTaskResult.Success

            val allOccurrences = taskRepository.observeActiveOccurrences().first()
            val todayOcc = allOccurrences.first { it.dueDateLocal == LocalDate.of(2026, 12, 10) }
            val tomorrowOcc = allOccurrences.first { it.dueDateLocal == LocalDate.of(2026, 12, 11) }

            vm.uiState.first { it.todayTaskCards.size == 1 }
            vm.completeTask(todayOcc.id)
            vm.uiState.first { it.completedTaskCards.size == 1 }

            vm.completeTask(tomorrowOcc.id)
            vm.uiState.first { it.completedTaskCards.size == 2 }

            vm.undoCompletion(todayOcc.id)
            vm.uiState.first { it.completedTaskCards.size == 1 && it.todayTaskCards.size == 1 }

            assertEquals(OccurrenceStatus.PENDING, taskRepository.getOccurrenceById(todayOcc.id)!!.status)
            assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(tomorrowOcc.id)!!.status)
        }
        Unit
    }

    @Test
    fun `rapid repeated checkbox taps are deduplicated without duplicate lifecycle events`() = runBlocking {
        withTimeout(10_000) {
            val created = createTask(
                CreateTaskInput(
                    title = "Debounce test",
                    priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 10),
                ),
            ) as CreateTaskResult.Success

            vm.uiState.first { it.todayTaskCards.size == 1 }
            vm.completeTask(created.occurrenceId)
            vm.completeTask(created.occurrenceId)
            vm.completeTask(created.occurrenceId)
            vm.uiState.first { it.completedTaskCards.size == 1 }

            val eventsAfterComplete = taskRepository.observeEventsForOccurrence(created.occurrenceId).first()
            assertEquals(1, eventsAfterComplete.count { it.eventType == TaskEventType.COMPLETED_ON_TIME })

            vm.undoCompletion(created.occurrenceId)
            vm.undoCompletion(created.occurrenceId)
            vm.undoCompletion(created.occurrenceId)
            vm.uiState.first { it.todayTaskCards.size == 1 && it.completedTaskCards.isEmpty() }

            val eventsAfterUndo = taskRepository.observeEventsForOccurrence(created.occurrenceId).first()
            assertEquals(1, eventsAfterUndo.count { it.eventType == TaskEventType.UNDONE })
        }
        Unit
    }
}
