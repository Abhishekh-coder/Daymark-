package com.daymark.app.domain.model

enum class BackupImportMode {
    REPLACE,
    SAFE_MERGE,
}

enum class BackupExportFormat {
    ENCRYPTED_DAYMARK,
    CSV,
}

sealed class BackupError(open val userMessage: String) {
    data object EmptyPassphrase : BackupError("Enter your backup passphrase to decrypt.")
    data class PassphraseTooShort(val minLength: Int) :
        BackupError("Passphrase must be at least $minLength characters long.")
    data object WrongPassphraseOrTampered :
        BackupError("Incorrect passphrase or tampered/corrupted backup metadata.")
    data class UnsupportedFormatOrAlgorithm(val detail: String) :
        BackupError("Unsupported backup format or cryptographic parameters: $detail")
    data class CorruptOrMalformedBackup(val detail: String) :
        BackupError("Backup file could not be parsed: $detail")
    data object ChecksumMismatch :
        BackupError("Backup integrity check (SHA-256) failed. The file may be corrupted.")
    data class InvalidLineageOrSchema(val detail: String) :
        BackupError("Backup validation failed: $detail")
    data class AliasAllocationExhausted(val maxAttempts: Int) :
        BackupError("Could not allocate a unique Safe Merge identifier after $maxAttempts attempts.")
    data class IoFailure(val detail: String) :
        BackupError("File read/write failed: $detail")
}

data class BackupPreviewMetadata(
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAtEpochMs: Long,
    val seriesCount: Int,
    val recurrenceRuleCount: Int,
    val occurrenceCount: Int,
    val eventCount: Int,
    val reminderCount: Int,
    val snapshotCount: Int,
)

data class BackupRestoreReport(
    val mode: BackupImportMode,
    val dataRestored: Boolean,
    val preferencesRestored: Boolean,
    val remindersReconciled: Boolean,
    val alarmPermissionsBlocked: Boolean = false,
    val importedSeriesCount: Int = 0,
    val skippedSeriesCount: Int = 0,
    val importedRulesCount: Int = 0,
    val skippedRulesCount: Int = 0,
    val importedOccurrencesCount: Int = 0,
    val skippedOccurrencesCount: Int = 0,
    val importedEventsCount: Int = 0,
    val skippedEventsCount: Int = 0,
    val importedRemindersCount: Int = 0,
    val skippedRemindersCount: Int = 0,
    val importedSnapshotsCount: Int = 0,
    val skippedSnapshotsCount: Int = 0,
    val warningMessage: String? = null,
) {
    val totalImportedRecords: Int
        get() = importedSeriesCount +
            importedRulesCount +
            importedOccurrencesCount +
            importedEventsCount +
            importedRemindersCount +
            importedSnapshotsCount

    val totalSkippedRecords: Int
        get() = skippedSeriesCount +
            skippedRulesCount +
            skippedOccurrencesCount +
            skippedEventsCount +
            skippedRemindersCount +
            skippedSnapshotsCount
}

sealed interface BackupOperationResult<out T> {
    data class Success<T>(val value: T) : BackupOperationResult<T>
    data class PartialSuccess<T>(val value: T, val warningMessage: String) : BackupOperationResult<T>
    data class Failure(val error: BackupError) : BackupOperationResult<Nothing>
}
