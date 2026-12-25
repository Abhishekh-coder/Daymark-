package com.daymark.app.presentation.screens.addtask

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
class AddTaskViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var vm: AddTaskViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "add_vm.preferences_pb")
        }
        taskRepository = TaskRepositoryImpl(
            db,
            db.taskOccurrenceDao(),
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskEventDao(),
            db.reminderDao(),
        )
        val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        val analyticsRepo = com.daymark.app.data.repository.AnalyticsRepositoryImpl(
            db,
            db.taskEventDao(),
            db.dailySnapshotDao(),
        )
        val timeProvider = FakeDaymarkTimeProvider(
            ZonedDateTime.of(2026, 12, 10, 9, 0, 0, 0, ZoneId.of("UTC")),
        )
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = FakeReminderPlatformScheduler(),
            notificationPresenter = FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepo,
            trackingEngine = com.daymark.app.domain.engine.TrackingEngine(
                com.daymark.app.domain.engine.TaskClassificationEngine(timeProvider),
                timeProvider,
            ),
            timeProvider = timeProvider,
        )
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        vm = AddTaskViewModel(
            createTaskUseCase = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider),
            preferencesRepository = prefsRepo,
            hapticController = FakeHapticController(),
            timeProvider = timeProvider,
            createTasksBatchUseCase = com.daymark.app.domain.usecase.CreateTasksBatchUseCase(
                taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider,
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
    fun `initial stage is DETAILS`() {
        assertEquals(AddTaskStage.DETAILS, vm.uiState.value.currentStage)
    }

    @Test
    fun `next stage from DETAILS requires non-blank title`() {
        vm.goToNextStage()
        assertEquals(AddTaskStage.DETAILS, vm.uiState.value.currentStage)
        assertNotNull(vm.uiState.value.titleError)
    }

    @Test
    fun `navigating forward and backward across all 4 stages preserves multi-weekday and form state`() {
        vm.updateTitle("Prepare quarterly review")
        vm.updateDescription("Include offline sync notes")
        vm.goToNextStage()
        assertEquals(AddTaskStage.PRIORITY, vm.uiState.value.currentStage)

        vm.selectPriority(EisenhowerPriority.IMPORTANT_NOT_URGENT)
        vm.goToNextStage()
        assertEquals(AddTaskStage.SCHEDULE, vm.uiState.value.currentStage)

        val targetDate = LocalDate.of(2026, 12, 14)
        vm.updateDueDate(targetDate)
        vm.updateDueTime(LocalTime.of(9, 0))
        vm.setRepeatEnabled(true)
        vm.selectRecurrenceFrequency(RecurrenceFrequency.WEEKLY)
        vm.toggleWeekday(DayOfWeek.MONDAY)
        vm.toggleWeekday(DayOfWeek.WEDNESDAY)
        vm.toggleWeekday(DayOfWeek.THURSDAY)
        vm.goToNextStage()
        assertEquals(AddTaskStage.REMINDER, vm.uiState.value.currentStage)

        vm.selectReminderLeadTime(ReminderLeadTime.ONE_HOUR)

        vm.goToPreviousStage()
        assertEquals(AddTaskStage.SCHEDULE, vm.uiState.value.currentStage)
        vm.goToPreviousStage()
        assertEquals(AddTaskStage.PRIORITY, vm.uiState.value.currentStage)
        vm.goToPreviousStage()
        assertEquals(AddTaskStage.DETAILS, vm.uiState.value.currentStage)

        val state = vm.uiState.value
        assertEquals("Prepare quarterly review", state.title)
        assertEquals("Include offline sync notes", state.description)
        assertEquals(EisenhowerPriority.IMPORTANT_NOT_URGENT, state.priority)
        assertEquals(targetDate, state.dueDate)
        assertEquals(LocalTime.of(9, 0), state.dueTime)
        assertTrue(state.repeatEnabled)
        assertEquals(RecurrenceFrequency.WEEKLY, state.recurrenceFrequency)
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), state.selectedWeekdays)
        assertEquals(ReminderLeadTime.ONE_HOUR, state.reminderLeadTime)
    }

    @Test
    fun `monthly day 31 and last day of month options are supported and saveTask persists to Room`() = runTest {
        vm.updateTitle("Monthly close")
        vm.goToNextStage()
        vm.goToNextStage()

        vm.setRepeatEnabled(true)
        vm.selectRecurrenceFrequency(RecurrenceFrequency.MONTHLY)
        vm.selectDayOfMonth(31)
        assertEquals(31, vm.uiState.value.dayOfMonth)
        assertFalse(vm.uiState.value.isLastDayOfMonth)

        vm.setLastDayOfMonth(true)
        assertTrue(vm.uiState.value.isLastDayOfMonth)

        vm.saveTask()
        val savedState = vm.uiState.first { it.savedEventToken == 1L }
        assertEquals(1L, savedState.savedEventToken)
        val persisted = taskRepository.observeActiveOccurrences().first()
        assertEquals(1, persisted.size)
        assertEquals("Monthly close", persisted.first().title)
    }

    @Test
    fun `saveTask redirects to DETAILS when title is blank`() {
        vm.setStage(AddTaskStage.REMINDER)
        vm.saveTask()
        assertEquals(AddTaskStage.DETAILS, vm.uiState.value.currentStage)
        assertNotNull(vm.uiState.value.titleError)
        assertEquals(0L, vm.uiState.value.savedEventToken)
    }

    @Test
    fun `updating startTime preserves existing endTime and shows validation if endTime is earlier`() = runTest {
        vm.updateTitle("Deep focus")
        vm.updateEndTime(LocalTime.of(10, 0))
        vm.updateStartTime(LocalTime.of(11, 30))

        // Existing endTime is preserved, not overwritten or silently adjusted
        assertEquals(LocalTime.of(11, 30), vm.uiState.value.startTime)
        assertEquals(LocalTime.of(10, 0), vm.uiState.value.endTime)
        assertNotNull(vm.uiState.value.timeBlockError)

        // Save is blocked and redirects to SCHEDULE stage
        vm.setStage(AddTaskStage.REMINDER)
        vm.saveTask()
        assertEquals(AddTaskStage.SCHEDULE, vm.uiState.value.currentStage)
        assertEquals(0L, vm.uiState.value.savedEventToken)

        // Correcting endTime clears validation and allows save
        vm.updateEndTime(LocalTime.of(12, 30))
        assertEquals(null, vm.uiState.value.timeBlockError)
        vm.saveTask()
        vm.uiState.first { it.savedEventToken == 1L }
        val persisted = taskRepository.observeActiveOccurrences().first().single()
        assertEquals(LocalTime.of(11, 30), persisted.startTimeLocal)
        assertEquals(LocalTime.of(12, 30), persisted.endTimeLocal)
    }

    @Test
    fun `all-day task without start end or dueTime saves cleanly without timeBlockError`() = runTest {
        vm.updateTitle("All-day reading")
        assertEquals(null, vm.uiState.value.startTime)
        assertEquals(null, vm.uiState.value.endTime)
        assertEquals(null, vm.uiState.value.dueTime)
        assertEquals(null, vm.uiState.value.timeBlockError)

        vm.saveTask()
        vm.uiState.first { it.savedEventToken == 1L }
        val saved = taskRepository.observeActiveOccurrences().first().single()
        assertEquals(null, saved.startTimeLocal)
        assertEquals(null, saved.endTimeLocal)
        assertEquals(null, saved.dueTimeLocal)
    }
}
