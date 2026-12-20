package com.daymark.app.domain.update

import com.daymark.app.core.datetime.DaymarkTimeProvider
import javax.inject.Inject

class CheckForUpdatesUseCase @Inject constructor(
    private val updateRepository: UpdateRepository,
    private val timeProvider: DaymarkTimeProvider,
    private val installedAppVersion: InstalledAppVersion,
) {
    suspend operator fun invoke(
        isManual: Boolean,
        throttleIntervalMs: Long = UpdateVersionComparator.DEFAULT_THROTTLE_INTERVAL_MS,
    ): UpdateCheckResult {
        val nowEpochMs = timeProvider.nowInstantEpochMs()
        if (!isManual) {
            val prefs = updateRepository.getUpdatePreferences()
            if (UpdateVersionComparator.shouldThrottleAutomaticCheck(
                    nowEpochMs = nowEpochMs,
                    lastCheckEpochMs = prefs.lastCheckEpochMs,
                    throttleIntervalMs = throttleIntervalMs,
                )
            ) {
                return UpdateCheckResult.Throttled
            }
        }

        val fetched = updateRepository.fetchLatestRelease()
        val shouldRecordTimestamp = fetched is UpdateCheckResult.UpdateAvailable ||
            fetched is UpdateCheckResult.UpToDate ||
            fetched is UpdateCheckResult.NoPublicRelease
        if (shouldRecordTimestamp) {
            updateRepository.recordUpdateCheck(nowEpochMs)
        }

        return when (fetched) {
            is UpdateCheckResult.UpdateAvailable -> {
                if (UpdateVersionComparator.isNewerRelease(
                        installedVersionCode = installedAppVersion.versionCode,
                        releaseVersionCode = fetched.release.versionCode,
                    )
                ) {
                    fetched
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersionName = installedAppVersion.versionName,
                        currentVersionCode = installedAppVersion.versionCode,
                    )
                }
            }
            else -> fetched
        }
    }
}
