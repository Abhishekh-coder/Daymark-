package com.daymark.app.presentation.screens.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkTextField
import com.daymark.app.presentation.components.ProfileAvatar
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkBorders
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSizes
import com.daymark.app.presentation.theme.DaymarkSpacing

@Composable
fun PersonalProfileScreen(
    viewModel: PersonalProfileViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var handledSaveToken by remember { mutableStateOf(state.savedEventToken) }

    LaunchedEffect(state.savedEventToken) {
        if (state.savedEventToken > handledSaveToken) {
            handledSaveToken = state.savedEventToken
            onBack()
        }
    }

    val initials = state.displayName
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "DM" }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { selectedUri ->
        if (selectedUri != null) {
            viewModel.onPhotoSelected(selectedUri.toString())
        } else {
            viewModel.onPhotoSelectionCancelled()
        }
    }

    val openLocalPhotoPicker: () -> Unit = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val handleBack: () -> Unit = {
        viewModel.discardStagedChanges()
        onBack()
    }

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
                title = "Personal Profile",
                onBackClick = handleBack,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(DaymarkSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterLg),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                ) {
                    ProfileAvatar(
                        photoUri = state.photoUri,
                        initials = initials,
                        size = DaymarkSizes.AvatarLg,
                        initialsTextStyle = MaterialTheme.typography.displayMedium,
                        decodeBitmap = viewModel::decodeAvatarBitmap,
                        border = BorderStroke(DaymarkBorders.Hairline, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                enabled = !state.isProcessingPhoto && !state.isSaving,
                                onClick = openLocalPhotoPicker,
                            ),
                    )
                    if (state.isProcessingPhoto) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = "Processing photo…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = openLocalPhotoPicker,
                                enabled = !state.isSaving,
                            ) {
                                Text(
                                    text = if (state.photoUri.isNullOrBlank()) {
                                        "Choose Local Photo"
                                    } else {
                                        "Change Local Photo"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (!state.photoUri.isNullOrBlank()) {
                                TextButton(
                                    onClick = viewModel::removePhoto,
                                    enabled = !state.isSaving,
                                ) {
                                    Text(
                                        text = "Remove",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                    state.photoErrorMessage?.let { errorMessage ->
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                DaymarkSectionCard {
                    DaymarkTextField(
                        value = state.displayName,
                        onValueChange = viewModel::updateDisplayName,
                        label = "Display Name",
                        placeholder = "Enter display name (optional)",
                    )
                    DaymarkTextField(
                        value = state.dailyTaskTargetText,
                        onValueChange = viewModel::updateDailyTarget,
                        label = "Daily Task Target",
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Stored locally on this device. No online account or sign-in required.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                val saveInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = viewModel::saveProfile,
                    enabled = !state.isProcessingPhoto && !state.isSaving,
                    interactionSource = saveInteraction,
                    shape = RoundedCornerShape(DaymarkRadii.Md),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(DaymarkSizes.ButtonHeight)
                        .daymarkPressFeedback(saveInteraction),
                ) {
                    Text(
                        text = if (state.isSaving) "Saving…" else "Save Profile",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}
