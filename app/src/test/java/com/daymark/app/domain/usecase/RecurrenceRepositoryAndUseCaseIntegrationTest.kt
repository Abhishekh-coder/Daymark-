package com.daymark.app.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.repository.AnalyticsRepositoryImpl
import com.daymark.app.data.repository.RecurrenceRepositoryImpl
import com.daymark.app.data.repository.TaskRepositoryImpl
import com.daymark.app.domain.engine.RecurrenceEngine
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.RecurringEditScope
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.repository.RecurrenceRepository
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecurrenceRepositoryAndUseCaseIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val utc = ZoneId.of("UTC")
    private lateinit var db: DaymarkDatabase
    private lateinit var timeProvider: FakeDaymarkTimeProvider
    private lateinit var taskRepository: TaskRepositoryImpl
    private lateinit var recurrenceRepository: RecurrenceRepositoryImpl
    private lateinit var analyticsRepository: AnalyticsRepositoryImpl
    private lateinit var recurrenceEngine: RecurrenceEngine
    private lateinit var classificationEngine: TaskClassificationEngine
    private lateinit var generateHorizon: GenerateHorizonOccurrencesUseCase
    private lateinit var createTask: CreateTaskUseCase
    private lateinit var completeTask: CompleteTaskUseCase
    private lateinit var rescheduleTask: RescheduleTaskUseCase
    private lateinit var updateTask: UpdateTaskUseCase
    private lateinit var archiveTask: ArchiveTaskUseCase
    private lateinit var deleteTask: DeleteTaskUseCase
    private lateinit var editRecurringSeries: EditRecurringSeriesUseCase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DaymarkDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        initStack(db, ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun initStack(database: DaymarkDatabase, initialZoned: ZonedDateTime) {
        timeProvider = FakeDaymarkTimeProvider(initialZoned)
        taskRepository = TaskRepositoryImpl(
            database,
            database.taskOccurrenceDao(),
            database.taskSeriesDao(),
            database.recurrenceRuleDao(),
            database.taskEventDao(),
            database.reminderDao(),
        )
        recurrenceRepository = RecurrenceRepositoryImpl(
            database,
            database.taskSeriesDao(),
            database.recurrenceRuleDao(),
            database.taskOccurrenceDao(),
            database.reminderDao(),
            database.taskEventDao(),
        )
        analyticsRepository = AnalyticsRepositoryImpl(database, database.taskEventDao(), database.dailySnapshotDao())
        val reminderRepository = com.daymark.app.data.repository.ReminderRepositoryImpl(database.reminderDao())
        val fakePrefsRepo = object : com.daymark.app.domain.repository.PreferencesRepository {
            private val flow = kotlinx.coroutines.flow.MutableStateFlow(com.daymark.app.domain.model.UserPreferences())
            override fun observePreferences(): kotlinx.coroutines.flow.Flow<com.daymark.app.domain.model.UserPreferences> = flow
            override suspend fun setThemeMode(mode: com.daymark.app.domain.model.ThemeMode) = Unit
            override suspend fun setHapticsEnabled(enabled: Boolean) = Unit
            override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
            override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) = Unit
            override suspend fun setDailyOverdueSummaryTime(time: LocalTime) = Unit
            override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) = Unit
            override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) = Unit
            override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) = Unit
            override suspend fun setCloudSyncEnabled(enabled: Boolean) = Unit
            override suspend fun replacePreferences(preferences: com.daymark.app.domain.model.UserPreferences) { flow.value = preferences }
        }
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepository,
            reminderRepository = reminderRepository,
            preferencesRepository = fakePrefsRepo,
            triggerCalculator = com.daymark.app.domain.engine.ReminderTriggerCalculator(timeProvider),
            platformScheduler = com.daymark.app.testutil.FakeReminderPlatformScheduler(),
            notificationPresenter = com.daymark.app.testutil.FakeTaskNotificationPresenter(),
            timeProvider = timeProvider,
        )
        recurrenceEngine = RecurrenceEngine(timeProvider)
        classificationEngine = TaskClassificationEngine(timeProvider)
        val trackingEngine = com.daymark.app.domain.engine.TrackingEngine(classificationEngine, timeProvider)
        val reconcileStrictTracking = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepository,
            analyticsRepository = analyticsRepository,
            trackingEngine = trackingEngine,
            timeProvider = timeProvider,
        )
        generateHorizon = GenerateHorizonOccurrencesUseCase(recurrenceRepository, recurrenceEngine, timeProvider)
        createTask = CreateTaskUseCase(taskRepository, recurrenceEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        completeTask = CompleteTaskUseCase(taskRepository, classificationEngine, generateHorizon, reconcileReminders, reconcileStrictTracking, timeProvider)
        rescheduleTask = RescheduleTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        updateTask = UpdateTaskUseCase(taskRepository, classificationEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        archiveTask = ArchiveTaskUseCase(taskRepository, analyticsRepository, classificationEngine, trackingEngine, reconcileReminders, reconcileStrictTracking, timeProvider)
        deleteTask = DeleteTaskUseCase(taskRepository, reconcileReminders, reconcileStrictTracking)
        editRecurringSeries = EditRecurringSeriesUseCase(
            taskRepository,
            recurrenceRepository,
            reminderRepository,
            recurrenceEngine,
            updateTask,
            reconcileReminders,
            reconcileStrictTracking,
            timeProvider,
        )
    }

    @Test
    fun `idempotency completing missing and rescheduling one occurrence do not break or duplicate series`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val created = createTask(
            CreateTaskInput(
                title = "Current Affairs",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(7, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val seriesId = created.seriesId!!

        // 14-day rolling horizon => 15 occurrences (Dec 10..Dec 24)
        val initialOccurrences = recurrenceRepository.getOccurrencesForSeries(seriesId)
        assertEquals(15, initialOccurrences.size)

        // Running generation repeatedly inserts 0 duplicates
        repeat(4) {
            assertEquals(0, generateHorizon())
        }
        assertEquals(15, recurrenceRepository.getOccurrencesForSeries(seriesId).size)

        // Complete Dec 10 -> series stays active & Dec 11 remains PENDING
        val dec10Occ = initialOccurrences.first { it.occurrenceDateLocal == dec10 }
        assertTrue(completeTask(dec10Occ.id))
        val seriesWithRule = recurrenceRepository.getSeriesWithRule(seriesId)!!
        assertTrue(seriesWithRule.series.isActive)
        assertTrue(seriesWithRule.rule.isEnabled)

        // Advance to Dec 12 without completing Dec 11 (missed) -> Dec 11 becomes overdue, Dec 25..26 generate cleanly
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 12, 9, 0, 0, 0, utc)
        assertEquals(2, generateHorizon()) // Dec 25 and Dec 26

        // Reschedule Dec 12 occurrence to Dec 15 -> Dec 12 slot is NOT regenerated
        val dec12Occ = recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 12) }
        assertTrue(rescheduleTask(dec12Occ.id, LocalDate.of(2026, 12, 15), LocalTime.of(10, 0)))
        assertEquals(0, generateHorizon())

        val slots = recurrenceRepository.getExistingSlotsForSeries(seriesId)
        assertEquals(17, slots.size) // Dec 10..Dec 26 unique slots
    }

    @Test
    fun `partial failure during generation does not advance generatedThrough and retry succeeds without duplicates`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val s1 = (createTask(CreateTaskInput("Series 1", priority = EisenhowerPriority.IMPORTANT_URGENT, dueDateLocal = dec10, recurrenceFrequency = RecurrenceFrequency.DAILY)) as CreateTaskResult.Success).seriesId!!
        val s2 = (createTask(CreateTaskInput("Series 2", priority = EisenhowerPriority.IMPORTANT_NOT_URGENT, dueDateLocal = dec10, recurrenceFrequency = RecurrenceFrequency.DAILY)) as CreateTaskResult.Success).seriesId!!

        // Advance clock by 2 days so Dec 25 & Dec 26 need generation
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 12, 9, 0, 0, 0, utc)

        var failSeries2Once = true
        val failingRepo = object : RecurrenceRepository by recurrenceRepository {
            override suspend fun insertGeneratedOccurrencesIfAbsent(
                seriesId: String,
                ruleId: String,
                occurrences: List<com.daymark.app.domain.model.TaskOccurrence>,
                reminders: List<com.daymark.app.domain.model.Reminder>,
                events: List<com.daymark.app.domain.model.TaskEvent>,
                generatedThroughDateLocal: LocalDate,
                updatedAtEpochMs: Long,
            ): Int {
                if (seriesId == s2 && failSeries2Once) {
                    failSeries2Once = false
                    throw IllegalStateException("Simulated transient write error on series 2")
                }
                return recurrenceRepository.insertGeneratedOccurrencesIfAbsent(
                    seriesId,
                    ruleId,
                    occurrences,
                    reminders,
                    events,
                    generatedThroughDateLocal,
                    updatedAtEpochMs,
                )
            }
        }
        val flakyUseCase = GenerateHorizonOccurrencesUseCase(failingRepo, recurrenceEngine, timeProvider)

        try {
            flakyUseCase()
        } catch (_: IllegalStateException) {
            // Expected failure on series 2
        }

        // Series 1 succeeded (Dec 26), Series 2 stayed at Dec 24
        assertEquals(LocalDate.of(2026, 12, 26), recurrenceRepository.getSeriesWithRule(s1)!!.rule.generatedThroughDateLocal)
        assertEquals(LocalDate.of(2026, 12, 24), recurrenceRepository.getSeriesWithRule(s2)!!.rule.generatedThroughDateLocal)

        // Retry succeeds cleanly: 0 duplicates on series 1, 2 new rows on series 2
        val retryInserted = flakyUseCase()
        assertEquals(2, retryInserted)
        assertEquals(LocalDate.of(2026, 12, 26), recurrenceRepository.getSeriesWithRule(s2)!!.rule.generatedThroughDateLocal)
        assertEquals(17, recurrenceRepository.getOccurrencesForSeries(s1).size)
        assertEquals(17, recurrenceRepository.getOccurrencesForSeries(s2).size)
    }

    @Test
    fun `all three recurring edit scopes isolate detach split and preserve history accurately`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val created = createTask(
            CreateTaskInput(
                title = "Standup",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(9, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val seriesId = created.seriesId!!

        // Complete Dec 10 as historical record
        val occDec10 = recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == dec10 }
        assertTrue(completeTask(occDec10.id))

        // Scope 1: THIS_OCCURRENCE on Dec 11
        val occDec11 = recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 11) }
        val res1 = editRecurringSeries(
            EditRecurringTaskInput(
                occurrenceId = occDec11.id,
                scope = RecurringEditScope.THIS_OCCURRENCE,
                title = "Special Dec 11 Standup",
                description = "Detached",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 11),
                startTimeLocal = null,
                endTimeLocal = null,
                dueTimeLocal = LocalTime.of(11, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                selectedWeekdays = emptySet(),
                dayOfMonth = null,
                isLastDayOfMonth = false,
                reminderEnabled = false,
                reminderLeadTime = ReminderLeadTime.NONE,
            ),
        )
        assertEquals(EditRecurringResult.Success, res1)
        val updatedDec11 = taskRepository.getOccurrenceById(occDec11.id)!!
        assertTrue(updatedDec11.isDetachedFromSeries)
        assertEquals("Special Dec 11 Standup", updatedDec11.title)
        assertEquals("Standup", recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 12) }.title)
        assertEquals(0, generateHorizon()) // detached slot is NOT regenerated

        // Scope 2: THIS_AND_FUTURE starting Dec 13 -> splits series into old (<= Dec 12) and new (>= Dec 13)
        val occDec13 = recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 13) }
        val res2 = editRecurringSeries(
            EditRecurringTaskInput(
                occurrenceId = occDec13.id,
                scope = RecurringEditScope.THIS_AND_FUTURE,
                title = "MWF Architecture Sync",
                description = "Split series",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 14), // Monday
                startTimeLocal = null,
                endTimeLocal = null,
                dueTimeLocal = LocalTime.of(10, 0),
                recurrenceFrequency = RecurrenceFrequency.WEEKLY,
                selectedWeekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                dayOfMonth = null,
                isLastDayOfMonth = false,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        )
        assertEquals(EditRecurringResult.Success, res2)

        val oldSeriesAfterSplit = recurrenceRepository.getSeriesWithRule(seriesId)!!
        assertEquals(LocalDate.of(2026, 12, 12), oldSeriesAfterSplit.rule.endDateLocal)
        // Old series preserved Dec 10 (completed), Dec 11 (detached), Dec 12 (pending)
        assertEquals(3, recurrenceRepository.getOccurrencesForSeries(seriesId).size)
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(occDec10.id)?.status)

        // New split series generated MWF dates from Dec 14..Dec 24
        val allActive = taskRepository.observeActiveOccurrences().first()
        val splitSeriesTasks = allActive.filter { it.title == "MWF Architecture Sync" }
        assertTrue(splitSeriesTasks.isNotEmpty())
        assertTrue(splitSeriesTasks.all { it.dueDateLocal.dayOfWeek in setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY) })

        // Scope 3: ENTIRE_SERIES on the new MWF series -> updates future pending, keeps completed history if any
        val firstMwf = splitSeriesTasks.first()
        assertTrue(completeTask(firstMwf.id)) // completed Dec 14
        val secondMwf = splitSeriesTasks.drop(1).first()
        val res3 = editRecurringSeries(
            EditRecurringTaskInput(
                occurrenceId = secondMwf.id,
                scope = RecurringEditScope.ENTIRE_SERIES,
                title = "Friday Review Only",
                description = "Updated entire series",
                priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                dueDateLocal = secondMwf.dueDateLocal,
                startTimeLocal = null,
                endTimeLocal = null,
                dueTimeLocal = LocalTime.of(15, 0),
                recurrenceFrequency = RecurrenceFrequency.WEEKLY,
                selectedWeekdays = setOf(DayOfWeek.FRIDAY),
                dayOfMonth = null,
                isLastDayOfMonth = false,
                reminderEnabled = false,
                reminderLeadTime = ReminderLeadTime.NONE,
            ),
        )
        assertEquals(EditRecurringResult.Success, res3)

        // Completed Dec 14 (Monday) stays intact in history with its original title
        val completedDec14 = taskRepository.getOccurrenceById(firstMwf.id)!!
        assertEquals("MWF Architecture Sync", completedDec14.title)
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, completedDec14.status)

        // Non-Friday pending future occurrences removed; Friday occurrences updated to "Friday Review Only"
        val newSeriesOccurrences = recurrenceRepository.getOccurrencesForSeries(firstMwf.seriesId!!)
        val pendingFuture = newSeriesOccurrences.filter { it.status == OccurrenceStatus.PENDING }
        assertTrue(pendingFuture.isNotEmpty())
        assertTrue(pendingFuture.all { it.title == "Friday Review Only" && it.dueDateLocal.dayOfWeek == DayOfWeek.FRIDAY })
    }

    @Test
    fun `file-backed database restart on later date advances horizon cleanly without duplicates`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "recur_restart.db")

        val db1 = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        initStack(db1, ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc))

        val created = createTask(
            CreateTaskInput(
                title = "Restart Daily",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val seriesId = created.seriesId!!
        assertEquals(15, recurrenceRepository.getOccurrencesForSeries(seriesId).size)
        db1.close()

        // Reopen on Dec 15 (5 days later)
        val db2 = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        initStack(db2, ZonedDateTime.of(2026, 12, 15, 8, 0, 0, 0, utc))

        val insertedOnRestart = generateHorizon()
        assertEquals(5, insertedOnRestart) // Dec 25..Dec 29
        assertEquals(20, recurrenceRepository.getOccurrencesForSeries(seriesId).size) // Dec 10..Dec 29
        assertEquals(0, generateHorizon()) // idempotent
        db2.close()
    }

    @Test
    fun `THIS_AND_FUTURE split preserves completed missed archived and detached occurrences at boundary without duplicates`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val created = createTask(
            CreateTaskInput(
                title = "Daily Routine",
                description = "Original",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(8, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val oldSeriesId = created.seriesId!!
        val byDate = recurrenceRepository.getOccurrencesForSeries(oldSeriesId).associateBy { it.occurrenceDateLocal!! }

        // Completed before boundary (Dec 10) and at/after boundary (Dec 14)
        assertTrue(completeTask(byDate.getValue(dec10).id))
        assertTrue(completeTask(byDate.getValue(LocalDate.of(2026, 12, 14)).id))

        // Missed occurrence at Dec 15
        val dec15 = byDate.getValue(LocalDate.of(2026, 12, 15))
        taskRepository.updateOccurrenceWithEvent(
            occurrence = dec15.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true, updatedAtEpochMs = 2000L),
            reminder = null,
            event = com.daymark.app.domain.model.TaskEvent(
                id = "ev-missed-15",
                occurrenceId = dec15.id,
                seriesId = oldSeriesId,
                eventType = TaskEventType.MARKED_MISSED,
                previousStateJson = OccurrenceStatus.PENDING.name,
                newStateJson = OccurrenceStatus.MISSED.name,
                localDateKey = LocalDate.of(2026, 12, 15),
                occurredAtEpochMs = 2000L,
            ),
        )

        // Archived occurrence at Dec 16
        assertTrue(archiveTask(byDate.getValue(LocalDate.of(2026, 12, 16)).id))

        // Detached occurrence at Dec 17
        val dec17 = byDate.getValue(LocalDate.of(2026, 12, 17))
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec17.id,
                    scope = RecurringEditScope.THIS_OCCURRENCE,
                    title = "Detached Dec 17",
                    description = "Keep detached",
                    priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 17),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = LocalTime.of(12, 0),
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )

        // Split THIS_AND_FUTURE at pending Dec 13
        val dec13 = byDate.getValue(LocalDate.of(2026, 12, 13))
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec13.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "Phase Two Routine",
                    description = "Updated future",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 13),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = LocalTime.of(9, 30),
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = true,
                    reminderLeadTime = ReminderLeadTime.THIRTY_MINUTES,
                ),
            ),
        )

        // Verify rule boundaries
        val oldSeriesWithRule = recurrenceRepository.getSeriesWithRule(oldSeriesId)!!
        assertEquals(dec10, oldSeriesWithRule.rule.startDateLocal)
        assertEquals(LocalDate.of(2026, 12, 12), oldSeriesWithRule.rule.endDateLocal)

        val newSeriesWithRule = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.id != oldSeriesId }
        val newSeriesId = newSeriesWithRule.series.id
        assertEquals(LocalDate.of(2026, 12, 13), newSeriesWithRule.rule.startDateLocal)
        assertEquals(null, newSeriesWithRule.rule.endDateLocal)

        // Earlier occurrences remain associated with old series, plus preserved boundary items
        val oldSeriesDates = recurrenceRepository.getOccurrencesForSeries(oldSeriesId).map { it.occurrenceDateLocal!! }.toSet()
        assertEquals(
            setOf(
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 12),
                LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 15),
                LocalDate.of(2026, 12, 16),
                LocalDate.of(2026, 12, 17),
            ),
            oldSeriesDates,
        )
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(byDate.getValue(LocalDate.of(2026, 12, 14)).id)!!.status)
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(dec15.id)!!.status)
        assertTrue(taskRepository.getOccurrenceById(byDate.getValue(LocalDate.of(2026, 12, 16)).id)!!.isArchived)
        assertEquals("Detached Dec 17", taskRepository.getOccurrenceById(dec17.id)!!.title)

        // Future unpreserved occurrences belong exclusively to new series; zero duplicate on split date or preserved slots
        val newSeriesOccs = recurrenceRepository.getOccurrencesForSeries(newSeriesId)
        val newDates = newSeriesOccs.map { it.occurrenceDateLocal!! }.toSet()
        assertEquals(
            setOf(LocalDate.of(2026, 12, 13)) + (18..24).map { LocalDate.of(2026, 12, it) },
            newDates,
        )
        assertEquals(1, taskRepository.observeActiveOccurrences().first().count { it.dueDateLocal == LocalDate.of(2026, 12, 13) })

        // Advancing clock into Dec 16 and re-running horizon generation does NOT backfill Dec 14..17 on new series
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, utc)
        assertEquals(6, generateHorizon()) // Dec 25..30 only
        val updatedNewDates = recurrenceRepository.getOccurrencesForSeries(newSeriesId).map { it.occurrenceDateLocal!! }.toSet()
        assertFalse(LocalDate.of(2026, 12, 14) in updatedNewDates)
        assertFalse(LocalDate.of(2026, 12, 15) in updatedNewDates)
        assertFalse(LocalDate.of(2026, 12, 16) in updatedNewDates)
        assertFalse(LocalDate.of(2026, 12, 17) in updatedNewDates)
    }

    @Test
    fun `THIS_AND_FUTURE when selected occurrence is already completed or missed preserves it and starts new series next day`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val created1 = createTask(
            CreateTaskInput(
                title = "Completed Split Check",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec10,
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val series1Id = created1.seriesId!!
        val dec13Completed = recurrenceRepository.getOccurrencesForSeries(series1Id).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 13) }
        assertTrue(completeTask(dec13Completed.id))

        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec13Completed.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "After Completed",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 13),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )

        val old1Rule = recurrenceRepository.getSeriesWithRule(series1Id)!!.rule
        assertEquals(LocalDate.of(2026, 12, 13), old1Rule.endDateLocal)
        assertEquals(OccurrenceStatus.COMPLETED_ON_TIME, taskRepository.getOccurrenceById(dec13Completed.id)!!.status)
        val new1Series = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.title == "After Completed" }
        assertEquals(LocalDate.of(2026, 12, 14), new1Series.rule.startDateLocal)
        assertEquals(1, taskRepository.observeActiveOccurrences().first().count { it.dueDateLocal == LocalDate.of(2026, 12, 13) })

        // Repeat with MISSED selected occurrence on a second series
        val created2 = createTask(
            CreateTaskInput(
                title = "Missed Split Check",
                priority = EisenhowerPriority.NOT_IMPORTANT_URGENT,
                dueDateLocal = dec10,
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val series2Id = created2.seriesId!!
        val dec13Missed = recurrenceRepository.getOccurrencesForSeries(series2Id).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 13) }
        taskRepository.updateOccurrenceWithEvent(
            occurrence = dec13Missed.copy(status = OccurrenceStatus.MISSED, wasEverOverdue = true, updatedAtEpochMs = 3000L),
            reminder = null,
            event = com.daymark.app.domain.model.TaskEvent(
                id = "ev-missed-13",
                occurrenceId = dec13Missed.id,
                seriesId = series2Id,
                eventType = TaskEventType.MARKED_MISSED,
                previousStateJson = OccurrenceStatus.PENDING.name,
                newStateJson = OccurrenceStatus.MISSED.name,
                localDateKey = LocalDate.of(2026, 12, 13),
                occurredAtEpochMs = 3000L,
            ),
        )

        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec13Missed.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "After Missed",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 13),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )
        val old2Rule = recurrenceRepository.getSeriesWithRule(series2Id)!!.rule
        assertEquals(LocalDate.of(2026, 12, 13), old2Rule.endDateLocal)
        assertEquals(OccurrenceStatus.MISSED, taskRepository.getOccurrenceById(dec13Missed.id)!!.status)
        val new2Series = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.title == "After Missed" }
        assertEquals(LocalDate.of(2026, 12, 14), new2Series.rule.startDateLocal)
        assertEquals(0, recurrenceRepository.getOccurrencesForSeries(new2Series.series.id).count { it.occurrenceDateLocal == LocalDate.of(2026, 12, 13) })
    }

    @Test
    fun `detached occurrence is not regenerated modified by ENTIRE_SERIES or able to mutate parent template`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val created = createTask(
            CreateTaskInput(
                title = "Parent Template",
                description = "Parent Desc",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(9, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val seriesId = created.seriesId!!
        val dec12Occ = recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 12) }

        // Individual edit detaches Dec 12 without mutating parent template
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec12Occ.id,
                    scope = RecurringEditScope.THIS_OCCURRENCE,
                    title = "Detached Custom Title",
                    description = "Detached Only",
                    priority = EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 12),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = LocalTime.of(16, 0),
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )

        val parentAfterDetach = recurrenceRepository.getSeriesWithRule(seriesId)!!
        assertEquals("Parent Template", parentAfterDetach.series.title)
        assertEquals("Parent Desc", parentAfterDetach.series.description)
        assertEquals(EisenhowerPriority.IMPORTANT_NOT_URGENT, parentAfterDetach.series.priority)

        // Running generation on Dec 10 and after advancing clock does not regenerate Dec 12
        assertEquals(0, generateHorizon())
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 12, 8, 0, 0, 0, utc)
        assertEquals(2, generateHorizon()) // Dec 25..26 only
        assertEquals(1, recurrenceRepository.getOccurrencesForSeries(seriesId).count { it.occurrenceDateLocal == LocalDate.of(2026, 12, 12) })

        // ENTIRE_SERIES edit leaves the detached Dec 12 occurrence untouched
        val dec14Occ = recurrenceRepository.getOccurrencesForSeries(seriesId).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 14) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec14Occ.id,
                    scope = RecurringEditScope.ENTIRE_SERIES,
                    title = "Updated Parent Template",
                    description = "New Desc",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 14),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = LocalTime.of(7, 30),
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )

        val detachedAfterSeriesEdit = taskRepository.getOccurrenceById(dec12Occ.id)!!
        assertTrue(detachedAfterSeriesEdit.isDetachedFromSeries)
        assertEquals("Detached Custom Title", detachedAfterSeriesEdit.title)
        assertEquals(EisenhowerPriority.NOT_IMPORTANT_NOT_URGENT, detachedAfterSeriesEdit.priority)
        assertEquals("Updated Parent Template", taskRepository.getOccurrenceById(dec14Occ.id)!!.title)
    }

    @Test
    fun `concurrent horizon generation and atomic transaction failure prevent duplicate rows reminders or events`() = runTest {
        val dec10 = LocalDate.of(2026, 12, 10)
        val created = createTask(
            CreateTaskInput(
                title = "Concurrent Series",
                priority = EisenhowerPriority.IMPORTANT_URGENT,
                dueDateLocal = dec10,
                dueTimeLocal = LocalTime.of(8, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val seriesId = created.seriesId!!
        assertEquals(15, recurrenceRepository.getOccurrencesForSeries(seriesId).size)

        // Advance clock to Dec 13 (3 new days: Dec 25, Dec 26, Dec 27)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 13, 8, 0, 0, 0, utc)

        // Launch 8 concurrent generation calls across separate GenerateHorizonOccurrencesUseCase instances
        // so both SQLite transaction serialization and UNIQUE(seriesId, occurrenceDateLocal) are stressed directly.
        val totalInsertedAcrossRacers = coroutineScope {
            (1..8).map {
                async(Dispatchers.IO) {
                    val independentUseCase = GenerateHorizonOccurrencesUseCase(
                        recurrenceRepository,
                        recurrenceEngine,
                        timeProvider,
                    )
                    independentUseCase()
                }
            }.awaitAll().sum()
        }

        assertEquals(3, totalInsertedAcrossRacers)
        val occurrences = recurrenceRepository.getOccurrencesForSeries(seriesId)
        assertEquals(18, occurrences.size) // Dec 10..27

        val createdEventsCount = occurrences.sumOf { occ ->
            db.taskEventDao().getEventsForOccurrence(occ.id).count { it.eventType == TaskEventType.CREATED }
        }
        assertEquals(18, createdEventsCount)

        val reminderCount = occurrences.count { db.reminderDao().getByOccurrenceId(it.id) != null }
        assertEquals(18, reminderCount)
        assertEquals(LocalDate.of(2026, 12, 27), recurrenceRepository.getSeriesWithRule(seriesId)!!.rule.generatedThroughDateLocal)

        // Advance to Dec 14 and simulate a transactional DB failure during batch write -> generatedThroughDateLocal stays Dec 27
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 14, 8, 0, 0, 0, utc)
        val throwingRepo = object : RecurrenceRepository by recurrenceRepository {
            override suspend fun insertGeneratedOccurrencesIfAbsent(
                seriesId: String,
                ruleId: String,
                occurrences: List<com.daymark.app.domain.model.TaskOccurrence>,
                reminders: List<com.daymark.app.domain.model.Reminder>,
                events: List<com.daymark.app.domain.model.TaskEvent>,
                generatedThroughDateLocal: LocalDate,
                updatedAtEpochMs: Long,
            ): Int = throw IllegalStateException("Injected mid-horizon DB failure")
        }
        val failingUseCase = GenerateHorizonOccurrencesUseCase(throwingRepo, recurrenceEngine, timeProvider)
        try {
            failingUseCase()
        } catch (_: IllegalStateException) {
            // Expected
        }
        assertEquals(LocalDate.of(2026, 12, 27), recurrenceRepository.getSeriesWithRule(seriesId)!!.rule.generatedThroughDateLocal)
        assertEquals(18, recurrenceRepository.getOccurrencesForSeries(seriesId).size)

        // Clean retry advances atomically to Dec 28 with exact single Dec 28 occurrence/reminder/event
        assertEquals(1, generateHorizon())
        assertEquals(LocalDate.of(2026, 12, 28), recurrenceRepository.getSeriesWithRule(seriesId)!!.rule.generatedThroughDateLocal)
        val afterRetryOccurrences = recurrenceRepository.getOccurrencesForSeries(seriesId)
        assertEquals(19, afterRetryOccurrences.size)
        assertEquals(
            19,
            afterRetryOccurrences.sumOf { occ ->
                db.taskEventDao().getEventsForOccurrence(occ.id).count { it.eventType == TaskEventType.CREATED }
            },
        )
        assertEquals(19, afterRetryOccurrences.count { db.reminderDao().getByOccurrenceId(it.id) != null })
    }

    @Test
    fun `beyond-horizon preserved slot survives split restart clock shift and generates subsequent dates cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, "split_beyond_horizon.db")

        val db1 = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        initStack(db1, ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc))

        // Session 1: Create daily series on Dec 10 (generates Dec 10..24), then advance clock to Dec 16 to generate Dec 25..30
        val created = createTask(
            CreateTaskInput(
                title = "Lineage Routine",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                dueTimeLocal = LocalTime.of(9, 0),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
                reminderEnabled = true,
                reminderLeadTime = ReminderLeadTime.FIFTEEN_MINUTES,
            ),
        ) as CreateTaskResult.Success
        val oldSeriesId = created.seriesId!!
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, utc)
        assertEquals(6, generateHorizon()) // Dec 25..30
        val dec30Occ = recurrenceRepository.getOccurrencesForSeries(oldSeriesId)
            .first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 30) }
        assertTrue(completeTask(dec30Occ.id))

        val eventsBeforeRestart = db1.taskEventDao().getEventsForOccurrence(dec30Occ.id).size
        val reminderBeforeRestart = db1.reminderDao().getByOccurrenceId(dec30Occ.id)
        assertNotNull(reminderBeforeRestart)

        // Clock moves back (e.g. timezone/clock adjustment to Dec 10) and user splits THIS_AND_FUTURE at Dec 13
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc)
        val dec13Occ = recurrenceRepository.getOccurrencesForSeries(oldSeriesId)
            .first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 13) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec13Occ.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "Lineage Routine V2",
                    description = "Post-split",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 13),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = LocalTime.of(10, 0),
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = true,
                    reminderLeadTime = ReminderLeadTime.THIRTY_MINUTES,
                ),
            ),
        )
        val newSeries = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.id != oldSeriesId }.series
        assertEquals(oldSeriesId, newSeries.rootSeriesId)
        db1.close()

        // Simulate app restart on Dec 16 when Dec 30 becomes eligible in the 14-day horizon
        val db2 = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        initStack(db2, ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, utc))

        // Repeat + concurrent generation creates Dec 25..29 (5 rows) under newSeries and skips preserved Dec 30 without duplicating rows/reminders/events
        val concurrentSum = coroutineScope {
            (1..4).map {
                async(Dispatchers.IO) {
                    GenerateHorizonOccurrencesUseCase(recurrenceRepository, recurrenceEngine, timeProvider)()
                }
            }.awaitAll().sum()
        }
        assertEquals(5, concurrentSum)
        assertEquals(0, generateHorizon())

        // No duplicate visible task on Dec 30
        val allDec30Active = taskRepository.observeActiveOccurrences().first()
            .filter { it.dueDateLocal == LocalDate.of(2026, 12, 30) }
        assertEquals(1, allDec30Active.size)
        assertEquals(dec30Occ.id, allDec30Active.first().id)
        assertEquals(oldSeriesId, allDec30Active.first().seriesId)

        // Historical event history & reminder on Dec 30 remain untouched
        assertEquals(eventsBeforeRestart, db2.taskEventDao().getEventsForOccurrence(dec30Occ.id).size)
        assertEquals(reminderBeforeRestart!!.id, db2.reminderDao().getByOccurrenceId(dec30Occ.id)?.id)

        // Legitimate future recurrence date AFTER preserved Dec 30 (Dec 31) generates cleanly on newSeries
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 17, 8, 0, 0, 0, utc)
        assertEquals(1, generateHorizon())
        val dec31Occurrences = taskRepository.observeActiveOccurrences().first()
            .filter { it.dueDateLocal == LocalDate.of(2026, 12, 31) }
        assertEquals(1, dec31Occurrences.size)
        assertEquals(newSeries.id, dec31Occurrences.first().seriesId)
        assertEquals(oldSeriesId, dec31Occurrences.first().rootSeriesId)
        assertEquals(0, generateHorizon())
        db2.close()
    }

    @Test
    fun `chained splits preserve rootSeriesId and detached beyond-horizon slot blocks regeneration`() = runTest {
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc)
        val created = createTask(
            CreateTaskInput(
                title = "Root S1",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val s1Id = created.seriesId!!
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, utc)
        assertEquals(6, generateHorizon()) // Dec 25..30

        // Detach Dec 30 on S1
        val dec30S1 = recurrenceRepository.getOccurrencesForSeries(s1Id)
            .first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 30) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec30S1.id,
                    scope = RecurringEditScope.THIS_OCCURRENCE,
                    title = "Detached S1 Dec 30",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 30),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )

        // Return to Dec 10 and chain splits: S1 -> S2 (Dec 12) -> S3 (Dec 14)
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc)
        val dec12S1 = recurrenceRepository.getOccurrencesForSeries(s1Id)
            .first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 12) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec12S1.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "Split S2",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 12),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )
        val s2 = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.title == "Split S2" }.series
        assertEquals(s1Id, s2.rootSeriesId)

        val dec14S2 = recurrenceRepository.getOccurrencesForSeries(s2.id)
            .first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 14) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec14S2.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "Split S3",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 14),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )
        val s3 = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.title == "Split S3" }.series
        assertEquals(s1Id, s3.rootSeriesId)

        // Advance to Dec 17 -> detached Dec 30 under S1 blocks S3 on Dec 30, while Dec 25..29 + Dec 31 (6 rows) generate on S3
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 17, 8, 0, 0, 0, utc)
        assertEquals(6, generateHorizon()) // Dec 25..29 + Dec 31 (skips Dec 30)
        val dec30All = taskRepository.observeActiveOccurrences().first().filter { it.dueDateLocal == LocalDate.of(2026, 12, 30) }
        assertEquals(1, dec30All.size)
        assertEquals("Detached S1 Dec 30", dec30All.first().title)
        assertEquals(1, recurrenceRepository.getOccurrencesForSeries(s3.id).count { it.occurrenceDateLocal == LocalDate.of(2026, 12, 31) })
    }

    @Test
    fun `permanent deletion releases lineage date slot and series deletion preserves lineage identity`() = runTest {
        // Part A: Permanent deletion releases (rootSeriesId, date)
        val createdA = createTask(
            CreateTaskInput(
                title = "Deletable Slot Series",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val sA = createdA.seriesId!!
        val dec20 = recurrenceRepository.getOccurrencesForSeries(sA).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 20) }
        deleteTask(dec20.id)
        assertFalse(LocalDate.of(2026, 12, 20) in recurrenceRepository.getExistingSlotsForLineage(sA))

        // Re-splitting THIS_AND_FUTURE starting at Dec 20 cleanly reuses released Dec 20 slot without constraint violation
        val dec19 = recurrenceRepository.getOccurrencesForSeries(sA).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 19) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec19.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "Reused Slot Segment",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 19),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )
        val sAReused = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.title == "Reused Slot Segment" }.series
        assertEquals(1, recurrenceRepository.getOccurrencesForSeries(sAReused.id).count { it.occurrenceDateLocal == LocalDate.of(2026, 12, 20) })

        // Part B: Deleting parent TaskSeries sets seriesId=NULL on historical rows while keeping rootSeriesId intact
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc)
        val createdB = createTask(
            CreateTaskInput(
                title = "Series To Delete",
                priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                dueDateLocal = LocalDate.of(2026, 12, 10),
                recurrenceFrequency = RecurrenceFrequency.DAILY,
            ),
        ) as CreateTaskResult.Success
        val sBRoot = createdB.seriesId!!
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 16, 8, 0, 0, 0, utc)
        assertEquals(6, generateHorizon.ensureHorizonForSeries(sBRoot)) // Dec 25..30
        val dec30B = recurrenceRepository.getOccurrencesForSeries(sBRoot).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 30) }
        assertTrue(completeTask(dec30B.id))

        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 10, 8, 0, 0, 0, utc)
        val dec13B = recurrenceRepository.getOccurrencesForSeries(sBRoot).first { it.occurrenceDateLocal == LocalDate.of(2026, 12, 13) }
        assertEquals(
            EditRecurringResult.Success,
            editRecurringSeries(
                EditRecurringTaskInput(
                    occurrenceId = dec13B.id,
                    scope = RecurringEditScope.THIS_AND_FUTURE,
                    title = "Child Series After Parent Delete",
                    description = "",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 13),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    recurrenceFrequency = RecurrenceFrequency.DAILY,
                    selectedWeekdays = emptySet(),
                    dayOfMonth = null,
                    isLastDayOfMonth = false,
                    reminderEnabled = false,
                    reminderLeadTime = ReminderLeadTime.NONE,
                ),
            ),
        )
        val sBChild = recurrenceRepository.getEnabledSeriesWithRules().first { it.series.title == "Child Series After Parent Delete" }.series

        // Delete original parent TaskSeries row
        db.taskSeriesDao().deleteById(sBRoot)
        val orphanedHist = taskRepository.getOccurrenceById(dec30B.id)!!
        assertEquals(null, orphanedHist.seriesId)
        assertEquals(sBRoot, orphanedHist.rootSeriesId)

        // Advancing horizon into Dec 30..31 still blocks duplicate Dec 30 for child while generating Dec 31
        timeProvider.currentZoned = ZonedDateTime.of(2026, 12, 17, 8, 0, 0, 0, utc)
        generateHorizon()
        val dec30Count = taskRepository.observeActiveOccurrences().first()
            .count { it.dueDateLocal == LocalDate.of(2026, 12, 30) && it.rootSeriesId == sBRoot }
        assertEquals(1, dec30Count)
        assertEquals(1, recurrenceRepository.getOccurrencesForSeries(sBChild.id).count { it.occurrenceDateLocal == LocalDate.of(2026, 12, 31) })
    }
}
