package com.daymark.app.presentation.screens

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.daymark.app.core.datetime.SystemDaymarkTimeProvider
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
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.notification.AlarmDispatchResult
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.CompleteTaskUseCase
import com.daymark.app.domain.usecase.CreateTaskInput
import com.daymark.app.domain.usecase.CreateTaskResult
import com.daymark.app.domain.usecase.CreateTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.EditRecurringSeriesUseCase
import com.daymark.app.domain.usecase.GenerateHorizonOccurrencesUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import com.daymark.app.domain.usecase.RescheduleTaskUseCase
import com.daymark.app.domain.usecase.RestoreTaskUseCase
import com.daymark.app.domain.usecase.UndoCompletionUseCase
import com.daymark.app.domain.usecase.UpdateTaskUseCase
import com.daymark.app.presentation.screens.archive.TaskArchiveScreen
import com.daymark.app.presentation.screens.archive.TaskArchiveViewModel
import com.daymark.app.presentation.screens.dashboard.DashboardScreen
import com.daymark.app.presentation.screens.dashboard.DashboardViewModel
import com.daymark.app.presentation.screens.edittask.EditTaskScreen
import com.daymark.app.presentation.screens.edittask.EditTaskViewModel
import com.daymark.app.presentation.screens.upcoming.UpcomingTasksScreen
import com.daymark.app.presentation.screens.upcoming.UpcomingViewModel
import com.daymark.app.presentation.theme.DaymarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class ScreenEmptyAndWorkflowStatesUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var undoCompletion: UndoCompletionUseCase
    private lateinit var archiveTask: ArchiveTaskUseCase
    private lateinit var restoreTask: RestoreTaskUseCase
    private lateinit var deleteTask: DeleteTaskUseCase
    private lateinit var deleteRecurringTask: com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase
    private lateinit var rescheduleTask: RescheduleTaskUseCase
    private lateinit var generateHorizon: GenerateHorizonOccurrencesUseCase
    private lateinit var reconcileReminders: ReconcileRemindersUseCase
    private lateinit var reconcileStrict: ReconcileStrictTrackingUseCase
    private lateinit var updateTask: UpdateTaskUseCase
    private lateinit var editRecurringSeries: EditRecurringSeriesUseCase
    private lateinit var taskRepo: TaskRepositoryImpl
    private lateinit var recurrenceRepo: RecurrenceRepositoryImpl
    private lateinit var prefsRepo: PreferencesRepositoryImpl
    private val timeProvider = SystemDaymarkTimeProvider()
    private val classificationEngine = TaskClassificationEngine(timeProvider)
    private val priorityEngine = PriorityEngine()
    private val noOpHaptics = object : HapticController {
        override suspend fun perform(signal: HapticSignal) = Unit
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "ui_states.preferences_pb")
        }
        prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        taskRepo = TaskRepositoryImpl(
            db, db.taskOccurrenceDao(), db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskEventDao(), db.reminderDao(),
        )
        recurrenceRepo = RecurrenceRepositoryImpl(
            db, db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskOccurrenceDao(), db.reminderDao(), db.taskEventDao(),
        )
        val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        val noOpScheduler = object : ReminderPlatformScheduler {
            override fun getPermissionStatusSnapshot(notificationsEnabledInPrefs: Boolean) =
                PermissionStatusSnapshot(notificationsEnabledInPrefs, true, true, true)
            override fun scheduleOccurrenceReminder(
                occurrence: com.daymark.app.domain.model.TaskOccurrence,
                reminder: com.daymark.app.domain.model.Reminder,
                triggerAtEpochMs: Long,
            ) = AlarmDispatchResult(AlarmScheduleOutcome.EXACT_SCHEDULED, triggerAtEpochMs)
            override fun cancelOccurrenceReminder(occurrenceId: String, alarmRequestCode: Int) = Unit
            override fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long) = AlarmScheduleOutcome.EXACT_SCHEDULED
            override fun cancelOverdueSummaryAlarm() = Unit
        }
        val noOpPresenter = object : TaskNotificationPresenter {
            override fun showTaskReminderNotification(
                occurrence: com.daymark.app.domain.model.TaskOccurrence,
                alarmRequestCode: Int,
                soundAndVibration: Boolean,
                showQuickComplete: Boolean,
            ) = com.daymark.app.domain.notification.NotificationPostResult.Posted
            override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) = Unit
            override fun showDailyOverdueSummaryNotification(
                overdueCount: Int,
                overdueTitles: List<String>,
                soundAndVibration: Boolean,
            ) = com.daymark.app.domain.notification.NotificationPostResult.Posted
        }
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        reconcileReminders = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), noOpScheduler, noOpPresenter, timeProvider,
        )
        reconcileStrict = ReconcileStrictTrackingUseCase(taskRepo, analyticsRepo, trackingEngine, timeProvider)
        generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepo, recurrenceEngine, timeProvider)
        createTask = CreateTaskUseCase(taskRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider)
        completeTask = CompleteTaskUseCase(taskRepo, classificationEngine, generateHorizon, reconcileReminders, reconcileStrict, timeProvider)
        undoCompletion = UndoCompletionUseCase(taskRepo, analyticsRepo, reconcileReminders, reconcileStrict, timeProvider)
        rescheduleTask = RescheduleTaskUseCase(taskRepo, classificationEngine, reconcileReminders, reconcileStrict, timeProvider)
        archiveTask = ArchiveTaskUseCase(taskRepo, analyticsRepo, classificationEngine, trackingEngine, reconcileReminders, reconcileStrict, timeProvider)
        restoreTask = RestoreTaskUseCase(taskRepo, reconcileReminders, reconcileStrict, timeProvider)
        deleteTask = DeleteTaskUseCase(taskRepo, reconcileReminders, reconcileStrict)
        deleteRecurringTask = com.daymark.app.domain.usecase.DeleteRecurringTaskUseCase(
            taskRepo, recurrenceRepo, reminderRepo, reconcileReminders, reconcileStrict, timeProvider,
        )
        updateTask = UpdateTaskUseCase(taskRepo, classificationEngine, reconcileReminders, reconcileStrict, timeProvider)
        editRecurringSeries = EditRecurringSeriesUseCase(
            taskRepo, recurrenceRepo, reminderRepo, recurrenceEngine, updateTask, reconcileReminders, reconcileStrict, timeProvider,
        )
    }

    @After
    fun tearDown() {
        db.close()
        dsScope.cancel()
    }

    @Test
    fun dashboardEmptyState_displaysClearScheduleAndZeroAddTaskButton() {
        val noOpPhotoStorage = object : com.daymark.app.domain.profile.ProfilePhotoStorage {
            override suspend fun stagePickedPhoto(sourceUriString: String) =
                com.daymark.app.domain.profile.ProfilePhotoResult.Success(sourceUriString)
            override suspend fun promoteStagedToPermanent(stagedUriString: String) =
                com.daymark.app.domain.profile.ProfilePhotoResult.Success(stagedUriString)
            override suspend fun deleteFileIfOwned(uriString: String?) {}
            override suspend fun clearStagingDirectory() {}
            override suspend fun decodeAvatarBitmap(uriString: String?): Any? = null
        }
        val vm = DashboardViewModel(
            taskRepo, prefsRepo, completeTask, undoCompletion, rescheduleTask,
            archiveTask, deleteTask, deleteRecurringTask, generateHorizon, reconcileReminders, reconcileStrict,
            noOpHaptics, classificationEngine, priorityEngine, timeProvider, noOpPhotoStorage,
        )
        composeRule.setContent {
            DaymarkTheme {
                DashboardScreen(
                    viewModel = vm,
                    onNavigateToUpcoming = {},
                    onNavigateToProfile = {},
                    onNavigateToEditTask = {},
                )
            }
        }
        composeRule.onNodeWithText("No tasks for today").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Add Task").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun upcomingTasksScreen_emptyAndEarlyCompletionUndoFlow_worksEndToEnd(): Unit = runBlocking {
        val vm = UpcomingViewModel(
            taskRepo, recurrenceRepo, completeTask, undoCompletion, rescheduleTask,
            archiveTask, deleteTask, deleteRecurringTask, classificationEngine, priorityEngine, timeProvider,
        )
        composeRule.setContent {
            DaymarkTheme {
                UpcomingTasksScreen(viewModel = vm, onBackToToday = {}, onEditTask = {})
            }
        }
        composeRule.onNodeWithText("Upcoming Tasks").assertIsDisplayed()
        composeRule.onNodeWithText("No upcoming tasks scheduled").assertIsDisplayed()

        // Scenario 8 in live Compose UI: add future task, complete early, undo via Snackbar.
        val futureTitle = "Upcoming Audit Item"
        createTask(
            CreateTaskInput(
                title = futureTitle,
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = timeProvider.todayLocal().plusDays(2),
            ),
        )
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(futureTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Mark $futureTitle complete").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(futureTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(futureTitle).assertIsDisplayed()
        Unit
    }

    @Test
    fun taskArchiveScreen_emptyAndRestorePermanentDeleteFlows_workEndToEnd(): Unit = runBlocking {
        val vm = TaskArchiveViewModel(taskRepo, restoreTask, deleteTask, deleteRecurringTask)
        composeRule.setContent {
            DaymarkTheme {
                TaskArchiveScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.onNodeWithText("Archive is empty").assertIsDisplayed()

        val restoredTitle = "Restore Me UI"
        val deleteTitle = "Delete Me UI"
        val r1 = createTask(
            CreateTaskInput(title = restoredTitle, priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = timeProvider.todayLocal()),
        ) as CreateTaskResult.Success
        archiveTask(r1.occurrenceId)

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(restoredTitle).fetchSemanticsNodes().isNotEmpty()
        }

        // Restore item -> disappears from Archive & returns to active DB
        composeRule.onNodeWithText("Restore").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(restoredTitle).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(false, taskRepo.getOccurrenceById(r1.occurrenceId)?.isArchived)

        // Archive and permanently delete second item via confirmation dialog
        val r2 = createTask(
            CreateTaskInput(title = deleteTitle, priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT, dueDateLocal = timeProvider.todayLocal()),
        ) as CreateTaskResult.Success
        archiveTask(r2.occurrenceId)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(deleteTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Delete Permanently").performClick()
        composeRule.onNodeWithText("Delete archived task?").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(deleteTitle).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("Archive is empty").assertIsDisplayed()
        Unit
    }

    @Test
    fun editTaskScreen_supportsBlankValidationAndThreeScopeRecurringEdit() = runBlocking {
        val created = createTask(
            CreateTaskInput(
                title = "Recurring Series Item",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = timeProvider.todayLocal(),
                dueTimeLocal = LocalTime.of(14, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                recurrenceInterval = 1,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
                reminderEnabled = true,
            ),
        ) as CreateTaskResult.Success

        var backCalled = false
        val vm = EditTaskViewModel(
            savedStateHandle = SavedStateHandle(mapOf("taskId" to created.occurrenceId)),
            taskRepository = taskRepo,
            updateTaskUseCase = updateTask,
            editRecurringSeriesUseCase = editRecurringSeries,
            deleteTaskUseCase = deleteTask,
            deleteRecurringTaskUseCase = deleteRecurringTask,
            classificationEngine = classificationEngine,
            hapticController = noOpHaptics,
            timeProvider = timeProvider,
        )
        composeRule.setContent {
            DaymarkTheme {
                EditTaskScreen(viewModel = vm, onBack = { backCalled = true })
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Recurring Series Item").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("This occurrence only").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("This and future occurrences").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Entire recurring series").performScrollTo().assertIsDisplayed()

        // Blank title validation
        composeRule.onNodeWithText("Recurring Series Item").performScrollTo().performTextReplacement("")
        composeRule.onNodeWithText("Save Task").performScrollTo().performClick()
        composeRule.onNodeWithText("Task title is required").performScrollTo().assertIsDisplayed()

        // Select THIS_AND_FUTURE scope & save valid title
        composeRule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[0].performScrollTo().performTextReplacement("Edited Future Series")
        composeRule.onNodeWithText("This and future occurrences").performScrollTo().performClick()
        composeRule.onNodeWithText("Save Task").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { backCalled }
        assertTrue(backCalled)
    }
}
