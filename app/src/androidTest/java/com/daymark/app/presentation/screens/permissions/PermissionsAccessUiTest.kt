package com.daymark.app.presentation.screens.permissions

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.presentation.theme.DaymarkTheme
import org.junit.Rule
import org.junit.Test

class PermissionsAccessUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun permissionsHub_displaysNotificationExactAlarmAndOemGuidance() {
        composeRule.setContent {
            DaymarkTheme {
                PermissionsAccessContent(
                    state = PermissionsAccessUiState(
                        snapshot = PermissionStatusSnapshot(
                            notificationsEnabledInPrefs = true,
                            hasPostNotificationsPermission = false,
                            appNotificationsEnabled = false,
                            canScheduleExactAlarms = false,
                            ignoringBatteryOptimizations = false,
                        ),
                        lastTestNotificationResult = NotificationPostResult.BlockedAppNotificationsDisabled,
                    ),
                    onBack = {},
                    onRequestNotificationPermission = {},
                    onOpenAppNotificationSettings = {},
                    onOpenTaskChannelSettings = {},
                    onOpenSummaryChannelSettings = {},
                    onOpenExactAlarmSettings = {},
                    onOpenBatterySettings = {},
                    onSendTestNotification = {},
                )
            }
        }

        composeRule.onNodeWithText("Permissions & Notifications").assertIsDisplayed()
        composeRule.onNodeWithText("Notifications").assertIsDisplayed()
        composeRule.onNodeWithText("Send Test Notification").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Blocked: App-level notifications are disabled in Android Settings.")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Exact Alarms"))
        composeRule.onNodeWithText("Exact Alarms").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Background Execution & OEM Guidance"))
        composeRule.onNodeWithText("Background Execution & OEM Guidance").assertIsDisplayed()
    }

    @Test
    fun permissionsHub_belowApi33_showsNotRequiredInsteadOfGranted() {
        composeRule.setContent {
            DaymarkTheme {
                PermissionsAccessContent(
                    state = PermissionsAccessUiState(
                        snapshot = PermissionStatusSnapshot(
                            notificationsEnabledInPrefs = true,
                            hasPostNotificationsPermission = true,
                            canScheduleExactAlarms = true,
                            ignoringBatteryOptimizations = true,
                            runtimeNotificationPermissionRequired = false,
                        ),
                    ),
                    onBack = {},
                    onRequestNotificationPermission = {},
                    onOpenAppNotificationSettings = {},
                    onOpenTaskChannelSettings = {},
                    onOpenSummaryChannelSettings = {},
                    onOpenExactAlarmSettings = {},
                    onOpenBatterySettings = {},
                    onSendTestNotification = {},
                )
            }
        }

        composeRule.onNodeWithText("Not required").assertIsDisplayed()
    }
}
