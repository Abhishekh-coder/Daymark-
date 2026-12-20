package com.daymark.app.domain.update

import kotlinx.coroutines.flow.Flow
import java.io.File

interface UpdateRepository {
    val updatePreferencesFlow: Flow<UpdatePreferences>

    suspend fun getUpdatePreferences(): UpdatePreferences

    suspend fun recordUpdateCheck(epochMs: Long)

    suspend fun dismissUpdateVersion(versionCode: Int)

    suspend fun fetchLatestRelease(): UpdateCheckResult

    suspend fun downloadAndVerifyRelease(
        release: ReleaseInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
    ): ApkVerificationResult

    suspend fun clearDownloadedUpdates()

    fun getCachedApkIfExists(fileName: String): File?
}
