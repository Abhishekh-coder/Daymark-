package com.daymark.app.presentation.screens.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.core.common.PerfTrace
import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.core.sync.CloudSyncGateway
import com.daymark.app.core.sync.SyncResult
import com.daymark.app.data.backup.BackupCryptoManager
import com.daymark.app.data.backup.SafDocumentStorage
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.BackupPreviewMetadata
import com.daymark.app.domain.model.BackupRestoreReport
import com.daymark.app.domain.repository.PreferencesRepository
import com.daymark.app.domain.usecase.CreateEncryptedBackupUseCase
import com.daymark.app.domain.usecase.ExportCsvUseCase
import com.daymark.app.domain.usecase.InspectEncryptedBackupUseCase
import com.daymark.app.domain.usecase.RestoreBackupUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

sealed interface BackupDialogState {
    data object Hidden : BackupDialogState

    data class CreatePassphrase(
        val targetUri: Uri,
        val passphrase: String = "",
        val confirmPassphrase: String = "",
        val validationError: String? = null,
    ) : BackupDialogState

    data class DecryptPrompt(
        val encryptedContent: String,
        val defaultMode: BackupImportMode,
        val passphrase: String = "",
        val validationError: String? = null,
    ) : BackupDialogState

    data class ConfirmRestore(
        val encryptedContent: String,
        val passphraseChars: CharArray,
        val preview: BackupPreviewMetadata,
        val selectedMode: BackupImportMode,
    ) : BackupDialogState
}

data class BackupFeedbackBanner(
    val title: String,
    val detail: String,
    val isError: Boolean = false,
    val isWarning: Boolean = false,
)

data class DataManagementUiState(
    val cloudSyncEnabled: Boolean = false,
    val cloudSyncStatusNote: String = "Off — app works 100% offline",
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val dialogState: BackupDialogState = BackupDialogState.Hidden,
    val lastRestoreReport: BackupRestoreReport? = null,
    val feedbackBanner: BackupFeedbackBanner? = null,
)

@HiltViewModel
class DataManagementViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val cloudSyncGateway: CloudSyncGateway,
    private val safDocumentStorage: SafDocumentStorage,
    private val createEncryptedBackupUseCase: CreateEncryptedBackupUseCase,
    private val inspectEncryptedBackupUseCase: InspectEncryptedBackupUseCase,
    private val restoreBackupUseCase: RestoreBackupUseCase,
    private val exportCsvUseCase: ExportCsvUseCase,
    private val timeProvider: DaymarkTimeProvider,
) : ViewModel() {

    private val internalState = MutableStateFlow(DataManagementUiState())

    val uiState: StateFlow<DataManagementUiState> = combine(
        preferencesRepository.observePreferences(),
        internalState,
    ) { prefs, local ->
        val cloudStatus = cloudSyncGateway.syncIfEnabled()
        val syncNote = if (prefs.cloudSyncEnabled) {
            when (cloudStatus) {
                SyncResult.Disabled -> "Cloud sync module disabled in offline V1 (preference saved)"
                SyncResult.NotImplemented -> "Optional cloud module not yet installed"
            }
        } else {
            "Off — app works 100% offline"
        }
        local.copy(
            cloudSyncEnabled = prefs.cloudSyncEnabled,
            cloudSyncStatusNote = syncNote,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DataManagementUiState(),
    )

    fun suggestedBackupFileName(): String =
        "daymark-backup-${timeProvider.todayLocal()}.daymark"

    fun suggestedCsvFileName(): String =
        "daymark-export-${timeProvider.todayLocal()}.csv"

    fun onCloudSyncToggle(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setCloudSyncEnabled(enabled)
        }
    }

    fun onBackupSaveUriSelected(uri: Uri?) {
        if (uri == null) return
        internalState.update {
            it.copy(
                dialogState = BackupDialogState.CreatePassphrase(targetUri = uri),
                feedbackBanner = null,
            )
        }
    }

    fun onCreatePassphraseChanged(value: String) {
        internalState.update { state ->
            val dialog = state.dialogState as? BackupDialogState.CreatePassphrase ?: return@update state
            state.copy(
                dialogState = dialog.copy(
                    passphrase = value,
                    validationError = null,
                ),
            )
        }
    }

    fun onCreateConfirmPassphraseChanged(value: String) {
        internalState.update { state ->
            val dialog = state.dialogState as? BackupDialogState.CreatePassphrase ?: return@update state
            state.copy(
                dialogState = dialog.copy(
                    confirmPassphrase = value,
                    validationError = null,
                ),
            )
        }
    }

    fun confirmCreateEncryptedBackup() {
        val dialog = internalState.value.dialogState as? BackupDialogState.CreatePassphrase ?: return
        val minLength = BackupCryptoManager.MIN_CREATION_PASSPHRASE_LENGTH
        if (dialog.passphrase.length < minLength) {
            internalState.update {
                it.copy(
                    dialogState = dialog.copy(
                        validationError = "Passphrase must be at least $minLength characters long.",
                    ),
                )
            }
            return
        }
        if (dialog.passphrase != dialog.confirmPassphrase) {
            internalState.update {
                it.copy(
                    dialogState = dialog.copy(
                        validationError = "Passphrases do not match.",
                    ),
                )
            }
            return
        }

        val passphraseChars = dialog.passphrase.toCharArray()
        val targetUri = dialog.targetUri
        internalState.update {
            it.copy(
                dialogState = BackupDialogState.Hidden,
                isBusy = true,
                busyMessage = "Encrypting local backup with AES-256-GCM…",
                feedbackBanner = null,
            )
        }

        viewModelScope.launch {
            val e2eStartNs = System.nanoTime()
            try {
                when (val result = createEncryptedBackupUseCase(passphraseChars)) {
                    is BackupOperationResult.Failure -> {
                        internalState.update {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                feedbackBanner = BackupFeedbackBanner(
                                    title = "Backup failed",
                                    detail = result.error.userMessage,
                                    isError = true,
                                ),
                            )
                        }
                    }

                    is BackupOperationResult.Success,
                    is BackupOperationResult.PartialSuccess,
                    -> {
                        val encryptedPayload = when (result) {
                            is BackupOperationResult.Success -> result.value
                            is BackupOperationResult.PartialSuccess -> result.value
                            is BackupOperationResult.Failure -> ""
                        }
                        val afterCreateNs = System.nanoTime()
                        val writeResult = safDocumentStorage.writeUtf8Text(targetUri, encryptedPayload)
                        val afterSafNs = System.nanoTime()
                        val e2eMs = PerfTrace.toMs(afterSafNs - e2eStartNs)
                        val createMs = PerfTrace.toMs(afterCreateNs - e2eStartNs)
                        val safWriteMs = PerfTrace.toMs(afterSafNs - afterCreateNs)
                        PerfTrace.logPerf(
                            "BackupCreateE2E",
                            String.format(
                                Locale.US,
                                "createCoreMs=%.2f safWriteMs=%.2f e2eTotalMs=%.2f bytes=%d ok=%s",
                                createMs,
                                safWriteMs,
                                e2eMs,
                                encryptedPayload.length,
                                writeResult.isSuccess,
                            ),
                        )
                        internalState.update { state ->
                            if (writeResult.isSuccess) {
                                state.copy(
                                    isBusy = false,
                                    busyMessage = null,
                                    feedbackBanner = BackupFeedbackBanner(
                                        title = "Encrypted backup saved",
                                        detail = "Your .daymark backup was encrypted and written via Storage Access Framework.",
                                    ),
                                )
                            } else {
                                state.copy(
                                    isBusy = false,
                                    busyMessage = null,
                                    feedbackBanner = BackupFeedbackBanner(
                                        title = "Failed to save backup file",
                                        detail = writeResult.exceptionOrNull()?.message ?: "Storage write failed.",
                                        isError = true,
                                    ),
                                )
                            }
                        }
                    }
                }
            } finally {
                passphraseChars.fill('\u0000')
            }
        }
    }

    fun onCsvSaveUriSelected(uri: Uri?) {
        if (uri == null) return
        internalState.update {
            it.copy(
                isBusy = true,
                busyMessage = "Exporting tasks and daily snapshots to CSV…",
                feedbackBanner = null,
            )
        }
        viewModelScope.launch {
            when (val csvResult = exportCsvUseCase()) {
                is BackupOperationResult.Failure -> {
                    internalState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            feedbackBanner = BackupFeedbackBanner(
                                title = "CSV export failed",
                                detail = csvResult.error.userMessage,
                                isError = true,
                            ),
                        )
                    }
                }

                is BackupOperationResult.Success,
                is BackupOperationResult.PartialSuccess,
                -> {
                    val csvText = when (csvResult) {
                        is BackupOperationResult.Success -> csvResult.value
                        is BackupOperationResult.PartialSuccess -> csvResult.value
                        is BackupOperationResult.Failure -> ""
                    }
                    val writeResult = safDocumentStorage.writeUtf8Text(uri, csvText)
                    internalState.update {
                        if (writeResult.isSuccess) {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                feedbackBanner = BackupFeedbackBanner(
                                    title = "CSV exported",
                                    detail = "Read-only spreadsheet summary exported successfully.",
                                ),
                            )
                        } else {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                feedbackBanner = BackupFeedbackBanner(
                                    title = "Failed to write CSV file",
                                    detail = writeResult.exceptionOrNull()?.message ?: "Storage write failed.",
                                    isError = true,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    fun onRestoreFileSelected(uri: Uri?, defaultMode: BackupImportMode) {
        if (uri == null) return
        internalState.update {
            it.copy(
                isBusy = true,
                busyMessage = "Reading selected backup file…",
                feedbackBanner = null,
            )
        }
        viewModelScope.launch {
            val safStartNs = System.nanoTime()
            val readResult = safDocumentStorage.readUtf8Text(uri)
            val safReadMs = PerfTrace.toMs(System.nanoTime() - safStartNs)
            PerfTrace.logPerf(
                "BackupSafRead",
                String.format(
                    Locale.US,
                    "safReadMs=%.2f bytes=%d ok=%s",
                    safReadMs,
                    readResult.getOrNull()?.length ?: 0,
                    readResult.isSuccess,
                ),
            )
            if (readResult.isFailure) {
                internalState.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = null,
                        feedbackBanner = BackupFeedbackBanner(
                            title = "Could not open file",
                            detail = readResult.exceptionOrNull()?.message ?: "Unable to read selected backup.",
                            isError = true,
                        ),
                    )
                }
                return@launch
            }
            openDecryptPromptForContent(readResult.getOrThrow(), defaultMode)
        }
    }

    fun openDecryptPromptForContent(
        encryptedContent: String,
        defaultMode: BackupImportMode,
    ) {
        internalState.update {
            it.copy(
                isBusy = false,
                busyMessage = null,
                dialogState = BackupDialogState.DecryptPrompt(
                    encryptedContent = encryptedContent,
                    defaultMode = defaultMode,
                ),
            )
        }
    }

    fun onDecryptPassphraseChanged(value: String) {
        internalState.update { state ->
            val dialog = state.dialogState as? BackupDialogState.DecryptPrompt ?: return@update state
            state.copy(
                dialogState = dialog.copy(
                    passphrase = value,
                    validationError = null,
                ),
            )
        }
    }

    fun inspectBackupWithPassphrase() {
        val dialog = internalState.value.dialogState as? BackupDialogState.DecryptPrompt ?: return
        // Accept any non-empty passphrase on restore/import so older valid backups can be opened.
        if (dialog.passphrase.isEmpty()) {
            internalState.update {
                it.copy(
                    dialogState = dialog.copy(
                        validationError = "Enter your backup passphrase to decrypt.",
                    ),
                )
            }
            return
        }

        val passphraseChars = dialog.passphrase.toCharArray()
        internalState.update {
            it.copy(
                isBusy = true,
                busyMessage = "Verifying backup integrity and passphrase…",
                dialogState = BackupDialogState.Hidden,
            )
        }

        viewModelScope.launch {
            val inspectStartNs = System.nanoTime()
            when (val inspectResult = inspectEncryptedBackupUseCase(dialog.encryptedContent, passphraseChars)) {
                is BackupOperationResult.Failure -> {
                    passphraseChars.fill('\u0000')
                    internalState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            dialogState = dialog.copy(
                                validationError = inspectResult.error.userMessage,
                            ),
                        )
                    }
                }

                is BackupOperationResult.PartialSuccess -> {
                    passphraseChars.fill('\u0000')
                    internalState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            feedbackBanner = BackupFeedbackBanner(
                                title = "Inspection failed",
                                detail = inspectResult.warningMessage,
                                isError = true,
                            ),
                        )
                    }
                }

                is BackupOperationResult.Success -> {
                    val inspectTotalMs = PerfTrace.toMs(System.nanoTime() - inspectStartNs)
                    PerfTrace.logPerf(
                        "BackupInspectE2E",
                        String.format(
                            Locale.US,
                            "inspectTotalMs=%.2f tasks=%d events=%d",
                            inspectTotalMs,
                            inspectResult.value.occurrenceCount,
                            inspectResult.value.eventCount,
                        ),
                    )
                    internalState.update {
                        it.copy(
                            isBusy = false,
                            busyMessage = null,
                            dialogState = BackupDialogState.ConfirmRestore(
                                encryptedContent = dialog.encryptedContent,
                                passphraseChars = passphraseChars,
                                preview = inspectResult.value,
                                selectedMode = dialog.defaultMode,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun onImportModeSelected(mode: BackupImportMode) {
        internalState.update { state ->
            val dialog = state.dialogState as? BackupDialogState.ConfirmRestore ?: return@update state
            state.copy(dialogState = dialog.copy(selectedMode = mode))
        }
    }

    fun executeConfirmedRestore() {
        val dialog = internalState.value.dialogState as? BackupDialogState.ConfirmRestore ?: return
        val passphraseChars = dialog.passphraseChars
        internalState.update {
            it.copy(
                dialogState = BackupDialogState.Hidden,
                isBusy = true,
                busyMessage = if (dialog.selectedMode == BackupImportMode.REPLACE) {
                    "Replacing local database and reconciling reminders…"
                } else {
                    "Safe Merging non-conflicting records and reconciling reminders…"
                },
                feedbackBanner = null,
            )
        }

        viewModelScope.launch {
            val restoreStartNs = System.nanoTime()
            try {
                when (
                    val result = restoreBackupUseCase.restoreAfterVerifiedPreview(
                        encryptedContent = dialog.encryptedContent,
                        passphrase = passphraseChars,
                        mode = dialog.selectedMode,
                    )
                ) {
                    is BackupOperationResult.Failure -> {
                        internalState.update {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                feedbackBanner = BackupFeedbackBanner(
                                    title = "Restore failed",
                                    detail = result.error.userMessage,
                                    isError = true,
                                ),
                            )
                        }
                    }

                    is BackupOperationResult.PartialSuccess -> {
                        val report = result.value
                        internalState.update {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                lastRestoreReport = report,
                                feedbackBanner = BackupFeedbackBanner(
                                    title = "Restore partially completed",
                                    detail = result.warningMessage,
                                    isWarning = true,
                                ),
                            )
                        }
                    }

                    is BackupOperationResult.Success -> {
                        val report = result.value
                        val title = if (report.mode == BackupImportMode.REPLACE) {
                            "Full backup restored"
                        } else {
                            "Safe Merge complete"
                        }
                        val detail = buildString {
                            append(
                                "Imported ${report.importedOccurrencesCount} task(s), " +
                                    "${report.importedSeriesCount} series, ${report.importedEventsCount} event(s)",
                            )
                            if (report.totalSkippedRecords > 0) {
                                append(" (${report.totalSkippedRecords} existing/conflicting record(s) skipped)")
                            }
                            report.warningMessage?.let { warning ->
                                append(". $warning")
                            }
                        }
                        val restoreE2EMs = PerfTrace.toMs(System.nanoTime() - restoreStartNs)
                        PerfTrace.logPerf(
                            "BackupRestoreE2E",
                            String.format(Locale.US, "confirmToDoneMs=%.2f mode=%s", restoreE2EMs, dialog.selectedMode),
                        )
                        internalState.update {
                            it.copy(
                                isBusy = false,
                                busyMessage = null,
                                lastRestoreReport = report,
                                feedbackBanner = BackupFeedbackBanner(
                                    title = title,
                                    detail = detail,
                                    isWarning = report.alarmPermissionsBlocked,
                                ),
                            )
                        }
                    }
                }
            } finally {
                passphraseChars.fill('\u0000')
            }
        }
    }

    fun dismissDialog() {
        val current = internalState.value.dialogState
        if (current is BackupDialogState.ConfirmRestore) {
            current.passphraseChars.fill('\u0000')
            viewModelScope.launch { restoreBackupUseCase.clearVerifiedPreviewCache() }
        }
        internalState.update { it.copy(dialogState = BackupDialogState.Hidden) }
    }

    fun dismissFeedbackBanner() {
        internalState.update { it.copy(feedbackBanner = null) }
    }

    override fun onCleared() {
        val current = internalState.value.dialogState
        if (current is BackupDialogState.ConfirmRestore) {
            current.passphraseChars.fill('\u0000')
        }
        super.onCleared()
    }
}
