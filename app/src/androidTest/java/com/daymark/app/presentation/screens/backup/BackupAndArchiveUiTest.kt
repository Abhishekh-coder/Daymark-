package com.daymark.app.presentation.screens.backup

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.daymark.app.domain.model.ArchivedTaskItem
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.domain.model.BackupPreviewMetadata
import com.daymark.app.domain.model.BackupRestoreReport
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DeleteConfirmDialog
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BackupAndArchiveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dataManagementScreen_rendersEncryptedBackupCsvAndOfflineCloudSyncControls() {
        var createClicked = false
        var restoreClicked = false
        var exportCsvClicked = false
        var importMergeClicked = false

        val state = DataManagementUiState(
            cloudSyncEnabled = false,
            cloudSyncStatusNote = "Off — app works 100% offline",
            lastRestoreReport = BackupRestoreReport(
                mode = BackupImportMode.SAFE_MERGE,
                dataRestored = true,
                preferencesRestored = true,
                remindersReconciled = true,
                importedOccurrencesCount = 4,
            ),
            feedbackBanner = BackupFeedbackBanner(
                title = "Safe Merge complete",
                detail = "Imported 4 task(s), 1 series, 4 event(s)",
            ),
        )

        composeRule.setContent {
            DaymarkTheme {
                DataManagementContent(
                    state = state,
                    onBack = {},
                    onCreateBackupClick = { createClicked = true },
                    onRestoreBackupClick = { restoreClicked = true },
                    onExportCsvClick = { exportCsvClicked = true },
                    onImportMergeClick = { importMergeClicked = true },
                    onCloudSyncToggle = {},
                    onDismissBanner = {},
                    onCreatePassphraseChange = {},
                    onCreateConfirmChange = {},
                    onConfirmCreateBackup = {},
                    onDecryptPassphraseChange = {},
                    onConfirmDecryptPassphrase = {},
                    onSelectImportMode = {},
                    onConfirmRestore = {},
                    onDismissDialog = {},
                )
            }
        }

        composeRule.onNodeWithText("Data & Backup").assertIsDisplayed()
        composeRule.onNodeWithText("Safe Merge complete").assertIsDisplayed()
        composeRule.onNodeWithText("Create Local Backup (.daymark)").performClick()
        composeRule.onNodeWithText("Restore from Local Backup").performClick()
        composeRule.onNodeWithText("Export Data (CSV)").performClick()
        composeRule.onNodeWithText("Import & Merge Data").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Cloud Backup & Sync"))
        composeRule.onNodeWithText("Cloud Backup & Sync").assertIsDisplayed()

        assertTrue(createClicked)
        assertTrue(restoreClicked)
        assertTrue(exportCsvClicked)
        assertTrue(importMergeClicked)
    }

    @Test
    fun createPassphraseDialog_displaysMinimumLengthWarning() {
        composeRule.setContent {
            DaymarkTheme {
                BackupDialogsHost(
                    dialogState = BackupDialogState.CreatePassphrase(
                        targetUri = Uri.parse("content://daymark/test.daymark"),
                        passphrase = "short",
                        confirmPassphrase = "short",
                        validationError = "Passphrase must be at least 12 characters long.",
                    ),
                    onCreatePassphraseChange = {},
                    onCreateConfirmChange = {},
                    onConfirmCreateBackup = {},
                    onDecryptPassphraseChange = {},
                    onConfirmDecryptPassphrase = {},
                    onSelectImportMode = {},
                    onConfirmRestore = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Encrypt Backup").assertIsDisplayed()
        composeRule.onNodeWithText("Passphrase must be at least 12 characters long.").assertIsDisplayed()
    }

    @Test
    fun confirmRestoreDialog_clearlyDifferentiatesReplaceAndSafeMerge() {
        var selectedMode = BackupImportMode.REPLACE
        val preview = BackupPreviewMetadata(
            schemaVersion = 1,
            appVersion = "2.4.0",
            exportedAtEpochMs = 1_766_050_000_000L,
            seriesCount = 2,
            recurrenceRuleCount = 2,
            occurrenceCount = 12,
            eventCount = 24,
            reminderCount = 6,
            snapshotCount = 5,
        )

        composeRule.setContent {
            DaymarkTheme {
                BackupDialogsHost(
                    dialogState = BackupDialogState.ConfirmRestore(
                        encryptedContent = "{}",
                        passphraseChars = "valid-pass-123".toCharArray(),
                        preview = preview,
                        selectedMode = selectedMode,
                    ),
                    onCreatePassphraseChange = {},
                    onCreateConfirmChange = {},
                    onConfirmCreateBackup = {},
                    onDecryptPassphraseChange = {},
                    onConfirmDecryptPassphrase = {},
                    onSelectImportMode = { selectedMode = it },
                    onConfirmRestore = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Replace").assertIsDisplayed()
        composeRule.onNodeWithText("Safe Merge").assertIsDisplayed()
        composeRule.onNodeWithText("Safe Merge").performClick()
        assertEquals(BackupImportMode.SAFE_MERGE, selectedMode)
    }

    @Test
    fun deleteConfirmDialog_triggersPermanentDeleteConfirmation() {
        var deletedConfirmed = false
        val item = ArchivedTaskItem(
            id = "arch-1",
            title = "Archived Invoice",
            originalDateLabel = "Original: Dec 18",
            outcomeLabel = "Completed",
            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
        )

        composeRule.setContent {
            DaymarkTheme {
                DaymarkSectionCard {
                    androidx.compose.material3.Text(item.title)
                }
                DeleteConfirmDialog(
                    title = "Delete archived task?",
                    message = "This will permanently erase \"${item.title}\" and its task history from your local database.",
                    confirmLabel = "Delete",
                    onConfirm = { deletedConfirmed = true },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Archived Invoice").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").performClick()
        assertTrue(deletedConfirmed)
    }
}
