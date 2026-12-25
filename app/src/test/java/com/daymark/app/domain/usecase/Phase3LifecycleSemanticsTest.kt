package com.daymark.app.domain.usecase

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.DeadlineCountdown
import com.daymark.app.domain.engine.DeadlineCountdownFormatter
import com.daymark.app.domain.engine.ProgressEngine
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.TaskSection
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3LifecycleSemanticsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val utc = ZoneId.of("UTC")
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 21, 6, 30, 0, 0, utc),
    )

    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var analyticsRepository: AnalyticsRepositoryImpl
    private lateinit var classificationEngine: TaskClassificationEngine
    private lateinit var countdownFormatter: DeadlineCountdownFormatter
    private lateinit var trackingEngine: TrackingEngine
    private lateinit var progressEngine: ProgressEngine
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var undoCompletion: UndoCompletionUseCase
    private lateinit var reconcileStrictTracking: ReconcileStrictTrackingUseCase

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "phase3_lifecycle.preferences_pb")
        }
        taskRepository = TaskRepositoryImpl(
            db,
            db.taskOccurrenceDao(),
            db.taskSeriesDao(),
            db.recurrenceRuleDao(),
            db.taskEventDao(),
            db.reminderDao(),
        )
        analyticsRepository = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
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

        classificationEngine = TaskClassificationEngine(timeProvider)
        countdownFormatter = DeadlineCountdownFormatter(classificationEngine)
        trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        progressEngine = ProgressEngine(trackingEngine, timeProvider)
        val recurrenceEngine = RecurrenceEngine(timeProvider)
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
        reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        completeTask = CompleteTaskUseCase(taskRepository, classificationEngine, generateHorizon, reconcileReminders, reconcileStrictTracking, timeProvider)
        undoCompletion = UndoCompletionUseCase(taskRepository, analyticsRepository, reconcileReminders, reconcileStrictTracking, timeProvider, classificationEngine)
    }

    @After
    fun tearDown() = runBlocking {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
        Dispatchers.resetMain()
    }

    @Test
    fun `block end triggers Late within Today and midnight triggers Overdue and restore recalculates by current time`() = runBlocking {
        val dec21 = LocalDate.of(2026, 12, 21)
        val created = createTask(
            CreateTaskInput(
                title = "Morning Deep Work",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec21,
                startTimeLocal = LocalTime.of(6, 0),
                endTimeLocal = LocalTime.of(7, 0),
            ),
        ) as CreateTaskResult.Success

        // 07:01 -> Late, still in Today's Tasks, NOT Overdue
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(7, 1), utc)
        assertEquals(0, reconcileStrictTracking())
        var occ = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.PENDING, occ.status)
        assertEquals(TaskSection.TODAY, classificationEngine.classifyOccurrence(occ, timeProvider.nowZoned()))
        assertTrue(classificationEngine.isLate(occ, timeProvider.nowZoned()))
        assertEquals(DeadlineCountdown.Late("Late by 1m"), countdownFormatter.formatForOccurrence(occ, timeProvider.nowZoned()))

        // 22:00 same day -> still Late/Pending Today, complete records COMPLETED_LATE without marking wasEverOverdue
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(22, 0), utc)
        assertTrue(completeTask(created.occurrenceId))
        occ = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.COMPLETED_LATE, occ.status)
        assertFalse(occ.wasEverOverdue)

        // Undo at 22:15 same day -> restores PENDING (Late in Today)
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(22, 15), utc)
        assertTrue(undoCompletion(created.occurrenceId))
        occ = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.PENDING, occ.status)
        assertTrue(classificationEngine.isLate(occ, timeProvider.nowZoned()))

        // Complete again at 22:20, then cross midnight to Dec 22 08:00 and Undo -> restores directly as MISSED (Overdue)!
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(22, 20), utc)
        assertTrue(completeTask(created.occurrenceId))
        timeProvider.currentZoned = ZonedDateTime.of(dec21.plusDays(1), LocalTime.of(8, 0), utc)
        assertTrue(undoCompletion(created.occurrenceId))
        occ = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.MISSED, occ.status)
        assertTrue(occ.wasEverOverdue)
        assertEquals(TaskSection.OVERDUE, classificationEngine.classifyOccurrence(occ, timeProvider.nowZoned()))

        // Completing an Overdue task preserves historical wasEverOverdue = true
        assertTrue(completeTask(created.occurrenceId))
        occ = taskRepository.getOccurrenceById(created.occurrenceId)!!
        assertEquals(OccurrenceStatus.COMPLETED_LATE, occ.status)
        assertTrue(occ.wasEverOverdue)
    }

    @Test
    fun `premature v250 same-day MISSED occurrence is safely healed while preserving TaskEvent history and genuine overdue`() = runBlocking {
        val dec21 = LocalDate.of(2026, 12, 21)
        val dec20 = LocalDate.of(2026, 12, 20)
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(15, 0), utc)

        val todayRes = createTask(
            CreateTaskInput(
                title = "Premature Today Missed",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec21,
                dueTimeLocal = LocalTime.of(11, 0),
            ),
        ) as CreateTaskResult.Success

        val yestRes = createTask(
            CreateTaskInput(
                title = "Genuine Yesterday Missed",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec20,
                dueTimeLocal = LocalTime.of(11, 0),
            ),
        ) as CreateTaskResult.Success

        // Simulate legacy v2.5.0 pre-midnight MISSED state on both rows
        val todayOcc = taskRepository.getOccurrenceById(todayRes.occurrenceId)!!
        val yestOcc = taskRepository.getOccurrenceById(yestRes.occurrenceId)!!
        taskRepository.updateOccurrenceWithEvent(
            occurrence = todayOcc.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
            reminder = null,
            event = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = todayOcc.id,
                eventType = TaskEventType.MARKED_MISSED,
                newStateJson = "2026-12-21|11:00",
                localDateKey = dec21,
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
            ),
        )
        taskRepository.updateOccurrenceWithEvent(
            occurrence = yestOcc.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
            reminder = null,
            event = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = yestOcc.id,
                eventType = TaskEventType.MARKED_MISSED,
                newStateJson = "2026-12-20|11:00",
                localDateKey = dec21,
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
            ),
        )

        reconcileStrictTracking()
        // Repeated reconciliation must not append another RESTORED event
        reconcileStrictTracking()

        val healedToday = taskRepository.getOccurrenceById(todayRes.occurrenceId)!!
        val preservedYest = taskRepository.getOccurrenceById(yestRes.occurrenceId)!!
        assertEquals(OccurrenceStatus.PENDING, healedToday.status)
        assertTrue(healedToday.wasEverOverdue)
        assertEquals(TaskSection.TODAY, classificationEngine.classifyOccurrence(healedToday, timeProvider.nowZoned()))
        assertTrue(classificationEngine.isLate(healedToday, timeProvider.nowZoned()))
        assertEquals(OccurrenceStatus.MISSED, preservedYest.status)
        assertEquals(TaskSection.OVERDUE, classificationEngine.classifyOccurrence(preservedYest, timeProvider.nowZoned()))

        val todayEvents = analyticsRepository.getEventsForOccurrence(todayRes.occurrenceId)
        assertEquals(1, todayEvents.count { it.eventType == TaskEventType.MARKED_MISSED })
        assertEquals(1, todayEvents.count { it.eventType == TaskEventType.RESTORED })
    }

    @Test
    fun `ambiguous missing-event mismatched-date and future-dated MISSED occurrences are preserved unchanged`() = runBlocking {
        val dec21 = LocalDate.of(2026, 12, 21)
        val dec20 = LocalDate.of(2026, 12, 20)
        val dec22 = LocalDate.of(2026, 12, 22)
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(15, 0), utc)

        // 1. Same-day MISSED without any MARKED_MISSED event
        val noEventRes = createTask(
            CreateTaskInput(
                title = "No Missed Event",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec21,
                dueTimeLocal = LocalTime.of(10, 0),
            ),
        ) as CreateTaskResult.Success
        val noEventOcc = taskRepository.getOccurrenceById(noEventRes.occurrenceId)!!
        taskRepository.updateOccurrenceWithEvent(
            occurrence = noEventOcc.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
            reminder = null,
            event = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = noEventOcc.id,
                eventType = TaskEventType.EDITED,
                localDateKey = dec21,
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
            ),
        )

        // 2. Same-day MISSED with mismatched MARKED_MISSED localDateKey (dec20 != dec21)
        val mismatchRes = createTask(
            CreateTaskInput(
                title = "Mismatched Event Date",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec21,
                dueTimeLocal = LocalTime.of(10, 0),
            ),
        ) as CreateTaskResult.Success
        val mismatchOcc = taskRepository.getOccurrenceById(mismatchRes.occurrenceId)!!
        taskRepository.updateOccurrenceWithEvent(
            occurrence = mismatchOcc.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
            reminder = null,
            event = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = mismatchOcc.id,
                eventType = TaskEventType.MARKED_MISSED,
                newStateJson = "2026-12-20|10:00",
                localDateKey = dec20,
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
            ),
        )

        // 3. Future-dated MISSED (dueDateLocal = dec22) with MARKED_MISSED
        val futureRes = createTask(
            CreateTaskInput(
                title = "Future Dated Missed",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec22,
                dueTimeLocal = LocalTime.of(10, 0),
            ),
        ) as CreateTaskResult.Success
        val futureOcc = taskRepository.getOccurrenceById(futureRes.occurrenceId)!!
        taskRepository.updateOccurrenceWithEvent(
            occurrence = futureOcc.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
            reminder = null,
            event = TaskEvent(
                id = UUID.randomUUID().toString(),
                occurrenceId = futureOcc.id,
                eventType = TaskEventType.MARKED_MISSED,
                newStateJson = "2026-12-22|10:00",
                localDateKey = dec22,
                occurredAtEpochMs = timeProvider.nowInstantEpochMs(),
            ),
        )

        reconcileStrictTracking()

        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(noEventRes.occurrenceId)?.status)
        assertEquals(0, analyticsRepository.getEventsForOccurrence(noEventRes.occurrenceId).count { it.eventType == TaskEventType.RESTORED })

        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(mismatchRes.occurrenceId)?.status)
        assertEquals(0, analyticsRepository.getEventsForOccurrence(mismatchRes.occurrenceId).count { it.eventType == TaskEventType.RESTORED })

        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(futureRes.occurrenceId)?.status)
        assertEquals(0, analyticsRepository.getEventsForOccurrence(futureRes.occurrenceId).count { it.eventType == TaskEventType.RESTORED })
    }

    @Test
    fun `disqualifying events and equal-timestamp ambiguities preserve MISSED without healing`() = runBlocking {
        val dec21 = LocalDate.of(2026, 12, 21)
        val baseEpoch = ZonedDateTime.of(dec21, LocalTime.of(12, 0), utc).toInstant().toEpochMilli()
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(15, 0), utc)

        suspend fun createMissedWithEvents(title: String, extraEvents: List<TaskEvent>): String {
            val res = createTask(
                CreateTaskInput(
                    title = title,
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = dec21,
                    dueTimeLocal = LocalTime.of(10, 0),
                ),
            ) as CreateTaskResult.Success
            val occ = taskRepository.getOccurrenceById(res.occurrenceId)!!
            taskRepository.updateOccurrenceWithEvent(
                occurrence = occ.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
                reminder = null,
                event = TaskEvent(
                    id = UUID.randomUUID().toString(),
                    occurrenceId = occ.id,
                    eventType = TaskEventType.MARKED_MISSED,
                    newStateJson = "2026-12-21|10:00",
                    localDateKey = dec21,
                    occurredAtEpochMs = baseEpoch,
                ),
            )
            extraEvents.forEach { extra ->
                taskRepository.updateOccurrenceWithEvent(
                    occurrence = occ.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true),
                    reminder = null,
                    event = extra.copy(occurrenceId = occ.id),
                )
            }
            return occ.id
        }

        val editedAfterId = createMissedWithEvents(
            "Edited After Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.EDITED, localDateKey = dec21, occurredAtEpochMs = baseEpoch + 1_000L)),
        )
        val rescheduledAfterId = createMissedWithEvents(
            "Rescheduled After Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.RESCHEDULED, localDateKey = dec21, occurredAtEpochMs = baseEpoch + 1_000L)),
        )
        val restoredAfterId = createMissedWithEvents(
            "Restored After Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.RESTORED, localDateKey = dec21, occurredAtEpochMs = baseEpoch + 1_000L)),
        )
        val completedOnTimeAfterId = createMissedWithEvents(
            "Completed On Time After Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.COMPLETED_ON_TIME, localDateKey = dec21, occurredAtEpochMs = baseEpoch + 1_000L)),
        )
        val completedLateAfterId = createMissedWithEvents(
            "Completed Late After Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.COMPLETED_LATE, localDateKey = dec21, occurredAtEpochMs = baseEpoch + 1_000L)),
        )
        val undoneAfterId = createMissedWithEvents(
            "Undone After Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.UNDONE, localDateKey = dec21, occurredAtEpochMs = baseEpoch + 1_000L)),
        )
        val sameTsEditedId = createMissedWithEvents(
            "Same Timestamp Edited",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.EDITED, localDateKey = dec21, occurredAtEpochMs = baseEpoch)),
        )
        val sameTsRescheduledId = createMissedWithEvents(
            "Same Timestamp Rescheduled",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.RESCHEDULED, localDateKey = dec21, occurredAtEpochMs = baseEpoch)),
        )
        val sameTsRestoredId = createMissedWithEvents(
            "Same Timestamp Restored",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.RESTORED, localDateKey = dec21, occurredAtEpochMs = baseEpoch)),
        )
        val sameTsCompletedOnTimeId = createMissedWithEvents(
            "Same Timestamp Completed On Time",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.COMPLETED_ON_TIME, localDateKey = dec21, occurredAtEpochMs = baseEpoch)),
        )
        val tiedMissedId = createMissedWithEvents(
            "Tied Latest Marked Missed",
            listOf(TaskEvent(id = UUID.randomUUID().toString(), occurrenceId = "", eventType = TaskEventType.MARKED_MISSED, newStateJson = "2026-12-21|10:00", localDateKey = dec21, occurredAtEpochMs = baseEpoch)),
        )

        reconcileStrictTracking()

        listOf(
            editedAfterId to 0,
            rescheduledAfterId to 0,
            restoredAfterId to 1,
            completedOnTimeAfterId to 0,
            completedLateAfterId to 0,
            undoneAfterId to 0,
            sameTsEditedId to 0,
            sameTsRescheduledId to 0,
            sameTsRestoredId to 1,
            sameTsCompletedOnTimeId to 0,
            tiedMissedId to 0,
        ).forEach { (id, expectedPreExistingRestored) ->
            assertEquals("Expected $id to remain MISSED", OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(id)?.status)
            val events = analyticsRepository.getEventsForOccurrence(id)
            assertEquals(
                "Expected $id to have no healing RESTORED event",
                0,
                events.count {
                    it.eventType == TaskEventType.RESTORED && it.previousStateJson == "MISSED|PREMATURE_SAME_DAY"
                },
            )
            assertEquals(
                "Expected $id total RESTORED count unchanged",
                expectedPreExistingRestored,
                events.count { it.eventType == TaskEventType.RESTORED },
            )
        }
    }

    @Test
    fun `daily pending summary classifies today pending and late tasks separately from overdue and recurring`() = runBlocking {
        val dec21 = LocalDate.of(2026, 12, 21)
        timeProvider.currentZoned = ZonedDateTime.of(dec21, LocalTime.of(10, 0), utc)

        createTask(
            CreateTaskInput(
                title = "Daily Habit",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec21,
                startTimeLocal = LocalTime.of(7, 0),
                endTimeLocal = LocalTime.of(8, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        )
        createTask(
            CreateTaskInput(
                title = "Prior Day Overdue",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec21.minusDays(1),
                dueTimeLocal = LocalTime.of(18, 0),
            ),
        )

        val active = taskRepository.observeActiveOccurrences().first()
        val classified = classificationEngine.classifyAll(active, timeProvider.nowZoned())
        assertEquals(1, classified.today.size)
        assertEquals("Daily Habit", classified.today.first().title)
        assertTrue(classificationEngine.isLate(classified.today.first(), timeProvider.nowZoned()))
        assertEquals(1, classified.overdue.size)
        assertEquals(14, classified.upcoming.size)
        assertEquals(1, classified.scheduledTodayCount)
    }
}
