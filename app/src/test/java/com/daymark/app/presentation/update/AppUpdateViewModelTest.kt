package com.daymark.app.presentation.update

import com.daymark.app.core.datetime.DaymarkTimeProvider
import com.daymark.app.domain.update.ApkInstallLaunchResult
import com.daymark.app.domain.update.ApkInstaller
import com.daymark.app.domain.update.ApkVerificationResult
import com.daymark.app.domain.update.CheckForUpdatesUseCase
import com.daymark.app.domain.update.DownloadAndVerifyUpdateUseCase
import com.daymark.app.domain.update.InstalledAppVersion
import com.daymark.app.domain.update.ReleaseInfo
import com.daymark.app.domain.update.UpdateCheckResult
import com.daymark.app.domain.update.UpdateDownloadState
import com.daymark.app.domain.update.UpdateFailureReason
import com.daymark.app.domain.update.UpdatePreferences
import com.daymark.app.domain.update.UpdateRepository
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private var nowEpochMs = 10_000_000L

    private val fakeTimeProvider = object : DaymarkTimeProvider {
        override fun currentZoneId(): ZoneId = ZoneId.of("UTC")
        override fun nowInstantEpochMs(): Long = nowEpochMs
        override fun nowZoned(): ZonedDateTime = ZonedDateTime.now(ZoneId.of("UTC"))
        override fun todayLocal(): LocalDate = LocalDate.of(2026, 12, 20)
    }

    private lateinit var fakeRepo: FakeUpdateRepository
    private lateinit var fakeInstaller: FakeApkInstaller
    private lateinit var viewModel: AppUpdateViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepo = FakeUpdateRepository()
        fakeInstaller = FakeApkInstaller()
        val installed = InstalledAppVersion(versionCode = 241, versionName = "2.4.1", applicationId = "com.daymark.app")
        viewModel = AppUpdateViewModel(
            checkForUpdatesUseCase = CheckForUpdatesUseCase(fakeRepo, fakeTimeProvider, installed),
            downloadAndVerifyUpdateUseCase = DownloadAndVerifyUpdateUseCase(fakeRepo, fakeInstaller),
            updateRepository = fakeRepo,
            apkInstaller = fakeInstaller,
            installedAppVersion = installed,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `no public release displays exact message on manual check and stays silent on auto`() = runTest {
        fakeRepo.nextFetchResult = UpdateCheckResult.NoPublicRelease

        viewModel.onAppLaunchedOrResumed()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showUpdateDialog)

        viewModel.checkForUpdates(isManual = true)
        advanceUntilIdle()
        assertEquals("No public release available.", viewModel.uiState.value.statusMessage)
    }

    @Test
    fun `current version reports up to date on manual check`() = runTest {
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(versionCode = 241, versionName = "2.4.1"))

        viewModel.checkForUpdates(isManual = true)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showUpdateDialog)
        assertEquals("You're using the latest version of Daymark.", viewModel.uiState.value.statusMessage)
    }

    @Test
    fun `dismissing popup persists versionCode and newer release becomes eligible again`() = runTest {
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(versionCode = 242, versionName = "2.4.2"))
        viewModel.onAppLaunchedOrResumed()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showUpdateDialog)

        viewModel.dismissUpdateDialog()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showUpdateDialog)
        assertEquals(242, fakeRepo.prefs.value.dismissedVersionCode)

        // Advance past throttle; same version stays suppressed
        nowEpochMs += 7L * 60L * 60L * 1000L
        viewModel.onAppLaunchedOrResumed()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showUpdateDialog)

        // Newer release becomes eligible
        nowEpochMs += 7L * 60L * 60L * 1000L
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(versionCode = 243, versionName = "2.4.3"))
        viewModel.onAppLaunchedOrResumed()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showUpdateDialog)
        assertEquals(243, viewModel.uiState.value.availableRelease?.versionCode)
    }

    @Test
    fun `automatic check is throttled and duplicate manual taps trigger one fetch`() = runTest {
        val gate = CompletableDeferred<UpdateCheckResult>()
        fakeRepo.deferredFetch = gate

        viewModel.checkForUpdates(isManual = true)
        viewModel.checkForUpdates(isManual = true)
        testDispatcher.scheduler.runCurrent()
        assertEquals(1, fakeRepo.fetchCount)

        gate.complete(UpdateCheckResult.UpToDate("2.4.1", 241))
        advanceUntilIdle()
        assertEquals(1, fakeRepo.fetchCount)

        // Automatic check immediately afterwards must be throttled
        fakeRepo.deferredFetch = null
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(242, "2.4.2"))
        viewModel.onAppLaunchedOrResumed()
        advanceUntilIdle()
        assertEquals(1, fakeRepo.fetchCount)
    }

    @Test
    fun `install permission denied transitions to PermissionRequired then resumes on return`() = runTest {
        val tempApk = File.createTempFile("daymark-update", ".apk").apply {
            writeText("apk")
            deleteOnExit()
        }
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(242, "2.4.2"))
        fakeRepo.nextDownloadResult = ApkVerificationResult.Valid(tempApk, "abc123")
        fakeInstaller.canInstall = false

        viewModel.checkForUpdates(isManual = true)
        advanceUntilIdle()
        viewModel.startUpdateNow()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.downloadState is UpdateDownloadState.PermissionRequired)

        // User enables Unknown App Sources and returns to app
        fakeInstaller.canInstall = true
        viewModel.onAppLaunchedOrResumed()
        advanceUntilIdle()
        assertEquals(1, fakeInstaller.launchCount)
        assertTrue(viewModel.uiState.value.downloadState is UpdateDownloadState.ReadyToInstall)
    }

    @Test
    fun `download cancel clears state and retry succeeds`() = runTest {
        val tempApk = File.createTempFile("daymark-retry", ".apk").apply {
            writeText("apk")
            deleteOnExit()
        }
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(242, "2.4.2"))
        fakeRepo.downloadGate = CompletableDeferred()
        fakeRepo.nextDownloadResult = ApkVerificationResult.Valid(tempApk, "abc")

        viewModel.checkForUpdates(isManual = true)
        advanceUntilIdle()
        viewModel.startUpdateNow()
        testDispatcher.scheduler.runCurrent()
        assertTrue(viewModel.uiState.value.downloadState is UpdateDownloadState.Downloading)

        viewModel.cancelDownload()
        advanceUntilIdle()
        assertEquals(UpdateDownloadState.Idle, viewModel.uiState.value.downloadState)
        assertTrue(fakeRepo.clearedUpdatesCount >= 1)

        // Retry succeeds
        fakeRepo.downloadGate = null
        viewModel.startUpdateNow()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.downloadState is UpdateDownloadState.ReadyToInstall)
    }

    @Test
    fun `checksum failure moves UI state to Failed`() = runTest {
        fakeRepo.nextFetchResult = UpdateCheckResult.UpdateAvailable(release(242, "2.4.2"))
        fakeRepo.nextDownloadResult = ApkVerificationResult.Failed(
            reason = UpdateFailureReason.CHECKSUM_MISMATCH,
            message = "Checksum mismatch",
        )
        viewModel.checkForUpdates(isManual = true)
        advanceUntilIdle()
        viewModel.startUpdateNow()
        advanceUntilIdle()
        val state = viewModel.uiState.value.downloadState as UpdateDownloadState.Failed
        assertEquals(UpdateFailureReason.CHECKSUM_MISMATCH, state.reason)
    }

    private fun release(versionCode: Int, versionName: String): ReleaseInfo = ReleaseInfo(
        tagName = "v$versionName",
        releaseName = "Daymark $versionName",
        versionName = versionName,
        versionCode = versionCode,
        releaseNotes = "Release notes for $versionName",
        publishedAt = "2026-12-21T10:00:00Z",
        apkFileName = "Daymark-$versionName.apk",
        apkDownloadUrl = "https://github.com/Abhishekh-coder/Daymark-/releases/download/v$versionName/Daymark-$versionName.apk",
        apkSizeBytes = 2_500_000L,
        checksumManifestUrl = "https://github.com/Abhishekh-coder/Daymark-/releases/download/v$versionName/SHA256SUMS.txt",
        htmlUrl = null,
    )

    private class FakeUpdateRepository : UpdateRepository {
        val prefs = MutableStateFlow(UpdatePreferences())
        override val updatePreferencesFlow: Flow<UpdatePreferences> = prefs
        var nextFetchResult: UpdateCheckResult = UpdateCheckResult.NoPublicRelease
        var deferredFetch: CompletableDeferred<UpdateCheckResult>? = null
        var nextDownloadResult: ApkVerificationResult = ApkVerificationResult.Failed(
            UpdateFailureReason.NETWORK,
            "error",
        )
        var downloadGate: CompletableDeferred<Unit>? = null
        var fetchCount = 0
        var clearedUpdatesCount = 0

        override suspend fun getUpdatePreferences(): UpdatePreferences = prefs.value

        override suspend fun recordUpdateCheck(epochMs: Long) {
            prefs.value = prefs.value.copy(lastCheckEpochMs = epochMs)
        }

        override suspend fun dismissUpdateVersion(versionCode: Int) {
            prefs.value = prefs.value.copy(dismissedVersionCode = versionCode)
        }

        override suspend fun fetchLatestRelease(): UpdateCheckResult {
            fetchCount++
            return deferredFetch?.await() ?: nextFetchResult
        }

        override suspend fun downloadAndVerifyRelease(
            release: ReleaseInfo,
            onProgress: (bytesDownloaded: Long, totalBytes: Long?) -> Unit,
        ): ApkVerificationResult {
            onProgress(100L, 1_000L)
            downloadGate?.await()
            return nextDownloadResult
        }

        override suspend fun clearDownloadedUpdates() {
            clearedUpdatesCount++
        }

        override fun getCachedApkIfExists(fileName: String): File? = null
    }

    private class FakeApkInstaller : ApkInstaller {
        var canInstall = true
        var launchCount = 0
        override fun canRequestPackageInstalls(): Boolean = canInstall
        override fun openUnknownAppSourcesSettings(): Boolean = true
        override fun validateApkForUpdate(apkFile: File, expectedVersionCode: Int): ApkVerificationResult =
            ApkVerificationResult.Valid(apkFile, "")
        override fun launchInstaller(apkFile: File): ApkInstallLaunchResult {
            if (!canInstall) return ApkInstallLaunchResult.PermissionRequired
            launchCount++
            return ApkInstallLaunchResult.Launched
        }
    }
}
