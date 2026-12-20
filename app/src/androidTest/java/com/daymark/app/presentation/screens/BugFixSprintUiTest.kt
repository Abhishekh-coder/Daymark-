package com.daymark.app.presentation.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.daymark.app.MainActivity
import com.daymark.app.presentation.screens.notifications.NotificationSettingsContent
import com.daymark.app.presentation.screens.notifications.NotificationSettingsUiState
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AddTaskKeyboardAndFocusUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun addTaskWizard_clearsTextFocusOnSchedulePickerAndReturningToDetails() {
        composeRule.onNodeWithText("Add Task").performClick()

        val titleField = composeRule.onAllNodes(hasSetTextAction())[0]
        titleField.performClick()
        titleField.performTextInput("Focus Check Task")

        // Advance to Priority, then Date, Time & Recurrence
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Important + Urgent").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Date & Time").assertIsDisplayed()

        // Open Due Date picker and cancel without focusing any text field
        composeRule.onNodeWithText("Due Date").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Date & Time").assertIsDisplayed()

        // Return to Details via chip -> preserved text, not auto-focused
        composeRule.onNodeWithText("1. Details").performClick()
        composeRule.onNode(hasText("Focus Check Task").and(hasSetTextAction()))
            .assertIsDisplayed()
            .assertIsNotFocused()
    }
}

@RunWith(AndroidJUnit4::class)
class NotificationSoundDiagnosticsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun notificationSettings_explainsWhenChannelSoundIsDisabled() {
        var openedChannelSettings = false
        composeRule.setContent {
            DaymarkTheme {
                NotificationSettingsContent(
                    state = NotificationSettingsUiState(
                        hasPostNotificationsPermission = true,
                        canScheduleExactAlarms = true,
                        ignoringBatteryOptimizations = true,
                        channelSoundEnabled = false,
                        channelImportanceSufficient = true,
                        deviceRingerNormal = false,
                        dndActive = true,
                    ),
                    onBack = {},
                    onToggleLocalNotifications = {},
                    onSelectLeadTime = {},
                    onSelectSummaryTime = {},
                    onToggleSoundAndVibration = {},
                    onToggleQuickComplete = {},
                    onRequestNotificationPermission = {},
                    onOpenExactAlarmSettings = {},
                    onOpenBatteryOptimizationSettings = {},
                    onOpenReminderChannelSettings = { openedChannelSettings = true },
                )
            }
        }

        composeRule.onNodeWithText("Open Channel Sound Settings")
            .assertIsDisplayed()
            .performClick()
        assertTrue(openedChannelSettings)
        composeRule.onNodeWithText("Do Not Disturb is active. Reminder sounds follow your Android DND settings.")
            .assertIsDisplayed()
    }
}
