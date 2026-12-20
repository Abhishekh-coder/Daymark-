package com.daymark.app.domain.update

object UpdateVersionComparator {

    fun isNewerRelease(
        installedVersionCode: Int,
        releaseVersionCode: Int,
    ): Boolean {
        if (releaseVersionCode <= 0) return false
        return releaseVersionCode > installedVersionCode
    }

    fun shouldShowAutomaticPopup(
        releaseVersionCode: Int,
        persistedDismissedVersionCode: Int?,
        sessionDismissedVersionCodes: Set<Int>,
    ): Boolean {
        if (releaseVersionCode in sessionDismissedVersionCodes) return false
        if (persistedDismissedVersionCode != null && releaseVersionCode <= persistedDismissedVersionCode) {
            return false
        }
        return true
    }

    fun shouldThrottleAutomaticCheck(
        nowEpochMs: Long,
        lastCheckEpochMs: Long?,
        throttleIntervalMs: Long = DEFAULT_THROTTLE_INTERVAL_MS,
    ): Boolean {
        if (lastCheckEpochMs == null) return false
        if (nowEpochMs < lastCheckEpochMs) return false
        return (nowEpochMs - lastCheckEpochMs) < throttleIntervalMs
    }

    const val DEFAULT_THROTTLE_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L // 6 hours
}
