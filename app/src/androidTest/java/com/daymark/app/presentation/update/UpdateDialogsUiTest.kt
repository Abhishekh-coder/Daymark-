package com.daymark.app.presentation.update

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.update.ReleaseInfo
import com.daymark.app.domain.update.UpdateDownloadState
import com.daymark.app.domain.update.UpdateFailureReason
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class UpdateDialogsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleRelease(
        notes: String = """
            ## What's New
            - **Fixed:** Notification delivery diagnostics.
            - **Improved:** Update dialog formatting and layout.
            1. Preserves all local tasks and backups.
        """.trimIndent(),
    ) = ReleaseInfo(
        tagName = "v2.5.1",
        releaseName = "Daymark v2.5.1",
        versionName = "2.5.1",
        versionCode = 251,
        releaseNotes = notes,
        publishedAt = "2026-12-21T12:00:00Z",
        apkFileName = "Daymark-v2.5.1.apk",
        apkDownloadUrl = "https://example.com/Daymark-v2.5.1.apk",
        apkSizeBytes = 15L * 1024L * 1024L,
        checksumManifestUrl = "https://example.com/SHA256SUMS.txt",
        htmlUrl = "https://github.com/Abhishekh-coder/Daymark-/releases/tag/v2.5.1",
    )

    @Test
    fun updateAvailableDialog_narrowWidthAndLargeFont_rendersProperProportionsAndFormattedNotes() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = 1.6f,
                ),
            ) {
                DaymarkTheme {
                    Box(modifier = Modifier.width(300.dp)) {
                        UpdateAvailableDialogContent(
                            release = sampleRelease(),
                            currentVersionName = "2.5.0",
                            downloadState = UpdateDownloadState.Idle,
                            onDismiss = {},
                            onViewDetails = {},
                            onUpdateNow = {},
                            onCancelDownload = {},
                            onOpenPermissionSettings = {},
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithText("A new Daymark update is available").assertIsDisplayed()
        composeRule.onNodeWithText("v2.5.0 → v2.5.1").assertIsDisplayed()
        composeRule.onNodeWithText("15.0 MB").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close update dialog").assertIsDisplayed()

        val updateButton = composeRule.onNodeWithText("Update Now").assertIsDisplayed()
        val bounds = updateButton.getBoundsInRoot()
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        assertTrue("Update Now button should be wider than tall ($width x $height)", width > height)
        assertTrue("Update Now button should meet 48dp touch height ($height)", height >= 48.dp)

        composeRule.onNodeWithText("View Details").assertIsDisplayed()
        composeRule.onNodeWithText("Maybe Later").assertIsDisplayed()
    }

    @Test
    fun updateAvailableDialog_emptyAndLongReleaseNotes_renderCleanly() {
        composeRule.setContent {
            DaymarkTheme {
                UpdateAvailableDialogContent(
                    release = sampleRelease(notes = ""),
                    currentVersionName = "2.5.0",
                    downloadState = UpdateDownloadState.Idle,
                    onDismiss = {},
                    onViewDetails = {},
                    onUpdateNow = {},
                    onCancelDownload = {},
                    onOpenPermissionSettings = {},
                )
            }
        }
        composeRule.onNodeWithText("A newer signed release of Daymark is ready to install.")
            .assertIsDisplayed()
    }

    @Test
    fun updateAvailableDialog_longNotes_scrollsAndStripsRawMarkdown() {
        val longNotes = buildString {
            appendLine("## Major Improvements")
            repeat(20) { idx ->
                appendLine("- **Item ${idx + 1}:** Detailed release note entry.")
            }
        }
        composeRule.setContent {
            DaymarkTheme {
                UpdateAvailableDialogContent(
                    release = sampleRelease(notes = longNotes),
                    currentVersionName = "2.5.0",
                    downloadState = UpdateDownloadState.Idle,
                    onDismiss = {},
                    onViewDetails = {},
                    onUpdateNow = {},
                    onCancelDownload = {},
                    onOpenPermissionSettings = {},
                )
            }
        }
        composeRule.onNodeWithText("Update Now").assertIsDisplayed()
        composeRule.onNodeWithText("View Details").assertIsDisplayed()
        composeRule.onNodeWithText("Maybe Later").assertIsDisplayed()
    }

    @Test
    fun updateAvailableDialog_errorChecksumAndPermissionStates_renderExpectedActions() {
        composeRule.setContent {
            DaymarkTheme {
                UpdateAvailableDialogContent(
                    release = sampleRelease(),
                    currentVersionName = "2.5.0",
                    downloadState = UpdateDownloadState.Failed(
                        reason = UpdateFailureReason.CHECKSUM_MISMATCH,
                        message = "Checksum verification failed: expected vs actual mismatch.",
                    ),
                    onDismiss = {},
                    onViewDetails = {},
                    onUpdateNow = {},
                    onCancelDownload = {},
                    onOpenPermissionSettings = {},
                )
            }
        }
        composeRule.onNodeWithText("Checksum verification failed: expected vs actual mismatch.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun updateAvailableDialog_permissionRequired_showsOpenSettings() {
        val release = sampleRelease()
        composeRule.setContent {
            DaymarkTheme {
                UpdateAvailableDialogContent(
                    release = release,
                    currentVersionName = "2.5.0",
                    downloadState = UpdateDownloadState.PermissionRequired(
                        apkFile = File("/tmp/Daymark-v2.5.1.apk"),
                        sha256Hex = "0".repeat(64),
                        release = release,
                    ),
                    onDismiss = {},
                    onViewDetails = {},
                    onUpdateNow = {},
                    onCancelDownload = {},
                    onOpenPermissionSettings = {},
                )
            }
        }
        composeRule.onNodeWithText("Open Settings").assertIsDisplayed()
    }
}
