package com.daymark.app.data.repository

import android.content.Context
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
import com.daymark.app.data.backup.DailySnapshotBackupDto
import com.daymark.app.data.backup.DaymarkBackupPayload
import com.daymark.app.data.backup.PreferencesBackupDto
import com.daymark.app.data.backup.RecurrenceRuleBackupDto
import com.daymark.app.data.backup.ReminderBackupDto
import com.daymark.app.data.backup.SafeMergeEngine
import com.daymark.app.data.backup.TaskEventBackupDto
import com.daymark.app.data.backup.TaskOccurrenceBackupDto
import com.daymark.app.data.backup.TaskSeriesBackupDto
import com.daymark.app.data.backup.toBackupDto
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.local.entities.DailySnapshotEntity
import com.daymark.app.data.local.entities.RecurrenceRuleEntity
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.data.local.entities.TaskEventEntity
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.local.entities.TaskSeriesEntity
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.domain.engine.ProgressEngine
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ReminderScheduleState
import com.daymark.app.domain.model.TaskEventType
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.ArchiveTaskUseCase
import com.daymark.app.domain.usecase.DeleteTaskUseCase
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import com.daymark.app.domain.usecase.RestoreTaskUseCase
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import com.daymark.app.testutil.FakeReminderPlatformScheduler
import com.daymark.app.testutil.FakeTaskNotificationPresenter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupRepositoryIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher: CoroutineDispatcher = StandardTestDispatcher()
    private val appDispatchers = AppDispatchers(io = testDispatcher, default = testDispatcher, main = testDispatcher)
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 18, 9, 0, 0, 0, ZoneId.of("UTC")),
    )
    private val cryptoManager = BackupCryptoManager()
    private val serializer = BackupSerializer()
    private val validator = BackupValidator()
    private val csvExporter = CsvExporter()

    private data class StackHarness(
        val db: DaymarkDatabase,
        val dsScope: CoroutineScope,
        val prefsRepository: PreferencesRepository,
        val platformScheduler: FakeReminderPlatformScheduler,
        val reconcileReminders: ReconcileRemindersUseCase,
        val reconcileStrictTracking: ReconcileStrictTrackingUseCase,
        val archiveTask: ArchiveTaskUseCase,
        val restoreTask: RestoreTaskUseCase,
        val deleteTask: DeleteTaskUseCase,
        val backupRepository: BackupRepositoryImpl,
    ) {
        suspend fun close() {
            db.close()
            dsScope.coroutineContext.job.cancelAndJoin()
        }
    }

    private val openedStacks = mutableListOf<StackHarness>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() = runTest(testDispatcher) {
        openedStacks.forEach { it.close() }
        openedStacks.clear()
        Dispatchers.resetMain()
    }

    private fun openStack(
        dbName: String = "daymark-primary.db",
        prefsName: String = "prefs-primary.preferences_pb",
        maxAliasAttempts: Int = SafeMergeEngine.DEFAULT_MAX_ALIAS_ATTEMPTS,
        prefsOverride: PreferencesRepository? = null,
        failReminderReconcile: Boolean = false,
    ): StackHarness {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.root, dbName)
        val db = Room.databaseBuilder(context, DaymarkDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        val dsScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = dsScope,
            produceFile = { File(tempFolder.root, prefsName) },
        )
        val prefsRepo = prefsOverride ?: PreferencesRepositoryImpl(UserPreferencesDataStore(dataStore))
        val platformScheduler = FakeReminderPlatformScheduler(
            simulateScheduleFailure = false,
        )
        val notificationPresenter = FakeTaskNotificationPresenter()
        val taskRepo = TaskRepositoryImpl(
            database = db,
            taskOccurrenceDao = db.taskOccurrenceDao(),
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskEventDao = db.taskEventDao(),
            reminderDao = db.reminderDao(),
        )
        val analyticsRepo = AnalyticsRepositoryImpl(
            database = db,
            taskEventDao = db.taskEventDao(),
            dailySnapshotDao = db.dailySnapshotDao(),
        )
        val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
        val triggerCalculator = ReminderTriggerCalculator(timeProvider)
        val reconcileReminders = ReconcileRemindersUseCase(
            taskRepository = taskRepo,
            reminderRepository = reminderRepo,
            preferencesRepository = prefsRepo,
            triggerCalculator = triggerCalculator,
            platformScheduler = if (failReminderReconcile) {
                object : com.daymark.app.domain.notification.ReminderPlatformScheduler by platformScheduler {
                    override fun scheduleOverdueSummaryAlarm(triggerAtEpochMs: Long) =
                        throw IllegalStateException("Simulated AlarmManager binder failure")
                }
            } else {
                platformScheduler
            },
            notificationPresenter = notificationPresenter,
            timeProvider = timeProvider,
        )
        val classificationEngine = TaskClassificationEngine(timeProvider)
        val trackingEngine = TrackingEngine(classificationEngine, timeProvider)
        val reconcileStrict = ReconcileStrictTrackingUseCase(
            taskRepository = taskRepo,
            analyticsRepository = analyticsRepo,
            trackingEngine = trackingEngine,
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
        val restoreTask = RestoreTaskUseCase(
            taskRepository = taskRepo,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            timeProvider = timeProvider,
        )
        val deleteTask = DeleteTaskUseCase(
            taskRepository = taskRepo,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
        )
        val backupRepo = BackupRepositoryImpl(
            database = db,
            taskSeriesDao = db.taskSeriesDao(),
            recurrenceRuleDao = db.recurrenceRuleDao(),
            taskOccurrenceDao = db.taskOccurrenceDao(),
            taskEventDao = db.taskEventDao(),
            reminderDao = db.reminderDao(),
            dailySnapshotDao = db.dailySnapshotDao(),
            preferencesRepository = prefsRepo,
            cryptoManager = cryptoManager,
            serializer = serializer,
            validator = validator,
            safeMergeEngine = SafeMergeEngine(maxAliasAttempts),
            csvExporter = csvExporter,
            reconcileRemindersUseCase = reconcileReminders,
            reconcileStrictTrackingUseCase = reconcileStrict,
            platformScheduler = platformScheduler,
            timeProvider = timeProvider,
            dispatchers = appDispatchers,
        )

        return StackHarness(
            db = db,
            dsScope = dsScope,
            prefsRepository = prefsRepo,
            platformScheduler = platformScheduler,
            reconcileReminders = reconcileReminders,
            reconcileStrictTracking = reconcileStrict,
            archiveTask = archiveTask,
            restoreTask = restoreTask,
            deleteTask = deleteTask,
            backupRepository = backupRepo,
        ).also { openedStacks.add(it) }
    }

    @Test
    fun wrongPassphrase_andTamperedMetadata_leaveRoomAndDataStoreUntouched() = runTest(testDispatcher) {
        val stack = openStack()
        val occ = sampleOneTimeOccurrence(id = "local-occ-1", title = "Keep me safe")
        stack.db.taskOccurrenceDao().insert(occ)
        stack.prefsRepository.updateProfile(displayName = "Abhi", dailyTaskTarget = 9, photoUri = null)

        val backup = (stack.backupRepository.createEncryptedBackup("my-strong-passphrase-12".toCharArray())
            as BackupOperationResult.Success).value

        // Add another local record after export so we notice any unintended mutation.
        stack.db.taskOccurrenceDao().insert(sampleOneTimeOccurrence(id = "local-occ-2", title = "Local post-backup"))

        val wrongPassResult = stack.backupRepository.restoreEncryptedBackup(
            encryptedContent = backup,
            passphrase = "wrong-passphrase-here".toCharArray(),
            mode = BackupImportMode.REPLACE,
        )
        assertEquals(BackupError.WrongPassphraseOrTampered, (wrongPassResult as BackupOperationResult.Failure).error)

        // Tamper authenticated iteration count.
        val envelopeJson = Json.decodeFromString(com.daymark.app.data.backup.DaymarkEncryptedEnvelope.serializer(), backup)
        val tamperedEnvelope = Json.encodeToString(envelopeJson.copy(iterations = envelopeJson.iterations + 1))
        val tamperedResult = stack.backupRepository.restoreEncryptedBackup(
            encryptedContent = tamperedEnvelope,
            passphrase = "my-strong-passphrase-12".toCharArray(),
            mode = BackupImportMode.REPLACE,
        )
        assertEquals(BackupError.WrongPassphraseOrTampered, (tamperedResult as BackupOperationResult.Failure).error)

        // Verify both Room and DataStore stayed untouched.
        assertEquals(2, stack.db.taskOccurrenceDao().getAllOccurrencesIncludingArchived().size)
        assertEquals("Abhi", stack.prefsRepository.observePreferences().first().profileDisplayName)
        assertEquals(9, stack.prefsRepository.observePreferences().first().dailyTaskTarget)
    }

    @Test
    fun scenario9_archiveRestoreAndPermanentDeletion_preservesHistoryUntilPermanentDelete() = runTest(testDispatcher) {
        val stack = openStack()
        val occ = sampleOneTimeOccurrence(
            id = "occ-arch",
            title = "Tax docs",
            dueDate = LocalDate.of(2026, 12, 18),
            dueTime = LocalTime.of(14, 0),
        )
        stack.db.taskOccurrenceDao().insert(occ)
        stack.db.taskEventDao().insert(
            TaskEventEntity(
                id = "evt-create",
                occurrenceId = occ.id,
                seriesId = null,
                eventType = TaskEventType.CREATED,
                previousStateJson = null,
                newStateJson = null,
                localDateKey = occ.dueDateLocal,
                occurredAtEpochMs = 1_000L,
            ),
        )
        val rem = ReminderEntity(
            id = "rem-arch",
            occurrenceId = occ.id,
            leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
            isEnabled = true,
            scheduledTriggerEpochMs = null,
            alarmRequestCode = AlarmRequestCode.forOccurrence(occ.id),
            scheduleState = ReminderScheduleState.UNSCHEDULED,
            updatedAtEpochMs = 1_000L,
        )
        stack.db.reminderDao().upsert(rem)
        stack.reconcileReminders.syncOccurrenceReminder(occ.id)
        assertTrue(stack.platformScheduler.scheduledAlarms.containsKey(occ.id))

        stack.archiveTask(occ.id)
        val archived = stack.db.taskOccurrenceDao().getById(occ.id)!!
        assertTrue(archived.isArchived)
        assertFalse(stack.platformScheduler.scheduledAlarms.containsKey(occ.id))

        stack.restoreTask(occ.id)
        val restored = stack.db.taskOccurrenceDao().getById(occ.id)!!
        assertFalse(restored.isArchived)
        assertEquals(OccurrenceStatus.PENDING, restored.status)
        assertTrue(stack.platformScheduler.scheduledAlarms.containsKey(occ.id))
        assertTrue(stack.db.taskEventDao().getEventsForOccurrence(occ.id).size >= 3)

        stack.deleteTask(occ.id)
        assertNull(stack.db.taskOccurrenceDao().getById(occ.id))
        assertTrue(stack.db.taskEventDao().getEventsForOccurrence(occ.id).isEmpty())
        assertNull(stack.db.reminderDao().getByOccurrenceId(occ.id))
        assertFalse(stack.platformScheduler.scheduledAlarms.containsKey(occ.id))
    }

    @Test
    fun scenario10_replaceRestoreAcrossReinstall_restoresAllTablesPreferencesAndReconcilesReminders() = runTest(testDispatcher) {
        val source = openStack(dbName = "source.db", prefsName = "source.preferences_pb")
        seedSplitRecurringFamily(source, rootId = "R1", childId = "S1")
        source.db.taskOccurrenceDao().insert(
            sampleOneTimeOccurrence(
                id = "one-future",
                title = "Flight check-in",
                dueDate = LocalDate.of(2026, 12, 19),
                dueTime = LocalTime.of(16, 0),
            ),
        )
        source.db.reminderDao().upsert(
            ReminderEntity(
                id = "rem-future",
                occurrenceId = "one-future",
                leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
                isEnabled = true,
                scheduledTriggerEpochMs = 9_999_999_999_999L,
                alarmRequestCode = AlarmRequestCode.forOccurrence("one-future"),
                scheduleState = ReminderScheduleState.SCHEDULED,
                updatedAtEpochMs = 1_000L,
            ),
        )
        source.db.dailySnapshotDao().upsert(
            DailySnapshotEntity(
                dateLocal = LocalDate.of(2026, 12, 18),
                scheduledCount = 2,
                completedOnTimeCount = 1,
                completedLateCount = 0,
                missedCount = 0,
                rescheduledCount = 0,
                pendingEndOfDayCount = 1,
                completionRatePercent = 50f,
                computedAtEpochMs = 5_000L,
            ),
        )
        source.prefsRepository.replacePreferences(
            UserPreferences(
                themeMode = ThemeMode.DARK,
                hapticsEnabled = false,
                notificationsEnabled = true,
                defaultLeadTime = ReminderLeadTime.THIRTY_MINUTES,
                dailyOverdueSummaryTimeLocal = LocalTime.of(9, 15),
                soundAndVibrationEnabled = false,
                quickCompleteActionEnabled = true,
                profileDisplayName = "Reinstall User",
                dailyTaskTarget = 8,
                cloudSyncEnabled = false,
            ),
        )

        val pass = "reinstall-roundtrip-pass".toCharArray()
        val encrypted = (source.backupRepository.createEncryptedBackup(pass) as BackupOperationResult.Success).value

        // Destination simulated after fresh install with stale temporary reminder.
        val target = openStack(dbName = "target.db", prefsName = "target.preferences_pb")
        val obsolete = sampleOneTimeOccurrence(
            id = "stale-local",
            title = "Stale task",
            dueDate = LocalDate.of(2026, 12, 20),
            dueTime = LocalTime.of(12, 0),
        )
        target.db.taskOccurrenceDao().insert(obsolete)
        target.db.reminderDao().upsert(
            ReminderEntity(
                id = "rem-stale",
                occurrenceId = obsolete.id,
                leadTimeType = ReminderLeadTime.AT_DUE_TIME,
                isEnabled = true,
                scheduledTriggerEpochMs = null,
                alarmRequestCode = AlarmRequestCode.forOccurrence(obsolete.id),
                scheduleState = ReminderScheduleState.UNSCHEDULED,
                updatedAtEpochMs = 1L,
            ),
        )
        target.reconcileReminders.syncOccurrenceReminder(obsolete.id)
        assertTrue(target.platformScheduler.scheduledAlarms.containsKey(obsolete.id))

        val result = target.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.REPLACE)
        assertTrue(result is BackupOperationResult.Success)
        val report = (result as BackupOperationResult.Success).value
        assertTrue(report.dataRestored)
        assertTrue(report.preferencesRestored)
        assertTrue(report.remindersReconciled)

        assertEquals(source.db.taskSeriesDao().getAll(), target.db.taskSeriesDao().getAll())
        assertEquals(source.db.recurrenceRuleDao().getAll(), target.db.recurrenceRuleDao().getAll())
        assertEquals(source.db.taskOccurrenceDao().getAllOccurrencesIncludingArchived(), target.db.taskOccurrenceDao().getAllOccurrencesIncludingArchived())
        assertEquals(source.db.taskEventDao().getAllEvents(), target.db.taskEventDao().getAllEvents())
        assertEquals(source.db.dailySnapshotDao().getAllSnapshots(), target.db.dailySnapshotDao().getAllSnapshots())
        assertEquals(source.prefsRepository.observePreferences().first(), target.prefsRepository.observePreferences().first())

        // Stale alarm cancelled, imported future reminder reconciled and scheduled.
        assertFalse(target.platformScheduler.scheduledAlarms.containsKey(obsolete.id))
        assertTrue(target.platformScheduler.scheduledAlarms.containsKey("one-future"))
        assertEquals(ReminderScheduleState.SCHEDULED, target.db.reminderDao().getByOccurrenceId("one-future")?.scheduleState)
    }

    @Test
    fun safeMerge_sameDeviceSplitSeries_repeatedThreeTimes_isCompletelyIdempotent() = runTest(testDispatcher) {
        val stack = openStack()
        seedSplitRecurringFamily(stack, rootId = "R1", childId = "S1", secondChildId = "S2")
        val initialSeries = stack.db.taskSeriesDao().getAll()
        val initialRules = stack.db.recurrenceRuleDao().getAll()
        val initialOccs = stack.db.taskOccurrenceDao().getAllOccurrencesIncludingArchived()
        val initialEvents = stack.db.taskEventDao().getAllEvents()
        val initialReminders = stack.db.reminderDao().getAll()

        val pass = "same-device-idempotent-12".toCharArray()
        val backup = (stack.backupRepository.createEncryptedBackup(pass) as BackupOperationResult.Success).value

        repeat(3) {
            val res = stack.backupRepository.restoreEncryptedBackup(backup, pass, BackupImportMode.SAFE_MERGE)
            assertTrue(res is BackupOperationResult.Success)
            val report = (res as BackupOperationResult.Success).value
            assertEquals(0, report.importedSeriesCount)
            assertEquals(0, report.importedRulesCount)
            assertEquals(0, report.importedOccurrencesCount)
            assertEquals(0, report.importedEventsCount)
            assertEquals(0, report.importedRemindersCount)
        }

        assertEquals(initialSeries, stack.db.taskSeriesDao().getAll())
        assertEquals(initialRules, stack.db.recurrenceRuleDao().getAll())
        assertEquals(initialOccs, stack.db.taskOccurrenceDao().getAllOccurrencesIncludingArchived())
        assertEquals(initialEvents, stack.db.taskEventDao().getAllEvents())
        assertEquals(initialReminders, stack.db.reminderDao().getAll())
    }

    @Test
    fun safeMerge_childSeriesIdentityReuse_vs_genuineChildCollision() = runTest(testDispatcher) {
        // Test B (reuse) + Test C (genuine child collision)
        val stack = openStack()
        val localRoot = seriesEntity(id = "R1", rootSeriesId = "R1", createdAt = 100L)
        val localChild = seriesEntity(id = "S1", rootSeriesId = "R1", createdAt = 200L)
        stack.db.taskSeriesDao().insertAll(listOf(localRoot, localChild))
        stack.db.recurrenceRuleDao().insert(ruleEntity(id = "rule-s1", seriesId = "S1", startDate = LocalDate.of(2026, 12, 18)))

        // Reuse case: matching S1 (id, rootSeriesId, createdAtEpochMs match R1 & S1) plus new S2 child under R1.
        val reusePayload = payloadWith(
            series = listOf(localRoot.toBackupDto(), localChild.toBackupDto(), seriesEntity("S2", "R1", 300L).toBackupDto()),
            rules = listOf(
                ruleEntity("rule-s1", "S1", LocalDate.of(2026, 12, 18)).toBackupDto(),
                ruleEntity("rule-s2", "S2", LocalDate.of(2026, 12, 22)).toBackupDto(),
            ),
            occurrences = listOf(
                recurringOcc("occ-s2-new", "S2", "R1", LocalDate.of(2026, 12, 22)).toBackupDto(),
            ),
        )
        val pass = "child-reuse-pass-123".toCharArray()
        val reuseEncrypted = encryptPayload(reusePayload, pass)
        val reuseReport = (stack.backupRepository.restoreEncryptedBackup(reuseEncrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value
        assertEquals(1, reuseReport.importedSeriesCount) // Only S2 added; R1 & S1 reused
        assertEquals(2, reuseReport.skippedSeriesCount)
        assertEquals(1, reuseReport.importedRulesCount) // Only rule-s2 added

        // Genuine child collision: backup has unrelated child sharing id="S1" (different createdAtEpochMs) under matching root R1.
        val collidingChildDto = seriesEntity("S1", "R1", createdAt = 999_999L, title = "Foreign Child").toBackupDto()
        val collisionPayload = payloadWith(
            series = listOf(localRoot.toBackupDto(), collidingChildDto),
            rules = listOf(ruleEntity("rule-foreign-child", "S1", LocalDate.of(2026, 12, 25)).toBackupDto()),
            occurrences = listOf(recurringOcc("occ-foreign-child", "S1", "R1", LocalDate.of(2026, 12, 25)).toBackupDto()),
        )
        val collisionEncrypted = encryptPayload(collisionPayload, pass)
        val collisionReport = (stack.backupRepository.restoreEncryptedBackup(collisionEncrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value

        assertEquals(1, collisionReport.importedSeriesCount)
        val allSeries = stack.db.taskSeriesDao().getAll()
        val preservedLocalS1 = allSeries.first { it.id == "S1" }
        assertEquals(200L, preservedLocalS1.createdAtEpochMs)
        val remappedChild = allSeries.first { it.title == "Foreign Child" }
        assertNotEquals("S1", remappedChild.id)
        assertEquals("R1", remappedChild.rootSeriesId)
        assertEquals(remappedChild.id, stack.db.taskOccurrenceDao().getById("occ-foreign-child")?.seriesId)
    }

    @Test
    fun safeMerge_remapsMatchingChildWhenItsImportedRootHasGenuineUuidCollision() = runTest(testDispatcher) {
        val stack = openStack()
        // Local DB has unrelated root occupying id R1, plus a historical child S1 with rootSeriesId=R1.
        val unrelatedLocalR1 = seriesEntity(id = "R1", rootSeriesId = "R1", createdAt = 888L, title = "Unrelated Local Root")
        val localHistoricalS1 = seriesEntity(id = "S1", rootSeriesId = "R1", createdAt = 200L, title = "Local Historical S1")
        stack.db.taskSeriesDao().insertAll(listOf(unrelatedLocalR1, localHistoricalS1))
        stack.db.recurrenceRuleDao().insertAll(
            listOf(
                ruleEntity("r-unrelated", "R1", LocalDate.of(2026, 12, 18)),
                ruleEntity("r-local-s1", "S1", LocalDate.of(2026, 12, 19)),
            ),
        )
        val localS1Occ = recurringOcc("occ-local-s1", "S1", "R1", LocalDate.of(2026, 12, 19))
        stack.db.taskOccurrenceDao().insert(localS1Occ)

        // Backup contains original R1 (different createdAt = 100L -> genuine root collision!) AND child S1 matching S1's (id, rootSeriesId, createdAt=200L).
        val importedOriginalR1 = seriesEntity(id = "R1", rootSeriesId = "R1", createdAt = 100L, title = "Imported Original R1")
        val importedMatchingS1 = seriesEntity(id = "S1", rootSeriesId = "R1", createdAt = 200L, title = "Imported Matching S1")
        val importedRuleR1 = ruleEntity("rule-imp-r1", "R1", LocalDate.of(2026, 12, 18))
        val importedRuleS1 = ruleEntity("rule-imp-s1", "S1", LocalDate.of(2026, 12, 19))
        val importedOccS1 = recurringOcc("occ-imp-s1", "S1", "R1", LocalDate.of(2026, 12, 19), title = "Imported S1 Task")
        val importedEventS1 = TaskEventEntity(
            id = "evt-imp-s1",
            occurrenceId = importedOccS1.id,
            seriesId = "S1",
            eventType = TaskEventType.CREATED,
            previousStateJson = null,
            newStateJson = null,
            localDateKey = LocalDate.of(2026, 12, 19),
            occurredAtEpochMs = 2_000L,
        )
        val importedRemS1 = ReminderEntity(
            id = "rem-imp-s1",
            occurrenceId = importedOccS1.id,
            leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
            isEnabled = false,
            scheduledTriggerEpochMs = null,
            alarmRequestCode = 9001,
            scheduleState = ReminderScheduleState.UNSCHEDULED,
            updatedAtEpochMs = 2_000L,
        )
        val backupPayload = payloadWith(
            series = listOf(importedMatchingS1.toBackupDto(), importedOriginalR1.toBackupDto()), // child before root!
            rules = listOf(importedRuleR1.toBackupDto(), importedRuleS1.toBackupDto()),
            occurrences = listOf(importedOccS1.toBackupDto()),
            events = listOf(importedEventS1.toBackupDto()),
            reminders = listOf(importedRemS1.toBackupDto()),
        )

        val pass = "root-child-collision-123".toCharArray()
        val encrypted = encryptPayload(backupPayload, pass)
        val firstMerge = (stack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value

        assertEquals(2, firstMerge.importedSeriesCount)
        assertEquals(2, firstMerge.importedRulesCount)
        assertEquals(1, firstMerge.importedOccurrencesCount)
        assertEquals(1, firstMerge.importedEventsCount)
        assertEquals(1, firstMerge.importedRemindersCount)

        val allSeries = stack.db.taskSeriesDao().getAll()
        val newRoot = allSeries.first { it.title == "Imported Original R1" }
        val newChild = allSeries.first { it.title == "Imported Matching S1" }
        assertNotEquals("R1", newRoot.id)
        assertEquals(newRoot.id, newRoot.rootSeriesId)
        assertNotEquals("S1", newChild.id)
        assertEquals(newRoot.id, newChild.rootSeriesId)

        // Local records stay completely untouched.
        assertEquals(888L, allSeries.first { it.id == "R1" }.createdAtEpochMs)
        assertEquals("Local Historical S1", allSeries.first { it.id == "S1" }.title)
        assertEquals("R1", allSeries.first { it.id == "S1" }.rootSeriesId)

        // Dependent occurrence, event, and reminder reference the new remapped lineage.
        val insertedOcc = stack.db.taskOccurrenceDao().getById(importedOccS1.id)!!
        assertEquals(newChild.id, insertedOcc.seriesId)
        assertEquals(newRoot.id, insertedOcc.rootSeriesId)
        assertEquals(newChild.id, stack.db.taskEventDao().getEventsForOccurrence(importedOccS1.id).single().seriesId)

        // Re-importing the exact same backup must create zero duplicates!
        val secondMerge = (stack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value
        assertEquals(0, secondMerge.totalImportedRecords)
        assertEquals(4, stack.db.taskSeriesDao().getAll().size)
    }

    @Test
    fun safeMerge_deterministicAliasAvoidsImportedOriginalIds_andRemainsRepeatableAcrossMultipleLineages() = runTest(testDispatcher) {
        val stack = openStack()
        // Local occupies R1 with unrelated metadata.
        stack.db.taskSeriesDao().insert(seriesEntity("R1", "R1", createdAt = 500L, title = "Local Occupant"))

        val collidingRoot = seriesEntity("R1", "R1", createdAt = 100L, title = "Imported Colliding R1")
        // Pre-compute attempt=1 deterministic candidate that SafeMergeEngine would try for collidingRoot.
        val firstAliasCandidate = SafeMergeEngine.deterministicUuid(
            "daymark-merge-series|R1|R1|ROOT|100|1",
        )
        // Put another distinct imported series in the SAME backup whose original ID equals firstAliasCandidate!
        val otherImportedSeries = seriesEntity(
            id = firstAliasCandidate,
            rootSeriesId = firstAliasCandidate,
            createdAt = 250L,
            title = "Other Series With Candidate ID",
        )
        val childOfFirst = seriesEntity("child-A", "R1", createdAt = 150L, title = "Child A")

        val payload = payloadWith(
            // Deliberately out-of-order: child first, then other, then root!
            series = listOf(childOfFirst.toBackupDto(), otherImportedSeries.toBackupDto(), collidingRoot.toBackupDto()),
            rules = emptyList(),
            occurrences = listOf(
                recurringOcc("occ-child-a", "child-A", "R1", LocalDate.of(2026, 12, 20)).toBackupDto(),
                recurringOcc("occ-other", otherImportedSeries.id, otherImportedSeries.id, LocalDate.of(2026, 12, 20)).toBackupDto(),
            ),
        )

        val pass = "alias-reservation-123".toCharArray()
        val encrypted = encryptPayload(payload, pass)

        val merge1 = (stack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value
        assertEquals(3, merge1.importedSeriesCount)

        val seriesAfter1 = stack.db.taskSeriesDao().getAll()
        assertEquals("Local Occupant", seriesAfter1.first { it.id == "R1" }.title)
        val remappedR1 = seriesAfter1.first { it.title == "Imported Colliding R1" }
        val keptOther = seriesAfter1.first { it.title == "Other Series With Candidate ID" }
        val insertedChildA = seriesAfter1.first { it.id == "child-A" }

        assertNotEquals("R1", remappedR1.id)
        assertNotEquals(firstAliasCandidate, remappedR1.id) // Advanced past attempt=1!
        assertEquals(firstAliasCandidate, keptOther.id)
        assertEquals(remappedR1.id, insertedChildA.rootSeriesId)

        // Second merge must reuse the exact multi-attempt alias deterministically -> 0 new inserts!
        val merge2 = (stack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value
        assertEquals(0, merge2.totalImportedRecords)
        assertEquals(4, stack.db.taskSeriesDao().getAll().size)
    }

    @Test
    fun safeMerge_aliasAllocationExhausted_failsCleanlyAndRollsBackTransaction() = runTest(testDispatcher) {
        // Test with tiny maxAliasAttempts = 2 and block attempts 1 and 2 in imported payload/local DB.
        val stack = openStack(maxAliasAttempts = 2)
        val collidingRoot = seriesEntity("R1", "R1", createdAt = 100L, title = "Colliding")
        val blocker1 = SafeMergeEngine.deterministicUuid("daymark-merge-series|R1|R1|ROOT|100|1")
        val blocker2 = SafeMergeEngine.deterministicUuid("daymark-merge-series|R1|R1|ROOT|100|2")
        stack.db.taskSeriesDao().insert(seriesEntity("R1", "R1", createdAt = 999L, title = "Local R1"))

        val payload = payloadWith(
            series = listOf(
                collidingRoot.toBackupDto(),
                seriesEntity(blocker1, blocker1, createdAt = 200L).toBackupDto(),
                seriesEntity(blocker2, blocker2, createdAt = 300L).toBackupDto(),
            ),
            occurrences = listOf(sampleOneTimeOccurrence("should-rollback", "Rollback check").toBackupDto()),
        )
        val pass = "exhaustion-test-123".toCharArray()
        val result = stack.backupRepository.restoreEncryptedBackup(
            encryptPayload(payload, pass),
            pass,
            BackupImportMode.SAFE_MERGE,
        )
        assertTrue(result is BackupOperationResult.Failure)
        assertEquals(
            BackupError.AliasAllocationExhausted(2),
            (result as BackupOperationResult.Failure).error,
        )
        assertNull(stack.db.taskOccurrenceDao().getById("should-rollback"))
        assertEquals(1, stack.db.taskSeriesDao().getAll().size)
    }

    @Test
    fun safeMerge_oneTimeLocalWins_detachedHistoricalLineage_andNoOrphansOnSlotConflict() = runTest(testDispatcher) {
        val stack = openStack()
        // Local has one-time task with id="one-1", and local recurring root R1 occupying Dec 20.
        stack.db.taskOccurrenceDao().insertAllAbort(
            listOf(
                sampleOneTimeOccurrence(id = "one-1", title = "Local One-Time Winner"),
                recurringOcc("local-r1-dec20", seriesId = null, rootSeriesId = "R1", date = LocalDate.of(2026, 12, 20), detached = true),
            ),
        )

        val importedPayload = payloadWith(
            occurrences = listOf(
                sampleOneTimeOccurrence(id = "one-1", title = "Imported Loser").toBackupDto(),
                sampleOneTimeOccurrence(id = "one-new", title = "Genuinely New One-Time").toBackupDto(),
                recurringOcc("imp-slot-conflict", seriesId = null, rootSeriesId = "R1", date = LocalDate.of(2026, 12, 20), detached = true).toBackupDto(),
                recurringOcc("imp-detached-free", seriesId = null, rootSeriesId = "R-hist-99", date = LocalDate.of(2026, 12, 21), detached = true).toBackupDto(),
            ),
            events = listOf(
                TaskEventEntity("evt-orphan-1", "one-1", null, TaskEventType.CREATED, null, null, LocalDate.of(2026, 12, 18), 1_000L).toBackupDto(),
                TaskEventEntity("evt-orphan-2", "imp-slot-conflict", null, TaskEventType.CREATED, null, null, LocalDate.of(2026, 12, 20), 1_000L).toBackupDto(),
                TaskEventEntity("evt-keep", "one-new", null, TaskEventType.CREATED, null, null, LocalDate.of(2026, 12, 18), 1_000L).toBackupDto(),
            ),
            reminders = listOf(
                ReminderEntity("rem-orphan-1", "one-1", ReminderLeadTime.FIFTEEN_MINUTES, true, null, 111, ReminderScheduleState.UNSCHEDULED, 1_000L).toBackupDto(),
                ReminderEntity("rem-orphan-2", "imp-slot-conflict", ReminderLeadTime.FIFTEEN_MINUTES, true, null, 222, ReminderScheduleState.UNSCHEDULED, 1_000L).toBackupDto(),
                ReminderEntity("rem-keep", "one-new", ReminderLeadTime.FIFTEEN_MINUTES, false, null, 333, ReminderScheduleState.UNSCHEDULED, 1_000L).toBackupDto(),
            ),
        )

        val pass = "local-wins-orphans-123".toCharArray()
        val res = (stack.backupRepository.restoreEncryptedBackup(encryptPayload(importedPayload, pass), pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value

        assertEquals(2, res.importedOccurrencesCount) // one-new + imp-detached-free
        assertEquals(2, res.skippedOccurrencesCount) // one-1 (Local Wins) + imp-slot-conflict
        assertEquals(1, res.importedEventsCount) // only evt-keep
        assertEquals(2, res.skippedEventsCount) // 0 orphans!
        assertEquals(1, res.importedRemindersCount) // only rem-keep
        assertEquals(2, res.skippedRemindersCount) // 0 orphans!

        assertEquals("Local One-Time Winner", stack.db.taskOccurrenceDao().getById("one-1")?.title)
        assertNull(stack.db.taskEventDao().getAllEvents().firstOrNull { it.id.startsWith("evt-orphan") })
        assertNull(stack.db.reminderDao().getAll().firstOrNull { it.id.startsWith("rem-orphan") })
        assertEquals("R-hist-99", stack.db.taskOccurrenceDao().getById("imp-detached-free")?.rootSeriesId)
    }

    @Test
    fun partialFailureRecovery_reportsExactStoreOutcomesWithoutRollingBackCommittedRoomData() = runTest(testDispatcher) {
        val baseStack = openStack(dbName = "source-partial.db", prefsName = "source-partial.preferences_pb")
        baseStack.db.taskOccurrenceDao().insert(sampleOneTimeOccurrence(id = "occ-p1", title = "Committed Task"))
        val pass = "partial-failure-pass-12".toCharArray()
        val encrypted = (baseStack.backupRepository.createEncryptedBackup(pass) as BackupOperationResult.Success).value

        // Case 1: DataStore fails AFTER Room transaction commits.
        val failingPrefs = object : PreferencesRepository {
            override fun observePreferences(): Flow<UserPreferences> =
                kotlinx.coroutines.flow.flowOf(UserPreferences())
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setHapticsEnabled(enabled: Boolean) = Unit
            override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
            override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) = Unit
            override suspend fun setDailyOverdueSummaryTime(time: LocalTime) = Unit
            override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) = Unit
            override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) = Unit
            override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) = Unit
            override suspend fun setCloudSyncEnabled(enabled: Boolean) = Unit
            override suspend fun replacePreferences(preferences: UserPreferences): Nothing =
                throw IOException("Simulated DataStore write error")
        }
        val dsFailStack = openStack(
            dbName = "ds-fail.db",
            prefsName = "ds-fail.preferences_pb",
            prefsOverride = failingPrefs,
        )
        val dsFailResult = dsFailStack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.REPLACE)
        assertTrue(dsFailResult is BackupOperationResult.PartialSuccess)
        val dsReport = (dsFailResult as BackupOperationResult.PartialSuccess).value
        assertTrue(dsReport.dataRestored)
        assertFalse(dsReport.preferencesRestored)
        assertTrue(dsReport.remindersReconciled)
        assertEquals("Committed Task", dsFailStack.db.taskOccurrenceDao().getById("occ-p1")?.title)

        // Case 2: Reminder reconciliation throws AFTER Room and DataStore commit.
        val remFailStack = openStack(
            dbName = "rem-fail.db",
            prefsName = "rem-fail.preferences_pb",
            failReminderReconcile = true,
        )
        val remFailResult = remFailStack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.REPLACE)
        assertTrue(remFailResult is BackupOperationResult.PartialSuccess)
        val remReport = (remFailResult as BackupOperationResult.PartialSuccess).value
        assertTrue(remReport.dataRestored)
        assertTrue(remReport.preferencesRestored)
        assertFalse(remReport.remindersReconciled)
        assertEquals("Committed Task", remFailStack.db.taskOccurrenceDao().getById("occ-p1")?.title)
    }

    @Test
    fun replaceRestore_processDeathAfterRoomCommit_recoversAndCancelsStaleAlarmsAcrossRestart() = runTest(testDispatcher) {
        // Prepare a clean backup from another stack containing one future reminder ("restored-future").
        val sourceStack = openStack(dbName = "crash-src.db", prefsName = "crash-src.preferences_pb")
        sourceStack.db.taskOccurrenceDao().insert(
            sampleOneTimeOccurrence(
                id = "restored-future",
                title = "Restored Future Reminder",
                dueDate = LocalDate.of(2026, 12, 19),
                dueTime = LocalTime.of(15, 0),
            ),
        )
        sourceStack.db.reminderDao().upsert(
            ReminderEntity(
                id = "rem-restored-future",
                occurrenceId = "restored-future",
                leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
                isEnabled = true,
                scheduledTriggerEpochMs = null,
                alarmRequestCode = AlarmRequestCode.forOccurrence("restored-future"),
                scheduleState = ReminderScheduleState.UNSCHEDULED,
                updatedAtEpochMs = 1_000L,
            ),
        )
        val pass = "process-death-recovery-12".toCharArray()
        val encrypted = (sourceStack.backupRepository.createEncryptedBackup(pass) as BackupOperationResult.Success).value

        // Session 1: Target DB has an active OS alarm for "stale-pre-restore" (which will be deleted by Replace).
        val targetDbName = "crash-target.db"
        val targetPrefsName = "crash-target.preferences_pb"
        val session1 = openStack(dbName = targetDbName, prefsName = targetPrefsName)
        val staleOcc = sampleOneTimeOccurrence(
            id = "stale-pre-restore",
            title = "Stale Pre-Restore Task",
            dueDate = LocalDate.of(2026, 12, 19),
            dueTime = LocalTime.of(11, 0),
        )
        session1.db.taskOccurrenceDao().insert(staleOcc)
        val staleReqCode = AlarmRequestCode.forOccurrence(staleOcc.id)
        session1.db.reminderDao().upsert(
            ReminderEntity(
                id = "rem-stale-before",
                occurrenceId = staleOcc.id,
                leadTimeType = ReminderLeadTime.FIFTEEN_MINUTES,
                isEnabled = true,
                scheduledTriggerEpochMs = null,
                alarmRequestCode = staleReqCode,
                scheduleState = ReminderScheduleState.UNSCHEDULED,
                updatedAtEpochMs = 1_000L,
            ),
        )
        session1.reconcileReminders.syncOccurrenceReminder(staleOcc.id)
        val survivingOsAlarm = session1.platformScheduler.scheduledAlarms[staleOcc.id]!!

        // Inject simulated SIGKILL immediately after Room transaction commits and before inline alarm cancellation.
        var simulatedCrashCaught = false
        try {
            session1.backupRepository.restoreEncryptedBackupForFaultInjectionTest(
                encryptedContent = encrypted,
                passphrase = pass,
                onAfterRoomCommit = { throw IllegalStateException("Simulated process death after Room commit") },
            )
        } catch (_: IllegalStateException) {
            simulatedCrashCaught = true
        }
        assertTrue(simulatedCrashCaught)
        // Before restart recovery runs, the obsolete DB row is already gone while the DataStore cleanup journal remains durable.
        assertNull(session1.db.taskOccurrenceDao().getById(staleOcc.id))
        assertNull(session1.db.reminderDao().getByOccurrenceId(staleOcc.id))
        assertEquals(1, session1.prefsRepository.getPendingObsoleteAlarmCancels().size)
        assertTrue(session1.platformScheduler.scheduledAlarms.containsKey(staleOcc.id))
        session1.close()
        openedStacks.remove(session1)

        // Session 2: Restarted process reopens the same Room DB + DataStore files with surviving OS AlarmManager state.
        val session2 = openStack(dbName = targetDbName, prefsName = targetPrefsName)
        session2.platformScheduler.scheduledAlarms[staleOcc.id] = survivingOsAlarm

        // Startup recovery (DaymarkApplication / BootCompletedReceiver) calls reconcileAllReminders().
        session2.reconcileReminders.reconcileAllReminders()

        assertFalse(session2.platformScheduler.scheduledAlarms.containsKey(staleOcc.id))
        assertTrue(session2.platformScheduler.cancelledOccurrenceIds.contains(staleOcc.id))
        assertTrue(session2.platformScheduler.scheduledAlarms.containsKey("restored-future"))
        assertTrue(session2.prefsRepository.getPendingObsoleteAlarmCancels().isEmpty())

        // Idempotent retry produces identical state and zero errors or duplicate entries.
        val cancelsAfterFirstDrain = session2.platformScheduler.cancelledOccurrenceIds.size
        session2.reconcileReminders.reconcileAllReminders()
        assertFalse(session2.platformScheduler.scheduledAlarms.containsKey(staleOcc.id))
        assertTrue(session2.platformScheduler.scheduledAlarms.containsKey("restored-future"))
        assertEquals(cancelsAfterFirstDrain, session2.platformScheduler.cancelledOccurrenceIds.size)
        assertTrue(session2.prefsRepository.getPendingObsoleteAlarmCancels().isEmpty())
    }

    @Test
    fun safeMerge_recurrenceRuleIdentity_reusedNewRemappedAndConflictCases() = runTest(testDispatcher) {
        val stack = openStack()
        // Local R1 has WEEKLY rule "rule-shared" (Monday, interval=2).
        val localR1 = seriesEntity(id = "R1", rootSeriesId = "R1", createdAt = 100L, title = "Local R1")
        val localWeeklyRule = RecurrenceRuleEntity(
            id = "rule-shared",
            seriesId = "R1",
            frequency = RecurrenceFrequency.WEEKLY,
            interval = 2,
            weekdaysMask = 0b0000001,
            dayOfMonth = null,
            isLastDayOfMonth = false,
            startDateLocal = LocalDate.of(2026, 12, 14),
            endDateLocal = null,
            isEnabled = true,
            generatedThroughDateLocal = LocalDate.of(2026, 12, 21),
            updatedAtEpochMs = 1_000L,
        )
        // Local unrelated series occupies id="C1" (so imported child C1 must remap).
        val unrelatedC1 = seriesEntity(id = "C1", rootSeriesId = "C1", createdAt = 999L, title = "Unrelated Local C1")
        stack.db.taskSeriesDao().insertAll(listOf(localR1, unrelatedC1))
        stack.db.recurrenceRuleDao().insert(localWeeklyRule)

        val importedR1ModifiedRule = RecurrenceRuleBackupDto(
            id = "rule-r1-different-id",
            seriesId = "R1",
            frequency = RecurrenceFrequency.DAILY.name,
            interval = 5,
            weekdaysBitmask = 0,
            dayOfMonth = null,
            isLastDayOfMonth = false,
            startDateLocal = "2026-12-18",
            endDateLocal = null,
            isEnabled = false,
            generatedThroughDateLocal = "2026-12-18",
            updatedAtEpochMs = 5_000L,
        )
        // New series S_new whose rule.id collides with local "rule-shared" on R1!
        val importedSNew = seriesEntity(id = "S_new", rootSeriesId = "R1", createdAt = 300L, title = "New Child")
        val importedRuleOnSNewWithCollidingId = ruleEntity("rule-shared", "S_new", LocalDate.of(2026, 12, 22))
        // Colliding child C1 (belongs to R1, createdAt=200L) whose id="C1" collides locally -> remaps to C_alias.
        val importedCollidingC1 = seriesEntity(id = "C1", rootSeriesId = "R1", createdAt = 200L, title = "Imported Child C1")
        val importedRuleOnCollidingC1 = ruleEntity("rule-c1", "C1", LocalDate.of(2026, 12, 24))

        val payload = payloadWith(
            series = listOf(localR1.toBackupDto(), importedSNew.toBackupDto(), importedCollidingC1.toBackupDto()),
            rules = listOf(
                importedR1ModifiedRule,
                importedRuleOnSNewWithCollidingId.toBackupDto(),
                importedRuleOnCollidingC1.toBackupDto(),
            ),
        )

        val pass = "rule-identity-audit-12".toCharArray()
        val encrypted = encryptPayload(payload, pass)

        val first = (stack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value
        assertEquals(2, first.importedRulesCount) // rule for S_new + rule for remapped C1
        assertEquals(1, first.skippedRulesCount) // conflicting rule for reused R1 skipped

        val rules = stack.db.recurrenceRuleDao().getAll()
        assertEquals(3, rules.size)
        // Reused series R1 kept its exact original local rule untouched!
        assertEquals(localWeeklyRule, rules.first { it.seriesId == "R1" })

        // New series S_new received a non-colliding alias ID while local "rule-shared" stayed bound to R1!
        val sNewRule = rules.first { it.seriesId == "S_new" }
        assertNotEquals("rule-shared", sNewRule.id)

        // Remapped child C1 received its rule under its new destination series ID, with zero orphans.
        val remappedC1 = stack.db.taskSeriesDao().getAll().first { it.title == "Imported Child C1" }
        assertNotEquals("C1", remappedC1.id)
        val c1Rule = rules.first { it.seriesId == remappedC1.id }
        assertEquals("rule-c1", c1Rule.id)

        // Reimporting the unchanged backup skips every rule cleanly.
        val repeat = (stack.backupRepository.restoreEncryptedBackup(encrypted, pass, BackupImportMode.SAFE_MERGE)
            as BackupOperationResult.Success).value
        assertEquals(0, repeat.importedRulesCount)
        assertEquals(3, repeat.skippedRulesCount)
        assertEquals(3, stack.db.recurrenceRuleDao().getAll().size)
    }

    private suspend fun seedSplitRecurringFamily(
        stack: StackHarness,
        rootId: String,
        childId: String,
        secondChildId: String? = null,
    ) {
        val rootSeries = seriesEntity(id = rootId, rootSeriesId = rootId, createdAt = 100L)
        val childSeries = seriesEntity(id = childId, rootSeriesId = rootId, createdAt = 200L)
        val seriesList = buildList {
            add(rootSeries)
            add(childSeries)
            if (secondChildId != null) {
                add(seriesEntity(id = secondChildId, rootSeriesId = rootId, createdAt = 300L))
            }
        }
        stack.db.taskSeriesDao().insertAll(seriesList)

        val rules = buildList {
            add(ruleEntity("rule-$rootId", rootId, LocalDate.of(2026, 12, 10), endDate = LocalDate.of(2026, 12, 14)))
            add(ruleEntity("rule-$childId", childId, LocalDate.of(2026, 12, 15)))
            if (secondChildId != null) {
                add(ruleEntity("rule-$secondChildId", secondChildId, LocalDate.of(2026, 12, 20)))
            }
        }
        stack.db.recurrenceRuleDao().insertAll(rules)

        val occs = listOf(
            recurringOcc("occ-$rootId-10", rootId, rootId, LocalDate.of(2026, 12, 10)),
            recurringOcc("occ-$childId-15", childId, rootId, LocalDate.of(2026, 12, 15)),
        )
        stack.db.taskOccurrenceDao().insertAllAbort(occs)
        stack.db.taskEventDao().insertAll(
            occs.map { occ ->
                TaskEventEntity(
                    id = "evt-${occ.id}",
                    occurrenceId = occ.id,
                    seriesId = occ.seriesId,
                    eventType = TaskEventType.CREATED,
                    previousStateJson = null,
                    newStateJson = null,
                    localDateKey = occ.dueDateLocal,
                    occurredAtEpochMs = 1_000L,
                )
            },
        )
    }

    private fun encryptPayload(payload: DaymarkBackupPayload, passphrase: CharArray): String {
        val raw = serializer.serializeWithChecksum(payload)
        return (cryptoManager.encrypt(raw, passphrase) as BackupOperationResult.Success).value
    }

    private fun payloadWith(
        series: List<TaskSeriesBackupDto> = emptyList(),
        rules: List<RecurrenceRuleBackupDto> = emptyList(),
        occurrences: List<TaskOccurrenceBackupDto> = emptyList(),
        events: List<TaskEventBackupDto> = emptyList(),
        reminders: List<ReminderBackupDto> = emptyList(),
        snapshots: List<DailySnapshotBackupDto> = emptyList(),
    ): DaymarkBackupPayload = DaymarkBackupPayload(
        appVersion = "2.4.0",
        exportedAtEpochMs = 1_766_050_000_000L,
        preferences = PreferencesBackupDto(
            themeMode = ThemeMode.SYSTEM.name,
            hapticsEnabled = true,
            notificationsEnabled = true,
            defaultLeadTime = ReminderLeadTime.FIFTEEN_MINUTES.name,
            dailyOverdueSummaryTimeLocal = "08:30",
            soundAndVibrationEnabled = true,
            quickCompleteActionEnabled = true,
            profileDisplayName = "",
            dailyTaskTarget = 6,
            cloudSyncEnabled = false,
        ),
        taskSeries = series,
        recurrenceRules = rules,
        taskOccurrences = occurrences,
        taskEvents = events,
        reminders = reminders,
        dailySnapshots = snapshots,
    )

    private fun seriesEntity(
        id: String,
        rootSeriesId: String,
        createdAt: Long,
        title: String = "Recurring $id",
    ): TaskSeriesEntity = TaskSeriesEntity(
        id = id,
        rootSeriesId = rootSeriesId,
        title = title,
        description = "",
        priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
        startTimeLocal = null,
        endTimeLocal = null,
        dueTimeLocal = null,
        reminderLeadTime = ReminderLeadTime.NONE,
        isActive = true,
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = createdAt,
    )

    private fun ruleEntity(
        id: String,
        seriesId: String,
        startDate: LocalDate,
        endDate: LocalDate? = null,
    ): RecurrenceRuleEntity = RecurrenceRuleEntity(
        id = id,
        seriesId = seriesId,
        frequency = RecurrenceFrequency.DAILY,
        interval = 1,
        weekdaysMask = 0,
        dayOfMonth = null,
        isLastDayOfMonth = false,
        startDateLocal = startDate,
        endDateLocal = endDate,
        isEnabled = true,
        generatedThroughDateLocal = startDate,
        updatedAtEpochMs = 1_000L,
    )

    private fun recurringOcc(
        id: String,
        seriesId: String?,
        rootSeriesId: String?,
        date: LocalDate,
        title: String = "Recurring Task $id",
        detached: Boolean = false,
    ): TaskOccurrenceEntity = TaskOccurrenceEntity(
        id = id,
        seriesId = seriesId,
        rootSeriesId = rootSeriesId,
        occurrenceDateLocal = date,
        title = title,
        description = "",
        priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
        dueDateLocal = date,
        startTimeLocal = null,
        endTimeLocal = null,
        dueTimeLocal = null,
        status = OccurrenceStatus.PENDING,
        isArchived = false,
        archivedAtEpochMs = null,
        preArchiveStatus = null,
        isDetachedFromSeries = detached,
        wasEverOverdue = false,
        completedAtEpochMs = null,
        createdAtEpochMs = 1_500L,
        updatedAtEpochMs = 1_500L,
    )

    private fun sampleOneTimeOccurrence(
        id: String,
        title: String,
        dueDate: LocalDate = LocalDate.of(2026, 12, 18),
        dueTime: LocalTime? = null,
    ): TaskOccurrenceEntity = TaskOccurrenceEntity(
        id = id,
        seriesId = null,
        rootSeriesId = null,
        occurrenceDateLocal = null,
        title = title,
        description = "",
        priority = EisenhowerPriority.IMPORTANT_URGENT,
        dueDateLocal = dueDate,
        startTimeLocal = null,
        endTimeLocal = null,
        dueTimeLocal = dueTime,
        status = OccurrenceStatus.PENDING,
        isArchived = false,
        archivedAtEpochMs = null,
        preArchiveStatus = null,
        isDetachedFromSeries = false,
        wasEverOverdue = false,
        completedAtEpochMs = null,
        createdAtEpochMs = 1_200L,
        updatedAtEpochMs = 1_200L,
    )
}
