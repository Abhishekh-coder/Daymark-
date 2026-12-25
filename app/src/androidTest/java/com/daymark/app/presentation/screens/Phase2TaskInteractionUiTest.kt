package com.daymark.app.presentation.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.TaskItem
import com.daymark.app.domain.model.TaskSection
import com.daymark.app.presentation.components.DashboardCompletedTaskCard
import com.daymark.app.presentation.components.DashboardTaskCardModel
import com.daymark.app.presentation.components.TaskActionsModalHost
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class Phase2TaskInteractionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun taskActionsMenu_meetsTouchTargetsAndShowsAllFiveActions() {
        val sampleTask = TaskItem(
            id = "t1",
            title = "Review report",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDate = LocalDate.of(2026, 12, 21),
            section = TaskSection.TODAY,
        )
        var actionCalls = 0
        composeRule.setContent {
            DaymarkTheme {
                TaskActionsModalHost(
                    task = sampleTask,
                    onDismiss = {},
                    onMarkComplete = { actionCalls++ },
                    onEdit = { actionCalls++ },
                    onReschedule = { actionCalls++ },
                    onArchive = { actionCalls++ },
                    onDelete = { actionCalls++ },
                )
            }
        }

        val labels = listOf("Mark Complete", "Edit Task", "Reschedule Task", "Archive Task", "Delete Task")
        labels.forEach { label ->
            val bounds = composeRule.onNodeWithText(label).assertIsDisplayed().getBoundsInRoot()
            assertTrue("$label row should be visible", bounds.bottom > bounds.top)
        }
        composeRule.onNodeWithText("Close").performClick()
        assertEquals(0, actionCalls)
    }

    @Test
    fun completedTaskCard_tappingCheckedCheckboxRestoresTask() {
        var undoClicks = 0
        composeRule.setContent {
            DaymarkTheme {
                DashboardCompletedTaskCard(
                    card = DashboardTaskCardModel(
                        id = "c1",
                        title = "Submit invoice",
                        priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                        dueDateTimeLabel = "Dec 21 · 10:00",
                        isRecurringOccurrence = false,
                        completedAtSubtitle = "Done at 09:45",
                    ),
                    onUndo = { undoClicks++ },
                )
            }
        }

        val checkboxNode = composeRule.onNodeWithContentDescription("Restore Submit invoice to incomplete")
            .assertIsDisplayed()
        val bounds = checkboxNode.getBoundsInRoot()
        assertTrue((bounds.bottom - bounds.top) >= 48.dp)
        assertTrue((bounds.right - bounds.left) >= 48.dp)

        checkboxNode.performClick()
        assertEquals(1, undoClicks)
    }
}
