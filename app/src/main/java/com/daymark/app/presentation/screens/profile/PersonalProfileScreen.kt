package com.daymark.app.presentation.screens.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.daymark.app.presentation.components.DaymarkSectionCard
import com.daymark.app.presentation.components.DaymarkSubScreenHeader
import com.daymark.app.presentation.components.DaymarkTextField
import com.daymark.app.presentation.components.ProfileAvatar
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSizes
import com.daymark.app.presentation.theme.DaymarkSpacing

@OptIn(ExperimentalLayoutApi::class)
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

            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val horizontalGutter = when {
                    maxWidth < 360.dp -> 12.dp
                    maxWidth >= 600.dp -> DaymarkSpacing.GutterLg
                    else -> DaymarkSpacing.GutterMd
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = horizontalGutter, vertical = DaymarkSpacing.GutterMd),
                    verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterMd),
                ) {
                    // Centered tonal hero avatar card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        tonalElevation = 1.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = DaymarkSpacing.GutterMd,
                                    vertical = DaymarkSpacing.GutterLg,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                        ) {
                            val avatarInteraction = remember { MutableInteractionSource() }
                            ProfileAvatar(
                                photoUri = state.photoUri,
                                initials = initials,
                                size = DaymarkSizes.AvatarLg,
                                initialsTextStyle = MaterialTheme.typography.displayMedium,
                                decodeBitmap = viewModel::decodeAvatarBitmap,
                                border = BorderStroke(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                ),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .daymarkPressFeedback(
                                        interactionSource = avatarInteraction,
                                        pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                                    )
                                    .daymarkPointerHoverOverlay(
                                        interactionSource = avatarInteraction,
                                        shape = CircleShape,
                                    )
                                    .clickable(
                                        enabled = !state.isProcessingPhoto && !state.isSaving,
                                        interactionSource = avatarInteraction,
                                        indication = LocalIndication.current,
                                        onClick = openLocalPhotoPicker,
                                    ),
                            )

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = state.displayName.ifBlank { "Local Profile" },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = "On-device identity · No account required",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }

                            if (state.isProcessingPhoto) {
                                Row(
                                    modifier = Modifier.padding(top = 4.dp),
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
                                FlowRow(
                                    modifier = Modifier.padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(
                                        8.dp,
                                        Alignment.CenterHorizontally,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    val changePhotoInteraction = remember { MutableInteractionSource() }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .daymarkPressFeedback(
                                                interactionSource = changePhotoInteraction,
                                                pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                                            )
                                            .daymarkPointerHoverOverlay(
                                                interactionSource = changePhotoInteraction,
                                                shape = CircleShape,
                                            )
                                            .clickable(
                                                enabled = !state.isSaving,
                                                interactionSource = changePhotoInteraction,
                                                indication = LocalIndication.current,
                                                onClick = openLocalPhotoPicker,
                                            ),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(
                                                horizontal = 16.dp,
                                                vertical = 9.dp,
                                            ),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = if (state.photoUri.isNullOrBlank()) {
                                                    "Choose Photo"
                                                } else {
                                                    "Change Photo"
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }

                                    if (!state.photoUri.isNullOrBlank()) {
                                        val removeInteraction = remember { MutableInteractionSource() }
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.errorContainer,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .daymarkPressFeedback(
                                                    interactionSource = removeInteraction,
                                                    pressedScale = DaymarkMotionTokens.BUTTON_PRESS_SCALE,
                                                )
                                                .daymarkPointerHoverOverlay(
                                                    interactionSource = removeInteraction,
                                                    shape = CircleShape,
                                                )
                                                .clickable(
                                                    enabled = !state.isSaving,
                                                    interactionSource = removeInteraction,
                                                    indication = LocalIndication.current,
                                                    onClick = viewModel::removePhoto,
                                                ),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(
                                                    horizontal = 16.dp,
                                                    vertical = 9.dp,
                                                ),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Text(
                                                    text = "Remove",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            state.photoErrorMessage?.let { errorMessage ->
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    // User info section (borderless 22.dp tonal card + soft-filled inputs)
                    DaymarkSectionCard {
                        Text(
                            text = "PROFILE DETAILS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                            supportingText = "Tasks aimed per day (1–30)",
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
}
