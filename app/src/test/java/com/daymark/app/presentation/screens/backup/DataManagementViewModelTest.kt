package com.daymark.app.presentation.screens.backup

import android.net.Uri
import com.daymark.app.core.sync.NoOpCloudSyncGateway
import com.daymark.app.data.backup.SafDocumentStorage
import com.daymark.app.domain.model.BackupError
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.BackupPreviewMetadata
import com.daymark.app.domain.model.BackupRestoreReport
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.domain.model.UserPreferences
import com.daymark.app.domain.repository.BackupRepository
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.CreateEncryptedBackupUseCase
import com.daymark.app.domain.usecase.ExportCsvUseCase
import com.daymark.app.domain.usecase.InspectEncryptedBackupUseCase
import com.daymark.app.domain.usecase.RestoreBackupUseCase
import com.daymark.app.testutil.FakeDaymarkTimeProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataManagementViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val timeProvider = FakeDaymarkTimeProvider(
        ZonedDateTime.of(2026, 12, 18, 9, 0, 0, 0, ZoneId.of("UTC")),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun safBackupAndCsvFlows_validatePassphraseAndPersistCloudSyncOffState() = runTest(testDispatcher) {
        val writtenFiles = linkedMapOf<Uri, String>()
        val fakeStorage = object : SafDocumentStorage {
            override suspend fun readUtf8Text(uri: Uri): Result<String> =
                writtenFiles[uri]?.let { Result.success(it) } ?: Result.failure(IllegalArgumentException("Missing"))

            override suspend fun writeUtf8Text(uri: Uri, content: String): Result<Unit> {
                writtenFiles[uri] = content
                return Result.success(Unit)
            }
        }
        val fakePrefs = MutableStateFlow(UserPreferences())
        val prefsRepo = object : PreferencesRepository {
            override fun observePreferences(): Flow<UserPreferences> = fakePrefs
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setHapticsEnabled(enabled: Boolean) = Unit
            override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
            override suspend fun setDefaultLeadTime(leadTime: ReminderLeadTime) = Unit
            override suspend fun setDailyOverdueSummaryTime(time: LocalTime) = Unit
            override suspend fun setSoundAndVibrationEnabled(enabled: Boolean) = Unit
            override suspend fun setQuickCompleteActionEnabled(enabled: Boolean) = Unit
            override suspend fun updateProfile(displayName: String, dailyTaskTarget: Int, photoUri: String?) = Unit
            override suspend fun setCloudSyncEnabled(enabled: Boolean) {
                fakePrefs.value = fakePrefs.value.copy(cloudSyncEnabled = enabled)
            }
            override suspend fun replacePreferences(preferences: UserPreferences) {
                fakePrefs.value = preferences
            }
        }
        val fakeBackupRepo = object : BackupRepository {
            override suspend fun createEncryptedBackup(passphrase: CharArray) =
                BackupOperationResult.Success("ENCRYPTED_DAYMARK_DATA")

            override suspend fun inspectEncryptedBackup(encryptedContent: String, passphrase: CharArray) =
                if (String(passphrase) == "bad") {
                    BackupOperationResult.Failure(BackupError.WrongPassphraseOrTampered)
                } else {
                    BackupOperationResult.Success(
                        BackupPreviewMetadata(1, "2.4.0", 1_000L, 1, 1, 3, 5, 1, 2),
                    )
                }

            override suspend fun restoreEncryptedBackup(
                encryptedContent: String,
                passphrase: CharArray,
                mode: BackupImportMode,
            ) = BackupOperationResult.PartialSuccess(
                value = BackupRestoreReport(
                    mode = mode,
                    dataRestored = true,
                    preferencesRestored = false,
                    remindersReconciled = true,
                    importedOccurrencesCount = 3,
                    warningMessage = "Preferences could not be saved.",
                ),
                warningMessage = "Preferences could not be saved.",
            )

            override suspend fun exportCsv() =
                BackupOperationResult.Success("record_type,id\nTASK,1\n")
        }

        val vm = DataManagementViewModel(
            preferencesRepository = prefsRepo,
            cloudSyncGateway = NoOpCloudSyncGateway(),
            safDocumentStorage = fakeStorage,
            createEncryptedBackupUseCase = CreateEncryptedBackupUseCase(fakeBackupRepo),
            inspectEncryptedBackupUseCase = InspectEncryptedBackupUseCase(fakeBackupRepo),
            restoreBackupUseCase = RestoreBackupUseCase(fakeBackupRepo),
            exportCsvUseCase = ExportCsvUseCase(fakeBackupRepo),
            timeProvider = timeProvider,
        )

        val collectJob = backgroundScope.launch { vm.uiState.collect() }

        // Cloud toggle persists and uses NoOpCloudSyncGateway
        vm.onCloudSyncToggle(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.cloudSyncEnabled)
        assertTrue(vm.uiState.value.cloudSyncStatusNote.contains("disabled", ignoreCase = true))

        // SAF Create backup rejects short passphrase then writes on >=12 match
        val backupUri = Uri.parse("content://saf/daymark-backup.daymark")
        vm.onBackupSaveUriSelected(backupUri)
        advanceUntilIdle()
        vm.onCreatePassphraseChanged("short")
        vm.onCreateConfirmPassphraseChanged("short")
        vm.confirmCreateEncryptedBackup()
        advanceUntilIdle()
        assertTrue((vm.uiState.value.dialogState as BackupDialogState.CreatePassphrase).validationError?.contains("12") == true)

        vm.onCreatePassphraseChanged("valid-passphrase-12")
        vm.onCreateConfirmPassphraseChanged("valid-passphrase-12")
        vm.confirmCreateEncryptedBackup()
        advanceUntilIdle()
        assertEquals("ENCRYPTED_DAYMARK_DATA", writtenFiles[backupUri])
        assertEquals("Encrypted backup saved", vm.uiState.value.feedbackBanner?.title)

        // SAF CSV export
        val csvUri = Uri.parse("content://saf/daymark-export.csv")
        vm.onCsvSaveUriSelected(csvUri)
        advanceUntilIdle()
        assertTrue(writtenFiles[csvUri]?.contains("TASK,1") == true)

        // SAF Restore accepts short passphrase ("ok") on inspect and surfaces PartialSuccess clearly
        vm.onRestoreFileSelected(backupUri, BackupImportMode.SAFE_MERGE)
        advanceUntilIdle()
        vm.onDecryptPassphraseChanged("ok")
        vm.inspectBackupWithPassphrase()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.dialogState is BackupDialogState.ConfirmRestore)
        vm.executeConfirmedRestore()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.feedbackBanner?.isWarning == true)
        assertTrue(vm.uiState.value.lastRestoreReport?.dataRestored == true)
        assertFalse(vm.uiState.value.lastRestoreReport?.preferencesRestored == true)
        vm.dismissFeedbackBanner()
        advanceUntilIdle()
        assertNull(vm.uiState.value.feedbackBanner)

        collectJob.cancel()
    }
}
