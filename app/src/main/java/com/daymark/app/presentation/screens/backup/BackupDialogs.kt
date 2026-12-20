package com.daymark.app.presentation.screens.backup

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.daymark.app.data.backup.BackupCryptoManager
import com.daymark.app.domain.model.BackupImportMode
import com.daymark.app.presentation.motion.DaymarkAnimatedModalHost
import com.daymark.app.presentation.motion.DaymarkModalScaffold
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.motion.daymarkValidationShake
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun BackupDialogsHost(
    dialogState: BackupDialogState,
    onCreatePassphraseChange: (String) -> Unit,
    onCreateConfirmChange: (String) -> Unit,
    onConfirmCreateBackup: () -> Unit,
    onDecryptPassphraseChange: (String) -> Unit,
    onConfirmDecryptPassphrase: () -> Unit,
    onSelectImportMode: (BackupImportMode) -> Unit,
    onConfirmRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val activeDialog = if (dialogState is BackupDialogState.Hidden) null else dialogState
    DaymarkAnimatedModalHost(
        targetState = activeDialog,
        onDismissRequest = onDismiss,
    ) { state ->
        when (state) {
            BackupDialogState.Hidden -> Unit

            is BackupDialogState.CreatePassphrase -> {
                val errorToken = if (state.validationError != null) state.validationError.hashCode() else 0
                DaymarkModalScaffold(
                    title = { Text("Encrypt Backup", style = MaterialTheme.typography.titleLarge) },
                    text = {
                        Column(
                            modifier = Modifier.daymarkValidationShake(errorToken),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Enter a passphrase (minimum ${BackupCryptoManager.MIN_CREATION_PASSPHRASE_LENGTH} characters). " +
                                    "Daymark never stores your passphrase.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = state.passphrase,
                                onValueChange = onCreatePassphraseChange,
                                label = { Text("Passphrase") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = state.confirmPassphrase,
                                onValueChange = onCreateConfirmChange,
                                label = { Text("Confirm passphrase") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            state.validationError?.let { error ->
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = onConfirmCreateBackup) {
                            Text("Encrypt & Save")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                    },
                )
            }

            is BackupDialogState.DecryptPrompt -> {
                val errorToken = if (state.validationError != null) state.validationError.hashCode() else 0
                DaymarkModalScaffold(
                    title = { Text("Decrypt Backup", style = MaterialTheme.typography.titleLarge) },
                    text = {
                        Column(
                            modifier = Modifier.daymarkValidationShake(errorToken),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Enter the passphrase used when this .daymark file was created.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = state.passphrase,
                                onValueChange = onDecryptPassphraseChange,
                                label = { Text("Backup passphrase") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            state.validationError?.let { error ->
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        Button(onClick = onConfirmDecryptPassphrase) {
                            Text("Verify & Preview")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                    },
                )
            }

            is BackupDialogState.ConfirmRestore -> {
                val exportedFormatted = Instant.ofEpochMilli(state.preview.exportedAtEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm"))

                DaymarkModalScaffold(
                    title = { Text("Restore Option", style = MaterialTheme.typography.titleLarge) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Verified v${state.preview.schemaVersion} backup from $exportedFormatted " +
                                    "(app ${state.preview.appVersion}):\n" +
                                    "${state.preview.occurrenceCount} tasks • ${state.preview.seriesCount} recurring series • " +
                                    "${state.preview.eventCount} events • ${state.preview.snapshotCount} snapshots",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            HorizontalDivider()
                            ImportModeChoiceRow(
                                title = "Replace",
                                description = "Restore a complete snapshot and replace all current local tasks, history, and preferences.",
                                selected = state.selectedMode == BackupImportMode.REPLACE,
                                onClick = { onSelectImportMode(BackupImportMode.REPLACE) },
                            )
                            ImportModeChoiceRow(
                                title = "Safe Merge",
                                description = "Combine non-conflicting records without duplicating matching records or overwriting local preferences.",
                                selected = state.selectedMode == BackupImportMode.SAFE_MERGE,
                                onClick = { onSelectImportMode(BackupImportMode.SAFE_MERGE) },
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                    },
                    confirmButton = {
                        Button(onClick = onConfirmRestore) {
                            Text(
                                if (state.selectedMode == BackupImportMode.REPLACE) {
                                    "Replace Data"
                                } else {
                                    "Safe Merge"
                                },
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ImportModeChoiceRow(
    title: String,
    description: String,
    selected: Boolean,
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
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
