package com.daymark.app.presentation.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.RectangleShape
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSpacing

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenProfile: () -> Unit,
    onOpenDailyProgress: () -> Unit,
    onOpenStrictTracking: () -> Unit,
    onOpenTaskArchive: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenDataManagement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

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
                title = "Settings",
                subtitle = "Local-first preferences & analytics",
                trailingContent = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.OfflinePin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Offline Ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenProfile),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(DaymarkSpacing.GutterMd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = state.profileInitials,
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = state.profileDisplayName.ifBlank { "Local Profile" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = if (state.profileDisplayName.isBlank()) {
                                            "Tap to customize · No account required"
                                        } else {
                                            "Local Profile · No account required"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item {
                    SettingsGroup(title = "PRODUCTIVITY & ARCHIVE") {
                        SettingsNavRow(
                            icon = Icons.Outlined.Analytics,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = "Daily Progress",
                            subtitle = "Completion charts, weekly & monthly stats",
                            onClick = onOpenDailyProgress,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        SettingsNavRow(
                            icon = Icons.AutoMirrored.Outlined.FactCheck,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = "Strict Tracking",
                            subtitle = "On-time vs late, missed & rescheduled",
                            onClick = onOpenStrictTracking,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        SettingsNavRow(
                            icon = Icons.Outlined.Inventory2,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            title = "Task Archive",
                            subtitle = "Restore or permanently delete tasks",
                            onClick = onOpenTaskArchive,
                        )
                    }
                }

                item {
                    SettingsGroup(title = "PREFERENCES") {
                        SettingsNavRow(
                            icon = Icons.Outlined.Palette,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = "Appearance",
                            subtitle = "Light, Dark, System, Monochrome",
                            onClick = onOpenAppearance,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        SettingsNavRow(
                            icon = Icons.Outlined.Notifications,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = "Notifications",
                            subtitle = "Local reminders & overdue alerts",
                            onClick = onOpenNotifications,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        val hapticsInteraction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .daymarkPressFeedback(
                                    interactionSource = hapticsInteraction,
                                    pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                )
                                .daymarkPointerHoverOverlay(
                                    interactionSource = hapticsInteraction,
                                    shape = RectangleShape,
                                )
                                .clickable(
                                    interactionSource = hapticsInteraction,
                                    indication = LocalIndication.current,
                                ) { viewModel.setHapticsEnabled(!state.hapticsEnabled) }
                                .padding(DaymarkSpacing.GutterMd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Vibration,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column {
                                    Text(
                                        text = "Haptic Feedback",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Vibrate on complete, undo & save",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Checkbox(
                                checked = state.hapticsEnabled,
                                onCheckedChange = viewModel::setHapticsEnabled,
                            )
                        }
                    }
                }

                item {
                    SettingsGroup(title = "DATA & ABOUT") {
                        SettingsNavRow(
                            icon = Icons.Outlined.Storage,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = "Data Management",
                            subtitle = "Local backup, export & optional sync",
                            onClick = onOpenDataManagement,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Column(
                            modifier = Modifier.padding(DaymarkSpacing.GutterMd),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "About Daymark",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "v2.4.0",
                                    style = DaymarkMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "100% local-first personal productivity. Your tasks, history, and analytics stay on this Android device unless you enable optional cloud backup.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .daymarkPressFeedback(
                interactionSource = interactionSource,
                pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
            )
            .daymarkPointerHoverOverlay(
                interactionSource = interactionSource,
                shape = RectangleShape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(DaymarkSpacing.GutterMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
