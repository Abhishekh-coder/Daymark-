package com.daymark.app.data.repository

import androidx.room.withTransaction
import com.daymark.app.BuildConfig
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.core.common.PerfTrace
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.data.backup.BackupCryptoManager
import com.daymark.app.data.backup.BackupSerializer
import com.daymark.app.data.backup.BackupValidator
import com.daymark.app.data.backup.CsvExporter
import com.daymark.app.data.backup.DaymarkBackupPayload
import com.daymark.app.data.backup.SafeMergeEngine
import com.daymark.app.data.backup.toBackupDto
import com.daymark.app.data.backup.toDomain
import com.daymark.app.data.backup.toEntity
import com.daymark.app.data.backup.toUnscheduledEntity
import com.daymark.app.data.local.dao.DailySnapshotDao
import com.daymark.app.data.local.dao.RecurrenceRuleDao
import com.daymark.app.data.local.dao.ReminderDao
import com.daymark.app.data.local.dao.TaskEventDao
import com.daymark.app.data.local.dao.TaskOccurrenceDao
import com.daymark.app.data.local.dao.TaskSeriesDao
import com.daymark.app.data.local.database.DaymarkDatabase
import com.daymark.app.data.local.entities.ReminderEntity
import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.BackupPreviewMetadata
import com.daymark.app.domain.model.BackupRestoreReport
import com.daymark.app.domain.notification.AlarmRequestCode
import com.daymark.app.domain.notification.ReminderPlatformScheduler
import com.daymark.app.domain.repository.BackupRepository
import com.daymark.app.domain.repository.ObsoleteAlarmCancelTarget
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.ReconcileRemindersUseCase
import com.daymark.app.domain.usecase.ReconcileStrictTrackingUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.nio.CharBuffer
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private data class VerifiedInspectionSession(
    val bindingDigestHex: String,
    val payload: DaymarkBackupPayload,
)

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val database: DaymarkDatabase,
    private val taskSeriesDao: TaskSeriesDao,
    private val recurrenceRuleDao: RecurrenceRuleDao,
    private val taskOccurrenceDao: TaskOccurrenceDao,
    private val taskEventDao: TaskEventDao,
    private val reminderDao: ReminderDao,
    private val dailySnapshotDao: DailySnapshotDao,
    private val preferencesRepository: PreferencesRepository,
    private val cryptoManager: BackupCryptoManager,
    private val serializer: BackupSerializer,
    private val validator: BackupValidator,
    private val safeMergeEngine: SafeMergeEngine,
    private val csvExporter: CsvExporter,
    private val reconcileRemindersUseCase: ReconcileRemindersUseCase,
    private val reconcileStrictTrackingUseCase: ReconcileStrictTrackingUseCase,
    private val platformScheduler: ReminderPlatformScheduler,
    private val timeProvider: DaymarkTimeProvider,
    private val dispatchers: AppDispatchers,
) : BackupRepository {

    @Volatile
    private var verifiedSession: VerifiedInspectionSession? = null

    override suspend fun createEncryptedBackup(
        passphrase: CharArray,
    ): BackupOperationResult<String> = withContext(dispatchers.io) {
        if (passphrase.size < BackupCryptoManager.MIN_CREATION_PASSPHRASE_LENGTH) {
            return@withContext BackupOperationResult.Failure(
                BackupError.PassphraseTooShort(BackupCryptoManager.MIN_CREATION_PASSPHRASE_LENGTH),
            )
        }

        try {
            val totalStartNs = System.nanoTime()
            val dbStartNs = System.nanoTime()
            val preferences = preferencesRepository.observePreferences().first()
            val snapshotData = database.withTransaction {
                val series = taskSeriesDao.getAll().map { it.toBackupDto() }
                val rules = recurrenceRuleDao.getAll().map { it.toBackupDto() }
                val occurrences = taskOccurrenceDao.getAllOccurrencesIncludingArchived().map { it.toBackupDto() }
                val events = taskEventDao.getAllEvents().map { it.toBackupDto() }
                val reminders = reminderDao.getAll().map { it.toBackupDto() }
                val snapshots = dailySnapshotDao.getAllSnapshots().map { it.toBackupDto() }
                DaymarkBackupPayload(
                    schemaVersion = DaymarkBackupPayload.CURRENT_PAYLOAD_SCHEMA_VERSION,
                    dbSchemaVersion = DaymarkBackupPayload.CURRENT_DB_SCHEMA_VERSION,
                    appVersion = BuildConfig.VERSION_NAME,
                    exportedAtEpochMs = timeProvider.nowInstantEpochMs(),
                    checksumSha256 = "",
                    preferences = preferences.toBackupDto(),
                    taskSeries = series,
                    recurrenceRules = rules,
                    taskOccurrences = occurrences,
                    taskEvents = events,
                    reminders = reminders,
                    dailySnapshots = snapshots,
                )
            }
            val dbReadMs = PerfTrace.toMs(System.nanoTime() - dbStartNs)

            withContext(dispatchers.default) {
                val serStartNs = System.nanoTime()
                val serialized = serializer.serializeWithChecksum(snapshotData)
                val serializeMs = PerfTrace.toMs(System.nanoTime() - serStartNs)

                when (val encResult = cryptoManager.encryptTimed(serialized, passphrase)) {
                    is BackupOperationResult.Failure -> encResult
                    is BackupOperationResult.PartialSuccess -> BackupOperationResult.Failure(
                        BackupError.IoFailure("Unexpected partial encryption"),
                    )
                    is BackupOperationResult.Success -> {
                        val timed = encResult.value
                        val totalMs = PerfTrace.toMs(System.nanoTime() - totalStartNs)
                        PerfTrace.logPerf(
                            "BackupCreate",
                            String.format(
                                Locale.US,
                                "dbReadMs=%.2f serializeMs=%.2f envelopeMs=%.2f hmacInitMs=%.2f pbkdf2LoopMs=%.2f pbkdf2Ms=%.2f aesGcmMs=%.2f pureCreateMs=%.2f thread=%s tasks=%d events=%d plaintextBytes=%d ciphertextBytes=%d",
                                dbReadMs,
                                serializeMs,
                                timed.envelopeMs,
                                timed.hmacInitMs,
                                timed.pbkdf2LoopMs,
                                timed.pbkdf2Ms,
                                timed.aesGcmMs,
                                totalMs,
                                timed.threadName,
                                snapshotData.taskOccurrences.size,
                                snapshotData.taskEvents.size,
                                serialized.length,
                                timed.value.length,
                            ),
                        )
                        BackupOperationResult.Success(timed.value)
                    }
                }
            }
        } catch (ex: Exception) {
            BackupOperationResult.Failure(
                BackupError.IoFailure(ex.message ?: "Failed to read database for backup"),
            )
        }
    }

    override suspend fun inspectEncryptedBackup(
        encryptedContent: String,
        passphrase: CharArray,
    ): BackupOperationResult<BackupPreviewMetadata> = withContext(dispatchers.io) {
        when (val decoded = decodeAndValidate(encryptedContent, passphrase, logLabel = "BackupInspect")) {
            is BackupOperationResult.Failure -> decoded
            is BackupOperationResult.PartialSuccess -> BackupOperationResult.Failure(
                BackupError.CorruptOrMalformedBackup("Unexpected partial validation result"),
            )
            is BackupOperationResult.Success -> {
                val payload = decoded.value
                verifiedSession = VerifiedInspectionSession(
                    bindingDigestHex = computeSessionBindingHex(encryptedContent, passphrase),
                    payload = payload,
                )
                BackupOperationResult.Success(
                    BackupPreviewMetadata(
                        schemaVersion = payload.schemaVersion,
                        appVersion = payload.appVersion,
                        exportedAtEpochMs = payload.exportedAtEpochMs,
                        seriesCount = payload.taskSeries.size,
                        recurrenceRuleCount = payload.recurrenceRules.size,
                        occurrenceCount = payload.taskOccurrences.size,
                        eventCount = payload.taskEvents.size,
                        reminderCount = payload.reminders.size,
                        snapshotCount = payload.dailySnapshots.size,
                    ),
                )
            }
        }
    }

    override suspend fun restoreEncryptedBackup(
        encryptedContent: String,
        passphrase: CharArray,
        mode: BackupImportMode,
    ): BackupOperationResult<BackupRestoreReport> = withContext(dispatchers.io) {
        val payload = when (val decoded = decodeAndValidate(encryptedContent, passphrase, logLabel = "BackupDecodeForRestore")) {
            is BackupOperationResult.Failure -> return@withContext decoded
            is BackupOperationResult.PartialSuccess -> return@withContext BackupOperationResult.Failure(
                BackupError.CorruptOrMalformedBackup("Unexpected partial validation result"),
            )
            is BackupOperationResult.Success -> decoded.value
        }

        when (mode) {
            BackupImportMode.REPLACE -> executeReplaceRestore(payload)
            BackupImportMode.SAFE_MERGE -> executeSafeMerge(payload)
        }
    }

    override suspend fun restoreVerifiedBackup(
        envelopeJson: String,
        passphrase: CharArray,
        mode: BackupImportMode,
    ): BackupOperationResult<BackupRestoreReport> = withContext(dispatchers.io) {
        val cached = verifiedSession
        val requestDigest = computeSessionBindingHex(envelopeJson, passphrase)
        val payload = if (
            cached != null &&
            MessageDigest.isEqual(
                cached.bindingDigestHex.toByteArray(Charsets.UTF_8),
                requestDigest.toByteArray(Charsets.UTF_8),
            )
        ) {
            verifiedSession = null
            PerfTrace.logPerf("BackupRestoreDecode", "reusedVerifiedSession=true pbkdf2Ms=0.00")
            cached.payload
        } else {
            verifiedSession = null
            when (val decoded = decodeAndValidate(envelopeJson, passphrase, logLabel = "BackupDecodeForRestore")) {
                is BackupOperationResult.Failure -> return@withContext decoded
                is BackupOperationResult.PartialSuccess -> return@withContext BackupOperationResult.Failure(
                    BackupError.CorruptOrMalformedBackup("Unexpected partial validation result"),
                )
                is BackupOperationResult.Success -> decoded.value
            }
        }

        when (mode) {
            BackupImportMode.REPLACE -> executeReplaceRestore(payload)
            BackupImportMode.SAFE_MERGE -> executeSafeMerge(payload)
        }
    }

    override suspend fun clearVerifiedPreviewCache() {
        verifiedSession = null
    }

    override suspend fun exportCsv(): BackupOperationResult<String> = withContext(dispatchers.io) {
        try {
            val (occurrences, snapshots) = database.withTransaction {
                taskOccurrenceDao.getAllOccurrencesIncludingArchived() to
                    dailySnapshotDao.getAllSnapshots()
            }
            BackupOperationResult.Success(csvExporter.export(occurrences, snapshots))
        } catch (ex: Exception) {
            BackupOperationResult.Failure(
                BackupError.IoFailure(ex.message ?: "Failed to export CSV"),
            )
        }
    }

    private suspend fun executeReplaceRestore(
        payload: DaymarkBackupPayload,
        onAfterRoomCommitForTest: (() -> Unit)? = null,
    ): BackupOperationResult<BackupRestoreReport> = executeReplaceRestoreInternal(payload, onAfterRoomCommitForTest)

    internal suspend fun restoreEncryptedBackupForFaultInjectionTest(
        encryptedContent: String,
        passphrase: CharArray,
        onAfterRoomCommit: () -> Unit,
    ): BackupOperationResult<BackupRestoreReport> = withContext(dispatchers.io) {
        when (val decoded = decodeAndValidate(encryptedContent, passphrase)) {
            is BackupOperationResult.Failure -> decoded
            is BackupOperationResult.PartialSuccess -> BackupOperationResult.Failure(
                BackupError.CorruptOrMalformedBackup("Unexpected partial validation result"),
            )
            is BackupOperationResult.Success -> executeReplaceRestore(
                payload = decoded.value,
                onAfterRoomCommitForTest = onAfterRoomCommit,
            )
        }
    }

    private suspend fun executeReplaceRestoreInternal(
        payload: DaymarkBackupPayload,
        onAfterRoomCommitForTest: (() -> Unit)? = null,
    ): BackupOperationResult<BackupRestoreReport> {
        val replaceStartNs = System.nanoTime()
        val seriesEntities = payload.taskSeries.map { it.toEntity() }
        val ruleEntities = payload.recurrenceRules.map { it.toEntity() }
        val occurrenceEntities = payload.taskOccurrences.map { it.toEntity() }
        val eventEntities = payload.taskEvents.map { it.toEntity() }
        val reminderEntities = payload.reminders.map { rem ->
            rem.toUnscheduledEntity(alarmRequestCodeOverride = AlarmRequestCode.forOccurrence(rem.occurrenceId))
        }
        val snapshotEntities = payload.dailySnapshots.map { it.toEntity() }

        // Persist pre-restore alarm identities BEFORE deleting rows in Room so a crash right after
        // Room commit cannot leave orphaned PendingIntents stranded in AlarmManager across restarts.
        val preRestoreTargets = try {
            database.withTransaction { reminderDao.getAll() }.map { rem ->
                ObsoleteAlarmCancelTarget(
                    occurrenceId = rem.occurrenceId,
                    alarmRequestCode = rem.alarmRequestCode,
                )
            }
        } catch (ex: Exception) {
            return BackupOperationResult.Failure(
                BackupError.IoFailure("Failed to inspect existing reminders before restore: ${ex.message}"),
            )
        }

        if (preRestoreTargets.isNotEmpty()) {
            try {
                preferencesRepository.enqueuePendingObsoleteAlarmCancels(preRestoreTargets)
            } catch (ex: Exception) {
                return BackupOperationResult.Failure(
                    BackupError.IoFailure("Failed to persist pre-restore alarm cleanup journal: ${ex.message}"),
                )
            }
        }

        val dbStartNs = System.nanoTime()
        try {
            database.withTransaction {
                reminderDao.deleteAll()
                taskEventDao.deleteAll()
                taskOccurrenceDao.deleteAll()
                recurrenceRuleDao.deleteAll()
                taskSeriesDao.deleteAll()
                dailySnapshotDao.deleteAll()

                if (seriesEntities.isNotEmpty()) taskSeriesDao.insertAll(seriesEntities)
                if (ruleEntities.isNotEmpty()) recurrenceRuleDao.insertAll(ruleEntities)
                if (occurrenceEntities.isNotEmpty()) taskOccurrenceDao.insertAllAbort(occurrenceEntities)
                if (eventEntities.isNotEmpty()) taskEventDao.insertAll(eventEntities)
                if (reminderEntities.isNotEmpty()) reminderDao.upsertAll(reminderEntities)
                if (snapshotEntities.isNotEmpty()) dailySnapshotDao.upsertAll(snapshotEntities)
            }
        } catch (ex: Exception) {
            // Room rolled back; reconcile existing Room reminders and clear the cleanup journal.
            if (preRestoreTargets.isNotEmpty()) {
                runCatching { reconcileRemindersUseCase.reconcileAllReminders() }
            }
            return BackupOperationResult.Failure(
                BackupError.IoFailure("Database restore failed and was rolled back: ${ex.message}"),
            )
        }

        val dbWriteMs = PerfTrace.toMs(System.nanoTime() - dbStartNs)
        onAfterRoomCommitForTest?.invoke()

        // Room transaction is committed. Drain obsolete alarms, update DataStore, and reconcile active reminders.
        val drainStartNs = System.nanoTime()
        val drainOk = runCatching {
            reconcileRemindersUseCase.drainPendingObsoleteAlarmCancels()
        }.isSuccess
        val drainMs = PerfTrace.toMs(System.nanoTime() - drainStartNs)

        val prefsStartNs = System.nanoTime()
        val prefsRestored = runCatching {
            preferencesRepository.replacePreferences(payload.preferences.toDomain())
        }.isSuccess
        val prefsMs = PerfTrace.toMs(System.nanoTime() - prefsStartNs)

        val recStartNs = System.nanoTime()
        val allReconcileOk = runCatching {
            reconcileRemindersUseCase.reconcileAllReminders()
        }.isSuccess
        val reconcileMs = PerfTrace.toMs(System.nanoTime() - recStartNs)
        val remindersReconciled = drainOk && allReconcileOk
        val totalReplaceMs = PerfTrace.toMs(System.nanoTime() - replaceStartNs)
        PerfTrace.logPerf(
            "BackupReplaceWrite",
            String.format(
                Locale.US,
                "dbWriteMs=%.2f drainObsoleteMs=%.2f prefsMs=%.2f reconcileMs=%.2f totalReplaceMs=%.2f tasks=%d events=%d",
                dbWriteMs,
                drainMs,
                prefsMs,
                reconcileMs,
                totalReplaceMs,
                occurrenceEntities.size,
                eventEntities.size,
            ),
        )

        val currentPrefs = runCatching { preferencesRepository.observePreferences().first() }
            .getOrElse { payload.preferences.toDomain() }
        val permissionsBlocked = hasBlockedAlarmPermissions(
            notificationsEnabledInPrefs = currentPrefs.notificationsEnabled,
            hasEnabledReminders = reminderEntities.any { it.isEnabled },
        )

        val warnings = buildList {
            if (!prefsRestored) {
                add("Tasks and analytics were restored, but preferences could not be saved.")
            }
            if (!remindersReconciled) {
                add("Reminders could not be rescheduled automatically and will retry on next launch.")
            } else if (permissionsBlocked) {
                add("Backup restored, but notification or exact-alarm permissions need attention in Notification Settings.")
            }
        }
        val warningText = warnings.takeIf { it.isNotEmpty() }?.joinToString(" ")

        val report = BackupRestoreReport(
            mode = BackupImportMode.REPLACE,
            dataRestored = true,
            preferencesRestored = prefsRestored,
            remindersReconciled = remindersReconciled,
            alarmPermissionsBlocked = permissionsBlocked,
            importedSeriesCount = seriesEntities.size,
            importedRulesCount = ruleEntities.size,
            importedOccurrencesCount = occurrenceEntities.size,
            importedEventsCount = eventEntities.size,
            importedRemindersCount = reminderEntities.size,
            importedSnapshotsCount = snapshotEntities.size,
            warningMessage = warningText,
        )

        return if (!prefsRestored || !remindersReconciled) {
            BackupOperationResult.PartialSuccess(
                value = report,
                warningMessage = warningText ?: "Restore completed with warnings.",
            )
        } else {
            BackupOperationResult.Success(report)
        }
    }

    private suspend fun executeSafeMerge(
        payload: DaymarkBackupPayload,
    ): BackupOperationResult<BackupRestoreReport> {
        var datesToRefresh = emptySet<LocalDate>()
        var plan: SafeMergeEngine.SafeMergePlan? = null
        var mergeFailure: BackupError? = null

        val dbStartNs = System.nanoTime()
        try {
            database.withTransaction {
                val existingSeries = taskSeriesDao.getAll()
                val existingRules = recurrenceRuleDao.getAll()
                val existingOccurrences = taskOccurrenceDao.getAllOccurrencesIncludingArchived()
                val existingEvents = taskEventDao.getAllEvents()
                val existingReminders = reminderDao.getAll()
                val existingSnapshots = dailySnapshotDao.getAllSnapshots()

                when (
                    val planResult = safeMergeEngine.buildPlan(
                        payload = payload,
                        existingSeries = existingSeries,
                        existingRules = existingRules,
                        existingOccurrences = existingOccurrences,
                        existingEvents = existingEvents,
                        existingReminders = existingReminders,
                        existingSnapshots = existingSnapshots,
                    )
                ) {
                    is BackupOperationResult.Failure -> {
                        mergeFailure = planResult.error
                        return@withTransaction
                    }
                    is BackupOperationResult.PartialSuccess -> {
                        mergeFailure = BackupError.AliasAllocationExhausted(SafeMergeEngine.DEFAULT_MAX_ALIAS_ATTEMPTS)
                        return@withTransaction
                    }
                    is BackupOperationResult.Success -> {
                        val resolvedPlan = planResult.value
                        plan = resolvedPlan

                        if (resolvedPlan.seriesToInsert.isNotEmpty()) {
                            taskSeriesDao.insertAll(resolvedPlan.seriesToInsert)
                        }
                        if (resolvedPlan.rulesToInsert.isNotEmpty()) {
                            recurrenceRuleDao.insertAll(resolvedPlan.rulesToInsert)
                        }
                        if (resolvedPlan.occurrencesToInsert.isNotEmpty()) {
                            taskOccurrenceDao.insertAllAbort(resolvedPlan.occurrencesToInsert)
                        }
                        if (resolvedPlan.eventsToInsert.isNotEmpty()) {
                            taskEventDao.insertAll(resolvedPlan.eventsToInsert)
                        }
                        if (resolvedPlan.remindersToInsert.isNotEmpty()) {
                            reminderDao.upsertAll(resolvedPlan.remindersToInsert)
                        }
                        if (resolvedPlan.snapshotsToInsert.isNotEmpty()) {
                            dailySnapshotDao.upsertAll(resolvedPlan.snapshotsToInsert)
                        }

                        val existingSnapshotDates = existingSnapshots.mapTo(mutableSetOf()) { it.dateLocal }
                        datesToRefresh = resolvedPlan.newlyImportedOccurrenceDates
                            .filter { it in existingSnapshotDates }
                            .toSet()
                    }
                }
            }
        } catch (ex: Exception) {
            return BackupOperationResult.Failure(
                BackupError.IoFailure("Safe Merge failed and was rolled back: ${ex.message}"),
            )
        }

        mergeFailure?.let { return BackupOperationResult.Failure(it) }
        val committedPlan = plan ?: return BackupOperationResult.Failure(
            BackupError.IoFailure("Safe Merge did not produce a plan."),
        )
        val dbMergeMs = PerfTrace.toMs(System.nanoTime() - dbStartNs)

        val snapStartNs = System.nanoTime()
        if (datesToRefresh.isNotEmpty()) {
            runCatching {
                reconcileStrictTrackingUseCase.refreshSnapshotsForDates(datesToRefresh)
            }
        }
        val snapMs = PerfTrace.toMs(System.nanoTime() - snapStartNs)

        val recStartNs = System.nanoTime()
        val remindersReconciled = runCatching {
            reconcileRemindersUseCase.reconcileAllReminders()
        }.isSuccess
        val reconcileMs = PerfTrace.toMs(System.nanoTime() - recStartNs)
        PerfTrace.logPerf(
            "BackupSafeMergeWrite",
            String.format(
                Locale.US,
                "dbMergeMs=%.2f snapshotRefreshMs=%.2f reconcileMs=%.2f totalMergeMs=%.2f importedTasks=%d",
                dbMergeMs,
                snapMs,
                reconcileMs,
                PerfTrace.toMs(System.nanoTime() - dbStartNs),
                committedPlan.occurrencesToInsert.size,
            ),
        )

        val currentPrefs = runCatching { preferencesRepository.observePreferences().first() }.getOrNull()
        val permissionsBlocked = if (currentPrefs != null) {
            hasBlockedAlarmPermissions(
                notificationsEnabledInPrefs = currentPrefs.notificationsEnabled,
                hasEnabledReminders = committedPlan.remindersToInsert.any { it.isEnabled },
            )
        } else {
            false
        }

        val warningText = buildList {
            if (!remindersReconciled) {
                add("Records merged, but reminders could not be rescheduled automatically.")
            } else if (permissionsBlocked) {
                add("Records merged, but notification or exact-alarm permissions need attention.")
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(" ")

        // Safe Merge intentionally preserves the current device's UserPreferences.
        val report = committedPlan.toReport(
            preferencesRestored = true,
            remindersReconciled = remindersReconciled,
            alarmPermissionsBlocked = permissionsBlocked,
            warningMessage = warningText,
        )

        return if (!remindersReconciled) {
            BackupOperationResult.PartialSuccess(
                value = report,
                warningMessage = warningText ?: "Merge completed with warnings.",
            )
        } else {
            BackupOperationResult.Success(report)
        }
    }

    private suspend fun decodeAndValidate(
        encryptedContent: String,
        passphrase: CharArray,
        logLabel: String = "BackupInspect",
    ): BackupOperationResult<DaymarkBackupPayload> = withContext(dispatchers.default) {
        val totalStartNs = System.nanoTime()
        val timedDecrypt = when (val decryptResult = cryptoManager.decryptTimed(encryptedContent, passphrase)) {
            is BackupOperationResult.Failure -> return@withContext decryptResult
            is BackupOperationResult.PartialSuccess -> return@withContext BackupOperationResult.Failure(
                BackupError.WrongPassphraseOrTampered,
            )
            is BackupOperationResult.Success -> decryptResult.value
        }

        val deserStartNs = System.nanoTime()
        val payload = when (val parseResult = serializer.deserializeAndVerifyChecksum(timedDecrypt.value)) {
            is BackupOperationResult.Failure -> return@withContext parseResult
            is BackupOperationResult.PartialSuccess -> return@withContext BackupOperationResult.Failure(
                BackupError.CorruptOrMalformedBackup("Unexpected partial parse"),
            )
            is BackupOperationResult.Success -> parseResult.value
        }
        val deserMs = PerfTrace.toMs(System.nanoTime() - deserStartNs)

        val valStartNs = System.nanoTime()
        val validationError = validator.validate(payload)
        val valMs = PerfTrace.toMs(System.nanoTime() - valStartNs)
        if (validationError != null) {
            return@withContext BackupOperationResult.Failure(validationError)
        }

        val totalMs = PerfTrace.toMs(System.nanoTime() - totalStartNs)
        PerfTrace.logPerf(
            logLabel,
            String.format(
                Locale.US,
                "envelopeMs=%.2f hmacInitMs=%.2f pbkdf2LoopMs=%.2f pbkdf2Ms=%.2f aesGcmMs=%.2f deserializeChecksumMs=%.2f validateMs=%.2f pureDecryptValidateMs=%.2f thread=%s tasks=%d events=%d envelopeBytes=%d",
                timedDecrypt.envelopeMs,
                timedDecrypt.hmacInitMs,
                timedDecrypt.pbkdf2LoopMs,
                timedDecrypt.pbkdf2Ms,
                timedDecrypt.aesGcmMs,
                deserMs,
                valMs,
                totalMs,
                timedDecrypt.threadName,
                payload.taskOccurrences.size,
                payload.taskEvents.size,
                encryptedContent.length,
            ),
        )
        BackupOperationResult.Success(payload)
    }

    private fun computeSessionBindingHex(envelopeJson: String, passphrase: CharArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(envelopeJson.toByteArray(Charsets.UTF_8))
        md.update(0)
        val charBuf = CharBuffer.wrap(passphrase)
        val passBytes = Charsets.UTF_8.encode(charBuf)
        val rawPass = ByteArray(passBytes.remaining())
        passBytes.get(rawPass)
        md.update(rawPass)
        rawPass.fill(0)
        return md.digest().joinToString(separator = "") { b -> "%02x".format(b) }
    }

    private fun hasBlockedAlarmPermissions(
        notificationsEnabledInPrefs: Boolean,
        hasEnabledReminders: Boolean,
    ): Boolean {
        if (!hasEnabledReminders) return false
        val status = platformScheduler.getPermissionStatusSnapshot(notificationsEnabledInPrefs)
        return !status.hasPostNotificationsPermission || !status.canScheduleExactAlarms
    }
}
