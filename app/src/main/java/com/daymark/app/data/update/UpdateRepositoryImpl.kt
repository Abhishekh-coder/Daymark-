package com.daymark.app.data.update

import android.content.Context
import android.os.StatFs
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.domain.update.ApkVerificationResult
import com.daymark.app.domain.update.ReleaseInfo
import com.daymark.app.domain.update.UpdateCheckResult
import com.daymark.app.domain.update.UpdateFailureReason
import com.daymark.app.domain.update.UpdatePreferences
import com.daymark.app.domain.update.UpdateRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

object UpdateChecksumParser {
    private val lineRegex = Regex("""^([a-fA-F0-9]{64})\s+\*?(.+)$""")

    fun parseExpectedSha256(manifestContent: String, targetFileName: String): String? {
        val targetBase = File(targetFileName).name
        manifestContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                val match = lineRegex.matchEntire(line) ?: return@forEach
                val hash = match.groupValues[1].lowercase()
                val fileEntry = match.groupValues[2].trim()
                if (fileEntry == targetFileName || File(fileEntry).name == targetBase) {
                    return hash
                }
            }
        return null
    }
}

@Singleton
class UpdateRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: UpdateHttpClient,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val dispatchers: AppDispatchers,
) : UpdateRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    override val updatePreferencesFlow: Flow<UpdatePreferences>
        get() = preferencesDataStore.updatePreferencesFlow

    override suspend fun getUpdatePreferences(): UpdatePreferences =
        preferencesDataStore.getUpdatePreferences()

    override suspend fun recordUpdateCheck(epochMs: Long) {
        preferencesDataStore.recordUpdateCheck(epochMs)
    }

    override suspend fun dismissUpdateVersion(versionCode: Int) {
        preferencesDataStore.dismissUpdateVersion(versionCode)
    }

    override suspend fun fetchLatestRelease(): UpdateCheckResult = withContext(dispatchers.io) {
        try {
            val response = httpClient.getString(GitHubUpdateApiClient.LATEST_RELEASE_URL)
            when (response.code) {
                404 -> return@withContext UpdateCheckResult.NoPublicRelease
                403, 429 -> return@withContext UpdateCheckResult.RateLimited
                in 500..599 -> return@withContext UpdateCheckResult.ServerError(response.code)
                !in 200..299 -> return@withContext UpdateCheckResult.ServerError(response.code)
            }

            val dto = runCatching {
                json.decodeFromString(GitHubReleaseDto.serializer(), response.body)
            }.getOrElse {
                return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                    "Unable to parse GitHub release metadata."
                )
            }

            if (dto.draft || dto.prerelease) {
                return@withContext UpdateCheckResult.NoPublicRelease
            }

            val apkAssets = dto.assets.filter {
                it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.isNotBlank()
            }
            if (apkAssets.size != 1) {
                return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                    if (apkAssets.isEmpty()) "Release has no downloadable APK asset."
                    else "Release has multiple APK assets; refusing ambiguous selection."
                )
            }
            val apkAsset = apkAssets.first()

            val checksumAsset = dto.assets.firstOrNull {
                it.name.equals("SHA256SUMS.txt", ignoreCase = true) &&
                    it.browserDownloadUrl.isNotBlank()
            } ?: return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                "Release is missing the required SHA256SUMS.txt integrity manifest."
            )

            val versionAsset = dto.assets.firstOrNull {
                it.name.equals("version-info.json", ignoreCase = true) &&
                    it.browserDownloadUrl.isNotBlank()
            } ?: return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                "Release is missing the required version-info.json metadata asset."
            )

            val versionResponse = httpClient.getString(versionAsset.browserDownloadUrl)
            if (versionResponse.code in setOf(403, 429)) {
                return@withContext UpdateCheckResult.RateLimited
            }
            if (versionResponse.code !in 200..299) {
                return@withContext UpdateCheckResult.ServerError(versionResponse.code)
            }

            val versionInfo = runCatching {
                json.decodeFromString(ReleaseVersionInfoDto.serializer(), versionResponse.body)
            }.getOrElse {
                return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                    "Unable to parse version-info.json metadata."
                )
            }

            if (versionInfo.versionCode <= 0) {
                return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                    "Release versionCode is missing or invalid."
                )
            }

            if (!versionInfo.applicationId.isNullOrBlank() &&
                versionInfo.applicationId != context.packageName
            ) {
                return@withContext UpdateCheckResult.InvalidReleaseMetadata(
                    "Release application ID does not match this app."
                )
            }

            val resolvedVersionName = versionInfo.versionName.ifBlank {
                dto.tagName.removePrefix("v").ifBlank { dto.name.orEmpty() }
            }

            UpdateCheckResult.UpdateAvailable(
                ReleaseInfo(
                    tagName = dto.tagName,
                    releaseName = dto.name?.takeIf { it.isNotBlank() } ?: "Daymark $resolvedVersionName",
                    versionName = resolvedVersionName,
                    versionCode = versionInfo.versionCode,
                    releaseNotes = dto.body?.trim().orEmpty(),
                    publishedAt = dto.publishedAt,
                    apkFileName = File(apkAsset.name).name,
                    apkDownloadUrl = apkAsset.browserDownloadUrl,
                    apkSizeBytes = apkAsset.size.takeIf { it > 0L },
                    checksumManifestUrl = checksumAsset.browserDownloadUrl,
                    htmlUrl = dto.htmlUrl,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            UpdateCheckResult.InvalidReleaseMetadata(e.message ?: "Unsafe update URL rejected.")
        } catch (_: IOException) {
            UpdateCheckResult.NetworkUnavailable
        }
    }

    override suspend fun downloadAndVerifyRelease(
        release: ReleaseInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
    ): ApkVerificationResult = withContext(dispatchers.io) {
        val updatesDir = updatesDirectory()
        updatesDir.mkdirs()

        val requiredBytes = (release.apkSizeBytes ?: 10L * 1024L * 1024L) + STORAGE_BUFFER_BYTES
        val availableBytes = availableCacheBytes(updatesDir)
        if (availableBytes in 0 until requiredBytes) {
            return@withContext ApkVerificationResult.Failed(
                reason = UpdateFailureReason.INSUFFICIENT_STORAGE,
                message = "Not enough free storage to download this update.",
            )
        }

        clearDirectory(updatesDir)
        val safeFileName = File(release.apkFileName).name
        val tempFile = File(updatesDir, "$safeFileName.part")
        val finalFile = File(updatesDir, safeFileName)

        try {
            val manifestResponse = httpClient.getString(release.checksumManifestUrl)
            if (manifestResponse.code !in 200..299) {
                return@withContext ApkVerificationResult.Failed(
                    reason = UpdateFailureReason.MISSING_CHECKSUM,
                    message = "Could not download the SHA-256 verification file.",
                )
            }

            val expectedSha256 = UpdateChecksumParser.parseExpectedSha256(
                manifestContent = manifestResponse.body,
                targetFileName = safeFileName,
            ) ?: return@withContext ApkVerificationResult.Failed(
                reason = UpdateFailureReason.MISSING_CHECKSUM,
                message = "No matching SHA-256 checksum found for $safeFileName.",
            )

            val actualSha256 = httpClient.downloadToFile(
                url = release.apkDownloadUrl,
                destination = tempFile,
                expectedTotalBytes = release.apkSizeBytes,
                onProgress = onProgress,
            )

            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                return@withContext ApkVerificationResult.Failed(
                    reason = UpdateFailureReason.CHECKSUM_MISMATCH,
                    message = "Downloaded APK failed SHA-256 verification and was discarded.",
                )
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            ApkVerificationResult.Valid(apkFile = finalFile, sha256Hex = actualSha256)
        } catch (e: CancellationException) {
            tempFile.delete()
            finalFile.delete()
            throw e
        } catch (_: SecurityException) {
            tempFile.delete()
            finalFile.delete()
            ApkVerificationResult.Failed(
                reason = UpdateFailureReason.NETWORK,
                message = "Download blocked because the source URL was not trusted.",
            )
        } catch (_: IOException) {
            tempFile.delete()
            finalFile.delete()
            ApkVerificationResult.Failed(
                reason = UpdateFailureReason.NETWORK,
                message = "Download failed. Check your connection and try again.",
            )
        }
    }

    override suspend fun clearDownloadedUpdates() {
        withContext(dispatchers.io) {
            clearDirectory(updatesDirectory())
        }
    }

    override fun getCachedApkIfExists(fileName: String): File? {
        val file = File(updatesDirectory(), File(fileName).name)
        return file.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    private fun updatesDirectory(): File = File(context.cacheDir, UPDATES_SUBDIR)

    private fun clearDirectory(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    private fun availableCacheBytes(dir: File): Long = runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes
    }.getOrDefault(-1L)

    companion object {
        const val UPDATES_SUBDIR = "updates"
        private const val STORAGE_BUFFER_BYTES = 20L * 1024L * 1024L
    }
}
