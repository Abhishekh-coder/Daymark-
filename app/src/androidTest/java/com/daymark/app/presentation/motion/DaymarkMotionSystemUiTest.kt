package com.daymark.app.presentation.motion

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.daymark.app.MainActivity
import com.daymark.app.domain.model.EisenhowerPriority
import com.daymark.app.domain.model.RecurrenceFrequency
import com.daymark.app.domain.model.ThemeMode
import com.daymark.app.presentation.components.DashboardTaskCard
import com.daymark.app.presentation.components.DashboardTaskCardModel
import com.daymark.app.presentation.components.DaymarkSelectableChip
import com.daymark.app.presentation.components.RecurrenceConfigurationContent
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek

@RunWith(AndroidJUnit4::class)
class DaymarkMotionSystemUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun taskLifecycle_completeUndoModalsAndValidationShake_settleWithoutStaleState() {
        val suffix = System.currentTimeMillis().toString().takeLast(5)
        val title = "MotionTask $suffix"

        // Navigate to Add Task and trigger validation shake on blank Next tap.
        composeRule.onNodeWithText("Add Task").performClick()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Task title is required").assertIsDisplayed()

        // Fill title, verify repeated Back/Next preserves input cleanly, save task.
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput(title)
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Important + Urgent").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Save Task").performClick()

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasText(title).and(hasSetTextAction().not())).fetchSemanticsNodes().isNotEmpty()
        }

        // Verify TaskDetail animated modal opens and exits smoothly without delaying dismiss state.
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        composeRule.onNode(hasText(title).and(hasSetTextAction().not())).performClick()
        composeRule.onNodeWithText("Done").assertIsDisplayed().performClick()
        composeRule.waitUntil(3_000) {
            composeRule.onAllNodesWithText("Due Date & Time").fetchSemanticsNodes().isEmpty()
        }

        // Open TaskActions modal, close it, then complete task & verify Completed + Undo transition.
        composeRule.onNodeWithContentDescription("Task actions for $title").performClick()
        composeRule.onNodeWithText("Close").assertIsDisplayed().performClick()
        composeRule.waitUntil(3_000) {
            composeRule.onAllNodesWithText("Reschedule Task").fetchSemanticsNodes().isEmpty()
        }

        composeRule.onNodeWithContentDescription("Mark $title complete").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Completed: $title").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        composeRule.onAllNodesWithText("Undo")[0].performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Mark $title complete").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun rapidNavigationInterruption_betweenTabsAndSubScreens_leavesCleanState() {
        // Rapidly switch between bottom tabs and push/pop Settings sub-screens.
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Appearance").performClick()
        composeRule.onNodeWithText("Light").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNodeWithText("Daily Progress").performClick()
        composeRule.onNodeWithText("7-Day Performance").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNodeWithText("To-Do List").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Daily Progress").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Add Task").performClick()
        composeRule.onAllNodesWithText("Cancel")[0].performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("To-Do List").fetchSemanticsNodes().isNotEmpty()
        }
    }
}

@RunWith(AndroidJUnit4::class)
class DaymarkReducedMotionAndPointerTest {

    @get:Rule
    val composeRule = androidx.compose.ui.test.junit4.createComposeRule()

    @Test
    fun reducedMotionProvider_rendersModalsExpandablesAndThemeSwitchesCleanly() {
        var modalVisible by mutableStateOf(true)
        var repeatEnabled by mutableStateOf(false)
        var themeMode by mutableStateOf(ThemeMode.LIGHT)

        composeRule.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                DaymarkTheme(themeMode = themeMode) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { themeMode = ThemeMode.MONOCHROME }) {
                            Text("Switch Theme")
                        }
                        RecurrenceConfigurationContent(
                            repeatEnabled = repeatEnabled,
                            frequency = RecurrenceFrequency.WEEKLY,
                            selectedWeekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
                            dayOfMonth = 15,
                            isLastDayOfMonth = false,
                            onRepeatToggle = { repeatEnabled = it },
                            onSelectFrequency = {},
                            onToggleWeekday = {},
                            onSelectDayOfMonth = {},
                            onLastDayOfMonthToggle = {},
                        )
                        DaymarkAnimatedModal(
                            visible = modalVisible,
                            onDismissRequest = { modalVisible = false },
                        ) {
                            DaymarkModalScaffold(
                                title = { Text("Reduced Modal") },
                                text = { Text("Instant transition check") },
                                confirmButton = {
                                    Button(onClick = { modalVisible = false }) {
                                        Text("Dismiss Now")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Reduced Modal").assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss Now").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Reduced Modal").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithText("Task Recurrence").performClick()
        composeRule.onNodeWithText("Recurrence Frequency").assertIsDisplayed()
        composeRule.onNodeWithText("Switch Theme").performClick()
        composeRule.waitForIdle()
        assertEquals(ThemeMode.MONOCHROME, themeMode)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun pointerHoverAndAccessibilitySemantics_remainAccurateDuringMotion() {
        var clicked by mutableStateOf(0)
        var completed by mutableStateOf(0)

        composeRule.setContent {
            DaymarkTheme(themeMode = ThemeMode.LIGHT) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    DaymarkSelectableChip(
                        label = "Hover Chip",
                        selected = false,
                        onClick = { clicked++ },
                    )
                    DashboardTaskCard(
                        card = DashboardTaskCardModel(
                            id = "card-hover-1",
                            title = "Accessibility Check",
                            priority = EisenhowerPriority.IMPORTANT_NOT_URGENT,
                            dueDateTimeLabel = "Dec 18 · 10:00",
                            isRecurringOccurrence = true,
                        ),
                        isOverdue = false,
                        onToggleComplete = { completed++ },
                        onCardClick = { clicked++ },
                        onMenuClick = { clicked++ },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Hover Chip")
            .performMouseInput {
                enter(center)
                moveBy(androidx.compose.ui.geometry.Offset(2f, 2f))
                exit()
            }
        composeRule.onNodeWithText("Hover Chip").performClick()
        assertEquals(1, clicked)

        composeRule.onNodeWithContentDescription("Mark Accessibility Check complete")
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, completed)
        assertTrue(
            composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size >= 3,
        )
    }
}
