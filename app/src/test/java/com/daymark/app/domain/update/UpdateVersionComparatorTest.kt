package com.daymark.app.domain.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionComparatorTest {

    @Test
    fun `isNewerRelease uses versionCode as authoritative comparison`() {
        assertTrue(UpdateVersionComparator.isNewerRelease(installedVersionCode = 240, releaseVersionCode = 241))
        assertFalse(UpdateVersionComparator.isNewerRelease(installedVersionCode = 241, releaseVersionCode = 241))
        assertFalse(UpdateVersionComparator.isNewerRelease(installedVersionCode = 242, releaseVersionCode = 241))
        assertFalse(UpdateVersionComparator.isNewerRelease(installedVersionCode = 1, releaseVersionCode = 0))
        assertFalse(UpdateVersionComparator.isNewerRelease(installedVersionCode = 1, releaseVersionCode = -5))
    }

    @Test
    fun `shouldShowAutomaticPopup suppresses dismissed version and enables newer release`() {
        assertFalse(
            UpdateVersionComparator.shouldShowAutomaticPopup(
                releaseVersionCode = 241,
                persistedDismissedVersionCode = null,
                sessionDismissedVersionCodes = setOf(241),
            )
        )
        assertFalse(
            UpdateVersionComparator.shouldShowAutomaticPopup(
                releaseVersionCode = 241,
                persistedDismissedVersionCode = 241,
                sessionDismissedVersionCodes = emptySet(),
            )
        )
        assertTrue(
            UpdateVersionComparator.shouldShowAutomaticPopup(
                releaseVersionCode = 242,
                persistedDismissedVersionCode = 241,
                sessionDismissedVersionCodes = setOf(241),
            )
        )
    }

    @Test
    fun `shouldThrottleAutomaticCheck respects throttle interval and clock rollback`() {
        val interval = UpdateVersionComparator.DEFAULT_THROTTLE_INTERVAL_MS
        assertFalse(UpdateVersionComparator.shouldThrottleAutomaticCheck(nowEpochMs = 1_000L, lastCheckEpochMs = null, throttleIntervalMs = interval))
        assertTrue(UpdateVersionComparator.shouldThrottleAutomaticCheck(nowEpochMs = 1_000L + interval - 1L, lastCheckEpochMs = 1_000L, throttleIntervalMs = interval))
        assertFalse(UpdateVersionComparator.shouldThrottleAutomaticCheck(nowEpochMs = 1_000L + interval, lastCheckEpochMs = 1_000L, throttleIntervalMs = interval))
        // Clock moved backwards should not freeze update checks indefinitely
        assertFalse(UpdateVersionComparator.shouldThrottleAutomaticCheck(nowEpochMs = 500L, lastCheckEpochMs = 1_000L, throttleIntervalMs = interval))
    }
}
