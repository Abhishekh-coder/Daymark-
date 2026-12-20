package com.daymark.app.domain.usecase

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DatabaseMigrations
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
import com.daymark.app.domain.model.RecurringDeleteScope
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.presentation.screens.upcoming.UpcomingEntry
import com.daymark.app.presentation.screens.upcoming.UpcomingViewModel
import com.daymark.app.testutil.FakeDaymarkTimeProvider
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BugFixSprintRecurrenceDeletionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val zone = ZoneId.of("UTC")
    private val baseDate = LocalDate.of(2026, 12, 10) // Thursday
    private lateinit var timeProvider: FakeDaymarkTimeProvider
    private lateinit var dbFile: File
    private lateinit var prefsFile: File
    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var scheduler: FakeReminderPlatformScheduler
    private lateinit var presenter: FakeTaskNotificationPresenter
    private lateinit var taskRepo: TaskRepositoryImpl
    private lateinit var recurrenceRepo: RecurrenceRepositoryImpl
    private lateinit var reminderRepo: ReminderRepositoryImpl
    private lateinit var analyticsRepo: AnalyticsRepositoryImpl
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var deleteRecurring: DeleteRecurringTaskUseCase
    private lateinit var generateHorizon: GenerateHorizonOccurrencesUseCase
    private lateinit var upcomingVm: UpcomingViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        timeProvider = FakeDaymarkTimeProvider(
            ZonedDateTime.of(baseDate, LocalTime.of(9, 0), zone),
        )
        dbFile = File(tempFolder.root, "bugfix_sprint.db")
        prefsFile = File(tempFolder.root, "bugfix_prefs.preferences_pb")
        openSession()
    }

    private fun openSession() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) { prefsFile }
        val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        taskRepo = TaskRepositoryImpl(
            db, db.taskOccurrenceDao(), db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskEventDao(), db.reminderDao(),
        )
        recurrenceRepo = RecurrenceRepositoryImpl(
            db, db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskOccurrenceDao(), db.reminderDao(), db.taskEventDao(),
        )
        reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        scheduler = FakeReminderPlatformScheduler()
        presenter = FakeTaskNotificationPresenter()
        val classification = TaskClassificationEngine(timeProvider)
        val priorityEngine = PriorityEngine()
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = TrackingEngine(classification, timeProvider)
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), scheduler, presenter, timeProvider,
        )
        val reconcileStrict = ReconcileStrictTrackingUseCase(taskRepo, analyticsRepo, trackingEngine, timeProvider)
        generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)
        createTask = CreateTaskUseCase(taskRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider)
        completeTask = CompleteTaskUseCase(taskRepo, classification, generateHorizon, reconcileReminders, reconcileStrict, timeProvider)
        val undoCompletion = UndoCompletionUseCase(taskRepo, analyticsRepo, reconcileReminders, reconcileStrict, timeProvider)
        val rescheduleTask = RescheduleTaskUseCase(taskRepo, classification, reconcileReminders, reconcileStrict, timeProvider)
        val archiveTask = ArchiveTaskUseCase(taskRepo, analyticsRepo, classification, trackingEngine, reconcileReminders, reconcileStrict, timeProvider)
        val deleteTask = DeleteTaskUseCase(taskRepo, reconcileReminders, reconcileStrict)
        deleteRecurring = DeleteRecurringTaskUseCase(taskRepo, recurrenceRepo, reminderRepo, reconcileReminders, reconcileStrict, timeProvider)
        upcomingVm = UpcomingViewModel(
            taskRepository = taskRepo,
            recurrenceRepository = recurrenceRepo,
            completeTaskUseCase = completeTask,
            undoCompletionUseCase = undoCompletion,
            rescheduleTaskUseCase = rescheduleTask,
            archiveTaskUseCase = archiveTask,
            deleteTaskUseCase = deleteTask,
            deleteRecurringTaskUseCase = deleteRecurring,
            classificationEngine = classification,
            priorityEngine = priorityEngine,
            timeProvider = timeProvider,
        )
    }

    private suspend fun closeSession() {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
    }

    @After
    fun tearDown() = runTest {
        closeSession()
        Dispatchers.resetMain()
    }

    @Test
    fun upcoming_groupsDailyWeeklyMonthlySeriesAndLeavesOneTimeStandaloneWithoutDbWrites() = runTest {
        // Daily series starting today -> 14 upcoming occurrences (Dec 11..Dec 24)
        createTask(
            CreateTaskInput(
                title = "Daily Water",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = baseDate,
                dueTimeLocal = LocalTime.of(11, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        )
        // Weekly series (Mon, Wed) starting tomorrow
        createTask(
            CreateTaskInput(
                title = "Weekly Sync",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = baseDate.plusDays(1),
                recurrenceFrequency = RecurrenceFrequency.WEEKLY,
                selectedWeekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            ),
        )
        // Monthly series
        createTask(
            CreateTaskInput(
                title = "Monthly Rent",
                priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                dueDateLocal = baseDate.plusDays(5),
                recurrenceFrequency = RecurrenceFrequency.MONTHLY,
                dayOfMonth = 15,
            ),
        )
        // One-time task
        createTask(
            CreateTaskInput(
                title = "One-Time Call",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = baseDate.plusDays(1),
            ),
        )

        val occCountBefore = taskRepo.getAllOccurrencesIncludingArchived().size
        val state = upcomingVm.uiState.first { it.groups.isNotEmpty() }
        val allEntries = state.groups.flatMap { it.entries }
        assertEquals(4, allEntries.size)

        val dailyGroup = allEntries.filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
            .single { it.nextOccurrence.title == "Daily Water" }
        assertEquals("Daily", dailyGroup.frequencyLabel)
        assertEquals(baseDate.plusDays(1), dailyGroup.nextOccurrence.dueDate)
        assertEquals(13, dailyGroup.additionalCount)
        assertFalse(dailyGroup.isExpanded)

        val weeklyGroup = allEntries.filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
            .single { it.nextOccurrence.title == "Weekly Sync" }
        assertEquals("Weekly (Mon, Wed)", weeklyGroup.frequencyLabel)

        val monthlyGroup = allEntries.filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
            .single { it.nextOccurrence.title == "Monthly Rent" }
        assertEquals("Monthly (day 15)", monthlyGroup.frequencyLabel)

        assertTrue(allEntries.filterIsInstance<UpcomingEntry.SingleTask>().any { it.task.title == "One-Time Call" })

        // Expanding and collapsing never writes to Room
        upcomingVm.toggleSeriesExpanded(dailyGroup.seriesId)
        val expanded = upcomingVm.uiState.first { s ->
            s.groups.flatMap { it.entries }
                .filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
                .first { it.seriesId == dailyGroup.seriesId }
                .isExpanded
        }
        assertEquals(occCountBefore, taskRepo.getAllOccurrencesIncludingArchived().size)
        upcomingVm.toggleSeriesExpanded(dailyGroup.seriesId)
        assertEquals(occCountBefore, taskRepo.getAllOccurrencesIncludingArchived().size)
        assertNotNull(expanded)

        // Completing the primary occurrence advances to Dec 12 without completing the series
        completeTask(dailyGroup.nextOccurrence.id)
        val afterComplete = upcomingVm.uiState.first { s ->
            s.groups.flatMap { it.entries }
                .filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
                .first { it.seriesId == dailyGroup.seriesId }
                .nextOccurrence.dueDate == baseDate.plusDays(2)
        }
        val advanced = afterComplete.groups.flatMap { it.entries }
            .filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
            .first { it.seriesId == dailyGroup.seriesId }
        assertEquals(12, advanced.additionalCount)
    }

    @Test
    fun deleteThisOccurrence_removesOnlyTargetCancelsItsReminderAndDoesNotRegenerate() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Daily Stretch",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = baseDate,
                dueTimeLocal = LocalTime.of(16, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success

        val occsBefore = recurrenceRepo.getOccurrencesForSeries(created.seriesId!!)
        val target = occsBefore.first { it.dueDateLocal == baseDate.plusDays(2) }
        val sibling = occsBefore.first { it.dueDateLocal == baseDate.plusDays(3) }

        assertTrue(deleteRecurring(target.id, RecurringDeleteScope.THIS_OCCURRENCE))
        assertNull(taskRepo.getOccurrenceById(target.id))
        assertNotNull(taskRepo.getOccurrenceById(sibling.id))
        assertTrue(scheduler.cancelledOccurrenceIds.contains(target.id))

        // Running horizon generation again does not recreate the deleted slot within the committed window
        assertEquals(0, generateHorizon())
        assertNull(taskRepo.getOccurrenceById(target.id))
    }

    @Test
    fun deleteThisAndFuture_stopsGenerationPreservesHistoryAndSurvivesRestart() = runTest {
        val created = createTask(
            CreateTaskInput(
                title = "Daily Journal",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = baseDate,
                dueTimeLocal = LocalTime.of(18, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success

        val seriesId = created.seriesId!!
        val initialOccs = recurrenceRepo.getOccurrencesForSeries(seriesId)
        val todayOcc = initialOccs.first { it.dueDateLocal == baseDate }
        val day1Occ = initialOccs.first { it.dueDateLocal == baseDate.plusDays(1) }
        val cutoffOcc = initialOccs.first { it.dueDateLocal == baseDate.plusDays(2) }

        // Complete today's occurrence so history exists
        assertTrue(completeTask(todayOcc.id))

        // Delete this and future starting at baseDate + 2
        assertTrue(deleteRecurring(cutoffOcc.id, RecurringDeleteScope.THIS_AND_FUTURE))

        val remaining = recurrenceRepo.getOccurrencesForSeries(seriesId)
        assertEquals(2, remaining.size)
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, remaining.first { it.id == todayOcc.id }.status)
        assertEquals(day1Occ.id, remaining.first { it.dueDateLocal == baseDate.plusDays(1) }.id)
        assertTrue(scheduler.cancelledOccurrenceIds.contains(cutoffOcc.id))

        // Simulate app restart & advance clock well beyond the 14-day horizon
        closeSession()
        timeProvider.currentZoned = ZonedDateTime.of(baseDate.plusDays(25), LocalTime.of(9, 0), zone)
        openSession()

        assertEquals(0, generateHorizon())
        val afterRestart = recurrenceRepo.getOccurrencesForSeries(seriesId)
        assertEquals(2, afterRestart.size)
        assertTrue(afterRestart.none { !it.dueDateLocal.isBefore(baseDate.plusDays(2)) })
    }

    @Test
    fun deleteEntireSeries_fromTodayUpdatesUpcomingCancelsAlarmsAndKeepsIdenticalTitleSeries() = runTest {
        val seriesA = createTask(
            CreateTaskInput(
                title = "Standup",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = baseDate,
                dueTimeLocal = LocalTime.of(10, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val seriesB = createTask(
            CreateTaskInput(
                title = "Standup",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = baseDate,
                dueTimeLocal = LocalTime.of(15, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success

        val beforeState = upcomingVm.uiState.first { s ->
            s.groups.flatMap { it.entries }.filterIsInstance<UpcomingEntry.RecurringSeriesGroup>().size == 2
        }
        assertEquals(2, beforeState.groups.flatMap { it.entries }.size)

        // Delete entire series A from Today's occurrence
        assertTrue(deleteRecurring(seriesA.occurrenceId, RecurringDeleteScope.ENTIRE_SERIES))

        // Series A completely removed; Series B (same title!) completely untouched
        assertNull(recurrenceRepo.getSeriesWithRule(seriesA.seriesId!!))
        assertTrue(recurrenceRepo.getOccurrencesForSeries(seriesA.seriesId!!).isEmpty())
        assertTrue(scheduler.cancelledOccurrenceIds.contains(seriesA.occurrenceId))

        assertNotNull(recurrenceRepo.getSeriesWithRule(seriesB.seriesId!!))
        assertEquals(15, recurrenceRepo.getOccurrencesForSeries(seriesB.seriesId!!).size)

        // Upcoming updates reactively immediately
        val afterUpcoming = upcomingVm.uiState.first { s ->
            s.groups.flatMap { it.entries }.filterIsInstance<UpcomingEntry.RecurringSeriesGroup>().size == 1
        }
        val remainingGroup = afterUpcoming.groups.flatMap { it.entries }
            .filterIsInstance<UpcomingEntry.RecurringSeriesGroup>()
            .single()
        assertEquals(seriesB.seriesId, remainingGroup.seriesId)

        // Restart + advance horizon -> Series A never regenerates
        closeSession()
        timeProvider.currentZoned = ZonedDateTime.of(baseDate.plusDays(20), LocalTime.of(9, 0), zone)
        openSession()
        generateHorizon()
        assertNull(recurrenceRepo.getSeriesWithRule(seriesA.seriesId!!))
        assertTrue(recurrenceRepo.getOccurrencesForSeries(seriesA.seriesId!!).isEmpty())
    }
}
