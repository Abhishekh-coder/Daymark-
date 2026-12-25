package com.daymark.app.presentation.screens.permissions

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.core.notification.NotificationChannels
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.domain.notification.PermissionStatusSnapshot
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.theme.DaymarkSpacing

@Composable
fun PermissionsAccessScreen(
    viewModel: PermissionsAccessViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val showSettingsError: (String) -> Unit = { message ->
        coroutineScope.launch { snackbarHostState.showSnackbar(message) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refresh()
        if (!granted) {
            openAppNotificationSettings(context, showSettingsError)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    PermissionsAccessContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openAppNotificationSettings(context, showSettingsError)
            }
        },
        onOpenAppNotificationSettings = { openAppNotificationSettings(context, showSettingsError) },
        onOpenTaskChannelSettings = {
            openChannelSettings(context, NotificationChannels.CHANNEL_TASK_REMINDERS, showSettingsError)
        },
        onOpenSummaryChannelSettings = {
            openChannelSettings(context, NotificationChannels.CHANNEL_OVERDUE_SUMMARY, showSettingsError)
        },
        onOpenExactAlarmSettings = { openExactAlarmSettings(context, showSettingsError) },
        onOpenBatterySettings = { openBatterySettings(context, showSettingsError) },
        onSendTestNotification = viewModel::sendTestNotification,
        modifier = modifier,
    )
}

@Composable
fun PermissionsAccessContent(
    state: PermissionsAccessUiState,
    onBack: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenTaskChannelSettings: () -> Unit,
    onOpenSummaryChannelSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSendTestNotification: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val snapshot = state.snapshot

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            DaymarkSubScreenHeader(
                title = "Permissions & Notifications",
                onBackClick = onBack,
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
            ) {
                item {
                    NotificationsCapabilityCard(
                        snapshot = snapshot,
                        lastTestResult = state.lastTestNotificationResult,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        onOpenAppNotificationSettings = onOpenAppNotificationSettings,
                        onOpenTaskChannelSettings = onOpenTaskChannelSettings,
                        onOpenSummaryChannelSettings = onOpenSummaryChannelSettings,
                        onSendTestNotification = onSendTestNotification,
                    )
                }

                item {
                    ExactAlarmsCapabilityCard(
                        snapshot = snapshot,
                        onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    )
                }

                item {
                    BackgroundExecutionCard(
                        snapshot = snapshot,
                        onOpenBatterySettings = onOpenBatterySettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationsCapabilityCard(
    snapshot: PermissionStatusSnapshot,
    lastTestResult: NotificationPostResult?,
    onRequestNotificationPermission: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenTaskChannelSettings: () -> Unit,
    onOpenSummaryChannelSettings: () -> Unit,
    onSendTestNotification: () -> Unit,
) {
    var showWhy by remember { mutableStateOf(false) }

    DaymarkSectionCard {
        Text(
            text = "Notifications",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Controls whether Daymark can submit task reminders and your daily pending summary.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        CapabilityStatusRow(
            label = "Runtime Permission",
            value = when {
                !snapshot.runtimeNotificationPermissionRequired -> "Not required"
                snapshot.hasPostNotificationsPermission -> "Granted"
                else -> "Denied"
            },
            isHealthy = !snapshot.runtimeNotificationPermissionRequired || snapshot.hasPostNotificationsPermission,
        )
        CapabilityStatusRow(
            label = "App-Level Notifications",
            value = if (snapshot.appNotificationsEnabled) "Enabled" else "Disabled in System Settings",
            isHealthy = snapshot.appNotificationsEnabled,
        )
        CapabilityStatusRow(
            label = "Task Reminders Channel",
            value = formatChannelSummary(
                exists = snapshot.reminderChannelExists,
                importance = snapshot.reminderChannelImportance,
                soundEnabled = snapshot.channelSoundEnabled,
                vibrationEnabled = snapshot.reminderChannelVibrationEnabled,
            ),
            isHealthy = snapshot.reminderChannelExists &&
                snapshot.channelImportanceSufficient &&
                snapshot.channelSoundEnabled,
        )
        CapabilityStatusRow(
            label = "Daily Pending Tasks Channel",
            value = formatChannelSummary(
                exists = snapshot.summaryChannelExists,
                importance = snapshot.summaryChannelImportance,
                soundEnabled = snapshot.summaryChannelSoundEnabled,
                vibrationEnabled = snapshot.summaryChannelVibrationEnabled,
            ),
            isHealthy = snapshot.summaryChannelExists &&
                snapshot.summaryChannelImportance >= NotificationManager.IMPORTANCE_DEFAULT,
        )
        CapabilityStatusRow(
            label = "Ringer & Do Not Disturb",
            value = when {
                snapshot.dndActive -> "Do Not Disturb active"
                !snapshot.deviceRingerNormal -> "Silent / Vibrate mode"
                else -> "Normal audio"
            },
            isHealthy = !snapshot.dndActive && snapshot.deviceRingerNormal,
        )

        TextButton(onClick = { showWhy = !showWhy }) {
            Text(text = if (showWhy) "Hide why this matters" else "Why is this needed?")
        }
        AnimatedVisibility(visible = showWhy) {
            Text(
                text = "Android requires runtime permission (Android 13+), app-level enablement, and active notification channels. Daymark never recreates channels to bypass your system preferences.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!snapshot.hasPostNotificationsPermission) {
            Button(
                onClick = onRequestNotificationPermission,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = "Grant Notification Permission")
            }
        } else {
            OutlinedButton(
                onClick = onOpenAppNotificationSettings,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = "Open App Notification Settings")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onOpenTaskChannelSettings,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = "Task Channel")
            }
            OutlinedButton(
                onClick = onOpenSummaryChannelSettings,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = "Summary Channel")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        OutlinedButton(
            onClick = onSendTestNotification,
            shape = androidx.compose.foundation.shape.CircleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = "Send Test Notification")
        }

        lastTestResult?.let { result ->
            val (text, isError) = when (result) {
                NotificationPostResult.Posted ->
                    "Test notification accepted by Android. Audible sound and popups depend on DND, ringer volume, and channel settings." to false
                NotificationPostResult.BlockedRuntimePermission ->
                    "Blocked: Notification permission is denied." to true
                NotificationPostResult.BlockedAppNotificationsDisabled ->
                    "Blocked: App-level notifications are disabled in Android Settings." to true
                is NotificationPostResult.BlockedChannelDisabled ->
                    "Blocked: Channel (${result.channelId}) is turned off." to true
                is NotificationPostResult.BlockedChannelConfiguration ->
                    "Blocked: ${result.reason}" to true
                is NotificationPostResult.SecurityOrPlatformFailure ->
                    "Failed${result.reason?.let { ": $it" } ?: "."}" to true
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isError) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun ExactAlarmsCapabilityCard(
    snapshot: PermissionStatusSnapshot,
    onOpenExactAlarmSettings: () -> Unit,
) {
    var showWhy by remember { mutableStateOf(false) }

    DaymarkSectionCard {
        Text(
            text = "Exact Alarms",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        CapabilityStatusRow(
            label = "Exact Alarm Access",
            value = when {
                !snapshot.exactAlarmApplicable -> "System-granted (< Android 12)"
                snapshot.canScheduleExactAlarms -> "Allowed"
                else -> "Unavailable (inexact fallback)"
            },
            isHealthy = snapshot.canScheduleExactAlarms,
        )
        TextButton(onClick = { showWhy = !showWhy }) {
            Text(text = if (showWhy) "Hide why this matters" else "Why is this needed?")
        }
        AnimatedVisibility(visible = showWhy) {
            Text(
                text = "Without exact alarm access on Android 12+, reminders fall back to inexact alarms that Android may delay during Doze or battery saver.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (snapshot.exactAlarmApplicable) {
            OutlinedButton(
                onClick = onOpenExactAlarmSettings,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = if (snapshot.canScheduleExactAlarms) "Review Exact Alarm Access" else "Allow Exact Alarms")
            }
        }
    }
}

@Composable
private fun BackgroundExecutionCard(
    snapshot: PermissionStatusSnapshot,
    onOpenBatterySettings: () -> Unit,
) {
    DaymarkSectionCard {
        Text(
            text = "Background Execution & OEM Guidance",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        CapabilityStatusRow(
            label = "Battery Optimization",
            value = if (snapshot.ignoringBatteryOptimizations) "Unrestricted" else "Optimized (may defer alarms)",
            isHealthy = snapshot.ignoringBatteryOptimizations,
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Android exposes battery optimization status above, but OEM features (such as OnePlus / OxygenOS Auto-launch, App Battery Management, and Sleep Standby Optimization) cannot be queried directly by apps. If reminders are delayed on OnePlus devices, set Battery Usage to Allow Background Activity and verify channel banners & sound.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }
        OutlinedButton(
            onClick = onOpenBatterySettings,
            shape = androidx.compose.foundation.shape.CircleShape,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = "Open Battery Optimization Settings")
        }
    }
}

@Composable
private fun CapabilityStatusRow(
    label: String,
    value: String,
    isHealthy: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Surface(
            shape = androidx.compose.foundation.shape.CircleShape,
            color = if (isHealthy) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
            },
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = if (isHealthy) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

private fun formatChannelSummary(
    exists: Boolean,
    importance: Int,
    soundEnabled: Boolean,
    vibrationEnabled: Boolean,
): String {
    if (!exists) return "Not created"
    if (importance == NotificationManager.IMPORTANCE_NONE) return "Disabled"
    val impLabel = when (importance) {
        NotificationManager.IMPORTANCE_HIGH, NotificationManager.IMPORTANCE_MAX -> "High"
        NotificationManager.IMPORTANCE_DEFAULT -> "Default"
        NotificationManager.IMPORTANCE_LOW -> "Low (Silent)"
        else -> "Min"
    }
    val soundLabel = if (soundEnabled) "Sound On" else "Muted"
    val vibLabel = if (vibrationEnabled) "Vibrate" else "No Vibrate"
    return "$impLabel · $soundLabel · $vibLabel"
}

private fun openAppNotificationSettings(
    context: Context,
    onError: (String) -> Unit = {},
) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    launchSettingsWithFallback(context, intent, buildAppDetailsIntent(context), onError)
}

private fun openChannelSettings(
    context: Context,
    channelId: String,
    onError: (String) -> Unit = {},
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val appNotifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        launchSettingsWithFallback(
            context = context,
            primaryIntent = intent,
            fallbackIntent = appNotifIntent,
            onError = onError,
            secondaryFallbackIntent = buildAppDetailsIntent(context),
        )
    } else {
        openAppNotificationSettings(context, onError)
    }
}

private fun openExactAlarmSettings(
    context: Context,
    onError: (String) -> Unit = {},
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        launchSettingsWithFallback(context, intent, buildAppDetailsIntent(context), onError)
    } else {
        openAppNotificationSettings(context, onError)
    }
}

private fun openBatterySettings(
    context: Context,
    onError: (String) -> Unit = {},
) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    launchSettingsWithFallback(context, intent, buildAppDetailsIntent(context), onError)
}

private fun buildAppDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${context.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

private fun launchSettingsWithFallback(
    context: Context,
    primaryIntent: Intent,
    fallbackIntent: Intent,
    onError: (String) -> Unit,
    secondaryFallbackIntent: Intent? = null,
) {
    if (runCatching { context.startActivity(primaryIntent) }.isSuccess) return
    if (runCatching { context.startActivity(fallbackIntent) }.isSuccess) return
    if (secondaryFallbackIntent != null && runCatching { context.startActivity(secondaryFallbackIntent) }.isSuccess) return
    onError("Unable to open Android Settings on this device. Please open Settings manually.")
}
