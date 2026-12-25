package com.daymark.app.presentation

import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DatabaseMigrations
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
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.EditRecurringSeriesUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.RescheduleTaskUseCase
import com.daymark.app.domain.usecase.RestoreTaskUseCase
import com.daymark.app.domain.usecase.UndoCompletionUseCase
import com.daymark.app.domain.usecase.UpdateTaskUseCase
import com.daymark.app.presentation.screens.addtask.AddTaskViewModel
import com.daymark.app.presentation.screens.archive.TaskArchiveViewModel
import com.daymark.app.presentation.screens.dashboard.DashboardViewModel
import com.daymark.app.presentation.screens.edittask.EditTaskViewModel
import com.daymark.app.presentation.screens.profile.PersonalProfileViewModel
import com.daymark.app.presentation.screens.upcoming.UpcomingViewModel
import com.daymark.app.presentation.theme.AppThemeViewModel
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileBackedPersistenceAndViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val mainDispatcher = UnconfinedTestDispatcher()
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, ZoneId.of("UTC")),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
    }

    @Test
    fun `file-backed Room and DataStore persist across close reopen and ViewModel recreation`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "daymark_persist.db")
        val prefsFile = File(tempFolder.root, "daymark_prefs.preferences_pb")
        val testAppDispatchers = com.daymark.app.core.common.AppDispatchers(
            io = mainDispatcher,
            default = mainDispatcher,
            main = mainDispatcher,
        )

        val executor1 = Executors.newFixedThreadPool(2)
        val db1 = openFileDb(context, dbFile, executor1)
        val scope1 = CoroutineScope(SupervisorJob() + mainDispatcher)
        val store1 = ViewModelStore()

        val executor2 = Executors.newFixedThreadPool(2)
        var db2: DaymarkDatabase? = null
        val scope2 = CoroutineScope(SupervisorJob() + mainDispatcher)
        val store2 = ViewModelStore()

        try {
            withTimeout(15_000) {
                val todayTaskId: String = try {
                    val ds1 = PreferenceDataStoreFactory.create(scope = scope1) { prefsFile }
                val stack1 = createStack(db1, ds1)

                val addVm = vmIn(store1, "add") {
                    AddTaskViewModel(
                        stack1.createTask,
                        stack1.prefsRepo,
                        com.daymark.app.testutil.FakeHapticController(),
                        timeProvider,
                        com.daymark.app.domain.usecase.CreateTasksBatchUseCase(
                            stack1.taskRepo,
                            com.daymark.app.domain.engine.RecurrenceEngine(timeProvider),
                            stack1.reconcileReminders,
                            stack1.reconcileStrictTracking,
                            timeProvider,
                        ),
                    )
                }
                addVm.updateTitle("Today Persistent Task")
                addVm.selectPriority(EisenhowerPriority.IMPORTANT_URGENT)
                addVm.updateDueDate(LocalDate.of(2026, 12, 10))
                addVm.updateDueTime(LocalTime.of(16, 0))
                addVm.saveTask()
                addVm.uiState.first { it.savedEventToken == 1L }

                addVm.updateTitle("Upcoming Persistent Task")
                addVm.updateDueDate(LocalDate.of(2026, 12, 12))
                addVm.updateDueTime(LocalTime.of(9, 0))
                addVm.saveTask()
                addVm.uiState.first { it.savedEventToken == 2L }

                val themeVm1 = vmIn(store1, "theme") { AppThemeViewModel(stack1.prefsRepo) }
                themeVm1.setThemeMode(ThemeMode.DARK)

                val profileVm1 = vmIn(store1, "profile") {
                    PersonalProfileViewModel(
                        stack1.prefsRepo,
                        com.daymark.app.core.profile.AndroidProfilePhotoStorage(
                            ApplicationProvider.getApplicationContext(),
                            testAppDispatchers,
                        ),
                    )
                }
                profileVm1.updateDisplayName("Samira Patel")
                profileVm1.updateDailyTarget("8")
                profileVm1.saveProfile()
                profileVm1.uiState.first { it.savedEventToken == 1L }

                val dashVm1 = vmIn(store1, "dash") {
                    DashboardViewModel(
                        stack1.taskRepo,
                        stack1.prefsRepo,
                        stack1.completeTask,
                        stack1.undoCompletion,
                        stack1.rescheduleTask,
                        stack1.archiveTask,
                        stack1.deleteTask,
                        stack1.deleteRecurringTask,
                        stack1.generateHorizon,
                        stack1.reconcileReminders,
                        stack1.reconcileStrictTracking,
                        com.daymark.app.testutil.FakeHapticController(),
                        stack1.classificationEngine,
                        stack1.priorityEngine,
                        timeProvider,
                        com.daymark.app.testutil.FakeProfilePhotoStorage(),
                        testAppDispatchers,
                    )
                }
                val state1 = dashVm1.uiState.first { it.todayTasks.isNotEmpty() && it.profileInitials == "SP" }
                assertEquals(1, state1.todayTasks.size)
                assertEquals("Today Persistent Task", state1.todayTasks.first().title)
                state1.todayTasks.first().id
            } finally {
                // Guarantee Session 1 coroutines, DataStore, Room DB, and executor threads are released
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    store1.clear()
                    shadowOf(Looper.getMainLooper()).idle()
                    scope1.coroutineContext.job.cancelAndJoin()
                    db1.close()
                    executor1.shutdown()
                    executor1.awaitTermination(5, TimeUnit.SECONDS)
                }
            }

            // Session 2: Reopen brand-new file-backed DB and DataStore + fresh ViewModels
            val openedDb2 = openFileDb(context, dbFile, executor2)
            db2 = openedDb2
            val ds2 = PreferenceDataStoreFactory.create(scope = scope2) { prefsFile }
            val stack2 = createStack(openedDb2, ds2)

                val dashVm2 = vmIn(store2, "dash") {
                    DashboardViewModel(
                        stack2.taskRepo,
                        stack2.prefsRepo,
                        stack2.completeTask,
                        stack2.undoCompletion,
                        stack2.rescheduleTask,
                        stack2.archiveTask,
                        stack2.deleteTask,
                        stack2.deleteRecurringTask,
                        stack2.generateHorizon,
                        stack2.reconcileReminders,
                        stack2.reconcileStrictTracking,
                        com.daymark.app.testutil.FakeHapticController(),
                        stack2.classificationEngine,
                        stack2.priorityEngine,
                        timeProvider,
                        com.daymark.app.testutil.FakeProfilePhotoStorage(),
                        testAppDispatchers,
                    )
                }
                val reloadedDash = dashVm2.uiState.first { it.todayTasks.isNotEmpty() && it.profileName == "Samira Patel" }
                assertEquals(1, reloadedDash.todayTasks.size)
                assertEquals("Today Persistent Task", reloadedDash.todayTasks.first().title)
                assertEquals("SP", reloadedDash.profileInitials)

                val themeVm2 = vmIn(store2, "theme") { AppThemeViewModel(stack2.prefsRepo) }
                assertEquals(ThemeMode.DARK, themeVm2.themeMode.first { it == ThemeMode.DARK })

                // Edit task via recreated EditTaskViewModel and verify Dashboard Flow updates reactively
                val editVm = vmIn(store2, "edit") {
                    EditTaskViewModel(
                        SavedStateHandle(mapOf("taskId" to todayTaskId)),
                        stack2.taskRepo,
                        stack2.updateTask,
                        stack2.editRecurring,
                        stack2.deleteTask,
                        stack2.deleteRecurringTask,
                        stack2.classificationEngine,
                        com.daymark.app.testutil.FakeHapticController(),
                        timeProvider,
                    )
                }
                val editLoaded = editVm.uiState.first { !it.isLoading }
                assertEquals("Today Persistent Task", editLoaded.title)
                editVm.updateTitle("Edited Persistent Task")
                editVm.saveTask()

                val afterEdit = dashVm2.uiState.first { it.todayTasks.any { t -> t.title == "Edited Persistent Task" } }
                assertEquals(1, afterEdit.todayTasks.size)

                // Archive and restore via TaskArchiveViewModel
                dashVm2.archiveTask(todayTaskId)
                val archiveVm = vmIn(store2, "archive") {
                    TaskArchiveViewModel(stack2.taskRepo, stack2.restoreTask, stack2.deleteTask, stack2.deleteRecurringTask)
                }
                val archivedList = archiveVm.archivedTasks.first { it.isNotEmpty() }
                assertEquals("Edited Persistent Task", archivedList.first().title)

                archiveVm.restoreTask(todayTaskId)
                val afterRestore = dashVm2.uiState.first { it.todayTasks.isNotEmpty() }
                assertEquals("Edited Persistent Task", afterRestore.todayTasks.first().title)

                // UpcomingViewModel shows future task and supports early completion + undo
                val upcomingVm = vmIn(store2, "upcoming") {
                    UpcomingViewModel(
                        stack2.taskRepo,
                        stack2.recurrenceRepo,
                        stack2.completeTask,
                        stack2.undoCompletion,
                        stack2.rescheduleTask,
                        stack2.archiveTask,
                        stack2.deleteTask,
                        stack2.deleteRecurringTask,
                        stack2.classificationEngine,
                        stack2.priorityEngine,
                        timeProvider,
                    )
                }
                val upcomingState = upcomingVm.uiState.first { it.groups.isNotEmpty() }
                assertEquals("Upcoming Persistent Task", upcomingState.groups.first().tasks.first().title)
                val upcomingId = upcomingState.groups.first().tasks.first().id

                upcomingVm.completeTask(upcomingId)
                val afterUpcomingComplete = upcomingVm.uiState.first { it.groups.isEmpty() }
                assertTrue(afterUpcomingComplete.groups.isEmpty())

                upcomingVm.undoCompletion(upcomingId)
                val afterUpcomingUndo = upcomingVm.uiState.first { it.groups.isNotEmpty() }
                assertEquals(1, afterUpcomingUndo.groups.size)
            }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                store1.clear()
                store2.clear()
                shadowOf(Looper.getMainLooper()).idle()
                scope1.coroutineContext.job.cancelAndJoin()
                scope2.coroutineContext.job.cancelAndJoin()
                if (db1.isOpen) db1.close()
                db2?.let { if (it.isOpen) it.close() }
                executor1.shutdown()
                executor2.shutdown()
                executor1.awaitTermination(5, TimeUnit.SECONDS)
                executor2.awaitTermination(5, TimeUnit.SECONDS)
            }
        }
    }

    private fun <T : ViewModel> vmIn(store: ViewModelStore, key: String, factory: () -> T): T {
        val provider = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V = factory() as V
            },
        )
        @Suppress("UNCHECKED_CAST")
        return provider[key, ViewModel::class.java as Class<T>]
    }

    private fun openFileDb(
        context: Context,
        file: File,
        executor: ExecutorService,
    ): DaymarkDatabase =
        Room.databaseBuilder(context, DaymarkDatabase::class.java, file.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        // Robolectric's legacy sqlite4java defaults busy_timeout to 0ms (unlike
                        // Android's SQLite framework which sets a non-zero busy timeout) and
                        // defaults TRUNCATE synchronous mode to FULL, causing ~10-15s of NTFS fsync stalls.
                        db.query("PRAGMA busy_timeout = 10000;").close()
                        db.query("PRAGMA synchronous = NORMAL;").close()
                    }
                },
            )
            .setQueryExecutor(executor)
            .setTransactionExecutor(executor)
            .allowMainThreadQueries()
            .build()

    private data class Stack(
        val taskRepo: TaskRepositoryImpl,
        val recurrenceRepo: RecurrenceRepositoryImpl,
        val prefsRepo: PreferencesRepositoryImpl,
        val classificationEngine: TaskClassificationEngine,
        val priorityEngine: PriorityEngine,
        val generateHorizon: GenerateHorizonOccurrencesUseCase,
        val reconcileReminders: com.daymark.app.domain.usecase.ReconcileRemindersUseCase,
        val reconcileStrictTracking: com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase,
        val createTask: CreateTaskUseCase,
        val updateTask: UpdateTaskUseCase,
        val editRecurring: EditRecurringSeriesUseCase,
        val completeTask: CompleteTaskUseCase,
        val undoCompletion: UndoCompletionUseCase,
        val rescheduleTask: RescheduleTaskUseCase,
        val archiveTask: ArchiveTaskUseCase,
        val restoreTask: RestoreTaskUseCase,
        val deleteTask: DeleteTaskUseCase,
        val deleteRecurringTask: com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase,
    )

    private fun createStack(
        db: DaymarkDatabase,
        ds: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
    ): Stack {
        val taskRepo = TaskRepositoryImpl(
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
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        val reminderRepo = com.daymark.app.data.repository.ReminderRepositoryImpl(db.reminderDao())
        val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val priorityEngine = PriorityEngine()
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = com.daymark.app.domain.engine.TrackingEngine(classificationEngine, timeProvider)
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)
        val reconcileReminders = com.daymark.app.domain.usecase.ReconcileRemindersUseCase(
            taskRepository = taskRepo,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = com.daymark.app.domain.engine.ReminderTriggerCalculator(timeProvider),
            platformScheduler = com.daymark.app.testutil.FakeReminderPlatformScheduler(),
            notificationPresenter = com.daymark.app.testutil.FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase(
            taskRepository = taskRepo,
            analyticsRepository = analyticsRepo,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        val updateTask = UpdateTaskUseCase(taskRepo, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        return Stack(
            taskRepo = taskRepo,
            recurrenceRepo = recurrenceRepo,
            prefsRepo = prefsRepo,
            classificationEngine = classificationEngine,
            priorityEngine = priorityEngine,
            generateHorizon = generateHorizon,
            reconcileReminders = reconcileReminders,
            reconcileStrictTracking = reconcileStrictTracking,
            createTask = CreateTaskUseCase(taskRepo, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider),
            updateTask = updateTask,
            editRecurring = EditRecurringSeriesUseCase(taskRepo, recurrenceRepo, reminderRepo, recurrenceEngine, updateTask, reconcileReminders, reconcileStrictTracking, timeProvider),
            completeTask = CompleteTaskUseCase(taskRepo, classificationEngine, generateHorizon, reconcileReminders, reconcileStrictTracking, timeProvider),
            undoCompletion = UndoCompletionUseCase(taskRepo, analyticsRepo, reconcileReminders, reconcileStrictTracking, timeProvider),
            rescheduleTask = RescheduleTaskUseCase(taskRepo, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider),
            archiveTask = ArchiveTaskUseCase(taskRepo, analyticsRepo, classificationEngine, trackingEngine, reconcileReminders, reconcileStrictTracking, timeProvider),
            restoreTask = RestoreTaskUseCase(taskRepo, reconcileReminders, reconcileStrictTracking, timeProvider),
            deleteTask = DeleteTaskUseCase(taskRepo, reconcileReminders, reconcileStrictTracking),
            deleteRecurringTask = com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase(
                taskRepository = taskRepo,
                recurrenceRepository = recurrenceRepo,
                reminderRepository = reminderRepo,
                reconcileRemindersUseCase = reconcileReminders,
                reconcileStrictTrackingUseCase = reconcileStrictTracking,
                timeProvider = timeProvider,
            ),
        )
    }
}
