package com.daymark.app.presentation.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.daymark.app.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TwelveScreenAndWorkflowUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun allTwelveScreens_navigateCleanlyPreserveFormAndSettingsStateAndHideBottomBarOnSubScreens() {
        val suffix = System.currentTimeMillis().toString().takeLast(5)
        val createdTitle = "Nav12 Task $suffix"
        val editedTitle = "Nav12 Edited $suffix"

        // 1. Dashboard start destination + 3-tab bottom bar + no Dashboard Add Task button.
        composeRule.onNodeWithText("To-Do List").assertIsDisplayed()
        composeRule.onNodeWithText("Add Task").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Add Task").fetchSemanticsNodes().size == 1)

        // 2. Add Task 4-stage flow + validation + stage state preservation.
        composeRule.onNodeWithText("Add Task").performClick()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Task title is required").assertIsDisplayed()

        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput(createdTitle)
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Important + Urgent").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Save Task").assertIsDisplayed()
        // Navigate backward to Details stage and verify form state remained intact.
        composeRule.onNodeWithText("1. Details").performClick()
        composeRule.onNode(hasText(createdTitle).and(hasSetTextAction())).assertIsDisplayed()
        repeat(3) { composeRule.onNodeWithText("Next").performClick() }
        composeRule.onNodeWithText("Save Task").performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasText(createdTitle).and(hasSetTextAction().not())).fetchSemanticsNodes().isNotEmpty()
        }

        // 3. Edit Task route -> bottom bar hidden -> edit title -> Save pops back -> Dashboard updates.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(createdTitle))
        composeRule.onNode(hasText(createdTitle).and(hasSetTextAction().not())).performClick()
        composeRule.onNodeWithText("Edit Task").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Schedule & Recurrence").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithText("To-Do List").fetchSemanticsNodes().isEmpty())
        composeRule.onAllNodes(hasSetTextAction())[0].performTextReplacement(editedTitle)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Save Task"))
        composeRule.onNodeWithText("Save Task").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasText(editedTitle).and(hasSetTextAction().not())).fetchSemanticsNodes().isNotEmpty()
        }

        // 4. Upcoming Tasks route -> bottom bar visible -> back to Today.
        composeRule.onNodeWithText("Upcoming").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Upcoming Tasks").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("To-Do List").assertIsDisplayed()
        composeRule.onNodeWithText("Today").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Upcoming Tasks").fetchSemanticsNodes().isEmpty()
        }

        // 5. Settings route + 6..12 sub-screens with back navigation & persistence checks.
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Offline Ready").assertIsDisplayed()

        // 6. Daily Progress
        composeRule.onNodeWithText("Daily Progress").performClick()
        composeRule.onNodeWithText("Scheduled Today").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 7. Strict Tracking
        composeRule.onNodeWithText("Strict Tracking").performClick()
        composeRule.onNodeWithText("Strict Tracking").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 8. Task Archive
        composeRule.onNodeWithText("Task Archive").performClick()
        composeRule.onNodeWithText("Task Archive").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Settings").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 9. Appearance Settings (4 modes + persistence + restore to System Default)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Appearance"))
        composeRule.onNodeWithText("Appearance").performClick()
        composeRule.onNodeWithText("Light").assertIsDisplayed()
        composeRule.onNodeWithText("Dark").assertIsDisplayed()
        composeRule.onNodeWithText("System Default").assertIsDisplayed()
        composeRule.onNodeWithText("Black & White").assertIsDisplayed()
        composeRule.onNodeWithText("Dark").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Appearance"))
        composeRule.onNodeWithText("Appearance").performClick()
        composeRule.onNodeWithText("System Default").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 10. Notifications Settings
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Notifications"))
        composeRule.onNodeWithText("Notifications").performClick()
        composeRule.onNodeWithText("Local Notifications").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 11. Data Management
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Data Management"))
        composeRule.onNodeWithText("Data Management").performClick()
        composeRule.onNodeWithText("Data & Backup").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        // 12. Personal Profile -> save custom name -> verify persisted on Settings -> reset to neutral.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Haptic Feedback"))
        // Scroll back to top of Settings LazyColumn to reach the profile header card.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Local Profile"))
        composeRule.onNodeWithText("Local Profile").performClick()
        composeRule.onNodeWithText("Personal Profile").assertIsDisplayed()
        composeRule.onAllNodes(hasSetTextAction())[0].performTextReplacement("Matrix Tester")
        composeRule.onNodeWithText("Save Profile").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Matrix Tester").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Matrix Tester").performClick()
        composeRule.onAllNodes(hasSetTextAction())[0].performTextReplacement("")
        composeRule.onNodeWithText("Save Profile").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Local Profile").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
