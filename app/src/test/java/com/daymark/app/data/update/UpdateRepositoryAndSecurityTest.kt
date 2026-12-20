package com.daymark.app.data.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.daymark.app.core.common.AppDispatchers
import com.daymark.app.data.preferences.UserPreferencesDataStore
import com.daymark.app.domain.update.ApkVerificationResult
import com.daymark.app.domain.update.ReleaseInfo
import com.daymark.app.domain.update.UpdateCheckResult
import com.daymark.app.domain.update.UpdateFailureReason
import com.daymark.app.domain.update.UpdatePreferences
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateRepositoryAndSecurityTest {

    private lateinit var context: Context
    private lateinit var prefs: UserPreferencesDataStore
    private lateinit var dispatchers: AppDispatchers

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val updatesDir = File(context.cacheDir, UpdateRepositoryImpl.UPDATES_SUBDIR)
        updatesDir.deleteRecursively()
        updatesDir.mkdirs()
        ShadowStatFs.reset()
        ShadowStatFs.registerStats(updatesDir.absolutePath, 1024 * 1024, 512 * 1024, 512 * 1024)
        ShadowStatFs.registerStats(context.cacheDir.absolutePath, 1024 * 1024, 512 * 1024, 512 * 1024)
        prefs = mockk(relaxed = true)
        coEvery { prefs.updatePreferencesFlow } returns flowOf(UpdatePreferences())
        coEvery { prefs.getUpdatePreferences() } returns UpdatePreferences()
        dispatchers = AppDispatchers(
            io = Dispatchers.Unconfined,
            default = Dispatchers.Unconfined,
            main = Dispatchers.Unconfined,
        )
    }

    @Test
    fun `no published release 404 returns NoPublicRelease`() = runTest {
        val repo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    GitHubUpdateApiClient.LATEST_RELEASE_URL to HttpResponseData(404, "{}")
                )
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )

        assertEquals(UpdateCheckResult.NoPublicRelease, repo.fetchLatestRelease())
    }

    @Test
    fun `draft and prerelease payloads are ignored`() = runTest {
        val draftJson = """
            {"tag_name":"v2.4.1","draft":true,"prerelease":false,"assets":[]}
        """.trimIndent()
        val repo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    GitHubUpdateApiClient.LATEST_RELEASE_URL to HttpResponseData(200, draftJson)
                )
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )
        assertEquals(UpdateCheckResult.NoPublicRelease, repo.fetchLatestRelease())
    }

    @Test
    fun `network failure rate limit and server error map accurately`() = runTest {
        val offlineRepo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(throwOnGet = IOException("offline")),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )
        assertEquals(UpdateCheckResult.NetworkUnavailable, offlineRepo.fetchLatestRelease())

        val rateLimitRepo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    GitHubUpdateApiClient.LATEST_RELEASE_URL to HttpResponseData(403, "rate limit")
                )
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )
        assertEquals(UpdateCheckResult.RateLimited, rateLimitRepo.fetchLatestRelease())

        val serverErrorRepo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    GitHubUpdateApiClient.LATEST_RELEASE_URL to HttpResponseData(503, "down")
                )
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )
        assertEquals(UpdateCheckResult.ServerError(503), serverErrorRepo.fetchLatestRelease())
    }

    @Test
    fun `missing apk asset or missing version-info returns InvalidReleaseMetadata`() = runTest {
        val noApkJson = """
            {
              "tag_name":"v2.4.1",
              "name":"Daymark 2.4.1",
              "draft":false,
              "prerelease":false,
              "assets":[
                {"name":"SHA256SUMS.txt","size":100,"browser_download_url":"https://github.com/a/SHA256SUMS.txt"},
                {"name":"version-info.json","size":50,"browser_download_url":"https://github.com/a/version-info.json"}
              ]
            }
        """.trimIndent()
        val repo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    GitHubUpdateApiClient.LATEST_RELEASE_URL to HttpResponseData(200, noApkJson)
                )
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )
        assertTrue(repo.fetchLatestRelease() is UpdateCheckResult.InvalidReleaseMetadata)
    }

    @Test
    fun `valid release with version-info parses release metadata correctly`() = runTest {
        val releaseJson = """
            {
              "tag_name":"v2.4.2",
              "name":"Daymark 2.4.2",
              "body":"Fixes and improvements.",
              "draft":false,
              "prerelease":false,
              "published_at":"2026-12-21T10:00:00Z",
              "html_url":"https://github.com/Abhishekh-coder/Daymark-/releases/tag/v2.4.2",
              "assets":[
                {"name":"Daymark-2.4.2.apk","size":2500000,"browser_download_url":"https://github.com/Abhishekh-coder/Daymark-/releases/download/v2.4.2/Daymark-2.4.2.apk"},
                {"name":"SHA256SUMS.txt","size":90,"browser_download_url":"https://github.com/Abhishekh-coder/Daymark-/releases/download/v2.4.2/SHA256SUMS.txt"},
                {"name":"version-info.json","size":60,"browser_download_url":"https://github.com/Abhishekh-coder/Daymark-/releases/download/v2.4.2/version-info.json"}
              ]
            }
        """.trimIndent()
        val versionJson = """{"versionName":"2.4.2","versionCode":242,"applicationId":"${context.packageName}"}"""
        val repo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    GitHubUpdateApiClient.LATEST_RELEASE_URL to HttpResponseData(200, releaseJson),
                    "https://github.com/Abhishekh-coder/Daymark-/releases/download/v2.4.2/version-info.json" to HttpResponseData(200, versionJson),
                )
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )

        val result = repo.fetchLatestRelease() as UpdateCheckResult.UpdateAvailable
        assertEquals(242, result.release.versionCode)
        assertEquals("2.4.2", result.release.versionName)
        assertEquals("Daymark-2.4.2.apk", result.release.apkFileName)
        assertEquals("Fixes and improvements.", result.release.releaseNotes)
    }

    @Test
    fun `checksum mismatch deletes temp APK and fails cleanly`() = runTest {
        val payload = "tampered-apk-bytes".toByteArray()
        val wrongHash = "0".repeat(64)
        val release = sampleRelease()
        val repo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    release.checksumManifestUrl to HttpResponseData(200, "$wrongHash  ${release.apkFileName}\n")
                ),
                downloadBytes = payload,
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )

        val result = repo.downloadAndVerifyRelease(release) { _, _ -> }
        assertTrue(result is ApkVerificationResult.Failed)
        assertEquals(UpdateFailureReason.CHECKSUM_MISMATCH, (result as ApkVerificationResult.Failed).reason)
        assertNull(repo.getCachedApkIfExists(release.apkFileName))
        assertFalse(File(context.cacheDir, "${UpdateRepositoryImpl.UPDATES_SUBDIR}/${release.apkFileName}.part").exists())
    }

    @Test
    fun `matching checksum saves verified APK`() = runTest {
        val payload = "valid-apk-bytes".toByteArray()
        val validHash = sha256Hex(payload)
        val release = sampleRelease()
        val repo = UpdateRepositoryImpl(
            context = context,
            httpClient = FakeUpdateHttpClient(
                stringResponses = mapOf(
                    release.checksumManifestUrl to HttpResponseData(200, "$validHash *${release.apkFileName}\n")
                ),
                downloadBytes = payload,
            ),
            preferencesDataStore = prefs,
            dispatchers = dispatchers,
        )

        val result = repo.downloadAndVerifyRelease(release) { _, _ -> }
        assertTrue(result is ApkVerificationResult.Valid)
        val valid = result as ApkVerificationResult.Valid
        assertEquals(validHash, valid.sha256Hex)
        assertTrue(valid.apkFile.exists())
        assertEquals(payload.size.toLong(), valid.apkFile.length())
    }

    @Test
    fun `api client rejects non-HTTPS and disallowed hosts`() {
        val client = GitHubUpdateApiClient()
        client.validateUrl(URL("https://api.github.com/repos/Abhishekh-coder/Daymark-/releases/latest"))
        client.validateUrl(URL("https://objects.githubusercontent.com/file.apk"))

        assertTrue(runCatching { client.validateUrl(URL("http://api.github.com/test")) }.isFailure)
        assertTrue(runCatching { client.validateUrl(URL("https://evil.example.com/app.apk")) }.isFailure)
    }

    private fun sampleRelease(): ReleaseInfo = ReleaseInfo(
        tagName = "v2.4.2",
        releaseName = "Daymark 2.4.2",
        versionName = "2.4.2",
        versionCode = 242,
        releaseNotes = "Notes",
        publishedAt = "2026-12-21T10:00:00Z",
        apkFileName = "Daymark-2.4.2.apk",
        apkDownloadUrl = "https://github.com/Abhishekh-coder/Daymark-/releases/download/v2.4.2/Daymark-2.4.2.apk",
        apkSizeBytes = 1024L,
        checksumManifestUrl = "https://github.com/Abhishekh-coder/Daymark-/releases/download/v2.4.2/SHA256SUMS.txt",
        htmlUrl = null,
    )

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeUpdateHttpClient(
        private val stringResponses: Map<String, HttpResponseData> = emptyMap(),
        private val downloadBytes: ByteArray = ByteArray(0),
        private val throwOnGet: Exception? = null,
    ) : UpdateHttpClient {
        override suspend fun getString(url: String): HttpResponseData {
            throwOnGet?.let { throw it }
            return stringResponses[url] ?: HttpResponseData(404, "")
        }

        override suspend fun downloadToFile(
            url: String,
            destination: File,
            expectedTotalBytes: Long?,
            onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
        ): String {
            destination.parentFile?.mkdirs()
            destination.writeBytes(downloadBytes)
            onProgress(downloadBytes.size.toLong(), downloadBytes.size.toLong())
            return MessageDigest.getInstance("SHA-256")
                .digest(downloadBytes)
                .joinToString("") { "%02x".format(it) }
        }
    }
}
