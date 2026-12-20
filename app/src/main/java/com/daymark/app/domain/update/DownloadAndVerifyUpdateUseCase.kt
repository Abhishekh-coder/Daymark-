package com.daymark.app.domain.update

import javax.inject.Inject

class DownloadAndVerifyUpdateUseCase @Inject constructor(
    private val updateRepository: UpdateRepository,
    private val apkInstaller: ApkInstaller,
) {
    suspend operator fun invoke(
        release: ReleaseInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
        onVerifying: () -> Unit,
    ): ApkVerificationResult {
        val downloaded = updateRepository.downloadAndVerifyRelease(
            release = release,
            onProgress = onProgress,
        )
        if (downloaded is ApkVerificationResult.Failed) {
            updateRepository.clearDownloadedUpdates()
            return downloaded
        }
        val validDownload = downloaded as ApkVerificationResult.Valid
        onVerifying()
        val identityCheck = apkInstaller.validateApkForUpdate(
            apkFile = validDownload.apkFile,
            expectedVersionCode = release.versionCode,
        )
        if (identityCheck is ApkVerificationResult.Failed) {
            updateRepository.clearDownloadedUpdates()
            return identityCheck
        }
        return validDownload
    }
}
