package com.daymark.app.domain.repository

import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupOperationResult
import com.daymark.app.domain.model.BackupPreviewMetadata
import com.daymark.app.domain.model.BackupRestoreReport

interface BackupRepository {
    suspend fun createEncryptedBackup(passphrase: CharArray): BackupOperationResult<String>
    suspend fun inspectEncryptedBackup(envelopeJson: String, passphrase: CharArray): BackupOperationResult<BackupPreviewMetadata>
    suspend fun restoreEncryptedBackup(
        envelopeJson: String,
        passphrase: CharArray,
        mode: BackupImportMode,
    ): BackupOperationResult<BackupRestoreReport>
    suspend fun restoreVerifiedBackup(
        envelopeJson: String,
        passphrase: CharArray,
        mode: BackupImportMode,
    ): BackupOperationResult<BackupRestoreReport> = restoreEncryptedBackup(envelopeJson, passphrase, mode)
    suspend fun clearVerifiedPreviewCache() {}
    suspend fun exportCsv(): BackupOperationResult<String>
}
