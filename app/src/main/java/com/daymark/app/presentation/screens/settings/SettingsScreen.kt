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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.BuildConfig
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.ProfileAvatar
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkSizes
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.update.AppUpdateUiState

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    updateState: AppUpdateUiState = AppUpdateUiState(
        currentVersionName = BuildConfig.VERSION_NAME,
        currentVersionCode = BuildConfig.VERSION_CODE,
    ),
    onCheckForUpdates: () -> Unit = {},
    onViewUpdateDetails: () -> Unit = {},
    onOpenProfile: () -> Unit,
    onOpenDailyProgress: () -> Unit,
    onOpenStrictTracking: () -> Unit,
    onOpenTaskArchive: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenPermissionsAccess: () -> Unit = {},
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

            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val horizontalGutter = when {
                    maxWidth < 360.dp -> 12.dp
                    maxWidth >= 600.dp -> DaymarkSpacing.GutterLg
                    else -> DaymarkSpacing.GutterMd
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp),
                    contentPadding = PaddingValues(
                        horizontal = horizontalGutter,
                        vertical = DaymarkSpacing.GutterMd,
                    ),
                    verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
                ) {
                    item {
                        val profileInteraction = remember { MutableInteractionSource() }
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .daymarkPressFeedback(
                                    interactionSource = profileInteraction,
                                    pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                )
                                .daymarkPointerHoverOverlay(
                                    interactionSource = profileInteraction,
                                    shape = RoundedCornerShape(22.dp),
                                )
                                .clickable(
                                    interactionSource = profileInteraction,
                                    indication = LocalIndication.current,
                                    onClick = onOpenProfile,
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(DaymarkSpacing.GutterMd),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            ) {
                                ProfileAvatar(
                                    photoUri = state.profilePhotoUri,
                                    initials = state.profileInitials,
                                    size = DaymarkSizes.AvatarMd,
                                    initialsTextStyle = MaterialTheme.typography.headlineMedium,
                                    decodeBitmap = viewModel::decodeAvatarBitmap,
                                    border = BorderStroke(
                                        width = 1.5.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                    ),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = state.profileDisplayName.ifBlank { "Local Profile" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (state.profileDisplayName.isBlank()) {
                                            "Tap to customize · No account required"
                                        } else {
                                            "Local Profile · No account required"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Text(
                                        text = "Edit Profile",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(
                                            horizontal = 12.dp,
                                            vertical = 6.dp,
                                        ),
                                    )
                                }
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
                        SettingsNavRow(
                            icon = Icons.Outlined.VerifiedUser,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = "Permissions & Notifications",
                            subtitle = "Notification permission, channels, exact alarms & battery",
                            onClick = onOpenPermissionsAccess,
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
                    SettingsGroup(title = "APP UPDATES") {
                        val updateSubtitle = when {
                            updateState.isChecking -> "Checking GitHub Releases…"
                            updateState.statusMessage != null -> updateState.statusMessage
                            updateState.availableRelease != null -> "Update available: v${updateState.availableRelease.versionName}"
                            else -> "Check GitHub Releases for newer Daymark builds"
                        }
                        val updateInteraction = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .daymarkPressFeedback(
                                    interactionSource = updateInteraction,
                                    pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                )
                                .daymarkPointerHoverOverlay(
                                    interactionSource = updateInteraction,
                                    shape = RectangleShape,
                                )
                                .clickable(
                                    enabled = !updateState.isChecking,
                                    interactionSource = updateInteraction,
                                    indication = LocalIndication.current,
                                    onClick = onCheckForUpdates,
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
                                    imageVector = Icons.Outlined.SystemUpdate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column {
                                    Text(
                                        text = "Check for Updates",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = updateSubtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (updateState.statusIsError) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                            if (updateState.isChecking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (updateState.availableRelease != null && !updateState.isChecking) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            SettingsNavRow(
                                icon = Icons.Outlined.SystemUpdate,
                                iconTint = MaterialTheme.colorScheme.primary,
                                title = "View Update Details (v${updateState.availableRelease.versionName})",
                                subtitle = "See release notes and install instructions",
                                onClick = onViewUpdateDetails,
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
                                    text = "v${BuildConfig.VERSION_NAME}",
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
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 1.dp,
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
