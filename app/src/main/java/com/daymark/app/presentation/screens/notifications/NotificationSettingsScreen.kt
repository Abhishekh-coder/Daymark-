package com.daymark.app.presentation.screens.notifications

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.domain.model.ReminderLeadTime
import com.daymark.app.domain.notification.NotificationPostResult
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkTimePickerDialog
import com.daymark.app.presentation.components.DaymarkToggleRow
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val SummaryTimeFmt = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun NotificationSettingsScreen(
    viewModel: NotificationSettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissionsAndReconcile()
        if (!granted) {
            openAppNotificationSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsAndReconcile()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    NotificationSettingsContent(
        state = state,
        onBack = onBack,
        onToggleLocalNotifications = viewModel::setNotificationsEnabled,
        onSelectLeadTime = viewModel::selectDefaultLeadTime,
        onSelectSummaryTime = viewModel::setDailyOverdueSummaryTime,
        onToggleSoundAndVibration = viewModel::setSoundAndVibrationEnabled,
        onToggleQuickComplete = viewModel::setQuickCompleteActionEnabled,
        onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openAppNotificationSettings(context)
            }
        },
        onOpenExactAlarmSettings = { openExactAlarmSettings(context) },
        onOpenBatteryOptimizationSettings = { openBatterySettings(context) },
        onOpenReminderChannelSettings = { openReminderChannelSettings(context) },
        onSendTestNotification = viewModel::sendTestNotification,
        modifier = modifier,
    )
}

@Composable
fun NotificationSettingsContent(
    state: NotificationSettingsUiState,
    onBack: () -> Unit,
    onToggleLocalNotifications: (Boolean) -> Unit,
    onSelectLeadTime: (ReminderLeadTime) -> Unit,
    onSelectSummaryTime: (LocalTime) -> Unit,
    onToggleSoundAndVibration: (Boolean) -> Unit,
    onToggleQuickComplete: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    onOpenReminderChannelSettings: () -> Unit = {},
    onSendTestNotification: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showSummaryTimePicker by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            DaymarkSubScreenHeader(
                title = "Notifications",
                onBackClick = onBack,
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
            ) {
                item {
                    DaymarkSectionCard {
                        DaymarkToggleRow(
                            title = "Local Notifications",
                            subtitle = "Scheduled on-device via Android AlarmManager",
                            checked = state.localNotificationsEnabled,
                            onCheckedChange = onToggleLocalNotifications,
                        )
                    }
                }

                item {
                    DaymarkSectionCard {
                        Text(
                            text = "Delivery & Permission Status",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        if (!state.hasPostNotificationsPermission) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Notification permission denied. Core task tracking continues normally offline, and reminders stay queued until notifications are allowed.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Button(
                                        onClick = onRequestNotificationPermission,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(text = "Grant Notification Permission")
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Notification Permission: Granted",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        if (!state.canScheduleExactAlarms) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Exact alarm permission unavailable. Daymark uses Android's inexact fallback alarms, which may be delayed under Doze or battery saver.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedButton(
                                        onClick = onOpenExactAlarmSettings,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(text = "Allow Exact Alarms")
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Exact-Time Alarms: Available",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (!state.ignoringBatteryOptimizations) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "OEM battery optimization may defer alarms when idle.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                OutlinedButton(
                                    onClick = onOpenBatteryOptimizationSettings,
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(text = "Battery")
                                }
                            }
                        }

                        if (!state.channelSoundEnabled || !state.channelImportanceSufficient) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val reason = when {
                                        !state.channelImportanceSufficient ->
                                            "Reminder channel importance is set to silent in Android Settings. Daymark respects your system channel preference."
                                        else ->
                                            "Notification sound is disabled for the Task Reminders channel in Android Settings. Daymark will not override your preference."
                                    }
                                    Text(
                                        text = reason,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    OutlinedButton(
                                        onClick = onOpenReminderChannelSettings,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(text = "Open Channel Sound Settings")
                                    }
                                }
                            }
                        }

                        if (state.soundAndVibration && (!state.deviceRingerNormal || state.dndActive)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text(
                                text = when {
                                    state.dndActive -> "Do Not Disturb is active. Reminder sounds follow your Android DND settings."
                                    else -> "Device ringer is set to Silent or Vibrate. Reminder alerts follow your device volume mode."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (!state.appNotificationsEnabled) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text(
                                text = "App-level notifications are disabled in Android Settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        OutlinedButton(
                            onClick = onSendTestNotification,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = "Send Test Notification")
                        }

                        state.lastTestNotificationResult?.let { result ->
                            val (statusText, isError) = formatTestNotificationResult(result)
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
                                    text = statusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        Text(
                            text = "Scheduled: ${state.scheduledRemindersCount}  |  Queued (permission): ${state.permissionBlockedRemindersCount}",
                            style = DaymarkMonoTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item {
                    DaymarkSectionCard {
                        Text(
                            text = "Reminder Preferences",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Default Lead Time",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val reducedMotion = LocalReducedMotion.current
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                ReminderLeadTime.FIFTEEN_MINUTES,
                                ReminderLeadTime.THIRTY_MINUTES,
                                ReminderLeadTime.AT_DUE_TIME,
                                ReminderLeadTime.ONE_HOUR,
                                ReminderLeadTime.MORNING_OF,
                            ).forEach { lead ->
                                val selected = lead == state.defaultLeadTime
                                val interactionSource = remember { MutableInteractionSource() }
                                val bgColor by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    label = "notifLeadBg_${lead.name}",
                                )
                                val fgColor by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    animationSpec = DaymarkMotionTokens.specSmall(reducedMotion),
                                    label = "notifLeadFg_${lead.name}",
                                )
                                val shape = RoundedCornerShape(12.dp)
                                Surface(
                                    shape = shape,
                                    color = bgColor,
                                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .daymarkPressFeedback(
                                            interactionSource = interactionSource,
                                            pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                        )
                                        .daymarkPointerHoverOverlay(
                                            interactionSource = interactionSource,
                                            shape = shape,
                                        )
                                        .clickable(
                                            interactionSource = interactionSource,
                                            indication = LocalIndication.current,
                                        ) { onSelectLeadTime(lead) },
                                ) {
                                    Text(
                                        text = lead.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = fgColor,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clickable { showSummaryTimePicker = true },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Daily Pending Tasks Reminder",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Summarizes incomplete tasks still pending for today. Does not change due dates, assign due times, or mark tasks Overdue.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = state.dailyOverdueSummaryTimeLocal.format(SummaryTimeFmt),
                                    style = DaymarkMonoTextStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                item {
                    DaymarkSectionCard {
                        DaymarkToggleRow(
                            title = "Sound & Vibration",
                            checked = state.soundAndVibration,
                            onCheckedChange = onToggleSoundAndVibration,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        DaymarkToggleRow(
                            title = "Show Quick Complete Action",
                            checked = state.quickCompleteAction,
                            onCheckedChange = onToggleQuickComplete,
                        )
                    }
                }
            }
        }
    }

    if (showSummaryTimePicker) {
        DaymarkTimePickerDialog(
            title = "Daily Overdue Summary Time",
            initialTime = state.dailyOverdueSummaryTimeLocal,
            onTimeSelected = { picked -> onSelectSummaryTime(picked) },
            onClear = null,
            onDismiss = { showSummaryTimePicker = false },
        )
    }
}

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    } else {
        openAppNotificationSettings(context)
    }
}

private fun openBatterySettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openReminderChannelSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, com.daymark.app.core.notification.NotificationChannels.CHANNEL_TASK_REMINDERS)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    } else {
        openAppNotificationSettings(context)
    }
}

private fun formatTestNotificationResult(result: NotificationPostResult): Pair<String, Boolean> =
    when (result) {
        NotificationPostResult.Posted ->
            "Test notification accepted by Android. Audible sound and heads-up banners still depend on system DND, ringer volume, and channel settings." to false
        NotificationPostResult.BlockedRuntimePermission ->
            "Blocked: Android notification permission (POST_NOTIFICATIONS) is denied." to true
        NotificationPostResult.BlockedAppNotificationsDisabled ->
            "Blocked: App-level notifications are disabled in Android Settings." to true
        is NotificationPostResult.BlockedChannelDisabled ->
            "Blocked: Notification channel (${result.channelId}) is turned off in Android Settings." to true
        is NotificationPostResult.BlockedChannelConfiguration ->
            "Blocked: ${result.reason}" to true
        is NotificationPostResult.SecurityOrPlatformFailure ->
            "Submission failed${result.reason?.let { ": $it" } ?: "."}" to true
    }
