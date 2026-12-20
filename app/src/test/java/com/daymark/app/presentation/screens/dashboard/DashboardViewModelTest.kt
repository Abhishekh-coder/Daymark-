package com.daymark.app.presentation.screens.dashboard

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.PriorityEngine
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.RescheduleTaskUseCase
import com.daymark.app.domain.usecase.UndoCompletionUseCase
import com.daymark.app.testutil.FakeDaymarkTimeProvider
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
class DashboardViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 10, 12, 0, 0, 0, ZoneId.of("UTC")),
    )

    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var prefsRepo: PreferencesRepositoryImpl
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
            File(tempFolder.root, "dash_vm.preferences_pb")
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
        val reminderRepo = com.daymark.app.data.repository.ReminderRepositoryImpl(db.reminderDao())
        val recurrenceRepo = RecurrenceRepositoryImpl(
            db,
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskOccurrenceDao(),
            db.reminderDao(),
            db.taskEventDao(),
        )
        prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))

        val classificationEngine = TaskClassificationEngine(timeProvider)
        val priorityEngine = PriorityEngine()
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = com.daymark.app.domain.engine.TrackingEngine(classificationEngine, timeProvider)
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)
        val reconcileReminders = com.daymark.app.domain.usecase.ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = com.daymark.app.domain.engine.ReminderTriggerCalculator(timeProvider),
            platformScheduler = com.daymark.app.testutil.FakeReminderPlatformScheduler(),
            notificationPresenter = com.daymark.app.testutil.FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase(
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
            deleteRecurringTaskUseCase = com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase(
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
            hapticController = com.daymark.app.testutil.FakeHapticController(),
            classificationEngine = classificationEngine,
            priorityEngine = priorityEngine,
            timeProvider = timeProvider,
            profilePhotoStorage = com.daymark.app.testutil.FakeProfilePhotoStorage(),
            dispatchers = com.daymark.app.core.common.AppDispatchers(
                io = testDispatcher,
                default = testDispatcher,
                main = testDispatcher,
            ),
        )
    }

    @After
    fun tearDown() = runTest {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
        Dispatchers.resetMain()
    }

    @Test
    fun `dashboard separates today metrics from overdue and sorts by Eisenhower priority`() = runTest {
        val today = LocalDate.of(2026, 12, 10)
        val yesterday = LocalDate.of(2026, 12, 9)

        createTask(CreateTaskInput("Overdue Low", priority = EisenhowerPriority.NOT_IMPORTANT_URGENT, dueDateLocal = yesterday, dueTimeLocal = LocalTime.of(17, 0)))
        createTask(CreateTaskInput("Overdue High", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = yesterday, dueTimeLocal = LocalTime.of(17, 0)))
        createTask(CreateTaskInput("Today Low", priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(18, 0)))
        createTask(CreateTaskInput("Today High", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(15, 0)))
        val doneTodayId = (createTask(CreateTaskInput("Today Done", priority = EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(16, 0))) as CreateTaskResult.Success).occurrenceId
        vm.completeTask(doneTodayId)

        val state = vm.uiState.first { it.overdueCount == 2 && it.completedTodayCount == 1 }
        assertEquals(3, state.scheduledTodayCount)
        assertEquals(2, state.pendingTodayCount)
        assertEquals(1, state.completedTodayCount)
        assertEquals(33, state.completionPercent)
        assertEquals(listOf("Overdue High", "Overdue Low"), state.overdueTasks.map { it.title })
        assertEquals(listOf("Today High", "Today Low"), state.todayTasks.map { it.title })
    }

    @Test
    fun `completing prior-day overdue task does not inflate today completion percentage and undo restores`() = runTest {
        val today = LocalDate.of(2026, 12, 10)
        val yesterday = LocalDate.of(2026, 12, 9)

        val overdueId = (createTask(CreateTaskInput("Overdue", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = yesterday, dueTimeLocal = LocalTime.of(17, 0))) as CreateTaskResult.Success).occurrenceId
        createTask(CreateTaskInput("Today 1", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(18, 0)))
        val todayDoneId = (createTask(CreateTaskInput("Today 2", priority = EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(19, 0))) as CreateTaskResult.Success).occurrenceId
        vm.completeTask(todayDoneId)

        val baseline = vm.uiState.first { it.overdueCount == 1 && it.completedTodayCount == 1 }
        assertEquals(50, baseline.completionPercent)

        vm.completeTask(overdueId)
        val afterOverdueComplete = vm.uiState.first { it.overdueCount == 0 && it.completedTasks.size == 2 }
        assertEquals(2, afterOverdueComplete.scheduledTodayCount)
        assertEquals(1, afterOverdueComplete.completedTodayCount)
        assertEquals(50, afterOverdueComplete.completionPercent)
        assertTrue(afterOverdueComplete.completedTasks.any { it.id == overdueId && it.completedLate })

        vm.undoCompletion(overdueId)
        val restored = vm.uiState.first { it.overdueCount == 1 && it.completedTasks.size == 1 }
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(overdueId)?.status)
        assertEquals(50, restored.completionPercent)
    }

    @Test
    fun `immutable card models precompute date time labels and live task lookup stays fresh`() = runTest {
        val today = LocalDate.of(2026, 12, 10)
        val yesterday = LocalDate.of(2026, 12, 9)

        val timedId = (createTask(CreateTaskInput("Timed Task", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(17, 30))) as CreateTaskResult.Success).occurrenceId
        createTask(CreateTaskInput("All Day Task", priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT, dueDateLocal = today, dueTimeLocal = null))
        val lateId = (createTask(CreateTaskInput("Late Task", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = yesterday, dueTimeLocal = LocalTime.of(9, 0))) as CreateTaskResult.Success).occurrenceId

        val initial = vm.uiState.first { it.todayTaskCards.size == 2 && it.overdueTaskCards.size == 1 }
        assertEquals("Dec 10 · 17:30", initial.todayTaskCards[0].dueDateTimeLabel)
        assertEquals("Dec 10 · No time", initial.todayTaskCards[1].dueDateTimeLabel)
        assertEquals("Dec 9 · 09:00", initial.overdueTaskCards.first().dueDateTimeLabel)
        assertEquals("Timed Task", initial.findTaskById(timedId)?.title)

        vm.completeTask(lateId)
        val completed = vm.uiState.first { it.completedTaskCards.size == 1 }
        val lateCard = completed.completedTaskCards.first()
        assertTrue(lateCard.completedLate)
        assertTrue(lateCard.completedAtSubtitle?.contains(" · Late") == true)
        assertTrue(completed.findTaskById(lateId)?.completedLate == true)
    }

    @Test
    fun `dashboard observes persisted profilePhotoUri updates immediately and falls back on removal`() = runTest {
        val photoUri = "file:///data/user/0/com.daymark.app/files/profile/avatar_1.jpg"
        val initial = vm.uiState.first { it.profileInitials == "DM" && it.profilePhotoUri == null }
        org.junit.Assert.assertNull(initial.profilePhotoUri)

        prefsRepo.updateProfile(displayName = "Abhishekh Sharma", dailyTaskTarget = 6, photoUri = photoUri)
        val updated = vm.uiState.first { it.profilePhotoUri == photoUri }
        assertEquals("AS", updated.profileInitials)
        assertEquals(photoUri, updated.profilePhotoUri)

        prefsRepo.updateProfile(displayName = "Abhishekh Sharma", dailyTaskTarget = 6, photoUri = null)
        val removed = vm.uiState.first { it.profilePhotoUri == null && it.profileInitials == "AS" }
        org.junit.Assert.assertNull(removed.profilePhotoUri)
        assertEquals("AS", removed.profileInitials)
    }

    @Test
    fun `dashboard countdown updates on minute tick stops on completion and recalculates on reschedule`() = runTest {
        val today = LocalDate.of(2026, 12, 10)
        val yesterday = LocalDate.of(2026, 12, 9)

        val upcomingTodayId = (createTask(
            CreateTaskInput("Afternoon Task", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = today, dueTimeLocal = LocalTime.of(14, 35))
        ) as CreateTaskResult.Success).occurrenceId
        createTask(
            CreateTaskInput("Overdue Task", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = yesterday, dueTimeLocal = LocalTime.of(8, 40))
        )

        val initial = vm.uiState.first { it.todayTaskCards.size == 1 && it.overdueTaskCards.size == 1 }
        assertEquals("2h 35m remaining", initial.todayTaskCards.first().countdownLabel)
        org.junit.Assert.assertFalse(initial.todayTaskCards.first().isCountdownOverdue)
        assertEquals("Overdue by 1d 3h", initial.overdueTaskCards.first().countdownLabel)
        assertTrue(initial.overdueTaskCards.first().isCountdownOverdue)

        // Advance clock by 5 minutes and emit minute tick (no DB write required)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 12, 5, 0, 0, ZoneId.of("UTC"))
        vm.onMinuteTick()
        val ticked = vm.uiState.first { it.todayTaskCards.firstOrNull()?.countdownLabel == "2h 30m remaining" }
        assertEquals("2h 30m remaining", ticked.todayTaskCards.first().countdownLabel)

        // Completing immediately removes active countdown
        vm.completeTask(upcomingTodayId)
        val completed = vm.uiState.first { it.completedTaskCards.size == 1 }
        org.junit.Assert.assertNull(completed.completedTaskCards.first().countdownLabel)
        org.junit.Assert.assertFalse(completed.completedTaskCards.first().isCountdownOverdue)
    }
}
