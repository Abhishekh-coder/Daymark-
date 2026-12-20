package com.daymark.app.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TaskUseCasesTest {

    private val zone = ZoneId.of("UTC")
    private lateinit var db: DaymarkDatabase
    private lateinit var timeProvider: FakeDaymarkTimeProvider
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var recurrenceRepository: RecurrenceRepositoryImpl
    private lateinit var analyticsRepository: AnalyticsRepositoryImpl
    private lateinit var reminderRepository: ReminderRepositoryImpl

    private lateinit var createTask: CreateTaskUseCase
    private lateinit var updateTask: UpdateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var undoCompletion: UndoCompletionUseCase
    private lateinit var rescheduleTask: RescheduleTaskUseCase
    private lateinit var archiveTask: ArchiveTaskUseCase
    private lateinit var restoreTask: RestoreTaskUseCase
    private lateinit var deleteTask: DeleteTaskUseCase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        timeProvider = FakeDaymarkTimeProvider(ZonedDateTime.of(2026, 12, 10, 10, 0, 0, 0, zone))

        taskRepository = TaskRepositoryImpl(
            database = db,
            taskOccurrenceDao = db.taskOccurrenceDao(),
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskEventDao = db.taskEventDao(),
            reminderDao = db.reminderDao(),
        )
        recurrenceRepository = RecurrenceRepositoryImpl(
            database = db,
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskOccurrenceDao = db.taskOccurrenceDao(),
            reminderDao = db.reminderDao(),
            taskEventDao = db.taskEventDao(),
        )
        analyticsRepository = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        reminderRepository = ReminderRepositoryImpl(db.reminderDao())

        val classificationEngine = TaskClassificationEngine(timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
        val trackingEngine = com.daymark.app.domain.engine.TrackingEngine(classificationEngine, timeProvider)
        val generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepository, recurrenceEngine, timeProvider)
        val fakeScheduler = FakeReminderPlatformScheduler()
        val fakePresenter = FakeTaskNotificationPresenter()
        val prefsRepo = object : PreferencesRepository {
            private val state = MutableStateFlow(UserPreferences())
            override fun observePreferences(): Flow<UserPreferences> = state
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setHapticsEnabled(enabled: Boolean) = Unit
            override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
            override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) = Unit
            override suspend fun setDailyOverdueSummaryTime(time: LocalTime) = Unit
            override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) = Unit
            override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) = Unit
            override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) = Unit
            override suspend fun setCloudSyncEnabled(enabled: Boolean) = Unit
            override suspend fun replacePreferences(preferences: UserPreferences) { state.value = preferences }
        }
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepository,
            preferencesRepository = prefsRepo,
            triggerCalculator = ReminderTriggerCalculator(timeProvider),
            platformScheduler = fakeScheduler,
            notificationPresenter = fakePresenter,
            timeProvider = timeProvider,
        )
        val reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        updateTask = UpdateTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        completeTask = CompleteTaskUseCase(taskRepository, classificationEngine, generateHorizon, reconcileReminders, reconcileStrictTracking, timeProvider)
        undoCompletion = UndoCompletionUseCase(taskRepository, analyticsRepository, reconcileReminders, reconcileStrictTracking, timeProvider)
        rescheduleTask = RescheduleTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        archiveTask = ArchiveTaskUseCase(taskRepository, analyticsRepository, classificationEngine, trackingEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        restoreTask = RestoreTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking, timeProvider)
        deleteTask = DeleteTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `blank title returns ValidationError without persisting`() = runTest {
        val res = createTask(
            CreateTaskInput(
                title = "   ",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
            ),
        )
        assertTrue(res is CreateTaskResult.ValidationError)
        assertTrue(taskRepository.observeActiveOccurrences().first().isEmpty())
    }

    @Test
    fun `one-time and recurring task creation persist proper structure and scheduled reminder metadata`() = runTest {
        val oneTime = createTask(
            CreateTaskInput(
                title = "One-time task",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                startTimeLocal = LocalTime.of(13, 0),
                endTimeLocal = LocalTime.of(14, 0),
                dueTimeLocal = LocalTime.of(14, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        assertNull(oneTime.seriesId)
        val oneTimeDetails = taskRepository.getOccurrenceDetails(oneTime.occurrenceId)!!
        assertEquals(ReminderScheduleState.SCHEDULED, oneTimeDetails.reminder?.scheduleState)
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 13, 45, 0, 0, zone).toInstant().toEpochMilli(),
            oneTimeDetails.reminder?.scheduledTriggerEpochMs,
        )

        val recurring = createTask(
            CreateTaskInput(
                title = "Weekly Multi-day",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                recurrenceFrequency = RecurrenceFrequency.WEEKLY,
                selectedWeekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
            ),
        ) as CreateTaskResult.Success
        assertNotNull(recurring.seriesId)
        val seriesWithRule = recurrenceRepository.getSeriesWithRule(recurring.seriesId!!)!!
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), seriesWithRule.rule.selectedWeekdays)
    }

    @Test
    fun `completion before at and after deadline follows now greater-than-or-equal deadline and Undo restores exact state`() = runTest {
        val dueDate = LocalDate.of(2026, 12, 10)
        val dueTime = LocalTime.of(14, 0)

        val tBefore = (createTask(CreateTaskInput(title = "Before", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = dueDate, dueTimeLocal = dueTime)) as CreateTaskResult.Success).occurrenceId
        val tAt = (createTask(CreateTaskInput(title = "At", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = dueDate, dueTimeLocal = dueTime)) as CreateTaskResult.Success).occurrenceId
        val tAfter = (createTask(CreateTaskInput(title = "After", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = dueDate, dueTimeLocal = dueTime)) as CreateTaskResult.Success).occurrenceId
        val tAllDay = (createTask(CreateTaskInput(title = "AllDay", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = dueDate, dueTimeLocal = null)) as CreateTaskResult.Success).occurrenceId

        // 13:59 -> before deadline => ON_TIME
        timeProvider.currentZoned = ZonedDateTime.of(dueDate, LocalTime.of(13, 59), zone)
        assertTrue(completeTask(tBefore))
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(tBefore)?.status)

        // 14:00 exact -> now >= deadline => LATE
        timeProvider.currentZoned = ZonedDateTime.of(dueDate, LocalTime.of(14, 0), zone)
        assertTrue(completeTask(tAt))
        assertEquals(OccurrenceStatus.COMPLETED_LATE, taskRepository.getOccurrenceById(tAt)?.status)

        // 14:01 -> after deadline => LATE
        timeProvider.currentZoned = ZonedDateTime.of(dueDate, LocalTime.of(14, 1), zone)
        assertTrue(completeTask(tAfter))
        assertEquals(OccurrenceStatus.COMPLETED_LATE, taskRepository.getOccurrenceById(tAfter)?.status)

        // All-day task at 23:59 same day => ON_TIME
        timeProvider.currentZoned = ZonedDateTime.of(dueDate, LocalTime.of(23, 59), zone)
        assertTrue(completeTask(tAllDay))
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(tAllDay)?.status)

        // Undo restores exact PENDING & clears completedAtEpochMs
        assertTrue(undoCompletion(tAt))
        val undoneAt = taskRepository.getOccurrenceById(tAt)!!
        assertEquals(OccurrenceStatus.PENDING, undoneAt.status)
        assertFalse(undoneAt.wasEverOverdue)
        assertNull(undoneAt.completedAtEpochMs)
    }

    @Test
    fun `rescheduling missed task judges completion against revised deadline and preserves historical events`() = runTest {
        val dec9 = LocalDate.of(2026, 12, 9)
        timeProvider.currentZoned = ZonedDateTime.of(dec9, LocalTime.of(9, 0), zone)
        val id = (createTask(
            CreateTaskInput(
                title = "Missed then Rescheduled",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec9,
                dueTimeLocal = LocalTime.of(17, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success).occurrenceId

        // Simulate task marked MISSED on Dec 10 morning
        val existing = taskRepository.getOccurrenceById(id)!!
        taskRepository.updateOccurrenceWithEvent(
            occurrence = existing.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
            reminder = null,
            event = com.daymark.app.domain.model.TaskEvent(
                id = "evt-miss",
                occurrenceId = id,
                eventType = TaskEventType.MARKED_MISSED,
                localDateKey = LocalDate.of(2026, 12, 10),
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
            ),
        )

        // Reschedule to Dec 11 at 17:00
        timeProvider.currentZoned = ZonedDateTime.of(LocalDate.of(2026, 12, 10), LocalTime.of(10, 0), zone)
        assertTrue(rescheduleTask(id, LocalDate.of(2026, 12, 11), LocalTime.of(17, 0)))

        // Complete on Dec 11 at 16:00 (before revised deadline) => COMPLETED_ON_TIME
        timeProvider.currentZoned = ZonedDateTime.of(LocalDate.of(2026, 12, 11), LocalTime.of(16, 0), zone)
        assertTrue(completeTask(id))
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(id)?.status)

        // Undo reverts back to PENDING (pre-completion state after reschedule), NOT erasing prior MISSED/RESCHEDULED events
        assertTrue(undoCompletion(id))
        assertEquals(OccurrenceStatus.PENDING, taskRepository.getOccurrenceById(id)?.status)

        val events = analyticsRepository.getEventsForOccurrence(id)
        assertTrue(events.any { it.eventType == TaskEventType.MARKED_MISSED })
        assertTrue(events.any { it.eventType == TaskEventType.RESCHEDULED })
        assertTrue(events.any { it.eventType == TaskEventType.COMPLETED_ON_TIME })
        assertTrue(events.any { it.eventType == TaskEventType.UNDONE })
    }

    @Test
    fun `edit archive restore and permanent delete work end-to-end`() = runTest {
        val id = (createTask(
            CreateTaskInput(
                title = "Initial",
                priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
            ),
        ) as CreateTaskResult.Success).occurrenceId

        val updateRes = updateTask(
            UpdateTaskInput(
                occurrenceId = id,
                title = "Updated Title",
                description = "Updated Desc",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 12),
                startTimeLocal = LocalTime.of(10, 0),
                endTimeLocal = LocalTime.of(11, 0),
                dueTimeLocal = LocalTime.of(11, 0),
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.THIRTY_MINUTES,
            ),
        )
        assertEquals(UpdateTaskResult.Success, updateRes)
        assertEquals("Updated Title", taskRepository.getOccurrenceById(id)?.title)

        // Archive -> Restore preserves events
        assertTrue(archiveTask(id))
        assertEquals(1, taskRepository.observeArchivedOccurrences().first().size)
        assertTrue(restoreTask(id))
        assertEquals(0, taskRepository.observeArchivedOccurrences().first().size)
        assertEquals(OccurrenceStatus.PENDING, taskRepository.getOccurrenceById(id)?.status)
        assertEquals(4, analyticsRepository.getEventsForOccurrence(id).size)

        // Permanent delete removes occurrence and cascades events/reminders
        deleteTask(id)
        assertNull(taskRepository.getOccurrenceById(id))
        assertTrue(analyticsRepository.getEventsForOccurrence(id).isEmpty())
    }
}
