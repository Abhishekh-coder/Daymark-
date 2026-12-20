package com.daymark.app.domain.usecase

import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.BackupPreviewMetadata
import com.daymark.app.domain.model.BackupRestoreReport
import com.daymark.app.domain.repository.BackupRepository
import javax.inject.Inject

class CreateEncryptedBackupUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
) {
    suspend operator fun invoke(passphrase: CharArray): BackupOperationResult<String> =
        backupRepository.createEncryptedBackup(passphrase)
}

class InspectEncryptedBackupUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
) {
    suspend operator fun invoke(
        encryptedContent: String,
        passphrase: CharArray,
    ): BackupOperationResult<BackupPreviewMetadata> =
        backupRepository.inspectEncryptedBackup(encryptedContent, passphrase)
}

class RestoreBackupUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
) {
    suspend operator fun invoke(
        encryptedContent: String,
        passphrase: CharArray,
        mode: BackupImportMode,
    ): BackupOperationResult<BackupRestoreReport> =
        backupRepository.restoreEncryptedBackup(encryptedContent, passphrase, mode)

    suspend fun restoreAfterVerifiedPreview(
        encryptedContent: String,
        passphrase: CharArray,
        mode: BackupImportMode,
    ): BackupOperationResult<BackupRestoreReport> =
        backupRepository.restoreVerifiedBackup(encryptedContent, passphrase, mode)

    suspend fun clearVerifiedPreviewCache() {
        backupRepository.clearVerifiedPreviewCache()
    }
}

class ExportCsvUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
) {
    suspend operator fun invoke(): BackupOperationResult<String> =
        backupRepository.exportCsv()
}
