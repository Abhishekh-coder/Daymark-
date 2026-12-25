package com.daymark.app.presentation.components

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.core.datetime.DaymarkTimeProvider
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
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmDispatchResult
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import com.daymark.app.domain.notification.HapticController
import com.daymark.app.domain.notification.HapticSignal
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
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
import com.daymark.app.presentation.screens.edittask.EditTaskScreen
import com.daymark.app.presentation.screens.edittask.EditTaskViewModel
import com.daymark.app.presentation.theme.DaymarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class Phase4TimePickerFlowUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private enum class TestPickerTarget { START, END, DUE }

    @Test
    fun startConfirmWithNoEnd_opensEndAutomatically_andEndCancelPreservesStart() {
        var savedStart: LocalTime? = null
        var savedEnd: LocalTime? = null

        composeRule.setContent {
            DaymarkTheme {
                var start by remember { mutableStateOf<LocalTime?>(null) }
                var end by remember { mutableStateOf<LocalTime?>(null) }
                var active by remember { mutableStateOf<TestPickerTarget?>(null) }

                Column {
                    Button(onClick = { active = TestPickerTarget.START }) { Text("Open Start") }
                    Text("Start=${start ?: "Not set"}")
                    Text("End=${end ?: "Not set"}")
                }

                active?.let { target ->
                    key(target) {
                        when (target) {
                            TestPickerTarget.START -> DaymarkTimePickerDialog(
                                title = "Select Start Time (Block)",
                                initialTime = start ?: LocalTime.of(9, 0),
                                onTimeSelected = { picked ->
                                    if (active == TestPickerTarget.START) {
                                        val shouldOpenEnd = end == null
                                        start = picked
                                        savedStart = picked
                                        active = if (shouldOpenEnd) TestPickerTarget.END else null
                                    }
                                },
                                onDismiss = { active = null },
                            )
                            TestPickerTarget.END -> DaymarkTimePickerDialog(
                                title = "Select End Time (Block)",
                                initialTime = end ?: LocalTime.of(10, 0),
                                onTimeSelected = { picked ->
                                    if (active == TestPickerTarget.END) {
                                        end = picked
                                        savedEnd = picked
                                        active = null
                                    }
                                },
                                onDismiss = { active = null },
                            )
                            TestPickerTarget.DUE -> Unit
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Open Start").performClick()
        composeRule.onNodeWithText("Select Start Time (Block)").assertIsDisplayed()
        composeRule.onNodeWithText("OK").performClick()

        // End Time picker opens automatically, single instance only
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(1)
        composeRule.onNodeWithText("Select End Time (Block)").assertIsDisplayed()

        // Cancelling End Time preserves newly selected Start Time and leaves End unset
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
        assertEquals(LocalTime.of(9, 0), savedStart)
        assertNull(savedEnd)
        composeRule.onNodeWithText("Start=09:00").assertIsDisplayed()
        composeRule.onNodeWithText("End=Not set").assertIsDisplayed()
    }

    @Test
    fun startCancel_doesNotOpenEnd_andExistingEndIsPreserved() {
        var savedStart: LocalTime? = null
        var savedEnd: LocalTime? = LocalTime.of(11, 0)

        composeRule.setContent {
            DaymarkTheme {
                var start by remember { mutableStateOf<LocalTime?>(null) }
                var end by remember { mutableStateOf<LocalTime?>(LocalTime.of(11, 0)) }
                var active by remember { mutableStateOf<TestPickerTarget?>(null) }

                Column {
                    Button(onClick = { active = TestPickerTarget.START }) { Text("Open Start") }
                    Text("End=${end ?: "Not set"}")
                }

                active?.let { target ->
                    key(target) {
                        when (target) {
                            TestPickerTarget.START -> DaymarkTimePickerDialog(
                                title = "Select Start Time (Block)",
                                initialTime = start ?: LocalTime.of(12, 0),
                                onTimeSelected = { picked ->
                                    if (active == TestPickerTarget.START) {
                                        val shouldOpenEnd = end == null
                                        start = picked
                                        savedStart = picked
                                        active = if (shouldOpenEnd) TestPickerTarget.END else null
                                    }
                                },
                                onDismiss = { active = null },
                            )
                            TestPickerTarget.END -> DaymarkTimePickerDialog(
                                title = "Select End Time (Block)",
                                initialTime = end ?: LocalTime.of(13, 0),
                                onTimeSelected = { picked ->
                                    end = picked
                                    savedEnd = picked
                                    active = null
                                },
                                onDismiss = { active = null },
                            )
                            TestPickerTarget.DUE -> Unit
                        }
                    }
                }
            }
        }

        // 1. Cancelling Start Time does not open End Time
        composeRule.onNodeWithText("Open Start").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
        assertNull(savedStart)

        // 2. Selecting Start Time when End Time already exists does NOT overwrite or reopen End Time
        composeRule.onNodeWithText("Open Start").performClick()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
        assertEquals(LocalTime.of(12, 0), savedStart)
        assertEquals(LocalTime.of(11, 0), savedEnd)
    }

    @Test
    fun repeatedStartConfirmCallbacks_launchOnlySingleEndPicker_andBackDismissDoesNotChain() {
        composeRule.setContent {
            DaymarkTheme {
                var start by remember { mutableStateOf<LocalTime?>(null) }
                var end by remember { mutableStateOf<LocalTime?>(null) }
                var active by remember { mutableStateOf<TestPickerTarget?>(null) }
                var callbackRef by remember { mutableStateOf<((LocalTime) -> Unit)?>(null) }

                Column {
                    Button(onClick = { active = TestPickerTarget.START }) { Text("Open Start") }
                    Button(onClick = {
                        callbackRef?.invoke(LocalTime.of(9, 0))
                        callbackRef?.invoke(LocalTime.of(9, 15))
                    }) { Text("Fire Repeated Confirm") }
                }

                active?.let { target ->
                    key(target) {
                        when (target) {
                            TestPickerTarget.START -> {
                                val confirm = { picked: LocalTime ->
                                    if (active == TestPickerTarget.START) {
                                        val shouldOpenEnd = end == null
                                        start = picked
                                        active = if (shouldOpenEnd) TestPickerTarget.END else null
                                    }
                                }
                                callbackRef = confirm
                                DaymarkTimePickerDialog(
                                    title = "Select Start Time (Block)",
                                    initialTime = start ?: LocalTime.of(9, 0),
                                    onTimeSelected = confirm,
                                    onDismiss = { active = null },
                                )
                            }
                            TestPickerTarget.END -> DaymarkTimePickerDialog(
                                title = "Select End Time (Block)",
                                initialTime = end ?: LocalTime.of(10, 0),
                                onTimeSelected = { picked ->
                                    if (active == TestPickerTarget.END) {
                                        end = picked
                                        active = null
                                    }
                                },
                                onDismiss = { active = null },
                            )
                            TestPickerTarget.DUE -> Unit
                        }
                    }
                }
            }
        }

        // Back press on Start Time picker dismisses without opening End Time
        composeRule.onNodeWithText("Open Start").performClick()
        composeRule.onNodeWithText("Select Start Time (Block)").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        composeRule.onAllNodesWithText("Select Start Time (Block)").assertCountEquals(0)
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)

        // Repeated Start confirm callbacks launch only a single End Time picker
        composeRule.onNodeWithText("Open Start").performClick()
        composeRule.onNodeWithText("Fire Repeated Confirm").performClick()
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(1)
    }

    @Test
    fun startOutsideTapDismiss_doesNotOpenEnd_andCommitsNoTime() {
        var savedStart: LocalTime? = null
        composeRule.setContent {
            DaymarkTheme {
                var active by remember { mutableStateOf<TestPickerTarget?>(null) }
                Button(onClick = { active = TestPickerTarget.START }) { Text("Open Start") }
                if (active == TestPickerTarget.START) {
                    DaymarkTimePickerDialog(
                        title = "Select Start Time (Block)",
                        initialTime = LocalTime.of(9, 0),
                        onTimeSelected = {
                            savedStart = it
                            active = TestPickerTarget.END
                        },
                        onDismiss = { active = null },
                    )
                } else if (active == TestPickerTarget.END) {
                    DaymarkTimePickerDialog(
                        title = "Select End Time (Block)",
                        initialTime = LocalTime.of(10, 0),
                        onTimeSelected = { active = null },
                        onDismiss = { active = null },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Open Start").performClick()
        composeRule.onNodeWithText("Select Start Time (Block)").assertIsDisplayed()
        // Outside tap on dialog root (top-left edge outside dialog card)
        composeRule.onNode(isDialog()).performTouchInput { click(Offset(1f, 1f)) }
        composeRule.onAllNodesWithText("Select Start Time (Block)").assertCountEquals(0)
        composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
        assertNull(savedStart)
    }

    @Test
    fun editTaskScreen_startConfirmOpensEnd_endCancelPreservesStart_andExistingEndPreserved() {
        val harness = createEditHarness(startTime = null, endTime = null)
        try {
            composeRule.setContent {
                DaymarkTheme {
                    EditTaskScreen(viewModel = harness.viewModel, onBack = {})
                }
            }

            // 1. Open Start Time when End Time is unset -> OK -> End Time opens automatically
            composeRule.onNodeWithText("Not set").assertIsDisplayed()
            composeRule.onAllNodesWithText("Not set")[0].performClick()
            composeRule.onNodeWithText("Select Start Time (Block)").assertIsDisplayed()
            composeRule.onNodeWithText("OK").performClick()

            composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(1)
            composeRule.onNodeWithText("Select End Time (Block)").assertIsDisplayed()

            // 2. Cancel End Time -> selected Start Time remains (09:00) and End Time remains Not set
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
            composeRule.onNodeWithText("09:00").assertIsDisplayed()
            assertEquals(LocalTime.of(9, 0), harness.viewModel.uiState.value.startTime)
            assertNull(harness.viewModel.uiState.value.endTime)

            // 3. Set End Time = 10:00, then re-edit Start Time -> existing End Time is preserved
            composeRule.onNodeWithText("Not set").performClick()
            composeRule.onNodeWithText("OK").performClick()
            assertEquals(LocalTime.of(10, 0), harness.viewModel.uiState.value.endTime)

            composeRule.onNodeWithText("09:00").performClick()
            composeRule.onNodeWithText("Select Start Time (Block)").assertIsDisplayed()
            composeRule.onNodeWithText("OK").performClick()
            composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
            assertEquals(LocalTime.of(10, 0), harness.viewModel.uiState.value.endTime)
        } finally {
            harness.close()
        }
    }

    @Test
    fun editTaskScreen_allDayTaskEditingOtherFields_doesNotOpenTimePickersOrPopulateTimes() {
        val harness = createEditHarness(startTime = null, endTime = null, dueTime = null)
        try {
            composeRule.setContent {
                DaymarkTheme {
                    EditTaskScreen(viewModel = harness.viewModel, onBack = {})
                }
            }

            composeRule.onNodeWithText("Phase 4 Test Task").performTextReplacement("Updated All-Day Task")
            composeRule.onNodeWithText("All-day").assertIsDisplayed()
            composeRule.onAllNodesWithText("Select Start Time (Block)").assertCountEquals(0)
            composeRule.onAllNodesWithText("Select End Time (Block)").assertCountEquals(0)
            composeRule.onAllNodesWithText("Select Due Time (Deadline)").assertCountEquals(0)
            assertNull(harness.viewModel.uiState.value.startTime)
            assertNull(harness.viewModel.uiState.value.endTime)
            assertNull(harness.viewModel.uiState.value.dueTime)
        } finally {
            harness.close()
        }
    }

    private data class EditTestHarness(
        val viewModel: EditTaskViewModel,
        val close: () -> Unit,
    )

    private fun createEditHarness(
        startTime: LocalTime?,
        endTime: LocalTime?,
        dueTime: LocalTime? = null,
    ): EditTestHarness {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dsScope = CoroutineScope(SupervisorJob())
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.newFolder(), "edit_ui.preferences_pb")
        }
        val fixedNow = ZonedDateTime.of(2026, 12, 25, 8, 0, 0, 0, ZoneId.of("UTC"))
        val timeProvider = object : DaymarkTimeProvider {
            override fun nowInstantEpochMs(): Long = fixedNow.toInstant().toEpochMilli()
            override fun currentZoneId(): ZoneId = fixedNow.zone
            override fun nowZoned(): ZonedDateTime = fixedNow
            override fun todayLocal(): LocalDate = fixedNow.toLocalDate()
        }
        val taskRepo = TaskRepositoryImpl(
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
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val noOpScheduler = object : ReminderPlatformScheduler {
            override fun getPermissionStatusSnapshot(notificationsEnabledInPrefs: Boolean) =
                PermissionStatusSnapshot(notificationsEnabledInPrefs, true, true, true)
            override fun scheduleOccurrenceReminder(occurrence: TaskOccurrence, reminder: Reminder, triggerAtEpochMs: Long) =
                AlarmDispatchResult(AlarmScheduleOutcome.EXACT_SCHEDULED, triggerAtEpochMs)
            override fun cancelOccurrenceReminder(occurrenceId: String, alarmRequestCode: Int) = Unit
            override fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long) = AlarmScheduleOutcome.EXACT_SCHEDULED
            override fun cancelOverdueSummaryAlarm() = Unit
        }
        val noOpPresenter = object : TaskNotificationPresenter {
            override fun showTaskReminderNotification(occurrence: TaskOccurrence, alarmRequestCode: Int, soundAndVibration: Boolean, showQuickComplete: Boolean) =
                com.daymark.app.domain.notification.NotificationPostResult.Posted
            override fun dismissTaskReminderNotification(occurrenceId: String, alarmRequestCode: Int) = Unit
            override fun showDailyOverdueSummaryNotification(overdueCount: Int, overdueTitles: List<String>, soundAndVibration: Boolean) =
                com.daymark.app.domain.notification.NotificationPostResult.Posted
        }
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), noOpScheduler, noOpPresenter, timeProvider,
        )
        val reconcileStrict = ReconcileStrictTrackingUseCase(taskRepo, analyticsRepo, trackingEngine, timeProvider)
        val createTask = CreateTaskUseCase(taskRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider)
        val created = runBlocking {
            createTask(
                CreateTaskInput(
                    title = "Phase 4 Test Task",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 25),
                    startTimeLocal = startTime,
                    endTimeLocal = endTime,
                    dueTimeLocal = dueTime,
                ),
            ) as CreateTaskResult.Success
        }
        val updateTask = UpdateTaskUseCase(taskRepo, classificationEngine, reconcileReminders, reconcileStrict, timeProvider)
        val editRecurring = EditRecurringSeriesUseCase(
            taskRepo, recurrenceRepo, reminderRepo, recurrenceEngine, updateTask, reconcileReminders, reconcileStrict, timeProvider,
        )
        val deleteTask = DeleteTaskUseCase(taskRepo, reconcileReminders, reconcileStrict)
        val deleteRecurring = DeleteRecurringTaskUseCase(taskRepo, recurrenceRepo, reminderRepo, reconcileReminders, reconcileStrict, timeProvider)
        val noOpHaptics = object : HapticController {
            override suspend fun perform(signal: HapticSignal) = Unit
        }
        val vm = EditTaskViewModel(
            savedStateHandle = SavedStateHandle(mapOf("taskId" to created.occurrenceId)),
            taskRepository = taskRepo,
            updateTaskUseCase = updateTask,
            editRecurringSeriesUseCase = editRecurring,
            deleteTaskUseCase = deleteTask,
            deleteRecurringTaskUseCase = deleteRecurring,
            classificationEngine = classificationEngine,
            hapticController = noOpHaptics,
            timeProvider = timeProvider,
        )
        return EditTestHarness(vm) {
            dsScope.cancel()
            db.close()
        }
    }
}
