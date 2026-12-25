package com.daymark.app.presentation.screens.notifications

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Rule
import org.junit.Test

class NotificationSettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun deniedPermissionAndInexactFallback_displayHonestGuidanceAndActions() {
        composeRule.setContent {
            DaymarkTheme {
                NotificationSettingsContent(
                    state = NotificationSettingsUiState(
                        hasPostNotificationsPermission = false,
                        canScheduleExactAlarms = false,
                        ignoringBatteryOptimizations = false,
                        scheduledRemindersCount = 0,
                        permissionBlockedRemindersCount = 2,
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
                )
            }
        }

        composeRule.onNodeWithText("Grant Notification Permission").assertIsDisplayed()
        composeRule.onNodeWithText("Allow Exact Alarms").assertIsDisplayed()
        composeRule.onNodeWithText("Scheduled: 0  |  Queued (permission): 2").assertIsDisplayed()
        composeRule.onNodeWithText("Send Test Notification").assertIsDisplayed()
    }
}
