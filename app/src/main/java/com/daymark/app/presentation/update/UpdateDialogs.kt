package com.daymark.app.presentation.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.daymark.app.domain.update.ReleaseInfo
import com.daymark.app.domain.update.UpdateDownloadState
import com.daymark.app.presentation.motion.DaymarkAnimatedModalHost
import com.daymark.app.presentation.motion.DaymarkModalScaffold
import com.daymark.app.presentation.theme.DaymarkMonoFontFamily
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSizes
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ReleaseDateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

@Composable
fun UpdateModalHosts(
    state: AppUpdateUiState,
    onDismissPopup: () -> Unit,
    onViewDetails: () -> Unit,
    onCloseDetails: () -> Unit,
    onUpdateNow: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
) {
    val activePopupRelease = state.availableRelease.takeIf { state.showUpdateDialog }
    DaymarkAnimatedModalHost(
        targetState = activePopupRelease,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = {
            if (state.downloadState !is UpdateDownloadState.Downloading &&
                state.downloadState !is UpdateDownloadState.Verifying
            ) {
                onDismissPopup()
            }
        },
    ) { release ->
        UpdateAvailableDialogContent(
            release = release,
            currentVersionName = state.currentVersionName,
            downloadState = state.downloadState,
            onDismiss = onDismissPopup,
            onViewDetails = onViewDetails,
            onUpdateNow = onUpdateNow,
            onCancelDownload = onCancelDownload,
            onOpenPermissionSettings = onOpenPermissionSettings,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 420.dp),
        )
    }

    val activeDetailsRelease = state.availableRelease.takeIf { state.showReleaseDetails }
    DaymarkAnimatedModalHost(
        targetState = activeDetailsRelease,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onCloseDetails,
    ) { release ->
        ReleaseDetailsDialogContent(
            release = release,
            currentVersionName = state.currentVersionName,
            onClose = onCloseDetails,
            onUpdateNow = onUpdateNow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 420.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateAvailableDialogContent(
    release: ReleaseInfo,
    currentVersionName: String,
    downloadState: UpdateDownloadState,
    onDismiss: () -> Unit,
    onViewDetails: () -> Unit,
    onUpdateNow: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isBusy = downloadState is UpdateDownloadState.Downloading ||
        downloadState is UpdateDownloadState.Verifying

    DaymarkModalScaffold(
        modifier = modifier,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "A new Daymark update is available",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = if (isBusy) onCancelDownload else onDismiss,
                    modifier = Modifier.size(DaymarkSizes.TouchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = if (isBusy) "Cancel download" else "Close update dialog",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(DaymarkRadii.Sm),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "v$currentVersionName → v${release.versionName}",
                            style = DaymarkMonoTextStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        release.apkSizeBytes?.let { bytes ->
                            Text(
                                text = formatMegabytes(bytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                when (downloadState) {
                    is UpdateDownloadState.Idle -> {
                        val formattedNotes = remember(release.releaseNotes) {
                            ReleaseNotesFormatter.formatAsAnnotatedString(
                                rawMarkdown = release.releaseNotes,
                                monoFontFamily = DaymarkMonoFontFamily,
                            )
                        }
                        if (formattedNotes.text.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(DaymarkRadii.Sm),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = formattedNotes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        } else {
                            Text(
                                text = "A newer signed release of Daymark is ready to install.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    is UpdateDownloadState.Downloading -> {
                        val progress = downloadState.totalBytes?.takeIf { it > 0L }?.let { total ->
                            (downloadState.bytesDownloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        }
                        Text(
                            text = if (downloadState.totalBytes != null) {
                                "Downloading update (${formatMegabytes(downloadState.bytesDownloaded)} / ${formatMegabytes(downloadState.totalBytes)})…"
                            } else {
                                "Downloading update (${formatMegabytes(downloadState.bytesDownloaded)})…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    is UpdateDownloadState.Verifying -> {
                        Text(
                            text = "Verifying SHA-256 checksum & signing certificate…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    is UpdateDownloadState.PermissionRequired -> {
                        Text(
                            text = "The update is downloaded and verified. Allow Daymark to install unknown apps in Settings, then return to finish installing.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    is UpdateDownloadState.ReadyToInstall -> {
                        Text(
                            text = "Update verified and ready. Tap Update Now if the Android installer did not open.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    is UpdateDownloadState.Failed -> {
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        footerContent = {
            when (downloadState) {
                is UpdateDownloadState.Downloading,
                is UpdateDownloadState.Verifying,
                -> {
                    OutlinedButton(
                        onClick = onCancelDownload,
                        shape = RoundedCornerShape(DaymarkRadii.Md),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = DaymarkSizes.ButtonHeight),
                    ) {
                        Text(
                            text = "Cancel",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                is UpdateDownloadState.PermissionRequired -> {
                    Button(
                        onClick = onOpenPermissionSettings,
                        shape = RoundedCornerShape(DaymarkRadii.Md),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = DaymarkSizes.ButtonHeight),
                    ) {
                        Text(
                            text = "Open Settings",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                        )
                    }
                    UpdateDialogSecondaryActions(
                        onViewDetails = onViewDetails,
                        onDismiss = onDismiss,
                    )
                }

                else -> {
                    Button(
                        onClick = onUpdateNow,
                        shape = RoundedCornerShape(DaymarkRadii.Md),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = DaymarkSizes.ButtonHeight),
                    ) {
                        Text(
                            text = if (downloadState is UpdateDownloadState.Failed) "Retry" else "Update Now",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                        )
                    }
                    UpdateDialogSecondaryActions(
                        onViewDetails = onViewDetails,
                        onDismiss = onDismiss,
                    )
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateDialogSecondaryActions(
    onViewDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(
            onClick = onViewDetails,
            modifier = Modifier.heightIn(min = DaymarkSizes.TouchTargetMin),
        ) {
            Text(
                text = "View Details",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.heightIn(min = DaymarkSizes.TouchTargetMin),
        ) {
            Text(
                text = "Maybe Later",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun ReleaseDetailsDialogContent(
    release: ReleaseInfo,
    currentVersionName: String,
    onClose: () -> Unit,
    onUpdateNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DaymarkModalScaffold(
        modifier = modifier,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = release.releaseName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Installed: v$currentVersionName → Latest: v${release.versionName}",
                        style = DaymarkMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(DaymarkSizes.TouchTargetMin),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close release details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Released: ${formatReleaseDate(release.publishedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    release.apkSizeBytes?.let { bytes ->
                        Text(
                            text = formatMegabytes(bytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    val formattedNotes = remember(release.releaseNotes) {
                        ReleaseNotesFormatter.formatAsAnnotatedString(
                            rawMarkdown = release.releaseNotes,
                            monoFontFamily = DaymarkMonoFontFamily,
                        )
                    }
                    if (formattedNotes.text.isNotBlank()) {
                        Text(
                            text = formattedNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        Text(
                            text = "No release notes were provided for this release.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        footerContent = {
            Button(
                onClick = onUpdateNow,
                shape = RoundedCornerShape(DaymarkRadii.Md),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = DaymarkSizes.ButtonHeight),
            ) {
                Text(
                    text = "Update Now",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
            }
            OutlinedButton(
                onClick = onClose,
                shape = RoundedCornerShape(DaymarkRadii.Md),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = DaymarkSizes.ButtonHeight),
            ) {
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
            }
        },
    )
}

internal fun formatMegabytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

internal fun formatReleaseDate(isoTimestamp: String?): String {
    if (isoTimestamp.isNullOrBlank()) return "Unknown"
    return runCatching {
        OffsetDateTime.parse(isoTimestamp).format(ReleaseDateFormatter)
    }.getOrElse { isoTimestamp.take(10) }
}
