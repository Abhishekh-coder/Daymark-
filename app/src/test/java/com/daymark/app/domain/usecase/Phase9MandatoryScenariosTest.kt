package com.daymark.app.domain.usecase

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.data.backup.BackupCryptoManager
import com.daymark.app.data.backup.BackupSerializer
import com.daymark.app.data.backup.BackupValidator
import com.daymark.app.data.backup.CsvExporter
import com.daymark.app.data.backup.SafeMergeEngine
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.BackupRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.PriorityEngine
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.presentation.screens.dashboard.DashboardViewModel
import com.daymark.app.presentation.screens.upcoming.UpcomingViewModel
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeHapticController
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import kotlinx.coroutines.CoroutineDispatcher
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
class Phase9MandatoryScenariosTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher: CoroutineDispatcher = StandardTestDispatcher()
    private val appDispatchers = AppDispatchers(io = testDispatcher, default = testDispatcher, main = testDispatcher)
    private lateinit var timeProvider: FakeDaymarkTimeProvider

    private data class Stack(
        val db: DaymarkDatabase,
        val dsScope: CoroutineScope,
        val taskRepo: TaskRepositoryImpl,
        val recurrenceRepo: RecurrenceRepositoryImpl,
        val reminderRepo: ReminderRepositoryImpl,
        val prefsRepo: PreferencesRepositoryImpl,
        val scheduler: FakeReminderPlatformScheduler,
        val classificationEngine: TaskClassificationEngine,
        val priorityEngine: PriorityEngine,
        val createTask: CreateTaskUseCase,
        val completeTask: CompleteTaskUseCase,
        val undoCompletion: UndoCompletionUseCase,
        val generateHorizon: GenerateHorizonOccurrencesUseCase,
        val reconcileReminders: ReconcileRemindersUseCase,
        val backupRepository: BackupRepositoryImpl,
        val dashboardViewModel: DashboardViewModel,
        val upcomingViewModel: UpcomingViewModel,
    ) {
        suspend fun close() {
            db.close()
            dsScope.coroutineContext.job.cancelAndJoin()
        }
    }

    private val opened = mutableListOf<Stack>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        timeProvider = FakeDaymarkTimeProvider(
            ZonedDateTime.of(2026, 12, 10, 8, 30, 0, 0, ZoneId.of("UTC")),
        )
    }

    @After
    fun tearDown() = runTest(testDispatcher) {
        opened.forEach { it.close() }
        opened.clear()
        Dispatchers.resetMain()
    }

    private fun openStack(name: String): Stack {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(
            context,
            DaymarkDatabase::class.java,
            File(tempFolder.root, "$name.db").absolutePath,
        )
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        val dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "$name.preferences_pb")
        }
        val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        val taskRepo = TaskRepositoryImpl(
            database = db,
            taskOccurrenceDao = db.taskOccurrenceDao(),
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskEventDao = db.taskEventDao(),
            reminderDao = db.reminderDao(),
        )
        val recurrenceRepo = RecurrenceRepositoryImpl(
            database = db,
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskOccurrenceDao = db.taskOccurrenceDao(),
            reminderDao = db.reminderDao(),
            taskEventDao = db.taskEventDao(),
        )
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        val scheduler = FakeReminderPlatformScheduler()
        val presenter = FakeTaskNotificationPresenter()
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val priorityEngine = PriorityEngine()
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepo,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = scheduler,
            notificationPresenter = presenter,
            timeProvider = timeProvider,
        )
        val reconcileStrict = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepo,
            analyticsRepository = analyticsRepo,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)
        val createTask = CreateTaskUseCase(taskRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider)
        val completeTask = CompleteTaskUseCase(
            taskRepository = taskRepo,
            classificationEngine = classificationEngine,
            generateHorizonOccurrencesUseCase = generateHorizon,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        val undoCompletion = UndoCompletionUseCase(
            taskRepository = taskRepo,
            analyticsRepository = analyticsRepo,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        val rescheduleTask = RescheduleTaskUseCase(
            taskRepository = taskRepo,
            classificationEngine = classificationEngine,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        val archiveTask = ArchiveTaskUseCase(
            taskRepository = taskRepo,
            analyticsRepository = analyticsRepo,
            classificationEngine = classificationEngine,
            trackingEngine = trackingEngine,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        val deleteTask = DeleteTaskUseCase(taskRepo, reconcileReminders, reconcileStrict)
        val backupRepo = BackupRepositoryImpl(
            database = db,
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskOccurrenceDao = db.taskOccurrenceDao(),
            taskEventDao = db.taskEventDao(),
            reminderDao = db.reminderDao(),
            dailySnapshotDao = db.dailySnapshotDao(),
            preferencesRepository = prefsRepo,
            cryptoManager = BackupCryptoManager(),
            serializer = BackupSerializer(),
            validator = BackupValidator(),
            safeMergeEngine = SafeMergeEngine(),
            csvExporter = CsvExporter(),
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            platformScheduler = scheduler,
            timeProvider = timeProvider,
            dispatchers = appDispatchers,
        )
        val haptics = FakeHapticController()
        val deleteRecurringTask = DeleteRecurringTaskUseCase(
            taskRepository = taskRepo,
            recurrenceRepository = recurrenceRepo,
            reminderRepository = reminderRepo,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        val dashboardVm = DashboardViewModel(
            taskRepository = taskRepo,
            preferencesRepository = prefsRepo,
            completeTaskUseCase = completeTask,
            undoCompletionUseCase = undoCompletion,
            rescheduleTaskUseCase = rescheduleTask,
            archiveTaskUseCase = archiveTask,
            deleteTaskUseCase = deleteTask,
            deleteRecurringTaskUseCase = deleteRecurringTask,
            generateHorizonOccurrencesUseCase = generateHorizon,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            hapticController = haptics,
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
        val upcomingVm = UpcomingViewModel(
            taskRepository = taskRepo,
            recurrenceRepository = recurrenceRepo,
            completeTaskUseCase = completeTask,
            undoCompletionUseCase = undoCompletion,
            rescheduleTaskUseCase = rescheduleTask,
            archiveTaskUseCase = archiveTask,
            deleteTaskUseCase = deleteTask,
            deleteRecurringTaskUseCase = deleteRecurringTask,
            classificationEngine = classificationEngine,
            priorityEngine = priorityEngine,
            timeProvider = timeProvider,
        )

        return Stack(
            db = db,
            dsScope = dsScope,
            taskRepo = taskRepo,
            recurrenceRepo = recurrenceRepo,
            reminderRepo = reminderRepo,
            prefsRepo = prefsRepo,
            scheduler = scheduler,
            classificationEngine = classificationEngine,
            priorityEngine = priorityEngine,
            createTask = createTask,
            completeTask = completeTask,
            undoCompletion = undoCompletion,
            generateHorizon = generateHorizon,
            reconcileReminders = reconcileReminders,
            backupRepository = backupRepo,
            dashboardViewModel = dashboardVm,
            upcomingViewModel = upcomingVm,
        ).also { opened.add(it) }
    }

    @Test
    fun scenario1_completingDailyRecurringTask_updatesOnlyTargetOccurrenceAndCancelsOnlyItsReminder() = runTest(testDispatcher) {
        val stack = openStack("s1")
        val createResult = stack.createTask(
            CreateTaskInput(
                title = "Morning Standup",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(9, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                recurrenceInterval = 1,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
                reminderEnabled = true,
            ),
        ) as CreateTaskResult.Success
        val seriesId = createResult.seriesId!!
        stack.generateHorizon()
        stack.reconcileReminders.reconcileAllReminders()

        val occurrencesBefore = stack.recurrenceRepo.getOccurrencesForSeries(seriesId)
        val dec10 = occurrencesBefore.first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 10) }
        val dec11 = occurrencesBefore.first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 11) }
        assertTrue(stack.scheduler.scheduledAlarms.containsKey(dec10.id))
        assertTrue(stack.scheduler.scheduledAlarms.containsKey(dec11.id))

        assertTrue(stack.completeTask(dec10.id))

        val dec10After = stack.taskRepo.getOccurrenceById(dec10.id)!!
        val dec11After = stack.taskRepo.getOccurrenceById(dec11.id)!!
        val seriesWithRule = stack.recurrenceRepo.getSeriesWithRule(seriesId)!!

        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, dec10After.status)
        assertNotNull(dec10After.completedAtEpochMs)
        assertTrue(seriesWithRule.series.isActive)
        assertTrue(seriesWithRule.rule.isEnabled)
        assertEquals(OccurrenceStatus.PENDING, dec11After.status)

        assertEquals(ReminderScheduleState.CANCELLED, stack.reminderRepo.getReminderForOccurrence(dec10.id)?.scheduleState)
        assertEquals(ReminderScheduleState.SCHEDULED, stack.reminderRepo.getReminderForOccurrence(dec11.id)?.scheduleState)
        assertFalse(stack.scheduler.scheduledAlarms.containsKey(dec10.id))
        assertTrue(stack.scheduler.scheduledAlarms.containsKey(dec11.id))
    }

    @Test
    fun scenario3_preventingDuplicateOccurrences_respectsProductionDaoIgnoreAndAbortContracts() = runTest(testDispatcher) {
        val stack = openStack("s3")
        val createResult = stack.createTask(
            CreateTaskInput(
                title = "Hydrate Daily",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                recurrenceInterval = 1,
            ),
        ) as CreateTaskResult.Success
        val seriesId = createResult.seriesId!!

        // Advance clock 1 day so run 1 generates the new horizon tail (Dec 25), then runs 2..5 insert 0 rows.
        timeProvider.currentZoned = timeProvider.currentZoned.plusDays(1)
        val counts = (1..5).map { stack.generateHorizon() }
        assertEquals(1, counts.first())
        assertEquals(listOf(0, 0, 0, 0), counts.drop(1))

        val existingEntity = stack.db.taskOccurrenceDao()
            .getOccurrencesForSeries(seriesId)
            .first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 11) }
        val duplicateSlotEntity = existingEntity.copy(id = "duplicate-slot-id")

        // Production TaskOccurrenceDao.insertAllIgnoreDuplicates (OnConflictStrategy.IGNORE) returns -1L and preserves row count = 1.
        val ignoreRowIds = stack.db.taskOccurrenceDao().insertAllIgnoreDuplicates(listOf(duplicateSlotEntity))
        assertEquals(listOf(-1L), ignoreRowIds)

        // Production TaskOccurrenceDao.insert (OnConflictStrategy.ABORT) throws SQLiteConstraintException on colliding lineage slot.
        try {
            stack.db.taskOccurrenceDao().insert(duplicateSlotEntity)
            fail("Expected SQLiteConstraintException from TaskOccurrenceDao.insert(ABORT) on duplicate lineage slot")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        val slotOccurrences = stack.db.taskOccurrenceDao()
            .getOccurrencesForSeries(seriesId)
            .filter { it.occurrenceDateLocal == LocalDate.of(2026, 12, 11) }
        assertEquals(1, slotOccurrences.size)
    }

    @Test
    fun scenario8_completingUpcomingTaskEarly_doesNotInflateTodayBeforeCompletionAndRestoresToUpcomingOnUndo() = runTest(testDispatcher) {
        val stack = openStack("s8")
        val futureDue = LocalDate.of(2026, 12, 12)
        val created = stack.createTask(
            CreateTaskInput(
                title = "Prepare Flight Pack",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = futureDue,
            ),
        ) as CreateTaskResult.Success

        // Prior to completion on Dec 10, task appears in Upcoming and leaves Today metrics untouched.
        val initialDash = stack.dashboardViewModel.uiState.first { it.dateLabel.isNotEmpty() }
        val initialUpcoming = stack.upcomingViewModel.uiState.first { it.groups.isNotEmpty() }
        assertEquals(0, initialDash.scheduledTodayCount)
        assertEquals(0, initialDash.pendingTodayCount)
        assertEquals(0, initialDash.overdueCount)
        assertEquals(1, initialUpcoming.groups.flatMap { it.tasks }.count { it.id == created.occurrenceId })

        // Complete early on Dec 10.
        assertTrue(stack.completeTask(created.occurrenceId))
        val completedOcc = stack.taskRepo.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, completedOcc.status)
        assertEquals(timeProvider.nowInstantEpochMs(), completedOcc.completedAtEpochMs)

        val upcomingAfterComplete = stack.upcomingViewModel.uiState.first { state ->
            state.groups.none { g -> g.tasks.any { it.id == created.occurrenceId } }
        }
        assertTrue(upcomingAfterComplete.groups.isEmpty())
        val dashAfterComplete = stack.dashboardViewModel.uiState.first()
        assertEquals(0, dashAfterComplete.scheduledTodayCount)

        // Undo restores back to PENDING inside Upcoming.
        assertTrue(stack.undoCompletion(created.occurrenceId))
        val restoredOcc = stack.taskRepo.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.PENDING, restoredOcc.status)
        assertNull(restoredOcc.completedAtEpochMs)

        val upcomingAfterUndo = stack.upcomingViewModel.uiState.first { state ->
            state.groups.any { g -> g.tasks.any { it.id == created.occurrenceId } }
        }
        assertEquals(1, upcomingAfterUndo.groups.flatMap { it.tasks }.count { it.id == created.occurrenceId })
    }

    @Test
    fun scenario10_replaceRestoreFromBackup_reconcilesHorizonWithoutDuplicatingRestoredOccurrences() = runTest(testDispatcher) {
        val src = openStack("s10-src")
        val created = src.createTask(
            CreateTaskInput(
                title = "Recurring Backup Check",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(10, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                recurrenceInterval = 1,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
                reminderEnabled = true,
            ),
        ) as CreateTaskResult.Success
        val seriesId = created.seriesId!!
        src.generateHorizon()
        val beforeOccCount = src.recurrenceRepo.getOccurrencesForSeries(seriesId).size
        assertTrue(beforeOccCount >= 14)

        val pass = "scenario10-horizon-pass".toCharArray()
        val encrypted = (src.backupRepository.createEncryptedBackup(pass) as BackupOperationResult.Success).value

        val dst = openStack("s10-dst")
        val restore = dst.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.REPLACE)
        assertTrue(restore is BackupOperationResult.Success)

        val insertedByPostRestoreHorizon = dst.generateHorizon()
        assertEquals(0, insertedByPostRestoreHorizon)
        assertEquals(beforeOccCount, dst.recurrenceRepo.getOccurrencesForSeries(seriesId).size)
    }
}
