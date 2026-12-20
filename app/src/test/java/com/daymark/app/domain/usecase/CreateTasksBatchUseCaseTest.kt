package com.daymark.app.domain.usecase

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.PreferencesRepositoryImpl
import com.daymark.app.data.repository.ReminderRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEvent
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.repository.TaskRepository
import com.daymark.app.presentation.screens.addtask.BulkTaskParser
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CreateTasksBatchUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 20, 9, 0, 0, 0, ZoneId.of("UTC")),
    )

    private lateinit var db: DaymarkDatabase
    private lateinit var dsScope: CoroutineScope
    private lateinit var taskRepo: TaskRepositoryImpl
    private lateinit var prefsRepo: PreferencesRepositoryImpl
    private lateinit var reminderRepo: ReminderRepositoryImpl
    private lateinit var analyticsRepo: AnalyticsRepositoryImpl
    private lateinit var recurrenceEngine: RecurrenceEngine
    private lateinit var reconcileStrict: ReconcileStrictTrackingUseCase
    private lateinit var fakeScheduler: FakeReminderPlatformScheduler

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val ds = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "bulk_test.preferences_pb")
        }
        taskRepo = TaskRepositoryImpl(
            db, db.taskOccurrenceDao(), db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskEventDao(), db.reminderDao(),
        )
        prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
        reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
        recurrenceEngine = RecurrenceEngine(timeProvider)
        val classEngine = TaskClassificationEngine(timeProvider)
        reconcileStrict = ReconcileStrictTrackingUseCase(
            taskRepo, analyticsRepo, TrackingEngine(classEngine, timeProvider), timeProvider,
        )
        fakeScheduler = FakeReminderPlatformScheduler()
    }

    @After
    fun tearDown() = runTest {
        db.close()
        dsScope.coroutineContext.job.cancelAndJoin()
    }

    @Test
    fun `parser skips blank lines extracts optional description and preserves duplicate titles`() {
        val parsed = BulkTaskParser.parseLines(
            """
            
            Review notes | Chapter 4
               
            Review notes
            Buy groceries | Milk and bread
            """.trimIndent()
        )
        assertEquals(3, parsed.size)
        assertEquals("Review notes", parsed[0].title)
        assertEquals("Chapter 4", parsed[0].description)
        assertEquals("Review notes", parsed[1].title)
        assertEquals("", parsed[1].description)
        assertEquals("Buy groceries", parsed[2].title)
        assertEquals("Milk and bread", parsed[2].description)
    }

    @Test
    fun `empty batch and invalid entries fail validation with zero tasks created`() = runTest {
        val useCase = buildUseCase(fakeScheduler)
        assertTrue(useCase(emptyList()) is CreateTasksBatchResult.ValidationError)

        val invalidResult = useCase(
            listOf(
                input("Valid Task"),
                input("   "),
                input(
                    "Bad Time Range",
                    startTime = LocalTime.of(14, 0),
                    endTime = LocalTime.of(12, 0),
                ),
            )
        )
        assertTrue(invalidResult is CreateTasksBatchResult.ValidationError)
        val err = invalidResult as CreateTasksBatchResult.ValidationError
        assertTrue(err.itemErrors.containsKey(1))
        assertTrue(err.itemErrors.containsKey(2))
        assertTrue(taskRepo.getAllOccurrencesIncludingArchived().isEmpty())
    }

    @Test
    fun `large batch with duplicate titles persists atomically`() = runTest {
        val useCase = buildUseCase(fakeScheduler)
        val batch = (1..50).map { idx ->
            input(title = if (idx <= 3) "Duplicate Task" else "Task $idx")
        }
        val result = useCase(batch) as CreateTasksBatchResult.Success
        assertEquals(50, result.createdCount)
        assertEquals(50, taskRepo.getAllOccurrencesIncludingArchived().size)
    }

    @Test
    fun `batch exceeding 50 tasks fails validation without truncating or persisting`() = runTest {
        val useCase = buildUseCase(fakeScheduler)
        val oversized = (1..51).map { idx -> input(title = "Task $idx") }
        val result = useCase(oversized)
        assertTrue(result is CreateTasksBatchResult.ValidationError)
        assertTrue((result as CreateTasksBatchResult.ValidationError).message.contains("50"))
        assertEquals(0, taskRepo.getAllOccurrencesIncludingArchived().size)
    }

    @Test
    fun `transaction failure mid-batch rolls back ALL tasks completely`() = runTest {
        var insertCount = 0
        val failingRepo = object : TaskRepository by taskRepo {
            override suspend fun createOneTimeTask(
                occurrence: TaskOccurrence,
                reminder: Reminder?,
                initialEvent: TaskEvent,
            ) {
                insertCount++
                if (insertCount == 3) {
                    throw IllegalStateException("Simulated DB write failure on item 3")
                }
                taskRepo.createOneTimeTask(occurrence, reminder, initialEvent)
            }

            override suspend fun <T> runInTransaction(block: suspend () -> T): T =
                db.withTransaction { block() }
        }
        val reconcileReminders = ReconcileRemindersUseCase(
            failingRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), fakeScheduler, FakeTaskNotificationPresenter(), timeProvider,
        )
        val useCase = CreateTasksBatchUseCase(
            failingRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider,
        )

        val result = useCase(listOf(input("Task 1"), input("Task 2"), input("Task 3")))
        assertTrue(result is CreateTasksBatchResult.TransactionFailure)
        assertEquals("Rollback must leave 0 tasks in DB", 0, taskRepo.getAllOccurrencesIncludingArchived().size)
    }

    @Test
    fun `independent recurring tasks get distinct seriesId and rootSeriesId lineage`() = runTest {
        val useCase = buildUseCase(fakeScheduler)
        val result = useCase(
            listOf(
                input("Daily Standup", frequency = RecurrenceFrequency.DAILY),
                input("Daily Journal", frequency = RecurrenceFrequency.DAILY),
            )
        ) as CreateTasksBatchResult.Success

        assertEquals(2, result.createdCount)
        assertEquals(2, result.createdSeriesIds.size)
        val seriesA = result.createdSeriesIds[0]
        val seriesB = result.createdSeriesIds[1]
        assertNotEquals(seriesA, seriesB)

        val all = taskRepo.getAllOccurrencesIncludingArchived()
        val occA = all.filter { it.seriesId == seriesA }
        val occB = all.filter { it.seriesId == seriesB }
        assertTrue(occA.isNotEmpty() && occB.isNotEmpty())
        assertTrue(occA.all { it.rootSeriesId == seriesA })
        assertTrue(occB.all { it.rootSeriesId == seriesB })

        // Deleting one occurrence/series does not remove the other
        taskRepo.deleteOccurrencePermanently(occA.first().id)
        assertEquals(occB.size, taskRepo.getAllOccurrencesIncludingArchived().count { it.seriesId == seriesB })
    }

    @Test
    fun `reminder scheduling failure after commit keeps tasks and reports failedReminderCount honestly`() = runTest {
        val failingScheduler = FakeReminderPlatformScheduler().apply {
            hasPostNotificationsPermission = false
        }
        val useCase = buildUseCase(failingScheduler)
        val result = useCase(
            listOf(
                input(
                    "Reminded Task 1",
                    dueTime = LocalTime.of(15, 0),
                    reminderEnabled = true,
                    reminderLead = ReminderLeadTime.FIFTEEN_MINUTES,
                ),
                input(
                    "Reminded Task 2",
                    dueTime = LocalTime.of(16, 0),
                    reminderEnabled = true,
                    reminderLead = ReminderLeadTime.FIFTEEN_MINUTES,
                ),
            )
        ) as CreateTasksBatchResult.Success

        assertEquals(2, result.createdCount)
        assertEquals(0, result.scheduledReminderCount)
        assertEquals(2, result.failedReminderCount)
        assertEquals(2, taskRepo.getAllOccurrencesIncludingArchived().size)
        val details = taskRepo.getOccurrenceDetails(result.createdOccurrenceIds.first())
        assertEquals(ReminderScheduleState.PERMISSION_BLOCKED, details?.reminder?.scheduleState)
    }

    private fun buildUseCase(scheduler: ReminderPlatformScheduler): CreateTasksBatchUseCase {
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), scheduler, FakeTaskNotificationPresenter(), timeProvider,
        )
        return CreateTasksBatchUseCase(
            taskRepo, recurrenceEngine, reconcileReminders, reconcileStrict, timeProvider,
        )
    }

    private fun input(
        title: String,
        priority: EisenhowerPriority = EisenhowerPriority.IMPORTANT_URGENT,
        dueDate: LocalDate = LocalDate.of(2026, 12, 20),
        startTime: LocalTime? = null,
        endTime: LocalTime? = null,
        dueTime: LocalTime? = null,
        frequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
        reminderEnabled: Boolean = false,
        reminderLead: ReminderLeadTime = ReminderLeadTime.NONE,
    ): CreateTaskInput = CreateTaskInput(
        title = title,
        priority = priority,
        dueDateLocal = dueDate,
        startTimeLocal = startTime,
        endTimeLocal = endTime,
        dueTimeLocal = dueTime,
        recurrenceFrequency = frequency,
        reminderEnabled = reminderEnabled,
        reminderLeadTime = reminderLead,
    )
}
