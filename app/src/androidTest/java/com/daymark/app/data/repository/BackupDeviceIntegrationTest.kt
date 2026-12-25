package com.daymark.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.datetime.SystemDaymarkTimeProvider
import com.daymark.app.data.backup.BackupCryptoManager
import com.daymark.app.data.backup.BackupSerializer
import com.daymark.app.data.backup.BackupValidator
import com.daymark.app.data.backup.CsvExporter
import com.daymark.app.data.backup.SafeMergeEngine
import com.daymark.app.data.local.database.DatabaseMigrations
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.local.entities.TaskOccurrenceEntity
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.domain.engine.ReminderTriggerCalculator
import com.daymark.app.domain.engine.TaskClassificationEngine
import com.daymark.app.domain.engine.TrackingEngine
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.OccurrenceStatus
import com.daymark.app.domain.model.Reminder
import com.daymark.app.domain.model.TaskOccurrence
import com.daymark.app.domain.notification.AlarmDispatchResult
import com.daymark.app.domain.notification.AlarmScheduleOutcome
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.notification.TaskNotificationPresenter
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class BackupDeviceIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun androidRuntime_pbkdf2AesGcmAndFileBackedRoomReplaceRestore_roundTripsCleanly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcDb = Room.databaseBuilder(
            context,
            DaymarkDatabase::class.java,
            File(tempFolder.root, "device-src.db").absolutePath,
        ).addMigrations(*DatabaseMigrations.ALL_MIGRATIONS).build()
        val dstDb = Room.databaseBuilder(
            context,
            DaymarkDatabase::class.java,
            File(tempFolder.root, "device-dst.db").absolutePath,
        ).addMigrations(*DatabaseMigrations.ALL_MIGRATIONS).build()

        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val srcDs: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "device-src.preferences_pb")
        }
        val dstDs: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.root, "device-dst.preferences_pb")
        }

        try {
            val timeProvider = SystemDaymarkTimeProvider()
            val classificationEngine = TaskClassificationEngine(timeProvider)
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
                override fun showTaskReminderNotification(
                    occurrence: TaskOccurrence,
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

            fun buildRepo(db: DaymarkDatabase, ds: DataStore<Preferences>): BackupRepositoryImpl {
                val taskRepo = TaskRepositoryImpl(
                    db, db.taskOccurrenceDao(), db.taskSeriesDao(), db.recurrenceRuleDao(), db.taskEventDao(), db.reminderDao(),
                )
                val analyticsRepo = AnalyticsRepositoryImpl(db, db.taskEventDao(), db.dailySnapshotDao())
                val reminderRepo = ReminderRepositoryImpl(db.reminderDao())
                val prefsRepo = PreferencesRepositoryImpl(UserPreferencesDataStore(ds))
                return BackupRepositoryImpl(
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
                    reconcileRemindersUseCase = ReconcileRemindersUseCase(
                        taskRepo, reminderRepo, prefsRepo, ReminderTriggerCalculator(timeProvider), noOpScheduler, noOpPresenter, timeProvider,
                    ),
                    reconcileStrictTrackingUseCase = ReconcileStrictTrackingUseCase(
                        taskRepo, analyticsRepo, trackingEngine, timeProvider,
                    ),
                    platformScheduler = noOpScheduler,
                    timeProvider = timeProvider,
                    dispatchers = AppDispatchers(),
                )
            }

            srcDb.taskOccurrenceDao().insert(
                TaskOccurrenceEntity(
                    id = "device-occ-1",
                    seriesId = null,
                    rootSeriesId = null,
                    occurrenceDateLocal = null,
                    title = "Android Crypto Roundtrip Task",
                    description = "Verified on emulator ART",
                    priority = EisenhowerPriority.IMPORTANT_URGENT,
                    dueDateLocal = LocalDate.of(2026, 12, 20),
                    startTimeLocal = null,
                    endTimeLocal = null,
                    dueTimeLocal = null,
                    status = OccurrenceStatus.PENDING,
                    isArchived = false,
                    archivedAtEpochMs = null,
                    preArchiveStatus = null,
                    isDetachedFromSeries = false,
                    wasEverOverdue = false,
                    completedAtEpochMs = null,
                    createdAtEpochMs = 1_000L,
                    updatedAtEpochMs = 1_000L,
                ),
            )
            PreferencesRepositoryImpl(UserPreferencesDataStore(srcDs))
                .updateProfile("Android Device", 7, null)

            val pass = "android-device-pass-12".toCharArray()
            val srcRepo = buildRepo(srcDb, srcDs)
            val dstRepo = buildRepo(dstDb, dstDs)

            val encrypted = (srcRepo.createEncryptedBackup(pass) as BackupOperationResult.Success).value
            val restored = dstRepo.restoreEncryptedBackup(encrypted, pass, BackupImportMode.REPLACE)
            assertTrue(restored is BackupOperationResult.Success)
            assertEquals(1, dstDb.taskOccurrenceDao().getAllOccurrencesIncludingArchived().size)
            assertEquals(
                "Android Crypto Roundtrip Task",
                dstDb.taskOccurrenceDao().getById("device-occ-1")?.title,
            )
            assertEquals(
                "Android Device",
                UserPreferencesDataStore(dstDs).preferencesFlow.first().profileDisplayName,
            )
        } finally {
            srcDb.close()
            dstDb.close()
            dsScope.cancel()
        }
    }
}
