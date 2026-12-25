package com.daymark.app.presentation.screens.edittask

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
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
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.RecurringEditScope
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.EditRecurringSeriesUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import com.daymark.app.domain.usecase.UpdateTaskUseCase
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
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditTaskViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, ZoneId.of("UTC")),
    )

    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var recurrenceRepo: RecurrenceRepositoryImpl
    private lateinit var reminderRepo: ReminderRepositoryImpl
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var updateTaskUseCase: UpdateTaskUseCase
    private lateinit var editRecurringSeriesUseCase: EditRecurringSeriesUseCase
    private lateinit var deleteTaskUseCase: DeleteTaskUseCase
    private lateinit var deleteRecurringTaskUseCase: DeleteRecurringTaskUseCase
    private lateinit var classificationEngine: TaskClassificationEngine
    private lateinit var fakeScheduler: FakeReminderPlatformScheduler

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "edit_vm.preferences_pb")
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
        reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        recurrenceRepo = RecurrenceRepositoryImpl(
            db,
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskOccurrenceDao(),
            db.reminderDao(),
            db.taskEventDao(),
        )
        val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        classificationEngine = TaskClassificationEngine(timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        fakeScheduler = FakeReminderPlatformScheduler()
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = fakeScheduler,
            notificationPresenter = FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepo,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)

        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        updateTaskUseCase = UpdateTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        editRecurringSeriesUseCase = EditRecurringSeriesUseCase(
            taskRepository = taskRepository,
            recurrenceRepository = recurrenceRepo,
            reminderRepository = reminderRepo,
            recurrenceEngine = recurrenceEngine,
            updateTaskUseCase = updateTaskUseCase,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
            timeProvider = timeProvider,
        )
        deleteTaskUseCase = DeleteTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking)
        deleteRecurringTaskUseCase = DeleteRecurringTaskUseCase(
            taskRepository = taskRepository,
            recurrenceRepository = recurrenceRepo,
            reminderRepository = reminderRepo,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrictTracking,
            timeProvider = timeProvider,
        )
    }

    @After
    fun tearDown() = runBlocking {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
        shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
    }

    private fun createViewModel(taskId: String): EditTaskViewModel = EditTaskViewModel(
        savedStateHandle = SavedStateHandle(mapOf("taskId" to taskId)),
        taskRepository = taskRepository,
        updateTaskUseCase = updateTaskUseCase,
        editRecurringSeriesUseCase = editRecurringSeriesUseCase,
        deleteTaskUseCase = deleteTaskUseCase,
        deleteRecurringTaskUseCase = deleteRecurringTaskUseCase,
        classificationEngine = classificationEngine,
        hapticController = FakeHapticController(),
        timeProvider = timeProvider,
    )

    @Test
    fun `opening edit preserves all existing values and tracks unsaved changes accurately`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Prepare brief",
                description = "Quarterly summary",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 12),
                startTimeLocal = LocalTime.of(9, 0),
                endTimeLocal = LocalTime.of(10, 30),
                dueTimeLocal = LocalTime.of(17, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.THIRTY_MINUTES,
            ),
        ) as CreateTaskResult.Success

        val vm = createViewModel(created.occurrenceId)
        val initial = vm.uiState.first { !it.isLoading }

        assertFalse(initial.isLoading)
        assertFalse(initial.hasUnsavedChanges)
        assertEquals("Prepare brief", initial.title)
        assertEquals("Quarterly summary", initial.description)
        assertEquals(EisenhowerPriority.IMPORTANT_NOT_URGENT, initial.priority)
        assertEquals(LocalDate.of(2026, 12, 12), initial.dueDate)
        assertEquals(LocalTime.of(9, 0), initial.startTime)
        assertEquals(LocalTime.of(10, 30), initial.endTime)
        assertEquals(LocalTime.of(17, 0), initial.dueTime)
        assertTrue(initial.reminderEnabled)
        assertEquals(ReminderLeadTime.THIRTY_MINUTES, initial.reminderLeadTime)

        vm.updateTitle("Prepare updated brief")
        assertTrue(vm.uiState.value.hasUnsavedChanges)

        // Reverting back to original value clears dirty state
        vm.updateTitle("Prepare brief")
        assertFalse(vm.uiState.value.hasUnsavedChanges)
    }

    @Test
    fun `editing and saving supported fields persists without overwriting untouched values`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Original",
                description = "Original notes",
                priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 11),
                startTimeLocal = LocalTime.of(8, 0),
                endTimeLocal = LocalTime.of(9, 0),
                dueTimeLocal = LocalTime.of(18, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success

        val vm = createViewModel(created.occurrenceId)
        vm.uiState.first { !it.isLoading }
        vm.updateTitle("Edited title")
        vm.selectPriority(EisenhowerPriority.IMPORTANT_URGENT)
        vm.updateDueTime(LocalTime.of(19, 0))
        vm.saveTask()
        vm.uiState.first { it.completedActionToken > 0L }

        val saved = taskRepository.getOccurrenceDetails(created.occurrenceId)!!
        assertEquals("Edited title", saved.occurrence.title)
        assertEquals("Original notes", saved.occurrence.description)
        assertEquals(EisenhowerPriority.IMPORTANT_URGENT, saved.occurrence.priority)
        assertEquals(LocalTime.of(8, 0), saved.occurrence.startTimeLocal)
        assertEquals(LocalTime.of(9, 0), saved.occurrence.endTimeLocal)
        assertEquals(LocalTime.of(19, 0), saved.occurrence.dueTimeLocal)
        assertEquals(ReminderLeadTime.FIFTEEN_MINUTES, saved.reminder?.leadTimeType)
        assertEquals(ReminderScheduleState.SCHEDULED, saved.reminder?.scheduleState)
    }

    @Test
    fun `invalid time block shows error and blocks save without altering times`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Time block test",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                startTimeLocal = LocalTime.of(10, 0),
                endTimeLocal = LocalTime.of(11, 0),
            ),
        ) as CreateTaskResult.Success

        val vm = createViewModel(created.occurrenceId)
        vm.uiState.first { !it.isLoading }
        vm.updateEndTime(LocalTime.of(9, 30))

        assertNotNull(vm.uiState.value.timeBlockError)
        assertEquals(LocalTime.of(10, 0), vm.uiState.value.startTime)
        assertEquals(LocalTime.of(9, 30), vm.uiState.value.endTime)

        val tokenBefore = vm.uiState.value.completedActionToken
        vm.saveTask()
        assertEquals(tokenBefore, vm.uiState.value.completedActionToken)
    }

    @Test
    fun `recurring edit scope selection and deletion cancel reminders cleanly`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Standup",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(10, 0),
                recurrenceFrequency = RecurrenceFrequency.WEEKLY,
                selectedWeekdays = setOf(DayOfWeek.THURSDAY),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.AT_DUE_TIME,
            ),
        ) as CreateTaskResult.Success

        val vm = createViewModel(created.occurrenceId)
        vm.uiState.first { !it.isLoading }
        assertTrue(vm.uiState.value.isRecurringOccurrence)
        vm.selectEditScope(RecurringEditScope.ENTIRE_SERIES)
        vm.updateTitle("Daily Sync")
        vm.saveTask()
        vm.uiState.first { it.completedActionToken > 0L }

        val occurrences = taskRepository.observeActiveOccurrences().first()
        assertTrue(occurrences.all { it.title == "Daily Sync" })

        val vmForDelete = createViewModel(created.occurrenceId)
        vmForDelete.uiState.first { !it.isLoading }
        vmForDelete.deleteRecurringTask(RecurringDeleteScope.ENTIRE_SERIES)
        vmForDelete.uiState.first { it.completedActionToken > 0L }

        assertTrue(taskRepository.observeActiveOccurrences().first().isEmpty())
        assertNull(taskRepository.getOccurrenceById(created.occurrenceId))
        assertTrue(fakeScheduler.cancelledOccurrenceIds.contains(created.occurrenceId))
    }

    @Test
    fun `editTask preserves existing endTime when startTime changes and blocks invalid time block`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Focus block",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                startTimeLocal = LocalTime.of(9, 0),
                endTimeLocal = LocalTime.of(10, 0),
            ),
        ) as CreateTaskResult.Success

        val vm = createViewModel(created.occurrenceId)
        vm.uiState.first { !it.isLoading }

        // Change Start Time after existing End Time -> End Time preserved, error shown, save blocked
        vm.updateStartTime(LocalTime.of(11, 0))
        assertEquals(LocalTime.of(11, 0), vm.uiState.value.startTime)
        assertEquals(LocalTime.of(10, 0), vm.uiState.value.endTime)
        assertNotNull(vm.uiState.value.timeBlockError)

        val tokenBefore = vm.uiState.value.completedActionToken
        vm.saveTask()
        assertEquals(tokenBefore, vm.uiState.value.completedActionToken)

        // Fix End Time -> saves both without altering Start Time
        vm.updateEndTime(LocalTime.of(12, 0))
        assertNull(vm.uiState.value.timeBlockError)
        vm.saveTask()
        vm.uiState.first { it.completedActionToken > tokenBefore }

        val updated = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(LocalTime.of(11, 0), updated.startTimeLocal)
        assertEquals(LocalTime.of(12, 0), updated.endTimeLocal)
    }

    @Test
    fun `all-day task edited on other fields does not populate start end or dueTime`() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "All-day errand",
                priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
            ),
        ) as CreateTaskResult.Success

        val vm = createViewModel(created.occurrenceId)
        vm.uiState.first { !it.isLoading }
        vm.updateTitle("All-day errand updated")
        vm.updateDescription("No time block")
        vm.selectPriority(EisenhowerPriority.IMPORTANT_NOT_URGENT)
        vm.updateDueDate(LocalDate.of(2026, 12, 12))

        val state = vm.uiState.value
        assertNull(state.startTime)
        assertNull(state.endTime)
        assertNull(state.dueTime)
        assertNull(state.timeBlockError)

        vm.saveTask()
        vm.uiState.first { it.completedActionToken > 0L }
        val saved = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertNull(saved.startTimeLocal)
        assertNull(saved.endTimeLocal)
        assertNull(saved.dueTimeLocal)
    }
}
