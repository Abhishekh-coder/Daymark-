package com.daymark.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.TaskItem
import com.daymark.app.domain.model.TaskSection
import com.daymark.app.presentation.components.DailyProgressSummaryCard
import com.daymark.app.presentation.components.DashboardCompletedTaskCard
import com.daymark.app.presentation.components.DashboardTaskCard
import com.daymark.app.presentation.components.DashboardTaskCardModel
import com.daymark.app.presentation.components.TaskCard
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DaymarkPhase1UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dashboardSummaryCard_displaysSeparateMetrics() {
        composeRule.setContent {
            DaymarkTheme {
                DailyProgressSummaryCard(
                    scheduledTodayCount = 6,
                    completedTodayCount = 2,
                    pendingTodayCount = 4,
                    overdueCount = 2,
                    completionPercent = 33,
                )
            }
        }

        composeRule.onNodeWithText("Daily Progress").assertIsDisplayed()
        composeRule.onNodeWithText("Scheduled").assertIsDisplayed()
        composeRule.onNodeWithText("Completed").assertIsDisplayed()
        composeRule.onNodeWithText("Pending").assertIsDisplayed()
        composeRule.onNodeWithText("Overdue").assertIsDisplayed()
        composeRule.onNodeWithText("33%").assertIsDisplayed()
    }

    @Test
    fun taskCard_displaysTitleAndPriorityBadge() {
        val sample = TaskItem(
            id = "1",
            title = "Offline Verification Task",
            priority = EisenhowerPriority.IMPORTANT_URGENT,
            dueDate = LocalDate.of(2026, 12, 10),
            dueTime = LocalTime.of(15, 0),
            section = TaskSection.TODAY,
        )
        composeRule.setContent {
            DaymarkTheme {
                TaskCard(
                    task = sample,
                    isOverdue = false,
                    onToggleComplete = {},
                    onCardClick = {},
                    onMenuClick = {},
                )
            }
        }

        composeRule.onNodeWithText("Offline Verification Task").assertIsDisplayed()
        composeRule.onNodeWithText("Important + Urgent").assertIsDisplayed()
    }

    @Test
    fun dashboardLazyColumn_scrollCompleteUndoAndLiveUpdates_preserveLabelsAndAvoidStaleState() {
        val initialCards = (1..120).map { i ->
            DashboardTaskCardModel(
                id = "card-$i",
                title = "Scroll Item %03d".format(i),
                priority = EisenhowerPriority.entries[(i - 1) % 4],
                dueDateTimeLabel = if (i % 2 == 0) "Dec 18 · 17:30" else "Dec 18 · No time",
                isRecurringOccurrence = i % 5 == 0,
            )
        }
        var todayCards by mutableStateOf(initialCards)
        var completedCards by mutableStateOf(emptyList<DashboardTaskCardModel>())
        var lastClickedId: String? = null

        composeRule.setContent {
            DaymarkTheme {
                LazyColumn(contentPadding = PaddingValues(16.dp)) {
                    items(todayCards, key = { "today-${it.id}" }, contentType = { "task_card" }) { card ->
                        DashboardTaskCard(
                            card = card,
                            isOverdue = false,
                            onToggleComplete = { id ->
                                val target = todayCards.firstOrNull { it.id == id } ?: return@DashboardTaskCard
                                todayCards = todayCards.filterNot { it.id == id }
                                completedCards = completedCards + target.copy(
                                    completedAtSubtitle = "Done at 21:05 · Late",
                                    completedLate = true,
                                )
                            },
                            onCardClick = { id -> lastClickedId = id },
                            onMenuClick = {},
                        )
                    }
                    items(completedCards, key = { "completed-${it.id}" }, contentType = { "completed_card" }) { card ->
                        DashboardCompletedTaskCard(
                            card = card,
                            onUndo = { id ->
                                val target = completedCards.firstOrNull { it.id == id } ?: return@DashboardCompletedTaskCard
                                completedCards = completedCards.filterNot { it.id == id }
                                todayCards = todayCards + target.copy(completedAtSubtitle = null, completedLate = false)
                            },
                        )
                    }
                }
            }
        }

        // 1. Scroll down 120-item LazyColumn -> verify priority + formatted date/time label.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Scroll Item 080"))
        composeRule.onNodeWithText("Scroll Item 080").assertIsDisplayed()
        composeRule.onAllNodesWithText("Important + Not Urgent")[0].assertIsDisplayed()
        composeRule.onAllNodesWithText("Dec 18 · 17:30")[0].assertIsDisplayed()

        // 2. Complete while scrolled -> card leaves today list and renders in Completed with Undo.
        composeRule.onNodeWithContentDescription("Mark Scroll Item 080 complete").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Done at 21:05 · Late"))
        composeRule.onNodeWithText("Done at 21:05 · Late").assertIsDisplayed()

        // 3. Undo restores item cleanly back to Today list.
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Scroll Item 080"))
        composeRule.onNodeWithText("Scroll Item 080").assertIsDisplayed()

        // 4. Live ViewModel mutation while rendered -> updated title & callback ID reflect new state (no stale data).
        todayCards = todayCards.map {
            if (it.id == "card-80") it.copy(title = "Scroll Item 080 Updated", dueDateTimeLabel = "Dec 19 · 09:00") else it
        }
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Scroll Item 080 Updated"))
        composeRule.onNodeWithText("Scroll Item 080 Updated").assertIsDisplayed()
        composeRule.onNodeWithText("Dec 19 · 09:00").assertIsDisplayed()
        composeRule.onNodeWithText("Scroll Item 080 Updated").performClick()
        org.junit.Assert.assertEquals("card-80", lastClickedId)
    }
}
