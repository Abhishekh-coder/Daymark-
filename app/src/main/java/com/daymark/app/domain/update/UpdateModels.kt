package com.daymark.app.domain.update

import java.io.File

data class InstalledAppVersion(
    val versionCode: Int,
    val versionName: String,
    val applicationId: String,
)

data class ReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val versionName: String,
    val versionCode: Int,
    val releaseNotes: String,
    val publishedAt: String?,
    val apkFileName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long?,
    val checksumManifestUrl: String,
    val htmlUrl: String?,
)

data class UpdatePreferences(
    val lastCheckEpochMs: Long? = null,
    val dismissedVersionCode: Int? = null,
)

sealed interface UpdateCheckResult {
    data object NoPublicRelease : UpdateCheckResult
    data class UpToDate(val currentVersionName: String, val currentVersionCode: Int) : UpdateCheckResult
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult
    data object NetworkUnavailable : UpdateCheckResult
    data object RateLimited : UpdateCheckResult
    data class ServerError(val code: Int? = null) : UpdateCheckResult
    data class InvalidReleaseMetadata(val reason: String) : UpdateCheckResult
    data object Throttled : UpdateCheckResult
    data object Cancelled : UpdateCheckResult
}

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long?,
    ) : UpdateDownloadState
    data object Verifying : UpdateDownloadState
    data class ReadyToInstall(
        val apkFile: File,
        val sha256Hex: String,
        val release: ReleaseInfo,
    ) : UpdateDownloadState
    data class PermissionRequired(
        val apkFile: File,
        val sha256Hex: String,
        val release: ReleaseInfo,
    ) : UpdateDownloadState
    data class Failed(
        val reason: UpdateFailureReason,
        val message: String,
    ) : UpdateDownloadState
}

enum class UpdateFailureReason {
    NETWORK,
    INSUFFICIENT_STORAGE,
    MISSING_CHECKSUM,
    CHECKSUM_MISMATCH,
    INVALID_APK_IDENTITY,
    SIGNATURE_MISMATCH,
    INSTALLER_ERROR,
}

sealed interface ApkVerificationResult {
    data class Valid(val apkFile: File, val sha256Hex: String) : ApkVerificationResult
    data class Failed(val reason: UpdateFailureReason, val message: String) : ApkVerificationResult
}

sealed interface ApkInstallLaunchResult {
    data object Launched : ApkInstallLaunchResult
    data object PermissionRequired : ApkInstallLaunchResult
    data class Failed(val reason: UpdateFailureReason, val message: String) : ApkInstallLaunchResult
}
