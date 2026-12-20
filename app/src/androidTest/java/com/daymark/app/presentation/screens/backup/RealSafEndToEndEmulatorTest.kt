package com.daymark.app.presentation.screens.backup

import android.accessibilityservice.AccessibilityService
import android.app.UiAutomation
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daymark.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RealSafEndToEndEmulatorTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private lateinit var uiAutomation: UiAutomation

    @Before
    fun setUp() {
        uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Ensure notification permission is granted so DataManagement restore reconciliation runs cleanly.
        runShell("pm grant com.daymark.app android.permission.POST_NOTIFICATIONS")
        // Remove prior test export artifacts from shared Downloads so DocumentsUI opens cleanly to newly saved files.
        runShell("rm -f /sdcard/Download/daymark-* /sdcard/Download/probe-*")
        // Ensure any leftover Tasks/Settings sheet starts from a settled Compose tree.
        composeRule.waitForIdle()
    }

    @Test
    fun realSafSystemPicker_createCancelInspectReplaceMergeAndCsvExport_endToEnd() {
        val uniqueSuffix = System.currentTimeMillis().toString().takeLast(6)
        val baseTaskTitle = "SAF Base $uniqueSuffix"
        val postBackupTaskTitle = "SAF Ephemeral $uniqueSuffix"
        val preMergeTaskTitle = "SAF MergeLocal $uniqueSuffix"
        val passphrase = "DaymarkSafPassphrase123"

        // 1. Add initial task in real MainActivity UI.
        addTaskViaUi(baseTaskTitle)
        assertDashboardTaskDisplayed(baseTaskTitle)

        // 2. Navigate to Settings -> Data Management.
        navigateToDataManagement()

        // 3. Test CreateDocument picker CANCELLATION -> must NOT open Encrypt dialog or report success.
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Create Local Backup (.daymark)").performClick()
        val saveButtonForCancel = waitForDocumentsUiNode(
            predicate = { it.viewIdResourceName == "android:id/button1" && it.text?.toString()?.equals("SAVE", ignoreCase = true) == true },
        )
        assertNotNull("Expected real DocumentsUI CreateDocument SAVE button", saveButtonForCancel)
        saveButtonForCancel!!.recycle()
        cancelDocumentsUiPicker()

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithText("Data & Backup").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("Encrypt Backup").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Encrypted backup saved").fetchSemanticsNodes().isEmpty())

        // 4. Test real CreateDocument -> save unique .daymark file -> Encrypt & Save -> verify written file via SAF URI.
        val expectedBackupName = "daymark-e2e-$uniqueSuffix.daymark"
        composeRule.onNodeWithText("Create Local Backup (.daymark)").performClick()
        val createdFileName = setDocumentsUiTitleTextAndTapSave(expectedBackupName)
        assertEquals("Expected unique .daymark filename in DocumentsUI", expectedBackupName, createdFileName)

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithText("Encrypt Backup").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Passphrase").performTextInput(passphrase)
        composeRule.onNodeWithText("Confirm passphrase").performTextInput(passphrase)
        composeRule.onNodeWithText("Encrypt & Save").performClick()

        composeRule.waitUntil(timeoutMillis = 25_000) {
            composeRule.onAllNodesWithText("Encrypted backup saved").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Dismiss").performClick()

        val savedBackupFiles = runShell("ls /sdcard/Download")
        assertTrue("Expected $createdFileName in Download, found: $savedBackupFiles", savedBackupFiles.contains(createdFileName))

        // 5. Add an extra local task AFTER backup was written, then verify OpenDocument CANCELLATION preserves it.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("To-Do List").performClick()
        addTaskViaUi(postBackupTaskTitle)
        assertDashboardTaskDisplayed(postBackupTaskTitle)

        navigateToDataManagement()
        composeRule.onNodeWithText("Restore from Local Backup").performClick()
        val openTitleForCancel = waitForDocumentsUiNode(
            predicate = { it.viewIdResourceName == "android:id/title" && it.text?.toString() == createdFileName },
        )
        assertNotNull("Expected $createdFileName inside real OpenDocument picker", openTitleForCancel)
        openTitleForCancel!!.recycle()
        cancelDocumentsUiPicker()

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithText("Data & Backup").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("Decrypt Backup").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Full backup restored").fetchSemanticsNodes().isEmpty())

        // Verify postBackupTaskTitle remained untouched on Dashboard after cancelled OpenDocument.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("To-Do List").performClick()
        assertDashboardTaskDisplayed(postBackupTaskTitle)

        // 6. Real OpenDocument -> select created .daymark -> decrypt & inspect -> REPLACE restore.
        navigateToDataManagement()
        composeRule.onNodeWithText("Restore from Local Backup").performClick()
        tapDocumentsUiItemByTitle(createdFileName)

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithText("Decrypt Backup").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Backup passphrase").performTextInput(passphrase)
        composeRule.onNodeWithText("Verify & Preview").performClick()

        composeRule.waitUntil(timeoutMillis = 25_000) {
            composeRule.onAllNodesWithText("Restore Option").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Replace Data").performClick()

        composeRule.waitUntil(timeoutMillis = 25_000) {
            composeRule.onAllNodesWithText("Full backup restored").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Dismiss").performClick()

        // Return to Dashboard and verify Replace wiped postBackupTaskTitle and restored baseTaskTitle.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("To-Do List").performClick()
        assertDashboardTaskDisplayed(baseTaskTitle)
        assertTrue(
            "Expected Replace restore to remove post-backup task $postBackupTaskTitle",
            composeRule.onAllNodesWithText(postBackupTaskTitle).fetchSemanticsNodes().isEmpty(),
        )

        // 7. Add a genuinely new task locally, then run SAFE MERGE from the SAME real OpenDocument backup.
        addTaskViaUi(preMergeTaskTitle)
        assertDashboardTaskDisplayed(preMergeTaskTitle)

        navigateToDataManagement()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Import & Merge Data"))
        composeRule.onNodeWithText("Import & Merge Data").performClick()
        tapDocumentsUiItemByTitle(createdFileName)

        composeRule.waitUntil(timeoutMillis = 8_000) {
            composeRule.onAllNodesWithText("Decrypt Backup").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Backup passphrase").performTextInput(passphrase)
        composeRule.onNodeWithText("Verify & Preview").performClick()

        composeRule.waitUntil(timeoutMillis = 25_000) {
            composeRule.onAllNodesWithText("Restore Option").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Safe Merge").onLast().performClick()

        composeRule.waitUntil(timeoutMillis = 25_000) {
            composeRule.onAllNodesWithText("Safe Merge complete").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Dismiss").performClick()

        // Verify BOTH baseTaskTitle and preMergeTaskTitle coexist on Dashboard after Safe Merge.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("To-Do List").performClick()
        assertDashboardTaskDisplayed(baseTaskTitle)
        assertDashboardTaskDisplayed(preMergeTaskTitle)

        // 8. Real CreateDocument CSV Export -> verify real CSV written to Download via SAF URI.
        val expectedCsvName = "daymark-e2e-$uniqueSuffix.csv"
        navigateToDataManagement()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Export Data (CSV)"))
        composeRule.onNodeWithText("Export Data (CSV)").performClick()
        val csvFileName = setDocumentsUiTitleTextAndTapSave(expectedCsvName)
        assertEquals("Expected unique .csv filename in DocumentsUI", expectedCsvName, csvFileName)

        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithText("CSV exported").fetchSemanticsNodes().isNotEmpty()
        }

        val csvOnDisk = File("/sdcard/Download/$csvFileName")
        val lsCsv = runShell("ls /sdcard/Download")
        assertTrue("Expected CSV in Download, found: $lsCsv", lsCsv.contains(csvFileName))
        val csvHead = runShell("head -n 5 /sdcard/Download/$csvFileName")
        assertTrue("Expected CSV header row, got: $csvHead", csvHead.contains("\"record_type\""))
        assertFalse(csvFileName.isBlank())
        assertTrue(csvOnDisk.name.endsWith(".csv"))
    }

    private fun assertDashboardTaskDisplayed(title: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching {
                    composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
                    composeRule.onAllNodes(hasText(title).and(hasSetTextAction().not())).fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
        }
        composeRule.onNode(hasText(title).and(hasSetTextAction().not())).assertIsDisplayed()
    }

    private fun addTaskViaUi(title: String) {
        composeRule.onNodeWithText("Add Task").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Add Task").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput(title)
        repeat(3) {
            composeRule.onNodeWithText("Next").performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithText("Save Task").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Daily Progress").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun navigateToDataManagement() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Data Management"))
        composeRule.onNodeWithText("Data Management").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Data & Backup").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun setDocumentsUiTitleTextAndTapSave(uniqueFileName: String): String {
        val titleNode = waitForDocumentsUiNode(
            predicate = {
                it.viewIdResourceName == "android:id/title" &&
                    it.className?.toString() == "android.widget.EditText" &&
                    !it.text.isNullOrBlank()
            },
        )
        assertNotNull("Expected DocumentsUI filename EditText", titleNode)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, uniqueFileName)
        }
        val setOk = titleNode!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        assertTrue("Failed to set unique SAF filename '$uniqueFileName' in DocumentsUI", setOk)
        titleNode.recycle()

        val updatedTitleNode = waitForDocumentsUiNode(
            predicate = {
                it.viewIdResourceName == "android:id/title" &&
                    it.text?.toString() == uniqueFileName
            },
        )
        val fileName = updatedTitleNode?.text?.toString().orEmpty()
        updatedTitleNode?.recycle()

        val saveBtn = waitForDocumentsUiNode(
            predicate = { it.viewIdResourceName == "android:id/button1" && it.text?.toString()?.equals("SAVE", ignoreCase = true) == true },
        )
        assertNotNull("Expected DocumentsUI SAVE button", saveBtn)
        val bounds = Rect()
        saveBtn!!.getBoundsInScreen(bounds)
        saveBtn.recycle()
        tapScreen(bounds.centerX(), bounds.centerY())
        return fileName
    }

    private fun tapDocumentsUiItemByTitle(fileName: String) {
        val itemTitle = waitForDocumentsUiNode(
            predicate = { it.viewIdResourceName == "android:id/title" && it.text?.toString() == fileName },
        )
        assertNotNull("Expected '$fileName' inside real DocumentsUI OpenDocument picker", itemTitle)
        val bounds = Rect()
        itemTitle!!.getBoundsInScreen(bounds)
        itemTitle.recycle()
        tapScreen(bounds.centerX(), bounds.centerY())
    }

    private fun cancelDocumentsUiPicker() {
        uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    private fun tapScreen(x: Int, y: Int) {
        runShell("input tap $x $y")
    }

    private fun waitForDocumentsUiNode(
        timeoutMs: Long = 20_000L,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            for (window in uiAutomation.windows) {
                val root = window.root ?: continue
                if (root.packageName?.toString() == "com.google.android.documentsui") {
                    val match = findNodeDfs(root, predicate)
                    root.recycle()
                    if (match != null) return match
                } else {
                    root.recycle()
                }
            }
            val active = uiAutomation.rootInActiveWindow
            if (active != null) {
                val match = if (active.packageName?.toString() == "com.google.android.documentsui") {
                    findNodeDfs(active, predicate)
                } else {
                    null
                }
                active.recycle()
                if (match != null) return match
            }
            Thread.sleep(250)
        }
        return null
    }

    private fun findNodeDfs(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (predicate(node)) {
            return AccessibilityNodeInfo.obtain(node)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findNodeDfs(child, predicate)
            child.recycle()
            if (match != null) return match
        }
        return null
    }

    private fun runShell(command: String): String {
        val pfd = uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            BufferedReader(InputStreamReader(input)).use { reader ->
                return reader.readText()
            }
        }
    }
}
