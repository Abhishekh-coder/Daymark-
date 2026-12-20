package com.daymark.app.presentation.screens.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkToggleRow
import com.daymark.app.presentation.motion.DaymarkExpandableSection
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkSpacing
import com.daymark.app.presentation.theme.LocalDaymarkColors

@Composable
fun DataManagementScreen(
    viewModel: DataManagementViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingRestoreDefaultMode by remember { mutableStateOf(BackupImportMode.REPLACE) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        onResult = viewModel::onBackupSaveUriSelected,
    )
    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = viewModel::onCsvSaveUriSelected,
    )
    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> viewModel.onRestoreFileSelected(uri, pendingRestoreDefaultMode) },
    )

    DataManagementContent(
        state = state,
        onBack = onBack,
        onCreateBackupClick = {
            createBackupLauncher.launch(viewModel.suggestedBackupFileName())
        },
        onRestoreBackupClick = {
            pendingRestoreDefaultMode = BackupImportMode.REPLACE
            openBackupLauncher.launch(arrayOf("*/*"))
        },
        onExportCsvClick = {
            exportCsvLauncher.launch(viewModel.suggestedCsvFileName())
        },
        onImportMergeClick = {
            pendingRestoreDefaultMode = BackupImportMode.SAFE_MERGE
            openBackupLauncher.launch(arrayOf("*/*"))
        },
        onCloudSyncToggle = viewModel::onCloudSyncToggle,
        onDismissBanner = viewModel::dismissFeedbackBanner,
        onCreatePassphraseChange = viewModel::onCreatePassphraseChanged,
        onCreateConfirmChange = viewModel::onCreateConfirmPassphraseChanged,
        onConfirmCreateBackup = viewModel::confirmCreateEncryptedBackup,
        onDecryptPassphraseChange = viewModel::onDecryptPassphraseChanged,
        onConfirmDecryptPassphrase = viewModel::inspectBackupWithPassphrase,
        onSelectImportMode = viewModel::onImportModeSelected,
        onConfirmRestore = viewModel::executeConfirmedRestore,
        onDismissDialog = viewModel::dismissDialog,
        modifier = modifier,
    )
}

@Composable
internal fun DataManagementContent(
    state: DataManagementUiState,
    onBack: () -> Unit,
    onCreateBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
    onExportCsvClick: () -> Unit,
    onImportMergeClick: () -> Unit,
    onCloudSyncToggle: (Boolean) -> Unit,
    onDismissBanner: () -> Unit,
    onCreatePassphraseChange: (String) -> Unit,
    onCreateConfirmChange: (String) -> Unit,
    onConfirmCreateBackup: () -> Unit,
    onDecryptPassphraseChange: (String) -> Unit,
    onConfirmDecryptPassphrase: () -> Unit,
    onSelectImportMode: (BackupImportMode) -> Unit,
    onConfirmRestore: () -> Unit,
    onDismissDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalDaymarkColors.current

    BackupDialogsHost(
        dialogState = state.dialogState,
        onCreatePassphraseChange = onCreatePassphraseChange,
        onCreateConfirmChange = onCreateConfirmChange,
        onConfirmCreateBackup = onConfirmCreateBackup,
        onDecryptPassphraseChange = onDecryptPassphraseChange,
        onConfirmDecryptPassphrase = onConfirmDecryptPassphrase,
        onSelectImportMode = onSelectImportMode,
        onConfirmRestore = onConfirmRestore,
        onDismiss = onDismissDialog,
    )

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
                title = "Data & Backup",
                onBackClick = onBack,
            )

            val reducedMotion = LocalReducedMotion.current
            DaymarkExpandableSection(expanded = state.isBusy) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = state.busyMessage ?: "Processing local backup operation…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(
                                horizontal = DaymarkSpacing.GutterMd,
                                vertical = 8.dp,
                            ),
                        )
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.secondaryContainer,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
            ) {
                item(key = "feedback-banner-slot") {
                    val banner = state.feedbackBanner
                    AnimatedVisibility(
                        visible = banner != null,
                        enter = if (reducedMotion) {
                            EnterTransition.None
                        } else {
                            expandVertically(DaymarkMotionTokens.specEnter(false)) +
                                fadeIn(DaymarkMotionTokens.specEnter(false))
                        },
                        exit = if (reducedMotion) {
                            ExitTransition.None
                        } else {
                            shrinkVertically(DaymarkMotionTokens.specExit(false)) +
                                fadeOut(DaymarkMotionTokens.specExit(false))
                        },
                    ) {
                        if (banner != null) {
                            val containerColor = when {
                                banner.isError -> MaterialTheme.colorScheme.errorContainer
                                banner.isWarning -> semantic.warningContainer
                                else -> semantic.successContainer
                            }
                            val contentColor = when {
                                banner.isError -> MaterialTheme.colorScheme.onErrorContainer
                                banner.isWarning -> semantic.onWarningContainer
                                else -> semantic.onSuccessContainer
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = containerColor,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(DaymarkSpacing.GutterMd),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = banner.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = contentColor,
                                    )
                                    Text(
                                        text = banner.detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = contentColor,
                                    )
                                    state.lastRestoreReport?.let { report ->
                                        Text(
                                            text = "Room data: ${if (report.dataRestored) "OK" else "Failed"} • " +
                                                "Preferences: ${if (report.preferencesRestored) "OK" else "Needs retry"} • " +
                                                "Reminders: ${if (report.remindersReconciled) "Reconciled" else "Pending"}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = contentColor,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(onClick = onDismissBanner) {
                                            Text("Dismiss")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = semantic.successContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, semantic.success.copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(DaymarkSpacing.GutterMd),
                            horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                tint = semantic.success,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "Local-First Storage Active",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = semantic.onSuccessContainer,
                                )
                                Text(
                                    text = "All tasks and analytics are stored in your device's standard Room/SQLite database. Portable .daymark backups are encrypted with AES-256-GCM and PBKDF2-HMAC-SHA256.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = semantic.onSuccessContainer,
                                )
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "ON-DEVICE BACKUP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        DaymarkSectionCard {
                            val createInteraction = remember { MutableInteractionSource() }
                            val restoreInteraction = remember { MutableInteractionSource() }
                            Button(
                                onClick = onCreateBackupClick,
                                enabled = !state.isBusy,
                                interactionSource = createInteraction,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .daymarkPressFeedback(createInteraction, enabled = !state.isBusy),
                            ) {
                                Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Create Local Backup (.daymark)", style = MaterialTheme.typography.labelLarge)
                            }
                            OutlinedButton(
                                onClick = onRestoreBackupClick,
                                enabled = !state.isBusy,
                                interactionSource = restoreInteraction,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .daymarkPressFeedback(restoreInteraction, enabled = !state.isBusy),
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Restore from Local Backup", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "PORTABILITY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        DaymarkSectionCard {
                            val csvInteraction = remember { MutableInteractionSource() }
                            val mergeInteraction = remember { MutableInteractionSource() }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .daymarkPressFeedback(
                                        interactionSource = csvInteraction,
                                        enabled = !state.isBusy,
                                        pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                    )
                                    .daymarkPointerHoverOverlay(
                                        interactionSource = csvInteraction,
                                        shape = RoundedCornerShape(8.dp),
                                        enabled = !state.isBusy,
                                    )
                                    .clickable(
                                        interactionSource = csvInteraction,
                                        indication = LocalIndication.current,
                                        enabled = !state.isBusy,
                                        onClick = onExportCsvClick,
                                    )
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Export Data (CSV)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Save a read-only spreadsheet summary via Storage Access Framework",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .daymarkPressFeedback(
                                        interactionSource = mergeInteraction,
                                        enabled = !state.isBusy,
                                        pressedScale = DaymarkMotionTokens.CARD_PRESS_SCALE,
                                    )
                                    .daymarkPointerHoverOverlay(
                                        interactionSource = mergeInteraction,
                                        shape = RoundedCornerShape(8.dp),
                                        enabled = !state.isBusy,
                                    )
                                    .clickable(
                                        interactionSource = mergeInteraction,
                                        indication = LocalIndication.current,
                                        enabled = !state.isBusy,
                                        onClick = onImportMergeClick,
                                    )
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Import & Merge Data",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Safe Merge or replace from an encrypted .daymark backup",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.Upload,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "OPTIONAL ONLINE SYNC",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        DaymarkSectionCard {
                            DaymarkToggleRow(
                                title = "Cloud Backup & Sync",
                                subtitle = state.cloudSyncStatusNote,
                                checked = state.cloudSyncEnabled,
                                onCheckedChange = onCloudSyncToggle,
                            )
                        }
                    }
                }
            }
        }
    }
}
