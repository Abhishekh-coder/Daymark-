package com.daymark.app.presentation.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.daymark.app.domain.update.ApkInstallLaunchResult
import com.daymark.app.domain.update.ApkInstaller
import com.daymark.app.domain.update.ApkVerificationResult
import com.daymark.app.domain.update.CheckForUpdatesUseCase
import com.daymark.app.domain.update.DownloadAndVerifyUpdateUseCase
import com.daymark.app.domain.update.InstalledAppVersion
import com.daymark.app.domain.update.ReleaseInfo
import com.daymark.app.domain.update.UpdateCheckResult
import com.daymark.app.domain.update.UpdateDownloadState
import com.daymark.app.domain.update.UpdateRepository
import com.daymark.app.domain.update.UpdateVersionComparator
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppUpdateUiState(
    val currentVersionName: String = "",
    val currentVersionCode: Int = 0,
    val isChecking: Boolean = false,
    val statusMessage: String? = null,
    val statusIsError: Boolean = false,
    val availableRelease: ReleaseInfo? = null,
    val showUpdateDialog: Boolean = false,
    val showReleaseDetails: Boolean = false,
    val downloadState: UpdateDownloadState = UpdateDownloadState.Idle,
)

@HiltViewModel
class AppUpdateViewModel @Inject constructor(
    private val checkForUpdatesUseCase: CheckForUpdatesUseCase,
    private val downloadAndVerifyUpdateUseCase: DownloadAndVerifyUpdateUseCase,
    private val updateRepository: UpdateRepository,
    private val apkInstaller: ApkInstaller,
    private val installedAppVersion: InstalledAppVersion,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersionName = installedAppVersion.versionName,
            currentVersionCode = installedAppVersion.versionCode,
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    private val sessionDismissedVersionCodes = mutableSetOf<Int>()
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var pendingInstallApk: File? = null
    private var pendingInstallRelease: ReleaseInfo? = null
    private var pendingInstallSha256: String? = null

    fun onAppLaunchedOrResumed() {
        val pendingFile = pendingInstallApk
        val pendingRelease = pendingInstallRelease
        val pendingSha = pendingInstallSha256
        if (pendingFile != null && pendingRelease != null && pendingSha != null &&
            _uiState.value.downloadState is UpdateDownloadState.PermissionRequired &&
            apkInstaller.canRequestPackageInstalls()
        ) {
            if (pendingFile.exists()) {
                launchVerifiedInstaller(pendingFile, pendingSha, pendingRelease)
                return
            } else {
                clearPendingInstall()
            }
        }
        checkForUpdates(isManual = false)
    }

    fun checkForUpdates(isManual: Boolean) {
        if (checkJob?.isActive == true) return
        if (downloadJob?.isActive == true) return

        checkJob = viewModelScope.launch {
            if (isManual) {
                _uiState.update {
                    it.copy(
                        isChecking = true,
                        statusMessage = null,
                        statusIsError = false,
                    )
                }
            }

            val result = try {
                checkForUpdatesUseCase(isManual = isManual)
            } catch (e: CancellationException) {
                throw e
            }

            when (result) {
                is UpdateCheckResult.Throttled -> {
                    _uiState.update { it.copy(isChecking = false) }
                }

                is UpdateCheckResult.NoPublicRelease -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = null,
                            statusMessage = if (isManual) "No public release available." else it.statusMessage,
                            statusIsError = false,
                        )
                    }
                }

                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = null,
                            statusMessage = if (isManual) "You're using the latest version of Daymark." else it.statusMessage,
                            statusIsError = false,
                        )
                    }
                }

                is UpdateCheckResult.UpdateAvailable -> {
                    val release = result.release
                    val shouldShowPopup = if (isManual) {
                        true
                    } else {
                        val prefs = updateRepository.getUpdatePreferences()
                        UpdateVersionComparator.shouldShowAutomaticPopup(
                            releaseVersionCode = release.versionCode,
                            persistedDismissedVersionCode = prefs.dismissedVersionCode,
                            sessionDismissedVersionCodes = sessionDismissedVersionCodes,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = release,
                            showUpdateDialog = shouldShowPopup || it.showUpdateDialog,
                            statusMessage = if (isManual) "Update available: v${release.versionName}" else it.statusMessage,
                            statusIsError = false,
                        )
                    }
                }

                is UpdateCheckResult.NetworkUnavailable -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = if (isManual) "Couldn't check for updates. Please try again." else it.statusMessage,
                            statusIsError = isManual,
                        )
                    }
                }

                is UpdateCheckResult.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = if (isManual) "Couldn't check for updates. GitHub rate limit reached." else it.statusMessage,
                            statusIsError = isManual,
                        )
                    }
                }

                is UpdateCheckResult.ServerError,
                is UpdateCheckResult.InvalidReleaseMetadata,
                -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            statusMessage = if (isManual) "Couldn't check for updates. Please try again." else it.statusMessage,
                            statusIsError = isManual,
                        )
                    }
                }

                is UpdateCheckResult.Cancelled -> {
                    _uiState.update { it.copy(isChecking = false) }
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        val release = _uiState.value.availableRelease
        if (release != null) {
            sessionDismissedVersionCodes.add(release.versionCode)
            viewModelScope.launch {
                updateRepository.dismissUpdateVersion(release.versionCode)
            }
        }
        _uiState.update {
            it.copy(
                showUpdateDialog = false,
                showReleaseDetails = false,
            )
        }
    }

    fun openReleaseDetails() {
        if (_uiState.value.availableRelease == null) return
        _uiState.update {
            it.copy(
                showUpdateDialog = false,
                showReleaseDetails = true,
            )
        }
    }

    fun closeReleaseDetails() {
        _uiState.update { it.copy(showReleaseDetails = false) }
    }

    fun startUpdateNow() {
        val release = _uiState.value.availableRelease ?: return
        if (downloadJob?.isActive == true) return

        val currentDownload = _uiState.value.downloadState
        if (currentDownload is UpdateDownloadState.ReadyToInstall &&
            currentDownload.release.versionCode == release.versionCode &&
            currentDownload.apkFile.exists()
        ) {
            launchVerifiedInstaller(currentDownload.apkFile, currentDownload.sha256Hex, release)
            return
        }
        if (currentDownload is UpdateDownloadState.PermissionRequired &&
            currentDownload.release.versionCode == release.versionCode &&
            currentDownload.apkFile.exists()
        ) {
            if (apkInstaller.canRequestPackageInstalls()) {
                launchVerifiedInstaller(currentDownload.apkFile, currentDownload.sha256Hex, release)
            } else {
                apkInstaller.openUnknownAppSourcesSettings()
            }
            return
        }

        _uiState.update {
            it.copy(
                showUpdateDialog = true,
                showReleaseDetails = false,
                downloadState = UpdateDownloadState.Downloading(
                    bytesDownloaded = 0L,
                    totalBytes = release.apkSizeBytes,
                ),
            )
        }

        downloadJob = viewModelScope.launch {
            val verification = try {
                downloadAndVerifyUpdateUseCase(
                    release = release,
                    onProgress = { bytes, total ->
                        _uiState.update { state ->
                            if (state.downloadState is UpdateDownloadState.Downloading) {
                                state.copy(
                                    downloadState = UpdateDownloadState.Downloading(
                                        bytesDownloaded = bytes,
                                        totalBytes = total,
                                    )
                                )
                            } else {
                                state
                            }
                        }
                    },
                    onVerifying = {
                        _uiState.update {
                            it.copy(downloadState = UpdateDownloadState.Verifying)
                        }
                    },
                )
            } catch (e: CancellationException) {
                _uiState.update { it.copy(downloadState = UpdateDownloadState.Idle) }
                throw e
            }

            when (verification) {
                is ApkVerificationResult.Valid -> {
                    launchVerifiedInstaller(verification.apkFile, verification.sha256Hex, release)
                }

                is ApkVerificationResult.Failed -> {
                    clearPendingInstall()
                    _uiState.update {
                        it.copy(
                            downloadState = UpdateDownloadState.Failed(
                                reason = verification.reason,
                                message = verification.message,
                            )
                        )
                    }
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        clearPendingInstall()
        viewModelScope.launch {
            updateRepository.clearDownloadedUpdates()
        }
        _uiState.update { it.copy(downloadState = UpdateDownloadState.Idle) }
    }

    fun openInstallPermissionSettings() {
        apkInstaller.openUnknownAppSourcesSettings()
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null, statusIsError = false) }
    }

    private fun launchVerifiedInstaller(apkFile: File, sha256Hex: String, release: ReleaseInfo) {
        when (val result = apkInstaller.launchInstaller(apkFile)) {
            is ApkInstallLaunchResult.Launched -> {
                clearPendingInstall()
                _uiState.update {
                    it.copy(
                        downloadState = UpdateDownloadState.ReadyToInstall(
                            apkFile = apkFile,
                            sha256Hex = sha256Hex,
                            release = release,
                        )
                    )
                }
            }

            is ApkInstallLaunchResult.PermissionRequired -> {
                pendingInstallApk = apkFile
                pendingInstallSha256 = sha256Hex
                pendingInstallRelease = release
                _uiState.update {
                    it.copy(
                        downloadState = UpdateDownloadState.PermissionRequired(
                            apkFile = apkFile,
                            sha256Hex = sha256Hex,
                            release = release,
                        )
                    )
                }
            }

            is ApkInstallLaunchResult.Failed -> {
                clearPendingInstall()
                _uiState.update {
                    it.copy(
                        downloadState = UpdateDownloadState.Failed(
                            reason = result.reason,
                            message = result.message,
                        )
                    )
                }
            }
        }
    }

    private fun clearPendingInstall() {
        pendingInstallApk = null
        pendingInstallRelease = null
        pendingInstallSha256 = null
    }
}
